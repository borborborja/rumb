package cat.rumb.app.wear

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cat.rumb.app.data.map.BoundingBox
import cat.rumb.app.data.map.MbtilesWriter
import cat.rumb.app.data.map.OfflineMap
import cat.rumb.app.data.map.OfflineMapStore
import cat.rumb.app.data.map.TileMath
import cat.rumb.wearlink.MapPack
import cat.rumb.wearlink.MapTile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MapExportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dir = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
    private val archive = File(dir, "test.mbtiles")
    private val target = File(dir, "test.part")
    private val map = OfflineMap("Pont · Girona", archive.path)
    private val area = BoundingBox(2.82399, 41.98099, 2.82401, 41.98101)
    private val key = map.watchKey(null, null)
    private val id = UUID.randomUUID().toString()

    @After fun cleanUp() { dir.deleteRecursively() }

    @Test fun duplicateImportsAndLegacyDisplayNamesKeepTheOriginalMapIntact() = runBlocking {
        val store = OfflineMapStore.get(context)
        val label = "Girona · $id"
        MbtilesWriter(archive).use {
            it.writeMetadata(label, area, 14, 14, "© Girona")
            it.putTile(14, 123, 123, byteArrayOf(1, 2, 3))
        }
        val original = archive.readBytes()
        val copies = mutableListOf<OfflineMap>()
        try {
            val first = store.import(context.contentResolver, Uri.fromFile(archive), "map").also(copies::add)
            val second = store.import(context.contentResolver, Uri.fromFile(archive), "map").also(copies::add)
            assertFalse(first.path == second.path)
            assertFalse(first.name == second.name)
            store.register(first.copy(name = "msf:1000000020"))
            assertEquals(label, store.forPicker().single { it.path == first.path }.name)
            assertEquals("msf:1000000020", store.byPath(first.path)?.name)
            assertArrayEquals(original, File(first.path).readBytes())
            assertArrayEquals(original, File(second.path).readBytes())
        } finally {
            copies.forEach(store::delete)
        }
    }

    @Test fun overlappingWindowsSelectOnlyRequestedTilesAndConvertTmsRowsBackToXyz() {
        val raster = ByteArrayOutputStream().apply output@{
            Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
                eraseColor(0xFF009070.toInt())
                compress(Bitmap.CompressFormat.PNG, 100, this@output)
                recycle()
            }
        }.toByteArray()
        val tile = MapTile(16, TileMath.lonToTileX(2.824, 16), TileMath.latToTileY(41.981, 16))
        MbtilesWriter(archive).use {
            it.writeMetadata(map.name, area, 15, 16, "© Girona")
            it.putTile(16, tile.x, tile.y, raster)
            it.putTile(16, tile.x + 2, tile.y, raster)
            it.putTile(15, tile.x / 2, tile.y / 2, raster)
        }
        val original = archive.readBytes()
        val export = MapExport(map, MapWindow(listOf(area, area), 16, 16))
        val plan = export.plan()
        assertFalse(plan.limited)
        assertEquals(listOf(tile), plan.sizes.keys.toList())
        export.write(target, plan, key, id, 1000, map.name)
        val pack = MapPack.open(target)
        assertEquals("© Girona", pack.info.attribution)
        assertArrayEquals(raster, pack.read(tile))
        assertArrayEquals(original, archive.readBytes())
        assertEquals(3, MapExport(map, MapWindow()).plan().sizes.size)
    }

    @Test fun incompatibleVectorOrCorruptTilesAreNotSent() {
        MbtilesWriter(archive).use { it.putTile(4, 3, 5, byteArrayOf(1, 2, 3, 4)) }
        val export = MapExport(map, MapWindow())
        val result = runCatching { export.write(target, export.plan(), key, id, 1000, map.name) }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun delayedReceiptsDoNotRegressLatestStatus() {
        val second = UUID.randomUUID().toString()
        MapDelivery.update(context, key, id, "packing")
        MapDelivery.update(context, key, second, "packing")
        MapDelivery.result(context, id, true)
        assertEquals("packing", MapDelivery.status(context, key))
        MapDelivery.result(context, second, true)
        MapDelivery.update(context, key, second, "queued")
        assertEquals("installed", MapDelivery.status(context, key))
        context.getSharedPreferences("wear_map_delivery", Context.MODE_PRIVATE).edit().remove(key).apply()
    }
}
