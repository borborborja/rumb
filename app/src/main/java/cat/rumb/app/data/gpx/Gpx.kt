package cat.rumb.app.data.gpx

import cat.rumb.app.data.opentracks.model.GeoPoint
import java.io.InputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant

/** Fixed-point GPX/TCX decimals. Reuse the XML buffer instead of allocating a Formatter per fix. */
internal fun StringBuilder.decimal(value: Double, digits: Int): StringBuilder {
    val scale = when (digits) {
        1 -> 10L
        7 -> 10_000_000L
        else -> error("Precisió no admesa")
    }
    val scaled = kotlin.math.abs(value) * scale
    // At a rounding boundary retain decimal HALF_UP behavior even for inexact binary products.
    if (scaled > 1e14 || kotlin.math.abs(scaled % 1 - 0.5) <= Math.ulp(scaled)) {
        return append(BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP).toPlainString())
    }
    val fixed = (scaled + 0.5).toLong()
    if (value < 0 && fixed > 0) append('-')
    append(fixed / scale).append('.')
    var place = scale / 10
    while (place > 0) {
        append('0' + (fixed / place % 10).toInt())
        place /= 10
    }
    return this
}

/** A single GPX track point with optional elevation/time and sensor extensions. */
data class GpxPoint(
    val latitude: Double,
    val longitude: Double,
    val elevation: Double? = null,
    val time: Instant? = null,
    // Garmin TrackPointExtension sensor data (written as gpxtpx extensions when present).
    val heartRate: Double? = null,
    val cadence: Double? = null,
    val power: Double? = null,
    /** First point after a pause. Never count the gap as a leg. */
    val segmentStart: Boolean = false,
) {
    fun toGeoPoint() = GeoPoint(latitude, longitude)

    val hasExtensions: Boolean get() = heartRate != null || cadence != null || power != null
}

/** An imported/exported route: an ordered list of points and a name. */
data class GpxRoute(val name: String?, val points: List<GpxPoint>)

/** Split a viewport's [from, until) slice without joining the two sides of a recorded pause. */
internal inline fun lineRanges(from: Int, until: Int, breakBefore: (Int) -> Boolean): List<IntRange> {
    val result = mutableListOf<IntRange>()
    var start = from
    for (end in from + 1..until) {
        if (end < until && !breakBefore(end)) continue
        if (end - start >= 2) result.add(start until end)
        start = end
    }
    return result
}

/**
 * Minimal GPX 1.1 reader/writer. Streams XML on Android and the JVM.
 * Reads trkpt (and rtept/wpt as fallback) coordinates + ele + time.
 */
object Gpx {

    fun read(input: InputStream): GpxRoute = TrackXml(TrackFormat.GPX).read(input)

    /**
     * Serializes points to a GPX 1.1 track document. Sensor data (heart rate, cadence, power), when
     * present, is written as Garmin TrackPointExtension elements — the de-facto standard consumed by
     * Strava/Garmin/Endurain.
     */
    fun write(name: String, points: List<GpxPoint>, type: String? = null): String {
        val hasExt = points.any { it.hasExtensions }
        val sw = StringBuilder()
        val times = TrackClock()
        sw.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sw.append("""<gpx version="1.1" creator="Rumb" xmlns="http://www.topografix.com/GPX/1/1"""")
        if (hasExt) sw.append(""" xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v1"""")
        sw.append(">").append('\n')
        sw.append("  <trk>\n    <name>").append(escape(name)).append("</name>\n")
        // <type> hints the activity type to consumers (Strava/Endurain) so they don't have to guess.
        if (!type.isNullOrBlank()) sw.append("    <type>").append(escape(type)).append("</type>\n")
        sw.append("    <trkseg>\n")
        for ((index, p) in points.withIndex()) {
            if (index > 0 && p.segmentStart) sw.append("    </trkseg>\n    <trkseg>\n")
            sw.append("<trkpt lat=\"").decimal(p.latitude, 7)
                .append("\" lon=\"").decimal(p.longitude, 7).append("\">")
            p.elevation?.takeIf { it.isFinite() }?.let { sw.append("<ele>").decimal(it, 1).append("</ele>") }
            p.time?.let {
                sw.append("<time>")
                times.append(sw, it)
                sw.append("</time>")
            }
            if (p.hasExtensions) {
                sw.append("<extensions><gpxtpx:TrackPointExtension>")
                p.heartRate?.let { sw.append("<gpxtpx:hr>").append(it.toInt()).append("</gpxtpx:hr>") }
                p.cadence?.let { sw.append("<gpxtpx:cad>").append(it.toInt()).append("</gpxtpx:cad>") }
                sw.append("</gpxtpx:TrackPointExtension>")
                p.power?.let { sw.append("<power>").append(it.toInt()).append("</power>") }
                sw.append("</extensions>")
            }
            sw.append("</trkpt>\n")
        }
        sw.append("    </trkseg>\n  </trk>\n</gpx>\n")
        return sw.toString()
    }

    private fun escape(s: String) = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
