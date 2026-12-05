package `in`.visheshraghuvanshi.voffice.office

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.OutputStream

// Android drawing of slides (the slide model, readers and writers are in the shared module).

private fun luminance(c: Int) = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0

/** Draws a preset shape (for menus: the same outline a slide shows). */
fun Pptx.drawShape(c: Canvas, geom: String, l: Float, t: Float, w: Float, h: Float, p: Paint) = drawGeom(c, geom, l, t, w, h, p)

private fun drawGeom(c: Canvas, geom: String, l: Float, t: Float, w: Float, h: Float, p: Paint) {
        val r = l + w; val b = t + h
        fun poly(vararg pts: Float) { val path = Path(); path.moveTo(pts[0], pts[1]); var i = 2; while (i < pts.size) { path.lineTo(pts[i], pts[i + 1]); i += 2 }; path.close(); c.drawPath(path, p) }
        when (geom) {
            "line" -> if (p.style != Paint.Style.FILL) c.drawLine(l, t, r, b, p)
            "lineInv" -> if (p.style != Paint.Style.FILL) c.drawLine(l, b, r, t, p)
            "ellipse" -> c.drawOval(RectF(l, t, r, b), p)
            "roundRect" -> { val rad = minOf(w, h) * 0.16f; c.drawRoundRect(RectF(l, t, r, b), rad, rad, p) }
            "triangle" -> poly(l + w / 2, t, r, b, l, b)
            "rightArrow" -> poly(l, t + h * 0.3f, l + w * 0.6f, t + h * 0.3f, l + w * 0.6f, t, r, t + h / 2, l + w * 0.6f, b, l + w * 0.6f, t + h * 0.7f, l, t + h * 0.7f)
            "star5" -> {
                val pts = FloatArray(20); val cx = l + w / 2; val cy = t + h / 2
                for (k in 0 until 10) { val ang = Math.toRadians(-90.0 + k * 36.0); val f = if (k % 2 == 0) 1f else 0.4f
                    pts[k * 2] = cx + (w / 2) * f * Math.cos(ang).toFloat(); pts[k * 2 + 1] = cy + (h / 2) * f * Math.sin(ang).toFloat() }
                poly(*pts)
            }
            "diamond" -> poly(l + w / 2, t, r, t + h / 2, l + w / 2, b, l, t + h / 2)
            "pentagon" -> poly(l + w / 2, t, r, t + h * 0.38f, l + w * 0.81f, b, l + w * 0.19f, b, l, t + h * 0.38f)
            "hexagon" -> poly(l + w * 0.25f, t, l + w * 0.75f, t, r, t + h / 2, l + w * 0.75f, b, l + w * 0.25f, b, l, t + h / 2)
            "octagon" -> { val a = 0.29f; poly(l + w * a, t, r - w * a, t, r, t + h * a, r, b - h * a, r - w * a, b, l + w * a, b, l, b - h * a, l, t + h * a) }
            "parallelogram" -> poly(l + w * 0.25f, t, r, t, r - w * 0.25f, b, l, b)
            "leftArrow" -> poly(r, t + h * 0.3f, l + w * 0.4f, t + h * 0.3f, l + w * 0.4f, t, l, t + h / 2, l + w * 0.4f, b, l + w * 0.4f, t + h * 0.7f, r, t + h * 0.7f)
            "upArrow" -> poly(l + w * 0.3f, b, l + w * 0.3f, t + h * 0.4f, l, t + h * 0.4f, l + w / 2, t, r, t + h * 0.4f, l + w * 0.7f, t + h * 0.4f, l + w * 0.7f, b)
            "downArrow" -> poly(l + w * 0.3f, t, l + w * 0.3f, t + h * 0.6f, l, t + h * 0.6f, l + w / 2, b, r, t + h * 0.6f, l + w * 0.7f, t + h * 0.6f, l + w * 0.7f, t)
            "chevron" -> poly(l, t, r - w * 0.3f, t, r, t + h / 2, r - w * 0.3f, b, l, b, l + w * 0.3f, t + h / 2)
            "plus" -> { val a = 0.3f; poly(l + w * a, t, r - w * a, t, r - w * a, t + h * a, r, t + h * a, r, b - h * a, r - w * a, b - h * a, r - w * a, b, l + w * a, b, l + w * a, b - h * a, l, b - h * a, l, t + h * a, l + w * a, t + h * a) }
            "wedgeRectCallout" -> poly(l, t, r, t, r, t + h * 0.78f, l + w * 0.42f, t + h * 0.78f, l + w * 0.2f, b, l + w * 0.25f, t + h * 0.78f, l, t + h * 0.78f)
            "heart" -> {
                val path = Path(); path.moveTo(l + w / 2, t + h * 0.28f)
                path.cubicTo(l + w * 0.5f, t - h * 0.05f, l - w * 0.05f, t, l + w * 0.02f, t + h * 0.38f)
                path.cubicTo(l + w * 0.08f, t + h * 0.65f, l + w * 0.4f, t + h * 0.8f, l + w / 2, b)
                path.cubicTo(l + w * 0.6f, t + h * 0.8f, l + w * 0.92f, t + h * 0.65f, r - w * 0.02f, t + h * 0.38f)
                path.cubicTo(r + w * 0.05f, t, l + w * 0.5f, t - h * 0.05f, l + w / 2, t + h * 0.28f)
                path.close(); c.drawPath(path, p)
            }
            else -> c.drawRect(l, t, r, b, p)
        }
    }

