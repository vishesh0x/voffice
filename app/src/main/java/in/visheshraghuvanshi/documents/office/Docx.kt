package `in`.visheshraghuvanshi.documents.office

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class PStyle(val label: String) { BODY("Body"), TITLE("Title"), H1("Heading 1"), H2("Heading 2"), H3("Heading 3"), BULLET("Bulleted list"), NUMBER("Numbered list"), QUOTE("Quote") }

/**
 * A run of text with one format. [size] in points (0 = the paragraph style's), [color] ARGB (0 = the style's), [font] a family name
 * (null = the style's), [strike] strikethrough.
 */
data class Run(val text: String, val b: Boolean = false, val i: Boolean = false, val u: Boolean = false,
               val size: Float = 0f, val color: Int = 0, val font: String? = null, val strike: Boolean = false) {
    fun sameFmt(o: Run) = b == o.b && i == o.i && u == o.u && size == o.size && color == o.color && font == o.font && strike == o.strike
    fun has(attr: Int) = when (attr) { 0 -> b; 1 -> i; else -> u }
    fun with(attr: Int, v: Boolean) = when (attr) { 0 -> copy(b = v); 1 -> copy(i = v); else -> copy(u = v) }
}

/** Run-level rich text operations (offsets are character positions in the paragraph text). */
object Runs {
    fun plain(l: List<Run>) = l.joinToString("") { it.text }
    fun norm(l: List<Run>): List<Run> {
        val out = ArrayList<Run>()
        for (r in l) { if (r.text.isEmpty()) continue; val last = out.lastOrNull(); if (last != null && last.sameFmt(r)) out[out.lastIndex] = last.copy(text = last.text + r.text) else out += r }
        return out
    }
    fun slice(l: List<Run>, from: Int, to: Int): List<Run> {
        val out = ArrayList<Run>(); var o = 0
        for (r in l) {
            val s = maxOf(from, o); val e = minOf(to, o + r.text.length)
            if (s < e) out += r.copy(text = r.text.substring(s - o, e - o))
            o += r.text.length
        }
        return out
    }
    fun formatAt(l: List<Run>, pos: Int): Run {
        var o = 0; var last = Run("")
        for (r in l) { if (pos <= o + r.text.length && pos > o) return r; if (pos == o && o == 0) return r; o += r.text.length; last = r }
        return last
    }
    /** Applies a text change while keeping formatting: diff by common prefix/suffix. */
    fun edit(runs: List<Run>, new: String, pending: Run?): List<Run> {
        val old = plain(runs); if (old == new) return runs
        var p = 0; while (p < old.length && p < new.length && old[p] == new[p]) p++
        var s = 0; while (s < old.length - p && s < new.length - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
        val ins = new.substring(p, new.length - s)
        val before = slice(runs, 0, p); val after = slice(runs, old.length - s, old.length)
        val base = pending ?: (if (p > 0) formatAt(runs, p) else runs.firstOrNull() ?: Run(""))
        return norm(before + (if (ins.isEmpty()) emptyList() else listOf(base.copy(text = ins))) + after)
    }
    fun allHave(runs: List<Run>, from: Int, to: Int, attr: Int): Boolean { val sl = slice(runs, from, to); return sl.isNotEmpty() && sl.all { it.has(attr) } }
    /** Toggles bold(0)/italic(1)/underline(2) over a range. */
    fun toggle(runs: List<Run>, from: Int, to: Int, attr: Int): List<Run> {
        val on = !allHave(runs, from, to, attr); val len = plain(runs).length
        return norm(slice(runs, 0, from) + slice(runs, from, to).map { it.with(attr, on) } + slice(runs, to, len))
    }
}

/** A picture block in a document. [frac] is its width as a fraction of the text width. */
class ImageBlock(val bytes: ByteArray, val ext: String, val wPx: Int, val hPx: Int, frac: Float = 0.6f) {
    var frac by mutableStateOf(frac)
    companion object {
        /** Accepts any format Android can decode; stores PNG or JPEG, downscaled to [maxSide]. Null when unreadable. */
        fun from(raw: ByteArray, frac: Float = 0.6f, maxSide: Int = 1600): ImageBlock? {
            val b = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size, b)
            if (b.outWidth <= 0 || b.outHeight <= 0) return null
            val png = raw.size > 8 && raw[0] == 0x89.toByte() && raw[1] == 'P'.code.toByte()
            val jpg = raw.size > 3 && raw[0] == 0xFF.toByte() && raw[1] == 0xD8.toByte()
            if ((png || jpg) && maxOf(b.outWidth, b.outHeight) <= maxSide) return ImageBlock(raw, if (png) "png" else "jpeg", b.outWidth, b.outHeight, frac)
            var sample = 1; while (maxOf(b.outWidth, b.outHeight) / sample > maxSide) sample *= 2
            val bmp = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val asPng = png || bmp.hasAlpha(); val os = java.io.ByteArrayOutputStream()
            bmp.compress(if (asPng) android.graphics.Bitmap.CompressFormat.PNG else android.graphics.Bitmap.CompressFormat.JPEG, 88, os)
            return ImageBlock(os.toByteArray(), if (asPng) "png" else "jpeg", bmp.width, bmp.height, frac)
        }
    }
}

