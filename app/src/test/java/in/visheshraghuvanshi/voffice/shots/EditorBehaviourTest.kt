package `in`.visheshraghuvanshi.voffice.shots

import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onLast
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.test.espresso.Espresso
import `in`.visheshraghuvanshi.voffice.ui.WordScreen
import org.junit.Assert.assertFalse
import org.junit.Test
import androidx.compose.ui.test.hasText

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

    /** A reviewed file: both changes show inline (marked); the notice offers Reject all, which shows the text as it was before the changes. */
    @Test fun rejectTrackedChanges() {
        shot("editor-tracked") { WordScreen(corpus("comments.docx"), onBack = {}, onOpenSaved = {}) }
        rule.onAllNodes(hasText("Second paragraph kept", substring = true) and hasText("added", substring = true) and hasText("removed", substring = true)).assertCountEquals(1)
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

    private class Owner : androidx.lifecycle.LifecycleOwner {
        val registry = androidx.lifecycle.LifecycleRegistry.createUnsafe(this).apply { currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
        override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
    }

    /** Typing, then the app going to the background, leaves a draft of the unsaved document. */
    @Test fun backgroundingWritesADraft() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val f = copyOf("report.docx"); val u = android.net.Uri.fromFile(f)
        val key = `in`.visheshraghuvanshi.voffice.core.Drafts.key(u, "docx")
        `in`.visheshraghuvanshi.voffice.core.Drafts.clear(ctx, key)
        val owner = Owner()
        shot("editor-draft") {
            androidx.compose.runtime.CompositionLocalProvider(androidx.lifecycle.compose.LocalLifecycleOwner provides owner) { WordScreen(u, onBack = {}, onOpenSaved = {}) }
        }
        rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextInput("DRAFTWORD ")
        settle(5)
        owner.registry.currentState = androidx.lifecycle.Lifecycle.State.CREATED
        repeat(40) { if (`in`.visheshraghuvanshi.voffice.core.Drafts.find(ctx, key) == null) Thread.sleep(50) }
        val d = `in`.visheshraghuvanshi.voffice.core.Drafts.find(ctx, key)
        org.junit.Assert.assertNotNull("no draft written", d)
        val m = d!!.inputStream().use { `in`.visheshraghuvanshi.voffice.office.Formats.readDoc(it, "docx") }
        org.junit.Assert.assertTrue(m.paras.any { it.text.contains("DRAFTWORD") })
    }

    /** Opening a file that has a draft offers it back; Restore shows the unsaved text, marked as changed. */
    @Test fun draftIsOfferedBack() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val f = copyOf("report.docx"); val u = android.net.Uri.fromFile(f)
        val key = `in`.visheshraghuvanshi.voffice.core.Drafts.key(u, "docx")
        val m = `in`.visheshraghuvanshi.voffice.office.DocModel(listOf(`in`.visheshraghuvanshi.voffice.office.Para(`in`.visheshraghuvanshi.voffice.office.PStyle.BODY, "Restored unsaved text")))
        `in`.visheshraghuvanshi.voffice.core.Drafts.save(ctx, key) { `in`.visheshraghuvanshi.voffice.office.Formats.writeDoc(m, "d.docx", it) }
        shot("editor-restore") { WordScreen(u, onBack = {}, onOpenSaved = {}) }
        rule.onAllNodesWithText("Restore unsaved changes?").assertCountEquals(1)
        rule.onNodeWithText("Restore").performClick()
        settle(10)
        rule.onAllNodesWithText("Restored unsaved text").assertCountEquals(1)
        rule.onAllNodesWithText("Save").assertCountEquals(1)
    }

    @Test fun sheetDraftIsOfferedBack() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val f = copyOf("sales.xlsx"); val u = android.net.Uri.fromFile(f)
        val key = `in`.visheshraghuvanshi.voffice.core.Drafts.key(u, "xlsx")
        val sh = `in`.visheshraghuvanshi.voffice.office.Sheet("Sales"); sh.set(0, 0, "Restored cell")
        `in`.visheshraghuvanshi.voffice.core.Drafts.save(ctx, key) { `in`.visheshraghuvanshi.voffice.office.Formats.writeSheet(`in`.visheshraghuvanshi.voffice.office.Workbook(mutableListOf(sh)), "d.xlsx", it) }
        shot("sheet-restore") { `in`.visheshraghuvanshi.voffice.ui.SheetScreen(u, onBack = {}) }
        rule.onNodeWithText("Restore").performClick()
        settle(10)
        rule.onAllNodesWithText("Restored cell").onFirst()
        org.junit.Assert.assertTrue(rule.onAllNodesWithText("Restored cell").fetchSemanticsNodes().isNotEmpty())
        `in`.visheshraghuvanshi.voffice.core.Drafts.clear(ctx, key)
    }

    @Test fun deckDraftIsOfferedBack() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val f = copyOf("launch.pptx"); val u = android.net.Uri.fromFile(f)
        val key = `in`.visheshraghuvanshi.voffice.core.Drafts.key(u, "deck")
        val d = `in`.visheshraghuvanshi.voffice.office.outlineToDeck(listOf(`in`.visheshraghuvanshi.voffice.office.BSlide("Restored slide title", "Body")), `in`.visheshraghuvanshi.voffice.office.BThemes[0])
        `in`.visheshraghuvanshi.voffice.core.Drafts.save(ctx, key) { `in`.visheshraghuvanshi.voffice.office.Pptx.write(d, it) }
        shot("deck-restore") { `in`.visheshraghuvanshi.voffice.ui.DeckScreen(u, onBack = {}) }
        rule.onNodeWithText("Restore").performClick()
        settle(10)
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/EditorBehaviourTest-deck-restored.png")
        org.junit.Assert.assertTrue("the restored one-slide deck replaces the five-slide file", rule.onAllNodesWithText("1 / 1").fetchSemanticsNodes().isNotEmpty())
        `in`.visheshraghuvanshi.voffice.core.Drafts.clear(ctx, key)
    }

    /** Rules from the file colour the matching cells; a rule added from the menu applies at once and is saved with the file. */
    @Test fun conditionalFormattingShowsAndAdds() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val sh = `in`.visheshraghuvanshi.voffice.office.Sheet("Scores")
        listOf("Name", "Ana", "Ben", "Cai", "Dev").forEachIndexed { r, v -> sh.set(r, 0, v) }
        listOf("Score", "92", "48", "75", "30").forEachIndexed { r, v -> sh.set(r, 1, v) }
        sh.cond += `in`.visheshraghuvanshi.voffice.office.CondRule(1, 1, 4, 1, `in`.visheshraghuvanshi.voffice.office.CondRule.LT, "50", fill = 0xFFFFC7CE.toInt(), color = 0xFF9C0006.toInt())
        val f = java.io.File(ctx.filesDir, "cond-${System.nanoTime()}.xlsx")
        f.outputStream().use { `in`.visheshraghuvanshi.voffice.office.Formats.writeSheet(`in`.visheshraghuvanshi.voffice.office.Workbook(mutableListOf(sh)), f.name, it) }
        shot("sheet-cond") { `in`.visheshraghuvanshi.voffice.ui.SheetScreen(android.net.Uri.fromFile(f), onBack = {}) }
        rule.onNode(androidx.compose.ui.test.hasContentDescription("More actions")).performClick(); settle(3)
        rule.onNodeWithText("Conditional formatting").performClick(); settle(5)
        rule.onNodeWithText("Is greater than").performClick(); settle(2)
        rule.onAllNodesWithText("Is at least").onLast().performClick(); settle(2)
        rule.onNodeWithText("Value").performTextInput("90")
        rule.onNodeWithText("Green").performClick()
        rule.onNodeWithText("Add rule").performClick(); settle(5)
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/EditorBehaviourTest-sheet-cond-dialog.png")
        org.junit.Assert.assertTrue(rule.onAllNodesWithText("Is at least “90”").fetchSemanticsNodes().isNotEmpty())
        rule.onAllNodesWithText("Is less than “50”").fetchSemanticsNodes().let { org.junit.Assert.assertTrue("the file's rule is listed", it.isNotEmpty()) }
    }

    /** A list cell offers its choices; a number outside the allowed range is refused with the file's message and not stored. */
    @Test fun dataValidationPicksAndRefuses() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val sh = `in`.visheshraghuvanshi.voffice.office.Sheet("Form")
        sh.set(0, 0, "Answer"); sh.set(0, 1, "Score"); sh.set(1, 0, "pick me"); sh.set(1, 1, "5")
        sh.validations += `in`.visheshraghuvanshi.voffice.office.Validation(1, 0, 9, 0, `in`.visheshraghuvanshi.voffice.office.Validation.LIST, items = listOf("Yes", "No"))
        sh.validations += `in`.visheshraghuvanshi.voffice.office.Validation(1, 1, 9, 1, `in`.visheshraghuvanshi.voffice.office.Validation.WHOLE, `in`.visheshraghuvanshi.voffice.office.CondRule.BETWEEN, "1", "10", error = "Scores go from 1 to 10")
        val f = java.io.File(ctx.filesDir, "dv-${System.nanoTime()}.xlsx")
        f.outputStream().use { `in`.visheshraghuvanshi.voffice.office.Formats.writeSheet(`in`.visheshraghuvanshi.voffice.office.Workbook(mutableListOf(sh)), f.name, it) }
        shot("sheet-validation") { `in`.visheshraghuvanshi.voffice.ui.SheetScreen(android.net.Uri.fromFile(f), onBack = {}) }
        rule.onAllNodesWithText("pick me").onLast().performClick(); settle(3)
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Pick from the list")).performClick(); settle(3)
        rule.onNodeWithText("No").performClick(); settle(3)
        org.junit.Assert.assertTrue(rule.onAllNodesWithText("No").fetchSemanticsNodes().isNotEmpty())
        rule.onNode(androidx.compose.ui.test.SemanticsMatcher("cell B2") { androidx.compose.ui.semantics.SemanticsActions.OnClick in it.config && it.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].label == "Select B2" }).performClick(); settle(3)
        val bar = androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasImeAction(androidx.compose.ui.text.input.ImeAction.Done)
        rule.onNode(bar).performTextReplacement("42"); rule.onNode(bar).performImeAction(); settle(5)
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/EditorBehaviourTest-sheet-validation-refused.png")
        org.junit.Assert.assertTrue("the refusal says why", rule.onAllNodesWithText("Scores go from 1 to 10").fetchSemanticsNodes().isNotEmpty())
        org.junit.Assert.assertTrue("the old value stays", rule.onAllNodesWithText("42").fetchSemanticsNodes().size <= 1)
        rule.onNode(bar).performTextReplacement("7"); rule.onNode(bar).performImeAction(); settle(5)
        org.junit.Assert.assertTrue(rule.onAllNodesWithText("7").fetchSemanticsNodes().isNotEmpty())
    }

    /** A value in the last column must not make every row compose 16,384 cells. */
    @Test(timeout = 120_000) fun veryWideSheetOpens() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val sh = `in`.visheshraghuvanshi.voffice.office.Sheet("Wide"); sh.set(0, 0, "Top left"); sh.set(5, 16_383, "Far right")
        val f = java.io.File(ctx.filesDir, "wide-${System.nanoTime()}.xlsx")
        f.outputStream().use { `in`.visheshraghuvanshi.voffice.office.Formats.writeSheet(`in`.visheshraghuvanshi.voffice.office.Workbook(mutableListOf(sh)), f.name, it) }
        val t = System.nanoTime()
        shot("sheet-wide") { `in`.visheshraghuvanshi.voffice.ui.SheetScreen(android.net.Uri.fromFile(f), onBack = {}) }
        org.junit.Assert.assertTrue(rule.onAllNodesWithText("Top left").fetchSemanticsNodes().isNotEmpty())
        val cells = rule.onAllNodesWithText("Far right").fetchSemanticsNodes().size
        org.junit.Assert.assertEquals("off-screen columns are not composed", 0, cells)
        org.junit.Assert.assertTrue("took ${(System.nanoTime() - t) / 1_000_000} ms", System.nanoTime() - t < 60_000_000_000L)
        // Dragging sideways scrolls the columns: column A goes out of view and later columns come in.
        rule.onAllNodesWithText("Top left").onLast().performTouchInput { swipeLeft(startX = centerX + 300f, endX = centerX - 600f, durationMillis = 400) }
        settle(5)
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/EditorBehaviourTest-sheet-wide-scrolled.png")
        org.junit.Assert.assertEquals("column A still on screen after scrolling", 1, rule.onAllNodesWithText("Top left").fetchSemanticsNodes().size)   // only the formula bar
        org.junit.Assert.assertTrue(rule.onAllNodesWithText("H").fetchSemanticsNodes().isNotEmpty() || rule.onAllNodesWithText("J").fetchSemanticsNodes().isNotEmpty())
    }
}
