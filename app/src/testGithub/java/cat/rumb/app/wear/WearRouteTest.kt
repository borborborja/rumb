package cat.rumb.app.wear

import cat.rumb.app.data.gpx.GpxPoint
import cat.rumb.app.data.tracks.FollowTrackEntity
import cat.rumb.app.data.tracks.RecordedMetrics
import cat.rumb.wearlink.Transfer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

class WearRouteTest {
    @Test fun onlyRouteGeometryAndPublicMetadataTravelToTheWatch() {
        val route = FollowTrackEntity(
            id = 7, name = "Girona", gpx = "private", activityType = "custom_cycling",
            distanceMeters = 72.0, ascentM = 5.0, recordedMetrics = RecordedMetrics(30000, 1.0, 3.5, 132, 145),
        )
        val points = listOf(
            GpxPoint(41.0, 2.0, 73.3, Instant.now(), 145.0, 66.0, 180.0),
            GpxPoint(41.001, 2.0, 78.3, Instant.now(), 144.0),
            GpxPoint(41.002, 2.0, 78.3, Instant.now(), 135.0, segmentStart = true),
        )
        val payload = routeTransfer(route, points)
        assertThat(payload.isRoute).isTrue()
        assertThat(payload.samples.all { it.timeMs == 0L && it.heartRate == null }).isTrue()
        assertThat(payload.samples.last().segmentStart).isTrue()
        assertThat(payload.samples.last().elevationM).isEqualTo(78.3)
        assertThat(payload.sport).isNull()
        assertThat(payload.routeId).isEqualTo(7L)
        assertThat(payload.metrics).isNull()
        assertThat(Transfer.decode(payload.encode().inputStream())).isEqualTo(payload)
    }
}
