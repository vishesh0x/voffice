package `in`.visheshraghuvanshi.voffice.office

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

fun colName(c: Int): String { var n = c + 1; val sb = StringBuilder(); while (n > 0) { val r = (n - 1) % 26; sb.insert(0, 'A' + r); n = (n - 1) / 26 }; return sb.toString() }
fun colIndex(s: String): Int { var n = 0; for (ch in s) n = n * 26 + (ch - 'A' + 1); return n - 1 }
fun cellKey(r: Int, c: Int): Long = (r.toLong() shl 20) or c.toLong()
fun refName(r: Int, c: Int) = colName(c) + (r + 1)
private val RefRe = Regex("^\\$?([A-Z]{1,3})\\$?(\\d{1,7})$")
fun parseRef(s: String): Pair<Int, Int>? = RefRe.matchEntire(s.uppercase())?.let { (it.groupValues[2].toInt() - 1) to colIndex(it.groupValues[1]) }

class SheetErr(val code: String) { override fun toString() = code }

/** Cell appearance: number format (0 General, 1 "0.00", 2 percent, 3 "#,##0", 4 "#,##0.00"), alignment (0 auto, 1 left, 2 centre, 3 right), fill as ARGB (0 = none). */
data class CellFmt(val bold: Boolean = false, val italic: Boolean = false, val align: Int = 0, val num: Int = 0, val fill: Int = 0,
                   val underline: Boolean = false, /** text colour, ARGB; 0 = automatic */ val color: Int = 0) {
    val plain get() = this == CellFmt()
}

/** A chart over a cell range. [type]: 0 column, 1 line, 2 pie. With several columns the first one holds the category labels. */
/** An AutoFilter over columns [c1]..[c2] with its header on [row]; [cols] maps a filtered column to its allowed shown texts ("" = empty). */
data class AutoFilter(val row: Int, val c1: Int, val c2: Int, val cols: Map<Int, Set<String>> = emptyMap())

data class ChartSpec(val type: Int, val r1: Int, val c1: Int, val r2: Int, val c2: Int, val header: Boolean, val title: String = "") {
    val range get() = "${refName(r1, c1)}:${refName(r2, c2)}"
}

class ChartData(val categories: List<String>, val series: List<Pair<String, List<Double>>>)

class SheetSnap(val cells: Map<Long, String>, val fmts: Map<Long, CellFmt>, val merges: List<Merge> = emptyList(), val cond: List<CondRule> = emptyList(), val validations: List<Validation> = emptyList())

fun fmtNum(v: Double, code: Int): String = when (code) {
    1 -> "%.2f".format(java.util.Locale.US, v)
    2 -> "%.0f%%".format(java.util.Locale.US, v * 100)
    3 -> "%,.0f".format(java.util.Locale.US, v)
    4 -> "%,.2f".format(java.util.Locale.US, v)
    5 -> dateText(v) ?: fmt(v)
    else -> fmt(v)
}

/** A day number (day 0 = 1899-12-30, as in Excel and LibreOffice) as "YYYY-MM-DD"; null outside year 1900..9999. Same as numfmt.rs. */
fun dateText(v: Double): String? {
    if (v.isNaN() || v < 0 || v > 2_958_465) return null
    val d = java.time.LocalDate.of(1899, 12, 30).plusDays(kotlin.math.floor(v).toLong())
    return "%04d-%02d-%02d".format(java.util.Locale.US, d.year, d.monthValue, d.dayOfMonth)
}

/**
 * A conditional format: cells in r1..r2 × c1..c2 whose value meets the condition are drawn with [fill] / [color] (ARGB, 0 = unchanged)
 * and [bold]. Same rule as sheet.rs CondRule; the first matching rule of a sheet wins.
 */
data class CondRule(val r1: Int, val c1: Int, val r2: Int, val c2: Int, val op: Int, val v1: String = "", val v2: String = "",
                    val fill: Int = 0, val color: Int = 0, val bold: Boolean = false) {
    fun covers(r: Int, c: Int) = r in r1..r2 && c in c1..c2
    companion object {
        const val GT = 0; const val LT = 1; const val GE = 2; const val LE = 3; const val EQ = 4; const val NE = 5
        const val BETWEEN = 6; const val NOT_BETWEEN = 7; const val CONTAINS = 8; const val BLANK = 9; const val NOT_BLANK = 10
        /** Whether a cell with [value] (shown as [shown]) meets [op]. Empty cells only meet the blank rules; comparisons of text are
         *  case-insensitive, and an operand that is a formula (=…) is kept for the file but never matches here. */
        fun meets(op: Int, v1: String, v2: String, value: Any, shown: String): Boolean {
            if (op == BLANK) return shown.isBlank()
            if (op == NOT_BLANK) return shown.isNotBlank()
            if (shown.isEmpty()) return false
            if (op == CONTAINS) return v1.isNotEmpty() && shown.contains(v1, ignoreCase = true)
            if (v1.startsWith("=") || (op >= BETWEEN && v2.startsWith("="))) return false
            val n = value as? Double; val a = v1.trim().toDoubleOrNull(); val b = v2.trim().toDoubleOrNull()
            return when (op) {
                EQ -> if (n != null && a != null) n == a else shown.equals(v1, ignoreCase = true)
                NE -> if (n != null && a != null) n != a else !shown.equals(v1, ignoreCase = true)
                else -> {
                    if (n == null || a == null) return false
                    when (op) {
                        GT -> n > a; LT -> n < a; GE -> n >= a; LE -> n <= a
                        BETWEEN -> b != null && n >= minOf(a, b) && n <= maxOf(a, b)
                        NOT_BETWEEN -> b != null && (n < minOf(a, b) || n > maxOf(a, b))
                        else -> false
                    }
                }
            }
        }
    }
}

/**
 * Data validation on r1..r2 × c1..c2 (same as sheet.rs Validation). A list offers [items], or the cells of the range in [v1]
 * ("=$F$1:$F$3"); the other kinds compare the entry (a whole number, any number, or the text's length) with [op] against v1 / v2.
 */
data class Validation(val r1: Int, val c1: Int, val r2: Int, val c2: Int, val kind: Int, val op: Int = CondRule.BETWEEN, val v1: String = "",
                      val v2: String = "", val items: List<String> = emptyList(), val allowBlank: Boolean = true,
                      val errorTitle: String = "", val error: String = "") {
    fun covers(r: Int, c: Int) = r in r1..r2 && c in c1..c2
    companion object {
        const val LIST = 0; const val WHOLE = 1; const val DECIMAL = 2; const val TEXT_LENGTH = 3
        /** Whether [n] meets [op] against [a] (and [b]); bounds given as formulas cannot be checked here and pass. */
        fun compare(op: Int, n: Double, a: String, b: String): Boolean {
            val x = a.trim().toDoubleOrNull() ?: return true
            val y = b.trim().toDoubleOrNull()
            return when (op) {
                CondRule.GT -> n > x; CondRule.LT -> n < x; CondRule.GE -> n >= x; CondRule.LE -> n <= x
                CondRule.EQ -> n == x; CondRule.NE -> n != x
                CondRule.BETWEEN -> y == null || n in minOf(x, y)..maxOf(x, y)
                CondRule.NOT_BETWEEN -> y == null || n !in minOf(x, y)..maxOf(x, y)
                else -> true
            }
        }
    }
}

/** A merged range r1..r2 × c1..c2 (inclusive). */
data class Merge(val r1: Int, val c1: Int, val r2: Int, val c2: Int) {
    fun overlaps(o: Merge) = r1 <= o.r2 && o.r1 <= r2 && c1 <= o.c2 && o.c1 <= c2
}

