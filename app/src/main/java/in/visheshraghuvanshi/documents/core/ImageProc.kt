package `in`.visheshraghuvanshi.documents.core

import `in`.visheshraghuvanshi.documents.R
import androidx.annotation.StringRes
import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlin.math.hypot
import kotlin.math.max

enum class ScanFilter(@StringRes val label: Int) { ORIGINAL(R.string.filter_original), ENHANCE(R.string.filter_magic_colour), WHITEPAPER(R.string.filter_clean_paper), GRAY(R.string.filter_grayscale), BW(R.string.filter_black_white) }

/** Normalised corner points (0..1) in TL, TR, BR, BL order. */
data class Pt(val x: Float, val y: Float)
val FullCorners = listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f))

object ImageProc {
    fun decode(path: String, maxDim: Int): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var s = 1
        while (max(o.outWidth, o.outHeight) / (s * 2) >= maxDim) s *= 2
        val bm = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
            ?: throw java.io.IOException("Cannot decode image")
        val deg = when (runCatching { ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) {
            6 -> 90; 3 -> 180; 8 -> 270; else -> 0
        }
        return rotatedAndScaled(bm, deg, maxDim)
    }

    /** Applies the EXIF rotation and the size cap, recycling the bitmaps that each step replaces. */
    private fun rotatedAndScaled(bm: Bitmap, deg: Int, maxDim: Int): Bitmap {
        val r = rotate(bm, deg); if (r !== bm) bm.recycle()
        val s = scaleDown(r, maxDim); if (s !== r) r.recycle()
        return s
    }

    fun decodeUri(ctx: Context, uri: Uri, maxDim: Int): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        (ctx.contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException(ctx.getString(R.string.cant_open_image_msg))).use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (max(o.outWidth, o.outHeight) / (s * 2) >= maxDim) s *= 2
        val bm = ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
            ?: throw java.io.IOException(ctx.getString(R.string.image_format_unsupported))
        val deg = runCatching { ctx.contentResolver.openInputStream(uri)!!.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1).let { when (it) { 6 -> 90; 3 -> 180; 8 -> 270; else -> 0 } }
        return rotatedAndScaled(bm, deg, maxDim)
    }

    fun rotate(b: Bitmap, deg: Int): Bitmap {
        if (deg % 360 == 0) return b
        val m = Matrix().apply { postRotate(deg.toFloat()) }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }

    fun scaleDown(b: Bitmap, maxDim: Int): Bitmap {
        val s = maxDim.toFloat() / max(b.width, b.height)
        if (s >= 1f) return b
        return Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true)
    }

    fun warp(src: Bitmap, c: List<Pt>): Bitmap {
        if (c == FullCorners) return src
        val w = src.width.toFloat(); val h = src.height.toFloat()
        val p = c.map { PointF(it.x * w, it.y * h) }
        fun d(a: PointF, b: PointF) = hypot(a.x - b.x, a.y - b.y)
        val ow = max(d(p[0], p[1]), d(p[3], p[2])).toInt().coerceIn(32, 4000)
        val oh = max(d(p[0], p[3]), d(p[1], p[2])).toInt().coerceIn(32, 4000)
        val s = floatArrayOf(p[0].x, p[0].y, p[1].x, p[1].y, p[2].x, p[2].y, p[3].x, p[3].y)
        val dst = floatArrayOf(0f, 0f, ow.toFloat(), 0f, ow.toFloat(), oh.toFloat(), 0f, oh.toFloat())
        val m = Matrix().apply { setPolyToPoly(s, 0, dst, 0, 4) }
        val out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    fun filter(b: Bitmap, f: ScanFilter): Bitmap {
        if (f == ScanFilter.ORIGINAL) return b
        // The Rust filters remove shadows / uneven light; the colour-matrix paths below are the fallback if the native call fails.
        when (f) {
            ScanFilter.ENHANCE -> Detector.magicColor(b)?.let { return it }
            ScanFilter.WHITEPAPER -> Detector.cleanPaper(b, false)?.let { return it }
            ScanFilter.BW -> Detector.cleanPaper(b, true)?.let { return it }
            else -> {}
        }
        return matrixFilter(b, f)
    }

    private fun matrixFilter(b: Bitmap, f: ScanFilter): Bitmap {
        val cm = ColorMatrix()
        when (f) {
            ScanFilter.ENHANCE, ScanFilter.WHITEPAPER -> { val c = 1.35f; val t = (1 - c) * 128f + 12f
                cm.set(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)) }
            ScanFilter.GRAY -> { cm.setSaturation(0f)
                val c = 1.2f; val t = (1 - c) * 128f
                cm.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f))) }
            else -> { val s = 5f; val t = (-0.5f * s + 0.5f) * 255f
                cm.set(floatArrayOf(0.299f * s, 0.587f * s, 0.114f * s, 0f, t, 0.299f * s, 0.587f * s, 0.114f * s, 0f, t, 0.299f * s, 0.587f * s, 0.114f * s, 0f, t, 0f, 0f, 0f, 1f, 0f)) }
        }
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })
        return out
    }

    /**
     * Rotate, crop and filter one scan. [base] is left untouched (callers keep it for re-editing); every intermediate full-size bitmap
     * is recycled as soon as the next step has produced its own copy, so a 12 MP page needs two bitmaps at a time instead of four.
     */
    fun process(base: Bitmap, rotation: Int, corners: List<Pt>, f: ScanFilter): Bitmap {
        val rotated = rotate(base, rotation)
        val warped = warp(rotated, corners)
        if (rotated !== base && rotated !== warped) rotated.recycle()
        val out = filter(warped, f)
        if (warped !== base && warped !== out) warped.recycle()
        return out
    }
}

fun File.ensureParent(): File = apply { parentFile?.mkdirs() }
