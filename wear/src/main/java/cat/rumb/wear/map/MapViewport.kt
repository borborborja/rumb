package cat.rumb.wear.map

import cat.rumb.app.data.map.MapSource
import cat.rumb.app.data.map.TileMath
import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.wearlink.MapPack
import cat.rumb.wearlink.MapTile
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.min
import kotlin.math.round

/** Continuous coordinates avoid losing precision when a tile at high zoom is far from the origin. */
data class WorldPoint(val x: Double, val y: Double) {
    constructor(point: GeoPoint) : this(TileMath.worldX(point.longitude), TileMath.worldY(point.latitude))

    fun asGeoPoint() = GeoPoint(TileMath.latitude(y), TileMath.longitude(x))
    fun deltaX(origin: WorldPoint): Double = (x - origin.x).let { it - round(it) }

    fun tile(z: Int): MapTile {
        val n = 1 shl z
        return MapTile(z, floor((x - floor(x)) * n).toInt().coerceIn(0, n - 1), floor(y * n).toInt().coerceIn(0, n - 1))
    }

    companion object {
        fun center(tile: MapTile): WorldPoint {
            val n = 1 shl tile.zoom
            return WorldPoint((tile.x + .5) / n, (tile.y + .5) / n)
        }
    }
}

data class VisibleTile(val key: MapTile, val left: Float, val top: Float, val size: Float)

/** Width, height, drag deltas and tile size must all use the same units. */
data class MapViewport(
    val center: WorldPoint, val zoom: Int, val width: Float, val height: Float, val tileSize: Float,
) {
    init {
        require(zoom in 0..22 && tileSize > 0 && width > 0 && height > 0) { "Vista del mapa incorrecta" }
    }
    private val world = tileSize.toDouble() * (1 shl zoom)
    fun x(point: WorldPoint) = (width / 2 + point.deltaX(center) * world).toFloat()
    fun y(point: WorldPoint) = (height / 2 + (point.y - center.y) * world).toFloat()

    fun pan(dx: Float, dy: Float): WorldPoint {
        val x = center.x - dx / world
        return WorldPoint(x - floor(x), (center.y - dy / world).coerceIn(0.0, 1.0))
    }

    /** A wrapped column is canonical on disk, but its canvas location is in the unwrapped world. */
    fun visible(level: Int = zoom): List<VisibleTile> {
        if (level !in 0..22 || level > zoom + 1) return emptyList()
        val n = 1 shl level
        val size = world / n
        val left = center.x * n - width / (2 * size)
        val top = center.y * n - height / (2 * size)
        val xRange = floor(left).toInt() until ceil(left + width / size).toInt()
        val yRange = floor(top).toInt().coerceAtLeast(0) until ceil(top + height / size).toInt().coerceAtMost(n)
        return buildList {
            for (x in xRange) for (y in yRange) {
                val key = MapTile(level, Math.floorMod(x, n), y)
                add(VisibleTile(key, ((x - left) * size).toFloat(), ((y - top) * size).toFloat(), size.toFloat()))
            }
        }
    }

    companion object {
        /** Fit a course around the antimeridian without drawing a line across the entire world. */
        fun fit(points: List<WorldPoint>, usableTiles: Double): Pair<WorldPoint, Int>? {
            val start = points.firstOrNull() ?: return null
            val west = points.minOf { it.deltaX(start) }
            val east = points.maxOf { it.deltaX(start) }
            val north = points.minOf { it.y }
            val south = points.maxOf { it.y }
            val x = start.x + (west + east) / 2
            val center = WorldPoint(x - floor(x), (north + south) / 2)
            val extent = maxOf(east - west, south - north, 0.000001)
            return center to floor(log2(usableTiles / extent)).toInt().coerceIn(1, 18)
        }
    }
}

data class Layer(
    val archives: List<MapPack>,
    val online: MapSource?,
    val level: Int,
) {
    val source: MapSource? get() = online ?: archives.firstOrNull()?.info?.source?.let(MapSource::byId)
    val attribution: String get() = source?.attribution ?: archives.firstOrNull()?.info?.attribution.orEmpty()
    val signature: String = online?.id.orEmpty() + archives.joinToString { it.info.transfer }
    val empty: Boolean get() = online == null && archives.isEmpty()

    companion object {
        const val AUTO = "auto"
        const val OFFLINE = "offline"
        const val TRAIL = "trail"
        val sources = MapSource.entries.filter { !it.needsApiKey && it.kind == MapSource.Kind.RASTER }

        fun resolve(id: String, packs: List<MapPack>, center: WorldPoint, zoom: Int): Layer {
            if (id == TRAIL) return Layer(emptyList(), null, zoom)
            val chosen = sources.find { it.id == id }
            if (chosen != null) {
                return Layer(packs.filter { it.info.source == id }, chosen, min(zoom, chosen.maxZoom))
            }
            val explicit = packs.firstOrNull { it.info.key == id }
            val best = explicit ?: packs.filter { pack ->
                pack.levels.any { it in zoom - 4..zoom + 1 && center.tile(it) in pack.tiles }
            }.minByOrNull { pack ->
                pack.levels.minOf { if (center.tile(it) in pack.tiles) abs(zoom - it) else 100 }
            }
            if (best == null) {
                val source = if (id == AUTO) MapSource.OSM else null
                return Layer(emptyList(), source, min(zoom, source?.maxZoom ?: zoom))
            }
            // Merge adjacent sectors from the same provider in automatic mode, never mix providers.
            val matching = if (explicit == null && best.info.source != null) {
                packs.filter { it.info.source == best.info.source }
            } else listOf(best)
            val zooms = matching.flatMap { it.levels }.distinct()
            val nearest = zooms.filter { it <= zoom && matching.any { pack -> center.tile(it) in pack.tiles } }.maxOrNull()
                ?: zooms.filter { it <= zoom }.maxOrNull() ?: zooms.min()
            return Layer(matching, null, if (nearest < zoom - 4) zoom else nearest)
        }
    }
}

/** Open at an actual stored tile even if the package contains several disconnected regions. */
fun MapPack.focus(): WorldPoint {
    val detailed = tiles.filter { it.zoom == levels.last() }
    val midX = detailed.map { it.x }.average()
    val midY = detailed.map { it.y }.average()
    return WorldPoint.center(detailed.minBy { (it.x - midX) * (it.x - midX) + (it.y - midY) * (it.y - midY) })
}
