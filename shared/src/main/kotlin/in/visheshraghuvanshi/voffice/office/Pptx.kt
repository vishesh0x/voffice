package `in`.visheshraghuvanshi.voffice.office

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
            val italic: Boolean = false, val align: Int = -1, val level: Int = 0, val bulletChar: String = "•", val underline: Boolean = false,
            /** A list number drawn before the text ("1. "): part of [text] for drawing, not of the words that editing changes. */
            val prefix: String = "",
            /** The font family named in the file (null: the theme's), and the line spacing as a multiple of single. */
            val font: String? = null, val spacing: Float = 1f) {
    /** The words themselves, without a list number. */
    val words: String get() = text.removePrefix(prefix)
    val numbered: Boolean get() = prefix.isNotEmpty()
}
/** A chart drawn from the values cached in the file. [kind]: 0 column, 1 bar (horizontal), 2 line, 3 pie. */
class SChart(val kind: Int, val categories: List<String>, val series: List<Pair<String, List<Double>>>, val title: String = "")
/**
 * A shape on a slide, in fractions of the slide. [anchor]: -1 top (middle when [center]), 0 top, 1 middle, 2 bottom.
 * [line] is an outline colour, [table] a grid of cell texts, [chart] a chart.
 */
class SShape(val x: Float, val y: Float, val w: Float, val h: Float, val lines: List<SLine> = emptyList(),
             val fill: Int? = null, val image: Picture? = null, val center: Boolean = false, val geom: String = "rect",
             val anchor: Int = -1, val line: Int? = null, val table: List<List<String>>? = null, val chart: SChart? = null, val rotation: Float = 0f,
             /** Each table cell's own fill, when the file gives one. */
             val tableFill: List<List<Int?>>? = null) {
    /** Which shape of the slide this is, for [DeckDoc.setBuilds] (null: master / layout artwork, which cannot be animated). */
    var key: Int? = null
    /** The click on which it appears when presenting; 0 = shown from the start. */
    var build: Int = 0
    /** How it comes in on its click ([Effects]). */
    var effect: Int = Effects.FADE
}

/** Entrance effects for shapes that appear on click, written as PowerPoint's and Impress's own presets so both play them. */
object Effects {
    const val FADE = 0; const val APPEAR = 1; const val FLY_IN = 2; const val ZOOM = 3; const val WIPE = 4
    val ALL = listOf(APPEAR, FADE, FLY_IN, ZOOM, WIPE)
    /** PowerPoint presetID -> effect (Fly In 2, Appear 1, Fade 10, Wipe 22, Zoom 53 / 23 / 21). */
    fun fromPptx(id: Int?): Int = when (id) { 1 -> APPEAR; 2, 42, 47 -> FLY_IN; 21, 23, 53 -> ZOOM; 22 -> WIPE; else -> FADE }
    fun fromOdf(id: String?): Int = when (id?.removePrefix("ooo-entrance-")) {
        "appear" -> APPEAR; "fly-in", "fly-in-slow", "ascend", "rise-up" -> FLY_IN; "zoom", "grow-and-turn", "fade-in-and-zoom" -> ZOOM
        "wipe", "venetian-blinds" -> WIPE; else -> FADE }
}
/** A picture or shape added in this app (named "Voffice …" in the file; "Documents …" from earlier versions is recognised too) that can be moved, resized and recoloured. Sizes are fractions of the slide. */
class SObject(val id: Int, val kind: String, val x: Float, val y: Float, val w: Float, val h: Float, val color: Int?, val aspect: Float,
              /** Outline colour (null: none or the theme's), rotation in degrees clockwise, and whether it came from the file (not added here). */
              val outline: Int? = null, val rotation: Float = 0f, val fromFile: Boolean = false, val label: String = "")
/** A slide as drawn, with its speaker notes (plain text, one paragraph per line) and the [transition] into it ([Transitions]). */
class SlideM(val shapes: List<SShape>, val bg: Int? = null, val notes: String = "", val transition: Int = 0,
             /** Left out of the slide show (still edited and exported). */
             val hidden: Boolean = false,
             /** Only the shapes, no background (an overlay that animates in over the slide). */
             val layer: Boolean = false) {
    /** Number of clicks that reveal shapes ([SShape.build]) before the next slide. */
    val clicks: Int get() = shapes.maxOfOrNull { it.build } ?: 0
    private val steps = HashMap<Int, SlideM>()
    /** The slide as shown after [step] clicks: shapes that appear later are left out (the same object each time, so it can be cached). */
    fun atStep(step: Int): SlideM = if (step >= clicks) this else synchronized(steps) {
        steps.getOrPut(step) { SlideM(shapes.filter { it.build <= step }, bg, notes, transition, hidden) }
    }
    private val layers = HashMap<Int, SlideM>()
    /** Just the shapes that come in on click [step], without the background (cached like [atStep]). */
    fun layerAt(step: Int): SlideM = synchronized(layers) { layers.getOrPut(step) { SlideM(shapes.filter { it.build == step }, bg, notes, transition, hidden, layer = true) } }
    /** The effect click [step] plays (the first of its shapes'). */
    fun effectAt(step: Int): Int = shapes.firstOrNull { it.build == step }?.effect ?: Effects.FADE
}

/** Slide transitions: 0 none, 1 fade, 2 push, 3 wipe, 4 cover, 5 zoom. */
object Transitions { const val NONE = 0; const val FADE = 1; const val PUSH = 2; const val WIPE = 3; const val COVER = 4; const val ZOOM = 5; val ALL = 0..5 }

/** A change to a line of slide text: each non-null field is set (align: 0 left, 1 centre, 2 right). */
data class LineFmt(val bold: Boolean? = null, val italic: Boolean? = null, val underline: Boolean? = null, val sizePt: Float? = null,
                   val color: Int? = null, val align: Int? = null,
                   /** Font family; list: [Lists]; indent level 0..4; line spacing as a multiple (1, 1.15, 1.5, 2). */
                   val font: String? = null, val list: Int? = null, val level: Int? = null, val spacing: Float? = null)
/** Kinds of list a line can be in. */
object Lists { const val NONE = 0; const val BULLET = 1; const val NUMBER = 2 }
/** Fonts offered for slide text: present on Android (or mapped to one there) and in office suites. */
val SlideFonts = listOf("Arial", "Calibri", "Georgia", "Times New Roman", "Verdana", "Courier New")

/** Slide layouts for a new slide: title, title and content, section header, title only, blank. */
object SlideLayouts { const val TITLE = 0; const val CONTENT = 1; const val SECTION = 2; const val TITLE_ONLY = 3; const val BLANK = 4; val ALL = 0..4
    /** The text boxes of a layout as (x, y, w, h, size pt, bold, centred, bullet, which text: 0 title, 1 subtitle, 2 body). */
    internal fun boxes(layout: Int): List<Box> = when (layout) {
        TITLE -> listOf(Box(0.08f, 0.30f, 0.84f, 0.2f, 44f, true, true, false, 0), Box(0.15f, 0.54f, 0.7f, 0.12f, 24f, false, true, false, 1))
        CONTENT -> listOf(Box(0.06f, 0.06f, 0.88f, 0.16f, 36f, true, false, false, 0), Box(0.06f, 0.26f, 0.88f, 0.64f, 24f, false, false, true, 2))
        SECTION -> listOf(Box(0.08f, 0.38f, 0.84f, 0.18f, 40f, true, false, false, 0), Box(0.08f, 0.57f, 0.84f, 0.1f, 20f, false, false, false, 1))
        TITLE_ONLY -> listOf(Box(0.06f, 0.06f, 0.88f, 0.16f, 36f, true, false, false, 0))
        else -> emptyList()
    }
    internal class Box(val x: Float, val y: Float, val w: Float, val h: Float, val size: Float, val bold: Boolean, val center: Boolean, val bullet: Boolean, val which: Int)
}
class Deck(val slides: List<SlideM>, val wPt: Float = 960f, val hPt: Float = 540f)

/** The preset shapes that can be added to a slide: DrawingML preset names, with their ODF draw:type. */
object SlideShapes {
    private val odf = linkedMapOf("rect" to "rectangle", "roundRect" to "round-rectangle", "ellipse" to "ellipse", "triangle" to "isosceles-triangle",
        "diamond" to "diamond", "pentagon" to "pentagon", "hexagon" to "hexagon", "octagon" to "octagon", "parallelogram" to "parallelogram",
        "rightArrow" to "right-arrow", "leftArrow" to "left-arrow", "upArrow" to "up-arrow", "downArrow" to "down-arrow", "chevron" to "chevron",
        "star5" to "star5", "heart" to "heart", "plus" to "cross", "wedgeRectCallout" to "rectangular-callout")
    /** Every kind, in menu order. */
    val ALL: List<String> = odf.keys.toList()
    fun odfType(kind: String) = odf[kind] ?: "rectangle"
    /** The kind for an ODF draw:type (LibreOffice also writes "ooxml-" names for shapes from PowerPoint). */
    fun fromOdf(type: String?): String { val t = type?.removePrefix("ooxml-") ?: return "rect"; return if (t in odf) t else odf.entries.firstOrNull { it.value == t }?.key ?: "rect" }
}

/** Editable outline slide used by the deck builder. */
class BSlide(title: String = "", body: String = "", notes: String = "") {
    var title by mutableStateOf(title)
    var body by mutableStateOf(body)
    /** Speaker notes, shown in the presenter view and saved as the slide's notes page. */
    var notes by mutableStateOf(notes)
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
    SlideM(shapes, t.bg, s.notes)
})

