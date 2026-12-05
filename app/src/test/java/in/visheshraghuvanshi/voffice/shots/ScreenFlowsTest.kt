package `in`.visheshraghuvanshi.voffice.shots

import android.net.Uri
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.core.ThemeMode
import `in`.visheshraghuvanshi.voffice.office.*
import `in`.visheshraghuvanshi.voffice.prefs
import `in`.visheshraghuvanshi.voffice.ui.*
import org.junit.Assert.assertFalse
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

    /** Word's writing tools: change case, format painter, insert symbol, and the find bar's next / replace-one / replace-all. */
    @Test fun wordWritingTools() {
        val f = copyOf("report.docx")
        shot("flow-doc-tools") { WordScreen(Uri.fromFile(f), onBack = {}, onOpenSaved = {}) }
        val field = rule.onNode(hasSetTextAction() and hasText("Second page"))
        field.performClick(); settle()
        field.performTextInputSelection(androidx.compose.ui.text.TextRange(0, 6)); settle()    // "Second"
        rule.onNodeWithContentDescription(str(R.string.text_format)).performClick(); settle()
        rule.onNodeWithText("Aa").performScrollTo().performClick(); settle()
        rule.onNodeWithText(str(R.string.case_upper)).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.strikethrough)).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.copy_formatting)).performScrollTo().performClick(); settle()
        val upper = rule.onNode(hasSetTextAction() and hasText("SECOND page"))
        upper.performTextInputSelection(androidx.compose.ui.text.TextRange(7, 11)); settle()   // "page"
        rule.onNodeWithContentDescription(str(R.string.paste_formatting)).performScrollTo().performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.text_format)).performClick(); settle()
        upper.performTextInputSelection(androidx.compose.ui.text.TextRange(11)); settle()
        rule.onNodeWithContentDescription(str(R.string.insert)).performClick(); settle()
        rule.onNodeWithText(str(R.string.symbol)).performScrollTo().performClick(); settle()
        rule.onNodeWithText("©").performClick(); settle()
        rule.onNode(hasSetTextAction() and hasText("SECOND page©")).assertExists()

        rule.onNodeWithContentDescription(str(R.string.find_and_replace)).performClick(); settle()
        rule.onNode(hasSetTextAction() and hasText(str(R.string.find))).performTextInput("text on page two"); settle()
        rule.onNodeWithText(str(R.string.whole_words)).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.next_match)).performClick(); settle()
        rule.onNodeWithText(str(R.string.n_of_m_matches, 1, 30)).assertExists()
        rule.onNodeWithText(str(R.string.replace)).performClick(); settle()
        rule.onNode(hasSetTextAction() and hasText(str(R.string.replace_with))).performTextInput("Done"); settle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-doc-findbar.png")
        rule.onAllNodesWithText(str(R.string.replace)).onLast().performClick(); settle()
        rule.onNodeWithText(str(R.string.n_of_m_matches, 1, 29)).assertExists()
        rule.onNodeWithText(str(R.string.replace_all)).performClick(); settle()
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val m = Formats.readDoc(ctx, Uri.fromFile(f), f.name)
        assertEquals(0, m.countMatches("text on page two")); assertEquals(30, m.countMatches("Done"))
        val p = m.paras.first { it.text.startsWith("SECOND page") }
        assertEquals("SECOND page©", p.text)
        assertTrue("case change keeps the run, painter copies strikethrough", p.runs.first { it.text.startsWith("SECOND") }.strike && Runs.slice(p.runs, 7, 11).all { it.strike })
    }

    /** Read aloud opens its bar (play/pause, stop); Save a copy as lists every format. Long paragraphs are cut at sentence ends. */
    @Test fun wordReadAloudAndSaveAs() {
        val f = copyOf("report.docx")
        shot("flow-doc-readaloud") { WordScreen(Uri.fromFile(f), onBack = {}, onOpenSaved = {}) }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle()
        rule.onNodeWithText(str(R.string.read_aloud)).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.stop_reading)).assertExists().performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.stop_reading)).assertDoesNotExist()
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle()
        rule.onNodeWithText(str(R.string.save_a_copy_as)).performClick(); settle()
        listOf(R.string.fmt_docx, R.string.fmt_odt, R.string.fmt_rtf, R.string.fmt_pdf, R.string.fmt_html, R.string.fmt_md, R.string.fmt_txt).forEach { rule.onNodeWithText(str(it)).assertExists() }
        val long = "One sentence here. ".repeat(40)
        val parts = `in`.visheshraghuvanshi.voffice.ui.ReadAloud.chunks(long, 100)
        assertEquals(long, parts.joinToString("")); assertTrue(parts.all { it.length <= 100 && it.trimEnd().endsWith(".") })
    }

    /** Mail merge: fields go in where the cursor is, each record is previewed filled in, and the menus open the dialog. */
    @Test fun wordMailMerge() {
        val m = DocModel(listOf(Para(PStyle.BODY, "Dear «Name», from «City».")))
        val inserted = ArrayList<String>()
        val data = `in`.visheshraghuvanshi.voffice.ui.MergeData("people.csv", listOf("Name", "City", "Phone"),
            listOf(mapOf("Name" to "Asha", "City" to "Pune", "Phone" to "1"), mapOf("Name" to "Ravi", "City" to "Delhi", "Phone" to "2")))
        shot("flow-doc-mailmerge") { `in`.visheshraghuvanshi.voffice.ui.MailMergeDialog(m, "letter", data, onData = {}, onInsert = { inserted += it }, onDismiss = {}) }
        rule.onNodeWithText("Dear Asha, from Pune.").assertExists()
        rule.onNodeWithText(str(R.string.merge_preview, 1, 2)).assertExists()
        rule.onNodeWithContentDescription(str(R.string.next)).performClick(); settle()
        rule.onNodeWithText("Dear Ravi, from Delhi.").assertExists()
        rule.onNodeWithText("Phone").performClick(); settle()
        assertEquals(listOf("«Phone»"), inserted)
        rule.onNodeWithText(str(R.string.merge_all)).assertIsEnabled()
    }

    /** Watermark and different first page: printed pages show the watermark behind the text and page 1's own footer; the editor shows the watermark. */
    @Test fun wordWatermarkAndFirstPage() {
        val m = DocModel(listOf(Para(PStyle.TITLE, "Cover"), Para(PStyle.BODY, "Body").also { it.pageBreak = true })).also {
            it.header = "Report"; it.footer = "Page {PAGE}"; it.firstPage = true; it.firstFooter = "First"; it.watermark = "DRAFT"
        }
        val pg = m.looks.page
        val pages = ArrayList<android.graphics.Bitmap>()
        `in`.visheshraghuvanshi.voffice.office.Docx.layoutPages(m, begin = { _ ->
            android.graphics.Bitmap.createBitmap(pg.wPt.toInt(), pg.hPt.toInt(), android.graphics.Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); pages += it }
                .let { android.graphics.Canvas(it) } }, end = {})
        assertEquals(2, pages.size)
        for (b in pages) {
            val grey = (0 until b.height step 3).count { y -> val px = b.getPixel(b.width / 2, y); px != android.graphics.Color.WHITE }
            assertTrue("watermark across the middle", grey > 10)
        }
        val f = java.io.File(ctx.filesDir, "wm-${System.nanoTime()}.docx")
        f.outputStream().use { `in`.visheshraghuvanshi.voffice.office.Docx.write(m, it) }
        shot("flow-doc-watermark") { WordScreen(Uri.fromFile(f), onBack = {}, onOpenSaved = {}) }
        rule.onNodeWithText("DRAFT").assertExists()
        rule.onNodeWithText("Report").assertDoesNotExist()   // page 1 has its own (blank) header
    }

    /** Two newspaper columns: the PDF layout fills the left column, then the right one, before a new page. */
    @Test fun wordColumnsLayout() {
        val page = `in`.visheshraghuvanshi.voffice.office.PageSetup(cols = 2)
        val m = DocModel(List(70) { Para(PStyle.BODY, "Paragraph $it of a long article that flows on.") }, `in`.visheshraghuvanshi.voffice.office.DocLooks(`in`.visheshraghuvanshi.voffice.office.DocLooks.Default.byStyle, page = page))
        val pages = ArrayList<android.graphics.Bitmap>()
        `in`.visheshraghuvanshi.voffice.office.Docx.layoutPages(m, begin = { _ ->
            android.graphics.Bitmap.createBitmap(page.wPt.toInt(), page.hPt.toInt(), android.graphics.Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); pages += it }
                .let { android.graphics.Canvas(it) } }, end = {})
        val one = DocModel(List(70) { Para(PStyle.BODY, "Paragraph $it of a long article that flows on.") })
        var single = 0
        `in`.visheshraghuvanshi.voffice.office.Docx.layoutPages(one, begin = { _ -> single++; android.graphics.Canvas(android.graphics.Bitmap.createBitmap(10, 10, android.graphics.Bitmap.Config.ARGB_8888)) }, end = {})
        assertTrue("two columns hold more per page", pages.size < single)
        val b = pages[0]
        fun inked(x0: Int, x1: Int) = (x0 until x1).any { x -> (0 until b.height step 2).any { y -> b.getPixel(x, y) != android.graphics.Color.WHITE } }
        val mid = (page.left + page.textWidth / 2).toInt()
        assertTrue("left column", inked(page.left.toInt(), mid - 20)); assertTrue("right column", inked(mid + 20, (page.wPt - page.right).toInt()))
        assertFalse("gap between columns", inked(mid - 8, mid + 8))
    }

    /** Track changes: with tracking on, typed text is saved as a w:ins and deleted text as a w:del; Accept all clears them. */
    @Test fun wordTrackChanges() {
        val f = copyOf("report.docx")
        shot("flow-doc-track") { WordScreen(Uri.fromFile(f), onBack = {}, onOpenSaved = {}) }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle()
        rule.onNodeWithText(str(R.string.track_changes)).performClick(); settle()
        val field = rule.onNode(hasSetTextAction() and hasText("Second page"))
        field.performClick(); settle()
        field.performTextInputSelection(androidx.compose.ui.text.TextRange(0, 6)); settle()     // select "Second"
        field.performTextInput("Next"); settle()                                                // replace it: "Second" deleted, "Next" inserted
        rule.onNode(hasSetTextAction() and hasText("SecondNext page")).assertExists()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-doc-track-edit.png")
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val p = Formats.readDoc(ctx, Uri.fromFile(f), f.name, "docx", keepChanges = true).paras.first { it.text.endsWith(" page") && it.text.startsWith("Second") }
        assertEquals(listOf("Second" to 2, "Next" to 1), p.runs.filter { it.rev != 0 }.map { it.text to it.rev })
        assertEquals("Next page", Formats.readDoc(ctx, Uri.fromFile(f), f.name).paras.first { it.text.endsWith(" page") && !it.text.startsWith("Second") && it.text.startsWith("Next") }.text)
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle()
        rule.onNodeWithText(str(R.string.accept_all_changes)).performClick(); settle()
        rule.onNode(hasSetTextAction() and hasText("Next page")).assertExists()
    }

    /** Spelling: the pane opens from the menu (Robolectric has no spell checker, so it says how to turn one on); squiggles draw under words. */
    @Test fun wordSpelling() {
        val f = copyOf("report.docx")
        shot("flow-doc-spelling") { WordScreen(Uri.fromFile(f), onBack = {}, onOpenSaved = {}) }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle()
        rule.onNodeWithText(str(R.string.spelling)).performClick(); settle()
        rule.onNodeWithText(str(R.string.no_spell_checker)).assertExists()
        rule.onNodeWithText(str(R.string.close)).assertDoesNotExist()
        rule.onNodeWithText(str(R.string.done)).performClick(); settle()
    }

    @Test fun spellingSquiggles() {
        val words = listOf(`in`.visheshraghuvanshi.voffice.ui.Misspelling(4, 9, "teh", listOf("the")), `in`.visheshraghuvanshi.voffice.ui.Misspelling(20, 60, "x", emptyList()))
        shot("spelling-squiggles") {
            var layout by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
            val t = "The quikc brown fox jumps over a lazy dog and keeps running far away."
            androidx.compose.material3.Text(t, androidx.compose.ui.Modifier.drawWithContent { drawContent(); layout?.let { drawSquiggles(it, words, t.length) } }, onTextLayout = { layout = it })
        }
    }

    @Test fun wordMailMergeFromMenu() {
        val f = copyOf("report.docx")
        shot("flow-doc-mailmerge-menu") { WordScreen(Uri.fromFile(f), onBack = {}, onOpenSaved = {}) }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle()
        rule.onNodeWithText(str(R.string.mail_merge)).performClick(); settle()
        rule.onNodeWithText(str(R.string.merge_choose_data)).assertExists()
    }

    /** Link insert, table of contents, word count and page setup, written to .docx and .odt and read back. */
    @Test fun linksContentsCountAndPageSetup() {
        val m = DocModel(listOf(Para(PStyle.H1, "Intro"), Para(PStyle.BODY, "See the site now."), Para(PStyle.H2, "Detail"), Para(PStyle.H3, "Fine print")))
        val body = m.paras[1]
        body.sel = androidx.compose.ui.text.TextRange(8, 12); applyLink(body, "example.com", "")            // "site" becomes a link
        assertEquals("https://example.com", body.runs.first { it.text == "site" }.link)
        body.sel = androidx.compose.ui.text.TextRange(body.text.length); applyLink(body, "#Intro", " (top)")   // insert linked text
        assertEquals("See the site now. (top)", body.text); assertEquals("#Intro", body.runs.last().link)
        m.paras.first { it.text == "Detail" }.pageBreak = true
        val before = countWords(m)
        m.paras.addAll(0, tocParas(m, "Contents"))
        fillTocPages(m, 0)
        assertEquals("Contents", m.paras[0].text)
        val toc = m.paras[1].table!!
        assertFalse("no borders", toc.borders)
        // The contents and Intro share page 1; Detail starts page 2.
        assertEquals(listOf(listOf("Intro", "1"), listOf("\u2003Detail", "2"), listOf("\u2003\u2003Fine print", "2")), toc.cells.map { it.toList() })
        assertEquals(1, findToc(m))
        assertFalse("already up to date", refreshToc(m))
        // A new heading and a page break: refreshing (done on save, print and export) lists it with its page.
        m.paras.add(Para(PStyle.H2, "Appendix").also { it.pageBreak = true })
        assertTrue(refreshToc(m))
        assertEquals(listOf("\u2003Appendix", "3"), toc.cells.last().toList())
        m.paras.removeAt(m.paras.size - 1); refreshToc(m)
        // A user's own two-column table is not mistaken for contents.
        assertEquals(1, findToc(DocModel(m.paras.toList() + Para().also { it.table = TableData(listOf(listOf("Apples", "3"), listOf("Pears", "4")), borders = false) })))
        assertEquals(-1, findToc(DocModel(listOf(Para(PStyle.H1, "X"), Para().also { it.table = TableData(listOf(listOf("Apples", "3")), borders = false) }))))
        val c = countWords(m)
        assertEquals("contents title + 7 words in the table", before.words + 8, c.words)
        m.looks = DocLooks(m.looks.byStyle, m.looks.byId, PageSetup(841.9f, 595.3f, 36f, 36f, 36f, 36f))  // A4 landscape, narrow
        for (ext in listOf("docx", "odt")) {
            val out = java.io.File(ctx.filesDir, "links.$ext"); out.outputStream().use { Formats.writeDoc(m, out.name, it) }
            val back = Formats.readDoc(ctx, Uri.fromFile(out), out.name)
            assertEquals(ext, "https://example.com", back.paras.first { it.text.startsWith("See") }.runs.first { it.text == "site" }.link)
            assertEquals(ext, 841.9f, back.looks.page.wPt, 1f); assertEquals(ext, 36f, back.looks.page.left, 1f)
            val bt = back.paras.first { it.table != null }.table!!
            assertEquals(ext, listOf("1", "2", "2"), bt.cells.map { it[1] })
            assertFalse(ext, bt.borders)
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

    @Test fun sheetTextFormatAndTabMenu() {
        val f = copyOf("sales.xlsx")
        shot("flow-sheet-format") { SheetScreen(Uri.fromFile(f), onBack = {}) }
        val first = Formats.readSheet(ctx, Uri.fromFile(f), f.name).sheets.map { it.name }
        // A1 is selected: underline it and make it red.
        rule.onNodeWithContentDescription(str(R.string.underline)).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.text_color)).performClick(); settle(5)
        rule.onNodeWithContentDescription("#C00000").performClick(); settle()
        // The current sheet's tab opens its menu: duplicate, then delete the copy again, then duplicate once more.
        rule.onNode(hasText(first[0]) and hasClickAction()).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.duplicate)).performClick(); settle()
        rule.onNodeWithText("${first[0]} (2)").assertExists()
        rule.onNode(hasText("${first[0]} (2)") and hasClickAction()).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.delete)).performClick(); settle()
        rule.onNodeWithText("${first[0]} (2)").assertDoesNotExist()
        // the sheet after the deleted one is now current; the first tap switches back, the second opens the menu
        rule.onNode(hasText(first[0]) and hasClickAction()).performClick(); settle()
        rule.onNode(hasText(first[0]) and hasClickAction()).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.duplicate)).performClick(); settle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-sheet-tabs.png")
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val wb = Formats.readSheet(ctx, Uri.fromFile(f), f.name)
        assertEquals(listOf(first[0], "${first[0]} (2)") + first.drop(1), wb.sheets.map { it.name })
        val a1 = wb.sheets[0].fmtOf(0, 0)
        assertTrue("A1 underlined", a1.underline); assertEquals(0xFFC00000.toInt(), a1.color)
        assertEquals(a1, wb.sheets[1].fmtOf(0, 0))
    }

    // ---------------------------------------------------------------- Slides

    /** A new deck built from a template moves into the full slide editor: text boxes, layouts and the rest. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun newDeckOpensInSlideEditor() {
        shot("flow-deck-new-editor") { DeckScreen(null, {}, template = "pitch") }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.open_slide_editor)).performClick(); settle()
        rule.onNode(hasText(str(R.string.text_box)) and hasClickAction()).performClick(); settle()
        rule.onNodeWithText("Text 2").assertExists()   // the new text box joins the slide's texts
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-deck-new-editor-after.png")
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.open_slide_editor)).assertDoesNotExist()
        rule.onNodeWithText(str(R.string.done_editing)).assertExists()
    }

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

    /**
     * Editing a presentation like a slide editor: a new slide from a layout, a text box (undo and redo), formatting a line, dragging
     * the box on the slide, background, transition and notes, then Save and the file read back.
     */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun slideEditorLayoutsTextBoxFormatDragUndo() {
        val f = copyOf("launch.pptx")
        shot("flow-deck-edit") { DeckScreen(Uri.fromFile(f), onBack = {}) }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.edit_text_slides)).performClick(); settle()
        rule.onNodeWithText(str(R.string.new_slide)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.layout_content)).performClick(); settle()
        rule.onNodeWithText(str(R.string.slide_n, 2)).assertExists()
        rule.onNode(hasSetTextAction() and hasText(str(R.string.ph_title))).performTextReplacement("Agenda"); settle()
        // a text box, undone and redone
        rule.onNode(hasText(str(R.string.text_box)) and hasClickAction()).performScrollTo().performClick(); settle()
        rule.onAllNodesWithContentDescription("text").assertCountEquals(3)          // two layout boxes + the new one
        rule.onNodeWithContentDescription(str(R.string.undo)).performClick(); settle()
        rule.onAllNodesWithContentDescription("text").assertCountEquals(2)
        rule.onNodeWithContentDescription(str(R.string.redo)).performClick(); settle()
        rule.onAllNodesWithContentDescription("text").assertCountEquals(3)
        // format the box's line: bold, centred, larger
        rule.onAllNodesWithContentDescription(str(R.string.format_line)).onLast().performScrollTo().performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.bold)).performScrollTo().performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.align_center)).performScrollTo().performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.larger_text)).performScrollTo().performClick(); settle()
        // drag the new box to the left on the slide
        rule.onAllNodesWithContentDescription("text").onLast().performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(-150f, 120f), 400) }; settle()
        rule.onNodeWithText(str(R.string.transition)).performScrollTo(); settle(5)   // the panel first, then the swatch row
        rule.onNodeWithContentDescription("#203040").performScrollTo().performClick(); settle()
        rule.onNodeWithContentDescription("#203040").assertIsSelected()
        rule.onNode(hasSetTextAction() and hasText(str(R.string.speaker_notes))).performScrollTo(); settle(5)
        rule.onNodeWithText(str(R.string.tr_push)).performScrollTo().performClick(); settle()
        rule.onNodeWithText(str(R.string.tr_push)).assertIsSelected()
        rule.onNode(hasSetTextAction() and hasText(str(R.string.speaker_notes))).performScrollTo().performTextInput("Keep it short."); settle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-deck-edit-done.png")
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val doc = f.inputStream().use { PptxDoc(readZip(it)) }
        val d = doc.deck()
        assertEquals(6, d.slides.size)
        val s = d.slides[1]
        assertEquals(listOf("Agenda", str(R.string.ph_body), str(R.string.ph_text)), s.shapes.flatMap { it.lines }.map { it.text })
        val box = s.shapes.flatMap { it.lines }.last()
        assertTrue(box.bold); assertEquals(1, box.align); assertEquals(26f, box.sizePt, 0.1f)
        val o = doc.objects(1).last()
        assertTrue("moved left and down: ${o.x}, ${o.y}", o.x < 0.24f && o.y > 0.41f)
        assertEquals(0xFF203040.toInt(), s.bg); assertEquals(Transitions.PUSH, s.transition); assertEquals("Keep it short.", s.notes)
    }

    /** Two shapes set to appear on click: saved in the file, and the show reveals them one tap at a time before the next slide. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun slideShapesAppearOnClick() {
        val f = copyOf("launch.pptx")
        val labels = f.inputStream().use { PptxDoc(readZip(it)) }.deck().slides[0].shapes.filter { it.key != null }.mapNotNull { sh -> sh.lines.firstOrNull { it.text.isNotBlank() }?.text }.distinct().take(2)
        assertEquals(2, labels.size)
        shot("flow-deck-builds") { DeckScreen(Uri.fromFile(f), onBack = {}) }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.edit_text_slides)).performClick(); settle()
        rule.onNodeWithText(str(R.string.appear_on_click)).performScrollTo(); settle(5)
        for (l in labels.reversed()) { rule.onNode(hasContentDescription(l) and androidx.compose.ui.test.isToggleable()).performScrollTo().performClick(); settle() }
        // the last listed shape flies in instead of fading
        rule.onAllNodesWithText(str(R.string.tr_fade)).onLast().performScrollTo().performClick(); settle()
        rule.onNodeWithText(str(R.string.fx_fly_in)).performClick(); settle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-deck-builds-panel.png")
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val s = f.inputStream().use { PptxDoc(readZip(it)) }.deck().slides[0]
        assertEquals(2, s.clicks)
        assertEquals("the one switched on first comes first", 1, s.shapes.first { sh -> sh.lines.any { it.text == labels[1] } }.build)
        assertEquals(listOf(Effects.FADE, Effects.FLY_IN).sorted(), s.shapes.filter { it.build > 0 }.distinctBy { it.build }.map { it.effect }.sorted())
        // present: two taps reveal, the third moves on
        rule.onNodeWithContentDescription(str(R.string.present)).performClick(); settle()
        val total = 5
        for (k in 0 until 2) { rule.onNodeWithText("1 / $total").performClick(); settle(10) }
        rule.onAllNodesWithText("1 / $total").assertCountEquals(1)
        rule.onNodeWithText("1 / $total").performClick(); settle(10)
        rule.onAllNodesWithText("2 / $total").assertCountEquals(1)
    }

    /** Any shape from the file can be picked, aligned, filled, outlined, rotated and duplicated, and the file keeps it. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun slideShapeFormatting() {
        val f = copyOf("launch.pptx")
        val before = f.inputStream().use { PptxDoc(readZip(it)) }
        val title = before.objects(0).first { it.kind == "text" && it.label.isNotBlank() }
        shot("flow-deck-shapes") { DeckScreen(Uri.fromFile(f), onBack = {}) }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.edit_text_slides)).performClick(); settle()
        rule.onNodeWithText(str(R.string.tap_shape_hint)).performScrollTo(); settle(5)
        rule.onNode(hasText(title.label.take(23)) and androidx.compose.ui.test.isSelectable()).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.align_slide_bottom)).performScrollTo().performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.align_slide_hcentre)).performClick(); settle()
        rule.onAllNodesWithContentDescription("#4F7CAC")[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle()
        rule.onAllNodesWithContentDescription("#E07A5F")[1].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle()
        rule.onAllNodesWithContentDescription("#4F7CAC")[0].assertIsSelected()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-deck-shapes.png")
        rule.onNodeWithContentDescription(str(R.string.duplicate_x, str(R.string.text_box))).performScrollTo().performClick(); settle()
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val after = f.inputStream().use { PptxDoc(readZip(it)) }
        val o = after.objects(0).first { it.id == title.id }
        assertEquals(1f - o.h, o.y, 0.01f); assertEquals((1f - o.w) / 2f, o.x, 0.01f)
        assertEquals(0xFF4F7CAC.toInt(), o.color); assertEquals(0xFFE07A5F.toInt(), o.outline)
        assertEquals(before.objects(0).size + 1, after.objects(0).size)
    }

    /** A table inserted from the menu, cells typed, a column added; a heart from the Shape menu; both saved in the file. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun slideTableAndShapes() {
        val f = copyOf("launch.pptx")
        shot("flow-deck-table") { DeckScreen(Uri.fromFile(f), onBack = {}) }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.edit_text_slides)).performClick(); settle()
        rule.onNode(hasText(str(R.string.insert_table)) and hasClickAction()).performScrollTo().performClick(); settle()
        rule.onNodeWithText(str(R.string.table_rows_cols, 3, 2)).performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.cell_rc, 1, 1)).performScrollTo().performTextInput("Region"); settle()
        rule.onNodeWithContentDescription(str(R.string.cell_rc, 2, 2)).performScrollTo().performTextInput("42"); settle()
        rule.onNodeWithText(str(R.string.add_column)).performScrollTo().performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.cell_rc, 1, 3)).performScrollTo().performTextInput("Notes"); settle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-deck-table.png")
        rule.onNode(hasText(str(R.string.insert_shape)) and hasClickAction()).performScrollTo().performClick(); settle()
        rule.onNodeWithText(str(R.string.shape_heart)).performClick(); settle()
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val after = f.inputStream().use { PptxDoc(readZip(it)) }
        val t = after.objects(0).first { it.kind == "table" }
        assertEquals(listOf(listOf("Region", "", "Notes"), listOf("", "42", ""), listOf("", "", "")), after.tableCells(0, t.id))
        assertTrue(after.objects(0).any { it.kind == "heart" })
    }

    /** A slide's lines made a numbered list, one indented, and a font picked, all from the line's format row. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun slideListsAndFonts() {
        val f = copyOf("launch.pptx")
        shot("flow-deck-lists") { DeckScreen(Uri.fromFile(f), onBack = {}) }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.edit_text_slides)).performClick(); settle()
        rule.onAllNodesWithText("2", useUnmergedTree = true).onFirst().performClick(); settle()
        rule.onNodeWithText(str(R.string.slide_n, 2)).assertExists()
        val words = f.inputStream().use { PptxDoc(readZip(it)) }.deck().slides[1].shapes.flatMap { it.lines }.filter { it.ref != null }.map { it.words }
        // the second line (the first body line): numbered, then the third indented under it
        rule.onAllNodesWithContentDescription(str(R.string.format_line))[1].performScrollTo().performClick(); settle()
        rule.onNodeWithContentDescription(str(R.string.numbered_list)).performScrollTo().performClick(); settle()
        rule.onNode(hasText(str(R.string.theme_font)) and hasClickAction()).performScrollTo().performClick(); settle()
        rule.onNodeWithText("Georgia").performClick(); settle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-deck-lists.png")
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val l = f.inputStream().use { PptxDoc(readZip(it)) }.deck().slides[1].shapes.flatMap { it.lines }.first { it.words == words[1] }
        assertEquals("1. ", l.prefix); assertEquals("Georgia", l.font)
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun slideShowSetupAndFind() {
        val f = copyOf("launch.pptx")
        shot("flow-deck-setup") { DeckScreen(Uri.fromFile(f), onBack = {}) }
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.edit_text_slides)).performClick(); settle()
        rule.onAllNodesWithText("2", useUnmergedTree = true).onFirst().performClick(); settle()
        rule.onNodeWithText(str(R.string.hide_slide)).performScrollTo().performClick(); settle()
        rule.onNodeWithText(str(R.string.slide_numbers)).performScrollTo().performClick(); settle()
        rule.onAllNodesWithText(str(R.string.apply_to_all_slides))[1].performScrollTo().performClick(); settle()
        val word = f.inputStream().use { PptxDoc(readZip(it)) }.deck().slides[0].shapes.flatMap { it.lines }.filter { it.ref != null }
            .flatMap { it.words.split(' ') }.first { it.length > 3 && it.all(Char::isLetter) }
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-deck-setup.png")
        rule.onNodeWithContentDescription(str(R.string.more_actions)).performClick(); settle(5)
        rule.onNodeWithText(str(R.string.find_replace)).performClick(); settle()
        rule.onAllNodes(hasSetTextAction() and hasText(str(R.string.find))).onLast().performTextInput(word); settle()
        rule.onNode(hasSetTextAction() and hasText(str(R.string.replace_with))).performTextInput("Zqx"); settle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/ScreenFlowsTest-flow-deck-find.png")
        rule.onNodeWithText(str(R.string.replace_all)).performClick(); settle()
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        val back = f.inputStream().use { PptxDoc(readZip(it)) }
        assertTrue(back.deck().slides[1].hidden)
        assertTrue(back.hasSlideNumbers)
        assertEquals(0, back.countMatches(word))
        assertTrue(back.countMatches("Zqx") > 0)
        assertEquals(1, back.deck().slides.map { it.transition }.distinct().size)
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
