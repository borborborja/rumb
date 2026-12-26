package cat.rumb.wear.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import cat.rumb.app.data.map.MapSource
import cat.rumb.wear.BuildConfig
import cat.rumb.wearlink.MapPack
import cat.rumb.wearlink.MapTile
import cat.rumb.wearlink.RasterImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

/** Requests come exclusively from the currently visible cells. No neighboring-area prefetch. */
class TileLoader private constructor(context: Context) {
    private val cache = Cache(File(context.cacheDir, "raster-http"), 24L * 1024 * 1024)
    private val client = OkHttpClient.Builder()
        .cache(cache)
        .followSslRedirects(false)
        .connectTimeout(6, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()
    private val requests = Semaphore(2)
    private val bitmaps = object : LruCache<Pair<String, MapTile>, Bitmap>(5 * 1024 * 1024) {
        override fun sizeOf(key: Pair<String, MapTile>, value: Bitmap) = value.allocationByteCount
    }

    suspend fun load(layer: Layer, tile: MapTile): Bitmap? = withContext(Dispatchers.IO) {
        val key = layer.signature to tile
        bitmaps[key]?.let { return@withContext it }
        requests.withPermit {
            ensureActive()
            bitmaps[key]?.let { return@withPermit it }
            try {
                val bytes = layer.archives.firstNotNullOfOrNull { it.read(tile) }
                    ?: layer.online?.let { download(it, tile) } ?: return@withPermit null
                ensureActive()
                val dimensions = RasterImage.size(bytes) ?: return@withPermit null
                val options = BitmapFactory.Options().apply {
                    inSampleSize = (dimensions / 256).coerceAtLeast(1)
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also { bitmaps.put(key, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null // The trail remains usable without coverage, even mid-request.
            }
        }
    }

    private fun download(source: MapSource, tile: MapTile): ByteArray? {
        if (source !in Layer.sources || tile.zoom > source.maxZoom) return null
        val request = Request.Builder()
            .url(source.tileUrl(tile.zoom, tile.x, tile.y))
            .header("User-Agent", "Rumb/${BuildConfig.VERSION_NAME} (Wear OS; https://github.com/borborborja/rumb)")
            .build()
        return client.newCall(request).execute().use { response ->
            val body = response.body ?: return null
            if (!response.isSuccessful || body.contentLength() > MapPack.MAX_TILE_BYTES) return null
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            val input = body.byteStream()
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (out.size() + count > MapPack.MAX_TILE_BYTES) return null
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        bitmaps.evictAll()
        runCatching { cache.evictAll() }.isSuccess
    }

    companion object {
        @Volatile private var instance: TileLoader? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: TileLoader(context.applicationContext).also { instance = it }
        }
    }
}
