package `in`.visheshraghuvanshi.voffice.office


/**
 * Reads .odp pages the way LibreOffice Impress lays them out. Formatting in ODF lives in a chain of styles: a span's automatic style,
 * then its paragraph style, then the frame's presentation or graphic style and that style's parents (often in styles.xml); every
 * property is looked up along that chain. The page size comes from the page layout of the master pages the slides actually use
 * (styles.xml also holds the A4 portrait layout of the notes and handouts, which is not the slide size).
 * Text paragraphs keep their text:p node in [SLine.ref], so [OdpDoc] can edit them in place.
 */
internal class OdpReader(private val z: Map<String, ByteArray>, private val content: Node) {
    private val styles: Node? = z["styles.xml"]?.let { runCatching { parseXml(it) }.getOrNull() }
    private val byName = HashMap<String, Node>()
    private val pageLayouts = HashMap<String, Node>()
    private val masters = HashMap<String, Node>()
    private val gradients = HashMap<String, Node>()
    private val listStyles = HashMap<String, Node>()

    init {
        for (root in listOfNotNull(styles, content)) {   // content.xml last: its automatic styles win on a name clash
            root.all("style:style").forEach { s -> s.attr("style:name")?.let { byName[(s.attr("style:family") ?: "") + ":" + it] = s; byName[":$it"] = s } }
            root.all("style:page-layout").forEach { l -> l.attr("style:name")?.let { pageLayouts[it] = l } }
            root.all("style:master-page").forEach { m -> m.attr("style:name")?.let { masters[it] = m } }
            root.all("draw:gradient").forEach { gr -> gr.attr("draw:name")?.let { gradients[it] = gr } }
            root.all("text:list-style").forEach { l -> l.attr("style:name")?.let { listStyles[it] = l } }
        }
    }

    private fun style(name: String?, family: String? = null): Node? = name?.let { byName["${family ?: ""}:$it"] ?: byName[":$it"] }

    /** A property of [propsEl] (e.g. style:text-properties) on the style [name] or its parents. */
    private fun prop(name: String?, family: String?, propsEl: String, attr: String): String? {
        var s = style(name, family); var guard = 0
        while (s != null && guard++ < 20) {
            s.child(propsEl)?.attr(attr)?.let { return it }
            s = style(s.attr("style:parent-style-name"), s.attr("style:family"))
        }
        return null
    }

    fun pageSize(pages: List<Node>): Pair<Float, Float> {
        val master = pages.firstNotNullOfOrNull { masters[it.attr("draw:master-page-name")] } ?: masters.values.firstOrNull()
        val props = pageLayouts[master?.attr("style:page-layout-name")]?.child("style:page-layout-properties")
            ?: pageLayouts.values.firstOrNull { it.child("style:page-layout-properties")?.attr("style:print-orientation") == "landscape" }?.child("style:page-layout-properties")
        return (Odf.pt(props?.attr("fo:page-width")) ?: 794f) to (Odf.pt(props?.attr("fo:page-height")) ?: 446f)
    }

    private fun color(v: String?): Int? = v?.takeIf { it.startsWith("#") }?.let { runCatching { (0xFF000000L or it.drop(1).toLong(16)).toInt() }.getOrNull() }

    private val imgs = HashMap<String, Picture?>()
    private fun picture(href: String): Picture? = imgs.getOrPut(href) { z[href.removePrefix("./")]?.let { Picture.of(it) } }

