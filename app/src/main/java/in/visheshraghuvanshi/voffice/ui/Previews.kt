package `in`.visheshraghuvanshi.voffice.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import `in`.visheshraghuvanshi.voffice.core.ImageProc
import `in`.visheshraghuvanshi.voffice.core.Kind
import `in`.visheshraghuvanshi.voffice.core.PdfSource
import `in`.visheshraghuvanshi.voffice.core.queryMeta
import `in`.visheshraghuvanshi.voffice.office.*
import `in`.visheshraghuvanshi.voffice.office.detect
import `in`.visheshraghuvanshi.voffice.office.draw
import `in`.visheshraghuvanshi.voffice.office.readDoc
import `in`.visheshraghuvanshi.voffice.office.readSheet

/**
 * Small pictures of a file's real content for lists and the "Jump back in" carousel: the first PDF page, the first slide, a miniature
 * of the first page of a document, the top-left corner of a sheet. They come from the same readers and renderers as the viewers,
 * so a preview looks like the file. Call [render] off the main thread; results are cached by file and width.
 */
object Previews {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }
    private val failed = HashSet<String>()

    /** Aspect (width / height) previews of this family are drawn at, so placeholders can reserve the right space. */
    fun aspect(kind: Kind): Float = when (kind) { Kind.SLIDES -> 16f / 9f; Kind.SHEET -> 4f / 3f; Kind.IMAGE -> 1f; else -> 0.75f }

    fun cached(uri: Uri, width: Int): Bitmap? = cache.get("$uri@$width")

    fun render(ctx: Context, uri: Uri, kind: Kind, width: Int): Bitmap? {
        val key = "$uri@$width"
        cache.get(key)?.let { return it }
        synchronized(failed) { if (key in failed) return null }
        val bmp = runCatching {
            when (kind) {
                Kind.PDF -> PdfSource.thumbnail(ctx, uri, 0, width)
                Kind.IMAGE -> ImageProc.decodeUri(ctx, uri, width)
                Kind.SLIDES -> slide(ctx, uri, width)
                Kind.DOC -> page(ctx, uri, width)
                Kind.SHEET -> sheet(ctx, uri, width)
            }
        }.getOrNull()
        if (bmp != null) cache.put(key, bmp) else synchronized(failed) { failed += key }
        return bmp
    }

    private fun slide(ctx: Context, uri: Uri, width: Int): Bitmap? {
        val name = ctx.queryMeta(uri).name
        val deck = when (Formats.detect(ctx, uri, name)) {
            "odp" -> ctx.contentResolver.openInputStream(uri)?.use { OdpDoc(readZip(it)).deck() }
            "ppt" -> ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }.let { b -> runCatching { PptRead.read(b).first }.getOrElse { outlineToDeck(Formats.legacy { Legacy.readPpt(b) }, BThemes[0]) } }
            else -> ctx.contentResolver.openInputStream(uri)?.use { PptxDoc(readZip(it)).deck() }
        } ?: return null
        val s = deck.slides.firstOrNull() ?: return null
        val h = (width * deck.hPt / deck.wPt).toInt().coerceAtLeast(1)
        return Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888).also { Pptx.draw(Canvas(it), s, width.toFloat(), h.toFloat(), deck.wPt) }
    }

    /** First page of a document, laid out like the page: margins, a title, headings, body text, list bullets, table rows. */
    private fun page(ctx: Context, uri: Uri, width: Int): Bitmap {
        val m = Formats.readDoc(ctx, uri, ctx.queryMeta(uri).name)
        val h = (width / 0.75f).toInt()
        val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.WHITE)
        val k = width / 595f   // A4 points -> pixels
        val margin = 54f * k
        var y = margin
        val ink = 0xFF1B1B1B.toInt()
        for (p in m.paras) {
            if (y > h - margin) break
            p.table?.let { t ->
                val rowH = 16f * k; val cw = (width - 2 * margin) / t.colCount.coerceAtLeast(1)
                val line = Paint().apply { color = 0xFF9E9E9E.toInt(); strokeWidth = k.coerceAtLeast(1f) }
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f * k; color = ink }
                for ((r, row) in t.cells.withIndex()) {
                    if (y > h - margin) break
                    c.drawLine(margin, y, width - margin, y, line)
                    row.forEachIndexed { ci, txt -> c.drawText(android.text.TextUtils.ellipsize(txt, tp, cw - 4 * k, android.text.TextUtils.TruncateAt.END).toString(), margin + ci * cw + 2 * k, y + rowH * 0.7f, tp.apply { isFakeBoldText = r == 0 }) }
                    y += rowH
                }
                c.drawLine(margin, y, width - margin, y, line); y += 8f * k
                return@let
            }
            if (p.image != null) { val ih = 80f * k; c.drawRect(margin, y, margin + (width - 2 * margin) * p.image!!.frac, y + ih, Paint().apply { color = 0xFFD7DEE8.toInt() }); y += ih + 8f * k; continue }
            val (size, bold) = when (p.style) { PStyle.TITLE -> 22f to false; PStyle.H1 -> 16f to true; PStyle.H2 -> 13f to true; PStyle.H3 -> 11.5f to true; PStyle.H4 -> 10.5f to true; PStyle.SUBTITLE -> 12f to false; else -> 10f to false }
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size * k; color = ink
                typeface = if (p.style == PStyle.TITLE) Typeface.SERIF else Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            }
            val bullet = p.style == PStyle.BULLET || p.style == PStyle.NUMBER
            val text = (if (bullet) "•  " else "") + p.text
            if (text.isBlank()) { y += size * k * 0.6f; continue }
            val lay = StaticLayout.Builder.obtain(text, 0, text.length, tp, (width - 2 * margin - if (bullet) 10f * k else 0f).toInt().coerceAtLeast(10))
                .setAlignment(when (p.align) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }).setMaxLines(12).build()
            c.save(); c.translate(margin + if (bullet) 10f * k else 0f, y); lay.draw(c); c.restore()
            y += lay.height + size * k * 0.5f
        }
        return bmp
    }

    /** Top-left corner of the first sheet as a grid with column letters and row numbers. */
    private fun sheet(ctx: Context, uri: Uri, width: Int): Bitmap? {
        val s = Formats.readSheet(ctx, uri, ctx.queryMeta(uri).name).sheets.firstOrNull() ?: return null
        val h = (width * 0.75f).toInt()
        val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.WHITE)
        val cols = 4; val rows = 9
        val head = width * 0.09f; val cw = (width - head) / cols; val rh = h / (rows + 1f)
        val fill = Paint().apply { color = 0xFFF1F3F4.toInt() }
        c.drawRect(0f, 0f, width.toFloat(), rh, fill); c.drawRect(0f, 0f, head, h.toFloat(), fill)
        val grid = Paint().apply { color = 0xFFDADCE0.toInt(); strokeWidth = (width / 400f).coerceAtLeast(1f) }
        for (r in 0..rows + 1) c.drawLine(0f, r * rh, width.toFloat(), r * rh, grid)
        c.drawLine(head, 0f, head, h.toFloat(), grid); for (ci in 1..cols) c.drawLine(head + ci * cw, 0f, head + ci * cw, h.toFloat(), grid)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = rh * 0.48f; color = 0xFF202124.toInt() }
        val lp = TextPaint(tp).apply { color = 0xFF5F6368.toInt(); textAlign = Paint.Align.CENTER }
        for (ci in 0 until cols) c.drawText(colName(ci), head + ci * cw + cw / 2, rh * 0.68f, lp)
        for (r in 0 until rows) {
            c.drawText("${r + 1}", head / 2, (r + 1) * rh + rh * 0.68f, lp)
            for (ci in 0 until cols) {
                val v = s.value(r, ci); val txt = s.shown(r, ci); if (txt.isEmpty()) continue
                val f = s.lookOf(r, ci)
                if (f.fill != 0) c.drawRect(head + ci * cw + 1, (r + 1) * rh + 1, head + (ci + 1) * cw - 1, (r + 2) * rh - 1, Paint().apply { color = f.fill })
                tp.isFakeBoldText = f.bold
                val shown = android.text.TextUtils.ellipsize(txt, tp, cw - 6f, android.text.TextUtils.TruncateAt.END).toString()
                val x = if (v is Double) head + (ci + 1) * cw - 3f - tp.measureText(shown) else head + ci * cw + 3f
                c.drawText(shown, x, (r + 1) * rh + rh * 0.68f, tp)
            }
        }
        return bmp
    }
}
