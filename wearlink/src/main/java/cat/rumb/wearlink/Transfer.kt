package cat.rumb.wearlink

import cat.rumb.app.data.tracks.ActivityTypes
import cat.rumb.app.data.tracks.LapKind
import cat.rumb.app.data.tracks.LapRange
import cat.rumb.app.data.tracks.RecordedMetrics
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** No profile, credentials, heart data or timestamps travel with a route template. */
data class Sample(
    val latitude: Double,
    val longitude: Double,
    val elevationM: Double? = null,
    val timeMs: Long = 0,
    val heartRate: Int? = null,
    val segmentStart: Boolean = false,
)

data class Transfer(
    val id: String,
    val title: String,
    val samples: List<Sample>,
    val sport: String? = null,
    val startedAt: Long = 0,
    val activeMs: Long = 0,
    val distanceM: Double = 0.0,
    val ascentM: Double = 0.0,
    val laps: List<LapRange> = emptyList(),
    val routeId: Long? = null,
    val metrics: RecordedMetrics? = null,
) {
    val isRoute get() = startedAt == 0L

    internal fun validate(): Transfer {
        require(isTransferId(id)) { "Identificador de transferència no vàlid" }
        require(title.length in 1..256 && title.isNotBlank()) { "Nom no vàlid" }
        require(samples.size in 2..MAX_SAMPLES) { "Nombre de punts no vàlid" }
        require(sport == null || sport in ActivityTypes.PREDEFINED) { "Activitat no vàlida" }
        require(startedAt >= 0 && activeMs >= 0 && distanceM.isFinite() && distanceM >= 0 &&
            ascentM.isFinite() && ascentM >= 0 && (routeId == null || routeId > 0)
        ) { "Estadístiques no vàlides" }
        if (isRoute) require(laps.isEmpty() && activeMs == 0L && routeId != null && metrics == null) { "Ruta no vàlida" }
        var previousTime = 0L
        for (sample in samples) {
            require(sample.latitude in -90.0..90.0 && sample.longitude in -180.0..180.0 &&
                sample.elevationM?.isFinite() != false && (sample.heartRate == null || sample.heartRate in 1..300)
            ) { "Mostra no vàlida" }
            if (isRoute) {
                require(sample.timeMs == 0L && sample.heartRate == null) { "La ruta conté dades d'entrenament" }
            } else {
                require(sample.timeMs > previousTime) { "Els punts no estan ordenats" }
                previousTime = sample.timeMs
            }
        }
        var end = 0
        require(laps.size <= MAX_LAPS) { "Massa voltes" }
        for (lap in laps) {
            require(lap.index >= 0 && lap.startIdx >= end && lap.endIdx in (lap.startIdx + 1)..samples.size) {
                "Índex de volta no vàlid"
            }
            end = lap.endIdx
        }
        return this
    }

    /** A bounded, versioned stream. Large workouts travel as a Data Layer Asset, not a DataMap. */
    fun encode(): ByteArray {
        validate()
        val out = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(out)).use { data ->
            data.writeInt(if (metrics == null) MAGIC else WITH_METRICS)
            data.writeUTF(id)
            data.writeUTF(title)
            data.writeUTF(sport.orEmpty())
            data.writeLong(startedAt)
            data.writeLong(activeMs)
            data.writeDouble(distanceM)
            data.writeDouble(ascentM)
            data.writeLong(routeId ?: 0L)
            data.writeInt(samples.size)
            for (p in samples) {
                data.writeDouble(p.latitude)
                data.writeDouble(p.longitude)
                data.writeDouble(p.elevationM ?: Double.NaN)
                data.writeLong(p.timeMs)
                data.writeShort(p.heartRate ?: 0)
                data.writeBoolean(p.segmentStart)
            }
            data.writeInt(laps.size)
            for (lap in laps) {
                data.writeInt(lap.index)
                data.writeInt(lap.startIdx)
                data.writeInt(lap.endIdx)
                data.writeUTF(lap.kind.name)
            }
            if (metrics != null) data.writeUTF(metrics.encode())
        }
        return out.toByteArray()
    }

    companion object {
        private const val MAGIC = 0x524D4201 // RMB, version 1
        private const val WITH_METRICS = 0x524D4202
        private const val MAX_SAMPLES = 250_000
        private const val MAX_LAPS = 10_000

        fun decode(input: InputStream): Transfer = DataInputStream(GZIPInputStream(input.buffered())).use { data ->
            val version = data.readInt()
            require(version == MAGIC || version == WITH_METRICS) { "Versió de transferència no admesa" }
            val id = data.readUTF()
            val title = data.readUTF()
            val sport = data.readUTF().ifEmpty { null }
            val start = data.readLong()
            val active = data.readLong()
            val distance = data.readDouble()
            val ascent = data.readDouble()
            val routeId = data.readLong().takeUnless { it == 0L }
            val count = data.readInt()
            require(count in 2..MAX_SAMPLES) { "Nombre de punts no vàlid" }
            val points = List(count) {
                Sample(
                    data.readDouble(), data.readDouble(), data.readDouble().takeUnless { it.isNaN() },
                    data.readLong(), data.readUnsignedShort().takeUnless { it == 0 }, data.readBoolean(),
                )
            }
            val lapCount = data.readInt()
            require(lapCount in 0..MAX_LAPS) { "Nombre de voltes no vàlid" }
            val laps = List(lapCount) {
                LapRange(data.readInt(), data.readInt(), data.readInt(), LapKind.valueOf(data.readUTF()))
            }
            val metrics = if (version == WITH_METRICS) RecordedMetrics.decode(data.readUTF()) else null
            require(data.read() == -1) { "Dades sobrants" }
            Transfer(id, title, points, sport, start, active, distance, ascent, laps, routeId, metrics).validate()
        }

        fun isTransferId(value: String): Boolean =
            value.length == 36 && runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)
    }
}

/** Receipts travel on separate paths, so putting an item locally is never mistaken for delivery. */
enum class Channel(val path: String) {
    WORKOUT("workout"), ROUTE("route"), RECEIPT("receipt"),
    MAP("map"), MAP_RECEIPT("map-receipt"), MAP_REJECTED("map-rejected");

    fun path(id: String): String {
        require(Transfer.isTransferId(id)) { "Identificador no vàlid" }
        return "/rumb/v1/$path/$id"
    }

    companion object {
        fun parse(path: String?): Pair<Channel, String>? {
            val id = path?.substringAfterLast('/') ?: return null
            if (!Transfer.isTransferId(id)) return null
            return entries.firstOrNull { it.path(id) == path }?.let { it to id }
        }
    }
}