/** Raw cell text (formulas start with '=') + a small formula engine. */
class Sheet(var name: String) {
    val cells = mutableStateMapOf<Long, String>()
    val fmts = mutableStateMapOf<Long, CellFmt>()
    val charts = mutableStateListOf<ChartSpec>()
    /** Column widths that are not the default, in characters (Excel's unit); the grid and the files use them. */
    val colWidths = mutableStateMapOf<Int, Float>()
    /** Rows at the top and columns at the left that stay in view while scrolling. */
    var freezeRows by androidx.compose.runtime.mutableIntStateOf(0)
    var freezeCols by androidx.compose.runtime.mutableIntStateOf(0)
    /** AutoFilter: rows below its header row show only when they match every filtered column (same rule as sheet.rs). */
    var filter by androidx.compose.runtime.mutableStateOf<AutoFilter?>(null)
    /** Conditional formats; the first rule that covers a cell and whose condition it meets decides its look. */
    val cond = mutableStateListOf<CondRule>()
    /** The conditional format that applies to (r, c), if any. */
    fun condFor(r: Int, c: Int): CondRule? {
        if (cond.isEmpty()) return null
        val hits = cond.filter { it.covers(r, c) }
        if (hits.isEmpty()) return null
        val v = value(r, c); val shown = shown(r, c)
        return hits.firstOrNull { CondRule.meets(it.op, it.v1, it.v2, v, shown) }
    }
    /** Data validations: lists to pick from and limits on what can be typed. */
    val validations = mutableStateListOf<Validation>()
    fun validationFor(r: Int, c: Int): Validation? = validations.firstOrNull { it.covers(r, c) }
    /** The choices of a list validation: its items, or the shown values of its range on this sheet (empty cells and repeats left out). */
    fun choices(v: Validation): List<String> {
        if (v.items.isNotEmpty()) return v.items
        val ref = v.v1.removePrefix("=").replace("$", "")
        if ('!' in ref) return emptyList()   // a list on another sheet: the sheet does not see the workbook
        val parts = ref.split(':'); val a = parts[0]; val b = parts.getOrElse(1) { parts[0] }
        val p = parseRef(a) ?: return emptyList(); val q = parseRef(b) ?: return emptyList()
        val out = LinkedHashSet<String>()
        for (r in minOf(p.first, q.first)..minOf(maxOf(p.first, q.first), minOf(p.first, q.first) + 999))
            for (c in minOf(p.second, q.second)..maxOf(p.second, q.second)) shown(r, c).takeIf { it.isNotBlank() }?.let { out += it }
        return out.toList()
    }
    /** The validation that refuses [text] in (r, c), or null when it is allowed. Clearing a cell and formulas are always allowed. */
    fun refusal(r: Int, c: Int, text: String): Validation? {
        val v = validationFor(r, c) ?: return null
        val t = text.trim()
        if (t.isEmpty() || t.startsWith("=")) return null
        val ok = when (v.kind) {
            Validation.LIST -> choices(v).let { ch -> ch.isEmpty() || ch.any { it.equals(t, ignoreCase = true) } }
            Validation.WHOLE -> t.toDoubleOrNull()?.let { n -> n == Math.floor(n) && Validation.compare(v.op, n, v.v1, v.v2) } ?: false
            Validation.DECIMAL -> t.toDoubleOrNull()?.let { n -> Validation.compare(v.op, n, v.v1, v.v2) } ?: false
            else -> Validation.compare(v.op, t.length.toDouble(), v.v1, v.v2)
        }
        return if (ok) null else v
    }
    /** Merged ranges: the top-left cell holds the value and is drawn over the whole range (same as sheet.rs). */
    val merges = mutableStateListOf<Merge>()
    /** The merged range whose top-left cell is (r, c), if any. */
    fun mergeAt(r: Int, c: Int): Merge? = merges.firstOrNull { it.r1 == r && it.c1 == c }
    /** The merged range that covers (r, c), anchor included. */
    fun mergeCovering(r: Int, c: Int): Merge? = merges.firstOrNull { r in it.r1..it.r2 && c in it.c1..it.c2 }
    /** Merges r1..r2 × c1..c2, replacing ranges it overlaps; the values of the other cells stay (hidden), as Excel keeps the top-left. */
    fun merge(r1: Int, c1: Int, r2: Int, c2: Int) {
        val m = Merge(minOf(r1, r2), minOf(c1, c2), maxOf(r1, r2), maxOf(c1, c2))
        merges.removeAll { it.overlaps(m) }
        if (m.r1 != m.r2 || m.c1 != m.c2) merges += m
    }
    fun unmerge(r: Int, c: Int) { mergeCovering(r, c)?.let { merges.remove(it) } }
    fun rowVisible(r: Int): Boolean { val f = filter ?: return true; return r <= f.row || r >= rows || f.cols.all { (c, allowed) -> shown(r, c) in allowed } }   // rows below the data stay shown
    fun fmtOf(r: Int, c: Int) = fmts[cellKey(r, c)] ?: CellFmt()
    /** How (r, c) is drawn: its own format with a matching conditional format's fill, text colour and bold on top. */
    fun lookOf(r: Int, c: Int): CellFmt {
        val f = fmtOf(r, c); val k = condFor(r, c) ?: return f
        return f.copy(fill = if (k.fill != 0) k.fill else f.fill, color = if (k.color != 0) k.color else f.color, bold = f.bold || k.bold)
    }
    fun setFmt(r: Int, c: Int, f: CellFmt) { if (f.plain) fmts.remove(cellKey(r, c)) else fmts[cellKey(r, c)] = f }
    /** Text as shown in the grid (applies the number format to numbers). */
    fun shown(r: Int, c: Int): String { val v = value(r, c); return if (v is Double) fmtNum(v, fmtOf(r, c).num) else fmt(v) }
    fun chartData(spec: ChartSpec): ChartData {
        val first = spec.r1 + if (spec.header) 1 else 0
        val multi = spec.c2 > spec.c1
        val serCols = if (multi) (spec.c1 + 1..spec.c2).toList() else listOf(spec.c1)
        val cats = (first..spec.r2).map { r -> if (multi) shown(r, spec.c1) else "${r - first + 1}" }
        val series = serCols.mapIndexed { k, c ->
            (if (spec.header) shown(spec.r1, c).ifBlank { "Series ${k + 1}" } else "Series ${k + 1}") to (first..spec.r2).map { r -> (value(r, c) as? Double) ?: 0.0 }
        }
        return ChartData(cats, series)
    }
    fun raw(r: Int, c: Int) = cells[cellKey(r, c)] ?: ""
    fun set(r: Int, c: Int, v: String) { if (v.isEmpty()) cells.remove(cellKey(r, c)) else cells[cellKey(r, c)] = v; changed() }
    val rows get() = (cells.keys.maxOfOrNull { (it shr 20).toInt() } ?: -1) + 1
    val cols get() = (cells.keys.maxOfOrNull { (it and 0xFFFFF).toInt() } ?: -1) + 1

    // Evaluation cache. Formula values are memoised until the next change to any cell ([changed]); cycles are found with the set of
    // cells being evaluated, so a long but legitimate chain (a running total down 1,000 rows) is not mistaken for one. The first
    // evaluation after a change visits formula cells in row-major order, so chains that point up or left resolve one level deep.
    // MAX_DEPTH only guards the stack against long chains that point down or right. Same rules as rust/core/src/sheet.rs.
    private val memo = HashMap<Long, Any>()
    private val evaluating = HashSet<Long>()
    private var warm = false
    /** The workbook this sheet belongs to, for references to other sheets ("Sales!B2"); set by [Workbook]. */
    var book: Workbook? = null
    private fun forget() { memo.clear(); warm = false }
    // Formulas on other sheets may read this one: a change clears the whole workbook's cache.
    private fun changed() { book?.sheets?.forEach { it.forget() } ?: forget() }
    /** Drops cached values (after a sheet is added, renamed or removed, references by name may resolve differently). */
    fun changedAll() = changed()

    /** Evaluated value: Double, String, Boolean or SheetErr. */
    fun value(r: Int, c: Int): Any { synchronized(this) {
        val t = raw(r, c)   // always read the cell: this read is what makes Compose recompose after an edit
        if (!t.startsWith("=")) return literal(t)
        val depth = DEPTH.get()
        if (!warm && depth == 0) warmUp()
        val k = cellKey(r, c)
        memo[k]?.let { return it }
        if (k in evaluating || depth >= MAX_DEPTH) return SheetErr("#CIRC!")
        evaluating += k; DEPTH.set(depth + 1)
        val v = try { Parser(t.substring(1), this).run() } catch (e: SheetErrEx) { SheetErr(e.code) } catch (e: Exception) { SheetErr("#ERR!") } catch (e: StackOverflowError) { SheetErr("#ERR!") }
            finally { DEPTH.set(depth); evaluating -= k }
        memo[k] = v
        return v
    } }

    private fun literal(t: String): Any = t.toDoubleOrNull() ?: when (t.lowercase()) { "true" -> true; "false" -> false; else -> t }

    private fun warmUp() {
        warm = true
        val formulas = cells.entries.filter { it.value.startsWith("=") }.map { it.key }.sortedWith(compareBy({ it shr 20 }, { it and 0xFFFFF }))
        for (k in formulas) value((k shr 20).toInt(), (k and 0xFFFFF).toInt())
    }
    fun display(r: Int, c: Int): String = fmt(value(r, c))

