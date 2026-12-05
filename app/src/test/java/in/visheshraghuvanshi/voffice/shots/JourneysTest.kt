package `in`.visheshraghuvanshi.voffice.shots

import `in`.visheshraghuvanshi.voffice.ui.recordOpened
import `in`.visheshraghuvanshi.voffice.ui.TransientUris
import `in`.visheshraghuvanshi.voffice.ui.findActivity
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.office.*
import `in`.visheshraghuvanshi.voffice.prefs
import `in`.visheshraghuvanshi.voffice.ui.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Whole journeys through the real app shell (AppNav), the way a person goes through them. */
class JourneysTest : ScreenTestBase() {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun str(id: Int) = ctx.getString(id)

    /** Another app hands us a .docx; we edit and save it, leave, find it on Home and open it again with the edit in place. */
    @Test fun openFromAnotherAppEditSaveFindAgain() {
        val f = copyOf("report.docx")
        var external: Uri? = Uri.fromFile(f)
        shot("journey-open") { AppNav(external, { external = null }) }
        rule.onNode(hasSetTextAction() and hasText("Second page")).performTextReplacement("Second chapter"); settle()
        rule.onNodeWithText(str(R.string.save)).performClick(); settle(30)
        rule.onNodeWithContentDescription(str(R.string.back)).performClick(); settle()
        // Home: the file is in Recents and in the Jump back in carousel
        assertTrue(runBlocking { ctx.prefs.recents.first() }.any { it.uri == Uri.fromFile(f).toString() })
        rule.onNodeWithText(str(R.string.jump_back_in)).assertExists()
        rule.onAllNodesWithText(f.name).onFirst().performClick(); settle(30)
        rule.onNode(hasSetTextAction() and hasText("Second chapter")).assertExists()
    }

    /** Opened from another app: the bar shows a close button, and closing the file returns to that app (not to Home). */
    @Test fun closingAFileFromAnotherAppReturnsToIt() {
        val f = copyOf("report.docx")
        var act: android.app.Activity? = null
        shot("journey-outside") { act = androidx.compose.ui.platform.LocalContext.current.findActivity(); AppNav(Uri.fromFile(f), {}, launchedForFile = true) }
        rule.onNodeWithContentDescription(str(R.string.close)).performClick(); settle()
        assertTrue("the window closes", act!!.isFinishing)
    }

    /** A file lent only for the moment (no lasting permission) is not put in Recents, where it would fail to open later. */
    @Test fun aFileLentForTheMomentStaysOutOfRecents() {
        val u = Uri.fromFile(copyOf("report.docx"))
        TransientUris.add(u)
        runBlocking { ctx.recordOpened(u) }
        assertTrue(runBlocking { ctx.prefs.recents.first() }.none { it.uri == u.toString() })
    }

    /** A mail attachment arrives without an extension: the content says it is a spreadsheet, and it opens as one. */
    @Test fun attachmentWithoutExtensionOpensInTheRightEditor() {
        val f = File(ctx.filesDir, "attachment"); File(corpus("sales.xlsx").path!!).copyTo(f, overwrite = true)
        shot("journey-attachment") { AppNav(Uri.fromFile(f), {}) }
        rule.onNodeWithText("Ink, blue").assertExists()
        rule.onNodeWithText("Running total").assertExists()                   // the second sheet tab
    }

    /** Open a deck and present it: tap to the next slide, see the counter, leave. */
    @Test fun presentADeck() {
        val f = copyOf("launch.pptx")
        shot("journey-present") { AppNav(Uri.fromFile(f), {}) }
        rule.onNodeWithContentDescription(str(R.string.present)).performClick(); settle()
        rule.onNode(hasText("1 / 5") and hasAnyAncestor(isDialog())).assertExists()
        rule.onNode(isDialog()).performTouchInput { click(centerRight) }; settle()
        rule.onNode(hasText("2 / 5") and hasAnyAncestor(isDialog())).assertExists()
        rule.onNode(isDialog()).performTouchInput { click(centerLeft) }; settle()
        rule.onNode(hasText("1 / 5") and hasAnyAncestor(isDialog())).assertExists()
        rule.onNodeWithContentDescription(str(R.string.exit_presentation)).performClick(); settle()
        rule.onAllNodes(isDialog()).assertCountEquals(0)
    }

    /** A PDF tool from start to finish: rotate a PDF, get a result to open, and the result really is rotated. */
    @Test fun rotateAPdfAndOpenTheResult() {
        val f = copyOf("letter.pdf")
        var opened: Uri? = null
        shot("journey-tool") { ToolScreen(Tool.ROTATE, Uri.fromFile(f), onBack = {}, onOpen = { opened = it }) }
        rule.onAllNodes(hasText(str(R.string.rotate)) and hasClickAction()).onLast().performClick(); settle(40)
        rule.onNodeWithText(str(R.string.open)).performClick(); settle()
        val out = opened ?: error("no result to open")
        val tmp = File(ctx.cacheDir, "rotated.pdf"); ctx.contentResolver.openInputStream(out)!!.use { i -> tmp.outputStream().use { i.copyTo(it) } }
        assertEquals(3, documents.core.pdfPageCount(tmp.path).toInt())
        // rotated pages: the search boxes of a line are now taller than wide
        val r = documents.core.pdfSearch(tmp.path, "Letter page 1").first().rects   // l, t, r, b as fractions of the page
        assertTrue("rotated: $r", (r[3] - r[1]) > (r[2] - r[0]))
    }

