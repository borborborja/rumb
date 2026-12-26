package cat.rumb.wear.recording

import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.app.data.opentracks.model.TrackStatistics
import cat.rumb.app.data.opentracks.model.Trackpoint
import cat.rumb.app.data.recording.AutoPause
import cat.rumb.app.data.recording.RecorderConfig
import cat.rumb.app.data.recording.TrackRecorder
import cat.rumb.app.viewer.follow.FollowState
import cat.rumb.app.viewer.hud.MetricsCalculator
import cat.rumb.wear.data.Fix
import cat.rumb.wear.data.Outing
import cat.rumb.wear.data.Profile
import cat.rumb.wear.data.Stage
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds

data class Position(
    val lat: Double, val lon: Double, val altitude: Double?, val speed: Double?, val bearing: Double?,
    val accuracy: Float, val time: Long,
)

data class Breadcrumb(val position: GeoPoint, val newSegment: Boolean)

data class Readings(
    val outing: Outing,
    val automaticPause: Boolean = false,
    val gpsReady: Boolean = false,
    val accuracy: Float? = null,
    val pulse: Int? = null,
    val speedMs: Double? = null,
    val altitude: Double? = null,
    val lapTimeMs: Long = 0L,
    val lapDistanceM: Double = 0.0,
    val lap: Int = 0,
    val lastLapMs: Long? = null,
    val follow: FollowState? = null,
    val offRoute: Boolean = false,
    val route: List<GeoPoint> = emptyList(),
    val trail: List<Breadcrumb> = emptyList(),
    val bearing: Double? = null,
    val recordedAt: Long = 0,
    val routeBreaks: Set<Int> = emptySet(),
)

