package `in`.visheshraghuvanshi.documents.office

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** OpenDocument text (.odt), spreadsheet (.ods) and presentation (.odp) support. */
object Odf {
    private const val NS = "xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\" xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\" " +
        "xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\" xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\" " +
        "xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\" xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\" office:version=\"1.2\""
    private const val HDR = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"

    private fun content(z: Map<String, ByteArray>) = parseXml(z["content.xml"] ?: throw java.io.IOException("Not an OpenDocument file"), mixed = true)

    /** Plain text of a paragraph-like node (keeps spaces/tabs). */
    private fun ptext(n: Node): String {
        val sb = StringBuilder()
        for (c in n.children) when (c.name) {
            "#text" -> sb.append(c.text); "text:s" -> sb.append(" ".repeat(c.attr("text:c")?.toIntOrNull() ?: 1))
            "text:tab" -> sb.append('\t'); "text:line-break" -> sb.append(' '); "text:note", "office:annotation" -> {}
            else -> sb.append(ptext(c))
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ ODT
    private data class F(val b: Boolean = false, val i: Boolean = false, val u: Boolean = false)

    fun readOdt(input: InputStream): DocModel {
        val z = readZip(input); val root = content(z)
        val fmt = HashMap<String, F>(); val alignOf = HashMap<String, Int>()
        for (st in root.all("style:style")) {
            val name = st.attr("style:name") ?: continue
            st.child("style:text-properties")?.let { tp ->
                val w = tp.attr("fo:font-weight")
                fmt[name] = F(w == "bold" || (w?.toIntOrNull() ?: 0) >= 600, tp.attr("fo:font-style") == "italic", (tp.attr("style:text-underline-style") ?: "none") != "none")
            }
            st.child("style:paragraph-properties")?.attr("fo:text-align")?.let { a -> alignOf[name] = when (a) { "center" -> 1; "end", "right" -> 2; "justify" -> 3; else -> 0 } }
        }
        fun inline(n: Node, f: F, out: MutableList<Run>) {
            for (c in n.children) when (c.name) {
                "#text" -> if (c.text.isNotEmpty()) out += Run(c.text, f.b, f.i, f.u)
                "text:span" -> { val sf = fmt[c.attr("text:style-name")]; inline(c, if (sf == null) f else F(f.b || sf.b, f.i || sf.i, f.u || sf.u), out) }
                "text:a" -> inline(c, f, out)
                "text:s" -> out += Run(" ".repeat(c.attr("text:c")?.toIntOrNull() ?: 1), f.b, f.i, f.u)
                "text:tab" -> out += Run("\t", f.b, f.i, f.u)
                "text:line-break" -> out += Run(" ", f.b, f.i, f.u)
                else -> {}
            }
        }
        val paras = ArrayList<Para>()
        fun block(n: Node, inList: Boolean) {
            for (c in n.children) when (c.name) {
                "text:h", "text:p" -> {
                    val sn = c.attr("text:style-name") ?: ""
                    val style = when {
                        c.name == "text:h" -> when (c.attr("text:outline-level")?.toIntOrNull() ?: 1) { 1 -> PStyle.H1; 2 -> PStyle.H2; else -> PStyle.H3 }
                        sn.equals("Title", true) -> PStyle.TITLE
                        sn.contains("Quote", true) -> PStyle.QUOTE
                        inList -> PStyle.BULLET
                        else -> PStyle.BODY
                    }
                    val runs = ArrayList<Run>(); inline(c, fmt[sn] ?: F(), runs)
                    paras += Para(style, Runs.norm(runs)).also { it.align = alignOf[sn] ?: 0 }
                }
                "text:list", "text:list-item", "text:list-header" -> block(c, true)
                "text:section", "table:table", "table:table-row", "table:table-cell", "table:table-rows", "table:table-header-rows", "text:index-body", "text:table-of-content" -> block(c, inList)
            }
        }
        root.all("office:text").firstOrNull()?.let { block(it, false) }
        return DocModel(paras)
    }

    fun writeOdt(m: DocModel, out: OutputStream) {
        val styleNames = LinkedHashMap<F, String>()
        fun tname(f: F) = styleNames.getOrPut(f) { "T${styleNames.size + 1}" }
        val body = StringBuilder()
        var num = 0; var open: PStyle? = null
        fun closeList() { if (open != null) { body.append("</text:list>"); open = null } }
        for (p in m.flatText()) {
            if (p.style != PStyle.BULLET && p.style != PStyle.NUMBER) closeList()
            else if (open != p.style) { closeList(); body.append("<text:list text:style-name=\"${if (p.style == PStyle.BULLET) "LB" else "LN"}\">"); open = p.style }
            val ps = "P${p.style.ordinal}_${p.align}"
            val inner = StringBuilder()
            for (r in p.runs) {
                val t = esc(r.text).replace("\t", "<text:tab/>")
                if (r.b || r.i || r.u) inner.append("<text:span text:style-name=\"${tname(F(r.b, r.i, r.u))}\">$t</text:span>") else inner.append(t)
            }
            val tag = when (p.style) { PStyle.H1 -> "<text:h text:style-name=\"$ps\" text:outline-level=\"1\">"; PStyle.H2 -> "<text:h text:style-name=\"$ps\" text:outline-level=\"2\">"; PStyle.H3 -> "<text:h text:style-name=\"$ps\" text:outline-level=\"3\">"; else -> "<text:p text:style-name=\"$ps\">" }
            val end = if (p.style in setOf(PStyle.H1, PStyle.H2, PStyle.H3)) "</text:h>" else "</text:p>"
            if (p.style == PStyle.BULLET || p.style == PStyle.NUMBER) body.append("<text:list-item>$tag$inner$end</text:list-item>") else body.append("$tag$inner$end")
            num++
        }
        closeList()
        val styles = StringBuilder()
        for ((f, n) in styleNames) styles.append("<style:style style:name=\"$n\" style:family=\"text\"><style:text-properties${if (f.b) " fo:font-weight=\"bold\"" else ""}${if (f.i) " fo:font-style=\"italic\"" else ""}${if (f.u) " style:text-underline-style=\"solid\" style:text-underline-width=\"auto\" style:text-underline-color=\"font-color\"" else ""}/></style:style>")
        for (st in PStyle.entries) for (al in 0..3) {
            val size = when (st) { PStyle.TITLE -> "26pt"; PStyle.H1 -> "20pt"; PStyle.H2 -> "16pt"; PStyle.H3 -> "14pt"; else -> "11pt" }
            val bold = st in setOf(PStyle.TITLE, PStyle.H1, PStyle.H2, PStyle.H3)
            styles.append("<style:style style:name=\"P${st.ordinal}_$al\" style:family=\"paragraph\"><style:paragraph-properties fo:text-align=\"${arrayOf("start", "center", "end", "justify")[al]}\" fo:margin-bottom=\"0.2cm\"/><style:text-properties fo:font-size=\"$size\"${if (bold) " fo:font-weight=\"bold\"" else ""}${if (st == PStyle.QUOTE) " fo:font-style=\"italic\"" else ""}/></style:style>")
        }
        styles.append("<text:list-style style:name=\"LB\"><text:list-level-style-bullet text:level=\"1\" text:bullet-char=\"•\"/></text:list-style>")
        styles.append("<text:list-style style:name=\"LN\"><text:list-level-style-number text:level=\"1\" style:num-suffix=\".\" style:num-format=\"1\"/></text:list-style>")
        val xml = "$HDR<office:document-content $NS><office:automatic-styles>$styles</office:automatic-styles><office:body><office:text>$body</office:text></office:body></office:document-content>"
        zipOdf(out, "application/vnd.oasis.opendocument.text", xml)
    }

    /** Mixed-content serialiser: "#text" nodes keep their order inside paragraphs. */
    internal fun Node.toMixedXml(sb: StringBuilder = StringBuilder()): StringBuilder {
        if (name == "#text") { sb.append(text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")); return sb }
        sb.append('<').append(name)
        for ((k, v) in attrs) sb.append(' ').append(k).append("=\"").append(esc(v)).append('"')
        if (children.isEmpty()) sb.append("/>") else { sb.append('>'); for (c in children) c.toMixedXml(sb); sb.append("</").append(name).append('>') }
        return sb
    }

    /** Writes a package keeping entry order; "mimetype" must be first and STORED. */
    internal fun writeOdfPackage(entries: Map<String, ByteArray>, out: OutputStream) {
        ZipOutputStream(out).use { z ->
            entries["mimetype"]?.let { mb ->
                val e = ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = mb.size.toLong(); compressedSize = mb.size.toLong(); crc = CRC32().also { it.update(mb) }.value }
                z.putNextEntry(e); z.write(mb); z.closeEntry()
            }
            for ((k, v) in entries) if (k != "mimetype") { z.putNextEntry(ZipEntry(k)); z.write(v); z.closeEntry() }
        }
    }

    private fun zipOdf(out: OutputStream, mime: String, contentXml: String) {
        ZipOutputStream(out).use { z ->
            val mb = mime.toByteArray()
            val e = ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = mb.size.toLong(); compressedSize = mb.size.toLong(); crc = CRC32().also { it.update(mb) }.value }
            z.putNextEntry(e); z.write(mb); z.closeEntry()
            z.putNextEntry(ZipEntry("META-INF/manifest.xml"))
            z.write("$HDR<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\" manifest:version=\"1.2\"><manifest:file-entry manifest:full-path=\"/\" manifest:media-type=\"$mime\"/><manifest:file-entry manifest:full-path=\"content.xml\" manifest:media-type=\"text/xml\"/></manifest:manifest>".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("content.xml")); z.write(contentXml.toByteArray()); z.closeEntry()
        }
    }

    // ------------------------------------------------------------------ ODS
    fun fromOdfFormula(f: String): String =
        f.removePrefix("of:").removePrefix("oooc:").replace(Regex("\\[\\$?[^.\\]]*\\.([^\\]]+)\\]")) { it.groupValues[1].replace(".", "") }.replace(';', ',')

    fun toOdfFormula(f: String): String =
        "of:=" + f.removePrefix("=").replace(Regex("(?<![A-Za-z0-9_.\\[])(\\$?[A-Z]{1,3}\\$?\\d{1,7})(?::(\\$?[A-Z]{1,3}\\$?\\d{1,7}))?(?![A-Za-z0-9_(])")) { m ->
            if (m.groupValues[2].isEmpty()) "[.${m.groupValues[1]}]" else "[.${m.groupValues[1]}:.${m.groupValues[2]}]"
        }.replace(',', ';')

    fun readOds(input: InputStream): Workbook {
        val z = readZip(input); val root = content(z)
        val sheets = ArrayList<Sheet>()
        for (t in root.all("table:table")) {
            val sh = Sheet(t.attr("table:name") ?: "Sheet${sheets.size + 1}"); var r = 0
            for (row in t.all("table:table-row")) {
                val rep = row.attr("table:number-rows-repeated")?.toIntOrNull() ?: 1
                val cells = ArrayList<Pair<Int, String>>(); var c = 0
                for (cell in row.children.filter { it.name == "table:table-cell" || it.name == "table:covered-table-cell" }) {
                    val crep = cell.attr("table:number-columns-repeated")?.toIntOrNull() ?: 1
                    val v = when {
                        cell.attr("table:formula") != null -> fromOdfFormula(cell.attr("table:formula")!!)
                        else -> when (cell.attr("office:value-type")) {
                            "float", "percentage", "currency" -> cell.attr("office:value") ?: ""
                            "boolean" -> if (cell.attr("office:boolean-value") == "true") "TRUE" else "FALSE"
                            "date" -> cell.attr("office:date-value") ?: ""
                            "string" -> cell.attr("office:string-value") ?: cell.kids("text:p").joinToString("\n") { ptext(it) }
                            else -> cell.kids("text:p").joinToString("\n") { ptext(it) }
                        }
                    }
                    if (v.isNotEmpty()) for (k in 0 until minOf(crep, 64)) cells += (c + k) to v
                    c += crep
                }
                if (cells.isNotEmpty()) for (k in 0 until minOf(rep, 500)) cells.forEach { (cc, v) -> sh.set(r + k, cc, v) }
                r += rep
            }
            sheets += sh
        }
        return Workbook(sheets.ifEmpty { mutableListOf(Sheet("Sheet1")) })
    }

    fun writeOds(wb: Workbook, out: OutputStream) {
        val sb = StringBuilder("$HDR<office:document-content $NS><office:body><office:spreadsheet>")
        for (s in wb.sheets) {
            sb.append("<table:table table:name=\"${esc(s.name)}\">")
            for (r in 0 until s.rows) {
                sb.append("<table:table-row>")
                for (c in 0 until maxOf(s.cols, 1)) {
                    val raw = s.raw(r, c)
                    if (raw.isEmpty()) { sb.append("<table:table-cell/>"); continue }
                    val v = s.value(r, c)
                    val f = if (raw.startsWith("=")) " table:formula=\"${esc(toOdfFormula(raw))}\"" else ""
                    when (v) {
                        is Double -> sb.append("<table:table-cell$f office:value-type=\"float\" office:value=\"$v\"><text:p>${esc(fmt(v))}</text:p></table:table-cell>")
                        is Boolean -> sb.append("<table:table-cell$f office:value-type=\"boolean\" office:boolean-value=\"$v\"><text:p>${if (v) "TRUE" else "FALSE"}</text:p></table:table-cell>")
                        else -> sb.append("<table:table-cell$f office:value-type=\"string\" office:string-value=\"${esc(v.toString())}\"><text:p>${esc(v.toString())}</text:p></table:table-cell>")
                    }
                }
                sb.append("</table:table-row>")
            }
            sb.append("</table:table>")
        }
        sb.append("</office:spreadsheet></office:body></office:document-content>")
        zipOdf(out, "application/vnd.oasis.opendocument.spreadsheet", sb.toString())
    }

    // ------------------------------------------------------------------ ODP (view / convert)
    internal fun pt(s: String?): Float? {
        if (s == null) return null
        val m = Regex("^(-?[0-9.]+)\\s*(cm|mm|in|pt|px)?$").matchEntire(s.trim()) ?: return null
        val v = m.groupValues[1].toFloatOrNull() ?: return null
        return when (m.groupValues[2]) { "cm" -> v * 28.3465f; "mm" -> v * 2.83465f; "in" -> v * 72f; "px" -> v * 0.75f; else -> v }
    }

    fun readOdp(input: InputStream): Deck {
        val z = readZip(input); val root = content(z)
        return odpDeck(z, root, root.all("draw:page").toList())
    }

    /** Renders ODP pages; text lines keep a reference to their text:p node so [OdpDoc] can edit them in place. */
    /** Solid fill colour (ARGB) of a graphic style, or null. */
    internal fun styleFill(root: Node, name: String?): Int? {
        if (name == null) return null
        val c = root.all("style:style").firstOrNull { it.attr("style:name") == name }?.child("style:graphic-properties")?.attr("draw:fill-color") ?: return null
        return runCatching { (0xFF000000L or c.removePrefix("#").toLong(16)).toInt() }.getOrNull()
    }

    internal fun odpDeck(z: Map<String, ByteArray>, root: Node, pages: List<Node>): Deck {
        val pl = z["styles.xml"]?.let { parseXml(it) }?.all("style:page-layout-properties")?.firstOrNull()
        val w = pt(pl?.attr("fo:page-width")) ?: 794f; val h = pt(pl?.attr("fo:page-height")) ?: 446f
        val slides = ArrayList<SlideM>()
        for (page in pages) {
            val shapes = ArrayList<SShape>()
            for (fr in page.all("draw:frame")) {
                val x = (pt(fr.attr("svg:x")) ?: 0f) / w; val y = (pt(fr.attr("svg:y")) ?: 0f) / h
                val fw = (pt(fr.attr("svg:width")) ?: w) / w; val fh = (pt(fr.attr("svg:height")) ?: h) / h
                val cls = fr.attr("presentation:class") ?: ""
                fr.child("draw:text-box")?.let { tb ->
                    val size = when (cls) { "title" -> 34f; "subtitle" -> 24f; "outline" -> 20f; else -> 18f }
                    val lines = tb.all("text:p").filter { ptext(it).isNotBlank() }.map { SLine(ptext(it).trim(), size, cls == "title", cls == "outline", ref = it) }.toList()
                    if (lines.isNotEmpty()) shapes += SShape(x, y, fw, fh, lines, center = cls == "title" && slides.isEmpty())
                }
                fr.child("draw:image")?.attr("xlink:href")?.let { href ->
                    z[href]?.let { bytes ->
                        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                        var sm = 1; while (maxOf(o.outWidth, o.outHeight) / (sm * 2) >= 1600) sm *= 2
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sm })?.let { shapes += SShape(x, y, fw, fh, image = it) }
                    }
                }
            }
            for (cs in page.all("draw:custom-shape")) {
                val x = (pt(cs.attr("svg:x")) ?: 0f) / w; val y = (pt(cs.attr("svg:y")) ?: 0f) / h
                val fw = (pt(cs.attr("svg:width")) ?: w) / w; val fh = (pt(cs.attr("svg:height")) ?: h) / h
                val geom = when (cs.child("draw:enhanced-geometry")?.attr("draw:type")) { "ellipse" -> "ellipse"; "round-rectangle" -> "roundRect"; "isosceles-triangle" -> "triangle"; "right-arrow" -> "rightArrow"; "star5" -> "star5"; else -> "rect" }
                shapes += SShape(x, y, fw, fh, emptyList(), styleFill(root, cs.attr("draw:style-name")), geom = geom)
            }
            slides += SlideM(shapes)
        }
        return Deck(slides.ifEmpty { listOf(SlideM(emptyList())) }, w, h)
    }
}

/** Collapses a rendered deck into editable outline slides (largest text = title). */
fun deckToOutline(deck: Deck): List<BSlide> = deck.slides.map { s ->
    val texts = s.shapes.filter { it.lines.isNotEmpty() }
    val head = texts.maxByOrNull { it.lines.first().sizePt }
    BSlide(head?.lines?.joinToString(" ") { it.text } ?: "", texts.filter { it !== head }.flatMap { it.lines }.joinToString("\n") { it.text })
}
