package cat.rumb.wearlink

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/** The Data Layer persists items offline. Success here means queued, not imported on the peer. */
object WearLink {
    private const val ASSET = "track"
    private const val ITEM = "uri"

    suspend fun send(context: Context, track: Transfer) = withContext(Dispatchers.IO) {
        val channel = if (track.isRoute) Channel.ROUTE else Channel.WORKOUT
        put(context, channel.path(track.id), Asset.createFromBytes(track.encode()))
    }

    suspend fun sendMap(context: Context, id: String, file: File) = withContext(Dispatchers.IO) {
        require(file.length() in 1..MapPack.MAX_BYTES) { "Mida de mapa incorrecta" }
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            put(context, Channel.MAP.path(id), Asset.createFromFd(descriptor))
        }
    }

    private suspend fun put(context: Context, path: String, asset: Asset?) {
        val request = PutDataMapRequest.create(path)
        // Explicit re-send of a pending item must trigger a new event even with an identical asset.
        request.dataMap.putLong("revision", System.currentTimeMillis())
        if (asset != null) request.dataMap.putAsset(ASSET, asset)
        Wearable.getDataClient(context).putDataItem(request.asPutDataRequest().setUrgent()).await()
    }

    /** Pick up items that arrived before installation or while the package was stopped. */
    suspend fun recover(context: Context, receiver: Class<out ReceiveWorker>, vararg accepts: Channel) {
        try {
            val items = Wearable.getDataClient(context).dataItems.await()
            try {
                for (item in items) {
                    if (Channel.parse(item.uri.path)?.first in accepts) enqueue(context, item.uri, receiver)
                }
            } finally {
                items.release()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Google Play services may be absent. Recording and the local library stay available.
        }
    }

    private fun enqueue(context: Context, uri: Uri, receiver: Class<out ReceiveWorker>) {
        val request = OneTimeWorkRequest.Builder(receiver)
            .setInputData(workDataOf(ITEM to uri.toString()))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("rumb-wear-$uri", ExistingWorkPolicy.KEEP, request)
    }

    /** Copy only the URI. DataEventBuffer objects expire as soon as the callback returns. */
    abstract class Listener(
        private val worker: Class<out ReceiveWorker>,
        private vararg val accepts: Channel,
    ) : WearableListenerService() {
        override fun onDataChanged(events: DataEventBuffer) {
            for (event in events) {
                val uri = event.dataItem.uri
                if (event.type == DataEvent.TYPE_CHANGED && Channel.parse(uri.path)?.first in accepts) {
                    enqueue(applicationContext, uri, worker)
                }
            }
        }
    }

    abstract class ReceiveWorker(
        context: Context,
        params: WorkerParameters,
        private vararg val accepts: Channel,
    ) : CoroutineWorker(context, params) {
        /** Return only after a durable, idempotent import. A failed import must never be acknowledged. */
        protected abstract suspend fun receive(track: Transfer)
        protected open suspend fun acknowledge(id: String) = Unit
        protected open suspend fun receiveMap(id: String, input: InputStream): Boolean = false
        protected open suspend fun mapResult(id: String, installed: Boolean) = Unit

        final override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            val uri = inputData.getString(ITEM)?.let(Uri::parse) ?: return@withContext Result.failure()
            val (channel, id) = Channel.parse(uri.path) ?: return@withContext Result.failure()
            if (channel !in accepts || uri.scheme != "wear") return@withContext Result.failure()
            try {
                val client = Wearable.getDataClient(applicationContext)
                val item = client.getDataItem(uri).await() ?: return@withContext Result.success()
                when (channel) {
                    Channel.RECEIPT -> acknowledge(id)
                    Channel.MAP_RECEIPT, Channel.MAP_REJECTED -> mapResult(id, channel == Channel.MAP_RECEIPT)
                    else -> {
                        val asset = DataMapItem.fromDataItem(item).dataMap.getAsset(ASSET)
                            ?: return@withContext Result.failure()
                        val fd = client.getFdForAsset(asset).await()
                        try {
                            val input = requireNotNull(fd.inputStream)
                            if (channel == Channel.MAP) {
                                val installed = receiveMap(id, input)
                                val result = if (installed) Channel.MAP_RECEIPT else Channel.MAP_REJECTED
                                put(applicationContext, result.path(id), null)
                            } else {
                                val track = Transfer.decode(input)
                                require(track.id == id && track.isRoute == (channel == Channel.ROUTE)) {
                                    "Transferència incorrecta"
                                }
                                receive(track)
                                if (channel == Channel.WORKOUT) put(applicationContext, Channel.RECEIPT.path(id), null)
                            }
                        } finally {
                            fd.release()
                        }
                    }
                }
                // The receiver owns cleanup only once the local transaction and receipt succeeded.
                client.deleteDataItems(uri).await()
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalArgumentException) {
                Result.failure()
            } catch (_: Exception) {
                if (runAttemptCount < 6) Result.retry() else Result.failure()
            }
        }
    }
}
