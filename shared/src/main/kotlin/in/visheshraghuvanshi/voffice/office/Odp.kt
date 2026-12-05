package `in`.visheshraghuvanshi.voffice.office

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.OutputStream
import java.util.Locale
import kotlin.math.roundToInt

/**
 * An opened .odp edited **in place**: text, slide order, duplicate and delete are applied to content.xml, so images,
 * master pages, styles and transitions of the source file are kept untouched.
 */
class OdpDoc(private val entries: LinkedHashMap<String, ByteArray>) : DeckDoc {
    constructor(map: Map<String, ByteArray>) : this(LinkedHashMap(map))

    private val root = parseXml(entries["content.xml"] ?: throw java.io.IOException("Not an .odp file"), mixed = true)
    private val holder: Node = root.all("office:presentation").firstOrNull() ?: throw java.io.IOException("This presentation has no slides.")
    private val pages = holder.children.filter { it.name == "draw:page" }.toMutableList()
    private var changedFlag = false
    override var version by mutableIntStateOf(0)
        private set
    override val changed get() = changedFlag

    init {
        if (pages.isEmpty()) throw java.io.IOException("This presentation has no slides.")
    }

    override fun deck(): Deck = Odf.odpDeck(entries, root, pages)

    override fun setText(line: SLine, text: String) {
        val p = line.ref ?: return
        val span = p.children.firstOrNull { it.name == "text:span" }
        val node = Node("#text", emptyMap()).also { it.text = text }
        if (span != null) { span.children.clear(); span.children.add(node); p.children.clear(); p.children.add(span) }
        else { p.children.clear(); p.children.add(node) }
        p.text = text
        bump()
    }

    /** Re-applies the page order inside the presentation element, keeping any non-page children in place. */
    private fun applyOrder() {
        val slots = holder.children.indices.filter { holder.children[it].name == "draw:page" }
        val copy = holder.children.toMutableList()
        slots.forEachIndexed { k, idx -> copy[idx] = pages[k] }
        holder.children.clear(); holder.children.addAll(copy)
    }

    private fun bump() { changedFlag = true; version++ }

    override fun move(i: Int, to: Int) {
        if (i !in pages.indices || to !in pages.indices || i == to) return
        pages.add(to, pages.removeAt(i)); applyOrder(); bump()
    }

    override fun delete(i: Int) {
        if (pages.size <= 1 || i !in pages.indices) return
        val gone = pages.removeAt(i); holder.children.remove(gone); bump()
    }

    private fun copyOf(n: Node, drop: Set<String>): Node {
        val c = Node(n.name, n.attrs.filterKeys { it !in drop }); c.text = n.text
        for (k in n.children) c.children.add(copyOf(k, drop)); return c
    }

    override fun duplicate(i: Int) {
        val src = pages.getOrNull(i) ?: return
        val names = pages.mapNotNull { it.attr("draw:name") }.toSet()
        var k = 2; val base = src.attr("draw:name") ?: "page"
        while ("$base-$k" in names) k++
        val copy = copyOf(src, setOf("xml:id", "draw:id"))
        val fixed = Node(copy.name, copy.attrs + ("draw:name" to "$base-$k")).also { it.text = copy.text; it.children.addAll(copy.children) }
        pages.add(i + 1, fixed)
        holder.children.add(holder.children.indexOf(src) + 1, fixed)
        applyOrder(); bump()
    }


    // ---------------------------------------------------------------- pictures and shapes
    private val pageWpt: Float; private val pageHpt: Float
    init {
        // The slide size of the master page, as OdpReader draws it. The first page layout in styles.xml is often the A4 portrait notes /
        // handout layout: pictures and shapes were then placed and sized on the wrong page (a picture added at 2:1 read back at about
        // 5:1, EditingFeaturesTest.slideEditsSurviveSaving "picture aspect kept").
        val size = runCatching { OdpReader(entries, root).pageSize(pages) }.getOrElse { 794f to 446f }
        pageWpt = size.first; pageHpt = size.second
    }
    override val supportsObjects: Boolean get() = true
    private fun cm(pt: Float) = String.format(Locale.US, "%.3fcm", pt / 28.3465f)
    private fun isMine(n: Node) = (n.name == "draw:frame" || n.name == "draw:custom-shape") && n.attr("draw:name")?.let { it.startsWith("Voffice ") || it.startsWith("VOffice ") || it.startsWith("Documents ") } == true
    private fun idOf(n: Node) = n.attr("draw:name")?.substringAfterLast(' ')?.toIntOrNull()
    private fun nextId() = (pages.flatMap { p -> p.children.filter { isMine(it) }.mapNotNull { idOf(it) } }.maxOrNull() ?: 0) + 1
    private fun styles() = root.all("office:automatic-styles").firstOrNull()
    private fun styleNode(name: String?) = styles()?.children?.firstOrNull { it.name == "style:style" && it.attr("style:name") == name }

    private fun kindOf(n: Node) = if (n.name == "draw:frame") (if (n.child("draw:text-box") != null) "text" else "picture") else SlideShapes.fromOdf(n.child("draw:enhanced-geometry")?.attr("draw:type"))

    /** Shapes placed by position and size (rotated ones, lines and groups are drawn but not moved here). */
    private fun editable(n: Node) = n.name in setOf("draw:frame", "draw:custom-shape", "draw:rect", "draw:ellipse") &&
        n.attr("svg:width") != null && n.attr("svg:height") != null && n.attr("draw:transform") == null
    /** Shapes added here keep the number in their name; others are numbered by their place on the page (from 100000). */
    private fun idFor(page: Node, i: Int): Int? { val n = page.children[i]; return if (isMine(n)) idOf(n) else 100000 + i }
    private fun indexOf(page: Node, id: Int): Int = page.children.indices.firstOrNull { editable(page.children[it]) && idFor(page, it) == id } ?: -1
    override val editsAllObjects get() = true

