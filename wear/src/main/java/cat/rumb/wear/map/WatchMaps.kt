package cat.rumb.wear.map

import android.content.Context
import android.os.StatFs
import cat.rumb.wearlink.MapPack
import cat.rumb.wearlink.RasterImage
import cat.rumb.wearlink.Transfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/** Map files are private, persistent and independent of the evictable HTTP response cache. */
class WatchMaps internal constructor(private val directory: File) {
    private val lock = Mutex()
    private val catalog = MutableStateFlow<List<MapPack>>(emptyList())
    val packs = catalog.asStateFlow()
    private var loaded = false

    suspend fun load() = withContext(Dispatchers.IO) { lock.withLock { loadLocked() } }

    private fun loadLocked() {
        if (loaded) return
        directory.mkdirs()
        val files = directory.listFiles() ?: return
        files.filter { it.extension == "part" }.forEach { it.delete() }
        val candidates = files.filter { it.extension == "rmap" }.mapNotNull { file ->
            runCatching { MapPack.open(file) }.getOrNull()?.takeIf { it.info.transfer == file.nameWithoutExtension }
        }.sortedByDescending { it.info.created }
        // A process death between rename and cleanup can leave an older revision behind.
        val current = candidates.distinctBy { it.info.key }
        (candidates - current.toSet()).forEach { it.file.delete() }
        catalog.value = current
        loaded = true
    }

    /** Serialize installations and deletions. A failed transfer always leaves the last good copy. */
    suspend fun install(id: String, input: InputStream): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            loadLocked()
            if (!Transfer.isTransferId(id)) return@withLock false
            if (catalog.value.any { it.info.transfer == id }) return@withLock true
            val temp = File(directory, "$id.part")
            val target = File(directory, "$id.rmap")
            // Count only currently free space. Do not evict other apps' caches to fit a map.
            val available = minOf(MapPack.MAX_BYTES, StatFs(directory.path).availableBytes - RESERVE)
            if (available <= 0) return@withLock false
            try {
                temp.outputStream().use { out ->
                    val bytes = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = input.read(bytes)
                        if (size == -1) break
                        total += size
                        if (total > available) return@withLock false
                        out.write(bytes, 0, size)
                    }
                    out.fd.sync()
                }
                val pack = runCatching { MapPack.open(temp) }.getOrNull() ?: return@withLock false
                if (pack.info.transfer != id) return@withLock false
                val old = catalog.value.find { it.info.key == pack.info.key }
                if (old != null && old.info.created > pack.info.created) return@withLock true
                val kept = catalog.value.filterNot { it == old }
                if (kept.sumOf { it.size } + pack.size > CAPACITY ||
                    kept.sumOf { it.tiles.size } + pack.tiles.size > MAX_ENTRIES) return@withLock false
                val job = currentCoroutineContext()
                if (!pack.allImages { job.ensureActive(); RasterImage.supported(it) }) return@withLock false
                if (!temp.renameTo(target)) return@withLock false
                catalog.value = listOf(MapPack.open(target)) + kept
                old?.file?.delete()
                true
            } finally {
                temp.delete()
            }
        }
    }

    suspend fun delete(pack: MapPack): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (pack !in catalog.value || !pack.file.delete()) return@withLock false
            catalog.value = catalog.value - pack
            true
        }
    }

    companion object {
        const val CAPACITY_MB = 256
        private const val CAPACITY = CAPACITY_MB * 1024L * 1024L
        private const val RESERVE = 64L * 1024 * 1024
        private const val MAX_ENTRIES = 60_000
        @Volatile private var instance: WatchMaps? = null

        fun get(context: Context): WatchMaps = instance ?: synchronized(this) {
            instance ?: WatchMaps(File(context.applicationContext.filesDir, "maps")).also { instance = it }
        }
    }
}