    // Structural edits keep formulas pointing at the same cells, as spreadsheets do: references at or after the change move, a range
    // grows or shrinks when the change falls inside it, a reference to a deleted cell becomes #REF!. Charts move the same way.
    fun insertRow(at: Int) = shift(rowAt = at, delta = 1)
    fun deleteRow(at: Int) = shift(rowAt = at, delta = -1)
    fun insertCol(at: Int) = shift(colAt = at, delta = 1)
    fun deleteCol(at: Int) = shift(colAt = at, delta = -1)
    private fun shift(rowAt: Int = -1, colAt: Int = -1, delta: Int) {
        val byRow = rowAt >= 0; val at = if (byRow) rowAt else colAt
        fun move(r: Int, c: Int): Pair<Int, Int>? {
            val v = if (byRow) r else c
            val nv = when { delta > 0 && v >= at -> v + 1; delta < 0 && v == at -> return null; delta < 0 && v > at -> v - 1; else -> v }
            return if (byRow) nv to c else r to nv
        }
        // a range [a, b] on the moving axis: insert pushes the ends at or after `at`; delete pulls ends after `at` and the end at `at`
        fun span(a: Int, b: Int): Pair<Int, Int>? = if (delta > 0) (if (a >= at) a + 1 else a) to (if (b >= at) b + 1 else b)
            else { val na = if (a > at) a - 1 else a; val nb = if (b >= at) b - 1 else b; if (nb < na) null else na to nb }
        val old = cells.toMap(); cells.clear()
        for ((k, v) in old) {
            val nk = move((k shr 20).toInt(), (k and 0xFFFFF).toInt()) ?: continue
            cells[cellKey(nk.first, nk.second)] = if (v.startsWith("=")) FormulaRefs.rewrite(v) { r1, c1, r2, c2 ->
                if (byRow) span(r1, r2)?.let { (a, b) -> intArrayOf(a, c1, b, c2) } else span(c1, c2)?.let { (a, b) -> intArrayOf(r1, a, r2, b) }
            } else v
        }
        val oldF = fmts.toMap(); fmts.clear()
        for ((k, v) in oldF) move((k shr 20).toInt(), (k and 0xFFFFF).toInt())?.let { fmts[cellKey(it.first, it.second)] = v }
        val oldC = charts.toList(); charts.clear()
        for (ch in oldC) {
            val moved = if (byRow) span(ch.r1, ch.r2)?.let { (a, b) -> ch.copy(r1 = a, r2 = b) } else span(ch.c1, ch.c2)?.let { (a, b) -> ch.copy(c1 = a, c2 = b) }
            moved?.let { charts += it }
        }
        val oldV = validations.toList(); validations.clear()
        for (v in oldV) (if (byRow) span(v.r1, v.r2)?.let { (a, b) -> v.copy(r1 = a, r2 = b) } else span(v.c1, v.c2)?.let { (a, b) -> v.copy(c1 = a, c2 = b) })?.let { validations += it }
        val oldCf = cond.toList(); cond.clear()   // conditional formats grow, shrink and move with their range (as in sheet.rs)
        for (cr in oldCf) (if (byRow) span(cr.r1, cr.r2)?.let { (a, b) -> cr.copy(r1 = a, r2 = b) } else span(cr.c1, cr.c2)?.let { (a, b) -> cr.copy(c1 = a, c2 = b) })?.let { cond += it }
        filter?.let { f ->   // the filter moves with its header row / columns (as in sheet.rs)
            fun mv(v: Int, at: Int): Int? = if (delta > 0) (if (v >= at) v + 1 else v) else if (v == at) null else if (v > at) v - 1 else v
            filter = if (rowAt >= 0) mv(f.row, rowAt)?.let { f.copy(row = it) }
            else {
                val cols = f.cols.mapNotNull { (c, v) -> mv(c, colAt)?.let { it to v } }.toMap()
                val a = mv(f.c1, colAt) ?: if (f.c1 < f.c2) f.c1 else null
                val b = mv(f.c2, colAt) ?: if (f.c2 > f.c1) f.c2 - 1 else null
                if (a != null && b != null && a <= b) f.copy(c1 = a, c2 = b, cols = cols) else null
            }
        }
        val oldM = merges.toList(); merges.clear()   // merged ranges move like ranges in formulas; one left with a single cell goes
        for (m in oldM) {
            val n = if (byRow) span(m.r1, m.r2)?.let { (a, b) -> m.copy(r1 = a, r2 = b) } else span(m.c1, m.c2)?.let { (a, b) -> m.copy(c1 = a, c2 = b) }
            if (n != null && (n.r1 != n.r2 || n.c1 != n.c2)) merges += n
        }
        if (colAt >= 0) {   // column widths move with their columns; a deleted column's width goes (as in sheet.rs)
            val old = colWidths.toMap(); colWidths.clear()
            for ((c, w) in old) { val nc = if (delta > 0) (if (c >= colAt) c + 1 else c) else if (c == colAt) -1 else if (c > colAt) c - 1 else c; if (nc >= 0) colWidths[nc] = w }
        }
        changed()
    }
    /**
     * Sorts data rows by a column (header row 0 stays when [header]). Rows are compared by their evaluated values (numbers before
     * text, text case-insensitively) and move whole: values, formats, and formulas, whose relative references move with their row
     * (=B2*C2 on row 2 becomes =B5*C5 on row 5); $-anchored references stay.
     */
    fun sortBy(col: Int, asc: Boolean, header: Boolean) {
        val n = rows; val start = if (header) 1 else 0
        if (n - start < 2) return
        val nCols = cols
        class Row(val r: Int, val key: Any, val raw: List<String>, val fmt: List<CellFmt?>)
        val data = (start until n).map { r -> Row(r, value(r, col), (0 until nCols).map { c -> raw(r, c) }, (0 until nCols).map { c -> fmts[cellKey(r, c)] }) }
        fun cmp(x: Any, y: Any): Int = when {
            x is Double && y is Double -> x.compareTo(y)
            x is Double -> -1; y is Double -> 1
            else -> fmt(x).compareTo(fmt(y), ignoreCase = true)
        }
        fun blank(x: Any) = x is String && x.isEmpty()
        // Blank keys go last in both directions; the sort is stable, so equal keys keep their order.
        val sorted = data.sortedWith { a, b -> when { blank(a.key) != blank(b.key) -> if (blank(a.key)) 1 else -1; else -> { val c = cmp(a.key, b.key); if (asc) c else -c } } }
        sorted.forEachIndexed { i, row ->
            val target = start + i; val d = target - row.r
            for (c in 0 until nCols) {
                val v = row.raw[c]
                val k = cellKey(target, c)
                if (v.isEmpty()) cells.remove(k) else cells[k] = if (v.startsWith("=") && d != 0) FormulaRefs.offsetRows(v, d) else v
                row.fmt[c]?.let { fmts[k] = it } ?: fmts.remove(k)
            }
        }
        changed()
    }
    fun snapshot() = SheetSnap(cells.toMap(), fmts.toMap(), merges.toList(), cond.toList(), validations.toList())
    fun restore(s: SheetSnap) { cells.clear(); cells.putAll(s.cells); fmts.clear(); fmts.putAll(s.fmts); merges.clear(); merges.addAll(s.merges); cond.clear(); cond.addAll(s.cond); validations.clear(); validations.addAll(s.validations); changed() }

    companion object {
        /** Deepest chain of not-yet-evaluated formulas followed at once (stack guard, see [value]). */
        const val MAX_DEPTH = 256
        /** Formulas being evaluated on this thread, across all sheets (a chain through several sheets is one chain). */
        private val DEPTH: ThreadLocal<Int> = ThreadLocal.withInitial { 0 }
    }
}

/** Sheets of one file. Sheets that do not belong to a workbook yet join this one (a temporary one-sheet copy for export does not take them). */
class Workbook(val sheets: MutableList<Sheet>) {
    init { sheets.forEach { if (it.book == null) it.book = this } }
    /** The sheet called [name] (without case), or null. */
    fun sheet(name: String): Sheet? = sheets.firstOrNull { it.name.equals(name, ignoreCase = true) }
    fun addSheet(s: Sheet): Sheet { s.book = this; sheets.add(s); return s }
    /** Removes sheet [i] (a workbook keeps at least one sheet). */
    fun removeSheet(i: Int): Boolean { if (sheets.size <= 1 || i !in sheets.indices) return false; sheets.removeAt(i).book = null; sheets.forEach { it.changedAll() }; return true }
    /** A copy of sheet [i] (cells, formats, widths, merges, freeze, filter, charts) inserted after it, named "Name (2)". */
    fun duplicateSheet(i: Int): Sheet? {
        val src = sheets.getOrNull(i) ?: return null
        var k = 2; while (sheet("${src.name} ($k)") != null) k++
        val c = Sheet("${src.name} ($k)").also { it.book = this }
        c.cells.putAll(src.cells); c.fmts.putAll(src.fmts); c.colWidths.putAll(src.colWidths); c.merges.addAll(src.merges); c.charts.addAll(src.charts); c.cond.addAll(src.cond); c.validations.addAll(src.validations)
        c.freezeRows = src.freezeRows; c.freezeCols = src.freezeCols; c.filter = src.filter
        sheets.add(i + 1, c); return c
    }
    /**
     * Renames [s] and rewrites every formula in the workbook that refers to it ("=Data!B2", "='Old name'!A1:B3"), as other
     * spreadsheets do, so renaming never turns references into errors. Text inside quoted strings is left alone.
     */
    fun renameSheet(s: Sheet, name: String) {
        val old = s.name; val new = name.trim()
        if (old == new) return
        s.name = new
        for (sh in sheets) {
            val edits = sh.cells.filterValues { it.startsWith("=") }.mapValues { (_, f) -> renameSheetRefs(f, old, new) }.filter { (k, f) -> sh.cells[k] != f }
            sh.cells.putAll(edits)
        }
        sheets.forEach { it.changedAll() }
    }
    /** A sheet name is usable when it is not empty, has no []:*?/\ and no other sheet has it. */
    fun nameOk(name: String, except: Sheet? = null) = name.isNotBlank() && name.length <= 31 && name.none { it in "[]:*?/\\" } && sheets.none { it !== except && it.name.equals(name.trim(), ignoreCase = true) }
}

