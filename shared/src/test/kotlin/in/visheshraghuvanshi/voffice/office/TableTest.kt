package `in`.visheshraghuvanshi.voffice.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TableTest {
    private fun tableDoc(): DocModel {
        val p = Para().also { it.table = TableData(listOf(listOf("Name", "Qty"), listOf("Pen", "2"))) }
        return DocModel(listOf(Para(PStyle.BODY, "Intro"), p))
    }

    @Test fun blankTableHasRequestedShape() { val t = TableData.blank(2, 3); assertEquals(2, t.rowCount); assertEquals(3, t.colCount) }

    @Test fun rowsAndColumnsCanBeAddedAndRemoved() {
        val t = TableData.blank(2, 2)
        t.addRow(1); t.addCol(1)
        assertEquals(3, t.rowCount); assertEquals(3, t.colCount)
        t.cells.forEach { assertEquals(3, it.size) }
        t.delRow(0); t.delCol(0)
        assertEquals(2, t.rowCount); assertEquals(2, t.colCount)
    }

    @Test fun lastRowAndColumnAreKept() {
        val t = TableData.blank(1, 1); t.delRow(0); t.delCol(0)
        assertEquals(1, t.rowCount); assertEquals(1, t.colCount)
    }

    @Test fun plainTextExportsKeepRows() {
        assertEquals("Intro\nName\tQty\nPen\t2", Docx.toPlain(tableDoc()))
        assertEquals(listOf("Intro", "Name\tQty", "Pen\t2"), tableDoc().flatText().map { it.text })
    }

    @Test fun markdownUsesPipeTable() {
        val md = Docx.toMarkdown(tableDoc())
        assertTrue(md.contains("| Name | Qty |\n| --- | --- |\n| Pen | 2 |"))
    }

    @Test fun tableWordsAreCounted() = assertEquals(5, tableDoc().wordCount)

    @Test fun linesAndColumnWidthsSurviveDocxOdtRtf() {
        for (lines in listOf(false, true)) {
            val t = TableData(listOf(listOf("Your Name", "123 Your Street"), listOf("Experience", "Skills")), lines, listOf(7170f, 3300f))
            assertEquals(listOf(7170f / 10470f, 3300f / 10470f), t.fractions())
            val m = DocModel(listOf(Para(PStyle.BODY, "Intro"), Para().also { it.table = t }))
            for (ext in listOf("docx", "odt", "rtf")) {
                val bytes = java.io.ByteArrayOutputStream().also { Formats.writeDoc(m, "x.$ext", it) }.toByteArray()
                val back = Formats.readDoc(bytes.inputStream(), ext).paras.firstNotNullOfOrNull { it.table } ?: error("$ext lines=$lines: no table in " + String(bytes).takeLast(1500))
                assertEquals("$ext lines=$lines", lines, back.borders)
                back.fractions().zip(t.fractions()).forEach { (a, b) -> assertEquals("$ext widths", b, a, 0.01f) }
                assertEquals(ext, "Skills", back.cells[1][1])
            }
        }
        val t = TableData(listOf(listOf("a", "b", "c")), widths = listOf(1f, 2f, 1f))
        t.delCol(1); assertEquals(listOf(0.5f, 0.5f), t.fractions())
        t.addCol(1); assertEquals(3, t.widths.size)
        val snap = t.snap(); t.borders = false; assertEquals(true, snap.toTable().borders)
    }
}
