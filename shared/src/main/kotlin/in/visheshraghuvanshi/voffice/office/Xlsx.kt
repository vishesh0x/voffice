package `in`.visheshraghuvanshi.voffice.office

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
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
data class CellFmt(val bold: Boolean = false, val italic: Boolean = false, val align: Int = 0, val num: Int = 0, val fill: Int = 0) {
    val plain get() = this == CellFmt()
}

/** A chart over a cell range. [type]: 0 column, 1 line, 2 pie. With several columns the first one holds the category labels. */
data class ChartSpec(val type: Int, val r1: Int, val c1: Int, val r2: Int, val c2: Int, val header: Boolean, val title: String = "") {
    val range get() = "${refName(r1, c1)}:${refName(r2, c2)}"
}

class ChartData(val categories: List<String>, val series: List<Pair<String, List<Double>>>)

class SheetSnap(val cells: Map<Long, String>, val fmts: Map<Long, CellFmt>)

fun fmtNum(v: Double, code: Int): String = when (code) {
    1 -> "%.2f".format(java.util.Locale.US, v)
    2 -> "%.0f%%".format(java.util.Locale.US, v * 100)
    3 -> "%,.0f".format(java.util.Locale.US, v)
    4 -> "%,.2f".format(java.util.Locale.US, v)
    else -> fmt(v)
}

/** Raw cell text (formulas start with '=') + a small formula engine. */
class Sheet(var name: String) {
    val cells = mutableStateMapOf<Long, String>()
    val fmts = mutableStateMapOf<Long, CellFmt>()
    val charts = mutableStateListOf<ChartSpec>()
    fun fmtOf(r: Int, c: Int) = fmts[cellKey(r, c)] ?: CellFmt()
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
    private var depth = 0
    private fun changed() { memo.clear(); warm = false }

