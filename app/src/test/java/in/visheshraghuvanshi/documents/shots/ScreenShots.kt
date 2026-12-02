package `in`.visheshraghuvanshi.documents.shots

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import `in`.visheshraghuvanshi.documents.core.ThemeMode
import `in`.visheshraghuvanshi.documents.ui.AppNav
import `in`.visheshraghuvanshi.documents.ui.LocalWin
import `in`.visheshraghuvanshi.documents.ui.OnboardingScreen
import `in`.visheshraghuvanshi.documents.ui.rememberWinInfo
import `in`.visheshraghuvanshi.documents.ui.recordOpened
import `in`.visheshraghuvanshi.documents.ui.theme.DocumentsTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Screenshots of the real app (AppNav, the navigation shell and every viewer) opening files from the test corpus.
 * Run: ./gradlew testFossDebugUnitTest --tests '*ScreenShots*' -Pshots   ->  app/build/outputs/roborazzi/<name>.png
 * Without -Pshots the screens are still composed (smoke test: they must not crash), but no image is written.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
open class ScreenShots {
    @get:Rule val rule = createComposeRule()

    protected fun corpus(name: String): Uri = Uri.fromFile(File(javaClass.classLoader!!.getResource("corpus/$name").toURI()))

    protected fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent {
            DocumentsTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamic = false) {
                CompositionLocalProvider(LocalWin provides rememberWinInfo()) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
                }
            }
        }
        // Files load on Dispatchers.IO; let them finish and the UI settle before capturing.
        repeat(30) { rule.waitForIdle(); Thread.sleep(60); rule.mainClock.advanceTimeBy(100) }
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/${javaClass.simpleName}-$name.png")
    }

    protected fun open(file: String?, dark: Boolean = false) = shot((file ?: "home").replace('.', '_') + if (dark) "-dark" else "", dark) {
        AppNav(file?.let { corpus(it) }, {})
    }

    /** Fill Recents the way a user would: by opening the corpus files (newest first). */
    private fun withRecents() = kotlinx.coroutines.runBlocking {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        for (n in listOf("table.csv", "notes.md", "report.odt", "sales.xlsx", "letter.pdf", "report.docx", "launch.pptx")) { ctx.recordOpened(corpus(n)); Thread.sleep(5) }
    }

    @Test fun home() { withRecents(); open(null) }
    @Test fun homeDark() { withRecents(); open(null, dark = true) }
    @Test fun homeEmpty() = open(null)
    @Test fun tools() = shot("tools") { `in`.visheshraghuvanshi.documents.ui.ToolsScreen({ _, _ -> }, {}) }
    @Test fun settings() = shot("settings") { `in`.visheshraghuvanshi.documents.ui.SettingsScreen() }
    @Test fun onboarding() = shot("onboarding") { OnboardingScreen {} }
    @Test fun docx() = open("report.docx")
    @Test fun odt() = open("report.odt")
    @Test fun doc() = open("report.doc")
    @Test fun rtf() = open("report.rtf")
    @Test fun md() = open("notes.md")
    @Test fun txt() = open("plain.txt")
    @Test fun pptx() = open("launch.pptx")
    @Test fun pptxDark() = open("launch.pptx", dark = true)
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
