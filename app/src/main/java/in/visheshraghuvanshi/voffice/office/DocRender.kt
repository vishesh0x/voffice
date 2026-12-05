package `in`.visheshraghuvanshi.voffice.office

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.OutputStream

// Android layout and PDF export of documents (the document model, readers and writers are in the shared module).

    /** Paginated PDF export (A4) drawn with StaticLayout. */
    /**
     * PDF of the document as it looks: its page size and margins, each style's font, size, colour, spacing and line height, run
     * formatting, page breaks, tables and pictures. Paragraphs break across pages line by line.
     */
fun Docx.exportPdf(m: DocModel, out: OutputStream) {
        val pg = m.looks.page.sane()
        val pdf = PdfDocument()
        var cur: PdfDocument.Page? = null
        layoutPages(m, begin = { n -> cur = pdf.startPage(PdfDocument.PageInfo.Builder(pg.wPt.toInt(), pg.hPt.toInt(), n).create()); cur!!.canvas },
            end = { cur?.let { pdf.finishPage(it) } })
        pdf.writeTo(out); pdf.close()
    }

    /** Lays the document out on pages of its own size (points): [begin] gives the canvas of page n, [end] finishes the current page. */
fun Docx.layoutPages(doc: DocModel, begin: (Int) -> android.graphics.Canvas, end: () -> Unit) {
        val m = doc.accepted()   // pages print the text with its tracked changes accepted
        // "Page {PAGE} of {PAGES}" needs the page count before the first page is drawn: lay out once without drawing to count.
        val total = if ((m.header + m.footer + m.firstHeader + m.firstFooter).contains(Notes.PAGES)) {
            val scratch = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
            var n = 0; layoutBody(m, { n = it; android.graphics.Canvas(scratch) }, {}); n
        } else 0
        val pg = m.looks.page.sane()
        val hfPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = 0xFF555555.toInt(); textAlign = Paint.Align.CENTER }
        fun hf(c: android.graphics.Canvas, text: String, baseline: Float, n: Int) {
            if (text.isBlank()) return
            val lines = Notes.fields(text, n, total).split("\n")
            lines.forEachIndexed { i, l -> c.drawText(l, pg.wPt / 2, baseline + i * 11f, hfPaint) }
        }
        // The watermark is drawn first, so the page's text lies over it: large, light grey, corner to corner.
        val wm = m.watermark.trim()
        val wmPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40888888; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; textSize = 100f }
        if (wm.isNotEmpty()) { val diag = Math.hypot(pg.wPt.toDouble(), pg.hPt.toDouble()).toFloat(); wmPaint.textSize = (100f * diag * 0.7f / wmPaint.measureText(wm)).coerceIn(24f, 160f) }
        fun watermark(c: android.graphics.Canvas) {
            if (wm.isEmpty()) return
            c.save(); c.rotate(-Math.toDegrees(Math.atan2(pg.hPt.toDouble(), pg.wPt.toDouble())).toFloat(), pg.wPt / 2, pg.hPt / 2)
            c.drawText(wm, pg.wPt / 2, pg.hPt / 2 - (wmPaint.descent() + wmPaint.ascent()) / 2, wmPaint); c.restore()
        }
        layoutBody(m, begin = { n -> begin(n).also { c ->
            watermark(c)
            val footer = m.footerOn(n)
            hf(c, m.headerOn(n), pg.top / 2 + 3f, n); hf(c, footer, pg.hPt - pg.bottom / 2 - (footer.split("\n").size - 1) * 11f + 3f, n)
        } }, end = end)
    }

    /** The body of [layoutPages]: paragraphs, tables and pictures page by page, then the footnotes. */
