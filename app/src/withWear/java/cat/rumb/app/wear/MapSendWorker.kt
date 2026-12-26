package cat.rumb.app.wear

import android.content.Context
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import cat.rumb.app.RumbApplication
import cat.rumb.app.data.map.OfflineMap
import cat.rumb.app.data.map.OfflineMapStore
import cat.rumb.app.data.premium.PremiumWorkAccess
import cat.rumb.app.data.premium.premiumWorkAccess
import cat.rumb.wearlink.WearLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Keep only the most recent attempt per area. A delayed acknowledgement of an older version
 * must not report a new map as installed. The watch sends the receipt after atomic replacement.
 */
internal object MapDelivery {
    val revision = MutableStateFlow(0)
    private fun prefs(context: Context) = context.getSharedPreferences("wear_map_delivery", Context.MODE_PRIVATE)

    @Synchronized
    fun update(context: Context, key: String, id: String, state: String) {
        val prefs = prefs(context)
        val current = prefs.getString(key, null)
        if (state != "packing" && current != "packing:$id" && current != "queued:$id") return
        prefs.edit { putString(key, "$state:$id") }
        revision.value++
    }

    @Synchronized
    fun result(context: Context, id: String, installed: Boolean) {
        val key = prefs(context).all.entries.firstOrNull { it.value == "queued:$id" || it.value == "packing:$id" }?.key
            ?: return
        update(context, key, id, if (installed) "installed" else "rejected")
    }

    fun status(context: Context, key: String) = prefs(context).getString(key, null)?.substringBefore(':')
}

class MapSendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val key = inputData.getString(KEY) ?: return@withContext Result.failure()
        val context = applicationContext
        val file = File(context.cacheDir, "wear-$id.part")
        fun failed(): Result {
            MapDelivery.update(context, key, id.toString(), "failed")
            return Result.failure()
        }
        try {
            when (premiumWorkAccess(context)) {
                PremiumWorkAccess.ALLOWED -> Unit
                PremiumWorkAccess.UNKNOWN -> return@withContext Result.retry()
                PremiumWorkAccess.DENIED -> return@withContext failed()
            }
            val store = OfflineMapStore.get(context)
            val map = inputData.getString(PATH)?.let(store::byPath) ?: return@withContext failed()
            val sector = inputData.getString(SECTOR)
            val route = inputData.getLong(ROUTE, 0).takeIf { it > 0 }
            if (key != map.watchKey(sector, route)) return@withContext failed()
            val app = RumbApplication.from(context)
            val points = route?.let { app.trackRepository.loadGpxRoute(it) }.orEmpty()
            val window = when {
                sector != null -> {
                    val area = store.sectorsOf(map).find { it.id == sector } ?: return@withContext failed()
                    MapWindow.sector(area)
                }
                route != null -> MapWindow.route(points.map { it.toGeoPoint() })
                else -> MapWindow()
            }
            val zoom = inputData.getInt(ZOOM, -1)
            val export = MapExport(map, window.copy(maxZoom = minOf(window.maxZoom, zoom)))
            val plan = export.plan { ensureActive() }
            if (plan.choices.lastOrNull()?.max != zoom) return@withContext failed()
            export.write(
                file, plan, key, id.toString(), inputData.getLong(CREATED, 0), inputData.getString(NAME) ?: map.name,
            ) { ensureActive() }
            if (route != null) {
                val track = app.database.followTrackDao().getById(route) ?: return@withContext failed()
                WearLink.send(context, routeTransfer(track, points).copy(id = id.toString()))
            }
            WearLink.sendMap(context, id.toString(), file)
            MapDelivery.update(context, key, id.toString(), "queued")
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalArgumentException) {
            failed()
        } catch (_: Exception) {
            if (runAttemptCount < 2) Result.retry() else failed()
        } finally {
            file.delete()
        }
    }

    companion object {
        private const val KEY = "key"
        private const val PATH = "path"
        private const val NAME = "label"
        private const val CREATED = "created"
        private const val SECTOR = "sector"
        private const val ROUTE = "route"
        private const val ZOOM = "zoom"

        internal fun queue(
            context: Context, map: OfflineMap, sector: String?, route: Long?, zoom: Int, label: String,
        ) {
            val key = map.watchKey(sector, route)
            val request = OneTimeWorkRequestBuilder<MapSendWorker>().setInputData(
                workDataOf(
                    KEY to key, PATH to map.path, NAME to label.take(120), CREATED to System.currentTimeMillis(),
                    SECTOR to sector, ROUTE to (route ?: 0L), ZOOM to zoom,
                ),
            ).build()
            MapDelivery.update(context, key, request.id.toString(), "packing")
            WorkManager.getInstance(context).enqueueUniqueWork("map-$key", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
