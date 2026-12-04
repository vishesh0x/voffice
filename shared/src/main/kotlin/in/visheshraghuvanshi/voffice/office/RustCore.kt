package `in`.visheshraghuvanshi.voffice.office

import documents.core.CellEntry
import documents.core.CellFormat
import documents.core.ChartInfo
import documents.core.FilterColumn
import documents.core.FilterRec
import documents.core.CoreException
import documents.core.SheetEngine
import documents.core.coreVersion
import java.io.IOException

/**
 * Glue to the Rust spreadsheet core (rust/core/src/{sheet,xlsx,ods,csv}.rs). The XLSX, ODS and CSV codecs run natively: a file is read
 * into native [SheetEngine]s and copied into the Compose-observable [Sheet] model the screens edit; saving copies the model back into
 * engines and lets Rust write the package. Formula evaluation still uses the Kotlin [Sheet] (both engines run the shared case file
 * rust/testdata/engine_cases.tsv, so they agree); moving evaluation needs a batched API first, because one JNA call per visible cell
 * would cost more than evaluating in Kotlin.
 */
object RustCore {
    /** Version string of the loaded native library (throws if it did not load). */
    fun version(): String = coreVersion()

    // ---------------------------------------------------------------- model <-> engine

    private fun CellFmt.native() = CellFormat(bold, italic, align, num, fill, underline, color)
    private fun CellFormat.kotlin() = CellFmt(bold, italic, align, num, fill, underline, color)
    private fun ChartSpec.native() = ChartInfo(type, r1.toUInt(), c1.toUInt(), r2.toUInt(), c2.toUInt(), header, title)
    private fun ChartInfo.kotlin() = ChartSpec(kind, r1.toInt(), c1.toInt(), r2.toInt(), c2.toInt(), header, title)

    /** A native engine holding [sheet]'s cells, formats, charts and name. The caller owns it and must [SheetEngine.close] it. */
    fun engineFor(sheet: Sheet): SheetEngine {
        val e = SheetEngine()
        try {
            // load() replaces the whole native sheet (name, formats and charts included), so it must come first.
            e.load(sheet.cells.map { (k, v) -> CellEntry((k shr 20).toUInt(), (k and 0xFFFFF).toUInt(), v) })
            e.setName(sheet.name)
            for ((k, f) in sheet.fmts) e.setFormat((k shr 20).toUInt(), (k and 0xFFFFF).toUInt(), f.native())
            for (c in sheet.charts) e.addChart(c.native())
            for ((c, w) in sheet.colWidths) e.setColWidth(c.toUInt(), w)
            e.setFreeze(sheet.freezeRows.toUInt(), sheet.freezeCols.toUInt())
            e.setCond(sheet.cond.map { c -> documents.core.CondRec(c.r1.toUInt(), c.c1.toUInt(), c.r2.toUInt(), c.c2.toUInt(), c.op.toUByte(), c.v1, c.v2, c.fill.toUInt(), c.color.toUInt(), c.bold) })
            e.setValidations(sheet.validations.map { v -> documents.core.ValidationRec(v.r1.toUInt(), v.c1.toUInt(), v.r2.toUInt(), v.c2.toUInt(), v.kind.toUByte(), v.op.toUByte(), v.v1, v.v2, v.items, v.allowBlank, v.errorTitle, v.error) })
            e.setMerges(sheet.merges.map { m -> listOf(m.r1, m.c1, m.r2, m.c2).map { it.toUInt() } })
            e.setFilter(sheet.filter?.let { f -> FilterRec(f.row.toUInt(), f.c1.toUInt(), f.c2.toUInt(), f.cols.map { (c, v) -> FilterColumn(c.toUInt(), v.toList()) }) })
        } catch (t: Throwable) { e.close(); throw t }
        return e
    }

