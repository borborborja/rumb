package cat.rumb.wearlink

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID

class MapPackTest {
    @TempDir lateinit var directory: File
    private val info = MapInfo(
        UUID.randomUUID().toString(), UUID.randomUUID().toString(), 4000, "Riu · Àger", "icgc_topografic", "© ICGC",
    )
    private val first = MapTile(13, 4103, 3120)
    private val second = MapTile(14, 8206, 6241)
    private val bytes = linkedMapOf(first to byteArrayOf(5, 6), second to ByteArray(10003) { it.toByte() })

    private fun sample(): File = File(directory, "test.rmap").apply {
        MapPack.write(this, info, bytes.mapValues { it.value.size }, bytes::getValue)
    }

    @Test fun archiveIsSeekableInAnyOrderAndPreservesUnicodeAndImageBytes() {
        val pack = MapPack.open(sample())
        assertThat(pack.info).isEqualTo(info)
        assertThat(pack.levels).containsExactly(13, 14)
        assertThat(pack.read(second)).isEqualTo(bytes.getValue(second))
        assertThat(pack.read(first)).isEqualTo(bytes.getValue(first))
        assertThat(pack.read(first.parent(12))).isNull()
        assertThat(second.parent(13)).isEqualTo(first)
    }

    @Test fun rejectsTruncationLeftoverBytesAndBadVersions() {
        val file = sample()
        val contents = file.readBytes()
        for (invalid in listOf(
            contents.copyOf(6), contents.copyOf(contents.size - 1), contents + byteArrayOf(0),
            contents.clone().also { it[3] = 4 }, contents.clone().also { it[4] = 127 },
        )) {
            file.writeBytes(invalid)
            assertThatThrownBy { MapPack.open(file) }.isInstanceOf(IllegalArgumentException::class.java)
        }
    }

    @Test fun rejectsBrokenCoordinatesOutOfScopeProvidersAndUnsafeIdentifiers() {
        listOf(-1, 23).forEach { z ->
            assertThatThrownBy { MapTile(z, 0, 0) }.isInstanceOf(IllegalArgumentException::class.java)
        }
        assertThatThrownBy { MapTile(8, 0, 256) }.isInstanceOf(IllegalArgumentException::class.java)
        for (source in listOf("osm", "tracestrack_topo", "esri_imagery", "unknown")) {
            assertThatThrownBy { info.copy(source = source) }.isInstanceOf(IllegalArgumentException::class.java)
        }
        assertThatThrownBy { info.copy(key = "../map") }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { info.copy(transfer = "") }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test fun sizeChecksIncludeIndexAndRequireStableImages() {
        assertThat(MapPack.fits(0, 50)).isFalse()
        assertThat(MapPack.fits(1, MapPack.MAX_BYTES)).isFalse()
        assertThat(MapPack.fits(MapPack.MAX_TILES, MapPack.MAX_BYTES - 200000)).isTrue()
        assertThat(MapPack.fits(MapPack.MAX_TILES + 1, 5000)).isFalse()
        val file = File(directory, "incomplete.rmap")
        assertThatThrownBy { MapPack.write(file, info, mapOf(first to 4), bytes::getValue) }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { MapPack.write(file, info, mapOf(first to MapPack.MAX_TILE_BYTES + 1), bytes::getValue) }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { MapPack.open(file) }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
