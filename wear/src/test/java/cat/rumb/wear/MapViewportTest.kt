package cat.rumb.wear

import cat.rumb.app.data.map.MapSource
import cat.rumb.app.data.map.TileMath
import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.wear.data.Profile
import cat.rumb.wear.map.Layer
import cat.rumb.wear.map.MapViewport
import cat.rumb.wear.map.WorldPoint
import cat.rumb.wear.map.focus
import cat.rumb.wearlink.MapInfo
import cat.rumb.wearlink.MapPack
import cat.rumb.wearlink.MapTile
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset.offset
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID

class MapViewportTest {
    @TempDir lateinit var directory: File
    private val point = GeoPoint(41.98100, 2.82400)
    private val center = WorldPoint(point)
    private val view = MapViewport(center, 16, 384f, 384f, 328f)

    @Test fun normalizedCoordinatesRoundTripAndMatchPhoneTiles() {
        assertThat(center.asGeoPoint().latitude).isCloseTo(point.latitude, offset(1e-8))
        assertThat(center.asGeoPoint().longitude).isCloseTo(point.longitude, offset(1e-8))
        val expected = MapTile(16, TileMath.lonToTileX(point.longitude, 16), TileMath.latToTileY(point.latitude, 16))
        val cell = view.visible().single { it.key == expected }
        assertThat(cell.left).isBetween(192f - cell.size, 192f)
        assertThat(cell.top).isBetween(192f - cell.size, 192f)
        assertThat(view.x(WorldPoint.center(expected))).isCloseTo(cell.left + cell.size / 2, offset(.01f))
        assertThat(view.y(WorldPoint.center(expected))).isCloseTo(cell.top + cell.size / 2, offset(.01f))
    }

    @Test fun draggingChangesTheCenterWithoutLosingPrecision() {
        val moved = view.copy(center = view.pan(16f, -21f))
        assertThat(moved.x(center)).isCloseTo(208f, offset(.001f))
        assertThat(moved.y(center)).isCloseTo(171f, offset(.001f))
        assertThat(moved.pan(-16f, 21f).x).isCloseTo(center.x, offset(1e-10))
    }

    @Test fun dateLineAndPolesAreBounded() {
        val a = WorldPoint(GeoPoint(15.0, 179.999))
        val b = WorldPoint(GeoPoint(15.0, -179.999))
        val (mid, zoom) = MapViewport.fit(listOf(a, b), .75)!!
        assertThat(zoom).isGreaterThanOrEqualTo(15)
        assertThat(kotlin.math.abs(mid.asGeoPoint().longitude)).isCloseTo(180.0, offset(1e-7))
        val wrapped = view.copy(center = mid, zoom = 12)
        assertThat(wrapped.visible().map { it.key.x }.distinct()).containsExactly(4095, 0)
        assertThat(wrapped.x(b) - wrapped.x(a)).isBetween(0f, 12f)
        val north = view.copy(center = WorldPoint(GeoPoint(90.0, 50.0)))
        assertThat(north.visible().map { it.key.y }).containsOnly(0)
        assertThat(north.visible(22)).isEmpty()
        assertThat(MapViewport.fit(emptyList(), 1.0)).isNull()
    }

    private fun pack(source: MapSource, tile: MapTile): MapPack {
        val key = UUID.randomUUID().toString()
        val file = File(directory, key)
        val info = MapInfo(key, UUID.randomUUID().toString(), 20L, "Test", source.id, source.attribution)
        MapPack.write(file, info, mapOf(tile to 4)) { byteArrayOf(1, 2, 3, 4) }
        return MapPack.open(file)
    }

    @Test fun bestCoverageWinsAndOfflineModesNeverUseANetworkFallback() {
        val topo = pack(MapSource.ICGC_TOPO, center.tile(14))
        val ortho = pack(MapSource.ICGC_ORTO, center.tile(16))
        val outside = WorldPoint(GeoPoint(0.0, 0.0))
        val packs = listOf(topo, ortho)
        assertThat(topo.focus().tile(14)).isIn(topo.tiles)
        val local = Layer.resolve(Layer.AUTO, packs, center, 16)
        assertThat(local.archives).containsExactly(ortho)
        assertThat(local.online).isNull()
        assertThat(Layer.resolve(Layer.AUTO, packs, outside, 16).online).isEqualTo(MapSource.OSM)
        assertThat(Layer.resolve(Layer.OFFLINE, packs, outside, 16).empty).isTrue()
        assertThat(Layer.resolve(Layer.TRAIL, packs, center, 16).empty).isTrue()
        assertThat(Layer.resolve(topo.info.key, packs, outside, 16).online).isNull()
        assertThat(Layer.resolve("deleted", packs, outside, 16).online).isNull()
        assertThat(Layer.resolve(MapSource.ICGC_TOPO.id, packs, center, 14).archives).containsExactly(topo)
        assertThat(Layer.sources).noneMatch { it.needsApiKey }
    }

    @Test fun layerSelectionIsStoredPerProfileAndOlderProfilesDecode() {
        val profile = Profile.defaults("run").copy(mapLayer = "icgc_orto", mapZoom = 17)
        assertThat(Profile.decode("run", profile.encode())).isEqualTo(profile)
        val previous = profile.encode().substringBefore(",\"mapLayer\"") + "}"
        assertThat(Profile.decode("run", previous).mapLayer).isEqualTo(Layer.AUTO)
        assertThat(Profile.defaults("walk").mapLayer).isEqualTo(Layer.AUTO)
    }
}
