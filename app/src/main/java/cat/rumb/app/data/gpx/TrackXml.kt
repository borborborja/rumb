package cat.rumb.app.data.gpx

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2
import java.io.IOException
import java.io.InputStream
import javax.xml.parsers.SAXParserFactory

/** Hard cap on actual bytes read, including streams without a trustworthy content length. */
internal class BoundedInput(
    private val source: InputStream,
    private var remaining: Int = 64 * 1024 * 1024,
) : InputStream() {
    override fun read(): Int {
        val value = source.read()
        if (value >= 0) charge(1)
        return value
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = source.read(b, off, minOf(len, remaining + 1))
        if (n > 0) charge(n)
        return n
    }

    private fun charge(n: Int) {
        if (n > remaining) throw IOException("El fitxer de ruta és massa gran")
        remaining -= n
    }

    override fun close() = source.close()
}

/**
 * One pass over GPS files. Retain the output points, one point under construction and a bounded
 * text field. Even a KML LineString (usually a single large text node) is consumed tuple by tuple.
 */
internal class TrackXml(private val format: TrackFormat) : DefaultHandler2() {
    private val elements = ArrayDeque<String>()
    private val points = ArrayList<GpxPoint>()
    private val times = TrackClock()
    private var name: String? = null
    private var priority = 0
    private var newSegment = false
    private var trackInLap = false
    private var point: Sample? = null
    private var field: String? = null
    private val text = StringBuilder()
    private var inCoordinates = false
    private var pendingSpace = false

    private class Sample(val tag: String, val depth: Int) {
        var latitude: Double? = null
        var longitude: Double? = null
        var altitude: Double? = null
        var time: java.time.Instant? = null
        var hr: Double? = null
        var cadence: Double? = null
        var power: Double? = null
    }

    fun read(input: InputStream): GpxRoute {
        val reader = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser().xmlReader
        reader.contentHandler = this
        reader.errorHandler = this
        reader.entityResolver = this
        // Both Android Expat and the JVM report the start of a DTD before its declarations.
        reader.setProperty("http://xml.org/sax/properties/lexical-handler", this)
        reader.parse(InputSource(BoundedInput(input)))
        return GpxRoute(name, points)
    }

    override fun startDTD(name: String?, publicId: String?, systemId: String?): Nothing =
        throw SAXException("Les rutes no admeten DTD")

    override fun resolveEntity(publicId: String?, systemId: String?): Nothing =
        throw SAXException("Referència XML externa no admesa")

    override fun resolveEntity(name: String?, publicId: String?, baseURI: String?, systemId: String?): Nothing =
        throw SAXException("Referència XML externa no admesa")

