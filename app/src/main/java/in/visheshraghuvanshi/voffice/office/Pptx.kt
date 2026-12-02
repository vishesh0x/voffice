package `in`.visheshraghuvanshi.voffice.office

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * One paragraph of slide text. [align]: -1 follow the shape (centred when [SShape.center]), 0 left, 1 centre, 2 right.
 * [level] is the outline level (indent); [bulletChar] is drawn when [bullet] ("1." style numbers are given as text).
 */
class SLine(val text: String, val sizePt: Float, val bold: Boolean = false, val bullet: Boolean = false, val color: Int? = null, val ref: Node? = null,
            val italic: Boolean = false, val align: Int = -1, val level: Int = 0, val bulletChar: String = "•", val underline: Boolean = false)
/** A chart drawn from the values cached in the file. [kind]: 0 column, 1 bar (horizontal), 2 line, 3 pie. */
class SChart(val kind: Int, val categories: List<String>, val series: List<Pair<String, List<Double>>>, val title: String = "")
/**
 * A shape on a slide, in fractions of the slide. [anchor]: -1 top (middle when [center]), 0 top, 1 middle, 2 bottom.
 * [line] is an outline colour, [table] a grid of cell texts, [chart] a chart.
 */
class SShape(val x: Float, val y: Float, val w: Float, val h: Float, val lines: List<SLine> = emptyList(),
             val fill: Int? = null, val image: Bitmap? = null, val center: Boolean = false, val geom: String = "rect",
             val anchor: Int = -1, val line: Int? = null, val table: List<List<String>>? = null, val chart: SChart? = null, val rotation: Float = 0f)
/** A picture or shape added in this app (named "VOffice …" in the file; "Documents …" from earlier versions is recognised too) that can be moved, resized and recoloured. Sizes are fractions of the slide. */
class SObject(val id: Int, val kind: String, val x: Float, val y: Float, val w: Float, val h: Float, val color: Int?, val aspect: Float)
class SlideM(val shapes: List<SShape>, val bg: Int? = null)
class Deck(val slides: List<SlideM>, val wPt: Float = 960f, val hPt: Float = 540f)

/** Editable outline slide used by the deck builder. */
class BSlide(title: String = "", body: String = "") {
    var title by mutableStateOf(title)
    var body by mutableStateOf(body)
}

class BTheme(val name: String, val bg: Int, val title: Int, val body: Int, val accent: Int)
val BThemes = listOf(
    BTheme("Cream", 0xFFFFF3E7.toInt(), 0xFF181816.toInt(), 0xFF3A372F.toInt(), 0xFFFDE99B.toInt()),
    BTheme("Midnight", 0xFF161512.toInt(), 0xFFF5EFE6.toInt(), 0xFFCFC8BA.toInt(), 0xFFB8CAF5.toInt()),
    BTheme("Mint", 0xFFEAF6EC.toInt(), 0xFF0B2A15.toInt(), 0xFF234632.toInt(), 0xFF9BD8A9.toInt()),
    BTheme("Highlighter", 0xFFF9F9F7.toInt(), 0xFF000000.toInt(), 0xFF333333.toInt(), 0xFFEDFE5E.toInt()),
)

fun outlineToDeck(slides: List<BSlide>, t: BTheme): Deck = Deck(slides.mapIndexed { i, s ->
    val body = s.body.lines().filter { it.isNotBlank() }
    val shapes = mutableListOf<SShape>()
    if (i == 0 && body.isEmpty()) {
        shapes += SShape(0.08f, 0.33f, 0.84f, 0.26f, listOf(SLine(s.title.ifBlank { "Title" }, 54f, true, color = t.title)), center = true)
        shapes += SShape(0.42f, 0.62f, 0.16f, 0.014f, fill = t.accent)
    } else {
        shapes += SShape(0.06f, 0.07f, 0.88f, 0.2f, listOf(SLine(s.title.ifBlank { "Untitled" }, 38f, true, color = t.title)))
        shapes += SShape(0.06f, 0.285f, 0.12f, 0.014f, fill = t.accent)
        shapes += SShape(0.06f, 0.33f, 0.88f, 0.6f, body.map { SLine(it.trim(), 24f, bullet = true, color = t.body) })
    }
    SlideM(shapes, t.bg)
})

object Pptx {
    private const val EMU = 12700f

