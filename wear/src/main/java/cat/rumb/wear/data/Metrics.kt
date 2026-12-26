package cat.rumb.wear.data

import cat.rumb.app.data.tracks.ActivityTypes
import cat.rumb.wear.R
import cat.rumb.wear.recording.Readings
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

val Metric.label get() = when (this) {
    Metric.DISTANCE -> R.string.distance
    Metric.TIME -> R.string.duration
    Metric.PACE -> R.string.pace
    Metric.PULSE -> R.string.pulse
    Metric.SPEED -> R.string.speed
    Metric.ASCENT -> R.string.ascent
    Metric.ALTITUDE -> R.string.altitude
    Metric.AVG_PACE -> R.string.avg_pace
    Metric.AVG_SPEED -> R.string.avg_speed
    Metric.AVG_PULSE -> R.string.avg_pulse
    Metric.MAX_PULSE -> R.string.max_pulse
    Metric.MAX_SPEED -> R.string.max_speed
    Metric.MOVING_TIME -> R.string.moving_time
    Metric.DESCENT -> R.string.descent
    Metric.LAP_TIME -> R.string.lap_time
    Metric.LAP_DISTANCE -> R.string.lap_distance
    Metric.LAST_LAP -> R.string.last_lap
    Metric.LAP_COUNT -> R.string.lap_count
    Metric.REMAINING -> R.string.remaining
    Metric.DEVIATION -> R.string.deviation
    Metric.CLOCK -> R.string.clock
}

fun sportLabel(sport: String) = when (sport) {
    ActivityTypes.WALK -> R.string.activity_type_walk
    ActivityTypes.RUN -> R.string.activity_type_run
    ActivityTypes.TRAIL_RUN -> R.string.activity_type_trail_run
    ActivityTypes.ROAD_BIKE -> R.string.activity_type_road_bike
    ActivityTypes.MTB -> R.string.activity_type_mtb
    ActivityTypes.HIKE -> R.string.activity_type_hike
    ActivityTypes.SKI -> R.string.activity_type_ski
    ActivityTypes.SKATE -> R.string.activity_type_skate
    ActivityTypes.KAYAK -> R.string.activity_type_kayak
    ActivityTypes.SWIM -> R.string.activity_type_swim
    else -> R.string.route
}

data class Value(val number: String, val unit: Int? = null)

fun duration(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000
    return if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}

fun clock(time: Long, pattern: String = "HH:mm"): String =
    Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern))

const val UNAVAILABLE = "—"

fun pace(speedMs: Double?): String {
    if (speedMs == null || !speedMs.isFinite() || speedMs < 0.3) return UNAVAILABLE
    val seconds = (1000.0 / speedMs).roundToInt()
    return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
}

fun km(meters: Double, locale: Locale = Locale.getDefault()): String =
    String.format(locale, if (meters >= 100_000) "%.1f" else "%.2f", meters / 1000)

fun Readings.value(metric: Metric, locale: Locale = Locale.getDefault()): Value {
    fun speed(ms: Double?) = Value(ms?.let { String.format(locale, "%.1f", it * 3.6) } ?: UNAVAILABLE, R.string.unit_kmh)
    fun beat(bpm: Int?) = Value(bpm?.toString() ?: UNAVAILABLE, R.string.unit_bpm)
    fun meters(m: Double?) = Value(m?.roundToInt()?.toString() ?: UNAVAILABLE, R.string.unit_m)
    val avg = if (outing.elapsedMs > 0) 1000 * outing.distanceM / outing.elapsedMs else null
    return when (metric) {
        Metric.DISTANCE -> Value(km(outing.distanceM, locale), R.string.unit_km)
        Metric.TIME -> Value(duration(outing.elapsedMs))
        Metric.PACE -> Value(pace(speedMs), R.string.unit_pace)
        Metric.PULSE -> beat(pulse)
        Metric.SPEED -> speed(speedMs)
        Metric.ASCENT -> meters(outing.ascentM)
        Metric.ALTITUDE -> meters(altitude)
        Metric.AVG_PACE -> Value(pace(avg), R.string.unit_pace)
        Metric.AVG_SPEED -> speed(avg)
        Metric.AVG_PULSE -> beat(outing.averagePulse)
        Metric.MAX_PULSE -> beat(outing.maxPulse.takeIf { it > 0 })
        Metric.MAX_SPEED -> speed(outing.maxSpeedMs)
        Metric.MOVING_TIME -> Value(duration(outing.movingMs))
        Metric.DESCENT -> meters(outing.descentM)
        Metric.LAP_TIME -> Value(duration(lapTimeMs))
        Metric.LAP_DISTANCE -> Value(km(lapDistanceM, locale), R.string.unit_km)
        Metric.LAST_LAP -> Value(lastLapMs?.let(::duration) ?: UNAVAILABLE)
        Metric.LAP_COUNT -> Value(lap.toString())
        Metric.REMAINING -> Value(follow?.let { km(it.remainingKm * 1000, locale) } ?: UNAVAILABLE, R.string.unit_km)
        Metric.DEVIATION -> meters(follow?.offRouteMeters)
        Metric.CLOCK -> Value(clock(recordedAt))
    }
}