    fun deck(pages: List<Node>): Deck {
        val (w, h) = pageSize(pages)
        val slides = pages.map { page ->
            val out = ArrayList<SShape>()
            fun fill(styleName: String?) = color(prop(styleName, "drawing-page", "style:drawing-page-properties", "draw:fill-color")
                ?.takeIf { prop(styleName, "drawing-page", "style:drawing-page-properties", "draw:fill") == "solid" })
            val master = masters[page.attr("draw:master-page-name")]
            val bg = fill(page.attr("draw:style-name")) ?: fill(master?.attr("draw:style-name"))
            // The master page's own artwork (bands, logos, lines) sits under every slide that uses it. Its placeholders (title,
            // outline, page number, date) are only templates for the slide's frames, so they are left out. Master text is drawn
            // but not editable here (it lives in styles.xml, which in-place editing does not rewrite).
            if (master != null) {
                val art = ArrayList<SShape>()
                for (n in master.children) if (n.attr("presentation:class") == null) when (n.name) {
                    "draw:frame", "draw:custom-shape", "draw:rect", "draw:ellipse" -> element(n, w, h, 0f, 0f, art)
                    "draw:g" -> children(n, w, h, 0f, 0f, art)
                }
                art.mapTo(out) { sh -> if (sh.lines.none { it.ref != null }) sh else SShape(sh.x, sh.y, sh.w, sh.h,
                    sh.lines.map { l -> SLine(l.text, l.sizePt, l.bold, l.bullet, l.color, null, l.italic, l.align, l.level, l.bulletChar, l.underline, l.prefix, l.font, l.spacing) },
                    sh.fill, sh.image, sh.center, sh.geom, sh.anchor, sh.line, sh.table, sh.chart, sh.rotation, sh.tableFill) }
            }
            // The slide's own shapes: each keeps its place on the page (for setBuilds) and the click it appears on.
            val builds = Odf.clickBuilds(page)
            for ((k, n) in page.children.withIndex()) {
                val from = out.size
                when (n.name) {
                    "draw:frame", "draw:custom-shape", "draw:rect", "draw:ellipse" -> element(n, w, h, 0f, 0f, out)
                    "draw:g" -> children(n, w, h, 0f, 0f, out)
                    else -> continue
                }
                val b = (n.attr("xml:id") ?: n.attr("draw:id"))?.let { builds[it] }
                for (j in from until out.size) { out[j].key = k; out[j].build = b?.first ?: 0; out[j].effect = b?.second ?: Effects.FADE }
            }
            // Speaker notes: the text frames of presentation:notes (the slide picture on the notes page is not text).
            val notes = page.child("presentation:notes")?.all("draw:frame")?.filter { it.attr("presentation:class") == "notes" }?.flatMap { it.all("text:p") }?.joinToString("\n") { Odf.plain(it) }?.trim().orEmpty()
            val tType = prop(page.attr("draw:style-name"), "drawing-page", "style:drawing-page-properties", "smil:type")
                ?: page.all("anim:transitionFilter").firstOrNull()?.attr("smil:type")
            val transition = when (tType) { null -> Transitions.NONE; "fade" -> Transitions.FADE; "pushWipe" -> Transitions.PUSH; "slideWipe" -> Transitions.COVER
                "ellipseWipe", "irisWipe", "zoom" -> Transitions.ZOOM; "barWipe", "fourBoxWipe", "clockWipe", "waterfallWipe", "snakeWipe", "spiralWipe", "barnDoorWipe", "blindsWipe", "checkerBoardWipe", "randomBarWipe" -> Transitions.WIPE; else -> Transitions.FADE }
            SlideM(out, bg, notes, transition, hidden = prop(page.attr("draw:style-name"), "drawing-page", "style:drawing-page-properties", "presentation:visibility") == "hidden")
        }
        return Deck(slides.ifEmpty { listOf(SlideM(emptyList())) }, w, h)
    }

    private fun children(parent: Node, w: Float, h: Float, dx: Float, dy: Float, out: MutableList<SShape>) {
        for (n in parent.children) when (n.name) {
            "draw:frame", "draw:custom-shape", "draw:rect", "draw:ellipse" -> element(n, w, h, dx, dy, out)
            "draw:g" -> children(n, w, h, dx, dy, out)
        }
    }