    fun read(input: InputStream): Deck = PptxDoc(readZip(input)).deck()

    internal fun parseSlide(root: Node, rels: Map<String, String>, z: Map<String, ByteArray>, wE: Float, hE: Float, imgs: MutableMap<String, Bitmap?>): SlideM {
        fun color(n: Node?): Int? = n?.child("a:solidFill")?.child("a:srgbClr")?.attr("val")?.let { runCatching { (0xFF000000 or it.toLong(16)).toInt() }.getOrNull() }
        val bg = root.all("p:bg").firstOrNull()?.all("a:srgbClr")?.firstOrNull()?.attr("val")?.let { runCatching { (0xFF000000 or it.toLong(16)).toInt() }.getOrNull() }
        val shapes = mutableListOf<SShape>()
        val tree = root.all("p:spTree").firstOrNull()
        tree?.let { t ->
            for (n in t.all("p:sp") + t.all("p:pic")) {
                val spPr = n.child("p:spPr")
                val xf = spPr?.child("a:xfrm")
                val off = xf?.child("a:off"); val ext = xf?.child("a:ext")
                val ph = n.all("p:ph").firstOrNull()?.attr("type")
                var x = (off?.attr("x")?.toFloatOrNull() ?: Float.NaN) / wE
                var y = (off?.attr("y")?.toFloatOrNull() ?: Float.NaN) / hE
                var w = (ext?.attr("cx")?.toFloatOrNull() ?: Float.NaN) / wE
                var h = (ext?.attr("cy")?.toFloatOrNull() ?: Float.NaN) / hE
                val isTitle = ph == "title" || ph == "ctrTitle"
                if (x.isNaN() || w.isNaN()) {
                    if (isTitle) { x = 0.06f; y = 0.06f; w = 0.88f; h = 0.2f } else { x = 0.06f; y = 0.28f; w = 0.88f; h = 0.64f }
                }
                if (n.name == "p:pic") {
                    val rid = n.all("a:blip").firstOrNull()?.attr("r:embed")
                    val target = rels[rid]?.let { if (it.startsWith("/")) it.drop(1) else "ppt/" + it.removePrefix("../") }
                    if (target != null) {
                        val bm = imgs.getOrPut(target) {
                            val bytes = z[target]
                            if (bytes == null) null else {
                                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                                var sm = 1; while (maxOf(o.outWidth, o.outHeight) / (sm * 2) >= 1600) sm *= 2
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sm })
                            }
                        }
                        if (bm != null) shapes += SShape(x, y, w, h, image = bm)
                    }
                    continue
                }
                val lines = mutableListOf<SLine>()
                for (p in n.child("p:txBody")?.kids("a:p") ?: emptyList()) {
                    val rs = p.kids("a:r")
                    val txt = rs.joinToString("") { r -> r.child("a:t")?.text ?: "" }
                    if (txt.isBlank()) continue
                    val rpr = rs.firstOrNull()?.child("a:rPr")
                    val size = rpr?.attr("sz")?.toFloatOrNull()?.div(100f) ?: if (isTitle) 36f else if (ph == "body") 20f else 18f
                    lines += SLine(txt, size, rpr?.attr("b") == "1" || isTitle, p.child("a:pPr")?.child("a:buChar") != null || (ph == "body" && xf == null), color(rpr), ref = p)
                }
                val fill = color(spPr)
                if (lines.isNotEmpty() || fill != null) shapes += SShape(x, y, w, h, lines, fill, center = isTitle && ph == "ctrTitle", geom = spPr?.child("a:prstGeom")?.attr("prst") ?: "rect")
            }
        }
        return SlideM(shapes, bg)
    }

    // ---------------------------------------------------------------- drawing (shared by screen + PDF)
    private fun luminance(c: Int) = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0

    private fun drawGeom(c: Canvas, geom: String, l: Float, t: Float, w: Float, h: Float, p: Paint) {
        val r = l + w; val b = t + h
        fun poly(vararg pts: Float) { val path = Path(); path.moveTo(pts[0], pts[1]); var i = 2; while (i < pts.size) { path.lineTo(pts[i], pts[i + 1]); i += 2 }; path.close(); c.drawPath(path, p) }
        when (geom) {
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
            else -> c.drawRect(l, t, r, b, p)
        }
    }

    fun draw(c: Canvas, s: SlideM, w: Float, h: Float, wPt: Float) {
        val bg = s.bg ?: Color.WHITE
        c.drawColor(bg)
        val dark = luminance(bg) < 0.4
        val k = w / wPt
        val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
        val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = (1.2f * k).coerceAtLeast(1f) }
        for (sh in s.shapes) {
            val l = sh.x * w; val t = sh.y * h; val bw = sh.w * w; val bh = sh.h * h
            c.save()
            if (sh.rotation != 0f) c.rotate(sh.rotation, l + bw / 2, t + bh / 2)
            sh.fill?.let { fillP.color = it; drawGeom(c, sh.geom, l, t, bw, bh, fillP) }
            sh.image?.let { c.drawBitmap(it, null, RectF(l, t, l + bw, t + bh), Paint(Paint.FILTER_BITMAP_FLAG)) }
            if (sh.table == null) sh.line?.let { lineP.color = it; drawGeom(c, sh.geom, l, t, bw, bh, lineP) }
            sh.table?.let { drawTable(c, it, l, t, bw, bh, k, sh.line ?: 0xFF333333.toInt(), dark) }
            sh.chart?.let { drawChart(c, it, l, t, bw, bh, k, dark) }
            if (sh.lines.isNotEmpty()) drawText(c, sh, l, t, bw, bh, k, if (sh.fill != null) luminance(sh.fill) < 0.4 else dark)
            c.restore()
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
                    typeface = Typeface.create(Typeface.SANS_SERIF, when { ln.bold && ln.italic -> Typeface.BOLD_ITALIC; ln.bold -> Typeface.BOLD; ln.italic -> Typeface.ITALIC; else -> Typeface.NORMAL })
                    isUnderlineText = ln.underline
                }
                val indent = ln.level * 27f * k * scale + if (ln.bullet) size * 1.1f else 0f
                val align = when (if (ln.align >= 0) ln.align else if (sh.center) 1 else 0) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
                val width = (bw - 2 * insetX - indent).toInt().coerceAtLeast(8)
                val lay = StaticLayout.Builder.obtain(ln.text, 0, ln.text.length, tp, width).setAlignment(align).setLineSpacing(0f, 0.95f).setIncludePad(false).build()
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

    private fun drawTable(c: Canvas, rows: List<List<String>>, l: Float, t: Float, bw: Float, bh: Float, k: Float, line: Int, dark: Boolean) {
        val nCols = rows.maxOf { it.size }.coerceAtLeast(1)
        val cw = bw / nCols; val rh = bh / rows.size
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = k.coerceAtLeast(1f); color = line }
        val head = Paint().apply { color = if (dark) 0x33FFFFFF else 0x14000000 }
        c.drawRect(l, t, l + bw, t + rh, head)
        val size = (rh * 0.45f).coerceAtMost(18f * k)
        rows.forEachIndexed { r, cells ->
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = if (dark) Color.WHITE else 0xFF111111.toInt(); typeface = if (r == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
            cells.forEachIndexed { ci, txt ->
                val shown = android.text.TextUtils.ellipsize(txt, tp, cw - 8 * k, android.text.TextUtils.TruncateAt.END).toString()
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

    fun exportPdf(deck: Deck, out: OutputStream) {
        val pdf = PdfDocument()
        deck.slides.forEachIndexed { i, s ->
            val pg = pdf.startPage(PdfDocument.PageInfo.Builder(deck.wPt.toInt(), deck.hPt.toInt(), i + 1).create())
            draw(pg.canvas, s, deck.wPt, deck.hPt, deck.wPt)
            pdf.finishPage(pg)
        }
        pdf.writeTo(out); pdf.close()
    }

    // ---------------------------------------------------------------- writing
    private const val NS = "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\""
    private const val HDR = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private fun hex(c: Int) = "%06X".format(c and 0xFFFFFF)
    private fun rels(vararg r: Triple<String, String, String>) = HDR + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        r.joinToString("") { "<Relationship Id=\"${it.first}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/${it.second}\" Target=\"${it.third}\"/>" } + "</Relationships>"

    fun write(deck: Deck, out: OutputStream) {
        val cx = (deck.wPt * EMU).toLong(); val cy = (deck.hPt * EMU).toLong()
        ZipOutputStream(out).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            val n = deck.slides.size
            put("[Content_Types].xml", HDR + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/><Override PartName=\"/ppt/slideMasters/slideMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml\"/><Override PartName=\"/ppt/slideLayouts/slideLayout1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml\"/><Override PartName=\"/ppt/theme/theme1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>" +
                (1..n).joinToString("") { "<Override PartName=\"/ppt/slides/slide$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>" } + "</Types>")
            put("_rels/.rels", rels(Triple("rId1", "officeDocument", "ppt/presentation.xml")))
            put("ppt/presentation.xml", HDR + "<p:presentation $NS><p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst><p:sldIdLst>" +
                (1..n).joinToString("") { "<p:sldId id=\"${255 + it}\" r:id=\"rId${it + 1}\"/>" } + "</p:sldIdLst><p:sldSz cx=\"$cx\" cy=\"$cy\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>")
            put("ppt/_rels/presentation.xml.rels", rels(Triple("rId1", "slideMaster", "slideMasters/slideMaster1.xml"), *(1..n).map { Triple("rId${it + 1}", "slide", "slides/slide$it.xml") }.toTypedArray()))
            val empty = "<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>"
            put("ppt/slideMasters/slideMaster1.xml", HDR + "<p:sldMaster $NS>$empty<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/><p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst></p:sldMaster>")
            put("ppt/slideMasters/_rels/slideMaster1.xml.rels", rels(Triple("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml"), Triple("rId2", "theme", "../theme/theme1.xml")))
            put("ppt/slideLayouts/slideLayout1.xml", HDR + "<p:sldLayout $NS type=\"blank\" preserve=\"1\">${empty.replace("<p:cSld>", "<p:cSld name=\"Blank\">")}<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>")
            put("ppt/slideLayouts/_rels/slideLayout1.xml.rels", rels(Triple("rId1", "slideMaster", "../slideMasters/slideMaster1.xml")))
            val fill = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"
            val ln = "<a:ln w=\"6350\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln>"
            put("ppt/theme/theme1.xml", HDR + "<a:theme xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" name=\"VOffice\"><a:themeElements><a:clrScheme name=\"VOffice\"><a:dk1><a:srgbClr val=\"181816\"/></a:dk1><a:lt1><a:srgbClr val=\"FFFFFF\"/></a:lt1><a:dk2><a:srgbClr val=\"3A372F\"/></a:dk2><a:lt2><a:srgbClr val=\"FFF3E7\"/></a:lt2><a:accent1><a:srgbClr val=\"FDE99B\"/></a:accent1><a:accent2><a:srgbClr val=\"9BD8A9\"/></a:accent2><a:accent3><a:srgbClr val=\"B8CAF5\"/></a:accent3><a:accent4><a:srgbClr val=\"EDFE5E\"/></a:accent4><a:accent5><a:srgbClr val=\"3D5FA8\"/></a:accent5><a:accent6><a:srgbClr val=\"2F5D3D\"/></a:accent6><a:hlink><a:srgbClr val=\"3D5FA8\"/></a:hlink><a:folHlink><a:srgbClr val=\"666666\"/></a:folHlink></a:clrScheme><a:fontScheme name=\"VOffice\"><a:majorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont><a:minorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme><a:fmtScheme name=\"VOffice\"><a:fillStyleLst>$fill$fill$fill</a:fillStyleLst><a:lnStyleLst>$ln$ln$ln</a:lnStyleLst><a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst><a:bgFillStyleLst>$fill$fill$fill</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>")
            deck.slides.forEachIndexed { si, s ->
                val sb = StringBuilder(HDR + "<p:sld $NS><p:cSld>")
                s.bg?.let { sb.append("<p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"${hex(it)}\"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>") }
                sb.append("<p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>")
                s.shapes.filter { it.image == null }.forEachIndexed { i, sh ->
                    sb.append("<p:sp><p:nvSpPr><p:cNvPr id=\"${i + 2}\" name=\"Shape ${i + 1}\"/><p:cNvSpPr${if (sh.lines.isNotEmpty()) " txBox=\"1\"" else ""}/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x=\"${(sh.x * cx).toLong()}\" y=\"${(sh.y * cy).toLong()}\"/><a:ext cx=\"${(sh.w * cx).toLong()}\" cy=\"${(sh.h * cy).toLong()}\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>")
                    sb.append(if (sh.fill != null) "<a:solidFill><a:srgbClr val=\"${hex(sh.fill)}\"/></a:solidFill>" else "<a:noFill/>")
                    sb.append("</p:spPr><p:txBody><a:bodyPr wrap=\"square\" anchor=\"${if (sh.center) "ctr" else "t"}\"><a:normAutofit/></a:bodyPr><a:lstStyle/>")
                    if (sh.lines.isEmpty()) sb.append("<a:p><a:endParaRPr lang=\"en-US\"/></a:p>")
                    for (l in sh.lines) {
                        sb.append("<a:p><a:pPr${if (sh.center) " algn=\"ctr\"" else if (l.bullet) " marL=\"285750\" indent=\"-285750\"" else ""}>${if (l.bullet) "<a:buChar char=\"•\"/>" else "<a:buNone/>"}</a:pPr>")
                        sb.append("<a:r><a:rPr lang=\"en-US\" sz=\"${(l.sizePt * 100).toInt()}\"${if (l.bold) " b=\"1\"" else ""} dirty=\"0\">${l.color?.let { "<a:solidFill><a:srgbClr val=\"${hex(it)}\"/></a:solidFill>" } ?: ""}</a:rPr><a:t>${esc(l.text)}</a:t></a:r></a:p>")
                    }
                    sb.append("</p:txBody></p:sp>")
                }
                sb.append("</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>")
                put("ppt/slides/slide${si + 1}.xml", sb.toString())
                put("ppt/slides/_rels/slide${si + 1}.xml.rels", rels(Triple("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml")))
            }
        }
    }
}

