package `in`.visheshraghuvanshi.voffice.office

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.OutputStream
import java.util.Locale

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

    private fun kindOf(n: Node) = if (n.name == "draw:frame") "picture" else when (n.child("draw:enhanced-geometry")?.attr("draw:type")) {
        "ellipse" -> "ellipse"; "round-rectangle" -> "roundRect"; "isosceles-triangle" -> "triangle"; "right-arrow" -> "rightArrow"; "star5" -> "star5"; else -> "rect" }

    override fun objects(slide: Int): List<SObject> {
        val page = pages.getOrNull(slide) ?: return emptyList()
        return page.children.filter { isMine(it) }.mapNotNull { n ->
            val id = idOf(n) ?: return@mapNotNull null
            val w = Odf.pt(n.attr("svg:width")) ?: return@mapNotNull null; val h = Odf.pt(n.attr("svg:height")) ?: return@mapNotNull null
            SObject(id, kindOf(n), (Odf.pt(n.attr("svg:x")) ?: 0f) / pageWpt, (Odf.pt(n.attr("svg:y")) ?: 0f) / pageHpt, w / pageWpt, h / pageHpt,
                Odf.styleFill(root, n.attr("draw:style-name")), if (h > 0f) w / h else 1f)
        }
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
        val type = when (kind) { "ellipse" -> "ellipse"; "roundRect" -> "round-rectangle"; "triangle" -> "isosceles-triangle"; "rightArrow" -> "right-arrow"; "star5" -> "star5"; else -> "rectangle" }
        val st = "<style:style style:name=\"DocShape$id\" style:family=\"graphic\"><style:graphic-properties draw:fill=\"solid\" draw:fill-color=\"#${"%06x".format(color and 0xFFFFFF)}\" draw:stroke=\"none\"/></style:style>"
        styles()?.children?.add(parseXml(st.toByteArray()))
        return addToPage(slide, "<draw:custom-shape draw:name=\"Voffice shape $id\" draw:style-name=\"DocShape$id\" draw:layer=\"layout\" svg:width=\"${cm(w)}\" svg:height=\"${cm(h)}\" svg:x=\"${cm((pageWpt - w) / 2)}\" svg:y=\"${cm((pageHpt - h) / 2)}\">" +
            "<draw:enhanced-geometry svg:viewBox=\"0 0 21600 21600\" draw:type=\"$type\"/></draw:custom-shape>")
    }

    private fun withAttrs(n: Node, extra: Map<String, String>): Node = Node(n.name, n.attrs + extra).also { c -> c.text = n.text; c.children.addAll(n.children) }

    override fun updateObject(slide: Int, id: Int, x: Float, y: Float, w: Float, h: Float, color: Int?) {
        val page = pages.getOrNull(slide) ?: return
        val i = page.children.indexOfFirst { isMine(it) && idOf(it) == id }.takeIf { it >= 0 } ?: return
        val n = page.children[i]; val old = objects(slide).firstOrNull { it.id == id } ?: return
        val wp = w.coerceIn(0.03f, 1f) * pageWpt; val hp = if (n.name == "draw:frame") wp / old.aspect else h.coerceIn(0.03f, 1f) * pageHpt
        page.children[i] = withAttrs(n, mapOf("svg:x" to cm(x.coerceIn(0f, 1f) * pageWpt), "svg:y" to cm(y.coerceIn(0f, 1f) * pageHpt), "svg:width" to cm(wp), "svg:height" to cm(hp)))
        if (color != null && n.name == "draw:custom-shape") styleNode(n.attr("draw:style-name"))?.let { sn ->
            val gi = sn.children.indexOfFirst { it.name == "style:graphic-properties" }
            if (gi >= 0) sn.children[gi] = withAttrs(sn.children[gi], mapOf("draw:fill" to "solid", "draw:fill-color" to "#" + "%06x".format(color and 0xFFFFFF)))
        }
        bump()
    }

    override fun removeObject(slide: Int, id: Int) {
        val page = pages.getOrNull(slide) ?: return
        val n = page.children.firstOrNull { isMine(it) && idOf(it) == id } ?: return
        page.children.remove(n); styleNode(n.attr("draw:style-name"))?.let { styles()?.children?.remove(it) }; bump()
    }

    override fun write(out: OutputStream) {
        val all = LinkedHashMap(entries)
        all["content.xml"] = with(Odf) { ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + root.toMixedXml().toString()).toByteArray() }
        Odf.writeOdfPackage(all, out)
    }
}
