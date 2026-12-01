package `in`.visheshraghuvanshi.documents.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetFeaturesTest {
    private fun sales() = Sheet("Data").also { s ->
        listOf("A1" to "Month", "B1" to "Sales", "C1" to "Cost", "A2" to "Jan", "B2" to "10", "C2" to "4", "A3" to "Feb", "B3" to "20", "C3" to "5")
            .forEach { (ref, v) -> val (r, c) = parseRef(ref)!!; s.set(r, c, v) }
    }

    @Test fun numberFormats() {
        assertEquals("1,234.50", fmtNum(1234.5, 4)); assertEquals("26%", fmtNum(0.256, 2)); assertEquals("2.00", fmtNum(2.0, 1))
        assertEquals("1,234,567", fmtNum(1234567.0, 3)); assertEquals("3", fmtNum(3.0, 0))
    }

    @Test fun shownAppliesFormatButValueStaysExact() {
        val s = Sheet("S"); s.set(0, 0, "=1/3"); s.setFmt(0, 0, CellFmt(num = 1))
        assertEquals("0.33", s.shown(0, 0)); assertTrue((s.value(0, 0) as Double) > 0.3333)
    }

    @Test fun formatsMoveWithRowsAndUndoRestoresThem() {
        val s = Sheet("S"); s.set(1, 0, "x"); s.setFmt(1, 0, CellFmt(bold = true))
        s.insertRow(0)
        assertTrue(s.fmtOf(2, 0).bold); assertTrue(s.fmtOf(1, 0).plain)
        val snap = s.snapshot(); s.setFmt(2, 0, CellFmt()); assertTrue(s.fmtOf(2, 0).plain)
        s.restore(snap); assertTrue(s.fmtOf(2, 0).bold)
    }

    @Test fun plainFormatIsNotStored() { val s = Sheet("S"); s.setFmt(0, 0, CellFmt()); assertTrue(s.fmts.isEmpty()) }

    @Test fun chartDataWithHeadersAndCategories() {
        val d = sales().chartData(ChartSpec(0, 0, 0, 2, 2, header = true))
        assertEquals(listOf("Jan", "Feb"), d.categories)
        assertEquals(listOf("Sales" to listOf(10.0, 20.0), "Cost" to listOf(4.0, 5.0)), d.series)
    }

    @Test fun chartDataSingleColumnUsesRowNumbers() {
        val d = sales().chartData(ChartSpec(1, 1, 1, 2, 1, header = false))
        assertEquals(listOf("1", "2"), d.categories); assertEquals(listOf("Series 1" to listOf(10.0, 20.0)), d.series)
    }

    @Test fun chartXmlPointsAtTheCells() {
        val xml = Xlsx.chartXml("Data", ChartSpec(0, 0, 0, 2, 2, header = true, title = "Q1"))
        assertTrue(xml.contains("<c:barChart>")); assertTrue(xml.contains("!\$B\$2:\$B\$3")); assertTrue(xml.contains("!\$C\$2:\$C\$3"))
        assertTrue(xml.contains("!\$A\$2:\$A\$3")); assertTrue(xml.contains("<a:t>Q1</a:t>"))
    }

    @Test fun pieChartKeepsOneSeriesAndLineChartAllOfThem() {
        val pie = Xlsx.chartXml("Data", ChartSpec(2, 0, 0, 2, 2, header = true))
        assertTrue(pie.contains("<c:pieChart>")); assertEquals(1, Regex("<c:ser>").findAll(pie).count())
        val line = Xlsx.chartXml("Data", ChartSpec(1, 0, 0, 2, 2, header = true))
        assertTrue(line.contains("<c:lineChart>")); assertEquals(2, Regex("<c:ser>").findAll(line).count())
    }
}
