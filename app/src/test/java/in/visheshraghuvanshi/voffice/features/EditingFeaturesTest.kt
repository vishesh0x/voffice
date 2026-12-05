package `in`.visheshraghuvanshi.voffice.features

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.test.core.app.ApplicationProvider
import `in`.visheshraghuvanshi.voffice.office.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import `in`.visheshraghuvanshi.voffice.office.readDoc
import `in`.visheshraghuvanshi.voffice.office.readSheet

/**
 * Editing operations and every writer, driven through the same APIs the screens use (DeckScreen: DeckDoc / outlineToDeck / Pptx.write;
 * SheetScreen: Sheet + Formats.readSheet / writeSheet; WordScreen: Runs, Para, Formats.readDoc / writeDoc).
 *
 * Every saved file is also left in build/outputs/interop/ so src/test/resources/check_interop.sh can open each one in LibreOffice.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditingFeaturesTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val interop = File("build/outputs/interop").apply { mkdirs() }
    private fun corpus(name: String) = File(javaClass.classLoader!!.getResource("corpus/$name").toURI())
    private fun save(name: String, bytes: ByteArray) = File(interop, name).also { it.writeBytes(bytes) }

    // ================================================================= slides

    private fun openDeck(name: String, bytes: ByteArray): DeckDoc = readZip(bytes.inputStream()).let { if (name.endsWith(".odp")) OdpDoc(it) else PptxDoc(it) }
    private fun texts(d: Deck) = d.slides.map { s -> s.shapes.flatMap { it.lines }.map { it.text } }
    private fun bytesOf(d: DeckDoc) = ByteArrayOutputStream().also { d.write(it) }.toByteArray()

    private fun png(w: Int = 64, h: Int = 32): ImageBlock {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3D5FA8.toInt()) }
        val raw = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return ImageBlock.from(raw) ?: error("generated PNG not decodable")
    }

    private val deckFiles = listOf("launch.pptx", "lo-launch.pptx", "classic-4x3.pptx", "launch.odp")
    /** The shape kinds DeckScreen offers (ui/DeckScreen.kt, "Pictures & shapes"). */
    private val shapeKinds = listOf("rect", "roundRect", "ellipse", "triangle", "rightArrow", "star5")

    @Test fun unchangedDecksRoundTripIdentically() {
        for (name in deckFiles) {
            val orig = corpus(name).readBytes()
            val a = openDeck(name, orig)
            assertFalse("$name opens unchanged", a.changed)
            val b = openDeck(name, bytesOf(a))
            assertEquals("$name slide count", a.deck().slides.size, b.deck().slides.size)
            assertEquals("$name texts", texts(a.deck()), texts(b.deck()))
            assertEquals("$name pictures", a.deck().slides.map { s -> s.shapes.count { it.image != null } }, b.deck().slides.map { s -> s.shapes.count { it.image != null } })
        }
    }

    /** Retyping every line unchanged (what the text panel does when a field is touched) must not alter what the reader shows. */
    @Test fun settingEveryLineToItsOwnTextIsANoOp() {
        for (name in deckFiles) {
            val d = openDeck(name, corpus(name).readBytes())
            val before = texts(d.deck())
            for (s in d.deck().slides) for (l in s.shapes.flatMap { it.lines }) d.setText(l, l.text)
            assertEquals("$name in memory", before, texts(d.deck()))
            assertEquals("$name after save", before, texts(openDeck(name, bytesOf(d)).deck()))
        }
    }

    @Test fun slideEditsSurviveSaving() {
        for (name in deckFiles) {
            val d = openDeck(name, corpus(name).readBytes())
            val n0 = d.deck().slides.size
            assertTrue("$name supports pictures and shapes", d.supportsObjects)

            // Text: the first line of slide 1 and the last line of the last slide.
            val first = d.deck().slides[0].shapes.flatMap { it.lines }.first()
            d.setText(first, "Edited title ✓ हिंदी")
            assertEquals("$name setText visible", "Edited title ✓ हिंदी", d.deck().slides[0].shapes.flatMap { it.lines }.first().text)
            assertTrue("$name marked changed", d.changed)

            // Objects on slide 1: a picture and every shape kind.
            assertTrue("$name addPicture", d.addPicture(0, png()))
            for ((k, kind) in shapeKinds.withIndex()) assertTrue("$name addShape $kind", d.addShape(0, kind, 0xFF4F7CAC.toInt() + k))
            var objs = d.objects(0).filter { !it.fromFile }
            assertEquals("$name object kinds", listOf("picture") + shapeKinds, objs.map { it.kind })
            val pic = objs[0]
            assertEquals("$name picture keeps aspect", 2f, pic.aspect, 0.05f)
            // Move / resize / recolour a shape; resize the picture (keeps its aspect).
            val star = objs.first { it.kind == "star5" }
            d.updateObject(0, star.id, 0.1f, 0.2f, 0.25f, 0.3f, 0xFFE07A5F.toInt())
            d.updateObject(0, pic.id, 0.5f, 0.05f, 0.2f, 0.9f, null)
            objs = d.objects(0).filter { !it.fromFile }
            objs.first { it.id == star.id }.let {
                assertEquals("$name star x", 0.1f, it.x, 0.01f); assertEquals("$name star y", 0.2f, it.y, 0.01f)
                assertEquals("$name star w", 0.25f, it.w, 0.01f); assertEquals("$name star h", 0.3f, it.h, 0.01f)
                assertEquals("$name star colour", 0xFFE07A5F.toInt(), it.color)
            }
            objs.first { it.id == pic.id }.let { assertEquals("$name picture w", 0.2f, it.w, 0.01f); assertEquals("$name picture aspect kept", 2f, it.w / it.h * (d.deck().wPt / d.deck().hPt), 0.05f) }
            val tri = objs.first { it.kind == "triangle" }
            d.removeObject(0, tri.id)
            val kindsAfter = listOf("picture") + shapeKinds.filter { it != "triangle" }
            assertEquals("$name removeObject", kindsAfter, d.objects(0).filter { !it.fromFile }.map { it.kind })
            assertEquals("$name picture drawn in memory", 1, d.deck().slides[0].shapes.count { it.image != null } - openDeck(name, corpus(name).readBytes()).deck().slides[0].shapes.count { it.image != null })

            // Slides: duplicate slide 1 (with its objects), move the copy to the end, delete the original second slide.
            d.duplicate(0)
            assertEquals("$name duplicate count", n0 + 1, d.deck().slides.size)
            assertEquals("$name duplicate text", texts(d.deck())[0], texts(d.deck())[1])
            assertEquals("$name duplicate objects", kindsAfter, d.objects(1).filter { !it.fromFile }.map { it.kind })
            d.move(1, n0)
            assertEquals("$name moved copy is last", texts(d.deck())[0], texts(d.deck())[n0])
            val secondBefore = texts(d.deck())[1]
            if (n0 > 1) { d.delete(1); assertEquals("$name delete count", n0, d.deck().slides.size); assertFalse("$name deleted slide gone", texts(d.deck()).getOrNull(1) == secondBefore && n0 == 2) }
            val last = d.deck().slides.size - 1
            val lastLine = d.deck().slides[last].shapes.flatMap { it.lines }.last()
            d.setText(lastLine, "The very end")

            val expected = texts(d.deck())
            val expectedObjs = d.objects(0).filter { !it.fromFile }.map { it.kind to listOf(it.x, it.y, it.w, it.h) }
            val ext = name.substringAfterLast('.')
            val out = bytesOf(d)
            save("edited-" + name.substringBeforeLast('.') + "." + ext, out)

            val r = openDeck(name, out)
            val rd = r.deck()
            assertEquals("$name reopened slide count", expected.size, rd.slides.size)
            assertEquals("$name reopened texts", expected, texts(rd))
            assertEquals("$name reopened title", "Edited title ✓ हिंदी", texts(rd)[0][0])
            assertEquals("$name reopened last line", "The very end", texts(rd)[last].last())
            val got = r.objects(0).filter { !it.fromFile }.map { it.kind to listOf(it.x, it.y, it.w, it.h) }
            assertEquals("$name reopened object kinds", expectedObjs.map { it.first }, got.map { it.first })
            for ((e, g) in expectedObjs.zip(got)) for (k in 0..3) assertEquals("$name reopened ${e.first} geometry[$k]", e.second[k], g.second[k], 0.01f)
            assertEquals("$name reopened star colour", 0xFFE07A5F.toInt(), r.objects(0).filter { !it.fromFile }.first { it.kind == "star5" }.color)
            assertTrue("$name reopened picture is drawn", rd.slides[0].shapes.any { it.image != null && it.image!!.width == 64 })
            assertTrue("$name copy at the end keeps its picture", rd.slides[last].shapes.any { it.image != null && it.image!!.width == 64 })
            assertEquals("$name copy at the end keeps its objects", kindsAfter, r.objects(last).filter { !it.fromFile }.map { it.kind })
        }
    }

    @Test fun duplicatedSlideKeepsAddedPictureAfterSaving() {
        for (name in deckFiles) {
            val d = openDeck(name, corpus(name).readBytes())
            assertTrue(d.addPicture(0, png()))
            d.duplicate(0)
            val r = openDeck(name, bytesOf(d)).deck()
            for (i in 0..1) assertTrue("$name slide ${i + 1} draws the added picture", r.slides[i].shapes.any { it.image?.width == 64 })
        }
    }

    @Test fun newDeckFromOutline() {
        for (theme in BThemes) {
            val outline = listOf(BSlide("Roadmap 2027"), BSlide("Plan", "Research\n\nBuild\nShip ✓"), BSlide("", "Only body"))
            val deck = outlineToDeck(outline, theme)
            val bytes = ByteArrayOutputStream().also { Pptx.write(deck, it) }.toByteArray()
            if (theme === BThemes[0]) save("outline.pptx", bytes)
            val r = PptxDoc(readZip(bytes.inputStream()))
            val rd = r.deck()
            assertEquals("${theme.name} slides", 3, rd.slides.size)
            assertEquals("${theme.name} texts", listOf(listOf("Roadmap 2027"), listOf("Plan", "Research", "Build", "Ship ✓"), listOf("Untitled", "Only body")), texts(rd))
            assertEquals("${theme.name} background", theme.bg, rd.slides[1].bg)
            assertTrue("${theme.name} bullets", rd.slides[1].shapes.flatMap { it.lines }.drop(1).all { it.bullet })
            assertEquals("${theme.name} 16:9", 960f, rd.wPt, 1f)
            // The new deck can then be edited in place like any other file.
            r.setText(rd.slides[0].shapes.flatMap { it.lines }.first(), "Renamed")
            assertTrue(r.addShape(1, "ellipse", 0xFF81B29A.toInt()))
            val again = PptxDoc(readZip(bytesOf(r).inputStream()))
            assertEquals("Renamed", texts(again.deck())[0][0]); assertEquals(listOf("ellipse"), again.objects(1).filter { !it.fromFile }.map { it.kind })
        }
    }

    @Test fun legacyPptBecomesAnEditablePptx() {
        val outline = Legacy.readPpt(corpus("launch.ppt").readBytes())
        assertTrue("ppt slides", outline.size >= 5)
        assertEquals("Product launch", outline[0].title)
        val bytes = ByteArrayOutputStream().also { Pptx.write(outlineToDeck(outline, BThemes[0]), it) }.toByteArray()
        save("from-ppt.pptx", bytes)
        val rd = PptxDoc(readZip(bytes.inputStream())).deck()
        assertEquals(outline.size, rd.slides.size)
        for ((i, s) in outline.withIndex()) {
            val t = texts(rd)[i]
            assertEquals("slide ${i + 1} title", s.title.ifBlank { if (i == 0 && s.body.isBlank()) "Title" else "Untitled" }, t[0])
            assertEquals("slide ${i + 1} body", s.body.lines().filter { it.isNotBlank() }.map { it.trim() }, t.drop(1))
        }
        assertTrue("Agenda slide", texts(rd).any { it.firstOrNull() == "Agenda" })
    }

    // ================================================================= sheets

    private fun sales(): Sheet = Sheet("Sales").apply {
        listOf(listOf("Item", "Qty", "Price", "Total"), listOf("Pens", "12", "1.5", "=B2*C2"), listOf("Ink", "3", "4.25", "=B3*C3"),
            listOf("Paper", "30", "0.1", "=B4*C4"), listOf("Total", "=SUM(B2:B4)", "=AVERAGE(C2:C4)", "=SUM(D2:D4)"))
            .forEachIndexed { r, row -> row.forEachIndexed { c, v -> set(r, c, v) } }
    }

    @Test fun sheetFormulas() {
        val s = sales()
        assertEquals("18", s.display(1, 3)); assertEquals("12.75", s.display(2, 3)); assertEquals("3", s.display(3, 3))
        assertEquals("45", s.display(4, 1)); assertEquals("1.95", s.display(4, 2)); assertEquals("33.75", s.display(4, 3))
        s.set(1, 4, "=IF(B2>10,\"bulk\",\"few\")"); s.set(2, 4, "=IF(B3>10,\"bulk\",\"few\")")
        s.set(1, 5, "=ROUND(10/3,2)"); s.set(2, 5, "=ROUND(C3*1.07,1)"); s.set(3, 5, "=ROUND(1234.5,-2)")
        s.set(1, 6, "=A2&\" x\"&B2"); s.set(2, 6, "=CONCATENATE(A3,\"-\",B3)"); s.set(3, 6, "=UPPER(A4)&LEN(A4)")
        assertEquals("bulk", s.display(1, 4)); assertEquals("few", s.display(2, 4))
        assertEquals("3.33", s.display(1, 5)); assertEquals("4.5", s.display(2, 5)); assertEquals("1200", s.display(3, 5))
        assertEquals("Pens x12", s.display(1, 6)); assertEquals("Ink-3", s.display(2, 6)); assertEquals("PAPER5", s.display(3, 6))
        // Editing an input recalculates its dependants.
        s.set(1, 1, "20"); assertEquals("30", s.display(1, 3)); assertEquals("53", s.display(4, 1)); assertEquals("45.75", s.display(4, 3)); assertEquals("bulk", s.display(1, 4))
        s.set(5, 0, "=1/0"); assertEquals("#DIV/0!", s.display(5, 0))
        s.set(5, 1, "=A6+1"); assertEquals("#DIV/0!", s.display(5, 1))
        s.set(5, 2, "=C6"); assertEquals("#CIRC!", s.display(5, 2))
        assertEquals("Kotlin and Rust engines agree", emptyList<String>(), RustCore.parity(s))
    }

    /** Insert / delete rows and columns: data moves, and formulas must keep pointing at the same cells (as in every spreadsheet). */
    @Test fun rowAndColumnOperationsKeepFormulasPointingAtTheirCells() {
        val s = sales()
        s.insertRow(2)                                    // above "Ink"
        assertEquals("Ink", s.raw(3, 0)); assertEquals("", s.raw(2, 0))
        s.set(2, 0, "Clips"); s.set(2, 1, "5"); s.set(2, 2, "2")
        assertEquals("row moved: Ink total still 3*4.25", "12.75", s.display(3, 3))
        assertEquals("SUM grows over the inserted row", "50", s.display(5, 1))
        s.deleteRow(1)                                    // "Pens"
        assertEquals("Clips", s.raw(1, 0))
        assertEquals("SUM shrinks after delete", "38", s.display(4, 1))
        assertEquals("Ink total after delete", "12.75", s.display(2, 3))
        s.insertCol(1)                                    // before Qty
        assertEquals("Qty", s.raw(0, 2))
        assertEquals("Ink total after column insert", "12.75", s.display(2, 4))
        assertEquals("SUM after column insert", "38", s.display(4, 2))
        s.deleteCol(1)
        assertEquals("Qty", s.raw(0, 1)); assertEquals("38", s.display(4, 1)); assertEquals("12.75", s.display(2, 3))
        s.deleteRow(2)                                    // "Ink": its own formula row goes; the totals shrink
        assertEquals("SUM after deleting a data row", "35", s.display(3, 1))
    }

    @Test fun rowAndColumnOperationsMoveDataAndFormats() {
        val s = sales(); s.setFmt(2, 2, CellFmt(num = 4, fill = 0xFFFDE99B.toInt()))
        s.insertRow(0); assertEquals("Item", s.raw(1, 0)); assertEquals(4, s.fmtOf(3, 2).num); assertTrue(s.fmtOf(2, 2).plain)
        s.deleteRow(0); assertEquals("Item", s.raw(0, 0)); assertEquals(4, s.fmtOf(2, 2).num)
        s.insertCol(0); assertEquals("Item", s.raw(0, 1)); assertEquals(4, s.fmtOf(2, 3).num)
        s.deleteCol(0); assertEquals("Item", s.raw(0, 0)); assertEquals(4, s.fmtOf(2, 2).num)
        assertEquals(5, s.rows); assertEquals(4, s.cols)
    }

    @Test fun sortWithHeader() {
        val s = Sheet("S")
        listOf(listOf("Name", "Score"), listOf("bob", "7"), listOf("Alice", "10"), listOf("carol", "9.5"), listOf("Dave", "-1"))
            .forEachIndexed { r, row -> row.forEachIndexed { c, v -> s.set(r, c, v) } }
        s.sortBy(1, asc = true, header = true)
        assertEquals("header stays", "Name", s.raw(0, 0))
        assertEquals("numeric ascending", listOf("Dave", "bob", "carol", "Alice"), (1..4).map { s.raw(it, 0) })
        assertEquals(listOf("-1", "7", "9.5", "10"), (1..4).map { s.raw(it, 1) })
        s.sortBy(0, asc = false, header = true)
        assertEquals("text descending, case-insensitive", listOf("Dave", "carol", "bob", "Alice"), (1..4).map { s.raw(it, 0) })
        s.sortBy(0, asc = true, header = false)
        assertEquals("without header row 1 is sorted too", listOf("Alice", "bob", "carol", "Dave", "Name"), (0..4).map { s.raw(it, 0) })
    }

    /** A per-row formula column (Total = Qty * Price) must stay with its row when the data is sorted. */
    @Test fun sortKeepsPerRowFormulasWithTheirRow() {
        val s = sales(); s.set(4, 0, ""); s.set(4, 1, ""); s.set(4, 2, ""); s.set(4, 3, "")   // drop the totals row
        s.sortBy(1, asc = false, header = true)
        assertEquals(listOf("Paper", "Pens", "Ink"), (1..3).map { s.raw(it, 0) })
        assertEquals("totals follow their rows", listOf("3", "18", "12.75"), (1..3).map { s.display(it, 3) })
    }

    @Test fun sortByAFormulaColumnUsesItsValues() {
        val s = sales(); for (c in 0..3) s.set(4, c, "")
        s.sortBy(3, asc = true, header = true)                 // Total: 18, 12.75, 3
        assertEquals(listOf("Paper", "Ink", "Pens"), (1..3).map { s.raw(it, 0) })
    }

    @Test fun sortMovesCellFormatsWithTheirRow() {
        val s = Sheet("S")
        listOf(listOf("Name", "Score"), listOf("b", "2"), listOf("a", "1")).forEachIndexed { r, row -> row.forEachIndexed { c, v -> s.set(r, c, v) } }
        s.setFmt(1, 0, CellFmt(bold = true, fill = 0xFFFDE99B.toInt()))    // highlight "b"
        s.sortBy(0, asc = true, header = true)
        assertEquals("b", s.raw(2, 0))
        assertTrue("the highlight moved with b", s.fmtOf(2, 0).bold && s.fmtOf(1, 0).plain)
    }

    @Test fun numberFormatsUndoAndCharts() {
        val s = sales()
        s.setFmt(1, 2, CellFmt(num = 1)); assertEquals("1.50", s.shown(1, 2))
        s.set(6, 0, "0.256"); s.setFmt(6, 0, CellFmt(num = 2)); assertEquals("26%", s.shown(6, 0))
        s.set(6, 1, "1234567"); s.setFmt(6, 1, CellFmt(num = 3)); assertEquals("1,234,567", s.shown(6, 1))
        s.set(6, 2, "1234567.891"); s.setFmt(6, 2, CellFmt(num = 4, bold = true, align = 3)); assertEquals("1,234,567.89", s.shown(6, 2))
        s.setFmt(4, 3, CellFmt(num = 4)); assertEquals("33.75", s.display(4, 3)); assertEquals("33.75", s.shown(4, 3))
        s.setFmt(1, 3, CellFmt(num = 1)); assertEquals("18.00", s.shown(1, 3))
        assertEquals("text is not number-formatted", "Item", s.shown(0, 0).also { s.setFmt(0, 0, CellFmt(num = 2)) }.let { s.shown(0, 0) })

        // Undo, as SheetScreen does it: snapshot before each change, restore on undo.
        val undo = ArrayList<SheetSnap>()
        undo += s.snapshot(); s.set(1, 1, "100")
        undo += s.snapshot(); s.setFmt(1, 1, CellFmt(fill = 0xFF9BD8A9.toInt()))
        undo += s.snapshot(); s.deleteRow(2)
        undo += s.snapshot(); s.sortBy(0, true, true)
        assertEquals("100", s.raw(s.rows - 1 - 0, 1).let { (0 until s.rows).first { r -> s.raw(r, 0) == "Pens" }.let { r -> s.raw(r, 1) } })
        s.restore(undo.removeAt(undo.lastIndex)); assertEquals("Pens", s.raw(1, 0))
        s.restore(undo.removeAt(undo.lastIndex)); assertEquals("Ink", s.raw(2, 0))
        s.restore(undo.removeAt(undo.lastIndex)); assertTrue(s.fmtOf(1, 1).plain)
        s.restore(undo.removeAt(undo.lastIndex)); assertEquals("12", s.raw(1, 1)); assertEquals("45", s.display(4, 1)); assertEquals("18", s.display(1, 3))

        // Charts read values (formula results included).
        val d = s.chartData(ChartSpec(0, 0, 0, 3, 3, header = true, title = "Sales"))
        assertEquals(listOf("Pens", "Ink", "Paper"), d.categories)
        assertEquals(listOf("Qty", "Price", "Total"), d.series.map { it.first })
        assertEquals(listOf(18.0, 12.75, 3.0), d.series[2].second)
        val single = s.chartData(ChartSpec(2, 1, 1, 3, 1, header = false))
        assertEquals(listOf("1", "2", "3"), single.categories); assertEquals(listOf("Series 1" to listOf(12.0, 3.0, 30.0)), single.series)
    }

    private fun tmp(name: String, bytes: ByteArray) = File.createTempFile("feat", "-$name").apply { deleteOnExit(); writeBytes(bytes) }

    @Test fun sheetsSaveAndReopenInEveryFormat() {
        val a = sales(); a.setFmt(0, 0, CellFmt(bold = true, align = 2, fill = 0xFFFDE99B.toInt())); a.setFmt(1, 2, CellFmt(num = 4))
        a.setFmt(1, 0, CellFmt(underline = true, color = 0xFFC00000.toInt())); a.setFmt(2, 0, CellFmt(italic = true, color = 0xFF0070C0.toInt()))
        a.set(5, 0, "हिंदी, \"quoted\" ✓")
        a.charts += ChartSpec(0, 0, 0, 3, 1, header = true, title = "Qty")
        val b = Sheet("Second"); b.set(0, 0, "x"); b.set(2, 3, "=Sales!B2"); b.set(1, 1, "TRUE")
        val wb = Workbook(mutableListOf(a, b))
        for (ext in listOf("xlsx", "ods", "csv")) {
            val bytes = ByteArrayOutputStream().also { Formats.writeSheet(wb, "book.$ext", it) }.toByteArray()
            save("sheet.$ext", bytes)
            val f = tmp("book.$ext", bytes)
            val back = Formats.readSheet(ctx, Uri.fromFile(f), f.name)
            if (ext == "csv") {
                // CSV keeps the first sheet's evaluated values (numbers are written unformatted: 1.5, not "1.50").
                val s = back.sheets.single()
                for (r in 0 until a.rows) for (c in 0 until a.cols) assertEquals("csv ${refName(r, c)}", a.display(r, c), s.raw(r, c))
                assertEquals("33.75", s.raw(4, 3))
            } else {
                assertEquals("$ext sheet names", listOf("Sales", "Second"), back.sheets.map { it.name })
                for ((e, g) in wb.sheets.zip(back.sheets)) {
                    assertEquals("$ext cells of ${e.name}", e.cells.toMap(), g.cells.toMap())
                    assertEquals("$ext formats of ${e.name}", e.fmts.toMap(), g.fmts.toMap())
                    for (r in 0 until e.rows) for (c in 0 until e.cols) if (!e.raw(r, c).contains('!')) assertEquals("$ext value ${refName(r, c)}", e.shown(r, c), g.shown(r, c))
                }
                // Charts are kept in both formats (ODS as chart sub-documents over the cells).
                assertEquals("$ext charts", a.charts.toList(), back.sheets[0].charts.toList())
            }
        }
        // Editing a real file and saving it again.
        for (name in listOf("sales.xlsx", "sales.ods", "lo-sales.xlsx", "table.csv")) {
            val f = corpus(name)
            val w = Formats.readSheet(ctx, Uri.fromFile(f), f.name)
            val s = w.sheets[0]
            val r = s.rows
            s.insertRow(r); s.set(r, 0, "Added row"); s.set(r, 1, "=1+2")
            val ext = Formats.ext(name)
            val bytes = ByteArrayOutputStream().also { Formats.writeSheet(w, "edited.$ext", it) }.toByteArray()
            save("edited-" + name.substringBeforeLast('.') + "." + ext, bytes)
            val back = Formats.readSheet(ctx, Uri.fromFile(tmp("e.$ext", bytes)), "e.$ext")
            assertEquals("$name row added", "Added row", back.sheets[0].raw(r, 0))
            assertEquals("$name formula", "3", back.sheets[0].shown(r, 1))
            assertEquals("$name sheets", w.sheets.size, back.sheets.size)
            for (rr in 0 until r) for (c in 0 until s.cols) assertEquals("$name ${refName(rr, c)}", s.shown(rr, c), back.sheets[0].shown(rr, c))
        }
    }

    // ================================================================= documents

    @Test fun runOperations() {
        val red = 0xFFC00000.toInt()
        val runs = listOf(Run("Hello ", size = 14f, color = red, font = "Georgia"), Run("world", b = true, size = 14f, color = red, font = "Georgia"))
        // slice keeps formats
        assertEquals(listOf(Run("lo ", size = 14f, color = red, font = "Georgia"), Run("wo", b = true, size = 14f, color = red, font = "Georgia")), Runs.slice(runs, 3, 8))
        // bold over "Hello" -> the first five letters bold, the space stays plain, nothing else changes
        val bolded = Runs.toggle(runs, 0, 5, 0)
        assertEquals(listOf(Run("Hello", b = true, size = 14f, color = red, font = "Georgia"), Run(" ", size = 14f, color = red, font = "Georgia"),
            Run("world", b = true, size = 14f, color = red, font = "Georgia")), bolded)
        // bold over everything when partly bold -> all bold, one run; again -> none bold
        val all = Runs.toggle(bolded, 0, 11, 0)
        assertEquals(listOf(Run("Hello world", b = true, size = 14f, color = red, font = "Georgia")), all)
        assertEquals(listOf(Run("Hello world", size = 14f, color = red, font = "Georgia")), Runs.toggle(all, 0, 11, 0))
        // italic and underline over a range crossing runs
        val iu = Runs.toggle(Runs.toggle(runs, 4, 8, 1), 4, 8, 2)
        assertEquals("o wo", Runs.plain(iu.filter { it.i && it.u }))
        assertTrue(iu.all { it.size == 14f && it.color == red && it.font == "Georgia" })
        // typing inside formatted text keeps its size, colour and font
        val typed = Runs.edit(runs, "Hello big world", null)
        assertEquals("Hello big world", Runs.plain(typed))
        assertTrue("size/colour/font kept", typed.all { it.size == 14f && it.color == red && it.font == "Georgia" })
        assertEquals("inserted text takes the format before it", Run("Hello big ", size = 14f, color = red, font = "Georgia"), typed[0])
        val inBold = Runs.edit(runs, "Hello wonderful world".let { "Hello wo" + "nderful wo" + "rld" }, null)
        assertTrue(inBold.filter { it.text.contains("nderful") }.all { it.b && it.size == 14f && it.font == "Georgia" })
        // typing at the very start takes the first run's format
        assertEquals(Run("Oh Hello ", size = 14f, color = red, font = "Georgia"), Runs.edit(runs, "Oh Hello world", null)[0])
        // deleting text and replacing a selection
        assertEquals(listOf(Run("Hello ", size = 14f, color = red, font = "Georgia"), Run("wd", b = true, size = 14f, color = red, font = "Georgia")), Runs.edit(runs, "Hello wd", null))
        assertEquals("Hello there", Runs.plain(Runs.edit(runs, "Hello there", null)))
        // an armed (pending) format applies to the typed characters only
        val pend = Runs.edit(runs, "Hello Xworld", Run("", i = true, size = 20f))
        assertEquals(Run("X", i = true, size = 20f), pend.first { it.text == "X" })
        // the paragraph API the editor uses: selection toggle, and pending format with no selection
        val p = Para(PStyle.BODY, runs)
        p.sel = TextRange(0, 5); assertFalse(p.isOn(0)); p.toggle(0); assertTrue(p.isOn(0)); assertTrue(p.runs.first().b)
        p.sel = TextRange(11); p.toggle(1); assertTrue(p.isOn(1)); assertNotNull(p.pending)
        p.setText("Hello world!"); assertEquals("Hello world!", p.text); assertTrue(p.runs.all { it.size == 14f && it.font == "Georgia" })
    }

    private fun doc(name: String): DocModel { val f = corpus(name); return Formats.readDoc(ctx, Uri.fromFile(f), f.name) }

    @Test fun changingAParagraphStyleClearsTheFileStyle() {
        val m = doc("report.docx")
        val p = m.paras.first { it.styleId != null && it.style == PStyle.H1 }
        val fileLook = m.looks.of(p)
        p.style = PStyle.H1; assertNotNull("same style keeps the file style id", p.styleId)
        p.style = PStyle.H2
        assertNull("style id cleared", p.styleId)
        assertEquals("the app style's look applies", m.looks.byStyle[PStyle.H2] ?: m.looks.body, m.looks.of(p))
        assertTrue(fileLook != m.looks.of(p) || m.looks.byStyle[PStyle.H2] == fileLook)
        // and it is saved as the new style
        val out = ByteArrayOutputStream().also { Formats.writeDoc(m, "x.docx", it) }.toByteArray()
        assertEquals(PStyle.H2, Docx.read(out.inputStream()).paras.first { it.text == p.text }.style)
    }

    private fun newDoc(): DocModel {
        val red = 0xFFC00000.toInt()
        val m = DocModel(listOf(
            Para(PStyle.TITLE, "Project memo"),
            Para(PStyle.H1, "Summary"),
            Para(PStyle.BODY, listOf(Run("Plain, "), Run("bold", b = true), Run(", "), Run("italic", i = true), Run(", "), Run("underlined", u = true),
                Run(" and "), Run("red Georgia 16", size = 16f, color = red, font = "Georgia"), Run(" text with हिंदी ✓."))),
            Para(PStyle.BULLET, "First bullet"), Para(PStyle.BULLET, "Second bullet"),
            Para(PStyle.NUMBER, "Step one"), Para(PStyle.NUMBER, "Step two"),
            Para(PStyle.H2, "Details"),
            Para(PStyle.QUOTE, "A quoted line"),
            Para().also { it.table = TableData(listOf(listOf("Item", "Qty"), listOf("Pens", "12"))) },
            Para().also { it.image = png(40, 20) },
            Para(PStyle.BODY, "Second page").also { it.pageBreak = true },
            Para(PStyle.BODY, "Centred closing line").also { it.align = 1 },
        ))
        return m
    }

    private fun writeRead(m: DocModel, file: String): DocModel {
        val bytes = ByteArrayOutputStream().also { Formats.writeDoc(m, file, it) }.toByteArray()
        val f = save(file, bytes)
        return Formats.readDoc(ctx, Uri.fromFile(f), f.name)
    }

    private fun textParas(m: DocModel) = m.paras.filter { !it.isBlock && it.text.isNotBlank() }
    private fun hasRun(m: DocModel, pred: (Run) -> Boolean) = m.paras.any { p -> p.runs.any(pred) }

    @Test fun documentsSaveAndReopenInEveryFormat() {
        for ((label, m) in listOf("report" to doc("report.docx"), "new" to newDoc())) {
            val src = textParas(m)
            val nTables = m.paras.count { it.table != null }; val nImages = m.paras.count { it.image != null }
            for (ext in listOf("docx", "odt")) {
                val b = writeRead(m, "$label.$ext")
                val got = textParas(b)
                assertEquals("$label.$ext text", src.map { it.text }, got.map { it.text })
                assertEquals("$label.$ext styles", src.map { it.style }, got.map { it.style })
                assertEquals("$label.$ext runs", src.map { it.runs }, got.map { it.runs })
                assertEquals("$label.$ext alignment", src.map { it.align }, got.map { it.align })
                assertEquals("$label.$ext page breaks", src.map { it.pageBreak }, got.map { it.pageBreak })
                assertEquals("$label.$ext tables", nTables, b.paras.count { it.table != null })
                assertEquals("$label.$ext table cells", m.paras.first { it.table != null }.table!!.cells.map { it.toList() }, b.paras.first { it.table != null }.table!!.cells.map { it.toList() })
                assertEquals("$label.$ext pictures", nImages, b.paras.count { it.image != null })
                assertEquals("$label.$ext picture size", m.paras.first { it.image != null }.image!!.wPx, b.paras.first { it.image != null }.image!!.wPx)
            }
            // RTF: text, paragraph kinds, bold / italic / underline, page breaks, tables and pictures.
            run {
                val b = writeRead(m, "$label.rtf")
                val flat = src.filter { it.text.isNotBlank() }
                val got = b.paras.filter { !it.isBlock && it.text.isNotBlank() }
                assertEquals("$label.rtf table cells", m.paras.first { it.table != null }.table!!.cells.map { it.toList() }, b.paras.first { it.table != null }.table!!.cells.map { it.toList() })
                assertEquals("$label.rtf pictures", nImages, b.paras.count { it.image != null })
                assertEquals("$label.rtf text", flat.map { it.text }, got.map { it.text })
                assertEquals("$label.rtf lists", flat.map { Pair(it.style == PStyle.BULLET, it.style == PStyle.NUMBER) }, got.map { Pair(it.style == PStyle.BULLET, it.style == PStyle.NUMBER) })
                assertTrue("$label.rtf bold", hasRun(b) { it.b && it.text == "bold" })
                assertTrue("$label.rtf italic", hasRun(b) { it.i && it.text.contains("italic") })
                assertTrue("$label.rtf underline", hasRun(b) { it.u && it.text.contains("underlined") })
                assertEquals("$label.rtf alignment", flat.map { it.align }, got.map { it.align })
            }
            // Markdown: headings, lists, quotes, bold / italic and tables; no pictures, colours or fonts.
            run {
                val b = writeRead(m, "$label.md")
                val got = textParas(b)
                assertEquals("$label.md text", src.map { it.text }, got.map { it.text })
                fun kind(s: PStyle) = if (s == PStyle.TITLE) PStyle.H1 else s
                assertEquals("$label.md styles", src.map { kind(it.style) }, got.map { it.style })
                assertTrue("$label.md bold", hasRun(b) { it.b && it.text == "bold" })
                assertTrue("$label.md italic", hasRun(b) { it.i && it.text == "italic" })
                assertEquals("$label.md tables", nTables, b.paras.count { it.table != null })
                assertEquals("$label.md table cells", m.paras.first { it.table != null }.table!!.cells.map { it.toList() }, b.paras.first { it.table != null }.table!!.cells.map { it.toList() })
                assertEquals("$label.md no pictures", 0, b.paras.count { it.image != null })
            }
            // Plain text: every line of text in order (table rows tab-separated), nothing else.
            run {
                val b = writeRead(m, "$label.txt")
                assertEquals("$label.txt lines", m.flatText().map { it.text }, b.paras.map { it.text })
                assertTrue("$label.txt plain", b.paras.all { p -> p.style == PStyle.BODY && p.runs.none { it.b || it.i || it.u } })
            }
        }
    }

    @Test fun markdownKeepsLiteralAsterisksAndUnderscores() {
        val m = DocModel(listOf(Para(PStyle.BODY, "Price 2*3 = 6, see file_name and *not italic*"), Para(PStyle.BODY, listOf(Run("bold"), Run(" 5 * 4", b = true)))))
        val b = writeRead(m, "literal.md")
        assertEquals(m.paras.map { it.text }, b.paras.map { it.text })
        assertEquals(m.paras.map { it.runs }, b.paras.map { it.runs })
    }

    @Test fun editedReportDocumentSavesInEveryFormat() {
        val m = doc("report.docx")
        val body = m.paras.first { it.text.startsWith("This paragraph") }
        val look = body.runs.first()
        body.sel = TextRange(0, 4); body.toggle(0)                    // "This" bold
        body.runs = Runs.edit(body.runs, body.text.replaceFirst("paragraph", "edited paragraph"), null)
        m.paras.add(1, Para(PStyle.H2, "Inserted heading"))
        for (ext in listOf("docx", "odt", "rtf", "md", "txt")) {
            val b = writeRead(m, "edited-report.$ext")
            assertTrue("$ext keeps the edit", b.paras.any { it.text.startsWith("This edited paragraph") })
            assertTrue("$ext keeps the inserted heading", b.paras.any { it.text == "Inserted heading" })
            if (ext != "txt") assertTrue("$ext keeps the new bold", b.paras.first { it.text.startsWith("This edited") }.runs.first().let { it.b && it.text.startsWith("This") })
            if (ext == "docx" || ext == "odt") {
                val r = b.paras.first { it.text.startsWith("This edited") }.runs
                assertTrue("$ext typed text keeps size/colour/font", r.all { it.size == look.size && it.color == look.color && it.font == look.font })
            }
        }
    }
}