/** A simple table of text cells. */
class TableData(rows: List<List<String>>) {
    val cells = mutableStateListOf<SnapshotStateList<String>>().also { l -> rows.forEach { r -> l.add(mutableStateListOf<String>().also { it.addAll(r) }) } }
    val rowCount get() = cells.size
    val colCount get() = cells.maxOfOrNull { it.size } ?: 0
    fun addRow(at: Int = cells.size) { cells.add(at.coerceIn(0, cells.size), mutableStateListOf<String>().also { r -> repeat(colCount) { r.add("") } }) }
    fun addCol(at: Int = colCount) { cells.forEach { r -> r.add(at.coerceIn(0, r.size), "") } }
    fun delRow(i: Int) { if (cells.size > 1 && i in cells.indices) cells.removeAt(i) }
    fun delCol(i: Int) { if (colCount > 1) cells.forEach { r -> if (i in r.indices) r.removeAt(i) } }
    fun plain() = cells.joinToString("\n") { it.joinToString("\t") }
    companion object { fun blank(rows: Int, cols: Int) = TableData(List(rows) { List(cols) { "" } }) }
}

/** One paragraph. Formatting lives in [runs] and survives editing. A paragraph can instead carry an [image] or a [table] block. */
class Para(style: PStyle = PStyle.BODY, runs: List<Run> = emptyList()) {
    constructor(style: PStyle, text: String) : this(style, if (text.isEmpty()) emptyList() else listOf(Run(text)))
    private var styleState by mutableStateOf(style)
    /** Changing the style here drops the file's own style id, so the new style's look applies. */
    var style: PStyle
        get() = styleState
        set(v) { if (v != styleState) styleId = null; styleState = v }
    var runs by mutableStateOf(runs)
    var align by mutableStateOf(0) // 0 left, 1 centre, 2 right, 3 justify
    var image by mutableStateOf<ImageBlock?>(null)
    var table by mutableStateOf<TableData?>(null)
    val isBlock: Boolean get() = image != null || table != null
    /** The document's own style id (e.g. "Subtitle"), so the paragraph keeps that style's look; cleared when the style is changed here. */
    var styleId: String? = null
    /** Direct paragraph formatting from the file (points; null = the style's). */
    var before: Float? = null
    var after: Float? = null
    var line: Float? = null
    var indent: Float = 0f
    var firstLine: Float = 0f
    /** Starts on a new page. */
    var pageBreak: Boolean = false
    var sel by mutableStateOf(androidx.compose.ui.text.TextRange.Zero)
    /** Format armed for the next typed characters when there is no selection. */
    var pending by mutableStateOf<Run?>(null)
    val text: String get() = Runs.plain(runs)
    fun isOn(attr: Int): Boolean {
        val n = text.length; val a = minOf(sel.start, sel.end).coerceIn(0, n); val b = maxOf(sel.start, sel.end).coerceIn(0, n)
        return if (a != b) Runs.allHave(runs, a, b, attr) else (pending ?: Runs.formatAt(runs, a)).has(attr)
    }
    fun toggle(attr: Int) {
        val n = text.length; val a = minOf(sel.start, sel.end).coerceIn(0, n); val b = maxOf(sel.start, sel.end).coerceIn(0, n)
        if (a != b) runs = Runs.toggle(runs, a, b, attr)
        else { val cur = pending ?: Runs.formatAt(runs, a); pending = cur.with(attr, !cur.has(attr)) }
    }
    fun setText(t: String) { runs = Runs.edit(runs, t, null) }
    fun copyFmtFrom(o: Para) { align = o.align }
}

