package `in`.visheshraghuvanshi.voffice.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File

class FillResult(val file: File, val skipped: List<String>)

/** A rectangle to black out, as fractions of the page (0..1, origin top-left). */
data class RedactBox(val l: Float, val t: Float, val r: Float, val b: Float)

/** A picture (for example a signature) placed on a page: centre and width are fractions of the page (0..1, origin top-left). */
class Stamp(val bmp: Bitmap, val cx: Float, val cy: Float, val w: Float)

/**
 * PDF operations. Everything that touches PDF structure runs in the Rust core ([RustPdf], rust/core/src/pdf*.rs); this object copies the
 * input to a scratch file, calls it, and deals with Android bitmaps (decoding, scaling, JPEG encoding stay on the platform's codecs).
 */
object PdfOps {
    private val rust: PdfBackend get() = RustPdf

    /** Runs [block] on a scratch copy of [uri] (opened with [pw] when given); the copy is deleted afterwards. */
    private inline fun <T> withCopy(ctx: Context, uri: Uri, pw: String? = null, block: (String) -> T): T {
        val tmp = ctx.copyToCache(uri)
        var work = tmp
        try {
            if (!pw.isNullOrEmpty()) {
                work = File(ctx.cacheDir, "unl_${System.nanoTime()}.pdf")
                rust.unlock(tmp.path, pw, work.path)
            }
            return block(work.path)
        } finally { work.delete(); tmp.delete() }
    }

    fun merge(ctx: Context, uris: List<Uri>, out: File): File {
        val tmp = uris.map { ctx.copyToCache(it) }
        try { rust.merge(tmp.map { it.path }, out.path) } finally { tmp.forEach { it.delete() } }
        return out
    }

    /** Keeps the listed pages (zero-based), in that order. */
    fun subset(ctx: Context, uri: Uri, pages: List<Int>, out: File, pw: String? = null): File = organize(ctx, uri, pages.map { PageEdit(it) }, out, pw)

    fun rotateAll(ctx: Context, uri: Uri, deg: Int, out: File): File {
        withCopy(ctx, uri) { rust.rotateAll(it, deg, out.path) }
        return out
    }

    fun protect(ctx: Context, uri: Uri, pw: String, out: File): File {
        withCopy(ctx, uri) { rust.protect(it, pw, out.path) }
        return out
    }

    fun unlock(ctx: Context, uri: Uri, pw: String, out: File): File {
        withCopy(ctx, uri) { rust.unlock(it, pw, out.path) }
        return out
    }

    fun text(ctx: Context, uri: Uri, pw: String?): String = withCopy(ctx, uri, pw) { rust.text(it, "") }
    fun pageText(ctx: Context, uri: Uri, page: Int): String = withCopy(ctx, uri) { rust.pageTexts(it, "") }.getOrElse(page) { "" }

    /** Reorder / rotate / delete / duplicate / insert blank — the Organize pages screen. */
    fun organize(ctx: Context, uri: Uri, edits: List<PageEdit>, out: File, pw: String? = null): File {
        withCopy(ctx, uri, pw) { rust.organize(it, edits, out.path) }
        return out
    }

    fun imagesToPdf(ctx: Context, uris: List<Uri>, out: File): File =
        writeScanPdf(out, uris.size, 0.88f, false) { i -> ImageProc.decodeUri(ctx, uris[i], 2400) to emptyList() }