    override fun objects(slide: Int): List<SObject> {
        val page = pages.getOrNull(slide) ?: return emptyList()
        return page.children.indices.filter { editable(page.children[it]) }.mapNotNull { i ->
            val n = page.children[i]
            val id = idFor(page, i) ?: return@mapNotNull null
            val w = Odf.pt(n.attr("svg:width")) ?: return@mapNotNull null; val h = Odf.pt(n.attr("svg:height")) ?: return@mapNotNull null
            val g = graphicProps(n)
            val kind = when { n.name == "draw:frame" && n.child("table:table") != null -> "table"; n.name == "draw:frame" && n.child("draw:object") != null -> "chart"
                n.name == "draw:frame" && n.attr("presentation:class") != null && n.child("draw:image") == null -> "text"; n.name == "draw:ellipse" -> "ellipse"; else -> kindOf(n) }
            SObject(id, kind, (Odf.pt(n.attr("svg:x")) ?: 0f) / pageWpt, (Odf.pt(n.attr("svg:y")) ?: 0f) / pageHpt, w / pageWpt, h / pageHpt,
                g?.takeIf { it.attr("draw:fill") == "solid" }?.attr("draw:fill-color")?.let(::rgb) ?: Odf.styleFill(root, n.attr("draw:style-name")),
                if (h > 0f) w / h else 1f, outline = g?.takeIf { it.attr("draw:stroke") == "solid" }?.attr("svg:stroke-color")?.let(::rgb),
                fromFile = !isMine(n), label = n.all("text:p").joinToString(" ") { Odf.plain(it) }.trim().take(40))
        }
    }
    private fun rgb(v: String) = runCatching { (0xFF000000L or v.removePrefix("#").toLong(16)).toInt() }.getOrNull()
    /** The style that carries a shape's fill and outline: a placeholder's presentation style, else its graphic style. */
    private fun styleKey(n: Node) = if (n.attr("presentation:style-name") != null) "presentation:style-name" else "draw:style-name"
    private fun graphicProps(n: Node) = styleNode(n.attr(styleKey(n)))?.child("style:graphic-properties")
    /** A style of the shape's own, so changing it does not change other shapes that shared it. */
    private fun ownGraphicProps(page: Node, i: Int): Node {
        val n = page.children[i]; val key = styleKey(n); val cur = n.attr(key)
        fun uses(x: Node): Int = (if (x.attr(key) == cur) 1 else 0) + x.children.sumOf(::uses)
        val users = if (cur == null) 0 else pages.sumOf(::uses)
        val st = styleNode(cur)
        val own = if (st != null && users <= 1) st else {
            val name = freshStyle("VofGr")
            Node("style:style", (st?.attrs ?: mapOf("style:family" to if (key == "draw:style-name") "graphic" else "presentation")) + ("style:name" to name)).also { copy ->
                st?.children?.forEach { c -> copy.children.add(Node(c.name, c.attrs).also { it.children.addAll(c.children); it.text = c.text }) }
                styles()?.children?.add(copy)
                page.children[i] = withAttrs(n, mapOf(key to name))
            }
        }
        return own.child("style:graphic-properties") ?: Node("style:graphic-properties", emptyMap()).also { own.children.add(0, it) }
    }
    private fun setGraphic(slide: Int, id: Int, attrs: Map<String, String?>) {
        val page = pages.getOrNull(slide) ?: return; val i = indexOf(page, id).takeIf { it >= 0 } ?: return
        // LibreOffice also keeps a fill on the frame's text style, which wins over the shape's: let the shape's own decide.
        if ("draw:fill" in attrs) styleNode(page.children[i].attr("draw:text-style-name"))?.children?.removeAll { it.name == "loext:graphic-properties" }
        val g = ownGraphicProps(page, i)
        // The new values go first, and "fill with the slide background" goes: LibreOffice reads these in order and lets a later
        // one undo draw:fill.
        val rest = g.attrs - attrs.keys - (if ("draw:fill" in attrs) setOf("loext:fill-use-slide-background") else emptySet())
        g.attrs = attrs.filterValues { it != null }.mapValues { it.value!! } + rest; bump()
    }
    private fun hexOf(c: Int) = "#" + "%06x".format(c and 0xFFFFFF)
    override fun setFill(slide: Int, id: Int, color: Int?) = setGraphic(slide, id, if (color == null) mapOf("draw:fill" to "none") else mapOf("draw:fill" to "solid", "draw:fill-color" to hexOf(color)))
    override fun setOutline(slide: Int, id: Int, color: Int?, widthPt: Float) = setGraphic(slide, id,
        if (color == null) mapOf("draw:stroke" to "none") else mapOf("draw:stroke" to "solid", "svg:stroke-color" to hexOf(color), "svg:stroke-width" to cm(widthPt)))

    override fun duplicateObject(slide: Int, id: Int): Int? {
        val page = pages.getOrNull(slide) ?: return null; val i = indexOf(page, id).takeIf { it >= 0 } ?: return null
        val n = page.children[i]
        val xml = with(Odf) { n.toMixedXml().toString() }
        val copy = parse(xml)
        val newId = nextId()
        val o = objects(slide).firstOrNull { it.id == id }
        val attrs = copy.attrs - "xml:id" - "draw:id" - "presentation:class" - "presentation:placeholder" - "presentation:user-transformed" +
            ("draw:name" to "Voffice copy $newId") + (if (o != null) mapOf("svg:x" to cm((o.x + 0.03f).coerceAtMost(0.95f) * pageWpt), "svg:y" to cm((o.y + 0.03f).coerceAtMost(0.95f) * pageHpt)) else emptyMap())
        page.children.add(i + 1, Node(copy.name, attrs).also { it.text = copy.text; it.children.addAll(copy.children) })
        bump(); return newId
    }

    private fun addToPage(slide: Int, xml: String): Boolean {
        val page = pages.getOrNull(slide) ?: return false
        page.children.add(parseXml(xml.toByteArray())); bump(); return true
    }

