package cat.rumb.app.wear

import cat.rumb.app.data.map.MapSource
import cat.rumb.app.data.map.OfflineMap
import cat.rumb.app.data.map.OfflineSector
import cat.rumb.app.data.map.TileMath
import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.wearlink.MapPack
import cat.rumb.wearlink.MapTile
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class MapPlanTest {
    private val map = OfflineMap("Cingle", "/files/offline_icgc.mbtiles", sourceId = MapSource.ICGC_TOPO.id)

    @Test fun onlyOfflineProvidersOrImportedMapsCanBeSent() {
        assertThat(map.canSend()).isTrue()
        assertThat(map.copy(sourceId = null).canSend()).isTrue()
        for (id in listOf("invalid", "osm", "opentopomap", "cyclosm", "esri_imagery", "tracestrack_topo")) {
            assertThat(map.copy(sourceId = id).canSend()).isFalse()
        }
    }

    @Test fun scopeAndNotDisplayNameDeterminesIdentity() {
        val key = map.watchKey(null, null)
        assertThat(map.copy(name = "Altres").watchKey(null, null)).isEqualTo(key)
        assertThat(setOf(key, map.watchKey("42", null), map.watchKey(null, 42), map.watchKey(null, 43))).hasSize(4)
    }

    @Test fun missingRouteNeverBecomesAnUnrestrictedSelection() {
        assertThat(MapWindow().ranges(12)).containsExactly(null)
        assertThat(MapWindow.route(emptyList()).ranges(12)).isEmpty()
        val point = GeoPoint(41.981, 2.824)
        val route = MapWindow.route(listOf(point, point.copy(latitude = 42.002), point))
        assertThat(route.ranges(12)).doesNotHaveDuplicates()
        val area = OfflineSector("x", listOf(2.819, 41.977, 2.830, 41.985), 12, 16, 16, 0)
        val window = MapWindow.sector(area)
        assertThat(window.ranges(15)).containsExactly(TileMath.tileRangeForBbox(area.bbox, 15))
        assertThat(window.minZoom..window.maxZoom).isEqualTo(12..16)
    }

    @Test fun overlapsCountOnceAndOversizeLevelIsNeverIncludedPartially() {
        val plan = MapPlan()
        val first = MapTile(10, 4, 5)
        assertThat(plan.add(first, 4000)).isTrue()
        assertThat(plan.add(first, 4000)).isTrue()
        plan.finishLevel(10)
        plan.finishLevel(11)
        assertThat(plan.choices).containsExactly(ZoomChoice(10, 10, 1, 4000L))
        for (x in 0..110) if (!plan.add(MapTile(12, x, 0), MapPack.MAX_TILE_BYTES.toLong())) break
        plan.finishLevel(12)
        assertThat(plan.limited).isTrue()
        assertThat(plan.sizes).containsOnlyKeys(first)
        assertThat(plan.choices.single().max).isEqualTo(10)
    }
}
