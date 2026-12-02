package `in`.visheshraghuvanshi.documents.corpus

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import `in`.visheshraghuvanshi.documents.core.Kind
import `in`.visheshraghuvanshi.documents.office.*
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Opens every file in src/test/resources/corpus through the same code the screens use (Formats, PptxDoc / OdpDoc, Legacy) and reports
 * what each one produced. Files come from python-docx / python-pptx / openpyxl, reportlab and LibreOffice (see README-make_corpus.py.txt).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CorpusTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun corpus(): List<File> = File(javaClass.classLoader!!.getResource("corpus/report.docx").toURI()).parentFile!!
        .listFiles()!!.filter { !it.name.startsWith("README") }.sortedBy { it.name }

    /** What a screen would show, summarised; throws what the screen would report as "can't open". */
    private fun open(f: File): String {
        val uri = Uri.fromFile(f)
        return when (Kind.ofName(f.name)) {
            Kind.DOC -> { val m = Formats.readDoc(ctx, uri, f.name); "paras=${m.paras.size} text=\"${m.paras.joinToString(" ") { it.text }.take(60)}\" tables=${m.paras.count { it.table != null }} images=${m.paras.count { it.image != null }}" }
            Kind.SHEET -> { val wb = Formats.readSheet(ctx, uri, f.name); wb.sheets.joinToString { s -> "${s.name}[${s.rows}x${s.cols}] A1=${s.shown(0, 0)} last=${s.shown(s.rows - 1, s.cols - 1)}" } }
            Kind.SLIDES -> when (Formats.ext(f.name)) {
                "ppt" -> { val o = Legacy.readPpt(f.readBytes()); "outline slides=${o.size} first=\"${o.firstOrNull()?.title}\"" }
                "odp" -> deckSummary(OdpDoc(f.inputStream().use { readZip(it) }).deck())
                else -> deckSummary(PptxDoc(f.inputStream().use { readZip(it) }).deck())
            }
            Kind.PDF -> "pdf ${f.length()} bytes (rendered by the platform PdfRenderer)"
            Kind.IMAGE -> "image"
            null -> throw IllegalStateException("no Kind for ${f.name}")
        }
    }

    private fun deckSummary(d: Deck) = "slides=${d.slides.size} size=${d.wPt.toInt()}x${d.hPt.toInt()}pt shapes=${d.slides.map { it.shapes.size }} " +
        "pics=${d.slides.sumOf { s -> s.shapes.count { it.image != null } }} first=\"${d.slides.first().shapes.flatMap { it.lines }.joinToString(" | ") { it.text }.take(70)}\""

    @Test fun everyFileOpens() {
        val failures = mutableListOf<String>()
        for (f in corpus()) {
            val r = runCatching { open(f) }
            println((if (r.isSuccess) "OK   " else "FAIL ") + f.name.padEnd(22) + (r.getOrNull() ?: r.exceptionOrNull()!!.let { "${it.javaClass.simpleName}: ${it.message}" }))
            r.exceptionOrNull()?.let { failures += "${f.name}: $it"; it.printStackTrace() }
        }
        assertTrue("files that do not open:\n" + failures.joinToString("\n"), failures.isEmpty())
    }
}
