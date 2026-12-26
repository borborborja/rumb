package cat.rumb.app.wear

import android.database.sqlite.SQLiteDatabase
import cat.rumb.app.data.map.BoundingBox
import cat.rumb.app.data.map.MapSource
import cat.rumb.app.data.map.OfflineMap
import cat.rumb.app.data.map.OfflineSector
import cat.rumb.app.data.map.RouteCoverageCalculator
import cat.rumb.app.data.map.TileMath
import cat.rumb.app.data.map.TileRange
import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.wearlink.MapInfo
import cat.rumb.wearlink.MapPack
import cat.rumb.wearlink.MapTile
import cat.rumb.wearlink.RasterImage
import java.io.File
import java.util.UUID

/** Null bounds mean the whole archive. An empty route must never select the whole archive. */
internal data class MapWindow(
    val boxes: List<BoundingBox>? = null,
    val minZoom: Int = 0,
    val maxZoom: Int = 22,
) {
    fun ranges(zoom: Int): List<TileRange?> =
        boxes?.map { TileMath.tileRangeForBbox(it, zoom) }?.distinct() ?: listOf(null)

    companion object {
        fun sector(area: OfflineSector) = MapWindow(listOf(area.bbox), area.minZoom, area.maxZoom)
        fun route(points: List<GeoPoint>) = MapWindow(
            RouteCoverageCalculator.corridorBoxes(points, chunkKm = 2.0, marginDeg = 0.006)
                .filter { it.isValid }.distinct(),
        )
    }
}

internal fun OfflineMap.canSend(): Boolean = sourceId == null ||
    MapSource.entries.any { it.id == sourceId && it.offlineAllowed && !it.needsApiKey }

internal fun OfflineMap.watchKey(sectorId: String?, routeId: Long?): String {
    val scope = "${File(path).name}|${sectorId.orEmpty()}|${routeId ?: 0L}"
    return UUID.nameUUIDFromBytes(scope.toByteArray()).toString()
}

internal data class ZoomChoice(val min: Int, val max: Int, val count: Int, val bytes: Long)

/** Keep whole zoom levels. Never silently omit the last part of a route to meet a size limit. */
internal class MapPlan {
    val sizes = linkedMapOf<MapTile, Int>()
    val choices = mutableListOf<ZoomChoice>()
    private var bytes = 0L
    var limited = false
        private set

    fun add(tile: MapTile, length: Long): Boolean {
        if (tile in sizes) return true
        if (length !in 1..MapPack.MAX_TILE_BYTES.toLong() || !MapPack.fits(sizes.size + 1, bytes + length)) {
            limited = true
            return false
        }
        sizes[tile] = length.toInt()
        bytes += length
        return true
    }

    fun finishLevel(zoom: Int) {
        if (limited) {
            sizes.keys.removeAll { it.zoom == zoom }
        } else if (sizes.isNotEmpty() && choices.lastOrNull()?.count != sizes.size) {
            choices += ZoomChoice(sizes.keys.first().zoom, zoom, sizes.size, bytes)
        }
    }
}

/** Read the registered MBTiles in place. No network request and no write access to the original. */
internal class MapExport(private val map: OfflineMap, private val window: MapWindow) {
    init { require(map.canSend()) { "Aquest mapa no es pot transferir" } }

    fun plan(check: () -> Unit = {}): MapPlan = open().use { db ->
        val plan = MapPlan()
        for (z in window.minZoom.coerceAtLeast(0)..window.maxZoom.coerceAtMost(22)) {
            for (range in window.ranges(z)) {
                check()
                val filter = if (range == null) "" else
                    " AND tile_column BETWEEN ${range.xMin} AND ${range.xMax}" +
                        " AND tile_row BETWEEN ${TileMath.xyzToTmsRow(range.yMax, z)} AND ${TileMath.xyzToTmsRow(range.yMin, z)}"
                db.rawQuery(
                    "SELECT tile_column, tile_row, length(tile_data) FROM tiles WHERE zoom_level = $z" +
                        "$filter LIMIT ${MapPack.MAX_TILES + 1}", null,
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val x = cursor.getInt(0)
                        val y = TileMath.xyzToTmsRow(cursor.getInt(1), z)
                        if (!plan.add(MapTile(z, x, y), cursor.getLong(2))) break
                    }
                }
                if (plan.limited) break
            }
            plan.finishLevel(z)
            if (plan.limited) break
        }
        plan
    }

    fun write(
        file: File,
        plan: MapPlan,
        key: String,
        transfer: String,
        created: Long,
        label: String,
        check: () -> Unit = {},
    ) = open().use { db ->
        require(!plan.limited && plan.sizes.isNotEmpty()) { "Cal triar una àrea més petita" }
        val attribution = if (map.sourceId != null) MapSource.byId(map.sourceId).attribution else
            runCatching {
                db.rawQuery("SELECT substr(value,1,512) FROM metadata WHERE name='attribution' LIMIT 1", null)
                    .use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull().orEmpty().replace(Regex("<[^>]+>"), "").trim()
        val info = MapInfo(key, transfer, created, label.take(120), map.sourceId, attribution)
        MapPack.write(file, info, plan.sizes) { tile ->
            check()
            val args = arrayOf(tile.zoom.toString(), tile.x.toString(), TileMath.xyzToTmsRow(tile.y, tile.zoom).toString())
            db.rawQuery(
                "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=? " +
                    "AND length(tile_data)<=${MapPack.MAX_TILE_BYTES} LIMIT 1", args,
            ).use { cursor ->
                require(cursor.moveToFirst()) { "Ja no hi ha aquesta tessel·la" }
                cursor.getBlob(0).also { require(RasterImage.supported(it)) { "Imatge de mapa no compatible" } }
            }
        }
    }

    private fun open() = SQLiteDatabase.openDatabase(
        map.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
    )
}