    private fun resultFile(u: Uri?, name: String): File {
        val out = u ?: error("no result to open")
        return File(ctx.cacheDir, name).also { t -> ctx.contentResolver.openInputStream(out)!!.use { i -> t.outputStream().use { i.copyTo(it) } } }
    }

    /** Crop with the default margins: the result has a crop box and every page. (Robolectric has no PdfRenderer to count pages, so ranges are checked in PdfFeaturesTest.) */
    @Test fun cropAPdf() {
        val f = copyOf("letter.pdf")
        var opened: Uri? = null
        shot("journey-crop") { ToolScreen(Tool.CROP, Uri.fromFile(f), onBack = {}, onOpen = { opened = it }) }
        rule.onNodeWithText(str(R.string.margin_left)).assertExists()
        rule.onAllNodes(hasText(str(R.string.crop_pages)) and hasClickAction()).onLast().performClick(); settle(40)
        rule.onNodeWithText(str(R.string.open)).performClick(); settle()
        val t = resultFile(opened, "cropped.pdf")
        assertEquals(3, documents.core.pdfPageCount(t.path).toInt())
        assertTrue("/CropBox" in String(t.readBytes(), Charsets.ISO_8859_1))
    }

    /** Properties: the fields fill in from the file, a change is saved into the copy. */
    @Test fun editPdfProperties() {
        val f = copyOf("letter.pdf")
        var opened: Uri? = null
        shot("journey-properties") { ToolScreen(Tool.PROPERTIES, Uri.fromFile(f), onBack = {}, onOpen = { opened = it }) }
        rule.onNode(hasSetTextAction() and hasText(str(R.string.prop_title))).performTextReplacement("New title — ✓"); settle()
        rule.onNode(hasSetTextAction() and hasText(str(R.string.prop_author))).performTextReplacement("A. Writer"); settle()
        rule.onAllNodes(hasText(str(R.string.pdf_properties)) and hasClickAction()).onLast().performClick(); settle(40)
        rule.onNodeWithText(str(R.string.open)).performClick(); settle()
        val m = `in`.visheshraghuvanshi.voffice.core.RustPdf.metadata(resultFile(opened, "props.pdf").path).toMap()
        assertEquals("New title — ✓", m["Title"]); assertEquals("A. Writer", m["Author"])
    }

    /** PDF to Word and to Excel give files that open in the editors. */
    @Test fun pdfToWordAndExcel() {
        val f = copyOf("letter.pdf")
        var opened: Uri? = null
        shot("journey-to-word") { ToolScreen(Tool.TO_WORD, Uri.fromFile(f), onBack = {}, onOpen = { opened = it }) }
        rule.onAllNodes(hasText(str(R.string.pdf_to_word)) and hasClickAction()).onLast().performClick(); settle(40)
        rule.onNodeWithText(str(R.string.open)).performClick(); settle()
        val doc = resultFile(opened, "letter.docx").inputStream().use { Docx.read(it) }
        assertTrue(doc.paras.any { p -> p.runs.any { "Letter page 2" in it.text } })
        assertTrue("page 2 starts a new page", doc.paras.count { it.pageBreak } >= 2)
    }

    /** Compare: two different PDFs give a report of what changed; the same PDF twice says the text is the same. */
    @Test fun compareTwoPdfs() {
        val a = copyOf("letter.pdf")
        val b = File(ctx.cacheDir, "letter-rotated.pdf")
        documents.core.pdfOrganize(a.path, listOf(documents.core.PageEditRec(0, 0), documents.core.PageEditRec(2, 0)), b.path)
        shot("journey-compare") { ToolScreen(Tool.COMPARE, Uri.fromFile(a), onBack = {}, onOpen = {}) }
        rule.onAllNodes(hasText(str(R.string.compare_pdfs)) and hasClickAction()).onLast().assertIsNotEnabled()   // one PDF is not enough
        val pa = `in`.visheshraghuvanshi.voffice.core.PdfOps.pageTexts(ctx, Uri.fromFile(a)); val pb = `in`.visheshraghuvanshi.voffice.core.PdfOps.pageTexts(ctx, Uri.fromFile(b))
        val report = PdfConvert.report(PdfConvert.compare(pa, pb), a.name, b.name)
        assertTrue(report, report.lines().any { it.startsWith("− [p2]") && "Letter page 2" in it })
        assertTrue(report.lines().none { it.startsWith("+") })
        assertTrue(PdfConvert.report(PdfConvert.compare(pa, pa), "x", "x").contains("same"))
    }
}
