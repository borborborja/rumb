package cat.rumb.wear.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.wear.recording.Breadcrumb
import kotlin.math.cos
import kotlin.math.min

/** Local north-up projection. Longitudes are unwrapped relative to the first point. */
internal class Projection(origin: GeoPoint) {
    private val base = origin
    private val scale = cos(Math.toRadians(origin.latitude))
    fun map(p: GeoPoint): Offset {
        val delta = (p.longitude - base.longitude + 540.0) % 360.0 - 180.0
        return Offset((delta * scale * 111195).toFloat(), ((base.latitude - p.latitude) * 111195).toFloat())
    }
}

@Composable
fun TrailPlot(
    trail: List<Breadcrumb>,
    modifier: Modifier,
    route: List<GeoPoint> = emptyList(),
    bearing: Double? = null,
    local: Boolean = false,
    routeBreaks: Set<Int> = emptySet(),
) {
    val origin = route.firstOrNull() ?: trail.firstOrNull()?.position ?: return
    val projection = remember(origin) { Projection(origin) }
    val (course, breaks) = remember(route, routeBreaks, origin) {
        val step = (route.size / 1000).coerceAtLeast(1)
        val points = mutableListOf<Offset>()
        val markers = mutableSetOf<Int>()
        route.forEachIndexed { i, p ->
            if (i in routeBreaks) markers.add(points.size)
            if (i % step == 0 || i == route.lastIndex || i in routeBreaks) points.add(projection.map(p))
        }
        points to markers
    }
    val path = remember(trail, origin) { trail.map { projection.map(it.position) } }
    val all = remember(course, path) { course + path }
    Canvas(modifier) {
        val left = all.minOf { it.x }
        val right = all.maxOf { it.x }
        val top = all.minOf { it.y }
        val bottom = all.maxOf { it.y }
        val focus = if (local) path.lastOrNull() else null
        val middle = focus ?: Offset((left + right) / 2, (top + bottom) / 2)
        val inset = 13.dp.toPx()
        val zoom = if (focus != null) size.minDimension / 240f else min(
            (size.width - 2 * inset) / (right - left).coerceAtLeast(10f),
            (size.height - 2 * inset) / (bottom - top).coerceAtLeast(10f),
        )
        fun screen(p: Offset) = center + (p - middle) * zoom
        fun polyline(positions: List<Offset>, color: Color, recorded: Boolean) {
            if (positions.isEmpty()) return
            val line = Path()
            for ((i, position) in positions.withIndex()) {
                val p = screen(position)
                val gap = if (recorded) trail[i].newSegment else i in breaks
                if (i == 0 || gap) line.moveTo(p.x, p.y) else line.lineTo(p.x, p.y)
            }
            drawPath(line, color, style = Stroke(
                width = if (recorded) 3.dp.toPx() else 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round,
            ))
        }
        clipRect {
            polyline(course, Sky.copy(alpha = 0.75f), false)
            polyline(path, Mint, true)
            drawCircle(Snow, 3.dp.toPx(), screen(all.first()))
            course.lastOrNull()?.let { drawCircle(Sun, 4.dp.toPx(), screen(it)) }
            path.lastOrNull()?.let { end ->
                val p = screen(end)
                drawCircle(Color.Black, 6.dp.toPx(), p)
                drawCircle(Snow, 4.dp.toPx(), p)
                if (bearing != null && bearing.isFinite()) {
                    rotate(bearing.toFloat(), p) {
                        val arrow = Path().apply {
                            moveTo(p.x, p.y - 12.dp.toPx())
                            lineTo(p.x - 4.dp.toPx(), p.y - 6.dp.toPx())
                            lineTo(p.x + 4.dp.toPx(), p.y - 6.dp.toPx())
                            close()
                        }
                        drawPath(arrow, Snow)
                    }
                }
            }
        }
    }
}