/** XML serialiser for the tiny DOM (attributes incl. xmlns are preserved, so round-trips are faithful). */
fun Node.toXml(sb: StringBuilder = StringBuilder()): StringBuilder {
    sb.append('<').append(name)
    for ((k, v) in attrs) sb.append(' ').append(k).append("=\"").append(esc(v)).append('"')
    if (children.isEmpty() && text.isEmpty()) sb.append("/>")
    else {
        sb.append('>')
        if (children.isEmpty() || text.isNotBlank()) sb.append(esc(text).replace("&quot;", "\""))
        for (c in children) c.toXml(sb)
        sb.append("</").append(name).append('>')
    }
    return sb
}

/**
 * An opened .pptx package that is edited **in place**: text, slide order, duplicate and delete are applied to the
 * original XML parts, so images, layouts, masters, notes and themes of the source file are kept untouched.
 */
/** An opened slide package that is edited in place (.pptx or .odp). */
interface DeckDoc {
    val version: Int
    val changed: Boolean
    fun deck(): Deck
    fun setText(line: SLine, text: String)
    fun move(i: Int, to: Int)
    fun delete(i: Int)
    fun duplicate(i: Int)
    fun write(out: OutputStream)

    // Pictures and shapes (only formats that can be edited in place support these)
    val supportsObjects: Boolean get() = false
    fun objects(slide: Int): List<SObject> = emptyList()
    fun addPicture(slide: Int, img: ImageBlock): Boolean = false
    fun addShape(slide: Int, kind: String, color: Int): Boolean = false
    fun updateObject(slide: Int, id: Int, x: Float, y: Float, w: Float, h: Float, color: Int?) {}
    fun removeObject(slide: Int, id: Int) {}
}

