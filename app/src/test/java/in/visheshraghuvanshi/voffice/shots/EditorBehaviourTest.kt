package `in`.visheshraghuvanshi.voffice.shots

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import `in`.visheshraghuvanshi.voffice.ui.WordScreen
import org.junit.Assert.assertFalse
import org.junit.Test

/** Reading a document shows just the page; the formatting toolbar appears while typing and Back puts it away first. */
class EditorBehaviourTest : ScreenTestBase() {
    @Test fun toolbarOnlyWhileTyping() {
        var left = false
        shot("editor-reading") { WordScreen(corpus("report.docx"), onBack = { left = true }, onOpenSaved = {}) }
        rule.onAllNodesWithContentDescription("Bold").assertCountEquals(0)
        rule.onAllNodesWithText("Save").assertCountEquals(0)          // nothing changed yet
        rule.onNodeWithText("Second page").performClick()
        repeat(10) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(100) }
        rule.onAllNodesWithContentDescription("Bold").assertCountEquals(1)
        Espresso.pressBack()
        repeat(10) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(100) }
        rule.onAllNodesWithContentDescription("Bold").assertCountEquals(0)
        assertFalse("first Back only stops typing", left)
    }

    /** A reviewed file: the notice offers Reject all, which shows the text as it was before the changes. */
    @Test fun rejectTrackedChanges() {
        shot("editor-tracked") { WordScreen(corpus("comments.docx"), onBack = {}, onOpenSaved = {}) }
        rule.onAllNodesWithText("Second paragraph kept added").assertCountEquals(1)
        rule.onNodeWithText("Reject all").performClick()
        repeat(15) { rule.waitForIdle(); Thread.sleep(40); rule.mainClock.advanceTimeBy(100) }
        rule.onAllNodesWithText("Second paragraph kept removed").assertCountEquals(1)
        rule.onAllNodesWithText("Save").assertCountEquals(1)                      // the document now differs from the file
    }

    /** A file that was deleted after it was listed: a plain message, not the exception's text, and every editor says so. */
    @Test fun deletedFileSaysSoPlainly() {
        val gone = android.net.Uri.fromFile(java.io.File("/nonexistent/folder/missing.docx"))
        shot("editor-missing") { WordScreen(gone, onBack = {}, onOpenSaved = {}) }
        repeat(10) { rule.waitForIdle(); Thread.sleep(30); rule.mainClock.advanceTimeBy(100) }
        rule.onAllNodesWithText("This file was moved or deleted, so it has been taken off Recent.").assertCountEquals(1)
        rule.onAllNodesWithText("ENOENT", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("Exception", substring = true).assertCountEquals(0)
    }
}
