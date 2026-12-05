package `in`.visheshraghuvanshi.voffice.shots

import android.content.ClipboardManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithContentDescription
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.test.core.app.ApplicationProvider
import `in`.visheshraghuvanshi.voffice.ui.SheetScreen
import `in`.visheshraghuvanshi.voffice.ui.WordScreen
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Test
import androidx.compose.ui.geometry.Offset

/** A Googlebook / Chromebook with a keyboard and a mouse: spreadsheet keys, range copy and paste, undo / redo. */
@OptIn(ExperimentalTestApi::class)
class KeyboardMouseTest : ScreenTestBase() {
    private fun keys(block: androidx.compose.ui.test.KeyInjectionScope.() -> Unit) { rule.onRoot().performKeyInput(block); settle(6) }
    /** Keys to the topmost window (a dialog such as the slide show). */
    private fun topKeys(block: androidx.compose.ui.test.KeyInjectionScope.() -> Unit) {
        rule.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.performKeyInput(block); settle(6)
    }

    @Test fun spreadsheetWithKeyboard() {
        shot("sheet-keyboard") { SheetScreen(corpus("sales.xlsx"), onBack = {}) }
        settle()
        rule.onNodeWithText("Pens").performClick(); settle(6)                 // A2
        // Shift + Right, Shift + Down: A2:B3, copied as tab-separated text for other apps
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionRight); pressKey(Key.DirectionDown) } }
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        val cb = ApplicationProvider.getApplicationContext<android.content.Context>().getSystemService(ClipboardManager::class.java)
        assertEquals("Pens\t12\nInk, blue\t8", cb.primaryClip!!.getItemAt(0).text.toString())
        // Paste at B7 (an arrow key without Shift collapses the range to the cell it moves to)
        keys { repeat(4) { pressKey(Key.DirectionDown) } }
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.V) } }
        rule.onAllNodesWithText("Pens").assertCountEquals(3)                    // A2, the pasted B7, and the formula bar (B7 is selected)
        // Typing on a cell starts editing it; Enter commits
        keys { pressKey(Key.DirectionDown); pressKey(Key.DirectionDown); pressKey(Key.Nine); pressKey(Key.Nine); pressKey(Key.Enter) }
        rule.onAllNodesWithText("99").assertCountEquals(1)
        // Undo the typing and the paste, redo the paste
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        rule.onAllNodesWithText("99").assertCountEquals(0)
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        rule.onAllNodesWithText("Pens").assertCountEquals(1)
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Y) } }
        rule.onAllNodesWithText("Pens").assertCountEquals(2)
        // Copying a formula cell and pasting it elsewhere moves its relative references: D2 (=B2+C2) pasted at D9 is =B9+C9
        rule.onNodeWithText("27").performClick(); settle(6)                     // D2
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        keys { repeat(7) { pressKey(Key.DirectionDown) } }                      // D9
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.V) } }
        rule.onNodeWithText("=B9+C9").assertExists()                            // the formula bar shows the moved formula
        // Bold on a Shift-selected range formats every cell of it (the Bold toggle follows the selected cell)
        rule.onNodeWithText("Paper").performClick(); settle(6)                  // A4
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionRight) } }     // A4:B4, B4 selected
        rule.onAllNodesWithContentDescription("Bold")[0].performClick(); settle(6)
        rule.onAllNodesWithContentDescription("Bold")[0].assertIsOn()
        keys { pressKey(Key.DirectionLeft) }                                     // A4
        rule.onAllNodesWithContentDescription("Bold")[0].assertIsOn()
        keys { pressKey(Key.DirectionDown) }                                     // A5: outside the range
        rule.onAllNodesWithContentDescription("Bold")[0].assertIsOff()
    }

    @Test fun zoomWithKeyboard() {
        shot("doc-zoom") { WordScreen(corpus("report.docx"), onBack = {}, onOpenSaved = {}) }
        settle()
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Equals) } }
        rule.onNodeWithText("125%").assertExists()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/doc-zoomed.png")
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Minus); pressKey(Key.Minus) } }
        rule.onNodeWithText("80%").assertExists()
        rule.onNodeWithText("100%", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("80%").performClick(); settle(6)                    // tap the percentage: back to 100 %
        rule.onNodeWithText("80%").assertDoesNotExist()
    }

    @Test fun sheetZoomWithKeyboard() {
        shot("sheet-zoom") { SheetScreen(corpus("sales.xlsx"), onBack = {}) }
        settle()
        rule.onNodeWithText("Pens").performClick(); settle(6)
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Minus) } }
        rule.onNodeWithText("80%").assertExists()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/sheet-zoomed.png")
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Zero) } }
        rule.onNodeWithText("80%").assertDoesNotExist()
    }

    @Test fun documentUndoRedoWithKeyboard() {
        shot("doc-keyboard") { WordScreen(corpus("report.docx"), onBack = {}, onOpenSaved = {}) }
        settle()
        rule.onNodeWithText("Second page").performClick(); settle(6)
        rule.onNodeWithText("Second page").performTextReplacement("Second page, edited")
        settle(12)                                                              // edits are recorded once typing pauses
        rule.onAllNodesWithText("Second page, edited").assertCountEquals(1)
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        rule.onAllNodesWithText("Second page, edited").assertCountEquals(0)
        rule.onAllNodesWithText("Second page").assertCountEquals(1)
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Y) } }
        rule.onAllNodesWithText("Second page, edited").assertCountEquals(1)
    }

    /** F5 starts the show; N switches to the presenter view (notes, next slide, timer); arrows move both. */
    @Test fun presenterViewWithNotes() {
        shot("deck-keyboard") { `in`.visheshraghuvanshi.voffice.ui.DeckScreen(null, {}, template = "pitch") }
        settle()
        rule.mainClock.autoAdvance = false   // the presenter's timer ticks forever; the clock is moved by hand below
        keys { pressKey(Key.F5) }
        topKeys { pressKey(Key.N) }
        rule.onNodeWithText("Say who you are and what the company does in one sentence. Thank them for their time.").assertExists()
        topKeys { pressKey(Key.DirectionRight) }
        rule.onNodeWithText("Tell a short story about one real customer with this problem.").assertExists()
        topKeys { pressKey(Key.DirectionRight) }
        rule.onNodeWithText("No notes for this slide").assertExists()
        rule.onNodeWithText("3 / 8").assertExists()
        rule.mainClock.advanceTimeBy(65_000); settle(3)
        // about 65 s have passed (the key presses above move the clock a little too)
        org.junit.Assert.assertTrue(rule.onAllNodes(androidx.compose.ui.test.hasText("1:0", substring = true)).fetchSemanticsNodes().isNotEmpty())
        rule.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/KeyboardMouseTest-presenter.png")
        topKeys { pressKey(Key.Escape) }
        rule.onAllNodesWithText("No notes for this slide").assertCountEquals(0)
    }

    /** In the show: P and a drag draw ink, L points, B blanks the screen, a typed number and Enter jump, G shows every slide. */
    @Test fun presenterTools() {
        shot("deck-tools") { `in`.visheshraghuvanshi.voffice.ui.DeckScreen(null, {}, template = "pitch") }
        settle()
        keys { pressKey(Key.F5) }
        topKeys { pressKey(Key.P) }
        val top = rule.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }
        top.performTouchInput { down(Offset(centerX - 200f, centerY)); moveTo(Offset(centerX, centerY + 80f)); moveTo(Offset(centerX + 200f, centerY - 40f)); up() }; settle(4)
        rule.onNodeWithText("1 / 8").assertExists()                             // drawing did not move on
        rule.onNodeWithContentDescription("Clear ink").assertExists()
        top.captureRoboImage("build/outputs/roborazzi/KeyboardMouseTest-presenter-ink.png")
        topKeys { pressKey(Key.P) }
        topKeys { pressKey(Key.B) }
        rule.onNodeWithContentDescription("Black screen").assertIsOn()
        topKeys { pressKey(Key.B) }
        topKeys { pressKey(Key.Four); pressKey(Key.Enter) }
        rule.onNodeWithText("4 / 8").assertExists()
        topKeys { pressKey(Key.G) }
        rule.onNodeWithText("All slides").assertExists()
        rule.onAllNodes(androidx.compose.ui.test.isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureRoboImage("build/outputs/roborazzi/KeyboardMouseTest-presenter-grid.png")
        rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("click label") { (if (androidx.compose.ui.semantics.SemanticsActions.OnClick in it.config) it.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].label else null) == "Go to slide 2" }).onLast().performClick(); settle(6)
        rule.onNodeWithText("2 / 8").assertExists()
    }

    /** Frozen top row and first column stay while the grid scrolls; a column border drags to a new width. */
    @Test fun frozenPanesAndColumnWidths() {
        shot("sheet-frozen") { SheetScreen(corpus("sales.xlsx"), onBack = {}) }
        settle()
        rule.onNodeWithContentDescription("More actions").performClick(); settle(4)
        rule.onNodeWithText("Freeze top row").performClick(); settle(4)
        rule.onNodeWithContentDescription("More actions").performClick(); settle(4)
        rule.onNodeWithText("Unfreeze").assertExists()
        rule.onNodeWithText("Unfreeze").performClick(); settle(4)
        rule.onNodeWithText("Pens").performClick(); settle(4)                    // A2
        rule.onNodeWithContentDescription("More actions").performClick(); settle(4)
        rule.onNodeWithText("Freeze rows and columns before A2").performClick(); settle(4)
        val before = rule.onNodeWithContentDescription("Resize column A", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        rule.onNodeWithContentDescription("Resize column A", useUnmergedTree = true).performTouchInput { swipeRight(startX = centerX, endX = centerX + 300f) }; settle(6)
        val after = rule.onNodeWithContentDescription("Resize column A", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        org.junit.Assert.assertTrue("column A grew: $before -> $after", after > before + 100)
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/KeyboardMouseTest-sheet-frozen.png")
    }

    /** Filter: drop-down on the header, keep one value, the other rows go and the status line counts what is shown. */
    @Test fun filterRows() {
        shot("sheet-filter") { SheetScreen(corpus("sales.xlsx"), onBack = {}) }
        settle()
        rule.onNodeWithContentDescription("More actions").performClick(); settle(4)
        rule.onNodeWithText("Filter").performClick(); settle(4)
        rule.onNodeWithContentDescription("Filter A", useUnmergedTree = true).performClick(); settle(6)
        rule.onNodeWithText("Clear").performClick(); settle(3)
        rule.onAllNodesWithText("Paper").onLast().performClick(); settle(3)
        rule.onNodeWithText("Apply").performClick(); settle(6)
        rule.onAllNodesWithText("Pens").assertCountEquals(0)
        rule.onNodeWithText("1 of 5 rows shown").assertExists()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/KeyboardMouseTest-sheet-filter.png")
    }
}