/** How a sheet name is written in a formula: bare when it is a plain word, otherwise in single quotes with ' doubled. */
fun sheetRefName(name: String): String =
    if (Regex("[A-Za-z_][A-Za-z0-9_.]*").matches(name) && !Regex("[A-Za-z]{1,3}[0-9]+").matches(name)) name else "'" + name.replace("'", "''") + "'"

/** [f] with references to sheet [old] (any case, quoted or bare, followed by "!") pointing at [new] instead. */
fun renameSheetRefs(f: String, old: String, new: String): String {
    val out = StringBuilder(f.length + 8); var i = 0
    while (i < f.length) {
        val ch = f[i]
        when {
            ch == '"' -> { val j = f.indexOf('"', i + 1).let { if (it < 0) f.length else it + 1 }; out.append(f, i, j); i = j }
            ch == '\'' -> {
                var j = i + 1; val nm = StringBuilder()
                while (j < f.length) { if (f[j] == '\'') { if (j + 1 < f.length && f[j + 1] == '\'') { nm.append('\''); j += 2; continue } else break }; nm.append(f[j]); j++ }
                val end = (j + 1).coerceAtMost(f.length)
                if (end < f.length && f[end] == '!' && nm.toString().equals(old, ignoreCase = true)) out.append(sheetRefName(new)) else out.append(f, i, end)
                i = end
            }
            ch.isLetter() || ch == '_' -> {
                var j = i; while (j < f.length && (f[j].isLetterOrDigit() || f[j] == '_' || f[j] == '.')) j++
                val word = f.substring(i, j)
                if (j < f.length && f[j] == '!' && word.equals(old, ignoreCase = true)) out.append(sheetRefName(new)) else out.append(word)
                i = j
            }
            else -> { out.append(ch); i++ }
        }
    }
    return out.toString()
}

/** Cells of [s] whose text (the formula for formula cells) contains [q], ignoring case, row by row. */
fun findCells(s: Sheet, q: String): List<Pair<Int, Int>> {
    if (q.isEmpty()) return emptyList()
    return s.cells.entries.filter { it.value.contains(q, ignoreCase = true) || s.shown((it.key shr 20).toInt(), (it.key and 0xFFFFF).toInt()).contains(q, ignoreCase = true) }
        .map { (it.key shr 20).toInt() to (it.key and 0xFFFFF).toInt() }.sortedWith(compareBy({ it.first }, { it.second }))
}

/** Replaces [q] (ignoring case, literally) with [with] in every cell's text; returns how many cells changed. */
fun replaceCells(s: Sheet, q: String, with: String): Int {
    if (q.isEmpty()) return 0
    val rx = Regex(Regex.escape(q), RegexOption.IGNORE_CASE)
    var n = 0
    for ((k, v) in s.cells.entries.toList()) { val nv = rx.replace(v, Regex.escapeReplacement(with)); if (nv != v) { s.set((k shr 20).toInt(), (k and 0xFFFFF).toInt(), nv); n++ } }
    return n
}

fun fmt(v: Any): String = when (v) {
    is Double -> if (v == v.toLong().toDouble() && kotlin.math.abs(v) < 1e15) v.toLong().toString() else "%.10g".format(v).trimEnd('0').trimEnd('.').let { if (it.contains('e')) v.toString() else it }
    is Boolean -> if (v) "TRUE" else "FALSE"
    else -> v.toString()
}

class SheetErrEx(val code: String) : Exception(code)

private class Parser(val s: String, val sheet: Sheet) {
    var i = 0
    fun run(): Any { val v = cmp(); ws(); if (i < s.length) throw SheetErrEx("#ERR!"); if (v is Grid) throw SheetErrEx("#VALUE!"); return if (v === Blank) 0.0 else v }
    fun ws() { while (i < s.length && s[i] == ' ') i++ }
    fun peek(vararg ops: String): String? { ws(); return ops.firstOrNull { s.startsWith(it, i) } }
    fun num(v: Any?): Double = when (v) {
        is Double -> v; is Boolean -> if (v) 1.0 else 0.0
        is String -> if (v.isEmpty()) 0.0 else v.toDoubleOrNull() ?: throw SheetErrEx("#VALUE!")
        is SheetErr -> throw SheetErrEx(v.code); null, Blank -> 0.0; else -> throw SheetErrEx("#VALUE!")
    }
    fun str(v: Any?): String = if (v is SheetErr) throw SheetErrEx(v.code) else if (v is Grid) throw SheetErrEx("#VALUE!") else if (v == null) "" else fmt(v)
    fun cmp(): Any {
        var l = cat()
        while (true) {
            val op = peek("<>", "<=", ">=", "=", "<", ">") ?: return l
            i += op.length; val r = cat()
            // An empty cell is 0 next to a number, FALSE next to TRUE / FALSE and "" next to text (A1="" is TRUE for an empty A1).
            fun side(v: Any, o: Any): Any = if (v !== Blank) v else when (o) { is Double -> 0.0; is Boolean -> false; else -> "" }
            val a = side(l, r); val b = side(r, l)
            val c = if (a is Double && b is Double) a.compareTo(b) else if (a is Boolean && b is Boolean) a.compareTo(b) else str(a).compareTo(str(b), true)
            l = when (op) { "=" -> c == 0; "<>" -> c != 0; "<" -> c < 0; ">" -> c > 0; "<=" -> c <= 0; else -> c >= 0 }
        }
    }
    fun cat(): Any { var l = add(); while (peek("&") != null) { i++; l = str(l) + str(add()) }; return l }
    fun add(): Any { var l = mul(); while (true) { val op = peek("+", "-") ?: return l; i++; val r = mul(); l = if (op == "+") num(l) + num(r) else num(l) - num(r) } }
    fun mul(): Any { var l = pow(); while (true) { val op = peek("*", "/") ?: return l; i++; val r = pow()
        l = if (op == "*") num(l) * num(r) else { val d = num(r); if (d == 0.0) throw SheetErrEx("#DIV/0!"); num(l) / d } } }
    fun pow(): Any { var l = unary(); while (peek("^") != null) { i++; l = num(l).pow(num(unary())) }; return l }
    /** Brackets, signs and function calls nested deeper than spreadsheets allow (Excel: 64) are an error, not a stack overflow. */
    private var nest = 0
    fun unary(): Any {
        if (++nest > 128) throw SheetErrEx("#ERR!")
        try { ws(); if (peek("-") != null) { i++; return -num(unary()) }; if (peek("+") != null) { i++; return unary() }; return prim() } finally { nest-- }
    }
    fun prim(): Any {
        ws()
        if (i >= s.length) throw SheetErrEx("#ERR!")
        val ch = s[i]
        if (ch == '(') { i++; val v = cmp(); ws(); if (peek(")") == null) throw SheetErrEx("#ERR!"); i++; return v }
        if (ch == '"') { val j = s.indexOf('"', i + 1); if (j < 0) throw SheetErrEx("#ERR!"); val t = s.substring(i + 1, j); i = j + 1; return t }
        if (ch.isDigit() || ch == '.') { val st = i; while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (i < s.length && (s[i] == 'e' || s[i] == 'E') && i + 1 < s.length && (s[i + 1].isDigit() || s[i + 1] == '-')) { i += 2; while (i < s.length && s[i].isDigit()) i++ }
            return s.substring(st, i).toDouble() }
        if (ch == '\'') {   // 'Sheet name'!A1
            val sb = StringBuilder(); i++
            while (true) {
                if (i >= s.length) throw SheetErrEx("#ERR!")
                if (s[i] == '\'') { if (i + 1 < s.length && s[i + 1] == '\'') { sb.append('\''); i += 2; continue }; i++; break }
                sb.append(s[i]); i++
            }
            if (i >= s.length || s[i] != '!') throw SheetErrEx("#ERR!")
            i++; return sheetRef(sb.toString())
        }
        if (ch.isLetter() || ch == '$') {
            val st = i; while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '$' || s[i] == '_' || s[i] == '.')) i++
            val word = s.substring(st, i)
            if (i < s.length && s[i] == '!') { i++; return sheetRef(word) }
            if (peek("(") != null) { i++; return call(word.uppercase()) }
            if (peek(":") != null) { i++; val st2 = i; while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '$')) i++
                return range(word, s.substring(st2, i)) }
            if (word.uppercase() == "TRUE") return true
            if (word.uppercase() == "FALSE") return false
            val (r, c) = parseRef(word) ?: throw SheetErrEx("#NAME?")
            return if (sheet.raw(r, c).isEmpty()) Blank else sheet.value(r, c)
        }
        throw SheetErrEx("#ERR!")
    }
    /** A reference after "Sheet!": a cell or a range on that sheet of the workbook (#REF! when there is no such sheet). */
    private fun sheetRef(name: String): Any {
        val st = i; while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '$')) i++
        val a = s.substring(st, i)
        val target = sheet.book?.sheet(name) ?: throw SheetErrEx("#REF!")
        if (peek(":") != null) { i++; val st2 = i; while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '$')) i++; return range(a, s.substring(st2, i), target) }
        val (r, c) = parseRef(a) ?: throw SheetErrEx("#REF!")
        return if (target.raw(r, c).isEmpty()) Blank else target.value(r, c)
    }

    fun range(a: String, b: String, on: Sheet = sheet): Grid {
        val (r1, c1) = parseRef(a) ?: throw SheetErrEx("#REF!"); val (r2, c2) = parseRef(b) ?: throw SheetErrEx("#REF!")
        val rows = maxOf(r1, r2) - minOf(r1, r2) + 1; val cols = maxOf(c1, c2) - minOf(c1, c2) + 1
        if (rows.toLong() * cols > MAX_RANGE) throw SheetErrEx("#REF!")
        val out = ArrayList<Any?>(rows * cols)
        for (r in minOf(r1, r2)..maxOf(r1, r2)) for (c in minOf(c1, c2)..maxOf(c1, c2)) out += if (on.raw(r, c).isEmpty()) null else on.value(r, c)
        return Grid(rows, cols, out)
    }

    /** After an error inside an argument, moves to the end of that argument (the next top-level "," / ";" / ")") from its [start]. */
    private fun skipArg(start: Int) {
        i = start; var depth = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '"') { val j = s.indexOf('"', i + 1); i = if (j < 0) s.length else j + 1; continue }
            if (ch == '(') depth++
            else if (ch == ')') { if (depth == 0) return; depth-- }
            else if ((ch == ',' || ch == ';') && depth == 0) return
            i++
        }
    }

    fun call(name: String): Any {
        val args = ArrayList<Any>()
        ws(); if (peek(")") != null) i++ else {
            while (true) {
                // An error in one argument is that argument's value (IF / IFERROR / ISERROR can use it); a syntax error stays fatal.
                val start = i
                args += try { cmp() } catch (e: SheetErrEx) { if (e.code == "#ERR!") throw e; skipArg(start); SheetErr(e.code) }
                ws(); val op = peek(",", ";", ")") ?: throw SheetErrEx("#ERR!"); i += 1; if (op == ")") break
            }
        }
        return Functions.call(name, args, this)
    }
}