    override fun addPicture(slide: Int, img: ImageBlock): Boolean {
        if (pages.getOrNull(slide) == null) return false
        val id = nextId()
        val path = "Pictures/documents-image$id.${img.ext}"
        entries[path] = img.bytes
        entries["META-INF/manifest.xml"]?.let { b ->
            val man = parseXml(b)
            man.children.add(Node("manifest:file-entry", mapOf("manifest:full-path" to path, "manifest:media-type" to if (img.ext == "png") "image/png" else "image/jpeg")))
            entries["META-INF/manifest.xml"] = with(Odf) { ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + man.toMixedXml().toString()).toByteArray() }
        }
        val aspect = img.wPx.toFloat() / img.hPx
        var w = pageWpt * 0.4f; var h = w / aspect
        if (h > pageHpt * 0.7f) { h = pageHpt * 0.7f; w = h * aspect }
        return addToPage(slide, "<draw:frame draw:name=\"Voffice picture $id\" draw:layer=\"layout\" svg:width=\"${cm(w)}\" svg:height=\"${cm(h)}\" svg:x=\"${cm((pageWpt - w) / 2)}\" svg:y=\"${cm((pageHpt - h) / 2)}\">" +
            "<draw:image xlink:href=\"$path\" xlink:type=\"simple\" xlink:show=\"embed\" xlink:actuate=\"onLoad\"/></draw:frame>")
    }

    override fun addShape(slide: Int, kind: String, color: Int): Boolean {
        if (pages.getOrNull(slide) == null) return false
        val id = nextId(); val w = pageWpt * 0.3f; val h = pageHpt * 0.3f
        val type = SlideShapes.odfType(kind)
        val st = "<style:style style:name=\"DocShape$id\" style:family=\"graphic\"><style:graphic-properties draw:fill=\"solid\" draw:fill-color=\"#${"%06x".format(color and 0xFFFFFF)}\" draw:stroke=\"none\"/></style:style>"
        styles()?.children?.add(parseXml(st.toByteArray()))
        return addToPage(slide, "<draw:custom-shape draw:name=\"Voffice shape $id\" draw:style-name=\"DocShape$id\" draw:layer=\"layout\" svg:width=\"${cm(w)}\" svg:height=\"${cm(h)}\" svg:x=\"${cm((pageWpt - w) / 2)}\" svg:y=\"${cm((pageHpt - h) / 2)}\">" +
            "<draw:enhanced-geometry svg:viewBox=\"0 0 21600 21600\" draw:type=\"$type\"/></draw:custom-shape>")
    }

    // ---------------------------------------------------------------- hidden slides, slide numbers
    override fun setHidden(slide: Int, hidden: Boolean) {
        val page = pages.getOrNull(slide) ?: return
        setPageProps(page, mapOf("presentation:visibility" to if (hidden) "hidden" else null)); bump()
    }
    private fun isNumberBox(n: Node) = n.name == "draw:frame" && n.attr("draw:name")?.startsWith("Voffice slide number") == true
    override val hasSlideNumbers get() = pages.any { p -> p.children.any(::isNumberBox) }
    override fun setSlideNumbers(on: Boolean) {
        pages.forEach { p -> p.children.removeAll(::isNumberBox) }
        if (on) {
            val pst = freshStyle("VofP"); addStyle("<style:style style:name=\"$pst\" style:family=\"paragraph\"><style:paragraph-properties fo:text-align=\"end\"/></style:style>")
            val tst = freshStyle("VofT"); addStyle("<style:style style:name=\"$tst\" style:family=\"text\"><style:text-properties fo:font-size=\"12pt\" fo:color=\"#7f7f7f\"/></style:style>")
            val gst = freshStyle("VofGr"); addStyle("<style:style style:name=\"$gst\" style:family=\"graphic\"><style:graphic-properties draw:stroke=\"none\" draw:fill=\"none\" draw:textarea-vertical-align=\"bottom\"/></style:style>")
            pages.forEachIndexed { i, p ->
                val id = nextId()
                p.children.add(parse("<draw:frame xmlns:draw=\"d\" xmlns:svg=\"s\" xmlns:text=\"t\" draw:name=\"Voffice slide number $id\" draw:style-name=\"$gst\" draw:layer=\"layout\" svg:width=\"${cm(pageWpt * 0.16f)}\" svg:height=\"${cm(pageHpt * 0.07f)}\" svg:x=\"${cm(pageWpt * 0.80f)}\" svg:y=\"${cm(pageHpt * 0.91f)}\">" +
                    "<draw:text-box><text:p text:style-name=\"$pst\"><text:span text:style-name=\"$tst\"><text:page-number text:select-page=\"current\">${i + 1}</text:page-number></text:span></text:p></draw:text-box></draw:frame>").let { n ->
                        Node(n.name, n.attrs.filterKeys { !it.startsWith("xmlns:") }).also { c -> c.children.addAll(n.children) } })
            }
        }
        bump()
    }

    // ---------------------------------------------------------------- tables
    override val supportsTables get() = true
    private fun tableOf(slide: Int, id: Int): Pair<Node, Node>? {
        val page = pages.getOrNull(slide) ?: return null; val f = page.children.getOrNull(indexOf(page, id)) ?: return null
        return f.child("table:table")?.let { f to it }
    }
    /** Cell fills sit in loext:graphic-properties in LibreOffice's files; plain ODF readers take style:graphic-properties. */
    private val cellGraphic get() = if (root.attr("xmlns:loext") != null) "loext:graphic-properties" else "style:graphic-properties"

    override fun addTable(slide: Int, rows: Int, cols: Int): Int? {
        if (pages.getOrNull(slide) == null) return null
        val r = rows.coerceIn(1, 30); val c = cols.coerceIn(1, 12); val id = nextId()
        val w = pageWpt * 0.8f; val rh = (pageHpt * 0.08f).coerceAtLeast(28.8f)
        val co = freshStyle("VofCo"); addStyle("<style:style style:name=\"$co\" style:family=\"table-column\"><style:table-column-properties style:column-width=\"${cm(w / c)}\" style:use-optimal-column-width=\"false\"/></style:style>")
        val ro = freshStyle("VofRo"); addStyle("<style:style style:name=\"$ro\" style:family=\"table-row\"><style:table-row-properties style:row-height=\"${cm(rh)}\" style:use-optimal-row-height=\"false\"/></style:style>")
        fun cellStyle(fill: String) = freshStyle("VofCe").also { addStyle("<style:style style:name=\"$it\" style:family=\"table-cell\"><$cellGraphic draw:fill=\"solid\" draw:fill-color=\"#$fill\" draw:textarea-vertical-align=\"middle\" fo:padding-left=\"0.254cm\" fo:padding-right=\"0.254cm\"/><style:paragraph-properties fo:border=\"0.48pt solid #ffffff\"/></style:style>") }
        val head = cellStyle("4f7cac"); val odd = cellStyle("e3eaf3"); val even = cellStyle("f2f5f9")
        val tHead = freshStyle("VofTc").also { addStyle("<style:style style:name=\"$it\" style:family=\"text\"><style:text-properties fo:color=\"#ffffff\" fo:font-weight=\"bold\" fo:font-size=\"16pt\"/></style:style>") }
        val tBody = freshStyle("VofTc").also { addStyle("<style:style style:name=\"$it\" style:family=\"text\"><style:text-properties fo:color=\"#1f1f1f\" fo:font-size=\"16pt\"/></style:style>") }
        val body = (0 until r).joinToString("") { ri ->
            "<table:table-row table:style-name=\"$ro\" table:default-cell-style-name=\"${if (ri == 0) head else if (ri % 2 == 1) odd else even}\">" +
                (0 until c).joinToString("") { "<table:table-cell><text:p><text:span text:style-name=\"${if (ri == 0) tHead else tBody}\"></text:span></text:p></table:table-cell>" } + "</table:table-row>"
        }
        val ok = addToPage(slide, "<draw:frame draw:name=\"Voffice table $id\" draw:layer=\"layout\" svg:width=\"${cm(w)}\" svg:height=\"${cm(rh * r)}\" svg:x=\"${cm((pageWpt - w) / 2)}\" svg:y=\"${cm(pageHpt * 0.28f)}\">" +
            "<table:table>" + (0 until c).joinToString("") { "<table:table-column table:style-name=\"$co\"/>" } + body + "</table:table></draw:frame>")
        return if (ok) id else null
    }

    private fun cellText(c: Node) = c.kids("text:p").joinToString("\n") { Odf.plain(it) }
    override fun tableCells(slide: Int, id: Int): List<List<String>>? =
        tableOf(slide, id)?.second?.all("table:table-row")?.map { r -> r.kids("table:table-cell").map(::cellText) }?.toList()

    /** One text:p per line, each keeping the first paragraph's style and the first span's. */
    private fun setCellText(c: Node, text: String) {
        val p0 = c.child("text:p"); val span = p0?.all("text:span")?.firstOrNull()
        c.children.removeAll { it.name == "text:p" || it.name == "#text" }
        for (line in text.split('\n')) {
            val p = Node("text:p", p0?.attrs?.let { LinkedHashMap(it) } ?: emptyMap())
            val t = Node("#text", emptyMap()).also { it.text = line }
            if (span != null) p.children.add(Node("text:span", LinkedHashMap(span.attrs)).also { it.children.add(t); it.text = line }) else { p.children.add(t); p.text = line }
            c.children.add(p)
        }
    }

    override fun setTable(slide: Int, id: Int, cells: List<List<String>>): Boolean {
        val (frame, t) = tableOf(slide, id) ?: return false
        if (cells.isEmpty() || cells.all { it.isEmpty() }) return false
        val rows = t.kids("table:table-row"); if (rows.isEmpty()) return false
        val merged = t.all("table:covered-table-cell").any() || t.all("table:table-cell").any { it.attr("table:number-columns-spanned") != null || it.attr("table:number-rows-spanned") != null } ||
            t.children.any { it.name == "table:table-header-rows" || it.name == "table:table-rows" }
        if (!merged) {
            val r = cells.size; val c = cells.maxOf { it.size }.coerceAtLeast(1)
            // columns, one element each
            val cols = t.kids("table:table-column").flatMap { col -> List(col.attr("table:number-columns-repeated")?.toIntOrNull()?.coerceIn(1, 64) ?: 1) { col.with(mapOf("table:number-columns-repeated" to null)) } }
            if (cols.size != c || t.kids("table:table-column").size != c) {
                val fw = Odf.pt(frame.attr("svg:width")) ?: (pageWpt * 0.8f)
                val co = freshStyle("VofCo"); addStyle("<style:style style:name=\"$co\" style:family=\"table-column\"><style:table-column-properties style:column-width=\"${cm(fw / c)}\" style:use-optimal-column-width=\"false\"/></style:style>")
                val base = cols.lastOrNull() ?: Node("table:table-column", emptyMap())
                val at = t.children.indexOfFirst { it.name == "table:table-column" }.takeIf { it >= 0 } ?: 0
                t.children.removeAll { it.name == "table:table-column" }
                t.children.addAll(at, List(c) { base.with(mapOf("table:style-name" to co)) })
            }
            val newRows = (0 until r).map { ri ->
                val src = rows.getOrNull(ri) ?: rows.last().deep()
                val tcs = src.kids("table:table-cell")
                Node(src.name, LinkedHashMap(src.attrs)).also { out -> repeat(c) { ci -> out.children.add(tcs.getOrNull(ci) ?: tcs.last().deep().also { it.attrs = it.attrs - "table:number-columns-repeated" }) } }
            }
            val at = t.children.indexOfFirst { it.name == "table:table-row" }
            t.children.removeAll { it.name == "table:table-row" }
            t.children.addAll(at.coerceIn(0, t.children.size), newRows)
            // the frame's height follows the rows, where their heights are known
            val hs = newRows.map { rw -> styleNode(rw.attr("table:style-name"))?.child("style:table-row-properties")?.attr("style:row-height")?.let { Odf.pt(it) } }
            if (hs.all { it != null }) {
                val page = pages[slide]; val i = page.children.indexOfFirst { it === frame }
                if (i >= 0) page.children[i] = withAttrs(frame, mapOf("svg:height" to cm(hs.sumOf { it!!.toDouble() }.toFloat())))
            }
        }
        t.kids("table:table-row").forEachIndexed { ri, row -> row.kids("table:table-cell").forEachIndexed { ci, c -> setCellText(c, cells.getOrNull(ri)?.getOrNull(ci) ?: "") } }
        bump(); return true
    }

    private fun withAttrs(n: Node, extra: Map<String, String>): Node = Node(n.name, n.attrs + extra).also { c -> c.text = n.text; c.children.addAll(n.children) }

    override fun updateObject(slide: Int, id: Int, x: Float, y: Float, w: Float, h: Float, color: Int?) {
        val page = pages.getOrNull(slide) ?: return
        val i = indexOf(page, id).takeIf { it >= 0 } ?: return
        val n = page.children[i]; val old = objects(slide).firstOrNull { it.id == id } ?: return
        val wp = w.coerceIn(0.03f, 1f) * pageWpt; val hp = if (n.name == "draw:frame" && n.child("draw:image") != null) wp / old.aspect else h.coerceIn(0.03f, 1f) * pageHpt
        page.children[i] = withAttrs(n, mapOf("svg:x" to cm(x.coerceIn(0f, 1f) * pageWpt), "svg:y" to cm(y.coerceIn(0f, 1f) * pageHpt), "svg:width" to cm(wp), "svg:height" to cm(hp)))
        if (color != null && n.name == "draw:custom-shape") styleNode(n.attr("draw:style-name"))?.let { sn ->
            val gi = sn.children.indexOfFirst { it.name == "style:graphic-properties" }
            if (gi >= 0) sn.children[gi] = withAttrs(sn.children[gi], mapOf("draw:fill" to "solid", "draw:fill-color" to "#" + "%06x".format(color and 0xFFFFFF)))
        }
        bump()
    }

    override fun removeObject(slide: Int, id: Int) {
        val page = pages.getOrNull(slide) ?: return
        val n = page.children.getOrNull(indexOf(page, id)) ?: return
        page.children.remove(n)
        if (isMine(n)) styleNode(n.attr("draw:style-name"))?.let { styles()?.children?.remove(it) }
        // Its animation goes with it (a click naming a missing shape).
        (n.attr("xml:id") ?: n.attr("draw:id"))?.let { id ->
            fun targets(x: Node): Boolean = x.attr("smil:targetElement") == id || x.children.any(::targets)
            page.all("anim:seq").filter { it.attr("presentation:node-type") == "main-sequence" }.forEach { seq -> seq.children.removeAll { it.name == "anim:par" && targets(it) } }
        }
        bump()
    }

    // ---------------------------------------------------------------- slide editing
    private fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    /** An unused automatic style name with [prefix]. */
    private fun freshStyle(prefix: String): String {
        val used = styles()?.children?.mapNotNull { it.attr("style:name") }?.toSet() ?: emptySet()
        var k = 1; while ("$prefix$k" in used) k++; return "$prefix$k"
    }
    private fun addStyle(xml: String) { styles()?.children?.add(parseXml(xml.toByteArray())) }
    /** An automatic style for text of [size] pt, bold or not (shared by every box that needs it). */
    private fun textStyle(size: Float, bold: Boolean): String {
        val name = "VofT${size.toInt()}${if (bold) "b" else ""}"
        if (styleNode(name) == null) addStyle("<style:style style:name=\"$name\" style:family=\"text\"><style:text-properties fo:font-size=\"${size.toInt()}pt\"" +
            (if (bold) " fo:font-weight=\"bold\" style:font-weight-asian=\"bold\" style:font-weight-complex=\"bold\"" else "") + "/></style:style>")
        return name
    }
    private fun paraStyle(center: Boolean): String {
        val name = if (center) "VofPc" else "VofPl"
        if (styleNode(name) == null) addStyle("<style:style style:name=\"$name\" style:family=\"paragraph\"><style:paragraph-properties fo:text-align=\"${if (center) "center" else "start"}\"/></style:style>")
        return name
    }
    private fun frameStyle(center: Boolean): String {
        val name = if (center) "VofGc" else "VofGt"
        if (styleNode(name) == null) addStyle("<style:style style:name=\"$name\" style:family=\"graphic\"><style:graphic-properties draw:stroke=\"none\" draw:fill=\"none\" draw:textarea-vertical-align=\"${if (center) "middle" else "top"}\" draw:auto-grow-height=\"false\" fo:min-height=\"0cm\"/></style:style>")
        return name
    }
    private fun listStyle(): String {
        val name = "VofL"
        if (styles()?.children?.none { it.attr("style:name") == name } != false) addStyle("<text:list-style style:name=\"$name\"><text:list-level-style-bullet text:level=\"1\" text:bullet-char=\"•\"><style:list-level-properties text:space-before=\"0cm\" text:min-label-width=\"0.9cm\"/></text:list-level-style-bullet></text:list-style>")
        return name
    }

    private fun textFrameXml(id: Int, x: Float, y: Float, w: Float, h: Float, lines: List<String>, size: Float, bold: Boolean, center: Boolean, bullet: Boolean): String {
        val ts = textStyle(size, bold); val ps = paraStyle(center)
        val paras = lines.ifEmpty { listOf("") }.joinToString("") { "<text:p text:style-name=\"$ps\"><text:span text:style-name=\"$ts\">${esc(it)}</text:span></text:p>" }
        val body = if (bullet) "<text:list text:style-name=\"${listStyle()}\">" + lines.ifEmpty { listOf("") }.joinToString("") { "<text:list-item><text:p text:style-name=\"$ps\"><text:span text:style-name=\"$ts\">${esc(it)}</text:span></text:p></text:list-item>" } + "</text:list>" else paras
        return "<draw:frame draw:name=\"Voffice text $id\" draw:style-name=\"${frameStyle(center)}\" draw:layer=\"layout\" svg:width=\"${cm(w * pageWpt)}\" svg:height=\"${cm(h * pageHpt)}\" svg:x=\"${cm(x * pageWpt)}\" svg:y=\"${cm(y * pageHpt)}\"><draw:text-box>$body</draw:text-box></draw:frame>"
    }
    private fun parse(xml: String) = parseXml(xml.toByteArray(), mixed = true)

    override fun addSlide(after: Int, layout: Int, texts: List<String>): Boolean {
        val src = pages.getOrNull(after.coerceIn(0, pages.lastIndex)) ?: return false
        val names = pages.mapNotNull { it.attr("draw:name") }.toSet()
        var k = pages.size + 1; while ("page$k" in names) k++
        val attrs = linkedMapOf("draw:name" to "page$k")
        src.attr("draw:master-page-name")?.let { attrs["draw:master-page-name"] = it }
        src.attr("draw:style-name")?.let { attrs["draw:style-name"] = it }
        val page = Node("draw:page", attrs)
        var id = nextId()
        for (b in SlideLayouts.boxes(layout)) page.children.add(parse(textFrameXml(id++, b.x, b.y, b.w, b.h, texts.getOrNull(b.which).orEmpty().lines(), b.size, b.bold, b.center, b.bullet)))
        val at = (after + 1).coerceIn(0, pages.size)
        val anchor = pages.getOrNull(at - 1)
        holder.children.add(if (anchor != null) holder.children.indexOf(anchor) + 1 else 0, page)
        pages.add(at, page); applyOrder(); bump()
        return true
    }

    override fun addTextBox(slide: Int, text: String): Boolean {
        val page = pages.getOrNull(slide) ?: return false
        page.children.add(parse(textFrameXml(nextId(), 0.25f, 0.4f, 0.5f, 0.18f, text.lines(), 24f, false, false, false))); bump(); return true
    }

    override fun formatLine(line: SLine, f: LineFmt) {
        val r = line.ref ?: return
        val p = if (r.name == "text:p" || r.name == "text:h") r else root.all("text:p").firstOrNull { pp -> pp.all("text:span").any { it === r } } ?: return
        if (f.bold != null || f.italic != null || f.underline != null || f.sizePt != null || f.color != null || f.font != null) {
            // The line's text gets one span with a new style: a copy of its current span style with the changes.
            val span: Node = if (r.name == "text:span") r else {
                val inner = r.children.singleOrNull { it.name == "text:span" }
                inner ?: Node("text:span", emptyMap()).also { sp -> sp.children.addAll(r.children); sp.text = r.text; r.children.clear(); r.children.add(sp); r.text = "" }
            }
            val old = styleNode(span.attr("text:style-name"))?.child("style:text-properties")?.attrs ?: emptyMap()
            val a = LinkedHashMap(old)
            f.bold?.let { v -> for (k in listOf("fo:font-weight", "style:font-weight-asian", "style:font-weight-complex")) a[k] = if (v) "bold" else "normal" }
            f.italic?.let { v -> for (k in listOf("fo:font-style", "style:font-style-asian", "style:font-style-complex")) a[k] = if (v) "italic" else "normal" }
            f.underline?.let { v -> a["style:text-underline-style"] = if (v) "solid" else "none"; if (v) { a["style:text-underline-width"] = "auto"; a["style:text-underline-color"] = "font-color" } }
            f.sizePt?.let { v -> a["fo:font-size"] = String.format(Locale.ROOT, "%.1fpt", v) }
            f.color?.let { v -> a["fo:color"] = "#" + "%06x".format(v and 0xFFFFFF) }
            // a named font face (style:font-name) would win over fo:font-family, so it goes
            f.font?.let { v -> for (k in listOf("style:font-name", "style:font-name-asian", "style:font-name-complex")) a.remove(k)
                a["fo:font-family"] = if (' ' in v) "'$v'" else v; a["style:font-family-complex"] = a["fo:font-family"]!! }
            val name = freshStyle("VofT")
            styles()?.children?.add(Node("style:style", mapOf("style:name" to name, "style:family" to "text")).also { it.children.add(Node("style:text-properties", a)) })
            span.attrs = span.attrs + ("text:style-name" to name)
        }
        if (f.align != null || f.spacing != null) {
            val oldP = styleNode(p.attr("text:style-name"))
            val name = freshStyle("VofP")
            val st = Node("style:style", (oldP?.attrs ?: emptyMap()) + mapOf("style:name" to name, "style:family" to "paragraph"))
            oldP?.children?.filter { it.name != "style:paragraph-properties" }?.forEach { st.children.add(it) }
            val pp = oldP?.child("style:paragraph-properties")?.attrs ?: emptyMap()
            var props = pp
            if (f.align != null) props = props + ("fo:text-align" to when (f.align) { 1 -> "center"; 2 -> "end"; else -> "start" })
            if (f.spacing != null) props = props + ("fo:line-height" to "${(f.spacing * 100).roundToInt()}%")
            st.children.add(0, Node("style:paragraph-properties", props))
            styles()?.children?.add(st)
            p.attrs = p.attrs + ("text:style-name" to name)
        }
        if (f.list != null || f.level != null) relist(p, f.list, f.level)
        bump()
    }

    // ---------------------------------------------------------------- lists
    private class Item(val p: Node, var level: Int, var kind: Int, var style: String?)
    private fun listStyleNode(name: String?): Node? = name?.let { n -> (styles()?.children.orEmpty() + root.all("text:list-style").toList()).firstOrNull { it.name == "text:list-style" && it.attr("style:name") == n } }
    private fun kindAt(style: String?, level: Int) = if (listStyleNode(style)?.kids("text:list-level-style-number")?.any { it.attr("text:level") == "${level + 1}" } == true) Lists.NUMBER else Lists.BULLET

    /** A list style of this file's own for [kind], made once: numbers 1. / a. / i. by level, or bullets • / – by level. */
    private fun ownListStyle(kind: Int): String {
        val name = if (kind == Lists.NUMBER) "VofNum" else "VofBul"
        if (listStyleNode(name) == null) styles()?.children?.add(parseXml(("<text:list-style style:name=\"$name\">" + (1..9).joinToString("") { lv ->
            val props = "<style:list-level-properties text:space-before=\"${String.format(Locale.US, "%.2f", (lv - 1) * 0.9)}cm\" text:min-label-width=\"0.9cm\"/><style:text-properties fo:font-size=\"100%\"/>"
            if (kind == Lists.NUMBER) "<text:list-level-style-number text:level=\"$lv\" style:num-format=\"${listOf("1", "a", "i")[(lv - 1) % 3]}\" style:num-suffix=\".\">$props</text:list-level-style-number>"
            else "<text:list-level-style-bullet text:level=\"$lv\" text:bullet-char=\"${if (lv % 2 == 1) "•" else "–"}\">$props</text:list-level-style-bullet>"
        } + "</text:list-style>").toByteArray()))
        return name
    }

    /**
     * Puts paragraph [target] in or out of a list, or at another level, by rewriting its text box's lists from a flat list of
     * paragraphs (each with its level, kind and list style): other paragraphs keep theirs, and the nodes themselves are kept.
     */
    private fun relist(target: Node, kind: Int?, level: Int?) {
        val box = root.all("draw:text-box").firstOrNull { b -> b.all("text:p").any { it === target } || b.all("text:h").any { it === target } }
            ?: pages.flatMap { it.children }.firstOrNull { sh -> sh.name == "draw:custom-shape" && sh.all("text:p").any { it === target } } ?: return
        val outline = pages.flatMap { it.children }.any { f -> f.attr("presentation:class") == "outline" && f.child("draw:text-box") === box }
        val items = ArrayList<Item>()
        fun walk(n: Node, lv: Int, inList: Boolean, style: String?) {
            for (c in n.children) when (c.name) {
                "text:p", "text:h" -> items += Item(c, if (inList) lv else 0, if (inList) kindAt(style, lv) else Lists.NONE, style)
                "text:list" -> { val st = c.attr("text:style-name") ?: style
                    c.children.forEach { li -> if (li.name == "text:list-item") walk(li, if (inList) lv + 1 else 0, true, st) else if (li.name == "text:list-header") walk(li, if (inList) lv + 1 else 0, false, st) } }
            }
        }
        walk(box, 0, false, null)
        val it0 = items.firstOrNull { it.p === target } ?: return
        if (level != null) it0.level = level.coerceIn(0, 4)
        if (kind != null) { it0.kind = kind; it0.style = when { kind == Lists.NONE -> null; kind == Lists.BULLET && outline -> null; else -> ownListStyle(kind) } }
        if (it0.kind == Lists.NONE) it0.level = 0
        // rebuild: plain paragraphs as they are; a run of list paragraphs with one style becomes one list, nested by level
        val at = box.children.indexOfFirst { it.name in setOf("text:p", "text:h", "text:list") }.coerceAtLeast(0)
        box.children.removeAll { it.name in setOf("text:p", "text:h", "text:list") }
        val out = ArrayList<Node>()
        var top: Node? = null; var topStyle: String? = null
        for (item in items) {
            if (item.kind == Lists.NONE) { top = null; out += item.p; continue }
            if (top == null || topStyle != item.style) {
                top = Node("text:list", item.style?.let { mapOf("text:style-name" to it) } ?: emptyMap()); topStyle = item.style; out += top
            }
            var list: Node = top
            repeat(item.level) {
                val li = list.children.lastOrNull { it.name == "text:list-item" } ?: Node("text:list-item", emptyMap()).also { list.children.add(it) }
                list = li.children.lastOrNull { it.name == "text:list" } ?: Node("text:list", emptyMap()).also { li.children.add(it) }
            }
            list.children.add(Node("text:list-item", emptyMap()).also { it.children.add(item.p) })
        }
        box.children.addAll(at.coerceAtMost(box.children.size), out)
    }

    /** The page's own drawing-page style, made private to it first when other pages share it. */
    private fun ownPageStyle(page: Node): Node {
        val cur = page.attr("draw:style-name")
        val shared = cur != null && pages.count { it.attr("draw:style-name") == cur } > 1
        val st = styleNode(cur)
        if (st != null && !shared) return st
        val name = freshStyle("VofDp")
        val copy = Node("style:style", (st?.attrs ?: mapOf("style:family" to "drawing-page")) + ("style:name" to name))
        st?.children?.forEach { c -> copy.children.add(Node(c.name, c.attrs).also { it.children.addAll(c.children) }) }
        if (copy.child("style:drawing-page-properties") == null) copy.children.add(Node("style:drawing-page-properties", emptyMap()))
        styles()?.children?.add(copy)
        page.attrs = page.attrs + ("draw:style-name" to name)
        return copy
    }
    private fun setPageProps(page: Node, changes: Map<String, String?>) {
        val st = ownPageStyle(page)
        val props = st.child("style:drawing-page-properties") ?: Node("style:drawing-page-properties", emptyMap()).also { st.children.add(it) }
        val a = LinkedHashMap(props.attrs); for ((k, v) in changes) if (v == null) a.remove(k) else a[k] = v
        props.attrs = a
    }

    override fun setBackground(slide: Int, color: Int?) {
        val page = pages.getOrNull(slide) ?: return
        setPageProps(page, if (color == null) mapOf("draw:fill" to null, "draw:fill-color" to null, "presentation:background-visible" to null)
            else mapOf("draw:fill" to "solid", "draw:fill-color" to "#" + "%06x".format(color and 0xFFFFFF), "presentation:background-visible" to "true", "draw:background-size" to "full"))
        bump()
    }

    override fun setNotes(slide: Int, text: String) {
        val page = pages.getOrNull(slide) ?: return
        val paras = text.trimEnd().lines().joinToString("") { "<text:p>${esc(it)}</text:p>" }
        val box = parse("<draw:text-box xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\" xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\">$paras</draw:text-box>")
        val notes = page.child("presentation:notes") ?: Node("presentation:notes", emptyMap()).also { page.children.add(it) }
        val frame = notes.all("draw:frame").firstOrNull { it.attr("presentation:class") == "notes" }
            ?: Node("draw:frame", mapOf("presentation:class" to "notes", "svg:width" to "16.8cm", "svg:height" to "13.4cm", "svg:x" to "2.1cm", "svg:y" to "14.1cm")).also { notes.children.add(it) }
        frame.children.removeAll { it.name == "draw:text-box" }
        frame.children.add(Node("draw:text-box", emptyMap()).also { it.children.addAll(box.children) })
        bump()
    }

    override fun reorderObject(slide: Int, id: Int, forward: Boolean) {
        val page = pages.getOrNull(slide) ?: return
        val i = indexOf(page, id).takeIf { it >= 0 } ?: return
        fun drawn(n: Node) = n.name.startsWith("draw:")
        val j = if (forward) (i + 1 until page.children.size).firstOrNull { drawn(page.children[it]) } else (i - 1 downTo 0).firstOrNull { drawn(page.children[it]) }
        if (j == null) return
        val n = page.children.removeAt(i); page.children.add(j, n); bump()
    }

    override fun setTransition(slide: Int, kind: Int) {
        val page = pages.getOrNull(slide) ?: return
        val (type, sub) = when (kind) {
            Transitions.FADE -> "fade" to "crossfade"; Transitions.PUSH -> "pushWipe" to "fromRight"; Transitions.WIPE -> "barWipe" to "leftToRight"
            Transitions.COVER -> "slideWipe" to "fromRight"; Transitions.ZOOM -> "ellipseWipe" to "circle"; else -> null to null
        }
        // LibreOffice also keeps the transition as a transitionFilter in the page's timing tree: drop it so the style's one is used.
        // Shape animations (the main sequence) use transitionFilters too, so those are kept.
        fun isMain(n: Node) = n.name == "anim:seq" && n.attr("presentation:node-type") == "main-sequence"
        page.children.removeAll { it.name == "anim:par" && it.all("anim:transitionFilter").any() && it.all("anim:seq").none(::isMain) && it.all("anim:animate").none() }
        page.children.filter { it.name == "anim:par" }.forEach { tr -> tr.children.removeAll { c -> !isMain(c) && c.all("anim:transitionFilter").any() } }
        page.children.filter { it.name == "anim:transitionFilter" }.forEach { removeNode(page, it) }
        if (type != null && root.attr("xmlns:smil") == null) root.attrs = root.attrs + ("xmlns:smil" to "urn:oasis:names:tc:opendocument:xmlns:smil-compatible:1.0")
        setPageProps(page, mapOf("smil:type" to type, "smil:subtype" to sub, "smil:direction" to null, "presentation:transition-speed" to if (type != null) "medium" else null,
            "presentation:transition-type" to null, "smil:fadeColor" to null))
        bump()
    }
    override val supportsBuilds: Boolean get() = true

    /** [keys] are places of shapes on the page ([SShape.key]); each gets a click with LibreOffice's "Fade In" entrance. */
    override fun setBuilds(slide: Int, keys: List<Int>, effects: List<Int>) {
        val page = pages.getOrNull(slide) ?: return
        val shapes = keys.distinct().mapNotNull { k -> page.children.getOrNull(k)?.takeIf { it.name.startsWith("draw:") } }
        // Shapes are named by id in the timing tree: give the ones without an id one (both forms, as LibreOffice writes them).
        val taken = HashSet<String>()
        fun walk(n: Node) { n.attr("xml:id")?.let(taken::add); n.attr("draw:id")?.let(taken::add); n.children.forEach(::walk) }
        walk(root)
        var next = 1
        val ids = shapes.map { n ->
            (n.attr("xml:id") ?: n.attr("draw:id")) ?: run {
                while ("vo-anim$next" in taken) next++
                val id = "vo-anim$next"; taken += id
                val i = page.children.indexOfFirst { it === n }
                page.children[i] = withAttrs(n, mapOf("xml:id" to id, "draw:id" to id))
                id
            }
        }
        // Out with the old main sequence; transitions stay where they are.
        page.children.filter { it.name == "anim:par" }.forEach { tr -> tr.children.removeAll { it.name == "anim:seq" && it.attr("presentation:node-type") == "main-sequence" } }
        page.children.removeAll { it.name == "anim:par" && it.children.isEmpty() }
        if (ids.isNotEmpty()) {
            for ((ns, uri) in listOf("anim" to "urn:oasis:names:tc:opendocument:xmlns:animation:1.0", "smil" to "urn:oasis:names:tc:opendocument:xmlns:smil-compatible:1.0"))
                if (root.attr("xmlns:$ns") == null) root.attrs = root.attrs + ("xmlns:$ns" to uri)
            val clicks = ids.withIndex().joinToString("") { (i, id) ->
                val effect = effects.getOrElse(i) { Effects.FADE }
                fun animate(attr: String, values: String) = "<anim:animate smil:dur=\"0.5s\" smil:fill=\"hold\" smil:targetElement=\"$id\" smil:attributeName=\"$attr\" smil:values=\"$values\" smil:keyTimes=\"0;1\" presentation:additive=\"base\"/>"
                val (preset, sub) = when (effect) { Effects.APPEAR -> "appear" to null; Effects.FLY_IN -> "fly-in" to "from-bottom"; Effects.ZOOM -> "zoom" to "in"; Effects.WIPE -> "wipe" to "from-left"; else -> "fade-in" to null }
                val moves = when (effect) {
                    Effects.APPEAR -> ""
                    Effects.FLY_IN -> animate("x", "x;x") + animate("y", "1+height/2;y")
                    Effects.ZOOM -> animate("width", "0;width") + animate("height", "0;height")
                    Effects.WIPE -> "<anim:transitionFilter smil:dur=\"0.5s\" smil:targetElement=\"$id\" smil:type=\"barWipe\" smil:subtype=\"leftToRight\"/>"
                    else -> "<anim:transitionFilter smil:dur=\"0.5s\" smil:targetElement=\"$id\" smil:type=\"fade\" smil:subtype=\"crossfade\"/>"
                }
                "<anim:par smil:begin=\"next\"><anim:par smil:begin=\"0s\"><anim:par smil:begin=\"0s\" smil:fill=\"hold\" presentation:node-type=\"on-click\" presentation:preset-class=\"entrance\" presentation:preset-id=\"ooo-entrance-$preset\"" +
                (sub?.let { " presentation:preset-sub-type=\"$it\"" } ?: "") + ">" +
                "<anim:set smil:begin=\"0s\" smil:dur=\"0.001s\" smil:fill=\"hold\" smil:targetElement=\"$id\" smil:attributeName=\"visibility\" smil:to=\"visible\"/>" +
                moves + "</anim:par></anim:par></anim:par>"
            }
            val seq = parse("<anim:seq xmlns:anim=\"a\" xmlns:smil=\"s\" xmlns:presentation=\"p\" presentation:node-type=\"main-sequence\">$clicks</anim:seq>").let { n ->
                Node("anim:seq", mapOf("presentation:node-type" to "main-sequence")).also { it.children.addAll(n.children) } }
            val rootPar = page.children.firstOrNull { it.name == "anim:par" && it.attr("presentation:node-type") == "timing-root" }
                ?: Node("anim:par", mapOf("presentation:node-type" to "timing-root")).also { tr ->
                    val notes = page.children.indexOfFirst { it.name == "presentation:notes" }
                    if (notes >= 0) page.children.add(notes, tr) else page.children.add(tr)
                }
            rootPar.children.add(seq)
        }
        bump()
    }

    private fun removeNode(under: Node, target: Node): Boolean {
        if (under.children.removeAll { it === target }) return true
        return under.children.any { removeNode(it, target) }
    }

    override fun write(out: OutputStream) {
        val all = LinkedHashMap(entries)
        all["content.xml"] = with(Odf) { ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + root.toMixedXml().toString()).toByteArray() }
        Odf.writeOdfPackage(all, out)
    }
}