fun Pptx.draw(c: Canvas, s: SlideM, w: Float, h: Float, wPt: Float) {
        val bg = s.bg ?: Color.WHITE
        if (!s.layer) c.drawColor(bg)   // a layer is drawn over its slide: only the shapes, text coloured for the slide's background
        val dark = luminance(bg) < 0.4
        val k = w / wPt
        val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
        val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = (1.2f * k).coerceAtLeast(1f) }
        for (sh in s.shapes) {
            val l = sh.x * w; val t = sh.y * h; val bw = sh.w * w; val bh = sh.h * h
            c.save()
            if (sh.rotation != 0f) c.rotate(sh.rotation, l + bw / 2, t + bh / 2)
            sh.fill?.let { fillP.color = it; drawGeom(c, sh.geom, l, t, bw, bh, fillP) }
            sh.image?.let { AndroidPictures.bitmap(it, maxOf(bw, bh).toInt()) }?.let { c.drawBitmap(it, null, RectF(l, t, l + bw, t + bh), Paint(Paint.FILTER_BITMAP_FLAG)) }
            if (sh.table == null) sh.line?.let { lineP.color = it; drawGeom(c, sh.geom, l, t, bw, bh, lineP) }
            sh.table?.let { drawTable(c, it, l, t, bw, bh, k, sh.line ?: 0xFF333333.toInt(), dark, sh.tableFill) }
            sh.chart?.let { drawChart(c, it, l, t, bw, bh, k, dark) }
            if (sh.lines.isNotEmpty()) drawText(c, sh, l, t, bw, bh, k, sh.fill?.let { luminance(it) < 0.4 } ?: dark)
            c.restore()
        }
    }

/** The Android family closest to a font named in a file: serif and monospace faces map to those, the rest to sans. */
private fun familyOf(font: String?): Typeface {
    val f = font?.lowercase() ?: return Typeface.SANS_SERIF
    return when {
        listOf("times", "georgia", "garamond", "cambria", "serif", "book antiqua", "palatino", "baskerville").any { it in f } && "sans" !in f -> Typeface.SERIF
        listOf("courier", "mono", "consolas", "menlo").any { it in f } -> Typeface.MONOSPACE
        else -> Typeface.SANS_SERIF
    }
}