class PptxDoc(private val entries: LinkedHashMap<String, ByteArray>) : DeckDoc {
    constructor(map: Map<String, ByteArray>) : this(LinkedHashMap(map))

    private val pres = parseXml(entries["ppt/presentation.xml"] ?: throw java.io.IOException("Not a .pptx file"))
    private val presRels = parseXml(entries["ppt/_rels/presentation.xml.rels"] ?: throw java.io.IOException("Broken .pptx (no relationships)"))
    private val sldIdLst = pres.all("p:sldIdLst").firstOrNull() ?: Node("p:sldIdLst", emptyMap()).also { pres.children.add(it) }
    private val wE: Float; private val hE: Float
    private class Src(var key: String, var root: Node, val idNode: Node)
    private val slides = mutableListOf<Src>()
    private val dirty = HashSet<String>()
    private val imgs = HashMap<String, Bitmap?>()
    private var relsDirty = false
    override var version by mutableIntStateOf(0)
        private set
    val slideCount get() = slides.size
    val wPt get() = wE / 12700f
    val hPt get() = hE / 12700f

    init {
        val sz = pres.all("p:sldSz").firstOrNull()
        wE = sz?.attr("cx")?.toFloatOrNull() ?: 12192000f; hE = sz?.attr("cy")?.toFloatOrNull() ?: 6858000f
        val rel = presRels.kids("Relationship").associate { it.attr("Id") to it.attr("Target") }
        for (id in sldIdLst.kids("p:sldId")) {
            val t = rel[id.attr("r:id")] ?: continue
            val key = if (t.startsWith("/")) t.drop(1) else "ppt/" + t
            entries[key]?.let { slides += Src(key, parseXml(it), id) }
        }
        if (slides.isEmpty()) throw java.io.IOException("This presentation has no slides.")
    }

