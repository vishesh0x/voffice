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
}
