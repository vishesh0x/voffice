package `in`.visheshraghuvanshi.documents.office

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

    fun insertRow(at: Int) = shift { r, c -> if (r >= at) (r + 1) to c else r to c }
    fun deleteRow(at: Int) = shift { r, c -> if (r == at) null else if (r > at) (r - 1) to c else r to c }
    fun insertCol(at: Int) = shift { r, c -> if (c >= at) r to (c + 1) else r to c }
    fun deleteCol(at: Int) = shift { r, c -> if (c == at) null else if (c > at) r to (c - 1) else r to c }
    private fun shift(f: (Int, Int) -> Pair<Int, Int>?) {
        val old = cells.toMap(); cells.clear()
        for ((k, v) in old) f((k shr 20).toInt(), (k and 0xFFFFF).toInt())?.let { cells[cellKey(it.first, it.second)] = v }
        val oldF = fmts.toMap(); fmts.clear()
        for ((k, v) in oldF) f((k shr 20).toInt(), (k and 0xFFFFF).toInt())?.let { fmts[cellKey(it.first, it.second)] = v }
        changed()
    }
    /** Sorts data rows by a column (header row 0 stays when [header]). */
    fun sortBy(col: Int, asc: Boolean, header: Boolean) {
        val n = rows; val start = if (header) 1 else 0
        val data = (start until n).map { r -> r to (0 until cols).map { c -> raw(r, c) } }
        val sorted = data.sortedWith { a, b ->
            val x = a.second.getOrElse(col) { "" }; val y = b.second.getOrElse(col) { "" }
            val dx = x.toDoubleOrNull(); val dy = y.toDoubleOrNull()
            val cmp = if (dx != null && dy != null) dx.compareTo(dy) else x.compareTo(y, true)
            if (asc) cmp else -cmp
        }
        sorted.forEachIndexed { i, (_, vals) -> vals.forEachIndexed { c, v -> set(start + i, c, v) } }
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

object Xlsx {
    fun read(input: InputStream): Workbook {
        val z = readZip(input)
        val wb = z["xl/workbook.xml"]?.let { parseXml(it) } ?: throw java.io.IOException("Not an .xlsx file")
        val rels = z["xl/_rels/workbook.xml.rels"]?.let { r -> parseXml(r).all("Relationship").associate { it.attr("Id")!! to it.attr("Target")!! } } ?: emptyMap()
        val shared = z["xl/sharedStrings.xml"]?.let { x -> parseXml(x).all("si").map { si -> si.all("t").joinToString("") { it.text } }.toList() } ?: emptyList()
        val xfs = readStyles(z)
        val sheets = mutableListOf<Sheet>()
        for (s in wb.all("sheet")) {
            val target = rels[s.attr("r:id")]?.let { if (it.startsWith("/")) it.drop(1) else "xl/$it" } ?: continue
            val sh = Sheet(s.attr("name") ?: "Sheet${sheets.size + 1}")
            z[target]?.let { bytes ->
                for (c in parseXml(bytes).all("c")) {
                    val (r, col) = parseRef(c.attr("r") ?: continue) ?: continue
                    val t = c.attr("t"); val v = c.child("v")?.text ?: ""; val f = c.child("f")?.text
                    val value = when (t) { "s" -> shared.getOrElse(v.toIntOrNull() ?: -1) { "" }; "inlineStr" -> c.all("t").joinToString("") { it.text }
                        "b" -> if (v == "1") "TRUE" else "FALSE"; else -> v }
                    sh.set(r, col, if (!f.isNullOrBlank()) "=$f" else value)
                    c.attr("s")?.toIntOrNull()?.let { xi -> xfs.getOrNull(xi)?.let { sh.setFmt(r, col, it) } }
                }
                runCatching { readCharts(z, target, sh) }
            }
            sheets += sh
        }
        return Workbook(sheets.ifEmpty { mutableListOf(Sheet("Sheet1")) })
    }


    // ------------------------------------------------------------------ styles
    private fun numCode(id: Int, code: String?): Int = when {
        id == 2 -> 1; id == 9 || id == 10 -> 2; id == 3 -> 3; id == 4 -> 4
        code != null && code.contains('%') -> 2
        code != null && code.replace("\"", "").trim().let { it == "0.00" } -> 1
        code != null && code.trim() == "#,##0" -> 3
        code != null && code.trim() == "#,##0.00" -> 4
        else -> 0
    }

    /** cellXfs index -> appearance (bold, italic, alignment, number format, solid fill). */
    internal fun readStyles(z: Map<String, ByteArray>): List<CellFmt> {
        val root = z["xl/styles.xml"]?.let { parseXml(it) } ?: return emptyList()
        val codes = root.all("numFmt").associate { (it.attr("numFmtId")?.toIntOrNull() ?: -1) to (it.attr("formatCode") ?: "") }
        val fonts = root.all("fonts").firstOrNull()?.kids("font")?.map { f -> (f.child("b") != null) to (f.child("i") != null) } ?: emptyList()
        val fills = root.all("fills").firstOrNull()?.kids("fill")?.map { f ->
            val p = f.child("patternFill"); val rgb = p?.child("fgColor")?.attr("rgb")
            if (p?.attr("patternType") == "solid" && rgb != null) rgb.toLongOrNull(16)?.toInt()?.let { if (rgb.length == 6) it or (0xFF shl 24) else it } ?: 0 else 0
        } ?: emptyList()
        return root.all("cellXfs").firstOrNull()?.kids("xf")?.map { xf ->
            val font = fonts.getOrNull(xf.attr("fontId")?.toIntOrNull() ?: 0) ?: (false to false)
            val id = xf.attr("numFmtId")?.toIntOrNull() ?: 0
            CellFmt(font.first, font.second, when (xf.child("alignment")?.attr("horizontal")) { "left" -> 1; "center" -> 2; "right" -> 3; else -> 0 },
                numCode(id, codes[id]), fills.getOrNull(xf.attr("fillId")?.toIntOrNull() ?: 0) ?: 0)
        } ?: emptyList()
    }

    private fun stylesXml(xfs: List<CellFmt>, fills: List<Int>): String {
        val sb = StringBuilder("<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
        sb.append("<fonts count=\"4\">")
        for (k in 0..3) sb.append("<font>${if (k and 1 != 0) "<b/>" else ""}${if (k and 2 != 0) "<i/>" else ""}<sz val=\"11\"/><name val=\"Calibri\"/></font>")
        sb.append("</fonts><fills count=\"${2 + fills.size}\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>")
        for (c in fills) sb.append("<fill><patternFill patternType=\"solid\"><fgColor rgb=\"${"%08X".format(c)}\"/><bgColor indexed=\"64\"/></patternFill></fill>")
        sb.append("</fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>")
        sb.append("<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"${xfs.size}\">")
        for (f in xfs) {
            val numId = intArrayOf(0, 2, 9, 3, 4)[f.num.coerceIn(0, 4)]
            val fontId = (if (f.bold) 1 else 0) + (if (f.italic) 2 else 0)
            val fillId = if (f.fill == 0) 0 else 2 + fills.indexOf(f.fill)
            sb.append("<xf numFmtId=\"$numId\" fontId=\"$fontId\" fillId=\"$fillId\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\"")
            if (f.align != 0) sb.append(" applyAlignment=\"1\"><alignment horizontal=\"${arrayOf("general", "left", "center", "right")[f.align]}\"/></xf>") else sb.append("/>")
        }
        return sb.append("</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>").toString()
    }

    // ------------------------------------------------------------------ charts
    private fun q(name: String) = "'" + name.replace("'", "''") + "'"
    private fun abs(r: Int, c: Int) = "\$${colName(c)}\$${r + 1}"
    private fun rangeRef(sheet: String, c: Int, r1: Int, r2: Int) = "${q(sheet)}!${abs(r1, c)}:${abs(r2, c)}"

    /** DrawingML chart part for [spec]; formulas refer to the cells, so Excel and LibreOffice draw it from the sheet data. */
    internal fun chartXml(sheetName: String, spec: ChartSpec): String {
        val first = spec.r1 + if (spec.header) 1 else 0
        val multi = spec.c2 > spec.c1
        val serCols = if (multi) (spec.c1 + 1..spec.c2).toList() else listOf(spec.c1)
        val ser = StringBuilder()
        serCols.forEachIndexed { k, c ->
            ser.append("<c:ser><c:idx val=\"$k\"/><c:order val=\"$k\"/>")
            ser.append(if (spec.header) "<c:tx><c:strRef><c:f>${esc(q(sheetName) + "!" + abs(spec.r1, c))}</c:f></c:strRef></c:tx>" else "<c:tx><c:v>Series ${k + 1}</c:v></c:tx>")
            if (multi) ser.append("<c:cat><c:strRef><c:f>${esc(rangeRef(sheetName, spec.c1, first, spec.r2))}</c:f></c:strRef></c:cat>")
            ser.append("<c:val><c:numRef><c:f>${esc(rangeRef(sheetName, c, first, spec.r2))}</c:f></c:numRef></c:val></c:ser>")
            if (spec.type == 2) return@forEachIndexed
        }
        val one = if (spec.type == 2) ser.toString().substringBefore("</c:ser>") + "</c:ser>" else ser.toString()
        val axes = "<c:axId val=\"111\"/><c:axId val=\"222\"/>"
        val plot = when (spec.type) {
            1 -> "<c:lineChart><c:grouping val=\"standard\"/><c:varyColors val=\"0\"/>$one<c:marker val=\"1\"/>$axes</c:lineChart>"
            2 -> "<c:pieChart><c:varyColors val=\"1\"/>$one<c:firstSliceAng val=\"0\"/></c:pieChart>"
            else -> "<c:barChart><c:barDir val=\"col\"/><c:grouping val=\"clustered\"/><c:varyColors val=\"0\"/>$one$axes</c:barChart>"
        }
        val ax = if (spec.type == 2) "" else "<c:catAx><c:axId val=\"111\"/><c:scaling><c:orientation val=\"minMax\"/></c:scaling><c:delete val=\"0\"/><c:axPos val=\"b\"/><c:crossAx val=\"222\"/></c:catAx>" +
            "<c:valAx><c:axId val=\"222\"/><c:scaling><c:orientation val=\"minMax\"/></c:scaling><c:delete val=\"0\"/><c:axPos val=\"l\"/><c:crossAx val=\"111\"/></c:valAx>"
        val title = if (spec.title.isBlank()) "<c:autoTitleDeleted val=\"1\"/>" else "<c:title><c:tx><c:rich><a:bodyPr/><a:p><a:r><a:t>${esc(spec.title)}</a:t></a:r></a:p></c:rich></c:tx><c:overlay val=\"0\"/></c:title><c:autoTitleDeleted val=\"0\"/>"
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><c:chartSpace xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
            "<c:chart>$title<c:plotArea><c:layout/>$plot$ax</c:plotArea><c:legend><c:legendPos val=\"b\"/></c:legend><c:plotVisOnly val=\"1\"/></c:chart></c:chartSpace>"
    }

    private fun drawingXml(count: Int, firstRow: Int, col: Int): String {
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
        for (k in 0 until count) {
            val r0 = firstRow + k * 17
            sb.append("<xdr:twoCellAnchor><xdr:from><xdr:col>$col</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>$r0</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from><xdr:to><xdr:col>${col + 8}</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>${r0 + 16}</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:to>")
            sb.append("<xdr:graphicFrame macro=\"\"><xdr:nvGraphicFramePr><xdr:cNvPr id=\"${k + 2}\" name=\"Chart ${k + 1}\"/><xdr:cNvGraphicFramePr/></xdr:nvGraphicFramePr><xdr:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/></xdr:xfrm>")
            sb.append("<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/chart\"><c:chart r:id=\"rId${k + 1}\"/></a:graphicData></a:graphic></xdr:graphicFrame><xdr:clientData/></xdr:twoCellAnchor>")
        }
        return sb.append("</xdr:wsDr>").toString()
    }

    /** Re-reads simple column / line / pie charts that point at cell ranges of [sh]. Other chart kinds are skipped. */
    /** Descendants whose element name matches ignoring any namespace prefix: some writers use a default namespace instead of "c:". */
    private fun Node.allLocal(name: String): List<Node> {
        val out = ArrayList<Node>()
        fun go(n: Node) { for (c in n.children) { if (c.name.substringAfterLast(':') == name) out += c; go(c) } }
        go(this); return out
    }
    private fun Node.attrLocal(k: String): String? = attrs.entries.firstOrNull { it.key.substringAfterLast(':') == k }?.value

    private fun readCharts(z: Map<String, ByteArray>, sheetPath: String, sh: Sheet) {
        fun relsOf(part: String): Map<String, String> {
            val dir = part.substringBeforeLast('/'); val file = part.substringAfterLast('/')
            val rels = z["$dir/_rels/$file.rels"] ?: return emptyMap()
            return parseXml(rels).all("Relationship").associate { it.attr("Id")!! to resolvePath(dir, it.attr("Target")!!) }
        }
        val sheetXml = parseXml(z[sheetPath] ?: return)
        val drawId = sheetXml.allLocal("drawing").firstOrNull()?.attrLocal("id") ?: return
        val drawPath = relsOf(sheetPath)[drawId] ?: return
        val drawing = parseXml(z[drawPath] ?: return); val dRels = relsOf(drawPath)
        for (ch in drawing.allLocal("chart")) {
            val xml = parseXml(z[dRels[ch.attrLocal("id")] ?: continue] ?: continue)
            val type = when { xml.allLocal("pieChart").any() -> 2; xml.allLocal("lineChart").any() -> 1; xml.allLocal("barChart").any() -> 0; else -> continue }
            val sers = xml.allLocal("ser").toList(); if (sers.isEmpty()) continue
            fun cells(f: String): Triple<Int, Int, Int>? {   // column, row1, row2
                val m = Regex("\\$?([A-Z]+)\\$?(\\d+)(?::\\$?[A-Z]+\\$?(\\d+))?$").find(f.substringAfterLast('!')) ?: return null
                val r1 = m.groupValues[2].toInt() - 1; val r2 = (m.groupValues[3].ifEmpty { m.groupValues[2] }).toInt() - 1
                return Triple(colIndex(m.groupValues[1]), r1, r2)
            }
            val vals = sers.mapNotNull { s -> s.allLocal("val").firstOrNull()?.allLocal("f")?.firstOrNull()?.text?.let { cells(it) } }
            if (vals.isEmpty()) continue
            val cat = sers.first().allLocal("cat").firstOrNull()?.allLocal("f")?.firstOrNull()?.text?.let { cells(it) }
            val header = sers.first().allLocal("tx").firstOrNull()?.allLocal("f")?.any() == true
            val firstRow = vals.first().second
            sh.charts += ChartSpec(type, if (header) firstRow - 1 else firstRow, cat?.first ?: vals.first().first, vals.first().third, vals.last().first, header,
                xml.allLocal("title").firstOrNull()?.allLocal("t")?.firstOrNull()?.text ?: "")
        }
    }

    private fun resolvePath(dir: String, target: String): String {
        if (target.startsWith("/")) return target.drop(1)
        val parts = ArrayList(dir.split('/'))
        for (p in target.split('/')) when (p) { ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex); "." -> {}; else -> parts += p }
        return parts.joinToString("/")
    }

    fun write(wb: Workbook, out: OutputStream) {
        val hdr = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        ZipOutputStream(out).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            val n = wb.sheets.size
            val xfs = listOf(CellFmt()) + wb.sheets.flatMap { it.fmts.values }.filter { !it.plain }.distinct()
            val fills = xfs.map { it.fill }.filter { it != 0 }.distinct()
            val chartSheets = wb.sheets.withIndex().filter { it.value.charts.isNotEmpty() }
            val chartNo = HashMap<Pair<Int, Int>, Int>(); var cn = 0
            chartSheets.forEach { (si, s) -> s.charts.indices.forEach { k -> chartNo[si to k] = ++cn } }
            put("[Content_Types].xml", "$hdr<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                (1..n).joinToString("") { "<Override PartName=\"/xl/worksheets/sheet$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" } +
                "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
                chartSheets.joinToString("") { (si, _) -> "<Override PartName=\"/xl/drawings/drawing${si + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawing+xml\"/>" } +
                (1..cn).joinToString("") { "<Override PartName=\"/xl/charts/chart$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawingml.chart+xml\"/>" } + "</Types>")
            put("_rels/.rels", "$hdr<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
            put("xl/workbook.xml", "$hdr<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>" +
                wb.sheets.mapIndexed { i, s -> "<sheet name=\"${esc(s.name.take(31))}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets><calcPr fullCalcOnLoad=\"1\"/></workbook>")
            put("xl/_rels/workbook.xml.rels", "$hdr<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                (1..n).joinToString("") { "<Relationship Id=\"rId$it\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet$it.xml\"/>" } +
                "<Relationship Id=\"rIdStyles\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>")
            put("xl/styles.xml", hdr + stylesXml(xfs, fills))
            wb.sheets.forEachIndexed { si, s ->
                val sb = StringBuilder("$hdr<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheetData>")
                val maxR = maxOf(s.rows, (s.fmts.keys.maxOfOrNull { (it shr 20).toInt() } ?: -1) + 1)
                val maxC = maxOf(s.cols, (s.fmts.keys.maxOfOrNull { (it and 0xFFFFF).toInt() } ?: -1) + 1)
                for (r in 0 until maxR) {
                    val cs = (0 until maxC).filter { s.raw(r, it).isNotEmpty() || s.fmts.containsKey(cellKey(r, it)) }
                    if (cs.isEmpty()) continue
                    sb.append("<row r=\"${r + 1}\">")
                    for (c in cs) {
                        val t = s.raw(r, c); val ref = refName(r, c)
                        val xi = xfs.indexOf(s.fmtOf(r, c)); val sAttr = if (xi > 0) " s=\"$xi\"" else ""
                        when {
                            t.isEmpty() -> sb.append("<c r=\"$ref\"$sAttr/>")
                            t.startsWith("=") -> { val v = s.value(r, c)
                                when (v) { is Double -> sb.append("<c r=\"$ref\"$sAttr><f>${esc(t.drop(1))}</f><v>$v</v></c>")
                                    is Boolean -> sb.append("<c r=\"$ref\"$sAttr t=\"b\"><f>${esc(t.drop(1))}</f><v>${if (v) 1 else 0}</v></c>")
                                    else -> sb.append("<c r=\"$ref\"$sAttr t=\"str\"><f>${esc(t.drop(1))}</f><v>${esc(v.toString())}</v></c>") } }
                            t.toDoubleOrNull() != null -> sb.append("<c r=\"$ref\"$sAttr><v>$t</v></c>")
                            else -> sb.append("<c r=\"$ref\"$sAttr t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(t)}</t></is></c>")
                        }
                    }
                    sb.append("</row>")
                }
                sb.append("</sheetData>")
                if (s.charts.isNotEmpty()) sb.append("<drawing r:id=\"rId1\"/>")
                sb.append("</worksheet>")
                put("xl/worksheets/sheet${si + 1}.xml", sb.toString())
                if (s.charts.isNotEmpty()) {
                    put("xl/worksheets/_rels/sheet${si + 1}.xml.rels", "$hdr<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing\" Target=\"../drawings/drawing${si + 1}.xml\"/></Relationships>")
                    put("xl/drawings/drawing${si + 1}.xml", drawingXml(s.charts.size, 1, maxC + 1))
                    put("xl/drawings/_rels/drawing${si + 1}.xml.rels", "$hdr<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                        s.charts.indices.joinToString("") { k -> "<Relationship Id=\"rId${k + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart\" Target=\"../charts/chart${chartNo[si to k]}.xml\"/>" } + "</Relationships>")
                    s.charts.forEachIndexed { k, spec -> put("xl/charts/chart${chartNo[si to k]}.xml", chartXml(s.name.take(31), spec)) }
                }
            }
        }
    }

    fun readCsv(input: InputStream): Workbook {
        val text = input.bufferedReader().readText().removePrefix("\uFEFF")
        val sh = Sheet("Sheet1")
        val first = text.lineSequence().firstOrNull() ?: ""
        val delim = listOf(',', ';', '\t').maxByOrNull { d -> first.count { it == d } } ?: ','
        var r = 0; var c = 0; val sb = StringBuilder(); var q = false; var i = 0
        fun endCell() { sh.set(r, c, sb.toString()); sb.clear(); c++ }
        while (i < text.length) {
            val ch = text[i]
            when {
                q && ch == '"' && i + 1 < text.length && text[i + 1] == '"' -> { sb.append('"'); i++ }
                ch == '"' -> q = !q
                !q && ch == delim -> endCell()
                !q && ch == '\n' -> { endCell(); r++; c = 0 }
                !q && ch == '\r' -> {}
                else -> sb.append(ch)
            }
            i++
        }
        if (sb.isNotEmpty() || c > 0) endCell()
        return Workbook(mutableListOf(sh))
    }

    fun writeCsv(s: Sheet, out: OutputStream) {
        val w = out.bufferedWriter()
        for (r in 0 until s.rows) {
            w.write((0 until s.cols).joinToString(",") { c ->
                val v = s.display(r, c)
                if (v.any { it == ',' || it == '"' || it == '\n' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
            }); w.write("\n")
        }
        w.flush()
    }
}
