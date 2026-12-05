package `in`.visheshraghuvanshi.voffice.shots

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import `in`.visheshraghuvanshi.voffice.core.ThemeMode
import `in`.visheshraghuvanshi.voffice.ui.AppNav
import `in`.visheshraghuvanshi.voffice.ui.LocalWin
import `in`.visheshraghuvanshi.voffice.ui.OnboardingScreen
import `in`.visheshraghuvanshi.voffice.ui.rememberWinInfo
import `in`.visheshraghuvanshi.voffice.ui.recordOpened
import `in`.visheshraghuvanshi.voffice.ui.theme.VofficeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import `in`.visheshraghuvanshi.voffice.prefs
import kotlinx.coroutines.flow.first

/**
 * Screenshots of the real app (AppNav, the navigation shell and every viewer) opening files from the test corpus.
 * Run: ./gradlew testFossDebugUnitTest --tests '*ScreenShots*' -Pshots   ->  app/build/outputs/roborazzi/<name>.png
 * Without -Pshots the screens are still composed (smoke test: they must not crash), but no image is written.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
abstract class ScreenTestBase {
    @get:Rule val rule = createComposeRule()

    protected fun corpus(name: String): Uri = Uri.fromFile(File(javaClass.classLoader!!.getResource("corpus/$name").toURI()))

    protected fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent {
            VofficeTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamic = false) {
                CompositionLocalProvider(LocalWin provides rememberWinInfo()) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
                }
            }
        }
        // Files load on Dispatchers.IO; let them finish and the UI settle before capturing.
        repeat(30) { rule.waitForIdle(); Thread.sleep(60); rule.mainClock.advanceTimeBy(100) }
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/${javaClass.simpleName}-$name.png")
    }

    /** Lets IO work finish and the UI settle (Robolectric runs the main clock manually). */
    protected fun settle(rounds: Int = 20) { repeat(rounds) { rule.waitForIdle(); Thread.sleep(40); rule.mainClock.advanceTimeBy(100) } }

    /** A writable copy of a corpus file, so editors can save back to it. */
    protected fun copyOf(name: String): java.io.File {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val f = java.io.File(ctx.filesDir, "work-${System.nanoTime()}-$name"); java.io.File(corpus(name).path!!).copyTo(f); return f
    }

    protected fun open(file: String?, dark: Boolean = false) = shot((file ?: "home").replace('.', '_') + if (dark) "-dark" else "", dark) {
        AppNav(file?.let { corpus(it) }, {})
    }

    /** Fill Recents the way a user would: by opening the corpus files (newest first). */
    protected fun withRecents() = kotlinx.coroutines.runBlocking {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        for (n in listOf("table.csv", "notes.md", "report.odt", "sales.xlsx", "letter.pdf", "report.docx", "launch.pptx")) { ctx.recordOpened(corpus(n)); Thread.sleep(5) }
    }

}

