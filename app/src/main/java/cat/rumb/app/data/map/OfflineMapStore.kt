package cat.rumb.app.data.map

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** One downloaded area within a merged per-type offline map. */
@Serializable
data class OfflineSector(
    val id: String,
    /** [west, south, east, north]. */
    val bounds: List<Double>,
    val minZoom: Int,
    val maxZoom: Int,
    val tileCount: Long,
    val createdAt: Long,
) {
    val bbox: BoundingBox get() = BoundingBox(bounds[0], bounds[1], bounds[2], bounds[3])

    companion object {
        fun idOf(bbox: BoundingBox, minZoom: Int, maxZoom: Int): String =
            "${bbox.west},${bbox.south},${bbox.east},${bbox.north}@$minZoom-$maxZoom"
    }
}

@Serializable
data class OfflineMap(
    val name: String,
    val path: String,
    val attribution: String = "© ICGC / © OpenStreetMap contributors",
    /** Coverage bounds [west, south, east, north] to frame the viewer on; null if unknown. */
    val bounds: List<Double>? = null,
    /** Map source id (see MapSource) of the downloaded tiles; null for imported/legacy files. */
    val sourceId: String? = null,
    /** Individual downloaded areas merged into this archive. Empty for imported/legacy files. */
    val sectors: List<OfflineSector> = emptyList(),
) {
    /** Base-map id used in ViewerPreferences to select this offline map. */
    val selectionId: String get() = "$OFFLINE_PREFIX$path"

    companion object {
        const val OFFLINE_PREFIX = "offline:"
    }
}

/**
 * Manages imported MBTiles archives (offline OSM/ICGC tiles). Files are copied into the app's
 * private storage; MapLibre reads them via the `mbtiles://` scheme (see [MapStyleFactory]).
 * Get the official ICGC MBTiles from https://visors.icgc.cat/appdownloads/ (CC-BY © ICGC).
 */
class OfflineMapStore private constructor(private val context: Context) {

    private val prefs = context.getSharedPreferences("offline_maps", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val dir = File(context.filesDir, "mbtiles").apply { mkdirs() }

    private val serializer = ListSerializer(OfflineMap.serializer())

    fun list(): List<OfflineMap> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
            .filter { File(it.path).exists() }
    }

    fun bySelectionId(selectionId: String): OfflineMap? =
        list().firstOrNull { it.selectionId == selectionId }

    fun byPath(path: String): OfflineMap? = list().firstOrNull { it.path == path }

    /** The map already downloaded for [sourceId] (so new sectors accumulate into the same archive). */
    fun bySourceId(sourceId: String): OfflineMap? = list().firstOrNull { it.sourceId == sourceId }

    /**
     * Sectors of [map], synthesizing a single "legacy" sector for old records that predate per-sector
     * tracking (they only carried one overall bounds). Lets the sector viewer work on old downloads.
     */
    fun sectorsOf(map: OfflineMap): List<OfflineSector> {
        if (map.sectors.isNotEmpty()) return map.sectors
        val b = map.bounds ?: return emptyList()
        if (b.size != 4) return emptyList()
        val bbox = BoundingBox(b[0], b[1], b[2], b[3])
        return listOf(
            OfflineSector(
                id = OfflineSector.idOf(bbox, LEGACY_MIN_ZOOM, LEGACY_MAX_ZOOM),
                bounds = b,
                minZoom = LEGACY_MIN_ZOOM,
                maxZoom = LEGACY_MAX_ZOOM,
                tileCount = TileMath.tileCount(bbox, LEGACY_MIN_ZOOM, LEGACY_MAX_ZOOM),
                createdAt = 0L,
            ),
        )
    }

    /** Registers/merges a freshly-downloaded [sector] into the per-type archive at [path]. */
    fun addSector(sourceId: String, name: String, attribution: String, path: String, sector: OfflineSector) {
        val existing = byPath(path)
        val sectors = (existing?.sectors.orEmpty().filterNot { it.id == sector.id }) + sector
        val map = OfflineMap(
            name = name,
            path = path,
            attribution = attribution,
            bounds = unionBounds(sectors),
            sourceId = sourceId,
            sectors = sectors,
        )
        mutate { it.filterNot { m -> m.path == path } + map }
        writeUnionMetadata(map)
    }

    /**
     * Rewrites the archive's mbtiles `metadata` to span the union of all its sectors. MapLibre reads
     * bounds/min-max zoom from that table to decide which tiles to request; since every sector of a
     * map type accumulates into one archive and each download only wrote its own window, previously
     * downloaded areas would fall outside the advertised bounds and render blank. This restores them.
     */
    private fun writeUnionMetadata(map: OfflineMap) {
        val sectors = map.sectors
        val bounds = unionBounds(sectors) ?: return
        val bbox = BoundingBox(bounds[0], bounds[1], bounds[2], bounds[3])
        val minZoom = sectors.minOf { it.minZoom }
        val maxZoom = sectors.maxOf { it.maxZoom }
        runCatching {
            val file = File(map.path)
            if (file.exists()) {
                MbtilesWriter(file).use { it.writeMetadata(map.name, bbox, minZoom, maxZoom, map.attribution) }
            }
        }
    }

