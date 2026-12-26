package cat.rumb.app.viewer.follow

import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.app.viewer.hud.MetricsCalculator
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** The next sharp turn ahead on the followed route. */
data class NextTurn(val index: Int, val distanceM: Double, val left: Boolean, val uTurn: Boolean = false)

data class FollowState(
    val offRouteMeters: Double,
    val remainingKm: Double,
    val bearingToRouteDeg: Double?,
    val nearestIndex: Int,
    /** Distance (m) along the route to the next sharp turn ahead, or null if none. */
    val distanceToNextTurnM: Double? = null,
    /** Next turn ahead with its direction, or null when the route is straight to the end. */
    val nextTurn: NextTurn? = null,
    /** Distance (m) traveled along the route up to the nearest point (ghost-race progress). */
    val progressMeters: Double = 0.0,
    /** North-up bearing to the projection on the route, as distinct from the next vertex. */
    val returnBearingDeg: Double? = null,
) {
    fun isOffRoute(thresholdMeters: Double = 40.0) = offRouteMeters > thresholdMeters
}

/**
 * Breadcrumb navigation against a preloaded route. Derives remaining distance, lateral deviation
 * and the bearing to the next vertex from the nearest point on the route polyline.
 */
class FollowRouteEngine(
    route: List<GeoPoint>,
    elevations: List<Double?> = emptyList(),
    segmentStarts: Set<Int> = emptySet(),
) {

    val points: List<GeoPoint> = route
    private val cumulative: DoubleArray = DoubleArray(route.size)
    private val breakBefore = BooleanArray(route.size) { it in segmentStarts }
    private val section = IntArray(route.size)
    val totalMeters: Double

    /** Elevation samples (m) aligned to [points], for the HUD elevation profile. Empty if unknown. */
    val elevationProfile: List<Float> =
        if (elevations.size == route.size && elevations.any { it != null }) {
            elevations.map { (it ?: 0.0).toFloat() }
        } else {
            emptyList()
        }

    /** Route vertices where the heading changes sharply (turns / junctions), ascending. */
    private val turnIndices: List<Int>

    /** Signed heading change per turn vertex (negative = left), aligned with [turnIndices]. */
    private val turnDeltas: List<Double>

    init {
        var acc = 0.0
        for (i in 1 until route.size) {
            if (!breakBefore[i]) acc += MetricsCalculator.distanceMeters(route[i - 1], route[i])
            cumulative[i] = acc
        }
        totalMeters = acc

        val turns = ArrayList<Int>()
        val deltas = ArrayList<Double>()
        // Compare headings over a short baseline on each side. Adjacent GPS samples can be
        // closer than their horizontal accuracy, giving spurious left/right instructions.
        var start = 0
        while (start < route.size) {
            var end = start
            while (end < route.lastIndex && !breakBefore[end + 1]) end++
            section.fill(start, start, end + 1)
            var before = start
            var after = start
            var cluster = -1
            for (i in start + 1 until end) {
                while (before + 1 < i && cumulative[i] - cumulative[before + 1] >= BASELINE_M) before++
                after = maxOf(after, i + 1)
                while (after < end && cumulative[after] - cumulative[i] < BASELINE_M) after++
                if (cumulative[i] - cumulative[before] < 4 || cumulative[after] - cumulative[i] < 4) continue
                val b1 = MetricsCalculator.bearing(route[before], route[i])
                val b2 = MetricsCalculator.bearing(route[i], route[after])
                val signed = ((b2 - b1 + 540.0) % 360.0) - 180.0
                if (abs(signed) <= TURN_DEG) continue
                // A corner spans several vertices in a dense trace. Keep the sharpest one.
                if (cluster >= 0 && cumulative[i] - cumulative[cluster] < BASELINE_M * 1.5) {
                    if (abs(signed) > abs(deltas.last())) {
                        turns[turns.lastIndex] = i
                        deltas[deltas.lastIndex] = signed
                    }
                } else {
                    cluster = i
                    turns.add(i)
                    deltas.add(signed)
                }
            }
            start = end + 1
        }
        turnIndices = turns
        turnDeltas = deltas
    }

    /** Project onto each leg. A sparse GPX can have kilometres between adjacent vertices. */
    fun update(current: GeoPoint, priorProgressM: Double? = null, headingDeg: Double? = null): FollowState? {
        if (points.isEmpty()) return null
        if (points.size == 1) {
            return FollowState(MetricsCalculator.distanceMeters(current, points.first()), 0.0, null, 0)
        }
        val lonScale = LAT_SCALE * cos(Math.toRadians(current.latitude))
        val heading = headingDeg?.let(Math::toRadians)
        val east = heading?.let(::sin) ?: 0.0
        val north = heading?.let(::cos) ?: 0.0
        var bestScore = Double.POSITIVE_INFINITY
        var bestSquared = Double.POSITIVE_INFINITY
        var closestEast = 0.0
        var closestNorth = 0.0
        var progress = 0.0
        var nearest = 0
        var ahead = 1
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val ax = longitudeDelta(a.longitude - current.longitude) * lonScale
            val ay = (a.latitude - current.latitude) * LAT_SCALE
            // End the previous segment at a instead of projecting onto a fictional connector.
            val dx = if (breakBefore[i]) 0.0 else longitudeDelta(b.longitude - a.longitude) * lonScale
            val dy = if (breakBefore[i]) 0.0 else (b.latitude - a.latitude) * LAT_SCALE
            val norm = dx * dx + dy * dy
            val fraction = if (norm < 1e-8) 0.0 else (-(ax * dx + ay * dy) / norm).coerceIn(0.0, 1.0)
            val x = ax + fraction * dx
            val y = ay + fraction * dy
            val squared = x * x + y * y
            val along = cumulative[i - 1] + fraction * (cumulative[i] - cumulative[i - 1])
            // At crossings prefer continuity within GPS error. On an out-and-back course the
            // two legs overlap exactly, so use the travel direction near the turnaround.
            val jump = priorProgressM != null && abs(along - priorProgressM) > 85.0
            val backwards = dx * east + dy * north < -0.1
            val score = squared + (if (jump) 100 else 0) + (if (backwards) 16 else 0)
            val tied = abs(score - bestScore) < 1e-6
            val nearerProgress = priorProgressM != null &&
                abs(along - priorProgressM) < abs(progress - priorProgressM)
            if (score < bestScore && !tied || tied && nearerProgress) {
                bestScore = score
                bestSquared = squared
                closestEast = x
                closestNorth = y
                progress = along
                nearest = if (fraction < 0.5) i - 1 else i
                ahead = if (fraction >= 1.0 && i < points.lastIndex) i + 1 else i
            }
        }
        if (breakBefore.last()) {
            val distance = MetricsCalculator.distanceMeters(current, points.last())
            if (distance * distance < bestSquared) {
                bestSquared = distance * distance
                closestEast = longitudeDelta(points.last().longitude - current.longitude) * lonScale
                closestNorth = (points.last().latitude - current.latitude) * LAT_SCALE
                nearest = points.lastIndex
                ahead = nearest
                progress = totalMeters
            }
        }
        val turnPos = turnIndices.binarySearch(ahead).let { if (it < 0) -it - 1 else it }
        val next = turnIndices.getOrNull(turnPos)?.takeIf { section[it] == section[nearest] }?.let { index ->
            val delta = turnDeltas[turnPos]
            NextTurn(index, (cumulative[index] - progress).coerceAtLeast(0.0), delta < 0, abs(delta) >= 155)
        }
        val target = points[if (section[ahead] == section[nearest]) ahead else nearest]
        return FollowState(
            offRouteMeters = kotlin.math.sqrt(bestSquared),
            remainingKm = (totalMeters - progress).coerceAtLeast(0.0) / 1000.0,
            bearingToRouteDeg = if (target != current) MetricsCalculator.bearing(current, target) else null,
            nearestIndex = nearest,
            distanceToNextTurnM = next?.distanceM,
            nextTurn = next,
            progressMeters = progress,
            returnBearingDeg = if (bestSquared < 1.0) null
                else (Math.toDegrees(atan2(closestEast, closestNorth)) + 360) % 360,
        )
    }

    private fun longitudeDelta(value: Double): Double = when {
        value > 180.0 -> value - 360.0
        value < -180.0 -> value + 360.0
        else -> value
    }

    companion object {
        private const val LAT_SCALE = 6_371_000.0 * Math.PI / 180.0
        private const val BASELINE_M = 12.0
        /** Heading change (deg) above which a route vertex counts as a turn/junction. */
        private const val TURN_DEG = 35.0
    }
}
