package `in`.visheshraghuvanshi.voffice.office

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class PStyle(val label: String) { BODY("Body"), TITLE("Title"), SUBTITLE("Subtitle"), H1("Heading 1"), H2("Heading 2"), H3("Heading 3"), H4("Heading 4"),
    BULLET("Bulleted list"), NUMBER("Numbered list"), QUOTE("Quote"), CODE("Code");
    val isHeading get() = this == H1 || this == H2 || this == H3 || this == H4
    /** Outline level 1–4 for headings, 0 otherwise. */
    val outline get() = when (this) { H1 -> 1; H2 -> 2; H3 -> 3; H4 -> 4; else -> 0 }
}

/**
 * A run of text with one format. [size] in points (0 = the paragraph style's), [color] ARGB (0 = the style's), [font] a family name
 * (null = the style's), [strike] strikethrough, [hl] a highlight (background) colour (0 = none), [va] vertical position
 * (0 normal, 1 superscript, 2 subscript), [link] a hyperlink target (a URL, or "#bookmark"), [rev] a tracked change: 1 inserted,
 * 2 deleted (still shown, struck through, until the change is accepted or rejected).
 */
data class Run(val text: String, val b: Boolean = false, val i: Boolean = false, val u: Boolean = false,
               val size: Float = 0f, val color: Int = 0, val font: String? = null, val strike: Boolean = false,
               val hl: Int = 0, val va: Int = 0, val link: String? = null, val rev: Int = 0) {
    fun sameFmt(o: Run) = b == o.b && i == o.i && u == o.u && size == o.size && color == o.color && font == o.font && strike == o.strike &&
        hl == o.hl && va == o.va && link == o.link && rev == o.rev
    /** True when the run has any direct formatting (beyond its paragraph style), or is a tracked change. */
    val formatted get() = b || i || u || strike || size > 0f || color != 0 || font != null || hl != 0 || va != 0 || link != null || rev != 0
    /** The same text with no direct formatting (a link and a tracked change are kept: they are content, not looks). */
    fun plainFmt() = Run(text, link = link, rev = rev)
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
        // Replacing text takes the format of the first replaced character (overwriting an italic word stays italic); a pure insertion
        // takes the format of the character before it, so typing at the end of a bold word stays bold.
        val replacing = old.length - s - p > 0
        val base = pending ?: when { replacing -> formatAt(runs, p + 1); p > 0 -> formatAt(runs, p); else -> runs.firstOrNull() ?: Run("") }
        return norm(before + (if (ins.isEmpty()) emptyList() else listOf(base.copy(text = ins, rev = if (base.rev == 2) 0 else base.rev))) + after)
    }

    /**
     * The same change with Track Changes on: removed text is kept and marked deleted (text this author inserted is simply removed),
     * typed text is marked inserted. [new] is the text as the editor shows it (deleted text included); [selEnd] is where the cursor
     * was. Returns the runs and where the cursor goes: before the deleted text after Backspace, after it otherwise.
     */
    fun editTracked(runs: List<Run>, new: String, pending: Run?, selEnd: Int): Pair<List<Run>, Int> {
        val old = plain(runs); if (old == new) return runs to selEnd
        var p = 0; while (p < old.length && p < new.length && old[p] == new[p]) p++
        var s = 0; while (s < old.length - p && s < new.length - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
        val ins = new.substring(p, new.length - s); val b = old.length - s
        val kept = slice(runs, p, b).filter { it.rev != 1 }.map { it.copy(rev = 2) }
        val base = pending ?: when { b > p -> formatAt(runs, p + 1); p > 0 -> formatAt(runs, p); else -> runs.firstOrNull() ?: Run("") }
        val out = norm(slice(runs, 0, p) + kept + (if (ins.isEmpty()) emptyList() else listOf(base.copy(text = ins, rev = 1))) + slice(runs, b, old.length))
        val keptLen = kept.sumOf { it.text.length }
        val cursor = if (ins.isEmpty() && selEnd == b && b > p) p else p + keptLen + ins.length
        return out to cursor
    }
    /** Runs with their tracked changes accepted (insertions kept, deletions gone) or rejected (the opposite). */
    fun resolve(runs: List<Run>, accept: Boolean): List<Run> =
        norm(runs.filter { it.rev != (if (accept) 2 else 1) }.map { if (it.rev != 0) it.copy(rev = 0) else it })
    fun allHave(runs: List<Run>, from: Int, to: Int, attr: Int): Boolean { val sl = slice(runs, from, to); return sl.isNotEmpty() && sl.all { it.has(attr) } }
    /** Applies [f] to the runs between [from] and [to]. */
    fun apply(runs: List<Run>, from: Int, to: Int, f: (Run) -> Run): List<Run> {
        val len = plain(runs).length
        return norm(slice(runs, 0, from) + slice(runs, from, to).map(f) + slice(runs, to, len))
    }
    /** Toggles bold(0)/italic(1)/underline(2) over a range. */
    fun toggle(runs: List<Run>, from: Int, to: Int, attr: Int): List<Run> {
        val on = !allHave(runs, from, to, attr); val len = plain(runs).length
        return norm(slice(runs, 0, from) + slice(runs, from, to).map { it.with(attr, on) } + slice(runs, to, len))
    }
}

/** Find options shared by documents. */
object Find {
    /** The pattern for [find] (literal text); whole words means no letter, digit or underscore touches it (works for any script). */
    fun regex(find: String, matchCase: Boolean, wholeWords: Boolean): Regex? {
        if (find.isEmpty()) return null
        val body = Regex.escape(find).let { if (wholeWords) "(?<![\\p{L}\\p{M}\\p{N}_])$it(?![\\p{L}\\p{M}\\p{N}_])" else it }
        return if (matchCase) Regex(body) else Regex(body, setOf(RegexOption.IGNORE_CASE))
    }
}

/** Word's Change Case. Every mode keeps the text's length, so formatting stays on the same characters. */
enum class TextCase { SENTENCE, LOWER, UPPER, TITLE, TOGGLE;
    fun apply(t: String): String = when (this) {
        LOWER -> t.map { it.lowercaseChar() }.joinToString("")
        UPPER -> t.map { it.uppercaseChar() }.joinToString("")
        TOGGLE -> t.map { if (it.isUpperCase()) it.lowercaseChar() else it.uppercaseChar() }.joinToString("")
        TITLE -> buildString { var start = true; for (c in t) { append(if (start) c.uppercaseChar() else c.lowercaseChar()); start = !c.isLetterOrDigit() && c != '\'' && c != '’' } }
        SENTENCE -> buildString { var start = true; for (c in t) { append(if (start && c.isLetter()) c.uppercaseChar() else if (c.isLetter()) c.lowercaseChar() else c); if (c.isLetter()) start = false; if (c == '.' || c == '!' || c == '?' || c == '\n' || c == '।') start = true } }
    }
    companion object {
        /** Changes the case of [from] until [to] in [runs]; each character keeps its own format. */
        fun change(runs: List<Run>, from: Int, to: Int, case: TextCase): List<Run> {
            val text = Runs.plain(runs); val a = from.coerceIn(0, text.length); val b = to.coerceIn(a, text.length)
            // Sentence and title case look at what comes before, so the whole text is cased and only the range is taken.
            val cased = case.apply(text.substring(0, b)).substring(a)
            var o = 0; val out = ArrayList<Run>()
            for (r in runs) {
                val s = maxOf(a, o); val e = minOf(b, o + r.text.length)
                if (s < e) out += r.copy(text = r.text.substring(0, s - o) + cased.substring(s - a, e - a) + r.text.substring(e - o)) else out += r
                o += r.text.length
            }
            return Runs.norm(out)
        }
        /** The word around [pos] (for Change Case with nothing selected). */
        fun wordAt(text: String, pos: Int): IntRange {
            var a = pos.coerceIn(0, text.length); var b = a
            while (a > 0 && text[a - 1].isLetterOrDigit()) a--
            while (b < text.length && text[b].isLetterOrDigit()) b++
            return a until b
        }
    }
}

/** A picture block in a document. [frac] is its width as a fraction of the text width. */
class ImageBlock(val bytes: ByteArray, val ext: String, val wPx: Int, val hPx: Int, frac: Float = 0.6f) {
    var frac by mutableStateOf(frac)
    companion object {
        /**
         * Keeps PNG / JPEG of at most [maxSide] pixels as they are; anything else (other formats, larger pictures) is re-encoded by the
         * platform's [Pictures.codec]. Null when unreadable.
         */
        fun from(raw: ByteArray, frac: Float = 0.6f, maxSide: Int = 1600): ImageBlock? {
            val (w, h) = Picture.sizeOf(raw) ?: return Pictures.codec?.shrink(raw, maxSide)?.let { ImageBlock(it.bytes, it.ext, it.w, it.h, frac) }
            val type = Picture.typeOf(raw)
            if ((type == "png" || type == "jpeg") && maxOf(w, h) <= maxSide) return ImageBlock(raw, type, w, h, frac)
            return Pictures.codec?.shrink(raw, maxSide)?.let { ImageBlock(it.bytes, it.ext, it.w, it.h, frac) }
        }
    }
}

/**
 * A simple table of text cells. [borders]: whether the file draws its grid lines (layout tables such as résumé columns do not).
 * [widths]: relative column widths from the file, null for equal columns.
 */
