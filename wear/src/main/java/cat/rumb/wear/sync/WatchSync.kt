package cat.rumb.wear.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import cat.rumb.wear.data.Delivery
import cat.rumb.wear.data.Stage
import cat.rumb.wear.data.WatchDatabase
import cat.rumb.wear.map.WatchMaps
import java.io.InputStream
import cat.rumb.wearlink.Channel
import cat.rumb.wearlink.Transfer
import cat.rumb.wearlink.WearLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class WatchListener : WearLink.Listener(WatchReceiveWorker::class.java, Channel.ROUTE, Channel.RECEIPT, Channel.MAP)

class WatchReceiveWorker(context: Context, params: WorkerParameters) :
    WearLink.ReceiveWorker(context, params, Channel.ROUTE, Channel.RECEIPT, Channel.MAP) {
    private val dao get() = WatchDatabase.get(applicationContext).workouts()

    override suspend fun receive(track: Transfer) = dao.importRoute(track)

    override suspend fun receiveMap(id: String, input: InputStream) = WatchMaps.get(applicationContext).install(id, input)

    override suspend fun acknowledge(id: String) = dao.setDelivery(id, Delivery.SENT)
}

/** The local watch library remains the source of truth, including after a phone acknowledgement. */
class SendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString(KEY) ?: return@withContext Result.failure()
        val dao = WatchDatabase.get(applicationContext).workouts()
        val entry = dao.get(id) ?: return@withContext Result.success()
        if (entry.stage != Stage.SAVED || entry.delivery == Delivery.SENT) return@withContext Result.success()
        dao.setDelivery(id, Delivery.SENDING)
        try {
            val payload = entry.transfer(dao.points(id))
            WearLink.send(applicationContext, payload)
            // The phone may have replied while putDataItem was completing. Never regress SENT.
            dao.setDelivery(id, Delivery.QUEUED)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dao.setDelivery(id, Delivery.FAILED)
            if (e !is IllegalArgumentException && runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val KEY = "outing"
        fun queue(context: Context, id: String, retry: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<SendWorker>().setInputData(workDataOf(KEY to id)).build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "send-$id", if (retry) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request,
            )
        }

        fun cancel(context: Context, id: String) {
            WorkManager.getInstance(context).cancelUniqueWork("send-$id")
        }
    }
}