object Pptx {
    private const val NS = "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\""
    private const val HDR = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private const val EMU = 12700f

    fun read(input: InputStream): Deck = PptxDoc(readZip(input)).deck()

    internal fun parseSlide(root: Node, rels: Map<String, String>, z: Map<String, ByteArray>, wE: Float, hE: Float, imgs: MutableMap<String, Picture?>): SlideM {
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
                        val bm = imgs.getOrPut(target) { z[target]?.let { Picture.of(it) } }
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
    private fun hex(c: Int) = "%06X".format(c and 0xFFFFFF)
    private fun rels(vararg r: Triple<String, String, String>) = HDR + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        r.joinToString("") { "<Relationship Id=\"${it.first}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/${it.second}\" Target=\"${it.third}\"/>" } + "</Relationships>"

    /** One shape of [Pptx.write] as DrawingML: a picture (its bytes stored through [media], which returns the relationship id) or a
     *  preset shape with fill, outline, rotation and fully formatted paragraphs. [id] is its cNvPr id, which is also its [SShape.key]. */
    private fun shapeXml(sh: SShape, id: Int, cx: Long, cy: Long, media: (Picture) -> String): String {
        val sb = StringBuilder()
        val inv = sh.geom == "lineInv"
        val rot = if (sh.rotation != 0f) " rot=\"${(sh.rotation * 60000).toLong()}\"" else ""
        val xfrm = "<a:xfrm$rot${if (inv) " flipV=\"1\"" else ""}><a:off x=\"${(sh.x * cx).toLong()}\" y=\"${(sh.y * cy).toLong()}\"/><a:ext cx=\"${(sh.w * cx).toLong().coerceAtLeast(0)}\" cy=\"${(sh.h * cy).toLong().coerceAtLeast(0)}\"/></a:xfrm>"
        val img = sh.image
        if (img != null) {
            val rid = media(img)
            sb.append("<p:pic><p:nvPicPr><p:cNvPr id=\"$id\" name=\"Picture ${id - 1}\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>")
            sb.append("<p:blipFill><a:blip r:embed=\"$rid\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr>$xfrm<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic>")
            return sb.toString()
        }
        val prst = when (sh.geom) { "line", "lineInv" -> "line"; else -> sh.geom }
        sb.append("<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Shape ${id - 1}\"/><p:cNvSpPr${if (sh.lines.isNotEmpty() && sh.fill == null && sh.line == null) " txBox=\"1\"" else ""}/><p:nvPr/></p:nvSpPr><p:spPr>$xfrm<a:prstGeom prst=\"$prst\"><a:avLst/></a:prstGeom>")
        sb.append(if (sh.fill != null) "<a:solidFill><a:srgbClr val=\"${hex(sh.fill)}\"/></a:solidFill>" else "<a:noFill/>")
        sb.append(if (sh.line != null) "<a:ln w=\"12700\"><a:solidFill><a:srgbClr val=\"${hex(sh.line)}\"/></a:solidFill></a:ln>" else "<a:ln><a:noFill/></a:ln>")
        val anchor = when (if (sh.anchor >= 0) sh.anchor else if (sh.center) 1 else 0) { 1 -> "ctr"; 2 -> "b"; else -> "t" }
        sb.append("</p:spPr><p:txBody><a:bodyPr wrap=\"square\" anchor=\"$anchor\"><a:normAutofit/></a:bodyPr><a:lstStyle/>")
        if (sh.lines.isEmpty()) sb.append("<a:p><a:endParaRPr lang=\"en-US\"/></a:p>")
        for (l in sh.lines) {
            val algn = when (if (l.align >= 0) l.align else if (sh.center) 1 else -1) { 0 -> " algn=\"l\""; 1 -> " algn=\"ctr\""; 2 -> " algn=\"r\""; else -> "" }
            val lvl = if (l.level > 0) " lvl=\"${l.level}\"" else ""
            val marL = if (l.bullet || l.numbered) " marL=\"${285750 + 457200 * l.level}\" indent=\"-285750\"" else if (l.level > 0) " marL=\"${457200 * l.level}\" indent=\"0\"" else ""
            sb.append("<a:p><a:pPr$marL$lvl$algn>")
            if (l.spacing != 1f) sb.append("<a:lnSpc><a:spcPct val=\"${(l.spacing * 100000).toInt()}\"/></a:lnSpc>")
            sb.append(when { l.numbered -> "<a:buFont typeface=\"+mj-lt\"/><a:buAutoNum type=\"arabicPeriod\"/>"; l.bullet -> "<a:buChar char=\"${esc(l.bulletChar)}\"/>"; else -> "<a:buNone/>" })
            sb.append("</a:pPr>")
            if (l.words.isEmpty()) { sb.append("<a:endParaRPr lang=\"en-US\" sz=\"${(l.sizePt * 100).toInt()}\"/></a:p>"); continue }
            sb.append("<a:r><a:rPr lang=\"en-US\" sz=\"${(l.sizePt * 100).toInt()}\"${if (l.bold) " b=\"1\"" else ""}${if (l.italic) " i=\"1\"" else ""}${if (l.underline) " u=\"sng\"" else ""} dirty=\"0\">")
            l.color?.let { sb.append("<a:solidFill><a:srgbClr val=\"${hex(it)}\"/></a:solidFill>") }
            l.font?.let { sb.append("<a:latin typeface=\"${esc(it)}\"/><a:cs typeface=\"${esc(it)}\"/>") }
            sb.append("</a:rPr><a:t>${esc(l.words)}</a:t></a:r></a:p>")
        }
        sb.append("</p:txBody></p:sp>")
        return sb.toString()
    }

    fun write(deck: Deck, out: OutputStream) {
        val cx = (deck.wPt * EMU).toLong(); val cy = (deck.hPt * EMU).toLong()
        ZipOutputStream(out).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            val n = deck.slides.size
            val noted = deck.slides.indices.filter { deck.slides[it].notes.isNotBlank() }
            put("[Content_Types].xml", HDR + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/><Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/><Default Extension=\"gif\" ContentType=\"image/gif\"/><Default Extension=\"bmp\" ContentType=\"image/bmp\"/><Default Extension=\"webp\" ContentType=\"image/webp\"/><Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/><Override PartName=\"/ppt/slideMasters/slideMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml\"/><Override PartName=\"/ppt/slideLayouts/slideLayout1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml\"/><Override PartName=\"/ppt/theme/theme1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>" +
                (1..n).joinToString("") { "<Override PartName=\"/ppt/slides/slide$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>" } +
                (if (noted.isEmpty()) "" else "<Override PartName=\"/ppt/notesMasters/notesMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.notesMaster+xml\"/><Override PartName=\"/ppt/theme/theme2.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>" +
                    noted.joinToString("") { "<Override PartName=\"/ppt/notesSlides/notesSlide${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.notesSlide+xml\"/>" }) + "</Types>")
            put("_rels/.rels", rels(Triple("rId1", "officeDocument", "ppt/presentation.xml")))
            put("ppt/presentation.xml", HDR + "<p:presentation $NS><p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst>" +
                (if (noted.isEmpty()) "" else "<p:notesMasterIdLst><p:notesMasterId r:id=\"rId${n + 2}\"/></p:notesMasterIdLst>") + "<p:sldIdLst>" +
                (1..n).joinToString("") { "<p:sldId id=\"${255 + it}\" r:id=\"rId${it + 1}\"/>" } + "</p:sldIdLst><p:sldSz cx=\"$cx\" cy=\"$cy\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>")
            put("ppt/_rels/presentation.xml.rels", rels(Triple("rId1", "slideMaster", "slideMasters/slideMaster1.xml"), *(1..n).map { Triple("rId${it + 1}", "slide", "slides/slide$it.xml") }.toTypedArray(),
                *(if (noted.isEmpty()) emptyArray() else arrayOf(Triple("rId${n + 2}", "notesMaster", "notesMasters/notesMaster1.xml")))))
            val empty = "<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>"
            put("ppt/slideMasters/slideMaster1.xml", HDR + "<p:sldMaster $NS>$empty<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/><p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst></p:sldMaster>")
            put("ppt/slideMasters/_rels/slideMaster1.xml.rels", rels(Triple("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml"), Triple("rId2", "theme", "../theme/theme1.xml")))
            put("ppt/slideLayouts/slideLayout1.xml", HDR + "<p:sldLayout $NS type=\"blank\" preserve=\"1\">${empty.replace("<p:cSld>", "<p:cSld name=\"Blank\">")}<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>")
            put("ppt/slideLayouts/_rels/slideLayout1.xml.rels", rels(Triple("rId1", "slideMaster", "../slideMasters/slideMaster1.xml")))
            val fill = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"
            val ln = "<a:ln w=\"6350\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln>"
            put("ppt/theme/theme1.xml", HDR + "<a:theme xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" name=\"Voffice\"><a:themeElements><a:clrScheme name=\"Voffice\"><a:dk1><a:srgbClr val=\"181816\"/></a:dk1><a:lt1><a:srgbClr val=\"FFFFFF\"/></a:lt1><a:dk2><a:srgbClr val=\"3A372F\"/></a:dk2><a:lt2><a:srgbClr val=\"FFF3E7\"/></a:lt2><a:accent1><a:srgbClr val=\"FDE99B\"/></a:accent1><a:accent2><a:srgbClr val=\"9BD8A9\"/></a:accent2><a:accent3><a:srgbClr val=\"B8CAF5\"/></a:accent3><a:accent4><a:srgbClr val=\"EDFE5E\"/></a:accent4><a:accent5><a:srgbClr val=\"3D5FA8\"/></a:accent5><a:accent6><a:srgbClr val=\"2F5D3D\"/></a:accent6><a:hlink><a:srgbClr val=\"3D5FA8\"/></a:hlink><a:folHlink><a:srgbClr val=\"666666\"/></a:folHlink></a:clrScheme><a:fontScheme name=\"Voffice\"><a:majorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont><a:minorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme><a:fmtScheme name=\"Voffice\"><a:fillStyleLst>$fill$fill$fill</a:fillStyleLst><a:lnStyleLst>$ln$ln$ln</a:lnStyleLst><a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst><a:bgFillStyleLst>$fill$fill$fill</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>")
            if (noted.isNotEmpty()) {
                // Notes pages need a notes master (with a theme of its own, as PowerPoint writes it).
                put("ppt/theme/theme2.xml", HDR + "<a:theme xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" name=\"Voffice\"><a:themeElements><a:clrScheme name=\"Voffice\"><a:dk1><a:srgbClr val=\"181816\"/></a:dk1><a:lt1><a:srgbClr val=\"FFFFFF\"/></a:lt1><a:dk2><a:srgbClr val=\"3A372F\"/></a:dk2><a:lt2><a:srgbClr val=\"FFF3E7\"/></a:lt2><a:accent1><a:srgbClr val=\"FDE99B\"/></a:accent1><a:accent2><a:srgbClr val=\"9BD8A9\"/></a:accent2><a:accent3><a:srgbClr val=\"B8CAF5\"/></a:accent3><a:accent4><a:srgbClr val=\"EDFE5E\"/></a:accent4><a:accent5><a:srgbClr val=\"3D5FA8\"/></a:accent5><a:accent6><a:srgbClr val=\"2F5D3D\"/></a:accent6><a:hlink><a:srgbClr val=\"3D5FA8\"/></a:hlink><a:folHlink><a:srgbClr val=\"666666\"/></a:folHlink></a:clrScheme><a:fontScheme name=\"Voffice\"><a:majorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont><a:minorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme><a:fmtScheme name=\"Voffice\"><a:fillStyleLst>$fill$fill$fill</a:fillStyleLst><a:lnStyleLst>$ln$ln$ln</a:lnStyleLst><a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst><a:bgFillStyleLst>$fill$fill$fill</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>")
                put("ppt/notesMasters/notesMaster1.xml", HDR + "<p:notesMaster $NS>$empty<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/></p:notesMaster>")
                put("ppt/notesMasters/_rels/notesMaster1.xml.rels", rels(Triple("rId1", "theme", "../theme/theme2.xml")))
            }
            deck.slides.forEachIndexed { si, s ->
                val sb = StringBuilder(HDR + "<p:sld $NS${if (s.hidden) " show=\"0\"" else ""}><p:cSld>")
                s.bg?.let { sb.append("<p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"${hex(it)}\"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>") }
                sb.append("<p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>")
                val pics = ArrayList<Pair<String, String>>()   // rel id -> media path
                s.shapes.forEachIndexed { i, sh -> sb.append(shapeXml(sh, i + 2, cx, cy) { pic ->
                    val ext = when (Picture.typeOf(pic.bytes)) { "jpeg" -> "jpeg"; "gif" -> "gif"; "bmp" -> "bmp"; "webp" -> "webp"; else -> "png" }
                    val path = "ppt/media/s${si + 1}i${pics.size + 1}.$ext"
                    z.putNextEntry(ZipEntry(path)); z.write(pic.bytes); z.closeEntry()
                    "rIdP${pics.size + 1}".also { pics += it to path }
                }) }
                sb.append("</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>")
                put("ppt/slides/slide${si + 1}.xml", sb.toString())
                if (s.notes.isNotBlank()) {
                    val paras = s.notes.lines().joinToString("") { l -> if (l.isEmpty()) "<a:p><a:endParaRPr lang=\"en-US\"/></a:p>" else "<a:p><a:r><a:rPr lang=\"en-US\" dirty=\"0\"/><a:t>${esc(l)}</a:t></a:r></a:p>" }
                    put("ppt/notesSlides/notesSlide${si + 1}.xml", HDR + "<p:notes $NS><p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>" +
                        "<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Notes Placeholder 1\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"body\" idx=\"1\"/></p:nvPr></p:nvSpPr><p:spPr/>" +
                        "<p:txBody><a:bodyPr/><a:lstStyle/>$paras</p:txBody></p:sp></p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:notes>")
                    put("ppt/notesSlides/_rels/notesSlide${si + 1}.xml.rels", rels(Triple("rId1", "notesMaster", "../notesMasters/notesMaster1.xml"), Triple("rId2", "slide", "../slides/slide${si + 1}.xml")))
                }
                val picRels = pics.map { Triple(it.first, "image", "../media/" + it.second.substringAfterLast('/')) }.toTypedArray()
                put("ppt/slides/_rels/slide${si + 1}.xml.rels", rels(Triple("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml"), *picRels,
                    *(if (s.notes.isNotBlank()) arrayOf(Triple("rId2", "notesSlide", "../notesSlides/notesSlide${si + 1}.xml")) else emptyArray())))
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

    // Slide editing (formats edited in place)
    /** Adds a slide after [after] with the text boxes of [layout] ([SlideLayouts]) holding [texts] (title, subtitle, body). */
    fun addSlide(after: Int, layout: Int, texts: List<String>): Boolean = false
    /** Adds a text box holding [text] in the middle of the slide. */
    fun addTextBox(slide: Int, text: String): Boolean = false
    /** Formats a whole line (paragraph) of slide text. */
    fun formatLine(line: SLine, f: LineFmt) {}
    /** Sets the slide's own background colour (null: the master's). */
    fun setBackground(slide: Int, color: Int?) {}
    /** Replaces the slide's speaker notes. */
    fun setNotes(slide: Int, text: String) {}
    /** Moves an added object one step up (in front) or down (behind) in the drawing order. */
    fun reorderObject(slide: Int, id: Int, forward: Boolean) {}
    /** Every shape of the slide can be selected and changed, not only those added here. */
    val editsAllObjects: Boolean get() = false
    /** A copy of the object, a little lower and to the right; returns its id. */
    fun duplicateObject(slide: Int, id: Int): Int? = null
    /** Fill of a shape: a colour, or none (null). */
    fun setFill(slide: Int, id: Int, color: Int?) {}
    /** Outline of a shape: a colour and width in points, or none (null). */
    fun setOutline(slide: Int, id: Int, color: Int?, widthPt: Float = 1.5f) {}
    val supportsRotation: Boolean get() = false
    /** Rotation in degrees, clockwise. */
    fun setRotation(slide: Int, id: Int, degrees: Float) {}
    /** Sets the transition into the slide ([Transitions]). */
    fun setTransition(slide: Int, kind: Int) {}
    /** Formats whose shapes can be set to appear on click. */
    val supportsBuilds: Boolean get() = false
    /** Makes the shapes with these [SShape.key]s appear one per click, in this order, each with its entry of [effects] ([Effects];
     *  fade when missing); every other shape is shown from the start. An empty list removes the slide's animations. */
    fun setBuilds(slide: Int, keys: List<Int>, effects: List<Int> = emptyList()) {}
    /** Hides the slide from the slide show, or shows it again. */
    fun setHidden(slide: Int, hidden: Boolean) {}
    /** Whether the slides carry the number boxes [setSlideNumbers] adds. */
    val hasSlideNumbers: Boolean get() = false
    /** Puts a slide number in the bottom right corner of every slide (a field, so office suites keep it right), or takes them off. */
    fun setSlideNumbers(on: Boolean) {}
    /** Formats where tables can be added and their cells edited. */
    val supportsTables: Boolean get() = false
    /** A new [rows] x [cols] table with a header row; returns its object id. */
    fun addTable(slide: Int, rows: Int, cols: Int): Int? = null
    /** The cell texts of table [id] (lines inside a cell joined by "\n"), or null when it is no table. */
    fun tableCells(slide: Int, id: Int): List<List<String>>? = null
    /** Makes table [id] exactly [cells]: texts change in place, keeping each cell's look; added rows and columns copy the last
     *  ones. Tables with merged cells keep their size (only texts change). Returns false when nothing could be done. */
    fun setTable(slide: Int, id: Int, cells: List<List<String>>): Boolean = false

    /** How often [find] appears in the slides' editable text (case ignored). */
    fun countMatches(find: String): Int = if (find.isEmpty()) 0 else Regex(Regex.escape(find), RegexOption.IGNORE_CASE).let { r ->
        deck().slides.sumOf { s -> s.shapes.sumOf { sh -> sh.lines.filter { it.ref != null }.sumOf { r.findAll(it.words).count() } } } }
    /** Replaces every [find] (case ignored) in the slides' editable text; returns how many were replaced. */
    fun replaceAll(find: String, replacement: String): Int {
        if (find.isEmpty()) return 0
        val r = Regex(Regex.escape(find), RegexOption.IGNORE_CASE); var n = 0
        deck().slides.forEach { s -> s.shapes.forEach { sh -> sh.lines.filter { it.ref != null }.forEach { l ->
            val c = r.findAll(l.words).count()
            if (c > 0) { n += c; setText(l, r.replace(l.words, Regex.escapeReplacement(replacement))) }
        } } }
        return n
    }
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
    private val imgs = HashMap<String, Picture?>()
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
        val m = runCatching { reader.slide(s.key, s.root) }.getOrElse { Pptx.parseSlide(s.root, relsOf(s.key), entries, wE, hE, imgs) }
        SlideM(m.shapes, m.bg, notesOf(s.key), transitionOf(s.root), hidden = s.root.attr("show") == "0")
    }, wPt, hPt)

    /** The slide's transition (PowerPoint 2010+ writes it inside mc:AlternateContent; any p:transition found is read). */
    private fun transitionOf(root: Node): Int {
        val t = root.all("p:transition").firstOrNull() ?: return Transitions.NONE
        val k = t.children.firstOrNull()?.name ?: return Transitions.FADE
        return when (k.substringAfter(':')) {
            "fade", "dissolve" -> Transitions.FADE; "push", "pull" -> Transitions.PUSH; "wipe", "split", "strips", "blinds", "checker", "randomBar" -> Transitions.WIPE
            "cover" -> Transitions.COVER; "zoom", "newsflash", "circle" -> Transitions.ZOOM; else -> Transitions.FADE
        }
    }

    /** Text of the slide's notes page: the body placeholder, one line per paragraph ("" when the slide has no notes). */
    private fun notesOf(key: String): String = runCatching {
        val rel = entries[key.substringBeforeLast('/') + "/_rels/" + key.substringAfterLast('/') + ".rels"]?.let { parseXml(it) } ?: return ""
        val target = rel.kids("Relationship").firstOrNull { (it.attr("Type") ?: "").endsWith("/notesSlide") }?.attr("Target") ?: return ""
        val path = if (target.startsWith("/")) target.drop(1) else java.io.File(key.substringBeforeLast('/'), target).normalize().path.replace('\\', '/')
        val root = parseXml(entries[path] ?: return "")
        val body = root.all("p:sp").firstOrNull { sp -> sp.all("p:ph").any { it.attr("type") == "body" } } ?: return ""
        body.all("a:p").joinToString("\n") { p -> p.all("a:t").joinToString("") { it.text } }.trim()
    }.getOrDefault("")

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
    private fun isMine(n: Node) = (n.name == "p:sp" || n.name == "p:pic") && n.all("p:cNvPr").firstOrNull()?.attr("name")?.let { it.startsWith("Voffice ") || it.startsWith("VOffice ") || it.startsWith("Documents ") } == true

    private fun xfrmXml(x: Long, y: Long, cx: Long, cy: Long) = "<a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>"

    private val editableNames = setOf("p:sp", "p:pic", "p:graphicFrame", "p:grpSp", "p:cxnSp")
    private fun editable(n: Node) = n.name in editableNames
    private fun nodeOf(s: Src, id: Int) = treeOf(s)?.children?.firstOrNull { editable(it) && idOf(it) == id }
    /** The element holding a shape's position: p:xfrm of a frame, the group's or the shape's a:xfrm. */
    private fun propsOf(n: Node): Node? = when (n.name) { "p:graphicFrame" -> n; "p:grpSp" -> n.child("p:grpSpPr"); else -> n.child("p:spPr") }
    private fun xfrmOf(n: Node): Node? = if (n.name == "p:graphicFrame") n.child("p:xfrm") else propsOf(n)?.child("a:xfrm")
    private fun rgbOf(n: Node?) = n?.child("a:srgbClr")?.attr("val")?.let { runCatching { (0xFF000000 or it.toLong(16)).toInt() }.getOrNull() }
    override val editsAllObjects get() = true
    override val supportsRotation get() = true

    override fun objects(slide: Int): List<SObject> {
        val s = slides.getOrNull(slide) ?: return emptyList(); val tree = treeOf(s) ?: return emptyList()
        val drawn by lazy { runCatching { reader.slide(s.key, s.root).shapes }.getOrDefault(emptyList()) }
        return tree.children.filter { editable(it) }.mapNotNull { n ->
            val id = idOf(n) ?: return@mapNotNull null
            val xf = xfrmOf(n); val off = xf?.child("a:off"); val ext = xf?.child("a:ext")
            // A placeholder without its own position sits where its layout puts it: use the box it is drawn in.
            val box: FloatArray = ext?.attr("cx")?.toFloatOrNull()?.let { cx -> val cy = ext.attr("cy")?.toFloatOrNull() ?: 0f
                floatArrayOf((off?.attr("x")?.toFloatOrNull() ?: 0f) / wE, (off?.attr("y")?.toFloatOrNull() ?: 0f) / hE, cx / wE, cy / hE) }
                ?: drawn.filter { it.key == id }.takeIf { it.isNotEmpty() }?.let { g -> val x0 = g.minOf { it.x }; val y0 = g.minOf { it.y }
                    floatArrayOf(x0, y0, g.maxOf { it.x + it.w } - x0, g.maxOf { it.y + it.h } - y0) }
                ?: return@mapNotNull null
            val ph = n.child("p:nvSpPr")?.child("p:nvPr")?.child("p:ph")
            val kind = when {
                n.name == "p:pic" -> "picture"; n.name == "p:grpSp" -> "group"; n.name == "p:cxnSp" -> "line"
                n.name == "p:graphicFrame" -> if (n.all("a:tbl").any()) "table" else "chart"
                ph != null || n.all("p:cNvSpPr").firstOrNull()?.attr("txBox") == "1" -> "text"
                else -> n.child("p:spPr")?.child("a:prstGeom")?.attr("prst") ?: "custom"
            }
            val spPr = n.child("p:spPr")
            val label = n.all("a:t").joinToString("") { it.text }.trim().take(40)
            val ar = if (box[3] > 0f) box[2] * wE / (box[3] * hE) else 1f
            SObject(id, kind, box[0], box[1], box[2], box[3], rgbOf(spPr?.child("a:solidFill")), ar,
                outline = rgbOf(spPr?.child("a:ln")?.child("a:solidFill")), rotation = (xf?.attr("rot")?.toFloatOrNull() ?: 0f) / 60000f,
                fromFile = !isMine(n), label = label)
        }
    }

    /** The shape's xfrm, made when it has none (a placeholder placed by its layout) so it can be moved. */
    private fun ensureXfrm(slide: Int, n: Node): Node? {
        xfrmOf(n)?.let { return it }
        val o = objects(slide).firstOrNull { it.id == idOf(n) } ?: return null
        val xf = Node(if (n.name == "p:graphicFrame") "p:xfrm" else "a:xfrm", emptyMap())
        xf.children.add(Node("a:off", mapOf("x" to (o.x * wE).toLong().toString(), "y" to (o.y * hE).toLong().toString())))
        xf.children.add(Node("a:ext", mapOf("cx" to (o.w * wE).toLong().toString(), "cy" to (o.h * hE).toLong().toString())))
        val holder = propsOf(n) ?: (if (n.name == "p:grpSp") Node("p:grpSpPr", emptyMap()) else Node("p:spPr", emptyMap())).also { pr ->
            val at = n.children.indexOfFirst { it.name.startsWith("p:nv") } + 1; n.children.add(at, pr) }
        if (n.name == "p:graphicFrame") { val at = n.children.indexOfFirst { it.name == "p:nvGraphicFramePr" } + 1; n.children.add(at, xf) } else holder.children.add(0, xf)
        return xf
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
        val xml = "<p:pic><p:nvPicPr><p:cNvPr id=\"$id\" name=\"Voffice picture $id\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>" +
            "<p:blipFill><a:blip r:embed=\"$rid\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr>${xfrmXml(((wE - cx) / 2).toLong(), ((hE - cy) / 2).toLong(), cx.toLong(), cy.toLong())}<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic>"
        relsDirty = true; readerCache = null
        return addNode(slide, xml)
    }

    private fun nextId(s: Src): Int = (s.root.all("p:cNvPr").mapNotNull { it.attr("id")?.toIntOrNull() }.maxOrNull() ?: 1) + 1

    override fun addShape(slide: Int, kind: String, color: Int): Boolean {
        val s = slides.getOrNull(slide) ?: return false
        val id = nextId(s); val cx = wE * 0.3f; val cy = hE * 0.3f
        val xml = "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Voffice shape $id\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr>${xfrmXml(((wE - cx) / 2).toLong(), ((hE - cy) / 2).toLong(), cx.toLong(), cy.toLong())}" +
            "<a:prstGeom prst=\"$kind\"><a:avLst/></a:prstGeom><a:solidFill><a:srgbClr val=\"${"%06X".format(color and 0xFFFFFF)}\"/></a:solidFill><a:ln><a:noFill/></a:ln></p:spPr>" +
            "<p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang=\"en-US\"/></a:p></p:txBody></p:sp>"
        return addNode(slide, xml)
    }

    // ---------------------------------------------------------------- hidden slides, slide numbers
    override fun setHidden(slide: Int, hidden: Boolean) {
        val s = slides.getOrNull(slide) ?: return
        s.root.attrs = if (hidden) s.root.attrs + ("show" to "0") else s.root.attrs - "show"
        touch(s)
    }
    private fun isNumberBox(n: Node) = n.name == "p:sp" && n.all("p:cNvPr").firstOrNull()?.attr("name")?.startsWith("Voffice slide number") == true
    override val hasSlideNumbers get() = slides.any { s -> treeOf(s)?.children?.any(::isNumberBox) == true }
    override fun setSlideNumbers(on: Boolean) {
        slides.forEachIndexed { i, s ->
            val tree = treeOf(s) ?: return@forEachIndexed
            if (tree.children.removeAll(::isNumberBox)) touch(s)
            if (on) {
                val id = nextId(s)
                val x = (wE * 0.80f).toLong(); val y = (hE * 0.91f).toLong(); val cx = (wE * 0.16f).toLong(); val cy = (hE * 0.07f).toLong()
                val guid = "{" + java.util.UUID.randomUUID().toString().uppercase() + "}"
                addNode(i, "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Voffice slide number $id\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr><p:spPr>${xfrmXml(x, y, cx, cy)}<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:noFill/></p:spPr>" +
                    "<p:txBody><a:bodyPr wrap=\"none\" anchor=\"b\"/><a:lstStyle/><a:p><a:pPr algn=\"r\"/><a:fld id=\"$guid\" type=\"slidenum\"><a:rPr lang=\"en-US\" sz=\"1200\"><a:solidFill><a:srgbClr val=\"7F7F7F\"/></a:solidFill></a:rPr><a:t>${i + 1}</a:t></a:fld><a:endParaRPr lang=\"en-US\" sz=\"1200\"/></a:p></p:txBody></p:sp>")
            }
        }
        version++
    }

    // ---------------------------------------------------------------- tables
    override val supportsTables get() = true
    private fun tblOf(s: Src, id: Int) = nodeOf(s, id)?.takeIf { it.name == "p:graphicFrame" }?.all("a:tbl")?.firstOrNull()

    override fun addTable(slide: Int, rows: Int, cols: Int): Int? {
        val s = slides.getOrNull(slide) ?: return null
        val r = rows.coerceIn(1, 30); val c = cols.coerceIn(1, 12); val id = nextId(s)
        val cx = (wE * 0.8f).toLong(); val rh = (hE * 0.08f).toLong().coerceAtLeast(370840L); val cw = cx / c
        val head = "4F7CAC"
        fun ln(tag: String) = "<a:$tag w=\"12700\"><a:solidFill><a:srgbClr val=\"FFFFFF\"/></a:solidFill></a:$tag>"
        fun cell(row: Int) = "<a:tc><a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang=\"en-US\" sz=\"1600\"" + (if (row == 0) " b=\"1\"" else "") + ">" +
            (if (row == 0) "<a:solidFill><a:srgbClr val=\"FFFFFF\"/></a:solidFill>" else "<a:solidFill><a:srgbClr val=\"1F1F1F\"/></a:solidFill>") + "</a:endParaRPr></a:p></a:txBody>" +
            "<a:tcPr>${ln("lnL")}${ln("lnR")}${ln("lnT")}${ln("lnB")}<a:solidFill><a:srgbClr val=\"${if (row == 0) head else if (row % 2 == 1) "E3EAF3" else "F2F5F9"}\"/></a:solidFill></a:tcPr></a:tc>"
        val xml = "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"$id\" name=\"Voffice table $id\"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp=\"1\"/></p:cNvGraphicFramePr><p:nvPr/></p:nvGraphicFramePr>" +
            "<p:xfrm><a:off x=\"${((wE - cx) / 2).toLong()}\" y=\"${(hE * 0.28f).toLong()}\"/><a:ext cx=\"$cx\" cy=\"${rh * r}\"/></p:xfrm>" +
            "<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/table\"><a:tbl><a:tblPr firstRow=\"1\" bandRow=\"1\"/><a:tblGrid>" +
            (0 until c).joinToString("") { "<a:gridCol w=\"$cw\"/>" } + "</a:tblGrid>" +
            (0 until r).joinToString("") { row -> "<a:tr h=\"$rh\">" + (0 until c).joinToString("") { cell(row) } + "</a:tr>" } +
            "</a:tbl></a:graphicData></a:graphic></p:graphicFrame>"
        return if (addNode(slide, xml)) id else null
    }

    override fun tableCells(slide: Int, id: Int): List<List<String>>? {
        val s = slides.getOrNull(slide) ?: return null; val t = tblOf(s, id) ?: return null
        return t.kids("a:tr").map { tr -> tr.kids("a:tc").map { tc -> tc.child("a:txBody")?.kids("a:p")?.joinToString("\n") { p -> p.all("a:t").joinToString("") { it.text } } ?: "" } }
    }

    /** Writes [text] into a cell, one paragraph per line, keeping the first paragraph's and run's formatting. */
    private fun setCellText(tc: Node, text: String) {
        val body = tc.child("a:txBody") ?: Node("a:txBody", emptyMap()).also { b -> b.children.add(Node("a:bodyPr", emptyMap())); b.children.add(Node("a:lstStyle", emptyMap())); tc.children.add(0, b) }
        val p0 = body.child("a:p")
        val pPr = p0?.child("a:pPr")
        val rPr = p0?.all("a:rPr")?.firstOrNull() ?: p0?.child("a:endParaRPr")?.let { e -> Node("a:rPr", e.attrs).also { it.children.addAll(e.children.map { c -> c.deep() }) } }
        val end = p0?.child("a:endParaRPr")
        body.children.removeAll { it.name == "a:p" }
        for (line in text.split('\n')) {
            val p = Node("a:p", emptyMap())
            pPr?.let { p.children.add(it.deep()) }
            if (line.isNotEmpty()) p.children.add(Node("a:r", emptyMap()).also { r -> rPr?.let { r.children.add(it.deep()) }; r.children.add(Node("a:t", emptyMap()).also { it.text = line }) })
            (end ?: rPr?.let { Node("a:endParaRPr", it.attrs).also { e -> e.children.addAll(it.children.map { c -> c.deep() }) } })?.let { p.children.add(it.deep()) }
            body.children.add(p)
        }
    }

    override fun setTable(slide: Int, id: Int, cells: List<List<String>>): Boolean {
        val s = slides.getOrNull(slide) ?: return false; val t = tblOf(s, id) ?: return false
        if (cells.isEmpty() || cells.all { it.isEmpty() }) return false
        val rows = t.kids("a:tr"); if (rows.isEmpty()) return false
        val merged = t.all("a:tc").any { tc -> listOf("gridSpan", "rowSpan", "hMerge", "vMerge").any { tc.attr(it) != null } }
        val r = if (merged) rows.size else cells.size
        val c = if (merged) rows.maxOf { it.kids("a:tc").size } else cells.maxOf { it.size }.coerceAtLeast(1)
        val grid = t.child("a:tblGrid") ?: return false
        if (!merged) {
            // columns: drop the extra, copy the last; the table keeps its width
            val cols = grid.kids("a:gridCol"); val total = cols.sumOf { it.attr("w")?.toLongOrNull() ?: 0L }.takeIf { it > 0 } ?: (wE * 0.8f).toLong()
            if (cols.size != c) {
                grid.children.removeAll { it.name == "a:gridCol" }
                repeat(c) { i -> grid.children.add((cols.getOrNull(i) ?: cols.last()).deep().with(mapOf("w" to (total / c).toString()))) }
                // widths are equal again when the count changes (PowerPoint's own Insert column does the same)
            }
            val keep = t.children.filter { it.name != "a:tr" }
            val newRows = (0 until r).map { ri ->
                val src = rows.getOrNull(ri) ?: rows.last().deep()
                val tcs = src.kids("a:tc")
                val out = src.with(emptyMap()); out.children.clear(); out.children.addAll(src.children.filter { it.name != "a:tc" })
                repeat(c) { ci -> out.children.add(tcs.getOrNull(ci) ?: tcs.last().deep()) }
                out
            }
            t.children.clear(); t.children.addAll(keep); t.children.addAll(newRows)
            // the frame's height follows the rows
            nodeOf(s, id)?.child("p:xfrm")?.child("a:ext")?.let { ext ->
                val h = newRows.sumOf { it.attr("h")?.toLongOrNull() ?: 0L }
                if (h > 0) nodeOf(s, id)!!.child("p:xfrm")!!.replace(ext, ext.with(mapOf("cy" to h.toString())))
            }
        }
        t.kids("a:tr").forEachIndexed { ri, tr -> tr.kids("a:tc").forEachIndexed { ci, tc -> setCellText(tc, cells.getOrNull(ri)?.getOrNull(ci) ?: "") } }
        touch(s); return true
    }

    override fun updateObject(slide: Int, id: Int, x: Float, y: Float, w: Float, h: Float, color: Int?) {
        val s = slides.getOrNull(slide) ?: return; val node = nodeOf(s, id) ?: return
        val old = objects(slide).firstOrNull { it.id == id } ?: return
        val xf = ensureXfrm(slide, node) ?: return
        val cx = (w.coerceIn(0.01f, 1f) * wE); val cy = if (node.name == "p:pic") cx / old.aspect else h.coerceIn(0.01f, 1f) * hE
        val px = (x.coerceIn(-0.5f, 1f) * wE).toLong(); val py = (y.coerceIn(-0.5f, 1f) * hE).toLong()
        // A group keeps its children's own coordinate space (chOff / chExt), so they move and scale with it.
        val oldOff = xf.child("a:off"); val oldExt = xf.child("a:ext")
        val ch = if (node.name == "p:grpSp") listOf(xf.child("a:chOff") ?: Node("a:chOff", mapOf("x" to (oldOff?.attr("x") ?: "0"), "y" to (oldOff?.attr("y") ?: "0"))),
            xf.child("a:chExt") ?: Node("a:chExt", mapOf("cx" to (oldExt?.attr("cx") ?: "1"), "cy" to (oldExt?.attr("cy") ?: "1")))) else emptyList()
        xf.children.clear(); xf.children.add(Node("a:off", mapOf("x" to px.toString(), "y" to py.toString()))); xf.children.add(Node("a:ext", mapOf("cx" to cx.toLong().toString(), "cy" to cy.toLong().toString())))
        xf.children.addAll(ch)
        if (color != null) setFillNode(node, color)
        dirty += s.key; version++
    }

    override fun removeObject(slide: Int, id: Int) {
        val s = slides.getOrNull(slide) ?: return; val tree = treeOf(s) ?: return
        tree.children.firstOrNull { editable(it) && idOf(it) == id }?.let { tree.children.remove(it); dirty += s.key; version++ }
        // An animation of a shape that is gone makes PowerPoint offer to repair the file: drop it with the shape.
        val builds = reader.clickBuilds(s.root)
        if (id in builds) builds.filterKeys { it != id }.entries.sortedBy { it.value.first }.let { rest -> setBuilds(slide, rest.map { it.key }, rest.map { it.value.second }) }
    }

    private val fills = setOf("a:noFill", "a:solidFill", "a:gradFill", "a:blipFill", "a:pattFill", "a:grpFill")
    /** Replaces a shape's fill, in schema order (after the geometry, before the outline). */
    private fun setFillNode(n: Node, color: Int?) {
        if (n.name != "p:sp") return
        val spPr = n.child("p:spPr") ?: Node("p:spPr", emptyMap()).also { n.children.add(n.children.indexOfFirst { it.name.startsWith("p:nv") } + 1, it) }
        spPr.children.removeAll { it.name in fills }
        val at = spPr.children.indexOfLast { it.name == "a:xfrm" || it.name == "a:prstGeom" || it.name == "a:custGeom" } + 1
        spPr.children.add(at, if (color == null) Node("a:noFill", emptyMap()) else Node("a:solidFill", emptyMap()).also { it.children.add(Node("a:srgbClr", mapOf("val" to hex(color)))) })
    }

    override fun setFill(slide: Int, id: Int, color: Int?) {
        val s = slides.getOrNull(slide) ?: return; val n = nodeOf(s, id) ?: return
        setFillNode(n, color); touch(s)
    }

    override fun setOutline(slide: Int, id: Int, color: Int?, widthPt: Float) {
        val s = slides.getOrNull(slide) ?: return; val n = nodeOf(s, id) ?: return
        if (n.name != "p:sp" && n.name != "p:pic" && n.name != "p:cxnSp") return
        val spPr = n.child("p:spPr") ?: return
        spPr.children.removeAll { it.name == "a:ln" }
        val ln = Node("a:ln", if (color == null) emptyMap() else mapOf("w" to (widthPt * 12700).toLong().toString()))
        ln.children.add(if (color == null) Node("a:noFill", emptyMap()) else Node("a:solidFill", emptyMap()).also { it.children.add(Node("a:srgbClr", mapOf("val" to hex(color)))) })
        val at = spPr.children.indexOfLast { it.name in fills || it.name == "a:xfrm" || it.name == "a:prstGeom" || it.name == "a:custGeom" } + 1
        spPr.children.add(at, ln); touch(s)
    }

    override fun setRotation(slide: Int, id: Int, degrees: Float) {
        val s = slides.getOrNull(slide) ?: return; val n = nodeOf(s, id) ?: return
        val xf = ensureXfrm(slide, n) ?: return
        val r = (((degrees % 360f) + 360f) % 360f)
        xf.attrs = if (r == 0f) xf.attrs - "rot" else xf.attrs + ("rot" to (r * 60000).toLong().toString())
        touch(s)
    }

    override fun duplicateObject(slide: Int, id: Int): Int? {
        val s = slides.getOrNull(slide) ?: return null; val tree = treeOf(s) ?: return null; val n = nodeOf(s, id) ?: return null
        ensureXfrm(slide, n)   // the copy is placed by its own position, not where the layout puts the original
        val copy = parseXml(n.toXml().toString().toByteArray())
        val newId = nextId(s)
        // Every id inside (a group has one per child) must be new; the first one is the copy's own.
        var next = newId
        fun renumber(x: Node) { if (x.name == "p:cNvPr") { x.attrs = x.attrs + ("id" to (next++).toString()) + ("name" to ("Voffice copy " + (next - 1))) }; x.children.forEach(::renumber) }
        renumber(copy)
        // A placeholder's copy stays one, so its text keeps the layout's look (PowerPoint does the same when pasting on a slide).
        tree.children.add(tree.children.indexOfFirst { it === n } + 1, copy)
        val o = objects(slide).firstOrNull { it.id == id }
        if (o != null) updateObject(slide, newId, (o.x + 0.03f).coerceAtMost(0.95f), (o.y + 0.03f).coerceAtMost(0.95f), o.w, o.h, null)
        touch(s); return newId
    }

    // ---------------------------------------------------------------- slide editing
    private fun hex(c: Int) = "%06X".format(c and 0xFFFFFF)
    private fun srcOf(n: Node) = slides.firstOrNull { s -> s.root.all(n.name).any { it === n } }
    private fun touch(s: Src?) { if (s != null) dirty += s.key; version++ }
    private fun ctAdd(part: String, type: String) = entries["[Content_Types].xml"]?.let { b -> val ct = parseXml(b)
        if (ct.children.none { it.attr("PartName") == "/$part" }) ct.children.add(Node("Override", mapOf("PartName" to "/$part", "ContentType" to type)))
        entries["[Content_Types].xml"] = head(ct).toByteArray() }
    private fun relKeyOf(key: String) = key.substringBeforeLast('/') + "/_rels/" + key.substringAfterLast('/') + ".rels"
    private fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** A text box ("Voffice text N", so it can be moved, resized and reordered). */
    private fun textBoxXml(id: Int, x: Float, y: Float, w: Float, h: Float, lines: List<String>, size: Float, bold: Boolean, center: Boolean, bullet: Boolean): String {
        val ps = lines.ifEmpty { listOf("") }.joinToString("") { t ->
            val ppr = if (center) "<a:pPr algn=\"ctr\"><a:buNone/></a:pPr>" else if (bullet) "<a:pPr marL=\"342900\" indent=\"-342900\"><a:buFont typeface=\"Arial\"/><a:buChar char=\"•\"/></a:pPr>" else "<a:pPr><a:buNone/></a:pPr>"
            "<a:p>$ppr<a:r><a:rPr lang=\"en-US\" sz=\"${(size * 100).toInt()}\"${if (bold) " b=\"1\"" else ""} dirty=\"0\"/><a:t>${esc(t)}</a:t></a:r></a:p>"
        }
        return "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Voffice text $id\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr><p:spPr>${xfrmXml((x * wE).toLong(), (y * hE).toLong(), (w * wE).toLong(), (h * hE).toLong())}" +
            "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:noFill/></p:spPr><p:txBody><a:bodyPr wrap=\"square\" rtlCol=\"0\" anchor=\"${if (center) "ctr" else "t"}\"><a:normAutofit/></a:bodyPr><a:lstStyle/>$ps</p:txBody></p:sp>"
    }

    override fun addSlide(after: Int, layout: Int, texts: List<String>): Boolean {
        val src = slides.getOrNull(after.coerceIn(0, slides.lastIndex)) ?: return false
        val n = (entries.keys.mapNotNull { Regex("ppt/slides/slide(\\d+)\\.xml").matchEntire(it)?.groupValues?.get(1)?.toInt() }.maxOrNull() ?: 0) + 1
        val key = "ppt/slides/slide$n.xml"
        val boxes = SlideLayouts.boxes(layout)
        val shapes = boxes.mapIndexed { i, b -> textBoxXml(i + 2, b.x, b.y, b.w, b.h, texts.getOrNull(b.which).orEmpty().lines(), b.size, b.bold, b.center, b.bullet) }.joinToString("")
        val xml = "<p:sld xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">" +
            "<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>$shapes</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"
        entries[key] = (head(parseXml(xml.toByteArray()))).toByteArray()
        // The new slide uses the layout (and so the master, theme and background) of the slide it follows.
        val layoutRel = entries[relKeyOf(src.key)]?.let { parseXml(it) }?.kids("Relationship")?.firstOrNull { (it.attr("Type") ?: "").endsWith("/slideLayout") }
        val rels = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            (layoutRel?.let { "<Relationship Id=\"rId1\" Type=\"${it.attr("Type")}\" Target=\"${it.attr("Target")}\"/>" } ?: "") + "</Relationships>"
        entries["ppt/slides/_rels/slide$n.xml.rels"] = head(parseXml(rels.toByteArray())).toByteArray()
        ctAdd(key, "application/vnd.openxmlformats-officedocument.presentationml.slide+xml")
        val rid = "rIdNew$n"
        presRels.children.add(Node("Relationship", mapOf("Id" to rid, "Type" to "http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide", "Target" to "slides/slide$n.xml")))
        val nextSldId = (sldIdLst.kids("p:sldId").mapNotNull { it.attr("id")?.toLongOrNull() }.maxOrNull() ?: 255L) + 1
        val idNode = Node("p:sldId", mapOf("id" to nextSldId.toString(), "r:id" to rid))
        slides.add((after + 1).coerceIn(0, slides.size), Src(key, parseXml(entries[key]!!), idNode))
        sldIdLst.children.clear(); sldIdLst.children.addAll(slides.map { it.idNode })
        relsDirty = true; readerCache = null; version++
        return true
    }

    override fun addTextBox(slide: Int, text: String): Boolean {
        val s = slides.getOrNull(slide) ?: return false
        return addNode(slide, textBoxXml(nextId(s), 0.25f, 0.4f, 0.5f, 0.18f, text.lines(), 24f, false, false, false))
    }

    override fun formatLine(line: SLine, f: LineFmt) {
        val p = line.ref ?: return
        val s = srcOf(p)
        for (r in p.kids("a:r")) {
            val old = r.child("a:rPr") ?: Node("a:rPr", mapOf("lang" to "en-US")).also { r.children.add(0, it) }
            var rpr = old.with(mapOf("b" to f.bold?.let { if (it) "1" else "0" }, "i" to f.italic?.let { if (it) "1" else "0" },
                "u" to f.underline?.let { if (it) "sng" else "none" }, "sz" to f.sizePt?.let { (it * 100).toInt().toString() }).filterValues { it != null })
            if (f.color != null) {
                rpr.children.removeAll { it.name in setOf("a:solidFill", "a:noFill", "a:gradFill", "a:pattFill", "a:grpFill") }
                rpr.children.add(if (rpr.children.firstOrNull()?.name == "a:ln") 1 else 0, parseXml("<a:solidFill xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><a:srgbClr val=\"${hex(f.color)}\"/></a:solidFill>".toByteArray()).let { Node("a:solidFill", emptyMap()).also { n -> n.children.addAll(it.children) } })
            }
            r.replace(old, rpr)
        }
        if (f.font != null) for (r in p.kids("a:r")) {
            val rpr = r.child("a:rPr") ?: Node("a:rPr", mapOf("lang" to "en-US")).also { r.children.add(0, it) }
            rpr.children.removeAll { it.name == "a:latin" || it.name == "a:cs" }
            // a:latin comes after the fills and effects, before ea / cs / sym / links
            val at = rpr.children.indexOfFirst { it.name in setOf("a:ea", "a:sym", "a:hlinkClick", "a:hlinkMouseOver", "a:rtl", "a:extLst") }.takeIf { it >= 0 } ?: rpr.children.size
            rpr.children.add(at, Node("a:latin", mapOf("typeface" to f.font)))
            rpr.children.add(at + 1, Node("a:cs", mapOf("typeface" to f.font)))
        }
        if (f.align != null || f.level != null || f.list != null || f.spacing != null) {
            val old = p.child("a:pPr")
            var ppr = old ?: Node("a:pPr", emptyMap())
            if (f.align != null) ppr = ppr.with(mapOf("algn" to when (f.align) { 1 -> "ctr"; 2 -> "r"; else -> "l" }))
            val lvl = f.level?.coerceIn(0, 4) ?: ppr.attr("lvl")?.toIntOrNull() ?: line.level
            if (f.level != null) ppr = ppr.with(mapOf("lvl" to lvl.takeIf { it > 0 }?.toString()))
            if (f.list != null) {
                // the hanging indent that keeps wrapped lines clear of the bullet, deeper by level
                ppr = if (f.list == Lists.NONE) ppr.with(mapOf("marL" to (lvl * 457200).toString(), "indent" to "0"))
                      else ppr.with(mapOf("marL" to ((lvl + 1) * 342900).toString(), "indent" to "-342900"))
                ppr.children.removeAll { it.name in setOf("a:buNone", "a:buChar", "a:buAutoNum", "a:buBlip", "a:buFont", "a:buFontTx") }
                val bu = when (f.list) {
                    Lists.BULLET -> listOf(Node("a:buFont", mapOf("typeface" to "Arial")), Node("a:buChar", mapOf("char" to if (lvl % 2 == 0) "•" else "–")))
                    Lists.NUMBER -> listOf(Node("a:buFont", mapOf("typeface" to "+mj-lt")), Node("a:buAutoNum", mapOf("type" to when (lvl % 3) { 1 -> "alphaLcPeriod"; 2 -> "romanLcPeriod"; else -> "arabicPeriod" })))
                    else -> listOf(Node("a:buNone", emptyMap()))
                }
                // after lnSpc / spcBef / spcAft / buClr / buSz, before tabLst / defRPr / extLst
                val at = ppr.children.indexOfFirst { it.name in setOf("a:tabLst", "a:defRPr", "a:extLst") }.takeIf { it >= 0 } ?: ppr.children.size
                ppr.children.addAll(at, bu)
            } else if (f.level != null && line.bullet && ppr.attr("marL") != null) ppr = ppr.with(mapOf("marL" to ((lvl + 1) * 342900).toString()))
            if (f.spacing != null) {
                ppr.children.removeAll { it.name == "a:lnSpc" }
                if (f.spacing != 1f) ppr.children.add(0, Node("a:lnSpc", emptyMap()).also { it.children.add(Node("a:spcPct", mapOf("val" to (f.spacing * 100000).toInt().toString()))) })
            }
            if (old == null) p.children.add(0, ppr) else p.replace(old, ppr)
        }
        touch(s)
    }

    override fun setBackground(slide: Int, color: Int?) {
        val s = slides.getOrNull(slide) ?: return
        val csld = s.root.child("p:cSld") ?: return
        csld.children.removeAll { it.name == "p:bg" }
        if (color != null) csld.children.add(0, Node("p:bg", emptyMap()).also { bg ->
            bg.children.add(Node("p:bgPr", emptyMap()).also { pr ->
                pr.children.add(Node("a:solidFill", emptyMap()).also { it.children.add(Node("a:srgbClr", mapOf("val" to hex(color)))) })
                pr.children.add(Node("a:effectLst", emptyMap()))
            })
        })
        readerCache = null; touch(s)
    }

    override fun setNotes(slide: Int, text: String) {
        val s = slides.getOrNull(slide) ?: return
        val paras = text.trimEnd().lines().joinToString("") { l -> if (l.isEmpty()) "<a:p><a:endParaRPr lang=\"en-US\"/></a:p>" else "<a:p><a:r><a:rPr lang=\"en-US\" dirty=\"0\"/><a:t>${esc(l)}</a:t></a:r></a:p>" }
        val relKey = relKeyOf(s.key)
        val rels = entries[relKey]?.let { parseXml(it) } ?: Node("Relationships", mapOf("xmlns" to "http://schemas.openxmlformats.org/package/2006/relationships"))
        val target = rels.kids("Relationship").firstOrNull { (it.attr("Type") ?: "").endsWith("/notesSlide") }?.attr("Target")
        val ns = "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\""
        if (target != null) {
            val path = if (target.startsWith("/")) target.drop(1) else java.io.File(s.key.substringBeforeLast('/'), target).normalize().path.replace('\\', '/')
            val root = entries[path]?.let { parseXml(it) } ?: return
            val body = root.all("p:sp").firstOrNull { sp -> sp.all("p:ph").any { it.attr("type") == "body" } }
            if (body != null) {
                val tx = body.child("p:txBody") ?: Node("p:txBody", emptyMap()).also { body.children.add(it) }
                tx.children.removeAll { it.name == "a:p" }
                if (tx.child("a:bodyPr") == null) tx.children.add(0, Node("a:bodyPr", emptyMap()))
                tx.children.addAll(parseXml("<x $ns>$paras</x>".toByteArray()).children)
            } else root.all("p:spTree").firstOrNull()?.children?.add(parseXml(("<p:sp $ns><p:nvSpPr><p:cNvPr id=\"90\" name=\"Notes Placeholder\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"body\" idx=\"1\"/></p:nvPr></p:nvSpPr><p:spPr/><p:txBody><a:bodyPr/><a:lstStyle/>$paras</p:txBody></p:sp>").toByteArray()))
            entries[path] = head(root).toByteArray(); version++; relsDirty = true
            return
        }
        if (text.isBlank()) return
        // A new notes page needs the presentation's notes master; one is added when the file has none.
        val master = ensureNotesMaster()
        val n = (entries.keys.mapNotNull { Regex("ppt/notesSlides/notesSlide(\\d+)\\.xml").matchEntire(it)?.groupValues?.get(1)?.toInt() }.maxOrNull() ?: 0) + 1
        val key = "ppt/notesSlides/notesSlide$n.xml"
        entries[key] = head(parseXml(("<p:notes $ns><p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>" +
            "<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Notes Placeholder 1\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"body\" idx=\"1\"/></p:nvPr></p:nvSpPr><p:spPr/>" +
            "<p:txBody><a:bodyPr/><a:lstStyle/>$paras</p:txBody></p:sp></p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:notes>").toByteArray())).toByteArray()
        entries["ppt/notesSlides/_rels/notesSlide$n.xml.rels"] = head(parseXml(("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesMaster\" Target=\"../${master.removePrefix("ppt/")}\"/>" +
            "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide\" Target=\"../slides/${s.key.substringAfterLast('/')}\"/></Relationships>").toByteArray())).toByteArray()
        ctAdd(key, "application/vnd.openxmlformats-officedocument.presentationml.notesSlide+xml")
        rels.children.add(Node("Relationship", mapOf("Id" to "rIdNotes$n", "Type" to "http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide", "Target" to "../notesSlides/notesSlide$n.xml")))
        entries[relKey] = head(rels).toByteArray()
        relsDirty = true; version++
    }

    /** The notes master's part name, creating a plain one (with its own theme) when the presentation has none. */
    private fun ensureNotesMaster(): String {
        presRels.kids("Relationship").firstOrNull { (it.attr("Type") ?: "").endsWith("/notesMaster") }?.attr("Target")?.let { return if (it.startsWith("/")) it.drop(1) else "ppt/$it" }
        val key = "ppt/notesMasters/notesMaster1.xml"
        val themeN = (entries.keys.mapNotNull { Regex("ppt/theme/theme(\\d+)\\.xml").matchEntire(it)?.groupValues?.get(1)?.toInt() }.maxOrNull() ?: 0) + 1
        val theme = entries.keys.firstOrNull { it.startsWith("ppt/theme/theme") }?.let { entries[it] }
        if (theme != null) { entries["ppt/theme/theme$themeN.xml"] = theme; ctAdd("ppt/theme/theme$themeN.xml", "application/vnd.openxmlformats-officedocument.theme+xml") }
        entries[key] = head(parseXml(("<p:notesMaster xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">" +
            "<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>" +
            "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/></p:notesMaster>").toByteArray())).toByteArray()
        entries["ppt/notesMasters/_rels/notesMaster1.xml.rels"] = head(parseXml(("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            (if (theme != null) "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme\" Target=\"../theme/theme$themeN.xml\"/>" else "") + "</Relationships>").toByteArray())).toByteArray()
        ctAdd(key, "application/vnd.openxmlformats-officedocument.presentationml.notesMaster+xml")
        presRels.children.add(Node("Relationship", mapOf("Id" to "rIdNotesMaster", "Type" to "http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesMaster", "Target" to "notesMasters/notesMaster1.xml")))
        // p:notesMasterIdLst goes right after p:sldMasterIdLst.
        val lst = Node("p:notesMasterIdLst", emptyMap()).also { it.children.add(Node("p:notesMasterId", mapOf("r:id" to "rIdNotesMaster"))) }
        val at = pres.children.indexOfFirst { it.name == "p:sldMasterIdLst" }
        pres.children.add(if (at >= 0) at + 1 else 0, lst)
        return key
    }

    override fun reorderObject(slide: Int, id: Int, forward: Boolean) {
        val s = slides.getOrNull(slide) ?: return; val tree = treeOf(s) ?: return
        val i = tree.children.indexOfFirst { editable(it) && idOf(it) == id }.takeIf { it >= 0 } ?: return
        val drawn = setOf("p:sp", "p:pic", "p:grpSp", "p:graphicFrame", "p:cxnSp", "mc:AlternateContent")
        val j = if (forward) (i + 1 until tree.children.size).firstOrNull { tree.children[it].name in drawn } else (i - 1 downTo 0).firstOrNull { tree.children[it].name in drawn }
        if (j == null) return
        val n = tree.children.removeAt(i); tree.children.add(j, n); touch(s)
    }

    override fun setTransition(slide: Int, kind: Int) {
        val s = slides.getOrNull(slide) ?: return
        val root = s.root
        root.children.removeAll { it.name == "p:transition" || (it.name == "mc:AlternateContent" && it.all("p:transition").any()) }
        if (kind != Transitions.NONE) {
            val inner = when (kind) { Transitions.PUSH -> "<p:push dir=\"l\"/>"; Transitions.WIPE -> "<p:wipe dir=\"r\"/>"; Transitions.COVER -> "<p:cover dir=\"l\"/>"; Transitions.ZOOM -> "<p:zoom/>"; else -> "<p:fade/>" }
            val t = parseXml("<p:transition xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" spd=\"med\">$inner</p:transition>".toByteArray())
            val node = Node("p:transition", mapOf("spd" to "med")).also { it.children.addAll(t.children) }
            // Schema order: cSld, clrMapOvr, transition, timing, extLst.
            val after = root.children.indexOfLast { it.name == "p:cSld" || it.name == "p:clrMapOvr" }
            root.children.add(after + 1, node)
        }
        touch(s)
    }

    override val supportsBuilds: Boolean get() = true

    /** Writes the slide's timing tree: one click per shape, each an entrance with PowerPoint's own preset for its effect. */
    override fun setBuilds(slide: Int, keys: List<Int>, effects: List<Int>) {
        val s = slides.getOrNull(slide) ?: return
        val root = s.root
        root.children.removeAll { it.name == "p:timing" || (it.name == "mc:AlternateContent" && it.all("p:timing").any()) }
        val shapes = keys.distinct().mapNotNull { k -> root.child("p:cSld")?.child("p:spTree")?.children?.firstOrNull { idOf(it) == k }?.let { k to it } }
        if (shapes.isNotEmpty()) {
            var id = 2
            val clicks = shapes.withIndex().joinToString("") { (i, ks) ->
                val k = ks.first
                val effect = effects.getOrElse(i) { Effects.FADE }
                val a = ++id; val b = ++id; val c = ++id; val d = ++id
                val tgt = "<p:tgtEl><p:spTgt spid=\"$k\"/></p:tgtEl>"
                fun anim(attr: String, from: String, to: String) = "<p:anim calcmode=\"lin\" valueType=\"num\"><p:cBhvr additive=\"base\"><p:cTn id=\"${++id}\" dur=\"500\" fill=\"hold\"/>$tgt" +
                    "<p:attrNameLst><p:attrName>$attr</p:attrName></p:attrNameLst></p:cBhvr><p:tavLst><p:tav tm=\"0\"><p:val><p:strVal val=\"$from\"/></p:val></p:tav>" +
                    "<p:tav tm=\"100000\"><p:val><p:strVal val=\"$to\"/></p:val></p:tav></p:tavLst></p:anim>"
                fun filter(f: String) = "<p:animEffect transition=\"in\" filter=\"$f\"><p:cBhvr><p:cTn id=\"${++id}\" dur=\"500\"/>$tgt</p:cBhvr></p:animEffect>"
                val (preset, sub) = when (effect) { Effects.APPEAR -> 1 to 0; Effects.FLY_IN -> 2 to 4; Effects.ZOOM -> 53 to 16; Effects.WIPE -> 22 to 8; else -> 10 to 0 }
                val moves = when (effect) {
                    Effects.APPEAR -> ""
                    Effects.FLY_IN -> anim("ppt_x", "#ppt_x", "#ppt_x") + anim("ppt_y", "1+#ppt_h/2", "#ppt_y")
                    Effects.ZOOM -> anim("ppt_w", "0", "#ppt_w") + anim("ppt_h", "0", "#ppt_h") + filter("fade")
                    Effects.WIPE -> filter("wipe(left)")
                    else -> filter("fade")
                }
                "<p:par><p:cTn id=\"$a\" fill=\"hold\"><p:stCondLst><p:cond delay=\"indefinite\"/></p:stCondLst><p:childTnLst>" +
                "<p:par><p:cTn id=\"$b\" fill=\"hold\"><p:stCondLst><p:cond delay=\"0\"/></p:stCondLst><p:childTnLst>" +
                "<p:par><p:cTn id=\"$c\" presetID=\"$preset\" presetClass=\"entr\" presetSubtype=\"$sub\" fill=\"hold\" grpId=\"0\" nodeType=\"clickEffect\"><p:stCondLst><p:cond delay=\"0\"/></p:stCondLst><p:childTnLst>" +
                "<p:set><p:cBhvr><p:cTn id=\"$d\" dur=\"1\" fill=\"hold\"><p:stCondLst><p:cond delay=\"0\"/></p:stCondLst></p:cTn>$tgt" +
                "<p:attrNameLst><p:attrName>style.visibility</p:attrName></p:attrNameLst></p:cBhvr><p:to><p:strVal val=\"visible\"/></p:to></p:set>" +
                moves + "</p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par>"
            }
            val bld = shapes.filter { (_, n) -> n.name == "p:sp" && n.child("p:txBody") != null }.joinToString("") { (k, _) -> "<p:bldP spid=\"$k\" grpId=\"0\"/>" }
            val xml = "<p:timing xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\"><p:tnLst><p:par><p:cTn id=\"1\" dur=\"indefinite\" restart=\"never\" nodeType=\"tmRoot\"><p:childTnLst>" +
                "<p:seq concurrent=\"1\" nextAc=\"seek\"><p:cTn id=\"2\" dur=\"indefinite\" nodeType=\"mainSeq\"><p:childTnLst>$clicks</p:childTnLst></p:cTn>" +
                "<p:prevCondLst><p:cond evt=\"onPrev\" delay=\"0\"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:prevCondLst>" +
                "<p:nextCondLst><p:cond evt=\"onNext\" delay=\"0\"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:nextCondLst></p:seq>" +
                "</p:childTnLst></p:cTn></p:par></p:tnLst>" + (if (bld.isNotEmpty()) "<p:bldLst>$bld</p:bldLst>" else "") + "</p:timing>"
            val t = parseXml(xml.toByteArray())
            val node = Node("p:timing", emptyMap()).also { it.children.addAll(t.children) }
            // Schema order: cSld, clrMapOvr, transition, timing, extLst.
            val after = root.children.indexOfLast { it.name == "p:cSld" || it.name == "p:clrMapOvr" || it.name == "p:transition" || (it.name == "mc:AlternateContent" && it.all("p:transition").any()) }
            root.children.add(after + 1, node)
        }
        touch(s)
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
