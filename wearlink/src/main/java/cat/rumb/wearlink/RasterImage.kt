package cat.rumb.wearlink

import android.graphics.BitmapFactory

/** Only small square raster images are supported. Check dimensions before allocating pixels. */
object RasterImage {
    fun supported(bytes: ByteArray) = size(bytes) != null

    fun size(bytes: ByteArray): Int? {
        if (bytes.size !in 1..MapPack.MAX_TILE_BYTES) return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return options.outWidth.takeIf {
            options.outMimeType in setOf("image/jpeg", "image/png", "image/webp") &&
                it == options.outHeight && it in 64..1024
        }
    }
}