    override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
        if (elements.size >= 128) throw SAXException("Massa nivells XML")
        val parent = elements.lastOrNull()
        val tag = localName.ifEmpty { qName.substringAfterLast(':') }
        elements.addLast(tag)
        when (format) {
            TrackFormat.GPX -> when (tag) {
                "trkseg" -> newSegment = true
                "name" -> if (name == null) capture(tag)
                "trkpt", "rtept", "wpt" -> {
                    point = Sample(tag, elements.size).apply {
                        latitude = attributes.getValue("lat")?.finiteNumber()
                        longitude = attributes.getValue("lon")?.finiteNumber()
                    }
                }
                "time", "ele", "hr", "cad", "power" -> if (point != null) capture(tag)
            }
            TrackFormat.TCX -> when (tag) {
                "Lap" -> trackInLap = false
                "Track" -> {
                    // A lap boundary alone is not a pause. A second Track inside one lap is.
                    newSegment = trackInLap
                    trackInLap = true
                }
                "Activity" -> if (name == null) name = attributes.getValue("Sport")?.takeIf { it.isNotBlank() }
                "Trackpoint" -> point = Sample(tag, elements.size)
                "LatitudeDegrees", "LongitudeDegrees" -> if (point != null && parent == "Position") capture(tag)
                "Value" -> if (point != null && parent == "HeartRateBpm") capture(tag)
                "Time", "AltitudeMeters", "Cadence", "Watts" -> if (point != null) capture(tag)
            }
            TrackFormat.KML -> when (tag) {
                "name" -> if (name == null) capture(tag)
                "coordinates" -> if (parent == "LineString" || parent == "LinearRing") {
                    capture(tag)
                    inCoordinates = true
                    pendingSpace = false
                }
                "coord" -> if (parent == "Track" && priority < 2) capture(tag)
            }
            else -> error("Format XML no admès")
        }
    }

    private fun capture(tag: String) {
        field = tag
        text.setLength(0)
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        if (field == null) return
        if (inCoordinates) {
            for (index in start until start + length) {
                val c = ch[index]
                // Exporters sometimes put spaces either side of a comma. Delay splitting until
                // the next non-space character, even across SAX callbacks.
                if (c.isWhitespace()) {
                    pendingSpace = true
                } else {
                    if (pendingSpace && c != ',' && text.lastOrNull() != ',') finishTuple()
                    pendingSpace = false
                    if (text.length >= 256) throw SAXException("Coordenada massa llarga")
                    text.append(c)
                }
            }
        } else {
            if (text.length + length > 16_384) throw SAXException("Camp XML massa llarg")
            text.append(ch, start, length)
        }
    }

    override fun endElement(uri: String, localName: String, qName: String) {
        val depth = elements.size
        val tag = elements.removeLast()
        if (field == tag) {
            if (inCoordinates) {
                finishTuple()
                inCoordinates = false
            } else {
                val value = text.toString().trim()
                when (tag) {
                    "name" -> name = value
                    "coord" -> coordinate(value.split(WHITESPACE), 1)
                    "LatitudeDegrees" -> point?.latitude = value.finiteNumber()
                    "LongitudeDegrees" -> point?.longitude = value.finiteNumber()
                    "time", "Time" -> point?.time = times.read(value)
                    "ele", "AltitudeMeters" -> point?.altitude = value.finiteNumber()
                    "hr", "Value" -> point?.hr = value.finiteNumber()
                    "cad", "Cadence" -> point?.cadence = value.finiteNumber()
                    "power", "Watts" -> point?.power = value.finiteNumber()
                }
            }
            field = null
        }
        val sample = point ?: return
        if (sample.depth != depth) return
        point = null
        val rank = when (sample.tag) {
            "wpt" -> 1
            "rtept" -> 2
            else -> 3
        }
        addPoint(
            rank, sample.latitude, sample.longitude, sample.altitude,
            sample.time, sample.hr, sample.cadence, sample.power,
        )
    }

    private fun finishTuple() {
        if (text.isEmpty()) return
        coordinate(text.split(','), 2)
        text.setLength(0)
    }

    private fun coordinate(parts: List<String>, rank: Int) {
        val lon = parts.getOrNull(0)?.finiteNumber()
        val lat = parts.getOrNull(1)?.finiteNumber()
        addPoint(rank, lat, lon, parts.getOrNull(2)?.finiteNumber())
    }

    // On Android, toDoubleOrNull() runs a regular expression on every scalar.
    private fun String.finiteNumber() = try {
        toDouble().takeIf { it.isFinite() }
    } catch (_: NumberFormatException) {
        null
    }

    /** GPX prefers valid track points over route points over waypoints. KML prefers LineStrings. */
    private fun addPoint(
        rank: Int, lat: Double?, lon: Double?, altitude: Double?,
        time: java.time.Instant? = null, hr: Double? = null, cadence: Double? = null, power: Double? = null,
    ) {
        if (rank < priority || lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) return
        if (rank > priority) {
            points.clear()
            priority = rank
        }
        if (points.size >= 250_000) throw SAXException("Massa punts a la ruta")
        points.add(GpxPoint(lat, lon, altitude, time, hr, cadence, power, newSegment && points.isNotEmpty()))
        newSegment = false
    }

    private companion object {
        val WHITESPACE = Regex("\\s+")
    }
}
