package `in`.visheshraghuvanshi.voffice.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sheet tab operations (rename rules, duplicate, delete) and find & replace across cells. */
class SheetOpsTest {
    private fun book(): Workbook {
        val a = Sheet("Data"); a.set(0, 0, "Apple pie"); a.set(1, 0, "apple"); a.set(2, 0, "Pear"); a.set(3, 0, "=LEN(A1)")
        a.setFmt(0, 0, CellFmt(bold = true, underline = true, color = 0xFFC00000.toInt()))
        val b = Sheet("Sum"); b.set(0, 0, "=Data!A4")
        return Workbook(mutableListOf(a, b))
    }

    @Test fun findIgnoresCaseAndGoesRowByRow() {
        val s = book().sheets[0]
        assertEquals(listOf(0 to 0, 1 to 0), findCells(s, "APPLE"))
        assertEquals(listOf(3 to 0), findCells(s, "len("))   // formulas are searched as written
        assertTrue(findCells(s, "").isEmpty())
    }

    @Test fun replaceAllChangesEveryMatchAndFormulasFollow() {
        val wb = book(); val s = wb.sheets[0]
        assertEquals(2, replaceCells(s, "apple", "Plum $1"))
        assertEquals("Plum $1 pie", s.cells[cellKey(0, 0)]); assertEquals("Plum $1", s.cells[cellKey(1, 0)])
        assertEquals("11", s.shown(3, 0))
        assertEquals("11", wb.sheets[1].shown(0, 0))
        assertEquals(0, replaceCells(s, "nothing", "x"))
    }

    @Test fun duplicateCopiesCellsAndFormats() {
        val wb = book()
        val c = wb.duplicateSheet(0)!!
        assertEquals(listOf("Data", "Data (2)", "Sum"), wb.sheets.map { it.name })
        assertEquals(wb.sheets[0].cells.toMap(), c.cells.toMap())
        assertTrue(c.fmtOf(0, 0).underline); assertEquals(0xFFC00000.toInt(), c.fmtOf(0, 0).color)
        c.set(2, 0, "Changed"); assertEquals("Pear", wb.sheets[0].cells[cellKey(2, 0)])
        assertEquals("Data (3)", wb.duplicateSheet(0)!!.name)
        assertNull(wb.duplicateSheet(9))
    }

    @Test fun deleteKeepsOneSheet() {
        val wb = book()
        assertTrue(wb.removeSheet(1)); assertEquals(listOf("Data"), wb.sheets.map { it.name })
        assertFalse(wb.removeSheet(0)); assertFalse(wb.removeSheet(5))
    }

    @Test fun sheetNames() {
        val wb = book()
        assertTrue(wb.nameOk("Totals")); assertFalse(wb.nameOk("sum")); assertTrue(wb.nameOk("Sum", wb.sheets[1]))
        assertFalse(wb.nameOk("")); assertFalse(wb.nameOk("a/b")); assertFalse(wb.nameOk("x".repeat(32)))
    }
}