    private fun element(n: Node, w: Float, h: Float, dx: Float, dy: Float, out: MutableList<SShape>) {
        val x = ((Odf.pt(n.attr("svg:x")) ?: 0f) + dx) / w; val y = ((Odf.pt(n.attr("svg:y")) ?: 0f) + dy) / h
        val fw = (Odf.pt(n.attr("svg:width")) ?: 0f) / w; val fh = (Odf.pt(n.attr("svg:height")) ?: 0f) / h
        val cls = n.attr("presentation:class")
        // Graphic properties come from the presentation style (placeholders) or the graphic style.
        val (gName, gFamily) = n.attr("presentation:style-name")?.let { it to "presentation" } ?: (n.attr("draw:style-name") to "graphic")
        fun g(attr: String) = prop(gName, gFamily, "style:graphic-properties", attr)
        val fill = when (g("draw:fill")) {
            "solid" -> color(g("draw:fill-color"))
            "gradient" -> gradients[g("draw:fill-gradient-name")]?.let { color(it.attr("draw:start-color")) } ?: color(g("draw:fill-color"))
            null -> if (n.name != "draw:frame") color(g("draw:fill-color")) else null
            else -> null
        }
        val stroke = if (g("draw:stroke") != null && g("draw:stroke") != "none") color(g("svg:stroke-color")) else null
        val anchor = when (g("draw:textarea-vertical-align")) { "middle" -> 1; "bottom" -> 2; else -> 0 }

        if (n.name == "draw:frame") {
            n.child("draw:object")?.attr("xlink:href")?.let { href -> chart(href.removePrefix("./"))?.let { out += SShape(x, y, fw, fh, chart = it); return } }
            n.child("table:table")?.let { t ->
                val trs = t.all("table:table-row").toList()
                val rows = trs.map { r -> r.kids("table:table-cell").map { c -> c.all("text:p").joinToString("\n") { Odf.plain(it) } } }
                // a cell's fill: its own style, else the row's default cell style (LibreOffice keeps it as loext:graphic-properties)
                fun cellFill(st: String?) = (prop(st, "table-cell", "loext:graphic-properties", "draw:fill") ?: prop(st, "table-cell", "style:graphic-properties", "draw:fill"))
                    ?.takeIf { it == "solid" }?.let { color(prop(st, "table-cell", "loext:graphic-properties", "draw:fill-color") ?: prop(st, "table-cell", "style:graphic-properties", "draw:fill-color")) }
                val fills = trs.map { r -> r.kids("table:table-cell").map { c -> cellFill(c.attr("table:style-name") ?: r.attr("table:default-cell-style-name")) } }
                val edge = trs.firstOrNull()?.let { r -> (r.kids("table:table-cell").firstOrNull()?.attr("table:style-name") ?: r.attr("table:default-cell-style-name")) }
                    ?.let { st -> prop(st, "table-cell", "style:paragraph-properties", "fo:border")?.substringAfterLast(' ')?.let(::color) }
                if (rows.isNotEmpty()) out += SShape(x, y, fw, fh, table = rows, line = edge ?: 0xFF333333.toInt(), tableFill = fills.takeIf { f -> f.any { r -> r.any { it != null } } })
                return
            }
            n.child("draw:image")?.attr("xlink:href")?.let { href -> picture(href)?.let { out += SShape(x, y, fw, fh, image = it); return } }
        }
        val geom = when (n.name) {
            "draw:ellipse" -> "ellipse"
            "draw:custom-shape" -> SlideShapes.fromOdf(n.child("draw:enhanced-geometry")?.attr("draw:type"))
            else -> "rect"
        }
        val textRoot = n.child("draw:text-box") ?: n
        val lines = ArrayList<SLine>()
        val counters = IntArray(10)
        paragraphs(textRoot, 0, false, null) { p, level, inList, listStyle ->
            // a numbered level counts its paragraphs; deeper levels start again
            val num = if (inList) listStyles[listStyle]?.kids("text:list-level-style-number")?.firstOrNull { it.attr("text:level") == "${level + 1}" } else null
            val prefix = if (num != null) { counters[level]++; counters.fill(0, level + 1); Odf.listNumber(num, counters[level]) + " " } else { counters.fill(0, level); "" }
            for (seg in segments(p)) {
            val text = seg.text.trimEnd()
            if (text.isBlank()) continue
            val span = seg.span
            val pStyle = p.attr("text:style-name")
            fun t(attr: String) = prop(span, "text", "style:text-properties", attr) ?: prop(pStyle, "paragraph", "style:text-properties", attr)
                ?: prop(n.attr("draw:text-style-name"), "paragraph", "style:text-properties", attr) ?: prop(gName, gFamily, "style:text-properties", attr)
            val size = Odf.pt(t("fo:font-size")) ?: when (cls) { "title" -> 44f; "subtitle" -> 32f; "outline" -> 28f; else -> 18f }
            val align = (prop(pStyle, "paragraph", "style:paragraph-properties", "fo:text-align") ?: prop(gName, gFamily, "style:paragraph-properties", "fo:text-align"))
            val lh = (prop(pStyle, "paragraph", "style:paragraph-properties", "fo:line-height") ?: prop(gName, gFamily, "style:paragraph-properties", "fo:line-height"))
                ?.takeIf { it.endsWith("%") }?.removeSuffix("%")?.toFloatOrNull()?.div(100f) ?: 1f
            lines += SLine(prefix + text, size, t("fo:font-weight").let { it == "bold" || (it?.toIntOrNull() ?: 0) >= 600 }, inList && cls != "title" && prefix.isEmpty(), color(t("fo:color")), ref = seg.ref,
                italic = t("fo:font-style") == "italic", align = when (align) { "center" -> 1; "end", "right" -> 2; "start", "left", "justify" -> 0; else -> -1 },
                level = level, bulletChar = if (level == 0) "•" else "–", underline = t("style:text-underline-style").let { it != null && it != "none" },
                prefix = prefix, font = (t("fo:font-family") ?: t("style:font-name"))?.trim('\'', '"'), spacing = lh.coerceIn(0.5f, 3f))
        } }
        if (lines.isEmpty() && fill == null && stroke == null) return
        out += SShape(x, y, fw, fh, lines, fill, geom = geom, anchor = anchor, line = stroke)
    }