/** Only the recording service mutates the engine. Android sensors are adapted at its boundary. */
class WorkoutEngine(
    val initial: Outing,
    private val profile: Profile,
    private val route: List<GeoPoint> = emptyList(),
    persisted: List<Fix> = emptyList(),
    resumeAt: Long = initial.startedAt,
    restoring: Boolean = false,
    private val routeBreaks: Set<Int> = emptySet(),
) {
    private val recorder = TrackRecorder(RecorderConfig(autoLapEveryM = profile.lapMeters.toDouble()))
    private val auto = if (profile.autoPause) AutoPause() else null
    private val directions = Guidance(profile, route, routeBreaks)
    private var count = initial.count
    private var newSegment = restoring && count > 0
    private var lastSeq = persisted.lastOrNull()?.seq ?: -1
    private var lastTime = persisted.lastOrNull()?.time ?: 0L
    private var resumeTime = resumeAt
    private var lastGoodFix = 0L
    private var accuracy: Float? = null
    private var pulseAt = 0L
    private var currentPulse: Int? = null
    private var pulseSum = initial.pulseSum
    private var pulseCount = initial.pulseCount
    private var maxPulse = initial.maxPulse
    private var marks = initial.marks
    private var markCount = initial.lapMarks().size
    private val recent = ArrayDeque<Trackpoint>()
    private val pending = ArrayList<Fix>()
    private var trail = emptyList<Breadcrumb>()
    private var trailStep = 1
    private val cues = ArrayList<Cue>()

    init {
        val start = Instant.ofEpochMilli(initial.startedAt)
        if (!restoring) {
            recorder.start(start)
            if (profile.lapMeters == 0) recorder.startLaps(start)
        } else {
            val segments = mutableListOf<MutableList<Trackpoint>>()
            for (p in persisted) {
                if (p.newSegment || segments.isEmpty()) segments.add(mutableListOf())
                segments.last().add(p.point())
            }
            recorder.restore(
                segments, start, Instant.ofEpochMilli(resumeAt),
                TrackStatistics(
                    totalDistanceMeter = initial.distanceM, totalTime = initial.elapsedMs.milliseconds,
                    movingTime = initial.movingMs.milliseconds, maxSpeedMeterPerSecond = initial.maxSpeedMs,
                    elevationGainMeter = initial.ascentM, elevationLossMeter = initial.descentM,
                ),
            )
            recorder.restoreLaps(initial.lapMarks())
            if (markCount == 0) recorder.startLaps(Instant.ofEpochMilli(resumeAt))
            trailStep = (count / 150).coerceAtLeast(1)
            persisted.forEachIndexed { index, p -> rememberPoint(GeoPoint(p.lat, p.lon), p.newSegment, index + 1) }
            directions.restore(initial.distanceM, initial.elapsedMs)
        }
    }

    val isPaused get() = recorder.isPaused
    val isAutoPaused get() = auto?.isAutoPaused == true

    fun pressure(hPa: Float) = recorder.onPressure(hPa)

    fun pulse(bpm: Int?, now: Long) {
        if (isPaused || !profile.heartRate) return
        currentPulse = bpm?.takeIf { it in 1..300 }
        pulseAt = now
        currentPulse?.let {
            pulseSum += it
            pulseCount++
            maxPulse = maxOf(maxPulse, it)
        }
    }

    private fun freshPulse(now: Long) = currentPulse?.takeIf { now - pulseAt in -2_000L..20_000L }

    fun position(fix: Position) {
        if (fix.lat !in -90.0..90.0 || fix.lon !in -180.0..180.0 || fix.accuracy !in 0f..25f ||
            fix.time <= lastTime || fix.time < resumeTime
        ) return
        val at = Instant.ofEpochMilli(fix.time)
        val position = GeoPoint(fix.lat, fix.lon)
        val speed = fix.speed?.takeIf { it.isFinite() && it >= 0.0 }
        if (isPaused && !isAutoPaused) return
        // A cached fix cannot establish a second warm-up sample or bridge a manual pause.
        lastTime = fix.time
        if (auto != null && (speed != null || isAutoPaused)) {
            when (auto.onFix(position, speed ?: 0.0, at, isPaused)) {
                AutoPause.Command.PAUSE -> pause(fix.time, automatic = true)
                AutoPause.Command.RESUME -> resume(fix.time, automatic = true)
                AutoPause.Command.NONE -> Unit
            }
        }
        if (isPaused) return
        accuracy = fix.accuracy
        recorder.onHeartRate(freshPulse(fix.time)?.toDouble())
        recorder.onLocation(fix.lat, fix.lon, fix.altitude, speed, fix.bearing, fix.accuracy, at)
        val p = recorder.latestPoint ?: return
        // An idle marker is appended even though the jittered GPS fix itself was rejected.
        if (p.id == lastSeq) {
            if (!newSegment && speed != null && speed < 0.5) lastGoodFix = fix.time
            return
        }
        val here = p.latLong ?: return
        lastSeq = p.id
        lastGoodFix = fix.time
        pending.add(Fix(initial.id, p.id, here.latitude, here.longitude, p.altitude, fix.time, p.heartRate?.toInt(), p.speed, newSegment))
        count++
        while (recent.isNotEmpty() && recent.first().time.isBefore(at.minusSeconds(12))) recent.removeFirst()
        recent.addLast(p)
        rememberPoint(here, newSegment, count)
        newSegment = false
        directions.navigate(here, p.speed, p.bearing)?.let(cues::add)
    }

    /** Bound the on-screen trace even after hundreds of pauses. Carry gaps across skipped points. */
    private fun rememberPoint(here: GeoPoint, gap: Boolean, number: Int) {
        if (!gap && number > 1 && number % trailStep != 0) return
        if (trail.size >= 300) {
            trailStep = maxOf(trailStep, number / 150)
            trail = listOf(trail.first()) + trail.drop(1).chunked(2).map { pair ->
                pair.last().copy(newSegment = pair.any { it.newSegment })
            }
        }
        trail = trail + Breadcrumb(here, gap)
    }

    fun pause(now: Long, automatic: Boolean = false) {
        if (!automatic) auto?.onManualOverride()
        if (isPaused) return
        recorder.pause(Instant.ofEpochMilli(now))
        currentPulse = null
        recent.clear()
        cues.add(Cue.Paused)
    }

    fun resume(now: Long, automatic: Boolean = false) {
        if (!isPaused) return
        if (!automatic) auto?.onManualOverride()
        recorder.resume(Instant.ofEpochMilli(now))
        newSegment = count > 0
        resumeTime = now
        lastGoodFix = 0L
        cues.add(Cue.Resumed)
    }

    fun lap(now: Long) {
        if (!isPaused && count > 0 && recorder.snapshot(Instant.ofEpochMilli(now), false).lapMarks.lastOrNull()?.seq != lastSeq + 1) {
            recorder.lap(Instant.ofEpochMilli(now))
        }
    }

    fun readings(now: Long): Readings {
        val snapshot = recorder.snapshot(Instant.ofEpochMilli(now), includeSegments = false)
        val stats = snapshot.statistics
        val elapsed = stats.totalTime.inWholeMilliseconds
        if (!isPaused) directions.progress(stats.totalDistanceMeter, elapsed)?.let(cues::add)
        if (snapshot.lapMarks.size != markCount) {
            if (markCount > 0 && snapshot.lapCount > markCount) cues.add(Cue.Lap)
            marks = Json.encodeToString(snapshot.lapMarks)
            markCount = snapshot.lapMarks.size
        }
        val outing = initial.copy(
            stage = if (isPaused) Stage.PAUSED else Stage.RECORDING,
            elapsedMs = elapsed, movingMs = stats.movingTime.inWholeMilliseconds,
            distanceM = stats.totalDistanceMeter, ascentM = stats.elevationGainMeter,
            descentM = stats.elevationLossMeter, maxSpeedMs = stats.maxSpeedMeterPerSecond,
            pulseSum = pulseSum, pulseCount = pulseCount, maxPulse = maxPulse, count = count, marks = marks,
        )
        val locked = lastGoodFix > 0 && now - lastGoodFix in -2000L..20_000L
        val latest = recorder.latestPoint
        val speed = if (locked && !isPaused && latest != null) {
            if (latest.speed == 0.0) 0.0 else MetricsCalculator.smoothedSpeedKmh(recent)?.div(3.6)
        } else null
        val trace = latest?.latLong?.let {
            if (trail.lastOrNull()?.position == it) trail else trail + Breadcrumb(it, false)
        } ?: trail
        return Readings(
            outing, isAutoPaused, locked, accuracy, freshPulse(now), speed, latest?.altitude,
            snapshot.currentLapTimeMs, snapshot.currentLapDistanceM, snapshot.lapCount, snapshot.lastLapMs,
            directions.position, directions.offRoute, route, trace, latest?.bearing, now, routeBreaks,
        )
    }

    fun takeCues(): List<Cue> = cues.toList().also { cues.clear() }
    fun pendingPoints(): List<Fix> = pending.toList()
    fun committed() = pending.clear()
}
