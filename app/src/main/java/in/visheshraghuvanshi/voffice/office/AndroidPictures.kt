package `in`.visheshraghuvanshi.voffice.office

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream

/** Android side of [Picture]s: re-encoding through BitmapFactory, and decoded bitmaps for drawing, cached per picture. */
object AndroidPictures : PictureCodec {
    override fun shrink(raw: ByteArray, maxSide: Int): Encoded? {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, b)
        if (b.outWidth <= 0 || b.outHeight <= 0) return null
        var sample = 1; while (maxOf(b.outWidth, b.outHeight) / sample > maxSide) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val asPng = Picture.typeOf(raw) == "png" || bmp.hasAlpha(); val os = ByteArrayOutputStream()
        bmp.compress(if (asPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 88, os)
        return Encoded(os.toByteArray(), if (asPng) "png" else "jpeg", bmp.width, bmp.height)
    }

    private class Key(val p: Picture, val sample: Int) {
        override fun equals(other: Any?) = other is Key && other.p === p && other.sample == sample
        override fun hashCode() = System.identityHashCode(p) * 31 + sample
    }
    private val cache = object : LruCache<Key, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: Key, value: Bitmap) = value.byteCount
    }

    /** The picture decoded for drawing about [drawPx] pixels wide or high (never more than 1600 px), or null when it can't be decoded. */
    fun bitmap(p: Picture, drawPx: Int): Bitmap? {
        val target = drawPx.coerceIn(64, 1600)
        var sample = 1; while (maxOf(p.width, p.height) / (sample * 2) >= target) sample *= 2
        val key = Key(p, sample)
        cache.get(key)?.let { return it }
        return BitmapFactory.decodeByteArray(p.bytes, 0, p.bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.also { cache.put(key, it) }
    }
}