    /** Copies a native engine into a new Kotlin [Sheet]. Does not close [e]. */
    fun sheetOf(e: SheetEngine): Sheet {
        val s = Sheet(e.name().ifBlank { "Sheet1" })   // CSV has no sheet names
        for (c in e.entries()) s.set(c.row.toInt(), c.col.toInt(), c.raw)
        for (f in e.formats()) s.setFmt(f.row.toInt(), f.col.toInt(), f.format.kotlin())
        for (c in e.charts()) s.charts += c.kotlin()
        for (w in e.colWidths()) s.colWidths[w.col.toInt()] = w.width
        s.filter = e.filter()?.let { f -> AutoFilter(f.row.toInt(), f.c1.toInt(), f.c2.toInt(), f.cols.associate { it.col.toInt() to it.values.toSet() }) }
        for (c in e.cond()) s.cond += CondRule(c.r1.toInt(), c.c1.toInt(), c.r2.toInt(), c.c2.toInt(), c.op.toInt(), c.v1, c.v2, c.fill.toInt(), c.color.toInt(), c.bold)
        for (v in e.validations()) s.validations += Validation(v.r1.toInt(), v.c1.toInt(), v.r2.toInt(), v.c2.toInt(), v.kind.toInt(), if (v.kind.toInt() == Validation.LIST) CondRule.BETWEEN else v.op.toInt(), v.v1, v.v2, v.items, v.allowBlank, v.errorTitle, v.error)
        for (m in e.merges()) if (m.size == 4) s.merges += Merge(m[0].toInt(), m[1].toInt(), m[2].toInt(), m[3].toInt())
        e.freeze().let { f -> s.freezeRows = f.getOrElse(0) { 0u }.toInt(); s.freezeCols = f.getOrElse(1) { 0u }.toInt() }
        return s
    }

    private inline fun <T> engines(wb: Workbook, block: (List<SheetEngine>) -> T): T {
        val list = ArrayList<SheetEngine>(wb.sheets.size)
        try { wb.sheets.forEach { list += engineFor(it) }; return block(list) } finally { list.forEach { it.close() } }
    }

    private fun workbookOf(list: List<SheetEngine>): Workbook = try {
        Workbook(list.map(::sheetOf).toMutableList().ifEmpty { mutableListOf(Sheet("Sheet1")) })
    } finally { list.forEach { it.close() } }

    /** Native errors become IOExceptions, which the screens already report as "can't open / can't save". */
    private inline fun <T> native(block: () -> T): T = try { block() } catch (e: CoreException) { throw IOException(e.message ?: "Invalid file", e) }

    // ---------------------------------------------------------------- codecs
    // The FFI functions are called fully qualified: they share names with these members, and an unqualified readXlsx(bytes) would
    // resolve to the member itself and recurse.

    fun readXlsx(bytes: ByteArray): Workbook = native { workbookOf(documents.core.readXlsx(bytes)) }
    fun writeXlsx(wb: Workbook): ByteArray = native { engines(wb) { documents.core.writeXlsx(it) } }

    fun readOds(bytes: ByteArray): Workbook = native { workbookOf(documents.core.readOds(bytes)) }
    fun writeOds(wb: Workbook): ByteArray = native { engines(wb) { documents.core.writeOds(it) } }

    /** CSV text (UTF-8, optional BOM; the delimiter is detected). */
    fun readCsv(bytes: ByteArray): Workbook = native { workbookOf(listOf(documents.core.readCsv(String(bytes, Charsets.UTF_8)))) }
    /** The displayed values of [sheet] as CSV. */
    fun writeCsv(sheet: Sheet): ByteArray = native { engineFor(sheet).use { it.toCsv().toByteArray(Charsets.UTF_8) } }

    // ---------------------------------------------------------------- checks

    /**
     * Compares both engines on every cell and returns the differences ("B3: kotlin=… rust=…"). An empty list means identical results.
     * The native engine here holds one sheet, so formulas that read other sheets ("Sales!B2") are left out; the file writers evaluate
     * those with the whole workbook (SheetRefsTest).
     */
    fun parity(sheet: Sheet): List<String> = engineFor(sheet).use { e ->
        sheet.cells.keys.sorted().mapNotNull { k ->
            val r = (k shr 20).toInt(); val c = (k and 0xFFFFF).toInt()
            if (sheet.raw(r, c).startsWith("=") && sheet.raw(r, c).contains('!')) return@mapNotNull null
            val kt = sheet.shown(r, c); val rs = e.shown(r.toUInt(), c.toUInt())
            if (kt == rs) null else "${refName(r, c)}: kotlin=$kt rust=$rs"
        }
    }
}