class DocModel(paras: List<Para> = listOf(Para()), var looks: DocLooks = DocLooks.Default) {
    val paras = mutableStateListOf<Para>().also { it.addAll(paras.ifEmpty { listOf(Para()) }) }
    val wordCount get() = paras.sumOf { p -> (p.text + " " + (p.table?.plain() ?: "")).split(Regex("\\s+")).count { it.isNotBlank() } }
    /** Text-only view for formats without tables/images: table rows become tab-separated lines, images are left out. */
    fun flatText(): List<Para> = paras.flatMap { p ->
        val t = p.table
        when { t != null -> t.cells.map { r -> Para(PStyle.BODY, r.joinToString("\t")) }; p.image != null -> emptyList(); else -> listOf(p) }
    }
}

object Docx {
    fun read(input: InputStream): DocModel {
        val z = readZip(input)
        val xml = z["word/document.xml"] ?: throw java.io.IOException("Not a .docx file")
        val body = parseXml(xml).child("w:body") ?: return DocModel()
        val rels = HashMap<String, String>()
        z["word/_rels/document.xml.rels"]?.let { r -> for (n in parseXml(r).all("Relationship")) { val id = n.attr("Id"); val t = n.attr("Target"); if (id != null && t != null) rels[id] = t } }
        val out = mutableListOf<Para>()
        val looks = DocxLooks(z)
        // Lists: a paragraph is in a list through its own w:numPr or through its style's (python-docx and Word's "List Bullet" style).
        // numbering.xml says whether that list level is a bullet or a number.
        val numbering = z["word/numbering.xml"]?.let { runCatching { parseXml(it) }.getOrNull() }
        val abstractFmt = HashMap<String, Map<String, String>>()   // abstractNumId -> (ilvl -> numFmt)
        numbering?.kids("w:abstractNum")?.forEach { a -> a.attr("w:abstractNumId")?.let { id -> abstractFmt[id] = a.kids("w:lvl").associate { (it.attr("w:ilvl") ?: "0") to (it.child("w:numFmt")?.attr("w:val") ?: "bullet") } } }
        val numToAbstract = numbering?.kids("w:num")?.associate { (it.attr("w:numId") ?: "") to (it.child("w:abstractNumId")?.attr("w:val") ?: "") } ?: emptyMap()
        val styleNum = HashMap<String, Pair<String, String>>()     // styleId (lowercase) -> (numId, ilvl)
        z["word/styles.xml"]?.let { runCatching { parseXml(it) }.getOrNull() }?.kids("w:style")?.forEach { st ->
            val np = st.child("w:pPr")?.child("w:numPr")
            val id = st.attr("w:styleId")?.lowercase()
            if (np != null && id != null) styleNum[id] = (np.child("w:numId")?.attr("w:val") ?: "") to (np.child("w:ilvl")?.attr("w:val") ?: "0")
        }
        fun listKind(numId: String?, ilvl: String?): PStyle? {
            if (numId == null || numId == "0") return null
            val fmt = abstractFmt[numToAbstract[numId]]?.get(ilvl ?: "0") ?: "bullet"
            return if (fmt == "bullet" || fmt == "none") PStyle.BULLET else PStyle.NUMBER
        }
        fun on(n: Node?): Boolean { if (n == null) return false; val v = n.attr("w:val"); return v == null || (v != "0" && v != "false" && v != "none") }
        fun imageOf(p: Node): ImageBlock? {
            val blip = p.all("a:blip").firstOrNull { it.attr("r:embed") != null } ?: return null
            val target = rels[blip.attr("r:embed")!!] ?: return null
            val bytes = z[if (target.startsWith("/")) target.drop(1) else "word/$target"] ?: return null
            val cx = p.all("wp:extent").firstOrNull()?.attr("cx")?.toLongOrNull()
            return ImageBlock.from(bytes, if (cx != null) (cx / TEXT_WIDTH_EMU).coerceIn(0.1f, 1f) else 0.6f)
        }
        var breakNext = false
        fun para(p: Node) {
            val ppr = p.child("w:pPr")
            val styleRaw = ppr?.child("w:pStyle")?.attr("w:val")
            val sty = (styleRaw ?: "").lowercase()
            val numPr = ppr?.child("w:numPr")
            val list = if (numPr != null) listKind(numPr.child("w:numId")?.attr("w:val"), numPr.child("w:ilvl")?.attr("w:val"))
                else styleNum[sty]?.let { (id, lvl) -> listKind(id, lvl) }
                    ?: when { sty.contains("listbullet") || sty.contains("list bullet") -> PStyle.BULLET; sty.contains("listnumber") || sty.contains("list number") -> PStyle.NUMBER; else -> null }
            var style = when {
                sty == "title" -> PStyle.TITLE
                sty.startsWith("heading1") || sty == "h1" -> PStyle.H1
                sty.startsWith("heading2") || sty == "h2" -> PStyle.H2
                sty.startsWith("heading") -> PStyle.H3
                sty.contains("quote") -> PStyle.QUOTE
                list != null -> list
                else -> PStyle.BODY
            }
            val runs = mutableListOf<Run>()
            var breakAfter = false
            for (r in p.all("w:r")) {
                // Direct run formatting, on top of the run's character style (Strong, Emphasis, Hyperlink...).
                val rpr = r.child("w:rPr")
                val ch = looks.charLook(rpr?.child("w:rStyle")?.attr("w:val"), rpr)
                val sb = StringBuilder()
                for (c in r.children) when (c.name) {
                    "w:t" -> sb.append(c.text); "w:tab" -> sb.append('\t')
                    "w:br" -> if (c.attr("w:type") == "page") { if (sb.isEmpty() && runs.isEmpty()) breakNext = true else breakAfter = true } else sb.append('\n')
                    "w:cr" -> sb.append('\n')
                }
                if (sb.isNotEmpty()) runs += Run(sb.toString(), ch.bold == true, ch.italic == true, on(rpr?.child("w:u")),
                    size = ch.size ?: 0f, color = ch.color ?: 0, font = ch.font, strike = on(rpr?.child("w:strike")) || on(rpr?.child("w:dstrike")))
            }
            val img = imageOf(p)
            if (runs.isNotEmpty() || img == null) {
                if (runs.isEmpty() && img == null && breakNext && p.all("w:br").any { it.attr("w:type") == "page" }) return   // a paragraph that is only a page break
                val para = Para(style, Runs.norm(runs))
                para.styleId = styleRaw ?: looks.defaultId
                val look = looks.look(para.styleId)
                para.align = ppr?.child("w:jc")?.attr("w:val")?.let { looks.jc(it) } ?: look.align.takeIf { it >= 0 } ?: 0
                ppr?.child("w:spacing")?.let { sp -> sp.attr("w:before")?.toFloatOrNull()?.let { para.before = it / 20f }; sp.attr("w:after")?.toFloatOrNull()?.let { para.after = it / 20f }
                    if (sp.attr("w:lineRule").let { it == null || it == "auto" }) sp.attr("w:line")?.toFloatOrNull()?.let { para.line = (it / 240f).coerceIn(0.8f, 3f) } }
                ppr?.child("w:ind")?.let { ind -> (ind.attr("w:left") ?: ind.attr("w:start"))?.toFloatOrNull()?.let { para.indent = it / 20f }
                    ind.attr("w:firstLine")?.toFloatOrNull()?.let { para.firstLine = it / 20f }; ind.attr("w:hanging")?.toFloatOrNull()?.let { para.firstLine = -it / 20f } }
                if (breakNext || ppr?.child("w:pageBreakBefore")?.let { on(it) } == true) { para.pageBreak = true; breakNext = false }
                out += para
            }
            if (img != null) out += Para().also { it.image = img; if (breakNext) { it.pageBreak = true; breakNext = false } }
            if (breakAfter) breakNext = true
        }
        fun table(t: Node) {
            val rows = t.kids("w:tr").map { tr -> tr.kids("w:tc").map { tc -> tc.all("w:p").joinToString("\n") { p -> p.all("w:t").joinToString("") { it.text } } } }
            val cols = rows.maxOfOrNull { it.size } ?: 0
            if (rows.isEmpty() || cols == 0) return
            out += Para().also { it.table = TableData(rows.map { r -> r + List(cols - r.size) { "" } }) }
        }
        fun walk(n: Node) {
            when (n.name) {
                "w:p" -> para(n); "w:tbl" -> table(n)
                "w:sectPr", "w:pPr", "w:tblPr" -> {}
                else -> n.children.forEach { walk(it) }
            }
        }
        body.children.forEach { walk(it) }
        return DocModel(out, looks.looks(looks::idFor))
    }