/** The value of a reference to an empty cell: 0 in arithmetic, "" in text, and equal to both in comparisons (as in Excel). */
object Blank { override fun toString() = "" }

/** A range argument: its cells row by row, null for an empty cell. */
class Grid(val rows: Int, val cols: Int, val cells: List<Any?>) {
    fun at(r: Int, c: Int): Any? = cells[r * cols + c]
    val isLine get() = rows == 1 || cols == 1
}

private const val MAX_RANGE = 4_000_000L

/**
 * The function library. The same functions, with the same rules, are in rust/core/src/funcs.rs; rust/testdata/engine_cases.tsv
 * runs on both engines.
 */
private object Functions {
    private fun err(code: String): Nothing = throw SheetErrEx(code)
    private fun truthy(v: Any?) = v == true || (v is Double && v != 0.0)
    private fun bool(p: Parser, v: Any): Boolean = when (v) { is Boolean -> v; is SheetErr -> err(v.code); else -> p.num(v) != 0.0 }
    private fun grid(v: Any): Grid = when (v) { is Grid -> v; is SheetErr -> err(v.code); Blank -> Grid(1, 1, listOf(null)); else -> Grid(1, 1, listOf(v)) }
    private fun cellOut(v: Any?): Any = v ?: 0.0
    private fun intArg(p: Parser, v: Any): Int { val d = p.num(v); if (d.isNaN() || d > Int.MAX_VALUE || d < Int.MIN_VALUE) err("#NUM!"); return kotlin.math.floor(d).toInt() }

    /** Rounds [v] up / down to an integer, treating values within 1e-9 of an integer as that integer (0.1 + 0.2 is 0.3 here). */
    private fun snap(v: Double): Double { val r = Math.rint(v); return if (kotlin.math.abs(v - r) < 1e-9 * maxOf(1.0, kotlin.math.abs(v))) r else v }
    private fun up(v: Double) = kotlin.math.ceil(snap(v)); private fun down(v: Double) = kotlin.math.floor(snap(v))

    /** Ordering inside one type (numbers, text without case, booleans); null when the two cannot be compared. */
    fun order(a: Any?, b: Any?): Int? = when {
        a is Double && b is Double -> a.compareTo(b)
        a is String && b is String -> a.lowercase().compareTo(b.lowercase())
        a is Boolean && b is Boolean -> a.compareTo(b)
        else -> null
    }

    /** Wildcard match without case: * any run, ? one character, ~ escapes the next one. */
    fun wild(pattern: String, text: String): Boolean {
        val p = pattern.lowercase(); val t = text.lowercase()
        // tokens: (char, kind) kind 0 literal, 1 '?', 2 '*'
        val toks = ArrayList<Pair<Char, Int>>(); var k = 0
        while (k < p.length) { val ch = p[k]; when { ch == '~' && k + 1 < p.length -> { toks += p[k + 1] to 0; k += 2; continue }; ch == '*' -> toks += ch to 2; ch == '?' -> toks += ch to 1; else -> toks += ch to 0 }; k++ }
        var ti = 0; var pi = 0; var star = -1; var mark = 0
        while (ti < t.length) {
            if (pi < toks.size && (toks[pi].second == 1 || (toks[pi].second == 0 && toks[pi].first == t[ti]))) { ti++; pi++ }
            else if (pi < toks.size && toks[pi].second == 2) { star = pi++; mark = ti }
            else if (star >= 0) { pi = star + 1; ti = ++mark }
            else return false
        }
        while (pi < toks.size && toks[pi].second == 2) pi++
        return pi == toks.size
    }

    private class Crit(val op: String, val num: Double?, val text: String, val bool: Boolean?)
    private fun crit(p: Parser, v: Any): Crit = when (v) {
        is Double -> Crit("=", v, fmt(v), null)
        is Boolean -> Crit("=", null, fmt(v), v)
        is SheetErr -> err(v.code)
        is Grid -> err("#VALUE!")
        else -> { val s = p.str(v); val op = listOf("<>", ">=", "<=", "=", ">", "<").firstOrNull { s.startsWith(it) } ?: ""
            val rest = s.substring(op.length)
            val n = if (rest.isNotBlank()) rest.trim().toDoubleOrNull() else null
            val b = when (rest.uppercase()) { "TRUE" -> true; "FALSE" -> false; else -> null }
            Crit(op.ifEmpty { "=" }, n, rest, b) }
    }
    private fun test(op: String, c: Int) = when (op) { "=" -> c == 0; "<>" -> c != 0; "<" -> c < 0; ">" -> c > 0; "<=" -> c <= 0; else -> c >= 0 }
    private fun matches(c: Crit, cell: Any?): Boolean {
        if (cell is SheetErr) return false
        if (c.num != null) { val x = cell as? Double ?: return c.op == "<>"; return test(c.op, x.compareTo(c.num)) }
        if (c.bool != null) { val x = cell as? Boolean ?: return c.op == "<>"; return test(c.op, x.compareTo(c.bool)) }
        val blank = cell == null || cell == ""
        if (c.text.isEmpty()) return when (c.op) { "=" -> blank; "<>" -> !blank; else -> false }
        if (cell !is String) return c.op == "<>"
        return when (c.op) { "=" -> wild(c.text, cell); "<>" -> !wild(c.text, cell); else -> test(c.op, cell.lowercase().compareTo(c.text.lowercase())) }
    }

    /** Cells of [g] that meet every (range, criterion) pair, as positions; the ranges must have [g]'s shape. */
    private fun selected(p: Parser, shape: Grid, pairs: List<Pair<Any, Any>>): List<Int> {
        val tests = pairs.map { (r, c) -> val g = grid(r); if (g.rows != shape.rows || g.cols != shape.cols) err("#VALUE!"); g to crit(p, c) }
        return shape.cells.indices.filter { k -> tests.all { (g, c) -> matches(c, g.cells[k]) } }
    }