    /** Evaluated value: Double, String, Boolean or SheetErr. */
    fun value(r: Int, c: Int): Any { synchronized(this) {
        val t = raw(r, c)   // always read the cell: this read is what makes Compose recompose after an edit
        if (!t.startsWith("=")) return literal(t)
        if (!warm && depth == 0) warmUp()
        val k = cellKey(r, c)
        memo[k]?.let { return it }
        if (k in evaluating || depth >= MAX_DEPTH) return SheetErr("#CIRC!")
        evaluating += k; depth++
        val v = try { Parser(t.substring(1), this).run() } catch (e: SheetErrEx) { SheetErr(e.code) } catch (e: Exception) { SheetErr("#ERR!") }
            finally { depth--; evaluating -= k }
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
    fun snapshot() = SheetSnap(cells.toMap(), fmts.toMap())
    fun restore(s: SheetSnap) { cells.clear(); cells.putAll(s.cells); fmts.clear(); fmts.putAll(s.fmts); changed() }

    companion object {
        /** Deepest chain of not-yet-evaluated formulas followed at once (stack guard, see [value]). */
        const val MAX_DEPTH = 256
    }
}

class Workbook(val sheets: MutableList<Sheet>)

fun fmt(v: Any): String = when (v) {
    is Double -> if (v == v.toLong().toDouble() && kotlin.math.abs(v) < 1e15) v.toLong().toString() else "%.10g".format(v).trimEnd('0').trimEnd('.').let { if (it.contains('e')) v.toString() else it }
    is Boolean -> if (v) "TRUE" else "FALSE"
    else -> v.toString()
}

class SheetErrEx(val code: String) : Exception(code)

private class Parser(val s: String, val sheet: Sheet) {
    var i = 0
    fun run(): Any { val v = cmp(); ws(); if (i < s.length) throw SheetErrEx("#ERR!"); return v }
    fun ws() { while (i < s.length && s[i] == ' ') i++ }
    fun peek(vararg ops: String): String? { ws(); return ops.firstOrNull { s.startsWith(it, i) } }
    fun num(v: Any?): Double = when (v) {
        is Double -> v; is Boolean -> if (v) 1.0 else 0.0
        is String -> if (v.isEmpty()) 0.0 else v.toDoubleOrNull() ?: throw SheetErrEx("#VALUE!")
        is SheetErr -> throw SheetErrEx(v.code); null -> 0.0; else -> throw SheetErrEx("#VALUE!")
    }
    fun str(v: Any?): String = if (v is SheetErr) throw SheetErrEx(v.code) else if (v == null) "" else fmt(v)
    fun cmp(): Any {
        var l = cat()
        while (true) {
            val op = peek("<>", "<=", ">=", "=", "<", ">") ?: return l
            i += op.length; val r = cat()
            val c = if (l is Double && r is Double) l.compareTo(r) else str(l).compareTo(str(r), true)
            l = when (op) { "=" -> c == 0; "<>" -> c != 0; "<" -> c < 0; ">" -> c > 0; "<=" -> c <= 0; else -> c >= 0 }
        }
    }
    fun cat(): Any { var l = add(); while (peek("&") != null) { i++; l = str(l) + str(add()) }; return l }
    fun add(): Any { var l = mul(); while (true) { val op = peek("+", "-") ?: return l; i++; val r = mul(); l = if (op == "+") num(l) + num(r) else num(l) - num(r) } }
    fun mul(): Any { var l = pow(); while (true) { val op = peek("*", "/") ?: return l; i++; val r = pow()
        l = if (op == "*") num(l) * num(r) else { val d = num(r); if (d == 0.0) throw SheetErrEx("#DIV/0!"); num(l) / d } } }
    fun pow(): Any { var l = unary(); while (peek("^") != null) { i++; l = num(l).pow(num(unary())) }; return l }
    fun unary(): Any { ws(); if (peek("-") != null) { i++; return -num(unary()) }; if (peek("+") != null) { i++; return unary() }; return prim() }
    fun prim(): Any {
        ws()
        if (i >= s.length) throw SheetErrEx("#ERR!")
        val ch = s[i]
        if (ch == '(') { i++; val v = cmp(); ws(); if (peek(")") == null) throw SheetErrEx("#ERR!"); i++; return v }
        if (ch == '"') { val j = s.indexOf('"', i + 1); if (j < 0) throw SheetErrEx("#ERR!"); val t = s.substring(i + 1, j); i = j + 1; return t }
        if (ch.isDigit() || ch == '.') { val st = i; while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (i < s.length && (s[i] == 'e' || s[i] == 'E') && i + 1 < s.length && (s[i + 1].isDigit() || s[i + 1] == '-')) { i += 2; while (i < s.length && s[i].isDigit()) i++ }
            return s.substring(st, i).toDouble() }
        if (ch.isLetter() || ch == '$') {
            val st = i; while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '$' || s[i] == '_' || s[i] == '.')) i++
            val word = s.substring(st, i)
            if (peek("(") != null) { i++; return call(word.uppercase()) }
            if (peek(":") != null) { i++; val st2 = i; while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '$')) i++
                return range(word, s.substring(st2, i)) }
            if (word.uppercase() == "TRUE") return true
            if (word.uppercase() == "FALSE") return false
            val (r, c) = parseRef(word) ?: throw SheetErrEx("#NAME?")
            return sheet.value(r, c).let { if (it is String && it.isEmpty()) 0.0 else it }
        }
        throw SheetErrEx("#ERR!")
    }
    fun range(a: String, b: String): List<Any> {
        val (r1, c1) = parseRef(a) ?: throw SheetErrEx("#REF!"); val (r2, c2) = parseRef(b) ?: throw SheetErrEx("#REF!")
        val out = ArrayList<Any>()
        for (r in minOf(r1, r2)..maxOf(r1, r2)) for (c in minOf(c1, c2)..maxOf(c1, c2)) if (sheet.raw(r, c).isNotEmpty()) out += sheet.value(r, c)
        return out
    }
    fun call(name: String): Any {
        val args = ArrayList<Any>()
        ws(); if (peek(")") != null) i++ else {
            while (true) { args += cmp(); ws(); val op = peek(",", ";", ")") ?: throw SheetErrEx("#ERR!"); i += 1; if (op == ")") break }
        }
        fun flat(): List<Any> = args.flatMap { if (it is List<*>) it.filterNotNull() else listOf(it) }
        fun nums(): List<Double> = flat().mapNotNull { when (it) { is Double -> it; is SheetErr -> throw SheetErrEx(it.code); else -> null } }
        return when (name) {
            "SUM" -> nums().sum(); "PRODUCT" -> nums().fold(1.0) { a, b -> a * b }
            "AVERAGE", "AVG" -> nums().let { if (it.isEmpty()) throw SheetErrEx("#DIV/0!") else it.average() }
            "MIN" -> nums().minOrNull() ?: 0.0; "MAX" -> nums().maxOrNull() ?: 0.0
            "COUNT" -> nums().size.toDouble(); "COUNTA" -> flat().size.toDouble()
            "ABS" -> kotlin.math.abs(num(args[0])); "SQRT" -> num(args[0]).let { if (it < 0) throw SheetErrEx("#NUM!") else sqrt(it) }
            "ROUND" -> { val d = if (args.size > 1) num(args[1]).toInt() else 0; val m = 10.0.pow(d); (num(args[0]) * m).roundToInt() / m }
            "POWER" -> num(args[0]).pow(num(args[1])); "MOD" -> num(args[0]) % num(args[1])
            "IF" -> { val c = args[0]; val t = if (c is Boolean) c else num(c) != 0.0; if (t) args[1] else args.getOrElse(2) { false } }
            "AND" -> flat().all { it == true || (it is Double && it != 0.0) }; "OR" -> flat().any { it == true || (it is Double && it != 0.0) }
            "NOT" -> !(args[0] == true || (args[0] is Double && args[0] != 0.0))
            "LEN" -> str(args[0]).length.toDouble(); "UPPER" -> str(args[0]).uppercase(); "LOWER" -> str(args[0]).lowercase()
            "CONCAT", "CONCATENATE" -> flat().joinToString("") { str(it) }
            else -> throw SheetErrEx("#NAME?")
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