class TableData(rows: List<List<String>>, borders: Boolean = true, widths: List<Float>? = null) {
    val cells = mutableStateListOf<SnapshotStateList<String>>().also { l -> rows.forEach { r -> l.add(mutableStateListOf<String>().also { it.addAll(r) }) } }
    var borders by mutableStateOf(borders)
    val widths = mutableStateListOf<Float>().also { w -> widths?.takeIf { l -> l.size == (rows.maxOfOrNull { it.size } ?: 0) && l.all { it > 0f } }?.let { w.addAll(it) } }
    val rowCount get() = cells.size
    val colCount get() = cells.maxOfOrNull { it.size } ?: 0
    /** Each column's share of the table width (sums to 1). */
    fun fractions(): List<Float> { val n = colCount; if (widths.size != n || n == 0) return List(n) { 1f / n.coerceAtLeast(1) }; val t = widths.sum(); return widths.map { it / t } }
    /**
     * The cells' own paragraphs as read from the file (fonts, sizes, colours, headings, alignment), keyed by [richKey]. A cell shows
     * and saves them for as long as its text is the same; once the text is edited the cell is plain text in the body style.
     */
    val rich = HashMap<Int, List<Para>>()
    /** The formatted paragraphs of cell [r], [c], or null when it has none or its text was edited. */
    fun richAt(r: Int, c: Int): List<Para>? = rich[richKey(r, c)]?.takeIf { ps -> richText(ps) == cells.getOrNull(r)?.getOrNull(c) }
    private fun shift(row: Boolean, at: Int, by: Int) {
        val moved = rich.entries.associate { (k, v) ->
            val r = k shr 16; val c = k and 0xFFFF; val i = if (row) r else c
            (if (by < 0 && i == at) -1 else if (i >= at) richKey(if (row) r + by else r, if (row) c else c + by) else k) to v
        }
        rich.clear(); for ((k, v) in moved) if (k >= 0) rich[k] = v
    }
    fun addRow(at: Int = cells.size) { val i = at.coerceIn(0, cells.size); shift(true, i, 1); cells.add(i, mutableStateListOf<String>().also { r -> repeat(colCount) { r.add("") } }) }
    fun addCol(at: Int = colCount) {
        if (widths.size == colCount && widths.isNotEmpty()) widths.add(at.coerceIn(0, widths.size), widths.average().toFloat())
        shift(false, at.coerceIn(0, colCount), 1)
        cells.forEach { r -> r.add(at.coerceIn(0, r.size), "") }
    }
    fun delRow(i: Int) { if (cells.size > 1 && i in cells.indices) { cells.removeAt(i); shift(true, i, -1) } }
    fun delCol(i: Int) { if (colCount > 1) { if (widths.size == colCount && i in widths.indices) widths.removeAt(i); cells.forEach { r -> if (i in r.indices) r.removeAt(i) }; shift(false, i, -1) } }
    fun plain() = cells.joinToString("\n") { it.joinToString("\t") }
    fun copy() = snap().toTable()
    fun snap() = TableSnap(cells.map { it.toList() }, borders, widths.toList().ifEmpty { null }, HashMap(rich))
    companion object {
        fun blank(rows: Int, cols: Int) = TableData(List(rows) { List(cols) { "" } })
        fun richKey(r: Int, c: Int) = (r shl 16) or (c and 0xFFFF)
        /** A cell's text made from its paragraphs (pictures in cells are not kept). */
        fun richText(ps: List<Para>) = ps.filter { it.image == null && it.table == null }.joinToString("\n") { it.text }
    }
}

/** An immutable copy of a [TableData] (undo history compares these). */
data class TableSnap(val rows: List<List<String>>, val borders: Boolean, val widths: List<Float>?, val rich: Map<Int, List<Para>> = emptyMap()) {
    fun toTable() = TableData(rows, borders, widths).also { it.rich.putAll(rich) }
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
    var before by mutableStateOf<Float?>(null)
    var after by mutableStateOf<Float?>(null)
    var line by mutableStateOf<Float?>(null)
    var indent by mutableStateOf(0f)
    var firstLine by mutableStateOf(0f)
    /** Starts on a new page. */
    var pageBreak by mutableStateOf(false)
    /** List level (0–8) of a bulleted or numbered paragraph: 1. → a. → i., • → ◦ → ▪. */
    var level by mutableStateOf(0)
    var sel by mutableStateOf(androidx.compose.ui.text.TextRange.Zero)
    /** A selection the editor should show and scroll to (Find next); the editor clears it once shown. */
    var jump by mutableStateOf<androidx.compose.ui.text.TextRange?>(null)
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
    /**
     * Applies a format change to the selection, or arms it for the next typed characters when nothing is selected (the way the
     * bold button works): font, size, colour, highlight, strikethrough, super/subscript, link, clear formatting.
     */
    fun format(f: (Run) -> Run) {
        val n = text.length; val a = minOf(sel.start, sel.end).coerceIn(0, n); val b = maxOf(sel.start, sel.end).coerceIn(0, n)
        if (a != b) runs = Runs.apply(runs, a, b, f) else pending = f(pending ?: Runs.formatAt(runs, a))
    }
    /** The format at the cursor, or of the selection's first character. */
    fun formatHere(): Run {
        val n = text.length; val a = minOf(sel.start, sel.end).coerceIn(0, n); val b = maxOf(sel.start, sel.end).coerceIn(0, n)
        return if (a != b) Runs.formatAt(runs, a + 1) else pending ?: Runs.formatAt(runs, a)
    }
    fun setText(t: String) { runs = Runs.edit(runs, t, null) }
    fun copyFmtFrom(o: Para) { align = o.align }
}

/** Everything about a paragraph that an edit can change, as plain values (for undo). The picture is kept by reference. */
data class ParaSnap(val style: PStyle, val styleId: String?, val runs: List<Run>, val align: Int, val image: ImageBlock?, val frac: Float,
                    val table: TableSnap?, val before: Float?, val after: Float?, val line: Float?, val indent: Float,
                    val firstLine: Float, val pageBreak: Boolean, val level: Int = 0) {
    fun toPara(): Para = Para(style, runs).also { p ->
        p.styleId = styleId; p.align = align; p.image = image?.also { it.frac = frac }; p.table = table?.toTable()
        p.before = before; p.after = after; p.line = line; p.indent = indent; p.firstLine = firstLine; p.pageBreak = pageBreak; p.level = level
    }
}

fun Para.snap() = ParaSnap(style, styleId, runs, align, image, image?.frac ?: 0f, table?.snap(), before, after, line, indent, firstLine, pageBreak, level)

/** Multi-level lists: each level's label, and the numbers of numbered paragraphs (each level counts on its own, as in Word). */
object DocLists {
    const val MAX = 8
    fun isList(p: Para) = !p.isBlock && (p.style == PStyle.BULLET || p.style == PStyle.NUMBER)
    fun bullet(level: Int) = listOf("•", "◦", "▪")[level % 3]
    /** Word's default multi-level numbering: 1. a. i. repeating. */
    fun number(level: Int, n: Int): String = when (level % 3) { 0 -> "$n."; 1 -> alpha(n) + "."; else -> roman(n) + "." }
    fun label(p: Para, n: Int) = when (p.style) { PStyle.BULLET -> bullet(p.level); PStyle.NUMBER -> number(p.level, n); else -> "" }
    /** The number of each paragraph in [ps] (0 for paragraphs that are not numbered). A deeper item does not end its parent's list. */
    fun numbers(ps: List<Para>): IntArray {
        val out = IntArray(ps.size); val counters = IntArray(MAX + 1)
        for ((i, p) in ps.withIndex()) {
            if (!isList(p)) { counters.fill(0); continue }
            val l = p.level.coerceIn(0, MAX)
            for (k in l + 1..MAX) counters[k] = 0
            if (p.style == PStyle.NUMBER) { counters[l]++; out[i] = counters[l] } else counters[l] = 0
        }
        return out
    }
    fun alpha(n: Int): String { var x = n; val sb = StringBuilder(); while (x > 0) { sb.insert(0, 'a' + (x - 1) % 26); x = (x - 1) / 26 }; return sb.toString() }
    fun roman(n: Int): String {
        val v = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1); val r = arrayOf("m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i")
        var x = n; val sb = StringBuilder(); for (i in v.indices) while (x >= v[i]) { sb.append(r[i]); x -= v[i] }; return sb.toString()
    }
}

/**
 * Footnote marks and page fields. A footnote is marked in the text by its number in superscript digits (¹, ²³...), so editing the
 * text needs nothing special; [DocModel.footnotes] holds the notes in order. Header and footer text may contain {PAGE} and {PAGES}.
 */
object Notes {
    private const val SUP = "⁰¹²³⁴⁵⁶⁷⁸⁹"
    val MARK = Regex("[⁰¹²³⁴⁵⁶⁷⁸⁹]+")
    fun sup(n: Int) = n.toString().map { SUP[it - '0'] }.joinToString("")
    fun number(mark: String): Int = mark.map { SUP.indexOf(it) }.joinToString("").toIntOrNull() ?: 0
    const val PAGE = "{PAGE}"; const val PAGES = "{PAGES}"
    fun fields(text: String, page: Int, pages: Int) = text.replace(PAGE, page.toString()).replace(PAGES, pages.toString())
    /** Splits [text] into plain pieces and footnote marks of notes 1..[count] (other superscript digits stay text): (text, note) pairs. */
    fun split(text: String, count: Int): List<Pair<String, Int>> {
        if (count == 0) return listOf(text to 0)
        val out = ArrayList<Pair<String, Int>>(); var at = 0
        for (m in MARK.findAll(text)) {
            val n = number(m.value); if (n !in 1..count) continue
            if (m.range.first > at) out += text.substring(at, m.range.first) to 0
            out += m.value to n; at = m.range.last + 1
        }
        if (at < text.length || out.isEmpty()) out += text.substring(at) to 0
        return out
    }
}

/** A comment on a paragraph: who wrote it and when (ISO 8601 text, may be ""), what it says, and the words it is about ([quote]). */
class Comment(val author: String, val date: String, text: String, var para: Para?, val quote: String = "") {
    var text by mutableStateOf(text)
}

class DocModel(paras: List<Para> = listOf(Para()), looks: DocLooks = DocLooks.Default) {
    /** The document's style looks and page setup (page size and margins can be changed in the app). */
    var looks by mutableStateOf(looks)
    fun snapshot(): List<ParaSnap> = paras.map { it.snap() }
    fun restore(s: List<ParaSnap>) { paras.clear(); paras.addAll(s.map { it.toPara() }.ifEmpty { listOf(Para()) }) }