    private fun sample(n: List<Double>, pop: Boolean): Double {
        if (n.size < (if (pop) 1 else 2)) err("#DIV/0!")
        val m = n.average(); return n.sumOf { (it - m) * (it - m) } / (if (pop) n.size else n.size - 1)
    }

    /** Days from 1970-01-01 to a civil date (proleptic Gregorian), and back. */
    private fun daysFromCivil(y0: Long, m: Int, d: Int): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = Math.floorDiv(y, 400L); val yoe = y - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }
    private fun civil(z0: Long): IntArray {
        val z = z0 + 719468; val era = Math.floorDiv(z, 146097L); val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100); val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt(); val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        return intArrayOf((yoe + era * 400 + (if (m <= 2) 1 else 0)).toInt(), m, d)
    }
    private val EPOCH = daysFromCivil(1899, 12, 30)   // spreadsheet day 0 (so 1900-03-01 is 61, as in Excel and LibreOffice)
    private fun serialDate(p: Parser, v: Any): IntArray { val d = p.num(v); if (d < 0 || d > 2_958_465) err("#NUM!"); return civil(kotlin.math.floor(d).toLong() + EPOCH) }

    private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
    private fun monthDays(y: Long, m: Int): Int = (daysFromCivil(if (m == 12) y + 1 else y, if (m == 12) 1 else m + 1, 1) - daysFromCivil(y, m, 1)).toInt()

    /**
     * DATEVALUE: a date written as text to a day number. Reads "2026-03-14", "3/14/2026" (month first, as Excel in English),
     * "14 March 2026", "March 14, 2026" and run-together forms such as "2026MARCH14" (month names from three letters on, any case);
     * without a year the current year is used. Two-digit years 00-29 are 2000-2029, 30-99 are 1930-1999. Same rules in funcs.rs.
     */
    fun dateValue(text: String, thisYear: Long): Long? {
        val tokens = Regex("[0-9]+|[A-Za-z]+").findAll(text).map { it.value }.toList()
        var month = 0; val nums = mutableListOf<String>()
        for (t in tokens) {
            if (t[0].isDigit()) { nums += t; continue }
            val i = MONTHS.indexOfFirst { t.length >= 3 && it.startsWith(t.lowercase()) }
            if (i < 0 || month != 0) return null
            month = i + 1
        }
        fun year(t: String): Long = t.toLong().let { if (t.length <= 2) (if (it < 30) 2000 + it else 1900 + it) else it }
        val y: Long; val m: Int; val d: Int
        if (month != 0) {
            val yi = nums.indexOfFirst { it.length >= 3 || it.toLong() > 31 }
            val rest = nums.filterIndexed { i, _ -> i != yi }
            when {
                yi >= 0 && rest.size == 1 -> { y = year(nums[yi]); d = rest[0].toInt() }
                yi < 0 && nums.size == 1 -> { y = thisYear; d = nums[0].toInt() }
                yi < 0 && nums.size == 2 -> { y = year(nums[1]); d = nums[0].toInt() }
                else -> return null
            }
            m = month
        } else when {
            nums.size == 3 && nums[0].length >= 3 -> { y = year(nums[0]); m = nums[1].toInt(); d = nums[2].toInt() }
            nums.size == 3 -> { m = nums[0].toInt(); d = nums[1].toInt(); y = year(nums[2]) }
            nums.size == 2 && nums.all { it.length <= 2 } -> { m = nums[0].toInt(); d = nums[1].toInt(); y = thisYear }
            else -> return null
        }
        if (y !in 1900..9999 || m !in 1..12 || d < 1 || d > monthDays(y, m)) return null
        return daysFromCivil(y, m, d) - EPOCH
    }

    private fun u16(s: String) = s   // Kotlin strings are UTF-16: LEN / MID / FIND count UTF-16 units (the Rust engine does the same)

    fun call(name: String, args: List<Any>, p: Parser): Any {
        fun a(k: Int): Any = args.getOrElse(k) { err("#ERR!") }
        fun opt(k: Int): Any? = args.getOrNull(k)
        fun flat(): List<Any> = args.flatMap { if (it is Grid) it.cells.filterNotNull() else if (it === Blank) emptyList() else listOf(it) }
        fun nums(): List<Double> = flat().mapNotNull { when (it) { is Double -> it; is SheetErr -> err(it.code); else -> null } }
        fun need(n: Int) { if (args.size < n) err("#ERR!") }
        return when (name) {
            "SUM" -> nums().sum(); "PRODUCT" -> nums().fold(1.0) { x, y -> x * y }
            "AVERAGE", "AVG" -> nums().let { if (it.isEmpty()) err("#DIV/0!") else it.average() }
            "MIN" -> nums().minOrNull() ?: 0.0; "MAX" -> nums().maxOrNull() ?: 0.0
            "COUNT" -> nums().size.toDouble(); "COUNTA" -> flat().size.toDouble()
            "COUNTBLANK" -> args.sumOf { g -> grid(g).cells.count { it == null || it == "" } }.toDouble()
            "MEDIAN" -> nums().sorted().let { n -> if (n.isEmpty()) err("#NUM!") else if (n.size % 2 == 1) n[n.size / 2] else (n[n.size / 2 - 1] + n[n.size / 2]) / 2 }
            "STDEV", "STDEV.S" -> kotlin.math.sqrt(sample(nums(), false)); "STDEVP", "STDEV.P" -> kotlin.math.sqrt(sample(nums(), true))
            "VAR", "VAR.S" -> sample(nums(), false); "VARP", "VAR.P" -> sample(nums(), true)
            "SUMPRODUCT" -> { need(1); val gs = args.map { grid(it) }; val g0 = gs[0]
                if (gs.any { it.rows != g0.rows || it.cols != g0.cols }) err("#VALUE!")
                g0.cells.indices.sumOf { k -> gs.fold(1.0) { acc, g -> acc * when (val v = g.cells[k]) { is Double -> v; is SheetErr -> err(v.code); else -> 0.0 } } } }
            "ABS" -> kotlin.math.abs(p.num(a(0))); "SQRT" -> p.num(a(0)).let { if (it < 0) err("#NUM!") else sqrt(it) }
            "ROUND" -> { val d = if (args.size > 1) p.num(args[1]).toInt() else 0; val m = 10.0.pow(d); (p.num(a(0)) * m).roundToInt() / m }
            "ROUNDUP", "ROUNDDOWN" -> { val x = p.num(a(0)); val d = if (args.size > 1) intArg(p, args[1]) else 0; val m = 10.0.pow(d)
                val v = kotlin.math.abs(x) * m; val r = if (name == "ROUNDUP") up(v) else down(v); kotlin.math.sign(x) * r / m }
            "TRUNC" -> { val x = p.num(a(0)); val d = if (args.size > 1) intArg(p, args[1]) else 0; val m = 10.0.pow(d); kotlin.math.sign(x) * down(kotlin.math.abs(x) * m) / m }
            "INT" -> down(p.num(a(0)))
            "CEILING", "FLOOR" -> { val x = p.num(a(0)); val sig = if (args.size > 1) p.num(args[1]) else 1.0
                if (sig == 0.0) 0.0 else { if (x > 0 && sig < 0) err("#NUM!"); val q = x / sig; (if (name == "CEILING") up(q) else down(q)) * sig } }
            "SIGN" -> kotlin.math.sign(p.num(a(0)))
            "EXP" -> kotlin.math.exp(p.num(a(0)))
            "LN" -> p.num(a(0)).let { if (it <= 0) err("#NUM!") else kotlin.math.ln(it) }
            "LOG10" -> p.num(a(0)).let { if (it <= 0) err("#NUM!") else kotlin.math.log10(it) }
            "LOG" -> { val x = p.num(a(0)); val b = if (args.size > 1) p.num(args[1]) else 10.0; if (x <= 0 || b <= 0 || b == 1.0) err("#NUM!"); kotlin.math.ln(x) / kotlin.math.ln(b) }
            "PI" -> Math.PI
            "POWER" -> p.num(a(0)).pow(p.num(a(1))); "MOD" -> { val d = p.num(a(1)); if (d == 0.0) err("#DIV/0!"); val x = p.num(a(0)); x - d * kotlin.math.floor(x / d) }
            "IF" -> { val t = bool(p, a(0)); if (t) a(1) else args.getOrElse(2) { false } }
            "IFERROR" -> { val v = a(0); if (v is SheetErr) a(1) else v }
            "IFNA" -> { val v = a(0); if (v is SheetErr && v.code == "#N/A") a(1) else v }
            "CHOOSE" -> { val k = intArg(p, a(0)); if (k < 1 || k >= args.size) err("#VALUE!"); args[k] }
            "AND" -> flat().also { l -> l.firstOrNull { it is SheetErr }?.let { err((it as SheetErr).code) } }.all { truthy(it) }
            "OR" -> flat().also { l -> l.firstOrNull { it is SheetErr }?.let { err((it as SheetErr).code) } }.any { truthy(it) }
            "NOT" -> !bool(p, a(0))
            "ISBLANK" -> a(0) === Blank
            "ISNUMBER" -> a(0) is Double; "ISTEXT" -> a(0) is String; "ISLOGICAL" -> a(0) is Boolean
            "ISERROR" -> a(0) is SheetErr; "ISNA" -> (a(0) as? SheetErr)?.code == "#N/A"
            "LEN" -> p.str(a(0)).length.toDouble(); "UPPER" -> p.str(a(0)).uppercase(); "LOWER" -> p.str(a(0)).lowercase()
            "PROPER" -> { val t = p.str(a(0)); val sb = StringBuilder(); var prev = false
                for (ch in t) { sb.append(if (prev) ch.lowercaseChar() else ch.uppercaseChar()); prev = ch.isLetter() }; sb.toString() }
            "TRIM" -> p.str(a(0)).split(' ').filter { it.isNotEmpty() }.joinToString(" ")
            "CONCAT", "CONCATENATE" -> flat().joinToString("") { p.str(it) }
            "TEXTJOIN" -> { need(3); val d = p.str(a(0)); val skip = bool(p, a(1))
                args.drop(2).flatMap { v -> if (v is Grid) v.cells.map { it ?: "" } else listOf(if (v === Blank) "" else v) }.map { p.str(it) }.filter { !skip || it.isNotEmpty() }.joinToString(d) }
            "LEFT", "RIGHT" -> { val t = u16(p.str(a(0))); val n = if (args.size > 1) intArg(p, args[1]) else 1; if (n < 0) err("#VALUE!")
                if (name == "LEFT") t.take(n) else t.takeLast(n) }
            "MID" -> { val t = u16(p.str(a(0))); val st = intArg(p, a(1)); val n = intArg(p, a(2)); if (st < 1 || n < 0) err("#VALUE!")
                if (st > t.length) "" else t.substring(st - 1, minOf(t.length, st - 1 + n)) }
            "FIND", "SEARCH" -> { val needle = p.str(a(0)); val hay = p.str(a(1)); val st = if (args.size > 2) intArg(p, args[2]) else 1
                if (st < 1 || st > hay.length + 1) err("#VALUE!")
                val at = if (name == "FIND") hay.indexOf(needle, st - 1) else hay.lowercase().indexOf(needle.lowercase(), st - 1)
                if (at < 0) err("#VALUE!") else (at + 1).toDouble() }
            "SUBSTITUTE" -> { val t = p.str(a(0)); val old = p.str(a(1)); val new = p.str(a(2))
                if (old.isEmpty()) t else if (args.size > 3) { val n = intArg(p, args[3]); if (n < 1) err("#VALUE!")
                    var at = -1; var k = 0; var from = 0
                    while (true) { val f = t.indexOf(old, from); if (f < 0) break; k++; if (k == n) { at = f; break }; from = f + old.length }
                    if (at < 0) t else t.substring(0, at) + new + t.substring(at + old.length) } else t.replace(old, new) }
            "REPT" -> { val t = p.str(a(0)); val n = intArg(p, a(1)); if (n < 0 || t.length.toLong() * n > 32767) err("#VALUE!"); t.repeat(n) }
            "EXACT" -> p.str(a(0)) == p.str(a(1))
            "VALUE" -> when (val v = a(0)) { is Double -> v; else -> p.str(v).trim().let { t -> if (t.isEmpty()) 0.0 else t.toDoubleOrNull() ?: err("#VALUE!") } }   // "" is 0, as in Google Sheets
            "ROWS" -> grid(a(0)).rows.toDouble(); "COLUMNS" -> grid(a(0)).cols.toDouble()
            "SUMIF", "AVERAGEIF" -> { val r = grid(a(0)); val pick = selected(p, r, listOf(r to a(1))); val vals = grid(opt(2) ?: r)
                if (vals.rows < r.rows && vals.cols < r.cols && vals.cells.size < r.cells.size) err("#VALUE!")
                val ns = pick.mapNotNull { k -> val rr = k / r.cols; val cc = k % r.cols; if (rr < vals.rows && cc < vals.cols) vals.at(rr, cc) as? Double else null }
                if (name == "SUMIF") ns.sum() else if (ns.isEmpty()) err("#DIV/0!") else ns.average() }
            "COUNTIF" -> { val r = grid(a(0)); selected(p, r, listOf(r to a(1))).size.toDouble() }
            "SUMIFS", "AVERAGEIFS" -> { need(3); if (args.size % 2 == 0) err("#ERR!"); val vals = grid(a(0))
                val ns = selected(p, vals, (1 until args.size step 2).map { args[it] to args[it + 1] }).mapNotNull { vals.cells[it] as? Double }
                if (name == "SUMIFS") ns.sum() else if (ns.isEmpty()) err("#DIV/0!") else ns.average() }
            "COUNTIFS" -> { need(2); if (args.size % 2 == 1) err("#ERR!"); val shape = grid(a(0))
                selected(p, shape, (0 until args.size step 2).map { args[it] to args[it + 1] }).size.toDouble() }
            "VLOOKUP", "HLOOKUP" -> { val v = a(0); if (v is SheetErr) err(v.code); val g = grid(a(1)); val k = intArg(p, a(2))
                val approx = if (args.size > 3) bool(p, args[3]) else true
                val n = if (name == "VLOOKUP") g.rows else g.cols; val width = if (name == "VLOOKUP") g.cols else g.rows
                if (k < 1) err("#VALUE!"); if (k > width) err("#REF!")
                fun key(i: Int) = if (name == "VLOOKUP") g.at(i, 0) else g.at(0, i)
                fun out(i: Int) = cellOut(if (name == "VLOOKUP") g.at(i, k - 1) else g.at(k - 1, i))
                if (!approx) { for (i in 0 until n) if (order(key(i), v) == 0 || (v is String && key(i) is String && wild(v, key(i) as String))) return out(i); err("#N/A") }
                var hit = -1; for (i in 0 until n) { val o = order(key(i), v) ?: continue; if (o <= 0) hit = i else break }
                if (hit < 0) err("#N/A") else out(hit) }
            "MATCH" -> { val v = a(0); if (v is SheetErr) err(v.code); val g = grid(a(1)); if (!g.isLine) err("#N/A")
                val type = if (args.size > 2) intArg(p, args[2]).coerceIn(-1, 1) else 1
                when (type) {
                    0 -> { for (i in g.cells.indices) { val c = g.cells[i]; if (order(c, v) == 0 || (v is String && c is String && wild(v, c))) return (i + 1).toDouble() }; err("#N/A") }
                    1 -> { var hit = -1; for (i in g.cells.indices) { val o = order(g.cells[i], v) ?: continue; if (o <= 0) hit = i else break }; if (hit < 0) err("#N/A") else (hit + 1).toDouble() }
                    else -> { var hit = -1; for (i in g.cells.indices) { val o = order(g.cells[i], v) ?: continue; if (o >= 0) hit = i else break }; if (hit < 0) err("#N/A") else (hit + 1).toDouble() }
                } }
            "INDEX" -> { val g = grid(a(0)); val r: Int; val c: Int
                if (args.size < 3) { val k = intArg(p, a(1)); if (g.rows == 1) { r = 1; c = k } else { r = k; c = 1 } } else { r = intArg(p, a(1)); c = intArg(p, a(2)) }
                if (r < 1 || c < 1) err("#VALUE!"); if (r > g.rows || c > g.cols) err("#REF!"); cellOut(g.at(r - 1, c - 1)) }
            "XLOOKUP" -> { val v = a(0); if (v is SheetErr) err(v.code); val look = grid(a(1)); val ret = grid(a(2))
                if (!look.isLine || !ret.isLine || ret.cells.size != look.cells.size) err("#VALUE!")
                for (i in look.cells.indices) { val c = look.cells[i]; if (order(c, v) == 0 || (v is String && c is String && wild(v, c))) return cellOut(ret.cells[i]) }
                if (args.size > 3) args[3] else err("#N/A") }
            "DATE" -> { var y = intArg(p, a(0)).toLong(); var m = intArg(p, a(1)); val d = intArg(p, a(2))
                if (y in 0..1899) y += 1900; y += Math.floorDiv(m - 1, 12).toLong(); m = Math.floorMod(m - 1, 12) + 1
                val serial = daysFromCivil(y, m, 1) + d - 1 - EPOCH; if (serial < 0) err("#NUM!"); serial.toDouble() }
            "YEAR" -> serialDate(p, a(0))[0].toDouble(); "MONTH" -> serialDate(p, a(0))[1].toDouble(); "DAY" -> serialDate(p, a(0))[2].toDouble()
            "WEEKDAY" -> { val d = kotlin.math.floor(p.num(a(0))).toLong(); (Math.floorMod(d + EPOCH + 4, 7L) + 1).toDouble() }   // 1 = Sunday
            "TODAY" -> (java.time.LocalDate.now().toEpochDay() - EPOCH).toDouble()
            "DATEVALUE" -> (dateValue(p.str(a(0)), java.time.LocalDate.now().year.toLong()) ?: err("#VALUE!")).toDouble()
            "EOMONTH" -> { val (y, m, _) = serialDate(p, a(0)).let { Triple(it[0].toLong(), it[1], it[2]) }; val k = intArg(p, a(1))
                val total = y * 12 + (m - 1) + k; val ny = Math.floorDiv(total, 12L); val nm = Math.floorMod(total, 12L).toInt() + 1
                val serial = daysFromCivil(ny, nm, monthDays(ny, nm)) - EPOCH; if (serial < 0) err("#NUM!"); serial.toDouble() }
            "NOW" -> { val t = java.time.LocalDateTime.now(); (t.toLocalDate().toEpochDay() - EPOCH) + t.toLocalTime().toSecondOfDay() / 86400.0 }
            else -> err("#NAME?")
        }
    }
}