    private fun relsOf(key: String): Map<String, String> =
        entries[key.substringBeforeLast('/') + "/_rels/" + key.substringAfterLast('/') + ".rels"]?.let { r -> parseXml(r).kids("Relationship").associate { it.attr("Id")!! to it.attr("Target")!! } } ?: emptyMap()

    // The reader caches parsed parts and relationships; addPicture changes a slide's relationships, so it drops the reader. A cached
    // reader kept the old .rels and an added picture was not drawn until the file was reopened (EditingFeaturesTest.slideEditsSurviveSaving).
    private var readerCache: PptxReader? = null
    private val reader: PptxReader get() = readerCache ?: PptxReader(entries, wE, hE, imgs).also { readerCache = it }
    override fun deck(): Deck = Deck(slides.map { s ->
        // The layout-aware reader is preferred; the simple one is kept as a fallback for packages it cannot follow.
        runCatching { reader.slide(s.key, s.root) }.getOrElse { Pptx.parseSlide(s.root, relsOf(s.key), entries, wE, hE, imgs) }
    }, wPt, hPt)

    override fun setText(line: SLine, text: String) {
        val p = line.ref ?: return
        val runs = p.kids("a:r")
        if (runs.isEmpty()) return
        runs[0].child("a:t")?.text = text
        for (r in runs.drop(1)) p.children.remove(r)
        slides.firstOrNull { s -> s.root.all("a:p").any { it === p } }?.let { dirty += it.key }
        version++
    }

