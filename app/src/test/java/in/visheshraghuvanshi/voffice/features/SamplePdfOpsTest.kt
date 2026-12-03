package `in`.visheshraghuvanshi.voffice.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import documents.core.pdfPageCount
import documents.core.pdfText
import `in`.visheshraghuvanshi.voffice.core.PageEdit
import `in`.visheshraghuvanshi.voffice.core.PdfOps
import `in`.visheshraghuvanshi.voffice.core.Pt
import `in`.visheshraghuvanshi.voffice.core.RustPdf
import `in`.visheshraghuvanshi.voffice.core.Stamp
import `in`.visheshraghuvanshi.voffice.core.Stroke
import `in`.visheshraghuvanshi.voffice.office.Docx
import `in`.visheshraghuvanshi.voffice.office.Formats
import `in`.visheshraghuvanshi.voffice.office.Odf
import `in`.visheshraghuvanshi.voffice.office.Pptx
import `in`.visheshraghuvanshi.voffice.office.draw
import `in`.visheshraghuvanshi.voffice.office.layoutPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Every PDF tool on real-world files from a samples folder (-Psamples=<dir>): the PDFs in it (a one-page Google Docs résumé in
 * the user's set) and Convert to PDF for every document and presentation. Skipped without -Psamples.
 * Outputs go to app/build/outputs/pdf-samples/ for check_pdfs.py and pdftotext / pdftoppm checks outside the JVM.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SamplePdfOpsTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val dir = System.getProperty("samples.dir")?.let(::File)
    private val outDir = File(System.getProperty("user.dir"), "build/outputs/pdf-samples").apply { mkdirs() }
    private val pw = "s3cret"
    private fun out(name: String) = File(outDir, "$name.pdf").also { it.delete() }
    private fun pages(f: File) = pdfPageCount(f.path).toInt()
    private fun text(f: File, password: String = "") = pdfText(f.path, password)
    private fun words(t: String) = Regex("""\p{L}{4,}""").findAll(t).map { it.value.lowercase() }.toSet()
    private fun pdfs() = dir?.listFiles { f -> f.extension.equals("pdf", true) }?.sortedBy { it.name }.orEmpty()

    @Test fun everyToolOnSamplePdfs() {
        assumeTrue("run with -Psamples=<dir>", dir != null && pdfs().isNotEmpty())
        for (f in pdfs()) {
            val u = Uri.fromFile(f); val b = f.nameWithoutExtension; val n = pages(f)
            val t = text(f); val w = words(t)
            assertTrue("$b has text", w.size > 10)
            fun same(o: File, what: String, pagesWanted: Int = n) {
                assertEquals("$what: pages", pagesWanted, pages(o))
                val lost = w - words(text(o))
                assertTrue("$what lost words: ${lost.take(10)}", lost.isEmpty())
            }
            // Merge (the file twice), split / extract / delete, rotate, organize
            same(PdfOps.merge(ctx, listOf(u, u), out("$b-merge")), "merge", 2 * n)
            same(PdfOps.subset(ctx, u, (0 until n).toList(), out("$b-extract")), "extract")
            same(PdfOps.rotateAll(ctx, u, 90, out("$b-rotate90")), "rotate 90")
            same(PdfOps.rotateAll(ctx, u, 270, out("$b-rotate270")), "rotate 270")
            same(PdfOps.organize(ctx, u, (0 until n).map { PageEdit(it, 180) } + PageEdit(-1), out("$b-organize")), "organize", n + 1)
            if (n > 1) assertEquals(n - 1, pages(PdfOps.subset(ctx, u, (1 until n).toList(), out("$b-delete-first"))))
            // Compress (every level, with and without flattening forms)
            for (level in 0..2) {
                // (Flatten re-renders pages with Android's PdfRenderer, which the JVM lacks; it is covered on device only.)
                val o = PdfOps.compress(ctx, u, level, false, out("$b-compress$level"))
                same(o, "compress $level")
                assertTrue("compress $level not bigger than 1.05x: ${o.length()} vs ${f.length()}", o.length() <= f.length() * 105 / 100)
            }
            // Password: protect, the locked file refuses tools, unlock gives the text back
            val locked = PdfOps.protect(ctx, u, pw, out("$b-protected"))
            assertTrue(String(locked.readBytes(), Charsets.ISO_8859_1).contains("/Encrypt"))
            assertTrue(runCatching { PdfOps.text(ctx, Uri.fromFile(locked), null) }.exceptionOrNull()?.message.orEmpty().contains("password", true))
            assertEquals(t, PdfOps.text(ctx, Uri.fromFile(locked), pw))
            same(PdfOps.unlock(ctx, Uri.fromFile(locked), pw, out("$b-unlocked")), "unlock")
            // Stamps: watermark and page numbers add their text on every page
            val wm = PdfOps.watermark(ctx, u, "DRAFT COPY", out("$b-watermark")); same(wm, "watermark")
            assertEquals((0 until n).toList(), RustPdf.search(wm.path, "draft copy").filterValues { it.isNotEmpty() }.keys.sorted())
            val num = PdfOps.pageNumbers(ctx, u, out("$b-numbers")); same(num, "page numbers")
            for (p in 1..n) assertTrue("number $p", RustPdf.search(num.path, "$p / $n")[p - 1].orEmpty().isNotEmpty())
            // Text extraction, search
            assertEquals(t, PdfOps.text(ctx, u, null))
            val probe = w.first { it.length >= 6 }
            assertTrue("search finds \"$probe\"", RustPdf.search(f.path, probe).values.any { it.isNotEmpty() })
            // Annotate (ink + highlighter + a signature stamp) keeps the text; redact removes it from the redacted page only
            val sig = Bitmap.createBitmap(200, 80, Bitmap.Config.ARGB_8888).also { Canvas(it).drawLine(10f, 60f, 190f, 20f, Paint().apply { color = Color.BLUE; strokeWidth = 6f }) }
            val ann = PdfOps.annotate(ctx, u, mapOf(0 to listOf(Stroke(listOf(Pt(0.1f, 0.1f), Pt(0.9f, 0.2f)), Color.RED, 3f), Stroke(listOf(Pt(0.1f, 0.3f), Pt(0.6f, 0.3f)), Color.YELLOW, 14f, 0.4f))),
                out("$b-annotate"), stamps = mapOf(0 to listOf(Stamp(sig, 0.7f, 0.9f, 0.3f))))
            same(ann, "annotate")
            val box = Bitmap.createBitmap(612, 792, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
            Canvas(box).drawRect(0f, 0f, 612f, 200f, Paint().apply { color = Color.BLACK })
            val red = PdfOps.redact(ctx, u, mapOf(0 to box), out("$b-redact"))
            assertEquals(n, pages(red))
            assertFalse("redacted page has no text layer left", text(red).split('\u000c').first().let { words(it).containsAll(words(t.split('\u000c').first())) })
            // Forms (none in these files): reading them is safe and empty-handed
            PdfOps.formFields(ctx, u)
        }
    }

    /**
     * Convert to PDF lays every page out with the same code the Tools screen uses (Docx.layoutPages / Pptx.draw). Android's
     * PdfDocument, which only records those canvases into the file, is native and missing on the JVM, so here the pages are
     * drawn onto bitmaps (kept as PNGs in pdf-samples/) and must hold ink.
     */
    @Test fun convertEverySampleDocumentAndDeckToPdf() {
        val files = dir?.listFiles()?.filter { it.extension.lowercase() in setOf("docx", "doc", "odt", "rtf", "txt", "md", "pptx", "odp") }?.sortedBy { it.name }.orEmpty()
        assumeTrue("run with -Psamples=<dir>", files.isNotEmpty())
        for (f in files) {
            val format = Formats.detect(f.name) { f.inputStream() }
            val pages = ArrayList<Bitmap>()
            fun page(wPt: Float, hPt: Float) = Bitmap.createBitmap((wPt * 1.5f).toInt(), (hPt * 1.5f).toInt(), Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); pages += it }
            when (format) {
                "pptx", "odp" -> {
                    val deck = f.inputStream().use { if (format == "odp") Odf.readOdp(it) else Pptx.read(it) }
                    for (sl in deck.slides) Pptx.draw(Canvas(page(deck.wPt, deck.hPt)).also { it.scale(1.5f, 1.5f) }, sl, deck.wPt, deck.hPt, deck.wPt)
                }
                else -> {
                    val m = f.inputStream().use { Formats.readDoc(it, format) }
                    Docx.layoutPages(m, begin = { _ -> Canvas(page(m.looks.page.wPt, m.looks.page.hPt)).also { it.scale(1.5f, 1.5f) } }, end = {})
                }
            }
            assertTrue("${f.name}: pages", pages.isNotEmpty())
            pages.forEachIndexed { i, b ->
                File(outDir, "convert-${f.name.replace('.', '-')}-${i + 1}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
                assertTrue("${f.name} page ${i + 1} is not blank", px.count { it != Color.WHITE } > 300)
            }
        }
    }
}