/**
 * Rewrites the cell references of a formula (outside "quoted text"). A reference is [$]COL[$]ROW, optionally a range REF:REF; names
 * followed by "(" are functions, not references (LOG10(...)). Same scanner as rust/core/src/refs.rs::rewrite_refs.
 */
object FormulaRefs {
    private fun isWord(ch: Char) = ch.isLetterOrDigit() || ch == '_' || ch == '.' || ch == '$'

    private class Ref(val colAbs: Boolean, val col: Int, val rowAbs: Boolean, val row: Int, val end: Int)

    private fun parse(s: String, i0: Int): Ref? {
        var i = i0
        val colAbs = i < s.length && s[i] == '$'; if (colAbs) i++
        val cs = i; while (i < s.length && i - cs < 3 && s[i].isLetter() && s[i].code < 128) i++
        if (i == cs || (i < s.length && s[i].isLetter())) return null
        val col = colIndex(s.substring(cs, i).uppercase())
        val rowAbs = i < s.length && s[i] == '$'; if (rowAbs) i++
        val rs = i; while (i < s.length && s[i].isDigit()) i++
        if (i == rs) return null
        val row = s.substring(rs, i).toIntOrNull()?.minus(1) ?: return null
        if (row < 0) return null
        return Ref(colAbs, col, rowAbs, row, i)
    }

