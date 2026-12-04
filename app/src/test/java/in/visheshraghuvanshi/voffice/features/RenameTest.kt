package `in`.visheshraghuvanshi.voffice.features

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import `in`.visheshraghuvanshi.voffice.core.DocEntry
import `in`.visheshraghuvanshi.voffice.core.canRename
import `in`.visheshraghuvanshi.voffice.core.cleanFileName
import `in`.visheshraghuvanshi.voffice.core.renameDoc
import `in`.visheshraghuvanshi.voffice.prefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Renaming a file from Home: odd names, clashes, and the file keeping its place in Recents and its star. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RenameTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun namesAreMadeSafe() {
        assertEquals("a_b_c", cleanFileName("a/b\\c"))
        assertEquals("Report _final_", cleanFileName("  Report <final>.. "))
        assertEquals("हिंदी रिपोर्ट", cleanFileName("हिंदी रिपोर्ट"))
        assertEquals("", cleanFileName(" ... "))
        assertEquals(200, cleanFileName("x".repeat(500)).length)
    }

    @Test fun renamesAndRefusesClashes() {
        val dir = File(ctx.filesDir, "rn").apply { deleteRecursively(); mkdirs() }
        val a = File(dir, "a.docx").apply { writeText("a") }; File(dir, "taken.docx").writeText("t")
        assertTrue(ctx.canRename(Uri.fromFile(a)))
        assertNull("must not overwrite another file", ctx.renameDoc(Uri.fromFile(a), "taken.docx"))
        val nu = ctx.renameDoc(Uri.fromFile(a), "New name.docx")!!
        assertEquals("New name.docx", File(nu.path!!).name); assertTrue(File(nu.path!!).readText() == "a")
    }

    @Test fun recentsKeepOrderAndStar() = runBlocking {
        val p = ctx.prefs
        listOf("c", "b", "a").forEach { p.addRecent(DocEntry("file:///$it.docx", "$it.docx", 1, 1)) }
        p.toggleStar("file:///b.docx")
        p.renameRecent("file:///b.docx", DocEntry("file:///z.docx", "z.docx", 1, 1))
        assertEquals(listOf("a.docx", "z.docx", "c.docx"), p.recents.first().map { it.name }.filter { it in setOf("a.docx", "z.docx", "c.docx", "b.docx") })
        assertTrue("file:///z.docx" in p.starred.first())
        // The preferences store outlives the test in this process: leave nothing starred or listed for the next one.
        p.toggleStar("file:///z.docx"); listOf("a", "z", "c").forEach { p.removeRecent("file:///$it.docx") }
    }
}