    private const val TEXT_WIDTH_EMU = 5731510f // A4 with 1" margins

    private fun imageXml(im: ImageBlock, n: Int): String {
        val cx = (im.frac * TEXT_WIDTH_EMU).toLong(); val cy = cx * im.hPx / im.wPx
        return "<w:p><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"$cx\" cy=\"$cy\"/><wp:docPr id=\"$n\" name=\"Picture $n\"/>" +
            "<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
            "<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:nvPicPr><pic:cNvPr id=\"$n\" name=\"image$n.${im.ext}\"/><pic:cNvPicPr/></pic:nvPicPr>" +
            "<pic:blipFill><a:blip r:embed=\"rIdImg$n\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
            "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>" +
            "</a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"
    }

    private fun tableXml(t: TableData): String {
        val cols = t.colCount.coerceAtLeast(1); val w = 9026 / cols
        val line = "w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"999999\""
        val sb = StringBuilder("<w:tbl><w:tblPr><w:tblW w:w=\"9026\" w:type=\"dxa\"/><w:tblBorders>")
        for (side in listOf("top", "left", "bottom", "right", "insideH", "insideV")) sb.append("<w:$side $line/>")
        sb.append("</w:tblBorders><w:tblCellMar><w:left w:w=\"100\" w:type=\"dxa\"/><w:right w:w=\"100\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr><w:tblGrid>")
        repeat(cols) { sb.append("<w:gridCol w:w=\"$w\"/>") }
        sb.append("</w:tblGrid>")
        for (row in t.cells) {
            sb.append("<w:tr>")
            for (c in 0 until cols) {
                val text = row.getOrElse(c) { "" }
                sb.append("<w:tc><w:tcPr><w:tcW w:w=\"$w\" w:type=\"dxa\"/></w:tcPr>")
                for (ln in text.split("\n")) sb.append("<w:p><w:r><w:t xml:space=\"preserve\">${esc(ln)}</w:t></w:r></w:p>")
                sb.append("</w:tc>")
            }
            sb.append("</w:tr>")
        }
        return sb.append("</w:tbl>").toString()
    }

