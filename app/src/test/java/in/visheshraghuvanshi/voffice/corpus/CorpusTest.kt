package `in`.visheshraghuvanshi.voffice.corpus

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import `in`.visheshraghuvanshi.voffice.core.Kind
import `in`.visheshraghuvanshi.voffice.office.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import `in`.visheshraghuvanshi.voffice.office.detect
import `in`.visheshraghuvanshi.voffice.office.readDoc
import `in`.visheshraghuvanshi.voffice.office.readSheet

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
                "odp", "fodp" -> deckSummary(OdpDoc(f.inputStream().use { readZip(it) }).deck())
                else -> deckSummary(PptxDoc(f.inputStream().use { readZip(it) }).deck())
            }
            Kind.PDF -> "pdf ${f.length()} bytes (rendered by the platform PdfRenderer)"
            Kind.IMAGE -> "image"
            null -> throw IllegalStateException("no Kind for ${f.name}")
        }
    }

    private fun deckSummary(d: Deck) = "slides=${d.slides.size} size=${d.wPt.toInt()}x${d.hPt.toInt()}pt shapes=${d.slides.map { it.shapes.size }} " +
        "pics=${d.slides.sumOf { s -> s.shapes.count { it.image != null } }} first=\"${d.slides.first().shapes.flatMap { it.lines }.joinToString(" | ") { it.text }.take(70)}\""

    private fun doc(name: String): DocModel { val f = file(name); return Formats.readDoc(ctx, Uri.fromFile(f), f.name) }
    private fun file(name: String) = corpus().first { it.name == name }
    private fun deck(name: String): Deck = file(name).inputStream().use { readZip(it) }.let { if (name.endsWith(".odp")) OdpDoc(it).deck() else PptxDoc(it).deck() }
    private fun deckText(d: Deck, i: Int) = d.slides[i].shapes.flatMap { it.lines }.joinToString(" | ") { it.text }

    @Test fun wordDocumentsKeepStructure() {
        for (name in listOf("report.docx", "lo-report.docx", "report.odt", "report.rtf")) {
            val m = doc(name)
            assertEquals("$name title", "Quarterly report", m.paras.first { it.text.isNotBlank() }.text)
            assertTrue("$name bullets", m.paras.count { it.style == PStyle.BULLET } >= 2)
            assertTrue("$name numbers", m.paras.count { it.style == PStyle.NUMBER } >= 2)
            assertEquals("$name tables", 1, m.paras.count { it.table != null })
            assertEquals("$name table cell", "Pens", m.paras.first { it.table != null }.table!!.cells[1][0])
            assertTrue("$name bold run", m.paras.any { p -> p.runs.any { it.b && it.text == "bold" } })
            assertTrue("$name private-use glyphs", m.paras.none { p -> p.text.any { it in '\uF000'..'\uF0FF' } })
            assertEquals("$name pictures", 1, m.paras.count { it.image != null })
            assertTrue("$name page break before 'Second page'", m.paras.first { it.text == "Second page" }.pageBreak)
        }
    }

    @Test fun documentsKeepTheirLook() {
        for (name in listOf("report.docx", "lo-report.docx", "report.odt")) {
            val m = doc(name)
            val title = m.looks.of(m.paras.first { it.text == "Quarterly report" })
            assertEquals("$name title size", 26f, title.sizePt, 0.6f)
            assertEquals("$name title colour", 0xFF17365D.toInt(), title.color)
            assertEquals("$name title rule", 0xFF4F81BD.toInt(), title.ruleBelow)
            val h1 = m.looks.of(m.paras.first { it.text == "Summary" })
            assertTrue("$name heading bold blue", h1.bold && h1.color == 0xFF365F91.toInt() && h1.sizePt == 14f)
            assertEquals("$name body font", "Cambria", m.looks.of(m.paras.first { it.text.startsWith("This paragraph") }).font)
            assertEquals("$name US Letter", 612f, m.looks.page.wPt, 1f)
        }
        val rtf = doc("report.rtf")
        val runs = rtf.paras.first { it.text.startsWith("This paragraph") }.runs
        assertTrue("rtf runs carry font and size", runs.all { it.font != null && it.size > 0f })
    }

    @Test fun savingKeepsTheLook() {
        val out = java.io.File("build/outputs/roundtrip").apply { mkdirs() }
        for (name in listOf("report.docx", "report.odt", "report.rtf")) for (target in listOf("docx", "odt")) {
            val a = doc(name)
            val bytes = java.io.ByteArrayOutputStream().also { if (target == "docx") Docx.write(a, it) else Odf.writeOdt(a, it) }.toByteArray()
            java.io.File(out, name.replace('.', '_') + "." + target).writeBytes(bytes)   // for checking in LibreOffice / Word
            val b = if (target == "docx") Docx.read(bytes.inputStream()) else Odf.readOdt(bytes.inputStream())
            val name = "$name -> $target"
            assertEquals("$name text", a.paras.map { it.text }, b.paras.map { it.text })
            assertEquals("$name styles", a.paras.map { it.style }, b.paras.map { it.style })
            for ((pa, pb) in a.paras.zip(b.paras)) {
                if (pa.isBlock) continue
                // What is drawn: direct paragraph spacing may move into the paragraph's style on save (ODT keeps it there).
                fun eff(l: Look, p: Para) = l.copy(before = p.before ?: l.before, after = p.after ?: l.after, line = p.line ?: l.line)
                val la = eff(a.looks.of(pa), pa); val lb = eff(b.looks.of(pb), pb)
                fun Look.n() = copy(align = -1, before = Math.round(before * 10) / 10f, after = Math.round(after * 10) / 10f, line = Math.round(line * 100) / 100f, sizePt = Math.round(sizePt * 2) / 2f)
                assertEquals("$name look of '${pa.text.take(20)}'", la.n(), lb.n())
                assertEquals("$name runs of '${pa.text.take(20)}'", pa.runs, pb.runs)
                assertEquals("$name page break", pa.pageBreak, pb.pageBreak)
            }
            fun PageSetup.n() = listOf(wPt, hPt, left, right, top, bottom).map { Math.round(it) }
            assertEquals("$name page", a.looks.page.n(), b.looks.page.n())
            assertEquals("$name table", 1, b.paras.count { it.table != null }); assertEquals("$name picture", 1, b.paras.count { it.image != null })
        }
    }

    @Test fun markdownIsParsed() {
        val m = doc("notes.md")
        assertEquals(PStyle.H1, m.paras[0].style)
        assertTrue(m.paras.any { p -> p.runs.any { it.b && it.text == "bold" } && p.runs.any { it.i && it.text == "italic" } })
        assertEquals(listOf(listOf("a", "b"), listOf("1", "2")), m.paras.first { it.table != null }.table!!.cells)
        assertTrue(m.paras.none { it.text.contains("**") })
        // round trip keeps the structure
        val again = Docx.readText(Docx.toMarkdown(m).byteInputStream(), true)
        assertEquals(m.paras.map { it.style to it.text }, again.paras.map { it.style to it.text })
    }

    @Test fun presentationsOpenWithEverySlide() {
        for (name in listOf("launch.pptx", "lo-launch.pptx", "launch.odp")) {
            val d = deck(name)
            assertEquals("$name slides", 5, d.slides.size)
            assertEquals("$name 16:9", 16f / 9f, d.wPt / d.hPt, 0.02f)
            assertTrue("$name title", deckText(d, 0).startsWith("Product launch"))
            assertTrue("$name chart", d.slides[3].shapes.any { it.chart != null })
            assertTrue("$name table", d.slides[3].shapes.any { it.table?.getOrNull(1)?.getOrNull(0) == "North" })
            assertTrue("$name picture", d.slides[2].shapes.any { it.image != null })
            assertTrue("$name second level", d.slides[1].shapes.flatMap { it.lines }.any { it.level == 1 && it.text.startsWith("Details") })
            val title = d.slides[0].shapes.first { s -> s.lines.any { it.text == "Product launch" } }
            assertTrue("$name title is large (${title.lines[0].sizePt})", title.lines[0].sizePt >= 36f)
        }
        val ppt = Legacy.readPpt(file("launch.ppt").readBytes())
        assertEquals(5, ppt.size); assertEquals("Product launch", ppt[0].title); assertEquals("Agenda", ppt[1].title)
        assertTrue(ppt[1].body.contains("What changed"))
    }

    @Test fun formatComesFromContentNotName() {
        val tmp = java.io.File(ctx.cacheDir, "sniff").apply { mkdirs() }
        for (f in corpus()) {
            val real = Formats.ext(f.name).let { if (it == "md" || it == "txt" || it == "csv") return@let null else mapOf("fodt" to "odt", "fodp" to "odp", "fods" to "ods")[it] ?: it } ?: continue
            for (alias in listOf("attachment", "download.bin", "wrong.txt")) {
                val c = java.io.File(tmp, alias); f.copyTo(c, overwrite = true)
                assertEquals("${f.name} as $alias", real, Formats.detect(ctx, Uri.fromFile(c), alias))
            }
        }
        // a .doc that is really RTF (very common) opens as RTF, as a copy so Save never overwrites it with a different format
        val fake = java.io.File(tmp, "letter.doc"); file("report.rtf").copyTo(fake, overwrite = true)
        assertEquals("rtf", Formats.detect(ctx, Uri.fromFile(fake), fake.name))
        assertTrue(Formats.opensAsCopy("letter.doc", "rtf"))
        assertEquals("Quarterly report", Formats.readDoc(ctx, Uri.fromFile(fake), fake.name).paras.first().text)
        assertTrue(!Formats.opensAsCopy("report.docx", "docx")); assertTrue(Formats.opensAsCopy("macro.docm", "docx"))
    }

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