    /**
     * Writes a PDF of [count] picture pages. [page] produces page i (the bitmap and its OCR lines) and is called once per page, in order;
     * each bitmap is recycled after use. [a4] centres the picture on an A4 sheet, otherwise the page takes the picture's aspect.
     * Inline so that [page] may call suspend functions (OCR) when the caller is itself a coroutine.
     */
    internal inline fun writeScanPdf(out: File, count: Int, quality: Float, a4: Boolean, page: (Int) -> Pair<Bitmap, List<OcrLine>>): File {
        val sink = RustPdf.scanSink()
        for (i in 0 until count) {
            val (bmp, ocr) = page(i)
            val bos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, (quality * 100).toInt().coerceIn(30, 100), bos)
            bmp.recycle()
            sink.addJpegPage(bos.toByteArray(), a4, ocr)
        }
        sink.finish(out.path)
        return out
    }

    /**
     * Recompresses the *embedded images* (downscale + JPEG) and keeps text, vectors and links intact.
     * [flatten] = true re-renders every page as one image instead (smallest, but text is no longer selectable).
     */
    fun compress(ctx: Context, uri: Uri, level: Int, flatten: Boolean, out: File): File {
        val q = floatArrayOf(0.5f, 0.65f, 0.8f)[level]
        if (flatten) {
            val width = intArrayOf(900, 1240, 1654)[level]
            PdfSource.open(ctx, uri).use { s -> writeScanPdf(out, s.pageCount, q, false) { i -> s.render(i, width) to emptyList() } }
            return out
        }
        val maxW = intArrayOf(900, 1400, 2000)[level]
        // The Rust core lists and swaps the embedded images; decoding, scaling and JPEG encoding stay on Android's own codecs.
        withCopy(ctx, uri) { path ->
            val ed = rust.openImages(path)
            for (info in ed.images()) {
                if (!info.recompressible) continue
                if (info.width < 200 && info.height < 200) continue                                  // tiny icons: not worth it
                if (info.jpeg && info.width <= maxW) continue                                         // re-encoding would only lose quality
                if (!info.jpeg && info.width.toLong() * info.height < 150_000) continue                // flat graphics stay lossless
                val px = ed.pixels(info.id)
                var bmp = (if (px.jpeg) BitmapFactory.decodeByteArray(px.data, 0, px.data.size) else rawBitmap(px)) ?: continue
                if (bmp.width > maxW) {
                    val scaled = Bitmap.createScaledBitmap(bmp, maxW, (bmp.height.toLong() * maxW / bmp.width).toInt().coerceAtLeast(1), true)
                    if (scaled !== bmp) bmp.recycle()
                    bmp = scaled
                }
                val bos = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, (q * 100).toInt(), bos)
                bmp.recycle()
                ed.replace(info.id, bos.toByteArray())
            }
            ed.save(out.path)
        }
        return out
    }

    /** Raw 8-bit gray or RGB samples as a bitmap. */
    private fun rawBitmap(px: PdfImagePixels): Bitmap? {
        val n = px.width * px.height
        if (n <= 0 || px.data.size < n * px.comps) return null
        val argb = IntArray(n)
        if (px.comps == 3) for (i in 0 until n) argb[i] = (0xFF shl 24) or ((px.data[i * 3].toInt() and 255) shl 16) or ((px.data[i * 3 + 1].toInt() and 255) shl 8) or (px.data[i * 3 + 2].toInt() and 255)
        else for (i in 0 until n) { val g = px.data[i].toInt() and 255; argb[i] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g }
        return Bitmap.createBitmap(argb, px.width, px.height, Bitmap.Config.ARGB_8888)
    }

    fun toImages(ctx: Context, uri: Uri, base: String, png: Boolean): Int {
        var n = 0
        PdfSource.open(ctx, uri).use { s ->
            for (i in 0 until s.pageCount) {
                val b = s.render(i, 1600)
                try {
                    ctx.saveImageToGallery("$base-${i + 1}.${if (png) "png" else "jpg"}", if (png) "image/png" else "image/jpeg") {
                        b.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it)
                    }
                } finally { b.recycle() }   // one page at a time: long documents would otherwise pile up bitmaps
                n++
            }
        }
        return n
    }

    /**
     * Diagonal grey text on every page. Latin text is written as real (selectable) PDF text in a standard font; any other script
     * (Devanagari, Arabic, CJK, emoji), which the standard fonts cannot show, is drawn by Android's text engine and placed as a
     * transparent picture instead, so it never comes out as "????".
     */
    fun watermark(ctx: Context, uri: Uri, text: String, out: File): File {
        if (text.all { it.code in 0x20..0xFF }) { withCopy(ctx, uri) { rust.watermark(it, text, out.path) }; return out }
        val n = withCopy(ctx, uri) { documents.core.pdfPageCount(it).toInt() }
        val stamp = Stamp(watermarkPicture(text), 0.5f, 0.5f, 0.9f)
        return annotate(ctx, uri, emptyMap(), out, (0 until n).associateWith { listOf(stamp) })
    }

    /** The watermark text at 45°, in the same grey and transparency as the text watermark, on a transparent square. */
    internal fun watermarkPicture(text: String, side: Int = 1000): Bitmap {
        val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb((0.16f * 255).toInt(), 0x59, 0x59, 0x59)
            typeface = android.graphics.Typeface.DEFAULT_BOLD; textAlign = android.graphics.Paint.Align.CENTER; textSize = 100f
        }
        val room = side * 1.3f   // the diagonal, less a margin
        paint.textSize = (100f * room / paint.measureText(text).coerceAtLeast(1f)).coerceIn(24f, side * 0.22f)
        android.graphics.Canvas(bmp).apply {
            rotate(-45f, side / 2f, side / 2f)
            drawText(text, side / 2f, side / 2f - (paint.descent() + paint.ascent()) / 2f, paint)
        }
        return bmp
    }

    fun pageNumbers(ctx: Context, uri: Uri, out: File): File {
        withCopy(ctx, uri) { rust.pageNumbers(it, out.path) }
        return out
    }

    fun formFields(ctx: Context, uri: Uri, pw: String? = null): List<FormField> = withCopy(ctx, uri, pw) { rust.formFields(it) }

    /** Sets the values and draws their appearances; fields that could not be filled are returned in `skipped`. Text the standard
     *  PDF font has no letters for (Hindi, Arabic, Chinese...) is drawn here and used as a picture, so it shows and survives flattening. */
    fun fillForm(ctx: Context, uri: Uri, values: Map<String, String>, flatten: Boolean, out: File, pw: String? = null): FillResult =
        withCopy(ctx, uri, pw) { path ->
            val needPictures = values.values.any { v -> v.any { it.code > 0xFF } }
            val pictures = if (!needPictures) emptyMap() else rust.formFields(path)
                .filter { f -> (f.type == FType.TEXT || f.type == FType.CHOICE) && values[f.name]?.any { it.code > 0xFF } == true }
                .mapNotNull { f -> fieldPicture(values.getValue(f.name), f.width, f.height, f.multiline)?.let { f.name to it } }.toMap()
            FillResult(out, rust.fillForm(path, values, flatten, out.path, pictures))
        }

    /** The value drawn in black on a clear background at 4 pixels a point, sized to fit a [w] x [h] point field like a form font would. */
    internal fun fieldPicture(text: String, w: Float, h: Float, multiline: Boolean): FieldPicture? {
        if (w < 1f || h < 1f) return null
        val scale = (4f).coerceAtMost(2400f / maxOf(w, h))
        val (pw, ph) = (w * scale).toInt().coerceAtLeast(1) to (h * scale).toInt().coerceAtLeast(1)
        val pad = 2f * scale
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK }
        val avail = (pw - 2 * pad).toInt().coerceAtLeast(1)
        fun layout(size: Float, text: CharSequence): android.text.StaticLayout {
            paint.textSize = size
            return android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, avail).setIncludePad(false)
                .apply { if (!multiline) setMaxLines(1).setEllipsize(null) }.build()
        }
        val shown = if (multiline) text else text.replace('\n', ' ')
        var size = if (multiline) 10f * scale else minOf(12f * scale, (ph - 2 * pad) * 0.72f)
        var l = layout(size, shown)
        // Shrink until it fits: wrapped text by height, a single line by width.
        while (size > 3f * scale && (if (multiline) l.height > ph - 2 * pad else paint.measureText(shown) > avail)) {
            size *= 0.9f
            l = layout(size, shown)
        }
        val bmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val top = if (multiline) pad else (ph - l.height) / 2f
        c.translate(pad, top)
        l.draw(c)
        val px = IntArray(pw * ph).also { bmp.getPixels(it, 0, pw, 0, 0, pw, ph) }
        bmp.recycle()
        val rgba = ByteArray(px.size * 4)
        for ((i, p) in px.withIndex()) {
            val a = p ushr 24
            // getPixels gives premultiplied-free ARGB; the text is black, so keep the alpha and the (unpremultiplied) colour.
            rgba[i * 4] = (p shr 16).toByte(); rgba[i * 4 + 1] = (p shr 8).toByte(); rgba[i * 4 + 2] = p.toByte(); rgba[i * 4 + 3] = a.toByte()
        }
        return FieldPicture(rgba, pw, ph)
    }

    /** The boxes of each page after adding a box over every search match in [hits] (with a small margin so accents and descenders
     *  are covered too) to the boxes the page already [has]; a match already boxed is not doubled. Only pages with matches are returned. */
    fun boxesForMatches(hits: Map<Int, List<NRect>>, has: Map<Int, List<RedactBox>>): Map<Int, List<RedactBox>> = hits.mapValues { (pi, rects) ->
        val have = has[pi].orEmpty()
        have + rects.map { r -> val m = (r.b - r.t) * 0.15f; RedactBox((r.l - m).coerceIn(0f, 1f), (r.t - m).coerceIn(0f, 1f), (r.r + m).coerceIn(0f, 1f), (r.b + m).coerceIn(0f, 1f)) }
            .filter { a -> have.none { it.l == a.l && it.t == a.t && it.r == a.r && it.b == a.b } }
    }

    /** Replaces each listed page by a picture of it (the black boxes are already burned into the bitmap), so nothing underneath survives. */
    fun redact(ctx: Context, uri: Uri, pages: Map<Int, Bitmap>, out: File, quality: Int = 88): File {
        val jpegs = pages.mapValues { (_, bmp) -> ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray() }
        withCopy(ctx, uri) { rust.redact(it, jpegs, out.path) }
        return out
    }

    private fun Stamp.raw(): RawStamp {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)   // straight (not premultiplied) ARGB
        val rgba = ByteArray(px.size * 4)
        for (i in px.indices) { val c = px[i]; rgba[i * 4] = (c shr 16).toByte(); rgba[i * 4 + 1] = (c shr 8).toByte(); rgba[i * 4 + 2] = c.toByte(); rgba[i * 4 + 3] = (c ushr 24).toByte() }
        return RawStamp(rgba, bmp.width, bmp.height, cx, cy, w)
    }

    fun annotate(ctx: Context, uri: Uri, strokes: Map<Int, List<Stroke>>, out: File, stamps: Map<Int, List<Stamp>> = emptyMap()): File {
        val raw = stamps.mapValues { (_, list) -> list.map { it.raw() } }
        withCopy(ctx, uri) { rust.annotate(it, strokes, raw, out.path) }
        return out
    }

    fun crop(ctx: Context, uri: Uri, pages: List<Int>, l: Float, t: Float, r: Float, b: Float, out: File, pw: String? = null): File {
        withCopy(ctx, uri, pw) { rust.crop(it, pages, l, t, r, b, out.path) }
        return out
    }

    fun metadata(ctx: Context, uri: Uri, pw: String? = null): Map<String, String> = withCopy(ctx, uri, pw) { rust.metadata(it) }.toMap()

    fun setMetadata(ctx: Context, uri: Uri, title: String, author: String, subject: String, keywords: String, out: File, pw: String? = null): File {
        withCopy(ctx, uri, pw) { rust.setMetadata(it, title, author, subject, keywords, out.path) }
        return out
    }

    fun setOutline(ctx: Context, uri: Uri, marks: List<OutlineItem>, out: File): File {
        withCopy(ctx, uri) { rust.setOutline(it, marks, out.path) }
        return out
    }

    fun comments(ctx: Context, uri: Uri): List<PdfComment> = withCopy(ctx, uri) { rust.comments(it) }

    fun addNote(ctx: Context, uri: Uri, page: Int, x: Float, y: Float, text: String, author: String, out: File): File {
        withCopy(ctx, uri) { rust.addNote(it, page, x, y, text, author, out.path) }
        return out
    }

    fun editComment(ctx: Context, uri: Uri, page: Int, index: Int, text: String?, out: File): File {
        withCopy(ctx, uri) { rust.editComment(it, page, index, text, out.path) }
        return out
    }

    fun pageTexts(ctx: Context, uri: Uri, pw: String? = null): List<String> = withCopy(ctx, uri, pw) { rust.pageTexts(it, "") }
    fun pageRows(ctx: Context, uri: Uri, pw: String? = null): List<List<List<String>>> = withCopy(ctx, uri, pw) { rust.pageRows(it, "") }
}
