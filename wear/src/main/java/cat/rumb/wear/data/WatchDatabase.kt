package cat.rumb.wear.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.app.data.opentracks.model.TRACKPOINT_TYPE_TRACKPOINT
import cat.rumb.app.data.opentracks.model.Trackpoint
import cat.rumb.app.data.recording.LapMark
import cat.rumb.app.data.tracks.Laps
import cat.rumb.app.data.tracks.RecordedMetrics
import cat.rumb.wearlink.Sample
import cat.rumb.wearlink.Transfer
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import java.time.Instant

enum class Stage { RECORDING, PAUSED, SAVED, ROUTE }
enum class Delivery { LOCAL, SENDING, QUEUED, SENT, FAILED }

/** Small, observable summaries. No point blobs are fetched while scrolling the library. */
@Entity(tableName = "outings")
data class Outing(
    @PrimaryKey val id: String,
    val title: String,
    val sport: String,
    val startedAt: Long,
    val profile: String,
    val stage: Stage = Stage.RECORDING,
    val elapsedMs: Long = 0,
    val movingMs: Long = 0,
    val distanceM: Double = 0.0,
    val ascentM: Double = 0.0,
    val descentM: Double = 0.0,
    val maxSpeedMs: Double = 0.0,
    val pulseSum: Long = 0,
    val pulseCount: Long = 0,
    val maxPulse: Int = 0,
    val count: Int = 0,
    val marks: String = "[]",
    val route: String? = null,
    val phoneRouteId: Long? = null,
    val delivery: Delivery = Delivery.LOCAL,
) {
    val averagePulse get() = if (pulseCount == 0L) null else (pulseSum.toDouble() / pulseCount).toInt()
    fun lapMarks() = runCatching { Json.decodeFromString<List<LapMark>>(marks) }.getOrDefault(emptyList())

    /** Save the opt-in to transfer in the same transaction as the last samples. */
    fun saved() = copy(
        stage = Stage.SAVED,
        delivery = if (Profile.decode(sport, profile).autoSend) Delivery.SENDING else Delivery.LOCAL,
    )

    fun transfer(points: List<Fix>): Transfer {
        require(stage == Stage.SAVED && points.size == count) { "Entrenament incomplet" }
        val ranges = Laps.fromMarks(lapMarks(), points.map { it.seq })
        val splits = Profile.decode(sport, profile).lapMeters > 0
        return Transfer(
            id, title,
            points.map { p -> Sample(p.lat, p.lon, p.altitude, p.time, p.pulse, p.newSegment) },
            sport, startedAt, elapsedMs, distanceM, ascentM,
            if (splits) Laps.reclassifyAsSplits(ranges) else ranges, phoneRouteId,
            RecordedMetrics(movingMs, descentM, maxSpeedMs, averagePulse, maxPulse.takeIf { it > 0 }),
        )
    }
}

@Entity(
    tableName = "fixes",
    primaryKeys = ["outingId", "seq"],
    foreignKeys = [ForeignKey(
        entity = Outing::class, parentColumns = ["id"], childColumns = ["outingId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class Fix(
    val outingId: String,
    val seq: Long,
    val lat: Double,
    val lon: Double,
    val altitude: Double?,
    val time: Long,
    val pulse: Int?,
    val speed: Double,
    val newSegment: Boolean,
) {
    fun point() = Trackpoint(
        0L, seq, GeoPoint(lat, lon), TRACKPOINT_TYPE_TRACKPOINT, speed, Instant.ofEpochMilli(time),
        altitude, heartRate = pulse?.toDouble(),
    )
}

@Dao
interface WatchDao {
    @Query("SELECT * FROM outings ORDER BY startedAt DESC")
    fun observe(): Flow<List<Outing>>

    @Query("SELECT * FROM outings WHERE id = :id")
    suspend fun get(id: String): Outing?

    @Query("SELECT * FROM outings WHERE stage IN ('RECORDING','PAUSED') LIMIT 1")
    suspend fun active(): Outing?

    @Query("SELECT id FROM outings WHERE stage = 'SAVED' AND delivery = 'SENDING'")
    suspend fun pendingSends(): List<String>

    @Query("SELECT * FROM fixes WHERE outingId = :id ORDER BY seq")
    suspend fun points(id: String): List<Fix>

    @Insert suspend fun insert(outing: Outing)
    @Insert suspend fun append(points: List<Fix>)
    @Update suspend fun update(outing: Outing)

    @Query("DELETE FROM outings WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM outings WHERE stage = 'ROUTE' AND phoneRouteId = :routeId AND id NOT IN (SELECT route FROM outings WHERE stage IN ('RECORDING','PAUSED') AND route IS NOT NULL)")
    suspend fun replaceableRoutes(routeId: Long)

    @Query("UPDATE outings SET delivery = :delivery WHERE id = :id AND stage = 'SAVED' AND delivery != 'SENT'")
    suspend fun setDelivery(id: String, delivery: Delivery)

    @Transaction
    suspend fun start(outing: Outing) {
        check(active() == null) { "Ja hi ha un entrenament obert" }
        insert(outing)
    }

    /** Persist the points and the matching totals together, even across a process kill. */
    @Transaction
    suspend fun checkpoint(outing: Outing, fixes: List<Fix>) {
        if (fixes.isNotEmpty()) append(fixes)
        update(outing)
    }

    @Transaction
    suspend fun importRoute(route: Transfer) {
        require(route.isRoute) { "Cal una ruta" }
        if (get(route.id) != null) return
        val source = requireNotNull(route.routeId)
        replaceableRoutes(source)
        insert(Outing(
            route.id, route.title, route.sport.orEmpty(), System.currentTimeMillis(), "", Stage.ROUTE,
            distanceM = route.distanceM, ascentM = route.ascentM, count = route.samples.size, phoneRouteId = source,
        ))
        append(route.samples.mapIndexed { i, p ->
            Fix(route.id, i.toLong(), p.latitude, p.longitude, p.elevationM, 0, null, 0.0, p.segmentStart)
        })
    }
}

@Database(entities = [Outing::class, Fix::class], version = 1, exportSchema = false)
abstract class WatchDatabase : RoomDatabase() {
    abstract fun workouts(): WatchDao

    companion object {
        @Volatile private var instance: WatchDatabase? = null
        fun get(context: Context): WatchDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, WatchDatabase::class.java, "rumb-watch.db")
                .build().also { instance = it }
        }
    }
}
