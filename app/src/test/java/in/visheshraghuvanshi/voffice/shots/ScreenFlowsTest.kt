package `in`.visheshraghuvanshi.voffice.shots

import android.net.Uri
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.core.ThemeMode
import `in`.visheshraghuvanshi.voffice.office.*
import `in`.visheshraghuvanshi.voffice.prefs
import `in`.visheshraghuvanshi.voffice.ui.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.annotation.Config
import `in`.visheshraghuvanshi.voffice.office.readDoc
import `in`.visheshraghuvanshi.voffice.office.readSheet

/**
 * Each screen driven the way a person uses it: tap, type, save, then the file on disk is read back with the app's own readers.
 * Editors save to a writable copy of a corpus file (Save writes back to the file they opened).
 */
class ScreenFlowsTest : ScreenTestBase() {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun str(id: Int, vararg a: Any) = ctx.getString(id, *a)
    private fun inDialog() = hasAnyAncestor(isDialog())

    // ---------------------------------------------------------------- Home

    @Test fun homeSearchFilterAndStar() {
        withRecents()
        shot("flow-home") { AppNav(null, {}) }
        // search narrows the list
        rule.onNode(hasSetTextAction() and hasText(str(R.string.search_files))).performTextInput("sales")
        settle()
        rule.onAllNodesWithText("sales.xlsx").assertCountEquals(1)
        rule.onAllNodesWithText("report.docx").assertCountEquals(0)
        rule.onNode(hasSetTextAction() and hasText("sales")).performTextClearance()
        settle()
        // the Slides chip keeps only presentations
        rule.onAllNodesWithText(str(R.string.slides)).filterToOne(isSelectable()).performClick(); settle()
        assertTrue(rule.onAllNodesWithText("launch.pptx").fetchSemanticsNodes().isNotEmpty())
        rule.onAllNodesWithText("report.docx").assertCountEquals(0)
        // star from the row menu: the badge appears and the Starred chip finds it
        rule.onAllNodesWithContentDescription(str(R.string.more_actions)).onFirst().performClick(); settle(5)
        rule.onNodeWithText(str(R.string.star)).performClick(); settle()
        rule.onAllNodesWithContentDescription(str(R.string.starred_badge)).assertCountEquals(1)
        val starred = runBlocking { ctx.prefs.starred.first() }
        assertEquals(1, starred.size); assertTrue(starred.first().endsWith("launch.pptx"))
        // remove from recents
        rule.onAllNodesWithContentDescription(str(R.string.more_actions)).onFirst().performClick(); settle(5)
        rule.onNodeWithText(str(R.string.remove_from_recents)).performClick(); settle()
        assertTrue(runBlocking { ctx.prefs.recents.first() }.none { it.name == "launch.pptx" })
    }

    // ---------------------------------------------------------------- Navigation

