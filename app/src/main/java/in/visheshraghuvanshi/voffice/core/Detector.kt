package `in`.visheshraghuvanshi.voffice.core

import android.graphics.Bitmap
import java.nio.ByteBuffer
import kotlin.math.max

/**
 * Document detection and scan clean-up. The pixel work runs in the Rust core ([RustScan], rust/core/src/imaging); this object converts bitmaps
 * to RGBA bytes and back. Every function returns null if the native call fails, and callers then keep the unfiltered picture.
 */
object Detector {
    private fun pixels(b: Bitmap): ByteArray {
        val s = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
        try { return ByteBuffer.allocate(s.width * s.height * 4).also { s.copyPixelsToBuffer(it) }.array() }
        finally { if (s !== b) s.recycle() }
    }

    private fun bitmapOf(px: ByteArray, w: Int, h: Int): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(ByteBuffer.wrap(px)) }

    private fun pts(f: FloatArray) = List(4) { Pt(f[it * 2].coerceIn(0f, 1f), f[it * 2 + 1].coerceIn(0f, 1f)) }

    /** The page corners (TL, TR, BR, BL; 0..1) in a photo, or null when no page is found. */
    fun detect(src: Bitmap): List<Pt>? = try {
        val s = 480f / max(src.width, src.height)
        val small = if (s < 1f) Bitmap.createScaledBitmap(src, (src.width * s).toInt(), (src.height * s).toInt(), true) else src
        try { RustScan.detect(pixels(small), small.width, small.height)?.let(::pts) } finally { if (small !== src) small.recycle() }
    } catch (_: Throwable) { null }

    /** Live-preview detection on a camera Y plane; the corners are in the frame after [rotation], whose size is returned with them. */
    fun detectFrame(y: ByteArray, w: Int, h: Int, rowStride: Int, rotation: Int): Triple<List<Pt>?, Int, Int>? = try {
        RustScan.detectFrame(y, w, h, rowStride, rotation)?.let { Triple(it.corners?.let(::pts), it.width, it.height) }
    } catch (_: Throwable) { null }

    /** Shadow removal that keeps colour. */
    fun magicColor(src: Bitmap): Bitmap? = try {
        bitmapOf(RustScan.enhanceColor(pixels(src), src.width, src.height), src.width, src.height)
    } catch (_: Throwable) { null }

    /** Clean paper: white page, crisp ink; [bw] makes it pure black and white. */
    fun cleanPaper(src: Bitmap, bw: Boolean): Bitmap? = try {
        bitmapOf(RustScan.cleanPaper(pixels(src), src.width, src.height, bw), src.width, src.height)
    } catch (_: Throwable) { null }

    /**
     * The filter that suits a page: Clean paper for black-on-white text (receipts and faint print come out dark), Magic colour for pages with
     * colour or pictures, and the photo as it is when it is not a document. Looked at on a small copy, so it is quick.
     */
    fun suggestFilter(src: Bitmap): ScanFilter? = try {
        val s = 900f / max(src.width, src.height)
        val small = if (s < 1f) Bitmap.createScaledBitmap(src, (src.width * s).toInt().coerceAtLeast(1), (src.height * s).toInt().coerceAtLeast(1), true) else src
        try {
            when (RustScan.pageKind(pixels(small), small.width, small.height)) { 0 -> ScanFilter.ORIGINAL; 1 -> ScanFilter.ENHANCE; else -> ScanFilter.WHITEPAPER }
        } finally { if (small !== src) small.recycle() }
    } catch (_: Throwable) { null }
}
