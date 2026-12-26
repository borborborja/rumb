package cat.rumb.wear.recording

import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.app.viewer.audio.AnnounceConfig
import cat.rumb.app.viewer.audio.AnnouncementScheduler
import cat.rumb.app.viewer.follow.FollowRouteEngine
import cat.rumb.app.viewer.follow.FollowState
import cat.rumb.app.viewer.follow.OffRouteAlerter
import cat.rumb.wear.data.Profile
import kotlin.math.roundToInt

sealed interface Cue {
    data class Turn(val left: Boolean, val meters: Int, val uTurn: Boolean = false) : Cue
    data class Progress(val splitPace: Double?) : Cue
    data object OffRoute : Cue
    data object BackOnRoute : Cue
    data object Finish : Cue
    data object Lap : Cue
    data object Paused : Cue
    data object Resumed : Cue
}

/** Keep the upcoming turn audible even when a kilometre and an automatic lap coincide. */
internal fun List<Cue>.nextCue(current: Cue?, voice: Boolean): Cue? {
    firstOrNull { it is Cue.Turn || it == Cue.OffRoute || it == Cue.Finish || it == Cue.BackOnRoute }?.let { return it }
    firstOrNull { it == Cue.Paused || it == Cue.Resumed }?.let { return it }
    if (current is Cue.Turn || current == Cue.OffRoute || current == Cue.Finish) return null
    if (voice) firstOrNull { it is Cue.Progress }?.let { return it }
    return firstOrNull { it == Cue.Lap } ?: firstOrNull()
}

/** Independent distance/time announcements, turn alerts and off-course hysteresis. */
class Guidance(private val profile: Profile, route: List<GeoPoint>, segmentStarts: Set<Int> = emptySet()) {
    private val navigation = route.takeIf { it.size > 1 }?.let { FollowRouteEngine(it, segmentStarts = segmentStarts) }
    private val deviation = OffRouteAlerter()
    private val announcements = AnnouncementScheduler(
        AnnounceConfig(
            byDistance = profile.everyMeters > 0, distanceStepKm = profile.everyMeters / 1000.0,
            byTime = profile.everyMinutes > 0, timeStepMin = profile.everyMinutes,
        ),
    )
    private var warned = -1
    private var instructed = -1
    private var finished = false
    private var approached = false
    var offRoute = false
        private set
    var position: FollowState? = null
        private set

    fun restore(distanceM: Double, elapsedMs: Long) = announcements.restore(distanceM / 1000.0, elapsedMs / 1000)

    fun progress(distanceM: Double, elapsedMs: Long): Cue.Progress? {
        val triggers = announcements.update(distanceM / 1000.0, elapsedMs / 1000)
        return triggers.firstOrNull()?.let { Cue.Progress(it.splitPaceMinPerKm) }
    }

    fun navigate(point: GeoPoint, speedMs: Double, bearing: Double? = null): Cue? {
        val engine = navigation ?: return null
        val heading = bearing?.takeIf { it.isFinite() && speedMs >= 1.0 }
        val state = engine.update(point, position?.progressMeters, heading) ?: return null
        position = state
        when (deviation.update(state.offRouteMeters, profile.deviationMeters)) {
            OffRouteAlerter.Event.ENTERED -> {
                offRoute = true
                return Cue.OffRoute
            }
            OffRouteAlerter.Event.EXITED -> {
                offRoute = false
                return Cue.BackOnRoute
            }
            OffRouteAlerter.Event.NONE -> Unit
        }
        if (offRoute || finished) return null
        if (state.remainingKm >= 0.015) approached = true
        if (approached && state.remainingKm < 0.015 && state.progressMeters > engine.totalMeters * 0.9) {
            finished = true
            return Cue.Finish
        }
        if (!profile.turnWarnings) return null
        val turn = state.nextTurn ?: return null
        val now = (speedMs * 3).coerceIn(12.0, 35.0)
        val ahead = (speedMs * 15).coerceIn(55.0, 180.0)
        return when {
            turn.distanceM <= now && instructed != turn.index -> {
                instructed = turn.index
                warned = turn.index
                Cue.Turn(turn.left, 0, turn.uTurn)
            }
            turn.distanceM <= ahead && warned != turn.index -> {
                warned = turn.index
                Cue.Turn(turn.left, (turn.distanceM / 5).roundToInt() * 5, turn.uTurn)
            }
            else -> null
        }
    }
}