    val paras = mutableStateListOf<Para>().also { it.addAll(paras.ifEmpty { listOf(Para()) }) }
    /** Text at the top / bottom of every page ({PAGE} and {PAGES} are page numbers); "" for none. */
    var header by mutableStateOf("")
    var footer by mutableStateOf("")
    /** A different header and footer on the first page (Word's "Different first page"); "" leaves that page's blank. */
    var firstPage by mutableStateOf(false)
    var firstHeader by mutableStateOf("")
    var firstFooter by mutableStateOf("")
    /** Text printed large and faint, diagonally across every page (DRAFT, CONFIDENTIAL); "" for none. */
    var watermark by mutableStateOf("")
    /** The header / footer shown on page [n] (1-based). */
    fun headerOn(n: Int) = if (firstPage && n == 1) firstHeader else header
    fun footerOn(n: Int) = if (firstPage && n == 1) firstFooter else footer
    /** Comments, each on a paragraph of [paras]; a comment whose paragraph was deleted is dropped when saving. */
    val comments = mutableStateListOf<Comment>()
    /** Tracked changes found in the file (insertions and deletions) when it was opened. */
    var trackedChanges = 0
    /** Track Changes: edits are recorded as insertions and deletions until accepted or rejected. */
    var trackChanges by mutableStateOf(false)
    /** The author written on recorded changes. */
    var revAuthor = "Author"
    /** True while any paragraph has an insertion or deletion waiting to be accepted or rejected. */
    val hasRevisions get() = paras.any { p -> p.runs.any { it.rev != 0 } }
    /** Accepts (or rejects) every change, or only those in [only]. */
    fun resolveChanges(accept: Boolean, only: Para? = null) {
        for (p in paras) if ((only == null || p === only) && p.runs.any { it.rev != 0 }) p.runs = Runs.resolve(p.runs, accept)
    }
    /** A copy with every change accepted, for formats that cannot hold tracked changes. Comments stay on their paragraphs. */
    fun accepted(): DocModel {
        if (!hasRevisions) return this
        val copy = DocModel(snapshot().map { s -> s.copy(runs = Runs.resolve(s.runs, true)).toPara() }, looks)
        copy.header = header; copy.footer = footer; copy.firstPage = firstPage; copy.firstHeader = firstHeader; copy.firstFooter = firstFooter
        copy.watermark = watermark; copy.footnotes.addAll(footnotes)
        for (c in comments) copy.comments += Comment(c.author, c.date, c.text, paras.indexOfFirst { it === c.para }.let { copy.paras.getOrNull(it) }, c.quote)
        return copy
    }
    /** Footnote texts; note k is marked in the text as [Notes.sup] (k). */
    val footnotes = mutableStateListOf<String>()

    /** Adds a note and returns its mark, to be inserted where the cursor is. */
    fun addFootnote(text: String = ""): String { footnotes += text; return Notes.sup(footnotes.size) }

    /** Removes note [k] (1-based) and its mark; later notes and their marks move down by one. */
    fun removeFootnote(k: Int) {
        if (k !in 1..footnotes.size) return
        val count = footnotes.size
        footnotes.removeAt(k - 1)
        for (p in paras) {
            if (!Notes.MARK.containsMatchIn(p.text)) continue
            p.runs = Runs.norm(p.runs.map { r ->
                r.copy(text = Notes.split(r.text, count).joinToString("") { (t, n) -> when { n == 0 -> t; n == k -> ""; n > k -> Notes.sup(n - 1); else -> t } })
            })
        }
    }
    val wordCount get() = paras.sumOf { p -> (p.text + " " + (p.table?.plain() ?: "")).split(Regex("\\s+")).count { it.isNotBlank() } }
    /** Matches of [find] in the paragraphs' text; [matchCase] and [wholeWords] as in Word's Find options. */
    fun countMatches(find: String, matchCase: Boolean = false, wholeWords: Boolean = false): Int =
        Find.regex(find, matchCase, wholeWords)?.let { r -> paras.sumOf { r.findAll(it.text).count() } } ?: 0

    /** Replaces every match; formatting around each change is kept (Runs.edit). Returns how many were replaced. */
    fun replaceAll(find: String, replacement: String, matchCase: Boolean = false, wholeWords: Boolean = false): Int {
        val r = Find.regex(find, matchCase, wholeWords) ?: return 0
        var n = 0
        for (p in paras) { val c = r.findAll(p.text).count(); if (c > 0) { n += c; p.setText(r.replace(p.text, java.util.regex.Matcher.quoteReplacement(replacement))) } }
        return n
    }

    /** Every match in document order as (paragraph, start, end). */
    fun matches(find: String, matchCase: Boolean = false, wholeWords: Boolean = false): List<Triple<Int, Int, Int>> {
        val r = Find.regex(find, matchCase, wholeWords) ?: return emptyList()
        return paras.withIndex().flatMap { (i, p) -> r.findAll(p.text).map { Triple(i, it.range.first, it.range.last + 1) }.toList() }
    }

    /** Replaces one match (paragraph [para], [start] until [end]) with [replacement], keeping the formatting around it. */
    fun replaceAt(para: Int, start: Int, end: Int, replacement: String) {
        val p = paras.getOrNull(para) ?: return; val t = p.text
        if (start < 0 || end > t.length || start > end) return
        p.runs = Runs.edit(p.runs, t.substring(0, start) + replacement + t.substring(end), null)
    }

    /** Text-only view for formats without tables/images: table rows become tab-separated lines, images are left out. */
    fun flatText(): List<Para> = paras.flatMap { p ->
        val t = p.table
        when { t != null -> t.cells.map { r -> Para(PStyle.BODY, r.joinToString("\t")) }; p.image != null -> emptyList(); else -> listOf(p) }
    }
}

/**
 * Undo and redo for a document. [record] is called when edits settle (the editor calls it shortly after typing stops, and before
 * undo); it keeps the state before the change. Up to [limit] steps.
 */
class DocHistory(private val m: DocModel, private val limit: Int = 100) {
    /** The paragraphs and the page setup / styles (which the page setup dialog replaces as a whole). */
    private data class State(val paras: List<ParaSnap>, val looks: DocLooks)
    private fun state() = State(m.snapshot(), m.looks)
    private fun restore(s: State) { m.restore(s.paras); m.looks = s.looks }
    private val undos = ArrayDeque<State>()
    private val redos = ArrayDeque<State>()
    private var last: State = state()
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    private fun update() { canUndo = undos.isNotEmpty(); canRedo = redos.isNotEmpty() }

    fun record() {
        val now = state()
        if (now == last) return
        undos.addLast(last); while (undos.size > limit) undos.removeFirst()
        redos.clear(); last = now; update()
    }
    fun undo(): Boolean {
        record()
        val prev = undos.removeLastOrNull() ?: return false
        redos.addLast(last); restore(prev); last = prev; update(); return true
    }
    fun redo(): Boolean {
        val next = redos.removeLastOrNull() ?: return false
        undos.addLast(last); restore(next); last = next; update(); return true
    }
}

object Docx {
    /**
     * Tracked changes in the document tree: accepting keeps insertions and drops deletions, rejecting does the opposite (deleted
     * text comes back as ordinary text). Moves count as a deletion at the old place and an insertion at the new one.
     */
    private fun resolveChanges(n: Node, accept: Boolean) {
        val out = ArrayList<Node>()
        for (c in n.children) when (c.name) {
            "w:ins", "w:moveTo" -> if (accept) { resolveChanges(c, accept); out.addAll(c.children) }
            "w:del", "w:moveFrom" -> if (!accept) { resolveChanges(c, accept); out.addAll(c.children) }
            "w:delText" -> out += if (accept) c else Node("w:t", c.attrs).also { it.text = c.text }
            else -> { resolveChanges(c, accept); out += c }
        }
        n.children.clear(); n.children.addAll(out)
    }

    /** The runs of a paragraph in order, each with the hyperlink it sits in (a URL from the relationships, or "#bookmark"). */
    private fun linkedRuns(n: Node, link: String?, rels: Map<String, String>, rev: Int = 0): List<Triple<Node, String?, Int>> {
        val out = ArrayList<Triple<Node, String?, Int>>()
        for (c in n.children) when (c.name) {
            "w:r" -> out += Triple(c, link, rev)
            "w:hyperlink" -> out += linkedRuns(c, c.attr("r:id")?.let { rels[it] } ?: c.attr("w:anchor")?.let { "#$it" } ?: link, rels, rev)
            "w:ins", "w:moveTo" -> out += linkedRuns(c, link, rels, 1)
            "w:del", "w:moveFrom" -> out += linkedRuns(c, link, rels, 2)
            "w:pPr", "w:rPr" -> {}
            else -> out += linkedRuns(c, link, rels, rev)
        }
        return out
    }

    /** Word's named highlight colours, and a cell-style shading behind the text. */
    private val HIGHLIGHTS = mapOf("yellow" to 0xFFFFFF00, "green" to 0xFF00FF00, "cyan" to 0xFF00FFFF, "magenta" to 0xFFFF00FF, "blue" to 0xFF0000FF,
        "red" to 0xFFFF0000, "darkBlue" to 0xFF000080, "darkCyan" to 0xFF008080, "darkGreen" to 0xFF008000, "darkMagenta" to 0xFF800080,
        "darkRed" to 0xFF800000, "darkYellow" to 0xFF808000, "darkGray" to 0xFF808080, "lightGray" to 0xFFC0C0C0, "black" to 0xFF000000, "white" to 0xFFFFFFFF)
        .mapValues { it.value.toInt() }
    private fun highlightOf(rpr: Node?): Int {
        rpr?.child("w:highlight")?.attr("w:val")?.let { v -> HIGHLIGHTS[v]?.let { return it } }
        val fill = rpr?.child("w:shd")?.attr("w:fill") ?: return 0
        return if (fill.length == 6 && fill != "auto") runCatching { (0xFF000000L or fill.toLong(16)).toInt() }.getOrDefault(0) else 0
    }

