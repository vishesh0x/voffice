package `in`.visheshraghuvanshi.voffice.shots

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
}