    /** Removes [sector] from [map]: prunes its exclusive tiles and updates metadata (or deletes all). */
    fun deleteSector(map: OfflineMap, sector: OfflineSector) {
        val remaining = sectorsOf(map).filterNot { it.id == sector.id }
        if (remaining.isEmpty()) { delete(map); return }
        // Prune tiles that belong only to the removed sector (keep those shared with survivors).
        runCatching {
            val toDelete = OfflineTiles.tilesToDelete(sector, remaining)
            if (toDelete.isNotEmpty() && File(map.path).exists()) {
                MbtilesWriter(File(map.path)).use { w ->
                    w.batch { toDelete.forEach { (z, x, y) -> w.deleteTile(z, x, y) } }
                }
            }
        }
        val updated = map.copy(bounds = unionBounds(remaining), sectors = remaining)
        mutate { it.filterNot { m -> m.path == map.path } + updated }
        writeUnionMetadata(updated)
    }

    fun unionBounds(sectors: List<OfflineSector>): List<Double>? {
        if (sectors.isEmpty()) return null
        val w = sectors.minOf { it.bounds[0] }
        val s = sectors.minOf { it.bounds[1] }
        val e = sectors.maxOf { it.bounds[2] }
        val n = sectors.maxOf { it.bounds[3] }
        return listOf(w, s, e, n)
    }

    /** Older SAF imports used an opaque provider id. Display the embedded title where available.
     * The old selection id and registry stay intact, including when a legacy file has no metadata. */
    suspend fun forPicker(): List<OfflineMap> = withContext(Dispatchers.IO) {
        list().map { map ->
            if (map.sourceId != null || !map.name.matches(opaqueId)) map
            else archiveTitle(File(map.path))?.let { map.copy(name = it) } ?: map
        }
    }

    /** A provider's display name is a label, never a storage path. An interrupted or duplicate
     * import must not overwrite an existing archive, including a generated per-source map. */
    fun import(resolver: ContentResolver, uri: Uri, fallback: String): OfflineMap {
        val label = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
            }
        }.getOrNull()
        val dest = File.createTempFile("import-", ".mbtiles", dir)
        try {
            resolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "No es pot obrir el mapa" }
                dest.outputStream().use { input.copyTo(it) }
            }
            require(dest.length() > 0) { "El mapa és buit" }
            val name = mapLabel(label) ?: archiveTitle(dest) ?: mapLabel(uri.lastPathSegment) ?: fallback
            return synchronized(LOCK) {
                val maps = list()
                val unique = uniqueMapName(name, maps.map { it.name }.toSet())
                val map = OfflineMap(name = unique, path = dest.absolutePath)
                save(maps + map)
                map
            }
        } catch (e: Exception) {
            dest.delete()
            throw e
        }
    }

    private fun archiveTitle(file: File): String? = runCatching {
        SQLiteDatabase.openDatabase(
            file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
        ).use { db ->
            db.rawQuery("SELECT substr(value,1,120) FROM metadata WHERE name='name' LIMIT 1", null).use {
                if (it.moveToFirst()) mapLabel(it.getString(0)) else null
            }
        }
    }.getOrNull()

    /** Directory where generated/imported MBTiles live. */
    val mbtilesDir: File get() = dir

    /** Registers an already-written MBTiles (e.g. from an area download). */
    fun register(map: OfflineMap) {
        mutate { it.filterNot { m -> m.path == map.path } + map }
    }

    fun delete(map: OfflineMap) {
        runCatching { File(map.path).delete() }
        mutate { it.filterNot { m -> m.path == map.path } }
    }

    private fun save(maps: List<OfflineMap>) {
        prefs.edit().putString(KEY, json.encodeToString(serializer, maps)).apply()
    }

    /**
     * Atomic read-modify-write of the map list. [get] returns a fresh instance per call, so the lock
     * is process-wide (companion) to serialize the worker's addSector against a UI import/delete and
     * prevent a lost update clobbering the list.
     */
    private fun mutate(transform: (List<OfflineMap>) -> List<OfflineMap>) {
        synchronized(LOCK) { save(transform(list())) }
    }

    companion object {
        private val opaqueId = Regex("(?:msf|msd|raw):[0-9]+|[0-9]+")

        internal fun mapLabel(value: String?): String? = value?.substringAfterLast('/')?.trim()
            ?.replace(Regex("(?i)\\.mbtiles$"), "")?.trim()?.take(120)
            ?.takeIf { it.isNotBlank() && !it.matches(opaqueId) }

        internal fun uniqueMapName(title: String, names: Set<String>): String {
            if (title !in names) return title
            var n = 2
            while ("$title ($n)" in names) n++
            return "$title ($n)"
        }

        private val LOCK = Any()
        private const val KEY = "maps"
        private const val LEGACY_MIN_ZOOM = 9
        private const val LEGACY_MAX_ZOOM = 14
        fun get(context: Context) = OfflineMapStore(context.applicationContext)
    }
}