    override fun move(i: Int, to: Int) {
        if (i !in slides.indices || to !in slides.indices || i == to) return
        slides.add(to, slides.removeAt(i))
        sldIdLst.children.clear(); sldIdLst.children.addAll(slides.map { it.idNode })
        relsDirty = true; version++
    }

    override fun delete(i: Int) {
        if (slides.size <= 1 || i !in slides.indices) return
        val s = slides.removeAt(i)
        val rid = s.idNode.attr("r:id")
        sldIdLst.children.remove(s.idNode)
        presRels.children.removeAll { it.attr("Id") == rid }
        entries.remove(s.key); entries.remove(s.key.substringBeforeLast('/') + "/_rels/" + s.key.substringAfterLast('/') + ".rels")
        entries["[Content_Types].xml"]?.let { b -> val ct = parseXml(b); ct.children.removeAll { it.attr("PartName") == "/" + s.key }; entries["[Content_Types].xml"] = head(ct).toByteArray() }
        dirty.remove(s.key); relsDirty = true; version++
    }

    override fun duplicate(i: Int) {
        val src = slides.getOrNull(i) ?: return
        val n = (entries.keys.mapNotNull { Regex("ppt/slides/slide(\\d+)\\.xml").matchEntire(it)?.groupValues?.get(1)?.toInt() }.maxOrNull() ?: 0) + 1
        val key = "ppt/slides/slide$n.xml"
        val copy = parseXml(head(src.root).toByteArray())
        entries[key] = head(copy).toByteArray()
        val relKey = src.key.substringBeforeLast('/') + "/_rels/" + src.key.substringAfterLast('/') + ".rels"
        entries[relKey]?.let { b -> val r = parseXml(b); r.children.removeAll { (it.attr("Type") ?: "").endsWith("/notesSlide") }
            entries["ppt/slides/_rels/slide$n.xml.rels"] = head(r).toByteArray() }
        entries["[Content_Types].xml"]?.let { b -> val ct = parseXml(b)
            ct.children.add(Node("Override", mapOf("PartName" to "/$key", "ContentType" to "application/vnd.openxmlformats-officedocument.presentationml.slide+xml")))
            entries["[Content_Types].xml"] = head(ct).toByteArray() }
        val rid = "rIdDup$n"
        presRels.children.add(Node("Relationship", mapOf("Id" to rid, "Type" to "http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide", "Target" to "slides/slide$n.xml")))
        val nextId = (sldIdLst.kids("p:sldId").mapNotNull { it.attr("id")?.toLongOrNull() }.maxOrNull() ?: 255L) + 1
        val idNode = Node("p:sldId", mapOf("id" to nextId.toString(), "r:id" to rid))
        sldIdLst.children.add(idNode)
        val s = Src(key, parseXml(entries[key]!!), idNode)
        slides.add(i + 1, s)
        sldIdLst.children.clear(); sldIdLst.children.addAll(slides.map { it.idNode })
        relsDirty = true; version++
    }


