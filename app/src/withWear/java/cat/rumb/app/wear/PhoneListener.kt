package cat.rumb.app.wear

import android.content.Context
import androidx.room.withTransaction
import androidx.work.WorkerParameters
import cat.rumb.app.RumbApplication
import cat.rumb.app.data.gpx.Gpx
import cat.rumb.app.data.gpx.GpxPoint
import cat.rumb.app.data.tracks.ActivityTypes
import cat.rumb.app.data.tracks.FollowTrackEntity
import cat.rumb.app.data.tracks.Laps
import cat.rumb.app.data.tracks.RumbDatabase
import cat.rumb.app.data.tracks.TrackKind
import cat.rumb.app.data.tracks.TrackSource
import cat.rumb.app.data.tracks.WearReceipt
import cat.rumb.wearlink.Channel
import cat.rumb.wearlink.Transfer
import cat.rumb.wearlink.WearLink
import java.time.Instant

class PhoneListener : WearLink.Listener(PhoneReceiveWorker::class.java, Channel.WORKOUT, Channel.MAP_RECEIPT, Channel.MAP_REJECTED)

suspend fun recoverWearTransfers(context: Context) =
    WearLink.recover(context, PhoneReceiveWorker::class.java, Channel.WORKOUT, Channel.MAP_RECEIPT, Channel.MAP_REJECTED)

class PhoneReceiveWorker(context: Context, params: WorkerParameters) :
    WearLink.ReceiveWorker(context, params, Channel.WORKOUT, Channel.MAP_RECEIPT, Channel.MAP_REJECTED) {
    override suspend fun mapResult(id: String, installed: Boolean) = MapDelivery.result(applicationContext, id, installed)

    override suspend fun receive(track: Transfer) {
        importWorkout(RumbApplication.from(applicationContext).database, track)
    }
}

/** A watch transfer is local. It never schedules a second upload to a third-party service. */
suspend fun importWorkout(database: RumbDatabase, track: Transfer): Long {
    require(!track.isRoute) { "Cal un entrenament" }
    val dao = database.followTrackDao()
    dao.receivedTrack(track.id)?.let { return it }
    val points = track.samples.map {
        GpxPoint(
            it.latitude, it.longitude, it.elevationM, Instant.ofEpochMilli(it.timeMs),
            heartRate = it.heartRate?.toDouble(), segmentStart = it.segmentStart,
        )
    }
    val gpx = Gpx.write(track.title, points, ActivityTypes.gpxType(track.sport))
    return database.withTransaction {
        dao.receivedTrack(track.id)?.let { return@withTransaction it }
        val id = dao.insert(
            FollowTrackEntity(
                name = track.title,
                source = TrackSource.RECORDED,
                kind = TrackKind.TRAINING,
                activityType = track.sport,
                createdAt = track.startedAt,
                durationMs = track.activeMs,
                distanceMeters = track.distanceM,
                ascentM = track.ascentM,
                pointCount = points.size,
                startLat = points.first().latitude,
                startLon = points.first().longitude,
                metaDone = true,
                gpx = gpx,
                laps = track.laps.takeIf { it.isNotEmpty() }?.let(Laps::encode),
                followedRouteId = track.routeId,
                recordedMetrics = track.metrics,
            ),
        )
        dao.insertReceipt(WearReceipt(track.id, id))
        id
    }
}