private fun drawText(c: Canvas, sh: SShape, l: Float, t: Float, bw: Float, bh: Float, k: Float, dark: Boolean) {
        val insetX = 7.2f * k; val insetY = 3.6f * k
        var scale = 1f
        var layouts: List<Triple<StaticLayout, Float, Float>> = emptyList()   // layout, gap after, x indent
        var total = 0f
        for (attempt in 0 until 10) {   // shrink to fit, like PowerPoint's "shrink text on overflow"
            layouts = sh.lines.map { ln ->
                val size = (ln.sizePt * k * scale).coerceAtLeast(2f)
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = size
                    color = ln.color ?: if (dark) Color.WHITE else 0xFF111111.toInt()
                    typeface = Typeface.create(familyOf(ln.font), when { ln.bold && ln.italic -> Typeface.BOLD_ITALIC; ln.bold -> Typeface.BOLD; ln.italic -> Typeface.ITALIC; else -> Typeface.NORMAL })
                    isUnderlineText = ln.underline
                }
                val indent = ln.level * 27f * k * scale + if (ln.bullet) size * 1.1f else 0f
                val align = when (if (ln.align >= 0) ln.align else if (sh.center) 1 else 0) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
                val width = (bw - 2 * insetX - indent).toInt().coerceAtLeast(8)
                val lay = StaticLayout.Builder.obtain(ln.text, 0, ln.text.length, tp, width).setAlignment(align).setLineSpacing(0f, 0.95f * ln.spacing).setIncludePad(false).build()
                Triple(lay, size * 0.3f, indent)
            }
            total = layouts.sumOf { (it.first.height + it.second).toDouble() }.toFloat() - (layouts.lastOrNull()?.second ?: 0f)
            if (total <= bh - 2 * insetY) break
            scale *= 0.9f
        }
        val anchor = if (sh.anchor >= 0) sh.anchor else if (sh.center) 1 else 0
        var y = when (anchor) { 1 -> t + (bh - total) / 2f; 2 -> t + bh - insetY - total; else -> t + insetY }
        for ((i, tr) in layouts.withIndex()) {
            val (lay, gap, indent) = tr; val ln = sh.lines[i]
            if (ln.bullet) {
                val bp = TextPaint(lay.paint).apply { isUnderlineText = false }
                val lineLeft = lay.getLineLeft(0)
                c.drawText(ln.bulletChar, l + insetX + indent - lay.paint.textSize * 1.1f + lineLeft, y - lay.paint.ascent(), bp)
            }
            c.save(); c.translate(l + insetX + indent, y); lay.draw(c); c.restore()
            y += lay.height + gap
        }
    }

private fun drawTable(c: Canvas, rows: List<List<String>>, l: Float, t: Float, bw: Float, bh: Float, k: Float, line: Int, dark: Boolean, fills: List<List<Int?>>? = null) {
        val nCols = rows.maxOf { it.size }.coerceAtLeast(1)
        val cw = bw / nCols; val rh = bh / rows.size
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = k.coerceAtLeast(1f); color = line }
        val cellP = Paint()
        if (fills == null) { cellP.color = if (dark) 0x33FFFFFF else 0x14000000; c.drawRect(l, t, l + bw, t + rh, cellP) }
        val size = (rh * 0.45f).coerceAtMost(18f * k)
        rows.forEachIndexed { r, cells ->
            cells.forEachIndexed { ci, txt ->
                val f = fills?.getOrNull(r)?.getOrNull(ci)
                if (f != null) { cellP.color = f; c.drawRect(l + ci * cw, t + r * rh, l + (ci + 1) * cw, t + (r + 1) * rh, cellP) }
                val onDark = f?.let { luminance(it) < 0.55 } ?: dark
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = if (onDark) Color.WHITE else 0xFF111111.toInt(); typeface = if (r == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
                val shown = android.text.TextUtils.ellipsize(txt.replace('\n', ' '), tp, cw - 8 * k, android.text.TextUtils.TruncateAt.END).toString()
                c.drawText(shown, l + ci * cw + 5 * k, t + r * rh + rh / 2 - (tp.ascent() + tp.descent()) / 2, tp)
            }
        }
        for (r in 0..rows.size) c.drawLine(l, t + r * rh, l + bw, t + r * rh, grid)
        for (ci in 0..nCols) c.drawLine(l + ci * cw, t, l + ci * cw, t + bh, grid)
    }

    private val chartColors = intArrayOf(0xFF4472C4.toInt(), 0xFFED7D31.toInt(), 0xFFA5A5A5.toInt(), 0xFFFFC000.toInt(), 0xFF5B9BD5.toInt(), 0xFF70AD47.toInt())