    // ---------------------------------------------------------------- pictures and shapes
    override val supportsObjects: Boolean get() = true
    private fun treeOf(s: Src) = s.root.all("p:spTree").firstOrNull()
    private fun idOf(n: Node) = n.all("p:cNvPr").firstOrNull()?.attr("id")?.toIntOrNull()
    private fun isMine(n: Node) = (n.name == "p:sp" || n.name == "p:pic") && n.all("p:cNvPr").firstOrNull()?.attr("name")?.let { it.startsWith("VOffice ") || it.startsWith("Documents ") } == true

    private fun xfrmXml(x: Long, y: Long, cx: Long, cy: Long) = "<a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>"

    override fun objects(slide: Int): List<SObject> {
        val s = slides.getOrNull(slide) ?: return emptyList(); val tree = treeOf(s) ?: return emptyList()
        return tree.children.filter { isMine(it) }.mapNotNull { n ->
            val id = idOf(n) ?: return@mapNotNull null
            val xf = n.child("p:spPr")?.child("a:xfrm"); val off = xf?.child("a:off"); val ext = xf?.child("a:ext")
            val cx = ext?.attr("cx")?.toFloatOrNull() ?: return@mapNotNull null; val cy = ext.attr("cy")?.toFloatOrNull() ?: return@mapNotNull null
            val kind = if (n.name == "p:pic") "picture" else n.child("p:spPr")?.child("a:prstGeom")?.attr("prst") ?: "rect"
            val col = n.child("p:spPr")?.child("a:solidFill")?.child("a:srgbClr")?.attr("val")?.let { runCatching { (0xFF000000 or it.toLong(16)).toInt() }.getOrNull() }
            SObject(id, kind, (off?.attr("x")?.toFloatOrNull() ?: 0f) / wE, (off?.attr("y")?.toFloatOrNull() ?: 0f) / hE, cx / wE, cy / hE, col, if (cy > 0f) cx / cy else 1f)
        }
    }

    private fun addNode(slide: Int, xml: String): Boolean {
        val s = slides.getOrNull(slide) ?: return false; val tree = treeOf(s) ?: return false
        tree.children.add(parseXml(xml.toByteArray())); dirty += s.key; version++; return true
    }

    override fun addPicture(slide: Int, img: ImageBlock): Boolean {
        val s = slides.getOrNull(slide) ?: return false
        val n = (entries.keys.mapNotNull { Regex("ppt/media/image(\\d+)\\.\\w+").matchEntire(it)?.groupValues?.get(1)?.toInt() }.maxOrNull() ?: 0) + 1
        val media = "ppt/media/image$n.${img.ext}"
        entries[media] = img.bytes
        entries["[Content_Types].xml"]?.let { b -> val ct = parseXml(b)
            if (ct.children.none { it.name == "Default" && it.attr("Extension") == img.ext })
                ct.children.add(0, Node("Default", mapOf("Extension" to img.ext, "ContentType" to if (img.ext == "png") "image/png" else "image/jpeg")))
            entries["[Content_Types].xml"] = head(ct).toByteArray() }
        val relKey = s.key.substringBeforeLast('/') + "/_rels/" + s.key.substringAfterLast('/') + ".rels"
        val rels = entries[relKey]?.let { parseXml(it) } ?: Node("Relationships", mapOf("xmlns" to "http://schemas.openxmlformats.org/package/2006/relationships"))
        val rid = "rIdDocImg$n"
        rels.children.add(Node("Relationship", mapOf("Id" to rid, "Type" to "http://schemas.openxmlformats.org/officeDocument/2006/relationships/image", "Target" to "../media/image$n.${img.ext}")))
        entries[relKey] = head(rels).toByteArray()
        val aspect = img.wPx.toFloat() / img.hPx
        var cx = wE * 0.4f; var cy = cx / aspect
        if (cy > hE * 0.7f) { cy = hE * 0.7f; cx = cy * aspect }
        val id = nextId(s)
        val xml = "<p:pic><p:nvPicPr><p:cNvPr id=\"$id\" name=\"VOffice picture $id\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>" +
            "<p:blipFill><a:blip r:embed=\"$rid\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr>${xfrmXml(((wE - cx) / 2).toLong(), ((hE - cy) / 2).toLong(), cx.toLong(), cy.toLong())}<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic>"
        relsDirty = true; readerCache = null
        return addNode(slide, xml)
    }

