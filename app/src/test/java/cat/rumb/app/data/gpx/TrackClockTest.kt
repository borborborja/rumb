package cat.rumb.app.data.gpx

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant

class TrackClockTest {
    @Test fun javaTimeAndCachedMinutesAgreeAcrossMidnightPreEpochOffsetsAndNanoseconds() {
        val writer = TrackClock()
        val reader = TrackClock()
        val base = Instant.parse("1969-12-31T23:59:07Z")
        for (seconds in 0..127) {
            for (nanos in listOf(0, 1_000_000, 20_000_000, 900_000_000, 987654321)) {
                val time = base.plusSeconds(seconds.toLong()).plusNanos(nanos.toLong())
                val result = buildString { writer.append(this, time) }
                assertThat(result).isEqualTo(time.toString())
                assertThat(reader.read(result)).isEqualTo(time)
            }
        }
        for (raw in listOf(
            "", "2025-08-01T22:43:01Z", "2025-08-01T22:43:07.842Z", "2025-08-01T22:43:09.2Z",
            "2025-08-01T22:43:32+02:00", "2025-08-01T22:43:41", "2025-08-01T22:43:-1Z",
            "2025-08-01T22:43:05.-23Z", "2025-08-01T22:43:60Z", "2025-08-01T22:43:aaZ",
            "2025-14-36T18:05:04Z", "2016-12-31T23:59:60Z", "2025-08-01T22:43:04.040Z",
        )) assertThat(reader.read(raw)).isEqualTo(parseTrackTime(raw))
    }

    @Test fun decimalXmlIsLocaleIndependentAndRoundsAtOriginalPrecision() {
        val random = kotlin.random.Random(42)
        val values = listOf(0.00000005, -0.15, 41.12345677, 12.0, -180.0, -0.0, 0.00009995, 10.49999999999999) +
            List(3000) { random.nextDouble(-180.0, 180.0) }
        for (n in listOf(1, 7)) for (value in values) {
            val expected = BigDecimal.valueOf(value).setScale(n, RoundingMode.HALF_UP).toPlainString()
            assertThat(buildString { decimal(value, n) }).isEqualTo(expected)
        }
    }
}