    /** Reads a .docx; tracked changes are accepted, or rejected with [rejectChanges] (the document as it was before them). */
    fun read(input: InputStream, rejectChanges: Boolean = false, keepChanges: Boolean = false): DocModel {
        val z = readZip(input)
        val xml = z["word/document.xml"] ?: throw java.io.IOException("Not a .docx file")
        val body = parseXml(xml).child("w:body") ?: return DocModel()
        val rels = HashMap<String, String>()
        z["word/_rels/document.xml.rels"]?.let { r -> for (n in parseXml(r).all("Relationship")) { val id = n.attr("Id"); val t = n.attr("Target"); if (id != null && t != null) rels[id] = t } }
        val out = mutableListOf<Para>()
        val looks = DocxLooks(z)
        // Notes: footnotes and endnotes become footnotes numbered in the order they are referenced.
        fun noteTexts(part: String, tag: String): Map<String, String> = z[part]?.let { b -> parseXml(b).all(tag).filter { it.attr("w:type") == null }
            .associate { n -> (n.attr("w:id") ?: "") to n.all("w:p").joinToString("\n") { p -> p.all("w:t").joinToString("") { it.text } }.trim() } } ?: emptyMap()
        val footSrc = noteTexts("word/footnotes.xml", "w:footnote"); val endSrc = noteTexts("word/endnotes.xml", "w:endnote")
        val notes = ArrayList<String>()
        // Comments: their text from comments.xml; the paragraph and the words they cover from the markers in the body.
        class Src(val author: String, val date: String, val text: String)
        val commentSrc = z["word/comments.xml"]?.let { b -> parseXml(b).all("w:comment").associate { c ->
            (c.attr("w:id") ?: "") to Src(c.attr("w:author") ?: "", c.attr("w:date") ?: "", c.all("w:p").joinToString("\n") { p -> p.all("w:t").joinToString("") { it.text } }.trim()) } } ?: emptyMap()
        val anchorOf = HashMap<String, Node>(); val quoteOf = HashMap<String, StringBuilder>()
        if (commentSrc.isNotEmpty()) {
            val open = LinkedHashSet<String>()
            fun scan(n: Node, p: Node?) {
                for (c in n.children) when (c.name) {
                    "w:commentRangeStart" -> c.attr("w:id")?.let { id -> open += id; quoteOf.getOrPut(id) { StringBuilder() }; if (p != null) anchorOf.putIfAbsent(id, p) }
                    "w:commentRangeEnd" -> c.attr("w:id")?.let { open -= it }
                    "w:commentReference" -> c.attr("w:id")?.let { id -> if (p != null) anchorOf.putIfAbsent(id, p) }
                    "w:t" -> for (id in open) quoteOf[id]?.append(c.text)
                    "w:p" -> scan(c, c)
                    else -> scan(c, p)
                }
            }
            scan(body, null)
        }
        val paraOf = HashMap<Node, Para>()
        val tracked = body.all("w:ins").count() + body.all("w:del").count() + body.all("w:moveFrom").count() + body.all("w:moveTo").count()
        // Kept changes stay marked in the text (for the editor to accept or reject one by one); in tables they are accepted.
        var author: String? = null
        if (tracked > 0 && keepChanges && !rejectChanges) { author = (body.all("w:ins").firstOrNull() ?: body.all("w:del").firstOrNull())?.attr("w:author"); body.all("w:tbl").forEach { resolveChanges(it, true) } }
        else if (tracked > 0) resolveChanges(body, accept = !rejectChanges)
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
                sty == "title" || sty.startsWith("title_") -> PStyle.TITLE
                sty.startsWith("heading1") || sty == "h1" -> PStyle.H1
                sty == "subtitle" || sty.startsWith("subtitle_") -> PStyle.SUBTITLE
                sty.startsWith("heading2") || sty == "h2" -> PStyle.H2
                sty.startsWith("heading3") || sty == "h3" -> PStyle.H3
                sty.startsWith("heading") -> PStyle.H4
                sty.startsWith("htmlpreformatted") || sty == "code" || sty.startsWith("sourcecode") -> PStyle.CODE
                sty.contains("quote") -> PStyle.QUOTE
                sty.startsWith("listparagraph_") && list == null -> PStyle.BODY
                list != null -> list
                else -> PStyle.BODY
            }
            val runs = mutableListOf<Run>()
            var breakAfter = false
            for ((r, link, rev) in linkedRuns(p, null, rels)) {
                // Direct run formatting, on top of the run's character style (Strong, Emphasis, Hyperlink...).
                val rpr = r.child("w:rPr")
                val ch = looks.charLook(rpr?.child("w:rStyle")?.attr("w:val"), rpr)
                val sb = StringBuilder()
                for (c in r.children) when (c.name) {
                    "w:t", "w:delText" -> sb.append(c.text); "w:tab" -> sb.append('\t')
                    "w:br" -> if (c.attr("w:type") == "page") { if (sb.isEmpty() && runs.isEmpty()) breakNext = true else breakAfter = true } else sb.append('\n')
                    "w:cr" -> sb.append('\n')
                    "w:footnoteReference", "w:endnoteReference" -> {
                        val src = if (c.name == "w:footnoteReference") footSrc else endSrc
                        notes += src[c.attr("w:id")] ?: ""; sb.append(Notes.sup(notes.size))
                    }
                }
                if (sb.isNotEmpty()) runs += Run(sb.toString(), ch.bold == true, ch.italic == true, on(rpr?.child("w:u")),
                    size = ch.size ?: 0f, color = ch.color ?: 0, font = ch.font, strike = on(rpr?.child("w:strike")) || on(rpr?.child("w:dstrike")),
                    hl = highlightOf(rpr), va = when (rpr?.child("w:vertAlign")?.attr("w:val")) { "superscript" -> 1; "subscript" -> 2; else -> 0 }, link = link, rev = rev)
            }
            val img = imageOf(p)
            if (runs.isNotEmpty() || img == null) {
                if (runs.isEmpty() && img == null && breakNext && p.all("w:br").any { it.attr("w:type") == "page" }) return   // a paragraph that is only a page break
                val para = Para(style, Runs.norm(runs))
                if (style == PStyle.BULLET || style == PStyle.NUMBER) para.level = ((numPr?.child("w:ilvl")?.attr("w:val") ?: styleNum[sty]?.second)?.toIntOrNull() ?: 0).coerceIn(0, DocLists.MAX)
                para.styleId = styleRaw ?: looks.defaultId
                val look = looks.look(para.styleId)
                para.align = ppr?.child("w:jc")?.attr("w:val")?.let { looks.jc(it) } ?: look.align.takeIf { it >= 0 } ?: 0
                ppr?.child("w:spacing")?.let { sp -> sp.attr("w:before")?.toFloatOrNull()?.let { para.before = it / 20f }; sp.attr("w:after")?.toFloatOrNull()?.let { para.after = it / 20f }
                    if (sp.attr("w:lineRule").let { it == null || it == "auto" }) sp.attr("w:line")?.toFloatOrNull()?.let { para.line = (it / 240f).coerceIn(0.8f, 3f) } }
                ppr?.child("w:ind")?.let { ind -> (ind.attr("w:left") ?: ind.attr("w:start"))?.toFloatOrNull()?.let { para.indent = it / 20f }
                    ind.attr("w:firstLine")?.toFloatOrNull()?.let { para.firstLine = it / 20f }; ind.attr("w:hanging")?.toFloatOrNull()?.let { para.firstLine = -it / 20f } }
                if (breakNext || ppr?.child("w:pageBreakBefore")?.let { on(it) } == true) { para.pageBreak = true; breakNext = false }
                out += para
                paraOf[p] = para
            }
            if (img != null) out += Para().also { it.image = img; if (breakNext) { it.pageBreak = true; breakNext = false }; paraOf.putIfAbsent(p, it) }
            if (breakAfter) breakNext = true
        }
        fun table(t: Node) {
            // Each cell's paragraphs are read like body paragraphs (keeping their look), then taken back out of the body.
            val rich = HashMap<Int, List<Para>>()
            val keepBreak = breakNext
            val rows = t.kids("w:tr").mapIndexed { r, tr -> tr.kids("w:tc").mapIndexed { c, tc ->
                val n0 = out.size
                // Paragraphs anywhere in the cell: directly, in content controls (w:sdt) or in a nested table.
                fun inCell(n: Node) { for (k in n.children) when (k.name) { "w:p" -> para(k); "w:tcPr", "w:tblPr", "w:trPr", "w:sdtPr" -> {}; else -> inCell(k) } }
                inCell(tc)
                val ps = out.subList(n0, out.size).toList(); repeat(out.size - n0) { out.removeAt(out.size - 1) }
                if (ps.any { it.image == null && it.text.isNotEmpty() }) rich[TableData.richKey(r, c)] = ps
                TableData.richText(ps)
            }.toList() }.toList()
            breakNext = keepBreak
            val cols = rows.maxOfOrNull { it.size } ?: 0
            if (rows.isEmpty() || cols == 0) return
            // Lines: the table's own borders (or a "Grid" table style), unless every cell turns all four of its sides off.
            fun visible(side: Node?) = side != null && side.attr("w:val") !in setOf("nil", "none") && side.attr("w:sz") != "0"
            fun anyLine(b: Node?) = b != null && b.children.any { visible(it) }
            val tblPr = t.child("w:tblPr")
            val tableLines = tblPr?.child("w:tblBorders")?.let { anyLine(it) } ?: (tblPr?.child("w:tblStyle")?.attr("w:val")?.contains("Grid", ignoreCase = true) == true)
            val tcs = t.kids("w:tr").flatMap { it.kids("w:tc") }.toList()
            val cellsOff = tcs.isNotEmpty() && tcs.all { tc -> tc.child("w:tcPr")?.child("w:tcBorders")?.let { b -> listOf("w:top", "w:left", "w:bottom", "w:right").none { visible(b.child(it)) } } == true }
            val widths = t.child("w:tblGrid")?.kids("w:gridCol")?.mapNotNull { it.attr("w:w")?.toFloatOrNull() }?.toList()
            val tp = Para().also { it.table = TableData(rows.map { r -> r + List(cols - r.size) { "" } }, tableLines && !cellsOff, widths).also { td -> td.rich.putAll(rich) } }
            out += tp
            // Comments anchored inside the table belong to the table block.
            val inCells = rich.values.flatten().toHashSet()
            for (k in paraOf.keys.toList()) if (paraOf[k] in inCells) paraOf[k] = tp
        }
        fun walk(n: Node) {
            when (n.name) {
                "w:p" -> para(n); "w:tbl" -> table(n)
                "w:sectPr", "w:pPr", "w:tblPr" -> {}
                else -> n.children.forEach { walk(it) }
            }
        }
        body.children.forEach { walk(it) }
        return DocModel(out, looks.looks(looks::idFor)).also { m ->
            m.footnotes.addAll(notes)
            m.trackedChanges = tracked
            author?.let { m.revAuthor = it }
            for ((id, c) in commentSrc) {
                val para = anchorOf[id]?.let { paraOf[it] } ?: out.lastOrNull()
                m.comments += Comment(c.author, c.date, c.text, para, quoteOf[id]?.toString()?.trim().orEmpty())
            }
            // Header and footer of the (last) section: the default ones, else the first given.
            val sect = body.all("w:sectPr").lastOrNull()
            fun part(tag: String): String {
                val refs = sect?.kids(tag) ?: return ""
                val ref = refs.firstOrNull { it.attr("w:type") == "default" } ?: refs.firstOrNull { it.attr("w:type") != "first" } ?: return ""
                val target = rels[ref.attr("r:id")] ?: return ""
                val bytes = z[if (target.startsWith("/")) target.drop(1) else "word/" + target] ?: return ""
                return parseXml(bytes).all("w:p").map { fieldText(it) }.toList().joinToString("\n").trim()
            }
            fun partOf(tag: String, type: String): String? {
                val ref = sect?.kids(tag)?.firstOrNull { it.attr("w:type") == type } ?: return null
                val target = rels[ref.attr("r:id")] ?: return null
                val bytes = z[if (target.startsWith("/")) target.drop(1) else "word/" + target] ?: return null
                return parseXml(bytes).all("w:p").map { fieldText(it) }.toList().joinToString("\n").trim()
            }
            m.header = part("w:headerReference"); m.footer = part("w:footerReference")
            m.firstPage = sect?.child("w:titlePg")?.let { it.attr("w:val").let { v -> v == null || v == "1" || v == "true" || v == "on" } } == true
            if (m.firstPage) { m.firstHeader = partOf("w:headerReference", "first").orEmpty(); m.firstFooter = partOf("w:footerReference", "first").orEmpty() }
            // A watermark is a WordArt shape in a header: its text is the textpath's string.
            m.watermark = sect?.kids("w:headerReference")?.firstNotNullOfOrNull { ref ->
                rels[ref.attr("r:id")]?.let { t -> z[if (t.startsWith("/")) t.drop(1) else "word/" + t] }?.let { b -> runCatching { parseXml(b) }.getOrNull() }
                    ?.all("v:textpath")?.firstNotNullOfOrNull { it.attr("string")?.takeIf { s -> s.isNotBlank() } }
            }.orEmpty()
        }
    }

    /** A header / footer paragraph as text, with PAGE / NUMPAGES fields (simple or complex) as {PAGE} / {PAGES}. */
    private fun fieldText(p: Node): String {
        val sb = StringBuilder(); var inField = 0; var shown = true
        fun token(instr: String) = when (instr.trim().substringBefore(' ').uppercase()) { "PAGE" -> Notes.PAGE; "NUMPAGES", "SECTIONPAGES" -> Notes.PAGES; else -> null }
        fun walk(n: Node) {
            for (c in n.children) when (c.name) {
                "w:fldSimple" -> { val t = token(c.attr("w:instr") ?: ""); if (t != null) sb.append(t) else walk(c) }
                "w:fldChar" -> when (c.attr("w:fldCharType")) { "begin" -> { inField++; shown = false }; "end" -> { inField = (inField - 1).coerceAtLeast(0); shown = inField == 0 }; else -> {} }
                "w:instrText" -> token(c.text)?.let { sb.append(it) }
                "w:t" -> if (shown) sb.append(c.text)
                "w:tab" -> if (shown) sb.append('\t')
                else -> walk(c)
            }
        }
        walk(p); return sb.toString()
    }

    private const val TEXT_WIDTH_EMU = 5731510f // A4 with 1" margins

    private val stdIds = mapOf(PStyle.BODY to "Normal", PStyle.TITLE to "Title", PStyle.H1 to "Heading1", PStyle.H2 to "Heading2", PStyle.H3 to "Heading3",
        PStyle.SUBTITLE to "Subtitle", PStyle.H4 to "Heading4", PStyle.CODE to "HTMLPreformatted", PStyle.QUOTE to "Quote", PStyle.BULLET to "ListParagraph", PStyle.NUMBER to "ListParagraph")
    private val stdNames = mapOf("Normal" to "Normal", "Title" to "Title", "Heading1" to "heading 1", "Heading2" to "heading 2", "Heading3" to "heading 3",
        "Subtitle" to "Subtitle", "Heading4" to "heading 4", "HTMLPreformatted" to "HTML Preformatted", "Quote" to "Quote", "ListParagraph" to "List Paragraph")

    /** The style a paragraph is saved with: the file's own style while it still has that look, else the standard one for its app style. */
    private fun styleIdFor(m: DocModel, p: Para): String {
        val own = p.styleId
        val std = stdIds[p.style] ?: "Normal"
        if (own == null || !m.looks.byId.containsKey(own) || own in stdIds.values) return std
        // Body text keeps the file's own style; headings, titles, quotes and lists get the standard id as a prefix ("Heading1_P2"),
        // so the exact look is kept and Word / this app still read the paragraph as that kind.
        return if (p.style == PStyle.BODY) own else "${std}_$own"
    }

    private fun hex(c: Int) = "%06X".format(c and 0xFFFFFF)

    /** One paragraph style with every property of its look written out (so it looks the same whatever Word's defaults are). */
    private fun styleXml(id: String, name: String, l: Look, default: Boolean = false): String {
        val sb = StringBuilder("<w:style w:type=\"paragraph\"${if (default) " w:default=\"1\"" else ""} w:styleId=\"${esc(id)}\"><w:name w:val=\"${esc(name)}\"/>")
        if (!default) sb.append("<w:basedOn w:val=\"Normal\"/>")
        sb.append("<w:qFormat/><w:pPr><w:spacing w:before=\"${Math.round(l.before * 20)}\" w:after=\"${Math.round(l.after * 20)}\" w:line=\"${Math.round(l.line * 240)}\" w:lineRule=\"auto\"/>")
        if (l.contextual) sb.append("<w:contextualSpacing/>")
        if (l.ruleBelow != 0) sb.append("<w:pBdr><w:bottom w:val=\"single\" w:sz=\"8\" w:space=\"4\" w:color=\"${hex(l.ruleBelow)}\"/></w:pBdr>")
        when (l.align) { 1 -> sb.append("<w:jc w:val=\"center\"/>"); 2 -> sb.append("<w:jc w:val=\"right\"/>"); 3 -> sb.append("<w:jc w:val=\"both\"/>") }
        sb.append("</w:pPr><w:rPr><w:rFonts w:ascii=\"${esc(l.font)}\" w:hAnsi=\"${esc(l.font)}\" w:cs=\"${esc(l.font)}\"/>")
        sb.append(if (l.bold) "<w:b/>" else "<w:b w:val=\"0\"/>").append(if (l.italic) "<w:i/>" else "<w:i w:val=\"0\"/>")
        sb.append("<w:color w:val=\"${if (l.color != 0) hex(l.color) else "auto"}\"/><w:sz w:val=\"${Math.round(l.sizePt * 2)}\"/><w:szCs w:val=\"${Math.round(l.sizePt * 2)}\"/></w:rPr></w:style>")
        return sb.toString()
    }

    private fun stylesXml(m: DocModel): String {
        val lk = m.looks
        val body = lk.body
        val sb = StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">""")
        sb.append("<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"${esc(body.font)}\" w:hAnsi=\"${esc(body.font)}\" w:cs=\"${esc(body.font)}\"/><w:sz w:val=\"${Math.round(body.sizePt * 2)}\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr/></w:pPrDefault></w:docDefaults>")
        val written = HashSet<String>()
        for ((st, id) in stdIds) if (written.add(id)) sb.append(styleXml(id, stdNames[id]!!, lk.byStyle[st] ?: body, default = id == "Normal"))
        // The file's own styles that paragraphs still use (Subtitle, Intense Quote...), with their looks.
        for (p in m.paras) {
            val own = p.styleId ?: continue; val l = lk.byId[own] ?: continue
            val id = styleIdFor(m, p)
            if (id !in stdIds.values && written.add(id)) sb.append(styleXml(id, if (id == own) own else (stdNames[stdIds[p.style]] ?: own) + " ($own)", l))
        }
        return sb.append("</w:styles>").toString()
    }

    /** A run with its direct formatting; line breaks and tabs become w:br / w:tab. */
    /** A formatted paragraph inside a table cell: its style, alignment, spacing and runs (links and notes are written as text). */
    private fun cellParaXml(m: DocModel, p: Para): String {
        val sb = StringBuilder("<w:p><w:pPr><w:pStyle w:val=\"${esc(styleIdFor(m, p))}\"/>")
        if (p.before != null || p.after != null || p.line != null)
            sb.append("<w:spacing${p.before?.let { " w:before=\"${Math.round(it * 20)}\"" } ?: ""}${p.after?.let { " w:after=\"${Math.round(it * 20)}\"" } ?: ""}${p.line?.let { " w:line=\"${(it * 240).toInt()}\" w:lineRule=\"auto\"" } ?: ""}/>")
        if (p.indent != 0f) sb.append("<w:ind w:left=\"${(p.indent * 20).toInt()}\"/>")
        sb.append(when (p.align) { 1 -> "<w:jc w:val=\"center\"/>"; 2 -> "<w:jc w:val=\"right\"/>"; 3 -> "<w:jc w:val=\"both\"/>"; else -> "" })
        sb.append("</w:pPr>")
        for (r in p.runs) if (r.text.isNotEmpty()) sb.append(runXml(r.copy(link = null)))
        return sb.append("</w:p>").toString()
    }

    /** A run whose «Field» placeholders are written as MERGEFIELD fields (showing «Field», as Word does). */
    private fun fieldRunsXml(r: Run): String {
        if (!r.text.contains('«')) return runXml(r)
        val sb = StringBuilder(); var at = 0
        for (mr in MailMerge.FIELD.findAll(r.text)) {
            if (mr.range.first > at) sb.append(runXml(r.copy(text = r.text.substring(at, mr.range.first))))
            val name = mr.groupValues[1].trim()
            val q = if (name.contains(' ')) "&quot;${esc(name).replace("\"", "&quot;")}&quot;" else esc(name).replace("\"", "&quot;")
            sb.append("<w:fldSimple w:instr=\" MERGEFIELD $q \\* MERGEFORMAT \">${runXml(r.copy(text = mr.value))}</w:fldSimple>")
            at = mr.range.last + 1
        }
        if (at < r.text.length) sb.append(runXml(r.copy(text = r.text.substring(at))))
        return sb.toString()
    }

    private fun runXml(r: Run): String {
        val pr = StringBuilder()
        r.font?.let { pr.append("<w:rFonts w:ascii=\"${esc(it)}\" w:hAnsi=\"${esc(it)}\" w:cs=\"${esc(it)}\"/>") }
        if (r.b) pr.append("<w:b/>"); if (r.i) pr.append("<w:i/>"); if (r.strike) pr.append("<w:strike/>")
        if (r.color != 0) pr.append("<w:color w:val=\"${hex(r.color)}\"/>")
        if (r.size > 0f) pr.append("<w:sz w:val=\"${(r.size * 2).toInt()}\"/><w:szCs w:val=\"${(r.size * 2).toInt()}\"/>")
        if (r.u) pr.append("<w:u w:val=\"single\"/>")
        if (r.hl != 0) pr.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"${hex(r.hl)}\"/>")
        if (r.va != 0) pr.append("<w:vertAlign w:val=\"${if (r.va == 1) "superscript" else "subscript"}\"/>")
        val body = StringBuilder()
        val parts = r.text.split('\n')
        parts.forEachIndexed { k, line ->
            line.split('\t').forEachIndexed { t, seg -> if (t > 0) body.append("<w:tab/>"); if (seg.isNotEmpty()) body.append("<w:t xml:space=\"preserve\">${esc(seg)}</w:t>") }
            if (k < parts.lastIndex) body.append("<w:br/>")
        }
        return "<w:r><w:rPr>$pr</w:rPr>$body</w:r>"
    }

    private fun imageXml(im: ImageBlock, n: Int): String {
        val cx = (im.frac * TEXT_WIDTH_EMU).toLong(); val cy = cx * im.hPx / im.wPx
        return "<w:p><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"$cx\" cy=\"$cy\"/><wp:docPr id=\"$n\" name=\"Picture $n\"/>" +
            "<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
            "<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:nvPicPr><pic:cNvPr id=\"$n\" name=\"image$n.${im.ext}\"/><pic:cNvPicPr/></pic:nvPicPr>" +
            "<pic:blipFill><a:blip r:embed=\"rIdImg$n\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
            "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>" +
            "</a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"
    }

    private fun tableXml(t: TableData, textWidthPt: Float = 451.3f, cellPara: (Para) -> String = { "" }): String {
        // Word's "Table Grid": full text width, 0.5 pt black lines, no paragraph spacing inside cells.
        val total = Math.round(textWidthPt * 20)
        val cols = t.colCount.coerceAtLeast(1); val ws = t.fractions().map { Math.round(it * total) }
        val line = if (t.borders) "w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"000000\"" else "w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\""
        val sb = StringBuilder("<w:tbl><w:tblPr><w:tblW w:w=\"$total\" w:type=\"dxa\"/><w:tblBorders>")
        for (side in listOf("top", "left", "bottom", "right", "insideH", "insideV")) sb.append("<w:$side $line/>")
        sb.append("</w:tblBorders><w:tblCellMar><w:left w:w=\"100\" w:type=\"dxa\"/><w:right w:w=\"100\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr><w:tblGrid>")
        for (c in 0 until cols) sb.append("<w:gridCol w:w=\"${ws.getOrElse(c) { total / cols }}\"/>")
        sb.append("</w:tblGrid>")
        for (row in t.cells) {
            sb.append("<w:tr>")
            for (c in 0 until cols) {
                val text = row.getOrElse(c) { "" }
                sb.append("<w:tc><w:tcPr><w:tcW w:w=\"${ws.getOrElse(c) { total / cols }}\" w:type=\"dxa\"/></w:tcPr>")
                val rp = t.richAt(t.cells.indexOf(row), c)
                if (rp != null) rp.filter { it.image == null && it.table == null }.forEach { sb.append(cellPara(it)) }
                else for (ln in text.split("\n")) sb.append("<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/></w:pPr><w:r><w:t xml:space=\"preserve\">${esc(ln)}</w:t></w:r></w:p>")
                sb.append("</w:tc>")
            }
            sb.append("</w:tr>")
        }
        return sb.append("</w:tbl>").toString()
    }

    /** A header / footer as WordprocessingML paragraphs: centred lines, {PAGE} / {PAGES} as fields. */
    private fun hfXml(tag: String, text: String, watermark: String = ""): String {
        val tok = Regex("\\{PAGES?}")
        val ps = text.split("\n").joinToString("") { line ->
            val parts = tok.split(line); val toks = tok.findAll(line).map { it.value }.toList()
            "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr>" + parts.indices.joinToString("") { k ->
                (if (parts[k].isNotEmpty()) "<w:r><w:t xml:space=\"preserve\">${esc(parts[k])}</w:t></w:r>" else "") +
                    (toks.getOrNull(k)?.let { "<w:fldSimple w:instr=\" ${if (it == Notes.PAGE) "PAGE" else "NUMPAGES"} \"><w:r><w:t>1</w:t></w:r></w:fldSimple>" } ?: "")
            } + "</w:p>"
        }
        val mark = if (watermark.isBlank()) "" else watermarkXml(watermark)
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:$tag xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
            "xmlns:v=\"urn:schemas-microsoft-com:vml\" xmlns:o=\"urn:schemas-microsoft-com:office:office\">$mark$ps</w:$tag>"
    }

    /** Word's text watermark: a WordArt shape behind the text, silver and half transparent, at 315° across the page. */
    private fun watermarkXml(text: String): String {
        val f = listOf("sum #0 0 10800", "prod #0 2 1", "sum 21600 0 @1", "sum 0 0 @2", "sum 21600 0 @3", "if @0 @3 0", "if @0 21600 @1", "if @0 0 @2",
            "if @0 @4 21600", "mid @5 @6", "mid @8 @5", "mid @7 @8", "mid @6 @7", "sum @6 0 @5").joinToString("") { "<v:f eqn=\"$it\"/>" }
        val w = (text.length * 52).coerceIn(150, 468)
        return "<w:p><w:pPr><w:pStyle w:val=\"Header\"/></w:pPr><w:r><w:pict>" +
            "<v:shapetype id=\"_x0000_t136\" coordsize=\"21600,21600\" o:spt=\"136\" adj=\"10800\" path=\"m@7,l@8,m@5,21600l@6,21600e\"><v:formulas>$f</v:formulas>" +
            "<v:path textpathok=\"t\" o:connecttype=\"custom\" o:connectlocs=\"@9,0;@10,10800;@11,21600;@12,10800\" o:connectangles=\"270,180,90,0\"/><v:textpath on=\"t\" fitshape=\"t\"/>" +
            "<o:lock v:ext=\"edit\" text=\"t\" shapetype=\"t\"/></v:shapetype>" +
            "<v:shape id=\"PowerPlusWaterMarkObject\" o:spid=\"_x0000_s2049\" type=\"#_x0000_t136\" style=\"position:absolute;margin-left:0;margin-top:0;width:${w}pt;height:${w / 4}pt;rotation:315;z-index:-251657216;" +
            "mso-position-horizontal:center;mso-position-horizontal-relative:margin;mso-position-vertical:center;mso-position-vertical-relative:margin\" o:allowincell=\"f\" fillcolor=\"silver\" stroked=\"f\">" +
            "<v:fill opacity=\".5\"/><v:textpath style=\"font-family:&quot;Calibri&quot;;font-size:1pt\" string=\"${esc(text)}\"/></v:shape></w:pict></w:r></w:p>"
    }

    fun write(m: DocModel, out: OutputStream) {
        val images = m.paras.mapNotNull { it.image }
        // External links get a relationship each (rIdLink1...); "#name" links point at a bookmark inside the document.
        val links = m.paras.flatMap { p -> p.runs.mapNotNull { it.link } }.filter { !it.startsWith("#") }.distinct()
        val hasHeader = m.header.isNotBlank() || m.watermark.isNotBlank(); val hasFooter = m.footer.isNotBlank(); val notes = m.footnotes.toList()
        // With "different first page" the first page gets its own parts, written even when blank so it really is blank.
        val first = m.firstPage
        val comments = m.comments.filter { c -> m.paras.any { it === c.para } }
        var revId = 0
        val revDate = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()
        ZipOutputStream(out).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="png" ContentType="image/png"/><Default Extension="jpeg" ContentType="image/jpeg"/><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/><Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/>${if (hasHeader) "<Override PartName=\"/word/header1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml\"/>" else ""}${if (hasFooter) "<Override PartName=\"/word/footer1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml\"/>" else ""}${if (first) "<Override PartName=\"/word/header2.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml\"/><Override PartName=\"/word/footer2.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml\"/>" else ""}${if (notes.isNotEmpty()) "<Override PartName=\"/word/footnotes.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.footnotes+xml\"/>" else ""}${if (comments.isNotEmpty()) "<Override PartName=\"/word/comments.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.comments+xml\"/>" else ""}</Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            put("word/_rels/document.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering" Target="numbering.xml"/>${images.mapIndexed { k, im -> "<Relationship Id=\"rIdImg${k + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/image${k + 1}.${im.ext}\"/>" }.joinToString("")}${if (hasHeader) "<Relationship Id=\"rIdHdr\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/header\" Target=\"header1.xml\"/>" else ""}${if (hasFooter) "<Relationship Id=\"rIdFtr\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer\" Target=\"footer1.xml\"/>" else ""}${if (first) "<Relationship Id=\"rIdHdr1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/header\" Target=\"header2.xml\"/><Relationship Id=\"rIdFtr1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer\" Target=\"footer2.xml\"/>" else ""}${if (notes.isNotEmpty()) "<Relationship Id=\"rIdNotes\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/footnotes\" Target=\"footnotes.xml\"/>" else ""}${if (comments.isNotEmpty()) "<Relationship Id=\"rIdComments\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/comments\" Target=\"comments.xml\"/>" else ""}${links.mapIndexed { k, l -> "<Relationship Id=\"rIdLink${k + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink\" Target=\"${esc(l)}\" TargetMode=\"External\"/>" }.joinToString("")}</Relationships>""")
            if (comments.isNotEmpty()) put("word/comments.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:comments xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
                comments.mapIndexed { k, c -> "<w:comment w:id=\"$k\" w:author=\"${esc(c.author)}\"${if (c.date.isNotBlank()) " w:date=\"${esc(c.date)}\"" else ""} w:initials=\"${esc(c.author.split(' ').filter { it.isNotEmpty() }.joinToString("") { it.take(1) }.take(3))}\">" +
                    c.text.split("\n").joinToString("") { "<w:p><w:r><w:t xml:space=\"preserve\">${esc(it)}</w:t></w:r></w:p>" } + "</w:comment>" }.joinToString("") + "</w:comments>")
            if (hasHeader) put("word/header1.xml", hfXml("hdr", m.header, m.watermark))
            if (hasFooter) put("word/footer1.xml", hfXml("ftr", m.footer))
            if (first) { put("word/header2.xml", hfXml("hdr", m.firstHeader, m.watermark)); put("word/footer2.xml", hfXml("ftr", m.firstFooter)) }
            if (notes.isNotEmpty()) put("word/footnotes.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:footnotes xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
                "<w:footnote w:type=\"separator\" w:id=\"-1\"><w:p><w:r><w:separator/></w:r></w:p></w:footnote><w:footnote w:type=\"continuationSeparator\" w:id=\"0\"><w:p><w:r><w:continuationSeparator/></w:r></w:p></w:footnote>" +
                notes.mapIndexed { k, t -> "<w:footnote w:id=\"${k + 1}\"><w:p><w:pPr><w:spacing w:after=\"0\"/></w:pPr><w:r><w:rPr><w:vertAlign w:val=\"superscript\"/></w:rPr><w:footnoteRef/></w:r><w:r><w:t xml:space=\"preserve\"> ${esc(t)}</w:t></w:r></w:p></w:footnote>" }.joinToString("") + "</w:footnotes>")
            put("word/styles.xml", stylesXml(m))
            put("word/numbering.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">${(0..DocLists.MAX).joinToString("", "<w:abstractNum w:abstractNumId=\"0\"><w:multiLevelType w:val=\"hybridMultilevel\"/>", "</w:abstractNum>") { l -> "<w:lvl w:ilvl=\"$l\"><w:start w:val=\"1\"/><w:numFmt w:val=\"bullet\"/><w:lvlText w:val=\"${DocLists.bullet(l)}\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"${720 + 360 * l}\" w:hanging=\"360\"/></w:pPr></w:lvl>" }}${(0..DocLists.MAX).joinToString("", "<w:abstractNum w:abstractNumId=\"1\"><w:multiLevelType w:val=\"hybridMultilevel\"/>", "</w:abstractNum>") { l -> "<w:lvl w:ilvl=\"$l\"><w:start w:val=\"1\"/><w:numFmt w:val=\"${listOf("decimal", "lowerLetter", "lowerRoman")[l % 3]}\"/><w:lvlText w:val=\"%${l + 1}.\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"${720 + 360 * l}\" w:hanging=\"360\"/></w:pPr></w:lvl>" }}<w:num w:numId="1"><w:abstractNumId w:val="0"/></w:num><w:num w:numId="2"><w:abstractNumId w:val="1"/></w:num></w:numbering>""")
            val sb = StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><w:body>""")
            images.forEachIndexed { k, im -> z.putNextEntry(ZipEntry("word/media/image${k + 1}.${im.ext}")); z.write(im.bytes); z.closeEntry() }
            for (p in m.paras) {
                val im = p.image; val tb = p.table
                if (im != null) { sb.append(imageXml(im, images.indexOf(im) + 1)); continue }
                if (tb != null) { sb.append(tableXml(tb, m.looks.page.textWidth) { cp -> cellParaXml(m, cp) }); continue }
                sb.append("<w:p><w:pPr>")
                sb.append("<w:pStyle w:val=\"${esc(styleIdFor(m, p))}\"/>")
                when (p.style) {
                    PStyle.BULLET -> sb.append("<w:numPr><w:ilvl w:val=\"${p.level.coerceIn(0, DocLists.MAX)}\"/><w:numId w:val=\"1\"/></w:numPr>")
                    PStyle.NUMBER -> sb.append("<w:numPr><w:ilvl w:val=\"${p.level.coerceIn(0, DocLists.MAX)}\"/><w:numId w:val=\"2\"/></w:numPr>")
                    else -> {}
                }
                if (p.pageBreak) sb.append("<w:pageBreakBefore/>")
                if (p.before != null || p.after != null || p.line != null)
                    sb.append("<w:spacing${p.before?.let { " w:before=\"${Math.round(it * 20)}\"" } ?: ""}${p.after?.let { " w:after=\"${Math.round(it * 20)}\"" } ?: ""}${p.line?.let { " w:line=\"${(it * 240).toInt()}\" w:lineRule=\"auto\"" } ?: ""}/>")
                if (p.indent != 0f || p.firstLine != 0f)
                    sb.append("<w:ind w:left=\"${(p.indent * 20).toInt()}\"${if (p.firstLine > 0) " w:firstLine=\"${(p.firstLine * 20).toInt()}\"" else if (p.firstLine < 0) " w:hanging=\"${(-p.firstLine * 20).toInt()}\"" else ""}/>")
                sb.append(when (p.align) { 1 -> "<w:jc w:val=\"center\"/>"; 2 -> "<w:jc w:val=\"right\"/>"; 3 -> "<w:jc w:val=\"both\"/>"; else -> "" })
                sb.append("</w:pPr>")
                // A comment covers its whole paragraph (the file's own range is not kept when the text is edited here).
                val mine = comments.withIndex().filter { it.value.para === p }.map { it.index }
                for (k in mine) sb.append("<w:commentRangeStart w:id=\"$k\"/>")
                var openLink: String? = null
                fun linkTo(l: String?) {
                    if (l == openLink) return
                    if (openLink != null) sb.append("</w:hyperlink>")
                    if (l != null) sb.append(if (l.startsWith("#")) "<w:hyperlink w:anchor=\"${esc(l.drop(1))}\">" else "<w:hyperlink r:id=\"rIdLink${links.indexOf(l) + 1}\" w:history=\"1\">")
                    openLink = l
                }
                for (r in p.runs) if (r.text.isNotEmpty()) for ((t, n) in Notes.split(r.text, notes.size)) {
                    linkTo(if (n == 0) r.link else null)
                    if (n == 0 && r.rev != 0 && t.isNotEmpty()) {
                        // A tracked change: Word's w:ins / w:del around the run, deleted text as w:delText.
                        revId++
                        val attrs = "w:id=\"${1000 + revId}\" w:author=\"${esc(m.revAuthor)}\" w:date=\"$revDate\""
                        if (r.rev == 1) sb.append("<w:ins $attrs>${runXml(r.copy(text = t))}</w:ins>")
                        else sb.append("<w:del $attrs>${runXml(r.copy(text = t)).replace("<w:t ", "<w:delText ").replace("</w:t>", "</w:delText>")}</w:del>")
                    }
                    else if (n == 0) { if (t.isNotEmpty()) sb.append(fieldRunsXml(r.copy(text = t))) }
                    else sb.append("<w:r><w:rPr><w:vertAlign w:val=\"superscript\"/></w:rPr><w:footnoteReference w:id=\"$n\"/></w:r>")
                }
                linkTo(null)
                for (k in mine) sb.append("<w:commentRangeEnd w:id=\"$k\"/><w:r><w:commentReference w:id=\"$k\"/></w:r>")
                sb.append("</w:p>")
            }
            if (m.paras.lastOrNull()?.table != null) sb.append("<w:p/>")
            val pg = m.looks.page
            fun tw(v: Float) = Math.round(v * 20)
            sb.append("<w:sectPr>${if (hasHeader) "<w:headerReference w:type=\"default\" r:id=\"rIdHdr\"/>" else ""}${if (hasFooter) "<w:footerReference w:type=\"default\" r:id=\"rIdFtr\"/>" else ""}${if (first) "<w:headerReference w:type=\"first\" r:id=\"rIdHdr1\"/><w:footerReference w:type=\"first\" r:id=\"rIdFtr1\"/>" else ""}<w:pgSz w:w=\"${tw(pg.wPt)}\" w:h=\"${tw(pg.hPt)}\"${if (pg.wPt > pg.hPt) " w:orient=\"landscape\"" else ""}/><w:pgMar w:top=\"${tw(pg.top)}\" w:right=\"${tw(pg.right)}\" w:bottom=\"${tw(pg.bottom)}\" w:left=\"${tw(pg.left)}\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>${if (pg.cols > 1) "<w:cols w:num=\"${pg.cols}\" w:space=\"${tw(pg.colGap)}\"/>" else ""}${if (first) "<w:titlePg/>" else ""}</w:sectPr></w:body></w:document>")
            put("word/document.xml", sb.toString())
        }
    }

    fun readText(input: InputStream, markdown: Boolean): DocModel {
        val lines = Formats.decodeText(input.readBytes()).removePrefix("\uFEFF").split("\n").map { it.trimEnd('\r') }
        if (!markdown) return DocModel(lines.map { Para(PStyle.BODY, it) })
        val out = ArrayList<Para>()
        // Footnote definitions "[^1]: text" (anywhere) become footnotes; "[^1]" in the text becomes the mark ¹.
        val defs = HashMap<Int, String>()
        val defRe = Regex("^\\[\\^(\\d+)]:\\s?(.*)$")
        // Nested list items are indented: a tab or 2+ spaces per level (4 is usual; 2 is common too).
        fun mdLevel(line: String): Int { val ws = line.takeWhile { it == ' ' || it == '\t' }; val cols = ws.sumOf { if (it == '\t') 4 else 1 }; return (if (cols >= 4 || cols == 0) cols / 4 else cols / 2).coerceIn(0, DocLists.MAX) }
        var k = 0
        while (k < lines.size) {
            val l = lines[k]
            if (l.trimStart().startsWith("```") || l.trimStart().startsWith("~~~")) {   // a fenced code block: each line a Code paragraph, as written
                val fence = l.trimStart().take(3); k++
                while (k < lines.size && !lines[k].trimStart().startsWith(fence)) { out += Para(PStyle.CODE, lines[k]); k++ }
                k++; continue
            }
            val def = defRe.matchEntire(l.trim())
            if (def != null) { def.groupValues[1].toIntOrNull()?.let { defs[it] = def.groupValues[2] }; k++; continue }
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
                Regex("^#{4,6} .*").matches(t) -> Para(PStyle.H4, mdInline(t.substringAfter(' ')))
                t.startsWith("### ") -> Para(PStyle.H3, mdInline(t.drop(4)))
                t.startsWith("## ") -> Para(PStyle.H2, mdInline(t.drop(3)))
                t.startsWith("# ") -> Para(PStyle.H1, mdInline(t.drop(2)))
                t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ") -> Para(PStyle.BULLET, mdInline(t.drop(2).removePrefix("[ ] ").removePrefix("[x] "))).also { it.level = mdLevel(l) }
                t.startsWith("> ") -> Para(PStyle.QUOTE, mdInline(t.drop(2)))
                Regex("^\\d+[.)] .*").matches(t) -> Para(PStyle.NUMBER, mdInline(t.substringAfter(' '))).also { it.level = mdLevel(l) }
                else -> Para(PStyle.BODY, mdInline(t))
            }
        }
        return DocModel(out).also { m -> if (defs.isNotEmpty()) m.footnotes.addAll((1..defs.keys.max()).map { defs[it] ?: "" }) }
    }

    private val FOOTREF = Regex("^\\[\\^(\\d+)]")

    /** Inline Markdown: **bold** / __bold__, *italic* / _italic_, ~~strike~~, `code` and [links](url) become formatted runs. */
    internal fun mdInline(s: String): List<Run> {
        val out = ArrayList<Run>(); val sb = StringBuilder(); var b = false; var i = false; var st = false; var link: String? = null; var k = 0
        fun flush() { if (sb.isNotEmpty()) { out += Run(sb.toString(), b, i, strike = st, link = link); sb.clear() } }
        while (k < s.length) {
            val c = s[k]
            when {
                c == '\\' && k + 1 < s.length -> { sb.append(s[k + 1]); k += 2 }
                (s.startsWith("**", k) || s.startsWith("__", k)) -> { flush(); b = !b; k += 2 }
                s.startsWith("~~", k) -> { flush(); st = !st; k += 2 }
                c == '*' || (c == '_' && ((k == 0 || !s[k - 1].isLetterOrDigit()) || (k + 1 >= s.length || !s[k + 1].isLetterOrDigit()))) -> { flush(); i = !i; k++ }
                c == '`' -> { val e = s.indexOf('`', k + 1); if (e > k) { sb.append(s, k + 1, e); k = e + 1 } else { sb.append(c); k++ } }
                c == '[' && FOOTREF.find(s.substring(k)) != null -> {
                    val mt = FOOTREF.find(s.substring(k))!!; sb.append(Notes.sup(mt.groupValues[1].toInt())); k += mt.value.length
                }
                c == '[' -> {
                    val close = s.indexOf("](", k); val end = if (close > 0) s.indexOf(')', close) else -1
                    if (close > k && end > close) {
                        flush(); val url = s.substring(close + 2, end).trim()
                        out += mdInline(s.substring(k + 1, close)).map { it.copy(link = url.ifEmpty { null }) }; k = end + 1
                    } else { sb.append(c); k++ }
                }
                else -> { sb.append(c); k++ }
            }
        }
        flush()
        return Runs.norm(out)
    }

    fun toMarkdown(m0: DocModel): String {
        val m = m0.accepted()
        // Blocks are separated by a blank line (otherwise Markdown joins consecutive lines into one paragraph); list items stay together.
        val kept = m.paras.filter { it.image == null }
        val sb = StringBuilder(); var n = 0
        val mdNums = DocLists.numbers(m.paras)
        kept.forEachIndexed { idx, p ->
            val prevCode = idx > 0 && kept[idx - 1].style == PStyle.CODE && kept[idx - 1].table == null
            val isCode = p.style == PStyle.CODE && p.table == null
            if (prevCode && !isCode) sb.append("\n```")
            val tight = idx > 0 && (DocLists.isList(p) && DocLists.isList(kept[idx - 1]) || isCode && prevCode)
            if (idx > 0) sb.append(if (tight) "\n" else "\n\n")
            // Consecutive Code paragraphs are one fenced block, written as they are (no escaping inside a fence).
            if (isCode) { if (!prevCode) sb.append("```\n"); sb.append(p.text); if (idx == kept.lastIndex) sb.append("\n```"); return@forEachIndexed }
            val t = p.table
            if (t != null) {
                fun cell(x: String) = x.replace("\n", " ").replace("|", "\\|")
                val rows = t.cells.map { r -> "| " + r.joinToString(" | ") { cell(it) } + " |" }
                sb.append((listOf(rows.first(), "|" + " --- |".repeat(t.colCount)) + rows.drop(1)).joinToString("\n")); n = 0; return@forEachIndexed
            }
            n = if (p.style == PStyle.NUMBER) mdNums[m.paras.indexOf(p)] else 0
            // Markdown characters in the text are escaped (mdInline reads a backslash-escaped character literally): unescaped, "2*3" came back as "23" with
            // an italic run (EditingFeaturesTest.markdownKeepsLiteralAsterisksAndUnderscores).
            val txt = p.runs.joinToString("") { r -> var x = r.text.replace(Regex("[\\\\*_`\\[~]")) { "\\" + it.value }
                if (x.isBlank()) x else { if (r.i) x = "*$x*"; if (r.b) x = "**$x**"; if (r.strike) x = "~~$x~~"; r.link?.let { x = "[$x]($it)" }; x } }
                .let { x -> Notes.split(x, m.footnotes.size).joinToString("") { (t, n) -> if (n == 0) t else "[^$n]" } }
                // A line that starts like a heading, list, quote or table would come back as one: escape that first character.
                .let { x -> val lead = x.length - x.trimStart().length; val y = x.substring(lead)
                    when {
                        y.isNotEmpty() && y[0] in "#->+|" -> x.substring(0, lead) + "\\" + y
                        Regex("^\\d+[.)](\\s.*)?$").matches(y) -> x.substring(0, lead) + y.replaceFirst(Regex("^(\\d+)([.)])"), "$1\\\\$2")
                        else -> x
                    } }
            sb.append(when (p.style) {
                PStyle.TITLE, PStyle.H1 -> "# $txt"; PStyle.H2 -> "## $txt"; PStyle.H3 -> "### $txt"; PStyle.H4 -> "#### $txt"; PStyle.SUBTITLE -> "*$txt*"
                PStyle.BULLET -> "    ".repeat(p.level) + "- $txt"; PStyle.NUMBER -> "    ".repeat(p.level) + "$n. $txt"; PStyle.QUOTE -> "> $txt"; else -> txt
            })
        }
        m.footnotes.forEachIndexed { i, t -> sb.append(if (i == 0) "\n\n" else "\n").append("[^${i + 1}]: ").append(t) }
        return sb.append("\n").toString()
    }

    fun toPlain(m0: DocModel) = m0.accepted().let { m -> m.flatText().joinToString("\n") { it.text } +
        (if (m.footnotes.isEmpty()) "" else "\n\n" + m.footnotes.mapIndexed { i, t -> "${Notes.sup(i + 1)} $t" }.joinToString("\n")) }
}