    private fun nextId(s: Src): Int = (s.root.all("p:cNvPr").mapNotNull { it.attr("id")?.toIntOrNull() }.maxOrNull() ?: 1) + 1

    override fun addShape(slide: Int, kind: String, color: Int): Boolean {
        val s = slides.getOrNull(slide) ?: return false
        val id = nextId(s); val cx = wE * 0.3f; val cy = hE * 0.3f
        val xml = "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"VOffice shape $id\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr>${xfrmXml(((wE - cx) / 2).toLong(), ((hE - cy) / 2).toLong(), cx.toLong(), cy.toLong())}" +
            "<a:prstGeom prst=\"$kind\"><a:avLst/></a:prstGeom><a:solidFill><a:srgbClr val=\"${"%06X".format(color and 0xFFFFFF)}\"/></a:solidFill><a:ln><a:noFill/></a:ln></p:spPr>" +
            "<p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang=\"en-US\"/></a:p></p:txBody></p:sp>"
        return addNode(slide, xml)
    }

    override fun updateObject(slide: Int, id: Int, x: Float, y: Float, w: Float, h: Float, color: Int?) {
        val s = slides.getOrNull(slide) ?: return; val node = treeOf(s)?.children?.firstOrNull { isMine(it) && idOf(it) == id } ?: return
        val spPr = node.child("p:spPr") ?: return; val xf = spPr.child("a:xfrm") ?: return
        val old = objects(slide).firstOrNull { it.id == id } ?: return
        val cx = (w.coerceIn(0.03f, 1f) * wE); val cy = if (node.name == "p:pic") cx / old.aspect else h.coerceIn(0.03f, 1f) * hE
        val px = (x.coerceIn(0f, 1f) * wE).toLong(); val py = (y.coerceIn(0f, 1f) * hE).toLong()
        xf.children.clear(); xf.children.add(Node("a:off", mapOf("x" to px.toString(), "y" to py.toString()))); xf.children.add(Node("a:ext", mapOf("cx" to cx.toLong().toString(), "cy" to cy.toLong().toString())))
        if (color != null) spPr.child("a:solidFill")?.let { sf -> sf.children.clear(); sf.children.add(Node("a:srgbClr", mapOf("val" to "%06X".format(color and 0xFFFFFF)))) }
        dirty += s.key; version++
    }

    override fun removeObject(slide: Int, id: Int) {
        val s = slides.getOrNull(slide) ?: return; val tree = treeOf(s) ?: return
        tree.children.firstOrNull { isMine(it) && idOf(it) == id }?.let { tree.children.remove(it); dirty += s.key; version++ }
    }

    private fun head(n: Node) = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" + n.toXml().toString()

    override val changed get() = dirty.isNotEmpty() || relsDirty

    override fun write(out: OutputStream) {
        val all = LinkedHashMap(entries)
        for (s in slides) if (s.key in dirty) all[s.key] = head(s.root).toByteArray()
        all["ppt/presentation.xml"] = head(pres).toByteArray()
        all["ppt/_rels/presentation.xml.rels"] = head(presRels).toByteArray()
        ZipOutputStream(out).use { z -> for ((k, v) in all) { z.putNextEntry(ZipEntry(k)); z.write(v); z.closeEntry() } }
    }
}