private fun drawChart(c: Canvas, ch: SChart, l: Float, t: Float, bw: Float, bh: Float, k: Float, dark: Boolean) {
        val ink = if (dark) Color.WHITE else 0xFF333333.toInt()
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = (bh * 0.05f).coerceIn(6f * k, 14f * k); color = ink }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        var top = t + bh * 0.06f
        if (ch.title.isNotBlank()) { tp.textAlign = Paint.Align.CENTER; c.drawText(ch.title, l + bw / 2, top + tp.textSize, tp); tp.textAlign = Paint.Align.LEFT; top += tp.textSize * 1.6f }
        val n = ch.categories.size.coerceAtLeast(ch.series.maxOfOrNull { it.second.size } ?: 0)
        if (n == 0) return
        if (ch.kind == 3) {   // pie of the first series
            val vals = ch.series.first().second; val sum = vals.sumOf { maxOf(it, 0.0) }.takeIf { it > 0 } ?: return
            val d = minOf(bw, bh - (top - t)) * 0.8f; val cx = l + bw / 2; val cy = top + (bh - (top - t)) / 2
            var a = -90f
            vals.forEachIndexed { i, v -> val sw = (maxOf(v, 0.0) / sum * 360).toFloat(); p.color = chartColors[i % chartColors.size]; c.drawArc(RectF(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2), a, sw, true, p); a += sw }
            return
        }
        val axisL = l + bw * 0.1f; val axisB = t + bh * 0.86f; val axisR = l + bw * 0.97f
        val all = ch.series.flatMap { it.second }; val max = (all.maxOrNull() ?: 1.0).coerceAtLeast(0.0); val min = (all.minOrNull() ?: 0.0).coerceAtMost(0.0)
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        fun yOf(v: Double) = axisB - ((v - min) / range * (axisB - top)).toFloat()
        p.color = ink; p.strokeWidth = k.coerceAtLeast(1f)
        c.drawLine(axisL, axisB, axisR, axisB, p); c.drawLine(axisL, top, axisL, axisB, p)
        tp.textAlign = Paint.Align.RIGHT; c.drawText(fmtAxis(max), axisL - 3 * k, top + tp.textSize / 2, tp); c.drawText(fmtAxis(min), axisL - 3 * k, axisB, tp)
        val slot = (axisR - axisL) / n
        tp.textAlign = Paint.Align.CENTER
        ch.categories.forEachIndexed { i, cat -> c.drawText(android.text.TextUtils.ellipsize(cat, tp, slot * 0.95f, android.text.TextUtils.TruncateAt.END).toString(), axisL + slot * (i + 0.5f), axisB + tp.textSize * 1.3f, tp) }
        tp.textAlign = Paint.Align.LEFT
        if (ch.kind == 2) {
            ch.series.forEachIndexed { si, (_, vals) ->
                p.color = chartColors[si % chartColors.size]; p.strokeWidth = 2.5f * k; p.style = Paint.Style.STROKE
                val path = Path(); vals.forEachIndexed { i, v -> val x = axisL + slot * (i + 0.5f); if (i == 0) path.moveTo(x, yOf(v)) else path.lineTo(x, yOf(v)) }
                c.drawPath(path, p); p.style = Paint.Style.FILL
            }
        } else {
            val bars = ch.series.size; val bwid = slot * 0.7f / bars
            ch.series.forEachIndexed { si, (_, vals) ->
                p.color = chartColors[si % chartColors.size]
                vals.forEachIndexed { i, v -> val x = axisL + slot * i + slot * 0.15f + si * bwid; c.drawRect(x, minOf(yOf(v), yOf(0.0)), x + bwid * 0.92f, maxOf(yOf(v), yOf(0.0)), p) }
            }
        }
    }

private fun fmtAxis(v: Double) = if (v == Math.floor(v) && Math.abs(v) < 1e9) v.toLong().toString() else "%.1f".format(v)

fun Pptx.exportPdf(deck: Deck, out: OutputStream) {
        val pdf = PdfDocument()
        deck.slides.forEachIndexed { i, s ->
            val pg = pdf.startPage(PdfDocument.PageInfo.Builder(deck.wPt.toInt(), deck.hPt.toInt(), i + 1).create())
            draw(pg.canvas, s, deck.wPt, deck.hPt, deck.wPt)
            pdf.finishPage(pg)
        }
        pdf.writeTo(out); pdf.close()
    }

    // ---------------------------------------------------------------- writing
