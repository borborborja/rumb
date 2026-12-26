package cat.rumb.app.data.gpx

import cat.rumb.app.data.opentracks.model.GeoPoint
import java.io.InputStream
import java.io.StringWriter
import java.time.Instant
import java.util.Locale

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
) {
    fun toGeoPoint() = GeoPoint(latitude, longitude)

    val hasExtensions: Boolean get() = heartRate != null || cadence != null || power != null
}

/** An imported/exported route: an ordered list of points and a name. */
data class GpxRoute(val name: String?, val points: List<GpxPoint>)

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
        val sw = StringWriter()
        sw.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sw.append("""<gpx version="1.1" creator="Rumb" xmlns="http://www.topografix.com/GPX/1/1"""")
        if (hasExt) sw.append(""" xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v1"""")
        sw.append(">").append('\n')
        sw.append("  <trk>\n    <name>").append(escape(name)).append("</name>\n")
        // <type> hints the activity type to consumers (Strava/Endurain) so they don't have to guess.
        if (!type.isNullOrBlank()) sw.append("    <type>").append(escape(type)).append("</type>\n")
        sw.append("    <trkseg>\n")
        for (p in points) {
            sw.append(String.format(Locale.US, "      <trkpt lat=\"%.7f\" lon=\"%.7f\">", p.latitude, p.longitude))
            sw.append('\n')
            p.elevation?.let { sw.append(String.format(Locale.US, "        <ele>%.1f</ele>%n", it)) }
            p.time?.let { sw.append("        <time>").append(it.toString()).append("</time>\n") }
            if (p.hasExtensions) {
                sw.append("        <extensions>\n          <gpxtpx:TrackPointExtension>\n")
                p.heartRate?.let { sw.append("            <gpxtpx:hr>").append(it.toInt().toString()).append("</gpxtpx:hr>\n") }
                p.cadence?.let { sw.append("            <gpxtpx:cad>").append(it.toInt().toString()).append("</gpxtpx:cad>\n") }
                sw.append("          </gpxtpx:TrackPointExtension>\n")
                p.power?.let { sw.append("          <power>").append(it.toInt().toString()).append("</power>\n") }
                sw.append("        </extensions>\n")
            }
            sw.append("      </trkpt>\n")
        }
        sw.append("    </trkseg>\n  </trk>\n</gpx>\n")
        return sw.toString()
    }

    private fun escape(s: String) = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