private fun layoutBody(m: DocModel, begin: (Int) -> android.graphics.Canvas, end: () -> Unit, onPara: ((Int, Int) -> Unit)? = null) {
        val pg = m.looks.page.sane()
        val top = pg.top; val bottomY = pg.hPt - pg.bottom
        // Newspaper columns: text fills a column top to bottom, then the next, then the next page.
        val cols = pg.cols.coerceIn(1, 4); val gap = if (cols > 1) pg.colGap else 0f
        val width = (pg.textWidth - gap * (cols - 1)) / cols
        var col = 0
        var left = pg.left
        var pageNo = 1
        class Pg(val canvas: android.graphics.Canvas)
        var page = Pg(begin(pageNo))
        var y = top
        fun newPage() { end(); pageNo++; page = Pg(begin(pageNo)); y = top; col = 0; left = pg.left }
        /** Where text goes when the current column is full: the next column, or the next page. */
        fun nextFrame() { if (col < cols - 1) { col++; left = pg.left + col * (width + gap); y = top } else newPage() }
        fun ensure(h: Float) { if (y + h > bottomY && y > top) nextFrame() }
        fun face(font: String?, bold: Boolean, italic: Boolean): Typeface {
            val base = when (DocLooks.family(font)) { 1 -> Typeface.SERIF; 2 -> Typeface.MONOSPACE; else -> if (DocLooks.isLight(font) && !bold) Typeface.create("sans-serif-light", Typeface.NORMAL) else Typeface.SANS_SERIF }
            return Typeface.create(base, when { bold && italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; italic -> Typeface.ITALIC; else -> Typeface.NORMAL })
        }
        /** Draws a laid-out paragraph at [x], continuing on new pages when it does not fit. */
        fun drawLayout(l: StaticLayout, x: Float) {
            var line = 0
            while (line < l.lineCount) {
                var end = line
                while (end < l.lineCount && y + (l.getLineBottom(end) - l.getLineTop(line)) <= bottomY) end++
                if (end == line) { if (y > top) { nextFrame(); continue } else end = line + 1 }   // a line taller than the page still goes somewhere
                val c = page.canvas
                c.save(); c.translate(x, y - l.getLineTop(line)); c.clipRect(0f, l.getLineTop(line).toFloat(), l.width.toFloat(), l.getLineBottom(end - 1).toFloat()); l.draw(c); c.restore()
                y += l.getLineBottom(end - 1) - l.getLineTop(line)
                line = end
                if (line < l.lineCount) nextFrame()
            }
        }
        val body = m.looks.byStyle[PStyle.BODY] ?: m.looks.body
        var num = 0
        // Footnotes are printed after the text, under a short rule, smaller.
        val notes = if (m.footnotes.isEmpty()) emptyList() else listOf(Para(PStyle.BODY, listOf(Run("―――――", size = 9f)))) +
            m.footnotes.mapIndexed { k, t -> Para(PStyle.BODY, listOf(Run("${Notes.sup(k + 1)} $t", size = 9f))).also { it.after = 2f } }
        val all = m.paras + notes
        val pdfNums = DocLists.numbers(all)
        for ((idx, p) in all.withIndex()) {
            if (p.pageBreak && idx > 0 && y > top) newPage()
            val im = p.image; val tb = p.table
            if (onPara != null && idx < m.paras.size && (im != null || tb != null)) onPara(idx, if (y > top && y + 14f > bottomY) pageNo + 1 else pageNo)
            if (im != null) {
                val bm = android.graphics.BitmapFactory.decodeByteArray(im.bytes, 0, im.bytes.size)
                if (bm != null) {
                    val dw = width * im.frac; val dh = dw * bm.height / bm.width
                    ensure(dh)
                    val x = left + when (p.align) { 1 -> (width - dw) / 2; 2 -> width - dw; else -> 0f }
                    page.canvas.drawBitmap(bm, null, android.graphics.RectF(x, y, x + dw, y + dh), Paint(Paint.FILTER_BITMAP_FLAG)); y += dh + 6f; bm.recycle()
                }
                continue
            }
            if (tb != null) {
                val cols = tb.colCount.coerceAtLeast(1); val fr = tb.fractions()
                val xs = FloatArray(cols + 1).also { x -> for (c in 0 until cols) x[c + 1] = x[c] + width * fr.getOrElse(c) { 1f / cols } }
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = body.sizePt; color = if (body.color != 0) body.color else 0xFF000000.toInt(); typeface = face(body.font, false, false) }
                val border = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.5f; color = 0xFF000000.toInt() }
                for (row in tb.cells) {
                    val layouts = (0 until cols).map { c -> val t = row.getOrElse(c) { "" }.ifEmpty { " " }; StaticLayout.Builder.obtain(t, 0, t.length, tp, (xs[c + 1] - xs[c] - 10.8f).toInt().coerceAtLeast(10)).build() }
                    val rh = (layouts.maxOf { it.height } + 2f)
                    ensure(rh)
                    layouts.forEachIndexed { c, l ->
                        if (tb.borders) page.canvas.drawRect(left + xs[c], y, left + xs[c + 1], y + rh, border)
                        page.canvas.save(); page.canvas.translate(left + xs[c] + 5.4f, y + 1f); l.draw(page.canvas); page.canvas.restore()
                    }
                    y += rh
                }
                y += 6f
                continue
            }
            val look = m.looks.of(p)
            val prev = all.getOrNull(idx - 1); val next = all.getOrNull(idx + 1)
            fun same(o: Para?) = o != null && !o.isBlock && (o.styleId ?: o.style.name) == (p.styleId ?: p.style.name)
            val before = if (look.contextual && same(prev)) 0f else p.before ?: look.before
            val after = if (look.contextual && same(next)) 0f else p.after ?: look.after
            num = pdfNums[idx]
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = look.sizePt; color = if (look.color != 0) look.color else 0xFF000000.toInt(); typeface = face(look.font, look.bold, look.italic)
            }
            val label = DocLists.label(p, num)
            val hang = if (label.isNotEmpty()) 18f + 18f * p.level.coerceIn(0, DocLists.MAX) else 0f
            val txt = android.text.SpannableStringBuilder().also { sb ->
                if (p.runs.isEmpty()) sb.append(" ")
                for (r in p.runs) {
                    val st = sb.length; sb.append(r.text); val en = sb.length
                    if (r.b || r.i) sb.setSpan(android.text.style.StyleSpan(if (r.b && r.i) Typeface.BOLD_ITALIC else if (r.b) Typeface.BOLD else Typeface.ITALIC), st, en, 0)
                    if (r.u) sb.setSpan(android.text.style.UnderlineSpan(), st, en, 0)
                    if (r.strike) sb.setSpan(android.text.style.StrikethroughSpan(), st, en, 0)
                    if (r.size > 0f) sb.setSpan(android.text.style.AbsoluteSizeSpan(Math.round(r.size)), st, en, 0)
                    if (r.color != 0) sb.setSpan(android.text.style.ForegroundColorSpan(r.color), st, en, 0)
                    else if (r.link != null) sb.setSpan(android.text.style.ForegroundColorSpan(0xFF1155CC.toInt()), st, en, 0)
                    if (r.link != null && !r.u) sb.setSpan(android.text.style.UnderlineSpan(), st, en, 0)
                    if (r.hl != 0) sb.setSpan(android.text.style.BackgroundColorSpan(r.hl), st, en, 0)
                    if (r.va != 0) {
                        sb.setSpan(if (r.va == 1) android.text.style.SuperscriptSpan() else android.text.style.SubscriptSpan(), st, en, 0)
                        sb.setSpan(android.text.style.RelativeSizeSpan(0.6f), st, en, 0)
                    }
                    r.font?.let { f -> sb.setSpan(android.text.style.TypefaceSpan(face(f, r.b || look.bold, r.i || look.italic)), st, en, 0) }
                }
            }
            val align = when (p.align) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
            val x = left + p.indent + hang
            val layout = StaticLayout.Builder.obtain(txt, 0, txt.length, paint, (width - p.indent - hang).toInt().coerceAtLeast(20)).setAlignment(align)
                .setLineSpacing(0f, (p.line ?: look.line) * 1.0f)
                .setJustificationMode(if (p.align == 3) android.graphics.text.LineBreaker.JUSTIFICATION_MODE_INTER_WORD else android.graphics.text.LineBreaker.JUSTIFICATION_MODE_NONE).build()
            y += if (y > top) before else 0f
            if (onPara != null && idx < m.paras.size) onPara(idx, if (y > top && layout.lineCount > 0 && y + layout.getLineBottom(0) > bottomY) pageNo + 1 else pageNo)
            if (label.isNotEmpty() && layout.lineCount > 0) {   // the list label hangs in the indent, on the first line
                ensure((layout.getLineBottom(0) - layout.getLineTop(0)).toFloat())
                page.canvas.drawText(label, left + p.indent, y + layout.getLineBaseline(0), paint)
            }
            drawLayout(layout, x)
            if (look.ruleBelow != 0) { page.canvas.drawLine(left, y + 4f, left + width, y + 4f, Paint().apply { color = look.ruleBelow; strokeWidth = 0.75f }); y += 5f }
            y += after
        }
        end()
    }

/** The page (1-based) each of the document's paragraphs starts on, as the PDF export and printing lay it out. */
fun Docx.pagesOf(m: DocModel): IntArray {
    val pages = IntArray(m.paras.size) { 1 }
    val scratch = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
    layoutBody(m.accepted(), { android.graphics.Canvas(scratch) }, {}) { i, n -> pages[i] = n }
    scratch.recycle()
    return pages
}
