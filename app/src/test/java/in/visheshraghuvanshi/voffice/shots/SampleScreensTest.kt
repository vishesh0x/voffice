package `in`.visheshraghuvanshi.voffice.shots

import android.net.Uri
import androidx.compose.ui.test.hasText
import `in`.visheshraghuvanshi.voffice.ui.AppNav
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File

/**
 * Opens every real-world sample in its screen, as a user would from Files (only with -Psamples=/path/to/folder; screenshots with
 * -Pshots go to build/outputs/roborazzi/SampleScreensTest-*.png). A screen must not show a "Can’t open" state.
 */
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class SampleScreensTest : ScreenTestBase() {
    private val dir = System.getProperty("samples.dir")?.let(::File)?.takeIf { it.isDirectory }

    private fun openSample(name: String) {
        assumeTrue(dir != null && File(dir, name).exists())
        shot(name.replace('.', '_')) { AppNav(Uri.fromFile(File(dir, name)), {}) }
        // Every "could not open" state in the app starts with "Can’t" (cant_open_document, cant_read_pdf_msg, …).
        assertTrue("$name shows an error", rule.onAllNodes(hasText("Can’t", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test fun csv() = openSample("sample-1.csv")
    @Test fun doc() = openSample("sample-1.doc")
    @Test fun md() = openSample("sample-1.md")
    @Test fun odp() = openSample("sample-3.odp")
    @Test fun pptx() = openSample("sample-3.pptx")
    @Test fun odt() = openSample("sample-4.odt")
    @Test fun docx() = openSample("sample-5.docx")
    @Test fun ods() = openSample("sample-5.ods")
    @Test fun rtf() = openSample("sample-5.rtf")
    @Test fun txt() = openSample("sample-5.txt")
    @Test fun xlsx() = openSample("sample-5.xlsx")
    // No PDF here: Robolectric has no platform PdfRenderer (FileDescriptor.getOwnerId); SampleFilesTest checks the sample PDF
    // through the Rust core instead.
}
