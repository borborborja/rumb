package cat.rumb.wearlink

import cat.rumb.app.data.map.MapSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile

/** Coordinates on the wire and in the renderer always use the XYZ convention. */
data class MapTile(val zoom: Int, val x: Int, val y: Int) {
    init {
        require(zoom in 0..22 && x in 0 until (1 shl zoom) && y in 0 until (1 shl zoom)) {
            "Coordenades de tessel·la incorrectes"
        }
    }

    fun parent(level: Int): MapTile {
        require(level in 0..zoom) { "Nivell incorrecte" }
        return MapTile(level, x shr (zoom - level), y shr (zoom - level))
    }
}

data class MapInfo(
    val key: String, // Stable across updates of the same area.
    val transfer: String, // Unique to this delivery.
    val created: Long,
    val name: String,
    val source: String?,
    val attribution: String,
) {
    init {
        require(Transfer.isTransferId(key) && Transfer.isTransferId(transfer) && created > 0) {
            "Identificador de mapa incorrecte"
        }
        require(name.isNotBlank() && name.length <= 120 && attribution.length <= 512) { "Dades del mapa incorrectes" }
        require(source == null || MapSource.entries.any { it.id == source && it.offlineAllowed && !it.needsApiKey }) {
            "Capa no disponible sense connexió"
        }
    }
}

/**
 * A bounded, seekable raster archive. Only the index and one image need to be in memory.
 * No database, file path, URL template or API key crosses the Data Layer.
 */
class MapPack private constructor(
    val file: File,
    val info: MapInfo,
    private val index: Map<MapTile, Slice>,
) {
    private data class Slice(val offset: Long, val length: Int)
    val tiles get() = index.keys
    val levels = tiles.mapTo(sortedSetOf()) { it.zoom }
    val size = file.length()

    fun read(tile: MapTile): ByteArray? {
        val slice = index[tile] ?: return null
        return RandomAccessFile(file, "r").use { input ->
            input.seek(slice.offset)
            ByteArray(slice.length).also { input.readFully(it) }
        }
    }

    /** Validate sequentially before acknowledging an install. Reuse a single descriptor. */
    fun allImages(check: (ByteArray) -> Boolean): Boolean = RandomAccessFile(file, "r").use { input ->
        input.seek(index.values.first().offset)
        index.values.all { slice -> check(ByteArray(slice.length).also { input.readFully(it) }) }
    }

    companion object {
        const val MAX_MB = 48
        const val MAX_BYTES = MAX_MB * 1024L * 1024L
        const val MAX_TILE_BYTES = 512 * 1024
        const val MAX_TILES = 12_000
        private const val MAGIC = 0x524D5001 // RMP version 1
        private const val INDEX_ENTRY_BYTES = 13
        private const val MAX_INDEX = 4096 + INDEX_ENTRY_BYTES * MAX_TILES

        fun fits(count: Int, bytes: Long): Boolean =
            count in 1..MAX_TILES && bytes in 1..(MAX_BYTES - 4096 - INDEX_ENTRY_BYTES * count)

        /** The caller supplies file-backed images in index order, never a list of bitmap blobs. */
        fun write(file: File, info: MapInfo, sizes: Map<MapTile, Int>, image: (MapTile) -> ByteArray) {
            require(fits(sizes.size, sizes.values.sumOf { it.toLong() })) { "Mapa massa gran o buit" }
            val buffer = ByteArrayOutputStream()
            DataOutputStream(buffer).use { header ->
                header.writeUTF(info.key)
                header.writeUTF(info.transfer)
                header.writeLong(info.created)
                header.writeUTF(info.name)
                header.writeUTF(info.source.orEmpty())
                header.writeUTF(info.attribution)
                header.writeInt(sizes.size)
                sizes.forEach { (tile, length) ->
                    require(length in 1..MAX_TILE_BYTES) { "Mida de tessel·la incorrecta" }
                    header.writeByte(tile.zoom)
                    header.writeInt(tile.x)
                    header.writeInt(tile.y)
                    header.writeInt(length)
                }
            }
            DataOutputStream(file.outputStream().buffered()).use { output ->
                output.writeInt(MAGIC)
                output.writeInt(buffer.size())
                buffer.writeTo(output)
                sizes.forEach { (tile, length) ->
                    val bytes = image(tile)
                    require(bytes.size == length) { "El mapa ha canviat durant l'enviament" }
                    output.write(bytes)
                }
            }
        }

        fun open(file: File): MapPack {
            val size = file.length()
            require(size in 9..MAX_BYTES) { "Mida del mapa incorrecta" }
            val bytes = DataInputStream(file.inputStream()).use { input ->
                require(input.readInt() == MAGIC) { "Versió de mapa desconeguda" }
                val length = input.readInt()
                require(length in 1..MAX_INDEX && length < size - 8) { "Índex de mapa incorrecte" }
                ByteArray(length).also { input.readFully(it) }
            }
            val header = DataInputStream(ByteArrayInputStream(bytes))
            val info = MapInfo(
                header.readUTF(), header.readUTF(), header.readLong(), header.readUTF(),
                header.readUTF().ifEmpty { null }, header.readUTF(),
            )
            val count = header.readInt()
            require(count in 1..MAX_TILES && header.available() == INDEX_ENTRY_BYTES * count) {
                "Nombre de tessel·les incorrecte"
            }
            val index = LinkedHashMap<MapTile, Slice>(count)
            var offset = 8L + bytes.size
            repeat(count) {
                val tile = MapTile(header.readUnsignedByte(), header.readInt(), header.readInt())
                val length = header.readInt()
                require(length in 1..MAX_TILE_BYTES && tile !in index && offset + length <= size) {
                    "Tessel·la incorrecta"
                }
                index[tile] = Slice(offset, length)
                offset += length
            }
            require(offset == size) { "Mapa incomplet" }
            return MapPack(file, info, index)
        }
    }
}
