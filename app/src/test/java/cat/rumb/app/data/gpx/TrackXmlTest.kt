package cat.rumb.app.data.gpx

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.xml.sax.SAXException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TrackXmlTest {
    @Test
    fun keepsTheHighestPriorityValidGeometryAndOnlyFiniteMeasurements() {
        val route = Gpx.read(
            """<gpx><wpt lat="1" lon="2"/><rtept lat="3" lon="4"/>
                <trkpt lat="NaN" lon="2"/><trkpt lat="91" lon="44"/>
                <trkpt lat="5" lon="181"/><trkpt lat="42" lon="2"><ele>NaN</ele>
                <extensions><hr>Infinity</hr></extensions></trkpt><wpt lat="6" lon="6"/>
                </gpx>""".byteInputStream(),
        )
        assertThat(route.points).containsExactly(GpxPoint(42.0, 2.0))
        val fallback = Gpx.read("""<gpx><rtept lat="1" lon="2"/><trkpt lat="0" lon="bad"/></gpx>""".byteInputStream())
        assertThat(fallback.points).containsExactly(GpxPoint(1.0, 2.0))
    }

    @Test
    fun trackDocumentsNeedNoDtdAndNeverReturnAPartialTrack() {
        for (reader in listOf(Gpx::read, Kml::read, Tcx::read)) {
            assertThatThrownBy { reader("<!DOCTYPE gpx><gpx/>".byteInputStream()) }
                .isInstanceOf(SAXException::class.java)
            assertThatThrownBy { reader("<gpx><trkpt lat=\"1\" lon=\"2\"/>".byteInputStream()) }
                .isInstanceOf(SAXException::class.java)
        }
    }

    @Test
    fun byteLimitsWorkWithSingleReadsBulkReadsAndSkips() {
        val bytes = "12345".toByteArray()
        assertThat(BoundedInput(bytes.inputStream(), 5).readBytes()).isEqualTo(bytes)
        assertThatThrownBy { BoundedInput(bytes.inputStream(), 4).readBytes() }.isInstanceOf(IOException::class.java)
        val stream = BoundedInput(bytes.inputStream(), 3)
        assertThat(stream.skip(3)).isEqualTo(3)
        assertThatThrownBy { stream.read() }.isInstanceOf(IOException::class.java)
    }

    @Test
    fun kmzConsumesAttachmentsAndUnderstandsCoordinatesAcrossTextChunks() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("assets/icon"))
            zip.write(ByteArray(4096))
            zip.putNextEntry(ZipEntry("nested/DOC.KML"))
            zip.write(
                """<kml xmlns:gx="http://www.google.com/kml/ext/2.2">
                   <gx:Track><gx:coord>2 41 45</gx:coord></gx:Track>
                   <LineString><coordinates> 3, 42 <![CDATA[, 100  4]]>, 43, 101
                   5,91,0 </coordinates></LineString></kml>""".toByteArray(),
            )
        }
        val points = Kml.readKmz(bytes.toByteArray().inputStream()).points
        assertThat(points).containsExactly(GpxPoint(42.0, 3.0, 100.0), GpxPoint(43.0, 4.0, 101.0))
    }

    @Test
    fun largeKmlLineStringIsParsedAcrossManySaxCallbacks() {
        val xml = "<kml><LineString><coordinates>" + "2.4,41.8,31 ".repeat(20_000) + "</coordinates></LineString></kml>"
        val points = Kml.read(xml.byteInputStream()).points
        assertThat(points).hasSize(20_000)
        assertThat(points.last()).isEqualTo(GpxPoint(41.8, 2.4, 31.0))
    }

    @Test
    fun gxTrackAndTcxIgnoreUnrelatedMeasurements() {
        val gx = """<kml xmlns:gx="http://www.google.com/kml/ext/2.2"><gx:Track><gx:coord>2 41 45</gx:coord></gx:Track></kml>"""
        assertThat(Kml.read(gx.byteInputStream()).points).containsExactly(GpxPoint(41.0, 2.0, 45.0))
        val tcx = """<Activity><Trackpoint><Position><LatitudeDegrees>1</LatitudeDegrees>
            <LongitudeDegrees>2</LongitudeDegrees></Position><Value>1</Value>
            <HeartRateBpm><Value>120</Value></HeartRateBpm><Cadence>84</Cadence>
            <Extensions><Watts>210</Watts></Extensions></Trackpoint></Activity>"""
        assertThat(Tcx.read(tcx.byteInputStream()).points)
            .containsExactly(GpxPoint(1.0, 2.0, heartRate = 120.0, cadence = 84.0, power = 210.0))
    }
}
