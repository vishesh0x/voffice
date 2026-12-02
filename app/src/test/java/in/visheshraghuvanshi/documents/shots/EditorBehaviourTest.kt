package `in`.visheshraghuvanshi.documents.shots

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import `in`.visheshraghuvanshi.documents.ui.WordScreen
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
        rule.onAllNodesWithContentDescription("Bold").onFirst()      // toolbar is there
        rule.onAllNodesWithContentDescription("Bold").assertCountEquals(1)
        Espresso.pressBack()
        repeat(10) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(100) }
        rule.onAllNodesWithContentDescription("Bold").assertCountEquals(0)
        assertFalse("first Back only stops typing", left)
    }
}
