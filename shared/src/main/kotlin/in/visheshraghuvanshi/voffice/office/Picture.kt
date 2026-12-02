package `in`.visheshraghuvanshi.voffice.office

/**
 * An encoded picture of a slide (PNG, JPEG, GIF, BMP or WebP) and its size in pixels, read from the file header. It is decoded only
 * when drawn, by the platform's renderer, at the size it is drawn. Kept encoded, the model needs no platform image type and holds
 * a few hundred KB per picture instead of a decoded bitmap.
 */
class Picture(val bytes: ByteArray, val width: Int, val height: Int) {
    companion object {
        /** Null for pictures without a readable header (EMF, WMF, SVG, TIFF...), which are not drawn. */
        fun of(bytes: ByteArray): Picture? = sizeOf(bytes)?.let { (w, h) -> Picture(bytes, w, h) }

        fun typeOf(b: ByteArray): String? = when {
            b.size >= 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() -> "png"
            b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "jpeg"
            b.size >= 6 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte() -> "gif"
            b.size >= 2 && b[0] == 'B'.code.toByte() && b[1] == 'M'.code.toByte() -> "bmp"
            b.size >= 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "webp"
            else -> null
        }

        /** Width and height in pixels from the header, or null when the format is not one of the above or the header is damaged. */
        fun sizeOf(b: ByteArray): Pair<Int, Int>? = runCatching {
            fun u8(i: Int) = b[i].toInt() and 0xFF
            fun be16(i: Int) = (u8(i) shl 8) or u8(i + 1)
            fun le16(i: Int) = u8(i) or (u8(i + 1) shl 8)
            fun be32(i: Int) = (be16(i) shl 16) or be16(i + 2)
            fun le32(i: Int) = le16(i) or (le16(i + 2) shl 16)
            when (typeOf(b)) {
                "png" -> be32(16) to be32(20)
                "gif" -> le16(6) to le16(8)
                "bmp" -> le32(18) to Math.abs(le32(22))
                "webp" -> when (String(b, 12, 4, Charsets.ISO_8859_1)) {
                    "VP8 " -> (le16(26) and 0x3FFF) to (le16(28) and 0x3FFF)
                    "VP8L" -> { val v = le32(21); ((v and 0x3FFF) + 1) to (((v shr 14) and 0x3FFF) + 1) }
                    "VP8X" -> ((u8(24) or (u8(25) shl 8) or (u8(26) shl 16)) + 1) to ((u8(27) or (u8(28) shl 8) or (u8(29) shl 16)) + 1)
                    else -> null
                }
                "jpeg" -> {
                    // Walk the markers to the first start-of-frame (SOF0..SOF15 except DHT C4, JPG C8, DAC CC).
                    var i = 2; var found: Pair<Int, Int>? = null
                    while (i + 9 < b.size) {
                        if (u8(i) != 0xFF) { i++; continue }
                        val m = u8(i + 1)
                        if (m == 0xFF) { i++; continue }
                        if (m == 0xD8 || m == 0x01 || m in 0xD0..0xD7) { i += 2; continue }
                        if (m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) { found = be16(i + 7) to be16(i + 5); break }
                        i += 2 + be16(i + 2)
                    }
                    found
                }
                else -> null
            }
        }.getOrNull()?.takeIf { it.first > 0 && it.second > 0 }
    }
}

/** A picture re-encoded by the platform. */
class Encoded(val bytes: ByteArray, val ext: String, val w: Int, val h: Int)

/** What the shared code needs from the platform's image codec. */
interface PictureCodec {
    /** Decodes any picture the platform reads and stores it as PNG (with transparency) or JPEG, at most [maxSide] pixels. */
    fun shrink(raw: ByteArray, maxSide: Int): Encoded?
}

object Pictures {
    /** Set at start-up by the platform (Android: BitmapFactory). Without it only PNG / JPEG pictures are accepted, as they are. */
    @Volatile var codec: PictureCodec? = null
}