    fun write(m: DocModel, out: OutputStream) {
        val images = m.paras.mapNotNull { it.image }
        ZipOutputStream(out).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="png" ContentType="image/png"/><Default Extension="jpeg" ContentType="image/jpeg"/><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/><Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/></Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            put("word/_rels/document.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering" Target="numbering.xml"/>${images.mapIndexed { k, im -> "<Relationship Id=\"rIdImg${k + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/image${k + 1}.${im.ext}\"/>" }.joinToString("")}</Relationships>""")
            fun st(id: String, name: String, sz: Int, bold: Boolean, italic: Boolean = false, before: Int = 0, after: Int = 120) =
                """<w:style w:type="paragraph" w:styleId="$id"><w:name w:val="$name"/><w:basedOn w:val="Normal"/><w:qFormat/><w:pPr><w:spacing w:before="$before" w:after="$after"/></w:pPr><w:rPr>${if (bold) "<w:b/>" else ""}${if (italic) "<w:i/>" else ""}<w:sz w:val="$sz"/></w:rPr></w:style>"""
            put("word/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri"/><w:sz w:val="22"/></w:rPr></w:rPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/></w:style>${st("Title", "Title", 52, bold = true, after = 240)}${st("Heading1", "heading 1", 40, bold = true, before = 240, after = 120)}${st("Heading2", "heading 2", 32, bold = true, before = 200, after = 100)}${st("Heading3", "heading 3", 28, bold = true, before = 160, after = 80)}${st("Quote", "Quote", 22, bold = false, italic = true)}${st("ListParagraph", "List Paragraph", 22, bold = false, after = 60)}</w:styles>""")
            put("word/numbering.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:abstractNum w:abstractNumId="0"><w:lvl w:ilvl="0"><w:start w:val="1"/><w:numFmt w:val="bullet"/><w:lvlText w:val="•"/><w:pPr><w:ind w:left="720" w:hanging="360"/></w:pPr></w:lvl></w:abstractNum><w:abstractNum w:abstractNumId="1"><w:lvl w:ilvl="0"><w:start w:val="1"/><w:numFmt w:val="decimal"/><w:lvlText w:val="%1."/><w:pPr><w:ind w:left="720" w:hanging="360"/></w:pPr></w:lvl></w:abstractNum><w:num w:numId="1"><w:abstractNumId w:val="0"/></w:num><w:num w:numId="2"><w:abstractNumId w:val="1"/></w:num></w:numbering>""")
            val sb = StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><w:body>""")
            images.forEachIndexed { k, im -> z.putNextEntry(ZipEntry("word/media/image${k + 1}.${im.ext}")); z.write(im.bytes); z.closeEntry() }
            for (p in m.paras) {
                val im = p.image; val tb = p.table
                if (im != null) { sb.append(imageXml(im, images.indexOf(im) + 1)); continue }
                if (tb != null) { sb.append(tableXml(tb)); continue }
                sb.append("<w:p><w:pPr>")
                when (p.style) {
                    PStyle.TITLE -> sb.append("<w:pStyle w:val=\"Title\"/>"); PStyle.H1 -> sb.append("<w:pStyle w:val=\"Heading1\"/>")
                    PStyle.H2 -> sb.append("<w:pStyle w:val=\"Heading2\"/>"); PStyle.H3 -> sb.append("<w:pStyle w:val=\"Heading3\"/>")
                    PStyle.QUOTE -> sb.append("<w:pStyle w:val=\"Quote\"/>")
                    PStyle.BULLET -> sb.append("<w:pStyle w:val=\"ListParagraph\"/><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"1\"/></w:numPr>")
                    PStyle.NUMBER -> sb.append("<w:pStyle w:val=\"ListParagraph\"/><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"2\"/></w:numPr>")
                    else -> {}
                }
                sb.append(when (p.align) { 1 -> "<w:jc w:val=\"center\"/>"; 2 -> "<w:jc w:val=\"right\"/>"; 3 -> "<w:jc w:val=\"both\"/>"; else -> "" })
                sb.append("</w:pPr>")
                for (r in p.runs) {
                    if (r.text.isEmpty()) continue
                    sb.append("<w:r><w:rPr>${if (r.b) "<w:b/>" else ""}${if (r.i) "<w:i/>" else ""}${if (r.u) "<w:u w:val=\"single\"/>" else ""}</w:rPr><w:t xml:space=\"preserve\">${esc(r.text)}</w:t></w:r>")
                }
                sb.append("</w:p>")
            }
            if (m.paras.lastOrNull()?.table != null) sb.append("<w:p/>")
            sb.append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>")
            put("word/document.xml", sb.toString())
        }
    }

    fun readText(input: InputStream, markdown: Boolean): DocModel {
        val lines = input.bufferedReader().readText().removePrefix("\uFEFF").split("\n").map { it.trimEnd('\r') }
        if (!markdown) return DocModel(lines.map { Para(PStyle.BODY, it) })
        val out = ArrayList<Para>()
        var k = 0
        while (k < lines.size) {
            val l = lines[k]
            val t = l.trimStart()
            // Pipe table: a header row, a --- separator row, then body rows.
            if (t.startsWith("|") && k + 1 < lines.size && Regex("^\\s*\\|?\\s*:?-{3,}.*").matches(lines[k + 1])) {
                fun cells(row: String) = row.trim().removePrefix("|").removeSuffix("|").split(Regex("(?<!\\\\)\\|")).map { it.trim().replace("\\|", "|") }
                val rows = ArrayList<List<String>>(); rows += cells(l); k += 2
                while (k < lines.size && lines[k].trimStart().startsWith("|")) { rows += cells(lines[k]); k++ }
                val cols = rows.maxOf { it.size }
                out += Para().also { it.table = TableData(rows.map { r -> r + List(cols - r.size) { "" } }) }
                continue
            }
            k++
            if (t.isEmpty()) continue   // blank lines only separate blocks
            out += when {
                t.startsWith("#### ") -> Para(PStyle.H3, mdInline(t.drop(5)))
                t.startsWith("### ") -> Para(PStyle.H3, mdInline(t.drop(4)))
                t.startsWith("## ") -> Para(PStyle.H2, mdInline(t.drop(3)))
                t.startsWith("# ") -> Para(PStyle.H1, mdInline(t.drop(2)))
                t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ") -> Para(PStyle.BULLET, mdInline(t.drop(2).removePrefix("[ ] ").removePrefix("[x] ")))
                t.startsWith("> ") -> Para(PStyle.QUOTE, mdInline(t.drop(2)))
                Regex("^\\d+[.)] .*").matches(t) -> Para(PStyle.NUMBER, mdInline(t.substringAfter(' ')))
                else -> Para(PStyle.BODY, mdInline(t))
            }
        }
        return DocModel(out)
    }

    /** Inline Markdown: **bold** / __bold__, *italic* / _italic_, `code` and [links](url) become formatted runs. */
    internal fun mdInline(s: String): List<Run> {
        val out = ArrayList<Run>(); val sb = StringBuilder(); var b = false; var i = false; var k = 0
        fun flush() { if (sb.isNotEmpty()) { out += Run(sb.toString(), b, i); sb.clear() } }
        while (k < s.length) {
            val c = s[k]
            when {
                c == '\\' && k + 1 < s.length -> { sb.append(s[k + 1]); k += 2 }
                (s.startsWith("**", k) || s.startsWith("__", k)) -> { flush(); b = !b; k += 2 }
                c == '*' || (c == '_' && ((k == 0 || !s[k - 1].isLetterOrDigit()) || (k + 1 >= s.length || !s[k + 1].isLetterOrDigit()))) -> { flush(); i = !i; k++ }
                c == '`' -> { val e = s.indexOf('`', k + 1); if (e > k) { sb.append(s, k + 1, e); k = e + 1 } else { sb.append(c); k++ } }
                c == '[' -> {
                    val close = s.indexOf("](", k); val end = if (close > 0) s.indexOf(')', close) else -1
                    if (close > k && end > close) { sb.append(s, k + 1, close); k = end + 1 } else { sb.append(c); k++ }
                }
                else -> { sb.append(c); k++ }
            }
        }
        flush()
        return Runs.norm(out)
    }

    fun toMarkdown(m: DocModel): String {
        // Blocks are separated by a blank line (otherwise Markdown joins consecutive lines into one paragraph); list items stay together.
        val kept = m.paras.filter { it.image == null }
        val sb = StringBuilder(); var n = 0
        kept.forEachIndexed { idx, p ->
            val tight = idx > 0 && p.style == kept[idx - 1].style && (p.style == PStyle.BULLET || p.style == PStyle.NUMBER)
            if (idx > 0) sb.append(if (tight) "\n" else "\n\n")
            val t = p.table
            if (t != null) {
                fun cell(x: String) = x.replace("\n", " ").replace("|", "\\|")
                val rows = t.cells.map { r -> "| " + r.joinToString(" | ") { cell(it) } + " |" }
                sb.append((listOf(rows.first(), "|" + " --- |".repeat(t.colCount)) + rows.drop(1)).joinToString("\n")); n = 0; return@forEachIndexed
            }
            n = if (p.style == PStyle.NUMBER) n + 1 else 0
            val txt = p.runs.joinToString("") { r -> var x = r.text; if (x.isBlank()) x else { if (r.i) x = "*$x*"; if (r.b) x = "**$x**"; x } }
            sb.append(when (p.style) {
                PStyle.TITLE, PStyle.H1 -> "# $txt"; PStyle.H2 -> "## $txt"; PStyle.H3 -> "### $txt"
                PStyle.BULLET -> "- $txt"; PStyle.NUMBER -> "$n. $txt"; PStyle.QUOTE -> "> $txt"; else -> txt
            })
        }
        return sb.append("\n").toString()
    }

    fun toPlain(m: DocModel) = m.flatText().joinToString("\n") { it.text }

    /** Paginated PDF export (A4) drawn with StaticLayout. */
    fun exportPdf(m: DocModel, out: OutputStream) {
        val pw = 595; val ph = 842; val mg = 56f; val width = (pw - 2 * mg).toInt()
        val pdf = PdfDocument()
        var pageNo = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pw, ph, pageNo).create())
        var y = mg
        var num = 0
        fun ensure(h: Float) {
            if (y + h > ph - mg && y > mg) { pdf.finishPage(page); pageNo++; page = pdf.startPage(PdfDocument.PageInfo.Builder(pw, ph, pageNo).create()); y = mg }
        }
        for (p in m.paras) {
            val im = p.image; val tb = p.table
            if (im != null) {
                val bm = android.graphics.BitmapFactory.decodeByteArray(im.bytes, 0, im.bytes.size)
                if (bm != null) {
                    val dw = width * im.frac; val dh = dw * bm.height / bm.width
                    ensure(dh); page.canvas.drawBitmap(bm, null, android.graphics.RectF(mg, y, mg + dw, y + dh), Paint(Paint.FILTER_BITMAP_FLAG)); y += dh + 8f; bm.recycle()
                }
                continue
            }
            if (tb != null) {
                val cols = tb.colCount.coerceAtLeast(1); val cw = width / cols.toFloat()
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = 0xFF111111.toInt() }
                val border = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.7f; color = 0xFF888888.toInt() }
                for (row in tb.cells) {
                    val layouts = (0 until cols).map { c -> val t = row.getOrElse(c) { "" }.ifEmpty { " " }; StaticLayout.Builder.obtain(t, 0, t.length, tp, (cw - 8f).toInt().coerceAtLeast(10)).build() }
                    val rh = (layouts.maxOf { it.height } + 8).toFloat()
                    ensure(rh)
                    layouts.forEachIndexed { c, l ->
                        page.canvas.drawRect(mg + c * cw, y, mg + (c + 1) * cw, y + rh, border)
                        page.canvas.save(); page.canvas.translate(mg + c * cw + 4f, y + 4f); l.draw(page.canvas); page.canvas.restore()
                    }
                    y += rh
                }
                y += 10f
                continue
            }
            num = if (p.style == PStyle.NUMBER) num + 1 else 0
            val size = when (p.style) { PStyle.TITLE -> 26f; PStyle.H1 -> 20f; PStyle.H2 -> 16f; PStyle.H3 -> 13.5f; else -> 11f }
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; color = 0xFF111111.toInt()
                val heading = p.style in setOf(PStyle.TITLE, PStyle.H1, PStyle.H2, PStyle.H3)
                typeface = Typeface.create(if (p.style == PStyle.TITLE) Typeface.SERIF else Typeface.SANS_SERIF,
                    if (heading) Typeface.BOLD else if (p.style == PStyle.QUOTE) Typeface.ITALIC else Typeface.NORMAL)
            }
            val prefix = when (p.style) { PStyle.BULLET -> "•  "; PStyle.NUMBER -> "$num.  "; else -> "" }
            val indent = if (p.style == PStyle.BULLET || p.style == PStyle.NUMBER || p.style == PStyle.QUOTE) 18 else 0
            val txt = android.text.SpannableStringBuilder(prefix).also { sb ->
                if (p.runs.isEmpty()) sb.append(" ")
                for (r in p.runs) {
                    val st = sb.length; sb.append(r.text)
                    if (r.b) sb.setSpan(android.text.style.StyleSpan(Typeface.BOLD), st, sb.length, 0)
                    if (r.i) sb.setSpan(android.text.style.StyleSpan(Typeface.ITALIC), st, sb.length, 0)
                    if (r.u) sb.setSpan(android.text.style.UnderlineSpan(), st, sb.length, 0)
                }
            }
            val align = when (p.align) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
            val layout = StaticLayout.Builder.obtain(txt, 0, txt.length, paint, width - indent).setAlignment(align).setLineSpacing(0f, 1.15f).build()
            val gapBefore = if (p.style in setOf(PStyle.H1, PStyle.H2, PStyle.H3, PStyle.TITLE)) 8f else 0f
            if (y + gapBefore + layout.height > ph - mg && y > mg) {
                pdf.finishPage(page); pageNo++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(pw, ph, pageNo).create()); y = mg
            }
            y += gapBefore
            page.canvas.save(); page.canvas.translate(mg + indent, y); layout.draw(page.canvas); page.canvas.restore()
            y += layout.height + 6f
        }
        pdf.finishPage(page); pdf.writeTo(out); pdf.close()
    }
}
