package cat.rumb.wear.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.wear.compose.material3.Text
import cat.rumb.app.data.map.MapSource
import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.wear.R
import cat.rumb.wear.map.Layer
import cat.rumb.wear.map.MapViewport
import cat.rumb.wear.map.TileLoader
import cat.rumb.wear.map.WorldPoint
import cat.rumb.wear.recording.Breadcrumb
import cat.rumb.wearlink.MapPack
import cat.rumb.wearlink.MapTile
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val TileWidth = 164.dp

internal data class MapTrack(
    val trail: List<Breadcrumb> = emptyList(),
    val route: List<GeoPoint> = emptyList(),
    val breaks: Set<Int> = emptySet(),
    val position: GeoPoint? = trail.lastOrNull()?.position,
    val bearing: Double? = null,
) {
    val anchor: GeoPoint? get() = position ?: route.firstOrNull() ?: trail.firstOrNull()?.position
}

private data class Vertex(val world: WorldPoint, val gap: Boolean)

/** A single projection for the raster, course, current track and position marker. */
@Composable
internal fun RasterMap(
    center: WorldPoint,
    zoom: Int,
    selection: String,
    packs: List<MapPack>,
    track: MapTrack,
    modifier: Modifier,
    compact: Boolean = false,
) {
    val trail = remember(track.trail) { track.trail.map { Vertex(WorldPoint(it.position), it.newSegment) } }
    val course = remember(track.route, track.breaks) {
        val step = (track.route.size / 2000).coerceAtLeast(1)
        track.route.mapIndexedNotNull { i, point ->
            if (i % step == 0 || i == track.route.lastIndex || i in track.breaks || i + 1 in track.breaks) {
                Vertex(WorldPoint(point), i in track.breaks)
            } else null
        }
    }
    val layer = remember(selection, packs, center, zoom) { Layer.resolve(selection, packs, center, zoom) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val context = LocalContext.current
    val loader = remember { TileLoader.get(context) }
    BoxWithConstraints(modifier.clipToBounds().background(Color(0xFF101A20))) {
        if (constraints.maxWidth <= 0 || constraints.maxHeight <= 0) return@BoxWithConstraints
        val view = MapViewport(
            center, zoom, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(),
            with(androidx.compose.ui.platform.LocalDensity.current) { TileWidth.toPx() },
        )
        val cells = if (layer.empty) emptyList() else view.visible(layer.level)
        val keys = cells.map { it.key }.distinct()
        val bitmaps = remember(layer.signature) { mutableStateMapOf<MapTile, ImageBitmap?>() }
        val visible = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
        LaunchedEffect(layer.signature, keys, visible) {
            bitmaps.keys.toList().filterNot { it in keys }.forEach { bitmaps.remove(it) }
            if (!visible || keys.isEmpty()) return@LaunchedEffect
            // Coalesce rapid pan/rotary changes and keep loaded tiles in place during a GPS tick.
            if (layer.online != null) delay(155)
            do {
                coroutineScope {
                    keys.filter { bitmaps[it] == null }.forEach { tile ->
                        launch { bitmaps[tile] = loader.load(layer, tile)?.asImageBitmap() }
                    }
                }
                if (layer.online == null || keys.all { bitmaps[it] != null }) break
                delay(30_000)
            } while (true)
        }

        Canvas(Modifier.fillMaxSize()) {
            cells.forEach { cell ->
                val bitmap = bitmaps[cell.key] ?: return@forEach
                val x = cell.left.roundToInt()
                val y = cell.top.roundToInt()
                drawImage(
                    bitmap, dstOffset = IntOffset(x, y),
                    dstSize = IntSize((cell.left + cell.size).roundToInt() - x, (cell.top + cell.size).roundToInt() - y),
                )
            }
            if (cells.any { bitmaps[it.key] != null }) drawRect(Color.Black.copy(alpha = 0.10f))
            line(course, view, Color(0xFF63B8FF), 3.8f)
            line(trail, view, Mint, 3f)
            (course.firstOrNull() ?: trail.firstOrNull())?.let { dot(view.screen(it.world), Snow, 3f) }
            course.lastOrNull()?.let { dot(view.screen(it.world), Sun, 4f) }
            track.position?.let { position ->
                val point = view.screen(WorldPoint(position))
                dot(point, Snow, 5f)
                drawCircle(Color(0xFF007D68), 2.8.dp.toPx(), point)
                track.bearing?.takeIf { it.isFinite() }?.let { heading ->
                    rotate(heading.toFloat(), point) {
                        val arrow = Path().apply {
                            moveTo(point.x, point.y - 14.dp.toPx())
                            lineTo(point.x - 4.dp.toPx(), point.y - 7.dp.toPx())
                            lineTo(point.x + 4.dp.toPx(), point.y - 7.dp.toPx())
                            close()
                        }
                        drawPath(arrow, Color.Black, style = Stroke(2.dp.toPx()))
                        drawPath(arrow, Snow)
                    }
                }
            }
        }
        val credit = when {
            keys.any { bitmaps[it] != null } -> layer.shortCredit()
            selection == Layer.TRAIL -> ""
            keys.all { it in bitmaps } -> stringResource(R.string.map_no_tiles)
            else -> ""
        }
        if (credit.isNotEmpty()) {
            Text(
                credit, color = Color.White, fontSize = if (compact) 9.sp else 10.sp, lineHeight = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (compact) 1.dp else maxHeight * .074f)
                    .widthIn(max = maxWidth * if (compact) .9f else .62f)
                    .background(Color(0xD0000000), RoundedCornerShape(6.dp)).padding(horizontal = 4.dp),
            )
        }
    }
}

private fun Layer.shortCredit(): String = when (source) {
    MapSource.OSM -> "© OpenStreetMap"
    MapSource.IGN_MTN -> "© IGN España"
    MapSource.ICGC_ORTO_HIBRIDA -> "© ICGC · © OSM"
    MapSource.OPENTOPOMAP -> "© OpenTopoMap · © OSM"
    MapSource.CYCLOSM -> "© CyclOSM · © OSM"
    MapSource.ESRI_IMAGERY -> "© Esri · Maxar · Earthstar"
    null -> attribution.ifBlank { archives.firstOrNull()?.info?.name.orEmpty() }
    else -> "© ICGC"
}

private fun MapViewport.screen(p: WorldPoint) = Offset(x(p), y(p))

private fun DrawScope.dot(point: Offset, color: Color, radius: Float) {
    drawCircle(Color(0xFF07232B), (radius + 1.7f).dp.toPx(), point)
    drawCircle(color, radius.dp.toPx(), point)
}

private fun DrawScope.line(vertices: List<Vertex>, view: MapViewport, color: Color, weight: Float) {
    if (vertices.isEmpty()) return
    val path = Path()
    var previous: Offset? = null
    vertices.forEach { vertex ->
        val p = view.screen(vertex.world)
        val before = previous
        // Do not connect separate GPX segments or opposite sides of the world after a wrap.
        if (before == null || vertex.gap || kotlin.math.abs(p.x - before.x) > view.tileSize * (1 shl view.zoom) / 2) {
            path.moveTo(p.x, p.y)
        } else path.lineTo(p.x, p.y)
        previous = p
    }
    fun stroke(width: Float) = Stroke(width = width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(path, Color(0xD0071924), style = stroke(weight + 2.6f))
    drawPath(path, color, style = stroke(weight))
}