    @Test fun tabsCreateSheetAndTools() {
        shot("flow-nav") { AppNav(null, {}) }
        rule.onNodeWithContentDescription(str(R.string.tools)).performClick(); settle()
        rule.onNodeWithText(str(R.string.scan_to_pdf)).assertExists()
        rule.onNodeWithText(str(R.string.merge)).performClick(); settle()
        rule.onNodeWithText(str(R.string.choose_files)).assertExists()          // the Merge tool screen
        Espresso.pressBack(); settle()
        rule.onNodeWithText(str(R.string.scan_to_pdf)).assertExists()          // back on Tools
        rule.onNodeWithContentDescription(str(R.string.settings)).performClick(); settle()
        rule.onNodeWithText(str(R.string.appearance)).assertExists()
        rule.onNodeWithContentDescription(str(R.string.files)).performClick(); settle()
        rule.onNode(hasSetTextAction() and hasText(str(R.string.search_files))).assertExists()
        // + opens the create sheet; New document opens the template gallery; a template opens the editor filled in
        rule.onNodeWithContentDescription(str(R.string.create_or_open)).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.new_spreadsheet)).assertExists()
        rule.onNodeWithContentDescription(str(R.string.new_presentation)).assertExists()
        rule.onNodeWithContentDescription(str(R.string.new_document)).performClick(); settle()
        rule.onNodeWithText(str(R.string.choose_template)).assertExists()
        rule.onNodeWithText(str(R.string.tpl_doc_letter)).performClick(); settle()
        rule.onNodeWithText("Letter.docx").assertExists()                         // named after the template
        rule.onNodeWithText("Dear Recipient Name,").assertExists()
    }

    /** Search also looks inside files: a word only in a PDF's text and one only in a document find them, with the matching line. */
    @Test fun searchInsideFiles() {
        withRecents()
        shot("flow-search-inside") { AppNav(null, {}) }
        rule.onNode(hasSetTextAction() and hasText(str(R.string.search_files))).performTextInput("lazy dog")
        settle(40)
        rule.onAllNodesWithText("letter.pdf").assertCountEquals(1)
        rule.onAllNodesWithText("Line 1: The quick brown fox jumps over the lazy dog.").assertCountEquals(1)
        rule.onAllNodesWithText("report.docx").assertCountEquals(0)
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performTextInput("bold, italic")
        settle(40)
        rule.onAllNodesWithText("report.docx").assertCountEquals(1)
        rule.onAllNodesWithText("letter.pdf").assertCountEquals(0)
    }

    // ---------------------------------------------------------------- Documents

    @Test fun documentEditSaveAndReopen() {
        val f = copyOf("report.docx")
        var left = false
        shot("flow-doc") { WordScreen(Uri.fromFile(f), onBack = { left = true }, onOpenSaved = {}) }
        rule.onNode(hasSetTextAction() and hasText("Second page")).performTextReplacement("Second chapter")
        settle()
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val m = Formats.readDoc(ctx, Uri.fromFile(f), f.name)
        val p = m.paras.first { it.text == "Second chapter" }
        assertTrue("page break kept", p.pageBreak)
        assertEquals("heading look kept", 0xFF365F91.toInt(), m.looks.of(p).color)
        assertEquals("title kept", 0xFF17365D.toInt(), m.looks.of(m.paras.first { it.text == "Quarterly report" }).color)
        assertEquals(1, m.paras.count { it.table != null }); assertEquals(1, m.paras.count { it.image != null })
        // nothing unsaved any more: the Back button leaves at once (no "save changes?" dialog)
        rule.onNodeWithContentDescription(str(R.string.back)).performClick(); settle()
        assertTrue(left)
    }

    /**
     * Find & replace, then save from the screen. The dialog itself is not driven: under Robolectric a Compose dialog that holds a text
     * field never goes idle (checked with a bare AlertDialog + OutlinedTextField), so the replace runs through DocModel.replaceAll,
     * which is exactly what the dialog's "Replace all" button calls, and the screen's Save writes the result.
     */
    @Test fun findAndReplaceAcrossTheDocument() {
        val f = copyOf("report.docx")
        val m = Formats.readDoc(ctx, Uri.fromFile(f), f.name)
        assertEquals(30, m.countMatches("text on page two"))           // case-insensitive
        assertEquals(30, m.replaceAll("text on page two", "Done"))
        assertEquals(0, m.countMatches("Text on page two"))
        val bold = m.paras.first { it.text.startsWith("This paragraph") }
        m.replaceAll("italic", "slanted")
        assertTrue("formatting around a change is kept", bold.runs.any { it.b && it.text == "bold" } && bold.runs.any { it.i && it.text == "slanted" })
        assertEquals(0, m.replaceAll("", "x"))
        assertEquals("special characters are literal", 0, m.countMatches("a.*b"))
        m.replaceAll("Done", "$1 \\ done")                              // replacement text is literal too
        assertTrue(m.paras.any { it.text.contains("$1 \\ done") })
        val out = java.io.File(ctx.filesDir, "replaced.docx"); out.outputStream().use { Docx.write(m, it) }
        val back = Formats.readDoc(ctx, Uri.fromFile(out), out.name).paras.joinToString("\n") { it.text }
        assertTrue(back.contains("$1 \\ done") && !back.contains("Text on page two"))
    }

    /** The format panel: select a word, then font, size, strikethrough, highlight, colour, indent and line spacing; all of it is saved. */
    @Test fun formatPanelFormatsSelectionAndParagraph() {
        val f = copyOf("report.docx")
        shot("flow-doc-format") { WordScreen(Uri.fromFile(f), onBack = {}, onOpenSaved = {}) }
        val field = rule.onNode(hasSetTextAction() and hasText("Second page"))
        field.performClick(); settle()
        field.performTextInputSelection(androidx.compose.ui.text.TextRange(0, 6)); settle()    // "Second"
        rule.onNodeWithContentDescription(str(R.string.text_format)).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.strikethrough)).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.larger_text)).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.font)).performClick(); settle()
        rule.onNodeWithText("Georgia").performClick(); settle()
        rule.onNodeWithContentDescription("#FFFF00").performClick(); settle()               // highlight yellow
        rule.onNodeWithContentDescription("#C00000").performClick(); settle()               // text dark red
        rule.onNodeWithContentDescription(str(R.string.increase_indent)).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.line_spacing)).performClick(); settle()
        rule.onNodeWithText("1.5").performClick(); settle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-doc-format-panel.png")
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val p = Formats.readDoc(ctx, Uri.fromFile(f), f.name).paras.first { it.text == "Second page" }
        val r = p.runs.first { it.text == "Second" }
        assertTrue(r.strike); assertEquals("Georgia", r.font); assertEquals(0xFFFFFF00.toInt(), r.hl); assertEquals(0xFFC00000.toInt(), r.color)
        assertTrue("larger than the heading's own size", r.size > 13f)
        assertTrue("the rest of the paragraph is untouched", p.runs.last().let { !it.strike && it.hl == 0 })
        assertEquals(36f, p.indent, 0.5f); assertEquals(1.5f, p.line!!, 0.01f)
    }

    /** Link insert, table of contents, word count and page setup, written to .docx and .odt and read back. */
    @Test fun linksContentsCountAndPageSetup() {
        val m = DocModel(listOf(Para(PStyle.H1, "Intro"), Para(PStyle.BODY, "See the site now."), Para(PStyle.H2, "Detail"), Para(PStyle.H3, "Fine print")))
        val body = m.paras[1]
        body.sel = androidx.compose.ui.text.TextRange(8, 12); applyLink(body, "example.com", "")            // "site" becomes a link
        assertEquals("https://example.com", body.runs.first { it.text == "site" }.link)
        body.sel = androidx.compose.ui.text.TextRange(body.text.length); applyLink(body, "#Intro", " (top)")   // insert linked text
        assertEquals("See the site now. (top)", body.text); assertEquals("#Intro", body.runs.last().link)
        m.paras.addAll(0, tocParas(m, "Contents"))
        assertEquals(listOf("Contents", "Intro", "Detail", "Fine print"), m.paras.take(4).map { it.text })
        assertEquals(listOf(0f, 18f, 36f), m.paras.subList(1, 4).map { it.indent })
        val c = countWords(m)
        assertEquals(14, c.words); assertEquals(8, c.paras)
        m.looks = DocLooks(m.looks.byStyle, m.looks.byId, PageSetup(841.9f, 595.3f, 36f, 36f, 36f, 36f))  // A4 landscape, narrow
        for (ext in listOf("docx", "odt")) {
            val out = java.io.File(ctx.filesDir, "links.$ext"); out.outputStream().use { Formats.writeDoc(m, out.name, it) }
            val back = Formats.readDoc(ctx, Uri.fromFile(out), out.name)
            assertEquals(ext, "https://example.com", back.paras.first { it.text.startsWith("See") }.runs.first { it.text == "site" }.link)
            assertEquals(ext, 841.9f, back.looks.page.wPt, 1f); assertEquals(ext, 36f, back.looks.page.left, 1f)
            assertEquals(ext, 36f, back.paras.first { it.text == "Fine print" && it.style == PStyle.BODY }.indent, 1f)
        }
    }

    @Test fun legacyDocOpensWithoutAskingToSave() {
        val f = copyOf("report.doc")
        var left = false
        shot("flow-legacy") { WordScreen(Uri.fromFile(f), onBack = { left = true }, onOpenSaved = {}) }
        rule.onNodeWithText("report.doc", substring = true).assertExists()   // the copy is named work-…-report.doc
        rule.onNodeWithContentDescription(str(R.string.back)).performClick(); settle()
        assertTrue("Back on an untouched .doc leaves without a save prompt", left)
    }

    // ---------------------------------------------------------------- Sheets

    @Test fun sheetFormulaSaveAndReopen() {
        val f = copyOf("sales.xlsx")
        shot("flow-sheet") { SheetScreen(Uri.fromFile(f), onBack = {}) }
        rule.onNodeWithText("Ink, blue").performClick(); settle()      // select A3
        rule.onNode(hasSetTextAction() and hasImeAction(androidx.compose.ui.text.input.ImeAction.Done)).performTextReplacement("=B2*10")
        rule.onNode(hasSetTextAction() and hasImeAction(androidx.compose.ui.text.input.ImeAction.Done)).performImeAction(); settle()
        rule.onNodeWithText("120").assertExists()                       // Pens Q1 is 12
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val wb = Formats.readSheet(ctx, Uri.fromFile(f), f.name)
        val s = wb.sheets[0]
        assertEquals("=B2*10", s.raw(2, 0)); assertEquals("120", s.shown(2, 0))
        assertEquals(2, wb.sheets.size); assertEquals("1830", wb.sheets[1].shown(59, 1))   // the running total sheet survived
        assertTrue("A1 still bold", s.fmtOf(0, 0).bold)
    }

    @Test fun sheetSelectColumnsRowsAndRangesByTouch() {
        val f = copyOf("sales.xlsx")
        shot("flow-sheet-select") { SheetScreen(Uri.fromFile(f), onBack = {}) }
        // Column header: the whole column (B2..B5 and the sum in B6).
        rule.onNodeWithText("B", useUnmergedTree = true).performClick(); settle()
        rule.onNodeWithText("B1:B6 · n=5 · Σ 102", substring = true).assertExists()
        // Long-press another header extends to several columns.
        rule.onNodeWithText("C", useUnmergedTree = true).performTouchInput { longClick() }; settle()
        rule.onNodeWithText("B1:C6 · n=10", substring = true).assertExists()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-sheet-columns.png")
        // Row header: the whole row.
        rule.onAllNodesWithText("3", useUnmergedTree = true).onFirst().performClick(); settle()   // the row header (left-most)
        rule.onNodeWithText("A3:D3 · n=3", substring = true).assertExists()
        // Tap one corner, long-press the other.
        rule.onAllNodesWithText("12").onFirst().performClick(); settle()   // B2 (row 12's header comes later in the tree)
        rule.onAllNodesWithText("30").onFirst().performTouchInput { longClick() }; settle()
        rule.onNodeWithText("B2:B4 · n=3 · Σ 50", substring = true).assertExists()
        // Deleting columns with two whole columns selected removes both.
        rule.onNodeWithText("B", useUnmergedTree = true).performClick(); settle()
        rule.onNodeWithText("C", useUnmergedTree = true).performTouchInput { longClick() }; settle()
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.delete_column)).performClick(); settle()
        rule.onNodeWithText("Q1").assertDoesNotExist(); rule.onNodeWithText("Q2").assertDoesNotExist(); assertTrue(rule.onAllNodesWithText("Total").fetchSemanticsNodes().isNotEmpty())
    }

    // ---------------------------------------------------------------- Slides

    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun slideTextEditSaveAndReopen() {
        val f = copyOf("launch.pptx")
        shot("flow-deck") { DeckScreen(Uri.fromFile(f), onBack = {}) }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.edit_text_slides)).performClick(); settle()
        rule.onNode(hasSetTextAction() and hasText("Product launch")).performTextReplacement("Launch 2027")
        settle()
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val d = f.inputStream().use { PptxDoc(readZip(it)) }.deck()
        assertEquals(5, d.slides.size)
        val texts = d.slides[0].shapes.flatMap { it.lines }.map { it.text }
        assertTrue(texts.toString(), "Launch 2027" in texts && "Team update · December" in texts)
        assertTrue("the chart is still there", d.slides[3].shapes.any { it.chart != null })
    }

    // ---------------------------------------------------------------- Settings and onboarding

    @Test fun settingsChangeTheTheme() {
        shot("flow-settings") { SettingsScreen() }
        rule.onNodeWithText(str(R.string.theme_dark)).performClick(); settle()
        assertEquals(ThemeMode.DARK, runBlocking { ctx.prefs.settings.first() }.theme)
        rule.onNodeWithText("AMOLED").performClick(); settle()
        assertEquals(ThemeMode.AMOLED, runBlocking { ctx.prefs.settings.first() }.theme)
    }

    @Test fun onboardingNextNextGetStarted() {
        var done = false
        shot("flow-onboarding") { OnboardingScreen { done = true } }
        repeat(6) { if (!done && rule.onAllNodesWithText(str(R.string.next)).fetchSemanticsNodes().isNotEmpty()) { rule.onNodeWithText(str(R.string.next)).performClick(); settle(8) } }
        rule.onNodeWithText(str(R.string.get_started)).performClick(); settle()
        assertTrue(done)
    }

    @Test fun onboardingSkip() {
        var done = false
        shot("flow-onboarding-skip") { OnboardingScreen { done = true } }
        rule.onNodeWithText(str(R.string.skip)).performClick(); settle()
        assertTrue(done)
    }
}
