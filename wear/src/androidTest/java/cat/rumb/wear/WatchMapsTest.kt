package cat.rumb.wear

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cat.rumb.wear.map.Layer
import cat.rumb.wear.map.TileLoader
import cat.rumb.wear.map.WatchMaps
import cat.rumb.wear.map.WorldPoint
import cat.rumb.wearlink.MapInfo
import cat.rumb.wearlink.MapPack
import cat.rumb.wearlink.MapTile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WatchMapsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dir = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
    private val library = WatchMaps(dir)
    private val key = UUID.randomUUID().toString()
    private val tile = MapTile(14, 8209, 6105)
    private val raster = ByteArrayOutputStream().apply output@{
        Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xFF009070.toInt())
            compress(Bitmap.CompressFormat.PNG, 100, this@output)
            recycle()
        }
    }.toByteArray()

    private fun pack(id: String, created: Long, bytes: ByteArray = raster): ByteArray {
        val info = MapInfo(key, id, created, "Girona", "icgc_topografic", "© ICGC")
        val file = File(dir, "test.bin")
        MapPack.write(file, info, mapOf(tile to bytes.size)) { bytes }
        return file.readBytes()
    }

    @After fun cleanUp() { dir.deleteRecursively() }

    @Test fun atomicImportSurvivesDuplicateLateAndInvalidTransfers() = runBlocking {
        val current = UUID.randomUUID().toString()
        val other = UUID.randomUUID().toString()
        val data = pack(current, 2000)
        assertFalse(library.install(other, data.inputStream()))
        assertTrue(library.install(current, data.inputStream()))
        assertTrue(library.install(current, data.inputStream()))
        assertTrue(library.install(other, pack(other, 1000).inputStream()))
        assertFalse(library.install(other, pack(other, 3000, byteArrayOf(1)).inputStream()))
        assertFalse(library.install(other, pack(other, 3000).dropLast(1).toByteArray().inputStream()))
        assertEquals(current, library.packs.value.single().info.transfer)
        assertTrue(library.install(other, pack(other, 3000).inputStream()))
        assertEquals(other, library.packs.value.single().info.transfer)
        assertEquals(1, dir.listFiles()!!.count { it.extension == "rmap" })
        assertFalse(dir.listFiles()!!.any { it.extension == "part" })
    }

    @Test fun offlineTileCanBeRenderedAfterReopeningAndRemovedWithoutNetwork() = runBlocking {
        val id = UUID.randomUUID().toString()
        assertTrue(library.install(id, pack(id, 1000).inputStream()))
        val reloaded = WatchMaps(dir)
        reloaded.load()
        val pack = reloaded.packs.value.single()
        val layer = Layer.resolve(Layer.OFFLINE, listOf(pack), WorldPoint.center(tile), tile.zoom)
        assertEquals(256, TileLoader.get(context).load(layer, tile)?.width)
        assertTrue(reloaded.delete(pack))
        assertTrue(reloaded.packs.value.isEmpty())
        assertFalse(pack.file.exists())
    }
}
