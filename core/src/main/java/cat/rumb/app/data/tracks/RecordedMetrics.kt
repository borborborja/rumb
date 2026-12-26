package cat.rumb.app.data.tracks

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Whole-workout counters that cannot be reconstructed from position samples alone. */
@Serializable
data class RecordedMetrics(
    val movingMs: Long,
    val descentM: Double,
    val maxSpeedMs: Double,
    val averagePulse: Int? = null,
    val maxPulse: Int? = null,
) {
    init {
        require(movingMs >= 0 && descentM.isFinite() && descentM >= 0 && maxSpeedMs.isFinite() && maxSpeedMs >= 0) {
            "Comptadors no vàlids"
        }
        require(
            (averagePulse == null && maxPulse == null) ||
                (maxPulse != null && maxPulse in 1..300 && averagePulse != null && averagePulse in 1..maxPulse),
        ) { "Pulsacions no vàlides" }
    }

    fun encode(): String = json.encodeToString(this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun decode(raw: String): RecordedMetrics = json.decodeFromString(raw)
    }
}