@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
open class ScreenShots : ScreenTestBase() {
    @Test fun home() { withRecents(); open(null) }
    @Test fun homeDark() { withRecents(); open(null, dark = true) }
    @Test fun homeEmpty() = open(null)
    /** Worst-case names: very long, unbroken, non-Latin, emoji, one letter. */
    @Test fun homeWorstCase() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        kotlinx.coroutines.runBlocking {
            for ((src, name) in listOf("report.docx" to "Quarterly_financial_report_FINAL_v12_reviewed_by_legal_and_approved_2026-11-30_copy(3).docx",
                    "sales.xlsx" to "बिक्री रिपोर्ट नवंबर २०२६ — सभी क्षेत्र.xlsx", "launch.pptx" to "🚀🚀 Launch 🎉.pptx", "letter.pdf" to "a.pdf",
                    "notes.md" to "تقرير المبيعات الشهري.md")) {
                val f = java.io.File(ctx.filesDir, name); java.io.File(corpus(src).path!!).copyTo(f, overwrite = true)
                ctx.recordOpened(android.net.Uri.fromFile(f)); Thread.sleep(5)
            }
        }
        shot("home-worst") { `in`.visheshraghuvanshi.voffice.ui.AppNav(null, {}) }
    }
    @Test fun tools() = shot("tools") { `in`.visheshraghuvanshi.voffice.ui.ToolsScreen({ _, _ -> }, {}) }
    @Test fun scansEmpty() = shot("scans-empty") { `in`.visheshraghuvanshi.voffice.ui.ScansScreen({}, {}, {}, source = { emptyList() }) }
    @Test fun scans() = shot("scans") {
        `in`.visheshraghuvanshi.voffice.ui.ScansScreen({}, {}, {}, source = {
            val now = 1_780_000_000_000L
            listOf("Scan 2026-11-30 Receipt.pdf", "Scan 2026-11-28 Lease.pdf", "Scan 2026-11-20 ID card.pdf", "Scan 2026-11-02 Notes.pdf")
                .mapIndexed { i, n -> `in`.visheshraghuvanshi.voffice.core.DocEntry(corpus("letter.pdf").toString().replace("letter.pdf", "letter.pdf?$i"), n, 180_000L * (i + 1), now - i * 86_400_000L * 3) }
        })
    }
    @Test fun settings() = shot("settings") { `in`.visheshraghuvanshi.voffice.ui.SettingsScreen() }
    @Test fun onboarding() = shot("onboarding") { OnboardingScreen {} }
    @Test fun onboardingDark() = shot("onboarding-dark", dark = true) { OnboardingScreen {} }
    @Test fun settingsDark() = shot("settings-dark", dark = true) { `in`.visheshraghuvanshi.voffice.ui.SettingsScreen() }
    @Test fun templatesDocs() = shot("templates-doc") { `in`.visheshraghuvanshi.voffice.ui.TemplatesScreen(`in`.visheshraghuvanshi.voffice.core.Kind.DOC, {}) {} }
    @Test fun templatesSheets() = shot("templates-sheet") { `in`.visheshraghuvanshi.voffice.ui.TemplatesScreen(`in`.visheshraghuvanshi.voffice.core.Kind.SHEET, {}) {} }
    @Test fun templatesDecks() = shot("templates-slides") { `in`.visheshraghuvanshi.voffice.ui.TemplatesScreen(`in`.visheshraghuvanshi.voffice.core.Kind.SLIDES, {}) {} }
    @Test fun templateResume() = shot("template-resume") { `in`.visheshraghuvanshi.voffice.ui.WordScreen(null, {}, {}, template = "resume") }
    @Test fun templateBudget() = shot("template-budget") { `in`.visheshraghuvanshi.voffice.ui.SheetScreen(null, {}, template = "budget") }
    @Test fun templatePitch() = shot("template-pitch") { `in`.visheshraghuvanshi.voffice.ui.DeckScreen(null, {}, template = "pitch") }
    @Test fun docx() = open("report.docx")
    @Test fun headerFooterNotes() = open("hf-notes.docx")
    @Test fun commentsAndChanges() = open("comments.docx")
    @Test fun chartKinds() = shot("chart-kinds") {
        val data = `in`.visheshraghuvanshi.voffice.office.ChartData(listOf("North", "South", "East", "West"), listOf("2025" to listOf(12.0, 8.0, 15.0, 6.0), "2026" to listOf(14.0, 11.0, 9.0, 10.0)))
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(12.dp)) {
            for (k in 0..5) `in`.visheshraghuvanshi.voffice.ui.ChartCanvas(k, data, androidx.compose.ui.Modifier.padding(bottom = 8.dp))
        }
    }
    @Test fun chartKindsAreaDoughnut() = shot("chart-kinds-2") {
        val data = `in`.visheshraghuvanshi.voffice.office.ChartData(listOf("North", "South", "East", "West"), listOf("2025" to listOf(12.0, 8.0, 15.0, 6.0), "2026" to listOf(14.0, 11.0, 9.0, 10.0)))
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(12.dp)) {
            for (k in 4..5) `in`.visheshraghuvanshi.voffice.ui.ChartCanvas(k, data, androidx.compose.ui.Modifier.padding(bottom = 8.dp))
        }
    }
    @Test fun odt() = open("report.odt")
    @Test fun doc() = open("report.doc")
    /** Legacy files open as a copy (Save asks for a new name), but they still belong in Recents. */
    @Test fun legacyDocGoesToRecents() {
        open("report.doc")
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val recents = kotlinx.coroutines.runBlocking { ctx.prefs.recents.first() }
        org.junit.Assert.assertTrue(recents.map { it.name }.toString(), recents.any { it.name == "report.doc" })
    }
    @Test fun launcherIcon() = shot("launcher-icon") {
        androidx.compose.foundation.layout.Row(Modifier.padding(16.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
            `in`.visheshraghuvanshi.voffice.ui.BrandMark(120.dp); `in`.visheshraghuvanshi.voffice.ui.BrandMark(48.dp)
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(`in`.visheshraghuvanshi.voffice.R.drawable.ic_launcher_monochrome), null,
                Modifier.background(androidx.compose.ui.graphics.Color(0xFF2B2A33)).size(120.dp),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(androidx.compose.ui.graphics.Color(0xFFC9C4FF)))
        }
    }
    @Test fun rtf() = open("report.rtf")
    @Test fun md() = open("notes.md")
    @Test fun txt() = open("plain.txt")
    @Test fun pptx() = open("launch.pptx")
    @Test fun pptxDark() = open("launch.pptx", dark = true)
    @Test fun docxDark() = open("report.docx", dark = true)
    @Test fun xlsxDark() = open("sales.xlsx", dark = true)
    @Test fun csvDark() = open("table.csv", dark = true)
    @Test fun mdDark() = open("notes.md", dark = true)
    @Test fun ppt() = open("launch.ppt")
    @Test fun odp() = open("launch.odp")
    @Test fun xlsx() = open("sales.xlsx")
    @Test fun ods() = open("sales.ods")
    @Test fun xls() = open("sales.xls")
    @Test fun csv() = open("table.csv")
    @Test fun pdf() = open("letter.pdf")
}

/** The same screens on a tablet in landscape (navigation rail, list-detail). */
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land-xhdpi")
class TabletShots : ScreenShots()