    /** One line of a paragraph: its text, the style of its first span, and the node that editing it rewrites (null: not editable). */
    private class Seg(val text: String, val span: String?, val ref: Node?)

    /**
     * A paragraph as lines. Without a line break it is one line (styled by its first span, edited as a whole). A text:line-break
     * starts a new line with its own span style (a title with a smaller italic subtitle after the break); such a line is
     * editable when it is exactly one span, so editing it leaves the break and the other lines alone.
     */
    private fun segments(p: Node): List<Seg> {
        if (p.all("text:line-break").none()) return listOf(Seg(Odf.plain(p), p.all("text:span").firstOrNull()?.attr("text:style-name"), p))
        class Piece(val text: String, val span: Node?)
        val groups = ArrayList<MutableList<Piece>>().apply { add(ArrayList()) }
        fun walk(n: Node, span: Node?) {
            for (c in n.children) when (c.name) {
                "text:line-break" -> groups.add(ArrayList())
                "text:span" -> walk(c, c)
                "#text", "text:s", "text:tab" -> groups.last() += Piece(Odf.plain(Node("text:p", emptyMap()).also { it.children.add(c) }), span)
                "text:note", "office:annotation" -> {}
                else -> walk(c, span)
            }
        }
        walk(p, null)
        return groups.map { g ->
            val spans = g.map { it.span }.distinct()
            val only = spans.singleOrNull()
            // editable only when this line is the whole of one span (no break inside it)
            val ref = only?.takeIf { sp -> sp.all("text:line-break").none() && sp.all("text:page-number").none() && sp.all("text:date").none() && groups.count { gg -> gg.any { it.span === sp } } == 1 }
            Seg(g.joinToString("") { it.text }, g.firstOrNull { it.text.isNotBlank() }?.span?.attr("text:style-name"), ref)
        }
    }

    /** Paragraphs in document order with their list nesting level and list style (the outermost list's, unless a nested one names its own). */
    private fun paragraphs(n: Node, level: Int, inList: Boolean, listStyle: String?, f: (Node, Int, Boolean, String?) -> Unit) {
        for (c in n.children) when (c.name) {
            "text:p", "text:h" -> f(c, level, inList, listStyle)
            "text:list" -> { val st = c.attr("text:style-name") ?: listStyle
                c.children.forEach { item -> when (item.name) {
                    "text:list-item" -> paragraphs(item, if (inList) level + 1 else 0, true, st, f)
                    "text:list-header" -> paragraphs(item, if (inList) level + 1 else 0, false, st, f)   // a list's unnumbered heading line
                } } }
            "text:list-item", "text:section" -> paragraphs(c, level, inList, listStyle, f)
        }
    }

    /** An embedded chart object: its kind from chart:class, values from the chart's own data table (first row = series names). */
    private fun chart(dir: String): SChart? {
        val root = z["$dir/content.xml"]?.let { runCatching { parseXml(it, mixed = true) }.getOrNull() } ?: return null
        val c = root.all("chart:chart").firstOrNull() ?: return null
        val kind = when (c.attr("chart:class")) { "chart:line", "chart:area" -> 2; "chart:circle", "chart:ring" -> 3
            else -> if (root.all("chart:plot-area").firstOrNull()?.let { pa -> style(pa.attr("chart:style-name"), "chart")?.child("style:chart-properties")?.attr("chart:vertical") } == "true") 1 else 0 }
        val rows = root.all("table:table-row").map { r -> r.kids("table:table-cell").map { cell -> cell.all("text:p").joinToString("") { Odf.plain(it) } to cell.attr("office:value") } }.toList()
        if (rows.size < 2) return null
        val names = rows[0].drop(1).map { it.first }
        val cats = rows.drop(1).map { it.first().first }
        val series = names.mapIndexed { i, name -> name to rows.drop(1).map { it.getOrNull(i + 1)?.let { v -> v.second?.toDoubleOrNull() ?: v.first.toDoubleOrNull() } ?: 0.0 } }
        val title = root.all("chart:title").firstOrNull()?.all("text:p")?.joinToString(" ") { Odf.plain(it) } ?: ""
        return SChart(kind, cats, series, title)
    }
}
