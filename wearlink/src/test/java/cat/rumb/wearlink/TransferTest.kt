package cat.rumb.wearlink

import cat.rumb.app.data.tracks.LapKind
import cat.rumb.app.data.tracks.LapRange
import cat.rumb.app.data.tracks.RecordedMetrics
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.UUID

class TransferTest {
    private val id = UUID.randomUUID().toString()
    private val workout = Transfer(
        id, "Sortida · Àger", listOf(
            Sample(41.12345678, 2.0, 7.1, 1000, 135),
            Sample(41.12345789, 2.1, null, 1500),
            Sample(41.12345890, 2.2, 8.3, 5000, 141, segmentStart = true),
        ), "run", 1000, 2000, 12.3, 1.2, listOf(LapRange(1, 0, 3, LapKind.LAP)), 42,
    )

    @Test
    fun roundTripPreservesTimingHeartRateLapsPausesAndCoordinatePrecision() {
        assertThat(Transfer.decode(workout.encode().inputStream())).isEqualTo(workout)
        val route = Transfer(id, "Ruta", listOf(Sample(41.0, 2.0), Sample(41.1, 2.0)), routeId = 9)
        assertThat(Transfer.decode(route.encode().inputStream())).isEqualTo(route)
        val measured = workout.copy(metrics = RecordedMetrics(1500, 5.2, 3.5, 139, 143))
        assertThat(Transfer.decode(measured.encode().inputStream())).isEqualTo(measured)
        assertThatThrownBy { route.copy(metrics = measured.metrics).encode() }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun routesHaveNoBiometricsOrTimesAndMalformedTransfersAreRejected() {
        val invalid = listOf(
            workout.copy(startedAt = 0, laps = emptyList(), activeMs = 0),
            workout.copy(id = "invalid"), workout.copy(activeMs = -1),
            workout.copy(samples = workout.samples.reversed()),
            workout.copy(samples = workout.samples.take(1)),
            workout.copy(laps = listOf(LapRange(1, 0, 5, LapKind.LAP))),
            workout.copy(samples = workout.samples + Sample(91.0, 2.0, timeMs = 6000)),
        )
        invalid.forEach { track ->
            assertThatThrownBy { track.encode() }.isInstanceOf(IllegalArgumentException::class.java)
        }
        val bytes = workout.encode()
        assertThatThrownBy { Transfer.decode(bytes.copyOf(bytes.size / 2).inputStream()) }
            .isInstanceOf(java.io.IOException::class.java)
    }

    @Test
    fun matchesOnlyVersionedPathsWithCompleteIds() {
        Channel.entries.forEach { channel ->
            assertThat(Channel.parse(channel.path(id))).isEqualTo(channel to id)
        }
        assertThat(Channel.parse("/rumb/v1/unknown/$id")).isNull()
        assertThat(Channel.parse("/rumb/v2/workout/$id")).isNull()
        assertThat(Channel.parse("/rumb/v1/receipt/bad")).isNull()
        assertThat(Channel.parse(null)).isNull()
    }

    @Test
    fun longWorkoutIsTransferredAsAnAssetRatherThanInline() {
        val full = workout.copy(samples = List(25_000) { i ->
            Sample(42.0 + i / 100_000.0, 2.7, i / 2.0, 1000L + i * 1000L, 110 + i % 45)
        })
        val bytes = full.encode()
        assertThat(bytes.size).isGreaterThan(100_000)
        assertThat(Transfer.decode(bytes.inputStream())).isEqualTo(full)
    }
}
