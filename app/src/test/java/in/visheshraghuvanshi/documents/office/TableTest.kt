package `in`.visheshraghuvanshi.documents.office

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
}
