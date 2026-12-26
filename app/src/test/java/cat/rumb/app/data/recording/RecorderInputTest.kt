package cat.rumb.app.data.recording

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

class RecorderInputTest {
    private val start = Instant.parse("2026-01-01T10:00:00Z")

    @Test
    fun unusableFixesCannotWarmUpTheRecorderOrPoisonStatistics() {
        val recorder = TrackRecorder()
        recorder.start(start)
        for ((lat, lon, acc) in listOf(
            Triple(Double.NaN, 1.0, 5f), Triple(42.0, 181.0, 5f), Triple(42.0, 1.0, Float.NaN),
            Triple(42.0, 1.0, -1f),
        )) {
            assertThat(recorder.onLocation(lat, lon, null, null, null, acc, start)).isNull()
        }
        assertThat(recorder.onLocation(42.0, 1.0, null, null, null, 2f, start)).isNull()
        recorder.onPressure(Float.NaN)
        recorder.onHeartRate(0.0)
        recorder.onPower(Double.NaN)
        val point = recorder.onLocation(42.0, 1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NaN, 2f, start.plusSeconds(1))
        assertThat(point).isNotNull()
        assertThat(point?.altitude).isNull()
        assertThat(point?.speed).isEqualTo(0.0)
        assertThat(point?.heartRate).isNull()
        assertThat(point?.power).isNull()
        assertThat(point?.bearing).isNull()
        assertThat(recorder.latestPoint).isEqualTo(point)
        assertThat(recorder.statistics(start.minusSeconds(1)).totalTime.inWholeSeconds).isZero()
        recorder.pause(start.plusSeconds(3))
        assertThat(recorder.isPaused).isTrue()
        assertThat(recorder.latestPoint).isEqualTo(point)
        assertThat(recorder.statistics(start.plusSeconds(10))).isEqualTo(recorder.snapshot(start.plusSeconds(10)).statistics)
    }
}
