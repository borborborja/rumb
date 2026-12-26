package cat.rumb.app.data.gpx

import cat.rumb.app.data.tracks.FollowTrackEntity
import cat.rumb.app.data.tracks.RecordedMetrics
import cat.rumb.app.data.tracks.TrackKind
import cat.rumb.app.data.tracks.TrackRepository
import cat.rumb.app.data.tracks.TrackSource
import cat.rumb.app.data.tracks.TrackStatsCalculator
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

class SegmentTest {
    @Test
    fun linesAndProgressSlicesNeverCrossAPauseOrDrawAnIsolatedPoint() {
        val breaks = setOf(3, 4)
        assertThat(lineRanges(0, 7, breaks::contains)).containsExactly(0..2, 4..6)
        assertThat(lineRanges(2, 7, breaks::contains)).containsExactly(4..6)
        assertThat(lineRanges(1, 4, breaks::contains)).containsExactly(1..2)
        assertThat(lineRanges(3, 5, breaks::contains)).isEmpty()
        assertThat(lineRanges(0, 0, breaks::contains)).isEmpty()
    }

    @Test
    fun aPauseIsNotADistanceAnElevationChangeOrAMovingInterval() {
        val t = Instant.parse("2026-01-01T10:00:00Z")
        val track = listOf(
            GpxPoint(41.0, 2.0, 4.0, t),
            GpxPoint(41.0001, 2.0, 5.0, t.plusSeconds(5), 132.0),
            GpxPoint(42.0, 2.0, 100.0, t.plusSeconds(100), 142.0, segmentStart = true),
            GpxPoint(42.0001, 2.0, 101.0, t.plusSeconds(105)),
        )
        val gpx = Gpx.read(Gpx.write("Test", track).byteInputStream()).points
        assertThat(gpx).isEqualTo(track)
        assertThat(Tcx.read(Tcx.write("Test", track, emptyList(), "run").byteInputStream()).points)
            .isEqualTo(track)
        assertThat(TrackRepository.recordedDistance(gpx)).isBetween(22.0, 23.0)
        assertThat(TrackRepository.ascent(gpx)).isEqualTo(2.0)
        val stats = TrackStatsCalculator.compute(gpx)
        assertThat(stats.distanceM).isBetween(22.0, 23.0)
        assertThat(stats.movingTime?.seconds).isEqualTo(10)
        assertThat(TrackStatsCalculator.samples(gpx).count { it.segmentStart }).isEqualTo(1)
    }

    @Test
    fun watchCountersOverrideDerivedStatsOnlyForTheEntireRecording() {
        val t = Instant.parse("2026-01-01T10:00:00Z")
        val track = List(100) { i ->
            GpxPoint(if (i < 50) 41.0 + i / 10000.0 else 42.0 + i / 10000.0, 2.0, 0.0, t.plusSeconds(i.toLong()), 125.0, segmentStart = i == 50)
        }
        val row = FollowTrackEntity(
            name = "Run", gpx = "", source = TrackSource.RECORDED, kind = TrackKind.TRAINING,
            durationMs = 80_000L, distanceMeters = 200.0, ascentM = 25.0,
            recordedMetrics = RecordedMetrics(65_000L, 15.0, 4.0, 137, 166),
        )
        val stats = TrackStatsCalculator.forTraining(track, row)
        assertThat(stats.totalTime?.seconds).isEqualTo(80)
        assertThat(stats.movingTime?.seconds).isEqualTo(65)
        assertThat(stats.avgSpeedKmh).isEqualTo(9.0)
        assertThat(stats.maxSpeedKmh).isEqualTo(14.4)
        assertThat(stats.avgHr).isEqualTo(137.0)
        assertThat(stats.maxHr).isEqualTo(166.0)
        assertThat(stats.ascentM).isEqualTo(25.0)
        assertThat(stats.descentM).isEqualTo(15.0)
        assertThat(TrackStatsCalculator.forTraining(track, row.copy(kind = TrackKind.ROUTE)).totalTime?.seconds).isEqualTo(99)
        assertThat(TrackStatsCalculator.forTraining(track, row.copy(recordedMetrics = null)).totalTime?.seconds).isEqualTo(80)
        assertThat(TrackStatsCalculator.samples(track, 10).count { it.segmentStart }).isEqualTo(1)
    }
}