    private fun text(r: Ref, row: Int, col: Int) = (if (r.colAbs) "$" else "") + colName(col) + (if (r.rowAbs) "$" else "") + (row + 1)

    /** [f] gets (r1, c1, r2, c2) of each reference (a single cell has r1 == r2, c1 == c2) and returns the new ones, or null for #REF!. */
    fun rewrite(formula: String, f: (Int, Int, Int, Int) -> IntArray?): String {
        val s = formula; val out = StringBuilder(); var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '"') { val e = s.indexOf('"', i + 1).let { if (it < 0) s.length else it + 1 }; out.append(s, i, e); i = e; continue }
            if ((i == 0 || !isWord(s[i - 1])) && (ch == '$' || ch.isLetter())) {
                val a = parse(s, i)
                if (a != null && i > 0 && s[i - 1] == '!') {
                    // A reference to another sheet ("Sales!B2"): rows and columns inserted here do not move it.
                    var e = a.end; if (e < s.length && s[e] == ':') parse(s, e + 1)?.let { e = it.end }
                    out.append(s, i, e); i = e; continue
                }
                if (a != null) {
                    var b: Ref? = null
                    if (a.end < s.length && s[a.end] == ':') b = parse(s, a.end + 1)
                    val end = b?.end ?: a.end
                    if (end >= s.length || !(s[end].isLetterOrDigit() || s[end] == '_' || s[end] == '(')) {
                        val r = if (b == null) f(a.row, a.col, a.row, a.col) else f(a.row, a.col, b.row, b.col)
                        if (r == null) out.append("#REF!")
                        else if (b == null) out.append(text(a, r[0], r[1]))
                        else out.append(text(a, r[0], r[1])).append(':').append(text(b, r[2], r[3]))
                        i = end; continue
                    }
                }
                // a name (function or text): copy the whole word so its tail is not read as a reference
                var e = i; while (e < s.length && isWord(s[e])) e++
                out.append(s, i, e); i = e; continue
            }
            out.append(ch); i++
        }
        return out.toString()
    }

    /** Moves the relative row parts of every reference by [d] rows (a formula moved with its row); $-anchored rows stay. */
    fun offsetRows(formula: String, d: Int): String = offset(formula, d, 0)

    /**
     * Moves the relative parts of every reference by [dr] rows and [dc] columns, as when a formula is copied and pasted elsewhere
     * (each end of a range on its own); $-anchored parts stay, and a reference moved before row 1 or column A becomes #REF!.
     */
    fun offset(formula: String, dr: Int, dc: Int): String {
        val s = formula; val out = StringBuilder(); var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '"') { val e = s.indexOf('"', i + 1).let { if (it < 0) s.length else it + 1 }; out.append(s, i, e); i = e; continue }
            if ((i == 0 || !isWord(s[i - 1])) && (ch == '$' || ch.isLetter())) {
                val a = parse(s, i)
                if (a != null && (a.end >= s.length || !(s[a.end].isLetterOrDigit() || s[a.end] == '_' || s[a.end] == '('))) {
                    val row = if (a.rowAbs) a.row else a.row + dr
                    val col = if (a.colAbs) a.col else a.col + dc
                    out.append(if (row < 0 || col < 0) "#REF!" else text(a, row, col)); i = a.end; continue
                }
                var e = i; while (e < s.length && isWord(s[e])) e++
                out.append(s, i, e); i = e; continue
            }
            out.append(ch); i++
        }
        return out.toString()
    }
}

/**
 * Copy and paste of cell blocks. Other apps get and give tab-separated text (what Excel, LibreOffice and Google Sheets put on the
 * clipboard); a block copied here also keeps its formulas, which move with the paste like in other spreadsheets.
 */
object SheetClip {
    /** A copied block: raw cell contents (formulas included), where it came from, and the text given to other apps. */
    class Block(val raw: List<List<String>>, val r0: Int, val c0: Int, val text: String)

    fun copy(s: Sheet, r1: Int, c1: Int, r2: Int, c2: Int): Block {
        val raw = (r1..r2).map { r -> (c1..c2).map { c -> s.raw(r, c) } }
        val text = (r1..r2).joinToString("\n") { r -> (c1..c2).joinToString("\t") { c -> tsvCell(s.shown(r, c)) } }
        return Block(raw, r1, c1, text)
    }

    private fun tsvCell(v: String) = if (v.any { it == '\t' || it == '\n' || it == '"' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    /** Tab-separated text as rows of cells; quoted cells may hold tabs, line breaks and doubled quotes. A final line break is ignored. */
    fun parse(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>(); var row = ArrayList<String>(); val cell = StringBuilder(); var i = 0; var quoted = false
        val t = text.replace("\r\n", "\n").removeSuffix("\n")
        if (t.isEmpty()) return emptyList()
        while (i < t.length) {
            val ch = t[i]
            when {
                quoted && ch == '"' && i + 1 < t.length && t[i + 1] == '"' -> { cell.append('"'); i++ }
                quoted && ch == '"' -> quoted = false
                !quoted && ch == '"' && cell.isEmpty() -> quoted = true
                !quoted && ch == '\t' -> { row.add(cell.toString()); cell.clear() }
                !quoted && ch == '\n' -> { row.add(cell.toString()); cell.clear(); rows.add(row); row = ArrayList() }
                else -> cell.append(ch)
            }
            i++
        }
        row.add(cell.toString()); rows.add(row)
        return rows
    }

    /**
     * Pastes at ([r], [c]). When [text] is what [own] put on the clipboard, the raw cells are pasted and their formulas moved by the
     * distance from where they were copied; otherwise the text is pasted as values. Returns the pasted size (rows, columns).
     */
    fun paste(s: Sheet, r: Int, c: Int, text: String, own: Block?): Pair<Int, Int> {
        val cells: List<List<String>> = if (own != null && own.text == text) own.raw.map { row -> row.map { v -> if (v.startsWith("=")) FormulaRefs.offset(v, r - own.r0, c - own.c0) else v } }
            else parse(text)
        cells.forEachIndexed { i, row -> row.forEachIndexed { j, v -> s.set(r + i, c + j, v) } }
        return cells.size to (cells.maxOfOrNull { it.size } ?: 0)
    }

    fun clear(s: Sheet, r1: Int, c1: Int, r2: Int, c2: Int) { for (r in r1..r2) for (c in c1..c2) s.set(r, c, "") }
}
