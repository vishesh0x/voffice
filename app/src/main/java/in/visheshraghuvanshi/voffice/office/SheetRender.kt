package `in`.visheshraghuvanshi.voffice.office

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.OutputStream

/**
 * A sheet as PDF pages (A4 landscape): the used range as a grid with the shown values (number formats applied), bold / italic,
 * alignment and fills. Columns are as wide as their content (within limits); rows and columns that do not fit go on further pages,
 * rows first, as spreadsheets print.
 */
object SheetRender {
    private const val PW = 842f; private const val PH = 595f; private const val M = 28f
    private const val ROW = 16f; private const val HEAD_W = 30f; private const val FONT = 8.5f

    fun exportPdf(s: Sheet, out: OutputStream) {
        val pdf = PdfDocument(); var page: PdfDocument.Page? = null
        layoutPages(s, begin = { n -> page = pdf.startPage(PdfDocument.PageInfo.Builder(PW.toInt(), PH.toInt(), n).create()); page!!.canvas }, end = { page?.let { pdf.finishPage(it) } })
        pdf.writeTo(out); pdf.close()
    }

    /** Page size in points (A4 landscape). */
    val pageSize get() = PW to PH

    /** Lays the sheet out on pages: [begin] gives the canvas of page n (in points), [end] finishes it. Returns the page count. */
    fun layoutPages(s: Sheet, begin: (Int) -> android.graphics.Canvas, end: () -> Unit): Int {
        val rows = maxOf(1, s.rows); val cols = maxOf(1, s.cols)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = FONT }
        val widths = FloatArray(cols) { c -> ((0 until rows).maxOfOrNull { r -> paint.measureText(s.shown(r, c)) } ?: 0f).plus(10f).coerceIn(36f, 220f) }
        // Column chunks that fit the page width, row chunks that fit its height.
        val colChunks = ArrayList<IntRange>(); var start = 0; var w = HEAD_W
        for (c in 0 until cols) { if (w + widths[c] > PW - 2 * M && c > start) { colChunks += start until c; start = c; w = HEAD_W }; w += widths[c] }
        colChunks += start until cols
        val perPage = ((PH - 2 * M) / ROW).toInt() - 1
        var n = 1
        val grid = Paint().apply { color = 0xFFBDBDBD.toInt(); strokeWidth = 0.5f }
        val headFill = Paint().apply { color = 0xFFF0F0F0.toInt() }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = FONT; color = 0xFF202020.toInt() }
        val headInk = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = FONT - 0.5f; color = 0xFF606060.toInt(); textAlign = Paint.Align.CENTER }
        for (rs in 0 until rows step perPage) for (cc in colChunks) {
            val cv = begin(n++)
            val re = minOf(rows, rs + perPage)
            // Header row (column letters) and header column (row numbers)
            var x = M + HEAD_W
            cv.drawRect(M, M, x + cc.sumOf { widths[it].toDouble() }.toFloat(), M + ROW, headFill)
            for (c in cc) { cv.drawText(colName(c), x + widths[c] / 2, M + ROW - 4.5f, headInk); x += widths[c] }
            for (r in rs until re) {
                val y = M + ROW * (r - rs + 1)
                cv.drawRect(M, y, M + HEAD_W, y + ROW, headFill)
                cv.drawText("${r + 1}", M + HEAD_W / 2, y + ROW - 4.5f, headInk)
                x = M + HEAD_W
                for (c in cc) {
                    val f = s.lookOf(r, c); val wC = widths[c]
                    if (f.fill != 0) cv.drawRect(x, y, x + wC, y + ROW, Paint().apply { color = f.fill })
                    val v = s.value(r, c); val text = s.shown(r, c)
                    if (text.isNotEmpty()) {
                        ink.typeface = Typeface.create(Typeface.SANS_SERIF, when { f.bold && f.italic -> Typeface.BOLD_ITALIC; f.bold -> Typeface.BOLD; f.italic -> Typeface.ITALIC; else -> Typeface.NORMAL })
                        val align = when (f.align) { 1 -> 0; 2 -> 1; 3 -> 2; else -> if (v is Double) 2 else 0 }
                        ink.textAlign = when (align) { 1 -> Paint.Align.CENTER; 2 -> Paint.Align.RIGHT; else -> Paint.Align.LEFT }
                        val tx = when (align) { 1 -> x + wC / 2; 2 -> x + wC - 4f; else -> x + 4f }
                        cv.save(); cv.clipRect(x, y, x + wC, y + ROW); cv.drawText(text, tx, y + ROW - 4.5f, ink); cv.restore()
                    }
                    x += wC
                }
            }
            // Grid lines
            val right = M + HEAD_W + cc.sumOf { widths[it].toDouble() }.toFloat(); val bottom = M + ROW * (re - rs + 1)
            for (i in 0..(re - rs + 1)) cv.drawLine(M, M + ROW * i, right, M + ROW * i, grid)
            x = M; cv.drawLine(x, M, x, bottom, grid); x += HEAD_W; cv.drawLine(x, M, x, bottom, grid)
            for (c in cc) { x += widths[c]; cv.drawLine(x, M, x, bottom, grid) }
            end()
        }
        return n - 1
    }
}
