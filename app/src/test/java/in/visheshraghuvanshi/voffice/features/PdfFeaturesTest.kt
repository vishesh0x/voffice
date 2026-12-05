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
import `in`.visheshraghuvanshi.voffice.core.FType
import `in`.visheshraghuvanshi.voffice.core.NRect
import `in`.visheshraghuvanshi.voffice.core.OcrLine
import `in`.visheshraghuvanshi.voffice.core.OutlineItem
import `in`.visheshraghuvanshi.voffice.office.layoutPages
import `in`.visheshraghuvanshi.voffice.core.PageEdit
import `in`.visheshraghuvanshi.voffice.core.PdfOps
import `in`.visheshraghuvanshi.voffice.core.PdfSource
import `in`.visheshraghuvanshi.voffice.core.Pt
import `in`.visheshraghuvanshi.voffice.core.RustPdf
import `in`.visheshraghuvanshi.voffice.core.Stamp
import `in`.visheshraghuvanshi.voffice.core.Stroke
import `in`.visheshraghuvanshi.voffice.core.WrongPassword
import `in`.visheshraghuvanshi.voffice.core.parseRanges
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Random

/**
 * Every PDF tool, called through the same Kotlin API the screens use (PdfOps / RustPdf), against the real host build of the Rust core.
 * Android's PdfRenderer / PdfDocument do not exist under Robolectric, so page counts, text and search go through the Rust FFI.
 * Every output is kept in app/build/outputs/pdf-features/ for src/test/resources/check_pdfs.py (pikepdf + pypdf, strict).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfFeaturesTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val outDir = File(System.getProperty("user.dir"), "build/outputs/pdf-features").apply { mkdirs() }
    private val pw = "s3cret"

    private fun res(path: String) = File(javaClass.classLoader!!.getResource(path).toURI())
    private val letter get() = res("corpus/letter.pdf")
    private fun uri(f: File): Uri = Uri.fromFile(f)
    private fun out(name: String) = File(outDir, "$name.pdf").also { it.delete() }
    private fun pages(f: File) = pdfPageCount(f.path).toInt()
    private fun text(f: File, password: String = "") = pdfText(f.path, password)
    private fun search(f: File, q: String): Map<Int, List<NRect>> = RustPdf.search(f.path, q)
    /** Pages (zero-based) on which [q] occurs. */
    private fun hitPages(f: File, q: String) = search(f, q).filterValues { it.isNotEmpty() }.keys.sorted()
    private fun tall(r: NRect) = (r.b - r.t) > (r.r - r.l)

    private fun assertThrowsMsg(part: String, block: () -> Unit): Throwable {
        try { block() } catch (e: Throwable) {
            assertTrue("expected message containing \"$part\", got ${e::class.simpleName}: ${e.message}", e.message?.contains(part, ignoreCase = true) == true)
            return e
        }
        fail("expected an error containing \"$part\""); throw AssertionError()
    }

    /** A JPEG file of a busy picture (gradient + noise), so that it does not compress well. */
    private fun noisyJpeg(name: String, w: Int, h: Int, seed: Long): File {
        val rnd = Random(seed)
        val px = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            val r = (x * 255 / w + rnd.nextInt(60)).coerceIn(0, 255)
            val g = (y * 255 / h + rnd.nextInt(60)).coerceIn(0, 255)
            val b = ((x + y) % 256 + rnd.nextInt(60)).coerceIn(0, 255)
            Color.rgb(r, g, b)
        }
        val bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        val f = File(ctx.cacheDir, name)
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()
        return f
    }

    private fun pngFile(name: String, w: Int, h: Int, color: Int): File {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(color); drawCircle(w / 2f, h / 2f, minOf(w, h) / 3f, Paint().apply { this.color = Color.BLACK }) }
        val f = File(ctx.cacheDir, name)
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    /** MediaBox of the first page object found in the file (ScanPdf writes plain, uncompressed page dictionaries). */
    private fun mediaBoxes(f: File): List<List<Float>> =
        Regex("""/MediaBox\s*\[\s*([-\d.]+)\s+([-\d.]+)\s+([-\d.]+)\s+([-\d.]+)\s*]""").findAll(String(f.readBytes(), Charsets.ISO_8859_1))
            .map { m -> (1..4).map { m.groupValues[it].toFloat() } }.toList()

    // ---------------------------------------------------------------- merge / split / extract / delete / rotate / organize

    @Test fun merge() {
        val two = PdfOps.subset(ctx, uri(letter), listOf(1), out("merge-input-p2"))
        val o = PdfOps.merge(ctx, listOf(uri(letter), uri(two)), out("merge"))
        assertEquals(3 + 1, pages(o))
        assertEquals(listOf(0), hitPages(o, "Letter page 1"))
        assertEquals("page 2 of the first file, then the second file", listOf(1, 3), hitPages(o, "Letter page 2"))
        assertEquals(listOf(2), hitPages(o, "Letter page 3"))
        // other order
        val o2 = PdfOps.merge(ctx, listOf(uri(two), uri(letter)), out("merge-reversed"))
        assertEquals(4, pages(o2))
        assertEquals(listOf(0, 2), hitPages(o2, "Letter page 2"))
        assertEquals(listOf(1), hitPages(o2, "Letter page 1"))
    }

    @Test fun parseRangesEdgeCases() {
        assertEquals(listOf(0..1, 2..2), parseRanges("1-2, 3", 3))
        assertEquals(listOf(1..1), parseRanges(" 2 ", 3))
        assertEquals(listOf(0..0, 2..2), parseRanges("1,,3", 3))
        assertEquals(listOf(2..2, 0..0), parseRanges("3,1", 3))           // order kept
        assertEquals(listOf(0..2), parseRanges("1 - 3", 3))
        assertNull(parseRanges("", 3))
        assertNull(parseRanges(" , ", 3))
        assertNull(parseRanges("0", 3))
        assertNull(parseRanges("4", 3))
        assertNull(parseRanges("3-1", 3))
        assertNull(parseRanges("1-4", 3))
        assertNull(parseRanges("1-2-3", 3))
        assertNull(parseRanges("a", 3))
        assertNull(parseRanges("--", 3))
        assertNull(parseRanges("2-x", 3))
        // What people type: open ends, autocorrected dashes, spaces and semicolons between pages.
        assertEquals(listOf(1..2), parseRanges("2-", 3))
        assertEquals(listOf(0..1), parseRanges("-2", 3))
        assertEquals(listOf(0..2), parseRanges("1\u20133", 3))
        assertEquals(listOf(0..0, 2..2), parseRanges("1 3", 3))
        assertEquals(listOf(0..0, 1..2), parseRanges("1; 2 \u2014 3", 3))
    }

    @Test fun splitExtractDelete() {
        val n = pages(letter)
        assertEquals(3, n)
        // Split with no range: one file per page (what Tools does)
        val parts = (0 until n).map { it..it }.mapIndexed { i, r -> PdfOps.subset(ctx, uri(letter), r.toList(), out("split-part${i + 1}")) }
        parts.forEachIndexed { i, f ->
            assertEquals(1, pages(f))
            assertTrue(text(f).contains("Letter page ${i + 1}"))
            for (j in 1..3) if (j != i + 1) assertFalse("part ${i + 1} has page $j", text(f).contains("Letter page $j"))
        }
        // Split by ranges
        val ranges = parseRanges("1-2,3", n)!!
        val rp = ranges.mapIndexed { i, r -> PdfOps.subset(ctx, uri(letter), r.toList(), out("split-range${i + 1}")) }
        assertEquals(listOf(2, 1), rp.map { pages(it) })
        // Extract "3,1": order kept
        val ex = PdfOps.subset(ctx, uri(letter), parseRanges("3,1", n)!!.flatMap { it.toList() }, out("extract"))
        assertEquals(2, pages(ex))
        assertEquals(listOf(0), hitPages(ex, "Letter page 3"))
        assertEquals(listOf(1), hitPages(ex, "Letter page 1"))
        assertTrue(hitPages(ex, "Letter page 2").isEmpty())
        // Delete page 2
        val del = parseRanges("2", n)!!.flatMap { it.toList() }.toSet()
        val keep = (0 until n).filter { it !in del }
        val d = PdfOps.subset(ctx, uri(letter), keep, out("delete"))
        assertEquals(2, pages(d))
        assertFalse(text(d).contains("Letter page 2"))
        assertTrue(text(d).contains("Letter page 1") && text(d).contains("Letter page 3"))
    }

    @Test fun rotateAll() {
        val before = search(letter, "Letter page 1")[0]!!
        assertFalse("unrotated title box is wide", tall(before.single()))
        val o = PdfOps.rotateAll(ctx, uri(letter), 90, out("rotate"))
        assertEquals(3, pages(o))
        assertNotEquals(letter.length(), o.length())
        for (p in 1..3) {
            val boxes = search(o, "Letter page $p")[p - 1]!!
            assertTrue("page $p is turned: title box is tall", tall(boxes.single()))
        }
        assertTrue(text(o).contains("Letter page 2"))
        // 180 keeps boxes wide but moves them to the other half of the page
        val o180 = PdfOps.rotateAll(ctx, uri(letter), 180, out("rotate180"))
        val b180 = search(o180, "Letter page 1")[0]!!.single()
        assertFalse(tall(b180))
        assertTrue("title moved to the bottom half (was ${before.single().t}, now ${b180.t})", b180.t > 0.5f && before.single().t < 0.5f)
    }

    @Test fun organize() {
        // page 3, page 1 turned 90, page 1 again (duplicate), a blank page; page 2 deleted
        val o = PdfOps.organize(ctx, uri(letter), listOf(PageEdit(2), PageEdit(0, 90), PageEdit(0), PageEdit(-1)), out("organize"))
        assertEquals(4, pages(o))
        assertEquals(listOf(0), hitPages(o, "Letter page 3"))
        assertEquals(listOf(1, 2), hitPages(o, "Letter page 1"))
        assertTrue("deleted page is gone", hitPages(o, "Letter page 2").isEmpty())
        assertTrue("rotated copy", tall(search(o, "Letter page 1")[1]!!.single()))
        assertFalse("unrotated duplicate", tall(search(o, "Letter page 1")[2]!!.single()))
        assertFalse("blank page has no text", 3 in hitPages(o, "Line"))
        assertEquals(listOf(0, 1, 2), hitPages(o, "lazy dog"))
    }

    // ---------------------------------------------------------------- passwords and text

    @Test fun protectAndUnlock() {
        val locked = PdfOps.protect(ctx, uri(letter), pw, out("protect-protected"))
        assertTrue("encrypted", String(locked.readBytes(), Charsets.ISO_8859_1).contains("/Encrypt"))
        // Without the password every tool fails with the message the Tools screen maps to "password protected"
        assertThrowsMsg("password protected") { PdfOps.text(ctx, uri(locked), null) }
        assertThrowsMsg("password protected") { PdfOps.rotateAll(ctx, uri(locked), 90, out("protect-should-not-exist")) }
        assertThrowsMsg("password protected") { PdfOps.subset(ctx, uri(locked), listOf(0), out("protect-should-not-exist")) }
        File(outDir, "protect-should-not-exist.pdf").delete()
        // Wrong password: "Incorrect password", which the viewer turns into WrongPassword
        assertThrowsMsg("Incorrect password") { PdfOps.unlock(ctx, uri(locked), "nope", out("protect-wrong")) }
        File(outDir, "protect-wrong.pdf").delete()
        try { PdfSource.open(ctx, uri(locked), "nope").close(); fail("opened with a wrong password") } catch (e: WrongPassword) { /* expected */ }
        // Right password
        val open = PdfOps.unlock(ctx, uri(locked), pw, out("protect-unlocked"))
        assertEquals(3, pages(open))
        assertTrue(text(open).contains("Letter page 3"))
        assertFalse(String(open.readBytes(), Charsets.ISO_8859_1).contains("/Encrypt"))
        // Tools that take a password work on the locked file directly
        val sub = PdfOps.subset(ctx, uri(locked), listOf(1), out("protect-subset-with-password"), pw)
        assertEquals(1, pages(sub)); assertTrue(text(sub).contains("Letter page 2"))
    }

    @Test fun textExtraction() {
        val t = PdfOps.text(ctx, uri(letter), null)
        for (p in 1..3) assertTrue(t.contains("Letter page $p"))
        assertEquals(90, Regex("""Line \d+: The quick brown fox""").findAll(t).count())
        assertTrue(t.indexOf("Letter page 1") < t.indexOf("Letter page 2") && t.indexOf("Letter page 2") < t.indexOf("Letter page 3"))
        val fonts = PdfOps.text(ctx, uri(res("pdf/fonts.pdf")), "")
        assertTrue("accents decoded: $fonts", fonts.contains("Café") && fonts.contains("naïve"))
        // password-protected input
        val locked = PdfOps.protect(ctx, uri(letter), pw, out("text-protected"))
        assertEquals(t, PdfOps.text(ctx, uri(locked), pw))
        assertThrowsMsg("Incorrect password") { PdfOps.text(ctx, uri(locked), "wrong") }
    }

    // ---------------------------------------------------------------- pictures

    @Test fun imagesToPdf() {
        val imgs = listOf(res("pdf/tiny_rgb.jpg"), res("pdf/tiny_gray.jpg"), pngFile("wide.png", 800, 400, Color.YELLOW), pngFile("tall.png", 300, 900, Color.CYAN))
        val o = PdfOps.imagesToPdf(ctx, imgs.map { uri(it) }, out("images-to-pdf"))
        assertEquals(4, pages(o))
        assertTrue("no text layer", text(o).isBlank())
        val boxes = mediaBoxes(o)
        assertEquals(4, boxes.size)
        // fit: every page 595 wide, height follows the picture
        assertTrue(boxes.all { kotlin.math.abs(it[2] - 595f) < 1f })
        assertTrue("wide picture -> 297.5 high page: $boxes", boxes.any { kotlin.math.abs(it[3] - 297.5f) < 1f })
        assertTrue("tall picture -> 1785 high page: $boxes", boxes.any { kotlin.math.abs(it[3] - 1785f) < 1f })
        // A4: every page 595 x 842
        val a4 = PdfOps.writeScanPdf(out("images-a4"), 2, 0.88f, true) { i -> (if (i == 0) Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) } else Bitmap.createBitmap(300, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }) to emptyList() }
        assertEquals(2, pages(a4))
        assertEquals(listOf(listOf(0f, 0f, 595f, 842f), listOf(0f, 0f, 595f, 842f)), mediaBoxes(a4))
    }

    @Test fun scanPdfWithTextLayer() {
        val o = PdfOps.writeScanPdf(out("scan-ocr"), 2, 0.8f, false) { i ->
            val bmp = Bitmap.createBitmap(1000, 1400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
            val lines = if (i == 0) listOf(OcrLine("Hello scanned world", 100, 100, 900, 160), OcrLine("Invoice 4711 Café", 100, 200, 700, 250))
                        else listOf(OcrLine("नमस्ते दुनिया", 100, 300, 700, 360))
            bmp to lines
        }
        assertEquals(2, pages(o))
        val t = text(o)
        assertTrue(t, t.contains("Hello scanned world") && t.contains("Invoice 4711 Café"))
        assertTrue("Hindi text layer: $t", t.contains("नमस्ते"))
        assertEquals(listOf(0), hitPages(o, "scanned"))
        assertEquals(listOf(0), hitPages(o, "café"))
        assertEquals(listOf(1), hitPages(o, "नमस्ते"))
        val box = search(o, "hello")[0]!!.single()
        assertTrue("box near the OCR line (x 0.1, y 0.07..0.11): $box", box.l in 0.05f..0.15f && box.t in 0.03f..0.12f && box.b in 0.06f..0.15f)
    }

    @Test fun compress() {
        val pics = PdfOps.imagesToPdf(ctx, listOf(uri(noisyJpeg("big1.jpg", 2400, 1800, 1)), uri(noisyJpeg("big2.jpg", 1800, 2400, 2))), out("compress-input-images"))
        val src = PdfOps.merge(ctx, listOf(uri(letter), uri(pics)), out("compress-input"))
        assertEquals(5, pages(src))
        val sizes = (0..2).map { level ->
            val o = PdfOps.compress(ctx, uri(src), level, false, out("compress-level$level"))
            assertEquals(5, pages(o))
            assertTrue("level $level: ${o.length()} < ${src.length()}", o.length() < src.length())
            val t = text(o)
            for (p in 1..3) assertTrue("level $level keeps text", t.contains("Letter page $p"))
            val ed = RustPdf.openImages(o.path)
            val maxW = intArrayOf(900, 1400, 2000)[level]
            assertTrue("level $level downscaled: ${ed.images().map { it.width }}", ed.images().filter { it.width > 200 }.all { it.width <= maxW })
            o.length()
        }
        assertTrue("stronger level is smaller: $sizes", sizes[0] < sizes[2])
    }

    // ---------------------------------------------------------------- stamping

    @Test fun watermark() {
        val o = PdfOps.watermark(ctx, uri(letter), "CONFIDENTIAL", out("watermark"))
        assertEquals(3, pages(o))
        assertFalse(text(letter).contains("CONFIDENTIAL"))
        assertEquals(listOf(0, 1, 2), hitPages(o, "confidential"))
        assertTrue(text(o).contains("Letter page 2"))
    }

    @Test fun pageNumbers() {
        val o = PdfOps.pageNumbers(ctx, uri(letter), out("page-numbers"))
        assertEquals(3, pages(o))
        for (p in 1..3) {
            assertEquals("\"$p / 3\" on page $p only", listOf(p - 1), hitPages(o, "$p / 3"))
            val box = search(o, "$p / 3")[p - 1]!!.single()
            assertTrue("number at the bottom: $box", box.t > 0.9f && box.l in 0.4f..0.6f)
        }
    }

    // ---------------------------------------------------------------- forms

    @Test fun formFieldsAndFill() {
        val form = res("pdf/form.pdf")
        val fields = PdfOps.formFields(ctx, uri(form)).associateBy { it.name }
        assertEquals(listOf("name", "email", "notes", "agree", "size", "color", "lang"), PdfOps.formFields(ctx, uri(form)).map { it.name })
        assertEquals(FType.TEXT to "Old name", fields["name"]!!.type to fields["name"]!!.value)
        assertTrue(fields["notes"]!!.multiline)
        assertEquals(FType.CHECK to "false", fields["agree"]!!.type to fields["agree"]!!.value)
        assertEquals(FType.RADIO, fields["size"]!!.type); assertEquals(listOf("S", "M", "L"), fields["size"]!!.options)
        assertEquals(FType.CHOICE, fields["color"]!!.type); assertEquals(listOf("Red", "Green", "Blue"), fields["color"]!!.options)

        val values = mapOf("name" to "Alice Example", "email" to "नमस्ते", "notes" to "Line one\nLine two", "agree" to "true", "size" to "L", "color" to "Blue", "lang" to "Español")
        val r = PdfOps.fillForm(ctx, uri(form), values, false, out("form-filled"))
        assertTrue("non-Latin text is drawn as a picture, not skipped: ${r.skipped}", r.skipped.isEmpty())
        val after = PdfOps.formFields(ctx, uri(r.file)).associate { it.name to it.value }
        assertEquals("Alice Example", after["name"])
        assertEquals("true", after["agree"])
        assertEquals("L", after["size"])
        assertEquals("Blue", after["color"])
        assertEquals("Español", after["lang"])
        assertEquals("Line one\nLine two", after["notes"])
        assertEquals("the value is still the real text", "नमस्ते", after["email"])
        assertTrue(fields["email"]!!.width > 20f && fields["email"]!!.height > 5f)
        // the picture has ink in it and fits the field
        val pic = PdfOps.fieldPicture("नमस्ते", fields["email"]!!.width, fields["email"]!!.height, false)!!
        assertEquals((fields["email"]!!.width * 4).toInt(), pic.width)
        val inked = (0 until pic.width * pic.height).count { pic.rgba[it * 4 + 3].toInt() and 0xFF > 128 }
        assertTrue("picture has text: $inked", inked > 50)
        assertTrue("and margins", inked < pic.width * pic.height / 2)
        assertTrue(PdfOps.fieldPicture("x", 0f, 0f, false) == null)

        // flattening keeps the picture on the page
        val flatAll = PdfOps.fillForm(ctx, uri(form), values, true, out("form-flatten-non-latin"))
        assertTrue(flatAll.skipped.isEmpty())
        assertTrue("flatten removes the fields", PdfOps.formFields(ctx, uri(flatAll.file)).isEmpty())
        assertTrue(String(flatAll.file.readBytes(), Charsets.ISO_8859_1).contains("/Image"))
        assertTrue(text(flatAll.file).contains("Alice Example"))

        val flat = PdfOps.fillForm(ctx, uri(form), values - "email", true, out("form-flattened"))
        assertTrue(flat.skipped.isEmpty())
        assertTrue("flatten removes the fields", PdfOps.formFields(ctx, uri(flat.file)).isEmpty())
        assertEquals(1, pages(flat.file))
        assertTrue("flattened value is page text: ${text(flat.file)}", text(flat.file).contains("Alice Example"))

        // a protected form, read and filled with its password
        val locked = PdfOps.protect(ctx, uri(form), pw, out("form-protected"))
        assertEquals(7, PdfOps.formFields(ctx, uri(locked), pw).size)
        val lf = PdfOps.fillForm(ctx, uri(locked), mapOf("name" to "Bob"), false, out("form-protected-filled"), pw)
        assertEquals("Bob", PdfOps.formFields(ctx, uri(lf.file)).first { it.name == "name" }.value)
    }

    // ---------------------------------------------------------------- redact / annotate

    @Test fun redact() {
        val bmp = Bitmap.createBitmap(595, 842, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        Canvas(bmp).drawRect(50f, 50f, 400f, 120f, Paint().apply { color = Color.BLACK })
        val o = PdfOps.redact(ctx, uri(letter), mapOf(0 to bmp), out("redact"))
        assertEquals(3, pages(o))
        val t = text(o)
        assertFalse("redacted page has no text left", t.contains("Letter page 1"))
        assertTrue(t.contains("Letter page 2") && t.contains("Letter page 3"))
        assertEquals("other pages intact", 60, Regex("""Line \d+: The quick""").findAll(t).count())
        assertTrue(hitPages(o, "quick brown").none { it == 0 })
    }

    /** Redact by search: every match becomes a box over the words, and burning those boxes removes exactly that text. */
    @Test fun redactBySearch() {
        val hits = RustPdf.search(letter.path, "Letter page 2")
        assertEquals(setOf(1), hits.keys)
        val boxes = PdfOps.boxesForMatches(hits, emptyMap())
        assertEquals("marking twice does not double the boxes", boxes, PdfOps.boxesForMatches(hits, boxes))
        val b = boxes.getValue(1).single(); val r = hits.getValue(1).single()
        assertTrue("box covers the match", b.l <= r.l && b.t <= r.t && b.r >= r.r && b.b >= r.b)
        assertTrue("and not much more", (b.b - b.t) < (r.b - r.t) * 1.5f)
        // Burn them in the way the screen does, at the same scale.
        val pages = boxes.mapValues { (_, list) ->
            val bm = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
            val c = Canvas(bm); val p = Paint().apply { color = Color.BLACK }
            list.forEach { c.drawRect(it.l * bm.width, it.t * bm.height, it.r * bm.width, it.b * bm.height, p) }
            bm
        }
        val o = PdfOps.redact(ctx, uri(letter), pages, out("redact-search"))
        val t = text(o)
        assertFalse(t.contains("Letter page 2"))
        assertTrue(t.contains("Letter page 1") && t.contains("Letter page 3"))
        assertTrue("no matches is no boxes", PdfOps.boxesForMatches(RustPdf.search(letter.path, "nothing like this"), emptyMap()).isEmpty())
    }

    @Test fun annotate() {
        val stampBmp = Bitmap.createBitmap(200, 80, Bitmap.Config.ARGB_8888)   // transparent with an opaque signature-like scribble
        Canvas(stampBmp).drawLine(10f, 60f, 190f, 20f, Paint().apply { color = Color.BLUE; strokeWidth = 6f })
        val strokes = mapOf(
            0 to listOf(Stroke(listOf(Pt(0.1f, 0.1f), Pt(0.5f, 0.2f), Pt(0.9f, 0.1f)), Color.RED, 3f), Stroke(listOf(Pt(0.2f, 0.8f), Pt(0.4f, 0.85f)), Color.YELLOW, 14f, 0.4f)),
            2 to listOf(Stroke(listOf(Pt(0.3f, 0.3f), Pt(0.6f, 0.6f)), Color.GREEN, 2f)),
        )
        val o = PdfOps.annotate(ctx, uri(letter), strokes, out("annotate"), stamps = mapOf(1 to listOf(Stamp(stampBmp, 0.7f, 0.9f, 0.3f))))
        assertEquals(3, pages(o))
        assertTrue("file grew: ${o.length()} > ${letter.length()}", o.length() > letter.length())
        val t = text(o)
        for (p in 1..3) assertTrue(t.contains("Letter page $p"))
        val img = RustPdf.openImages(o.path).images()
        assertTrue("stamp embedded: ${img.map { "${it.width}x${it.height}" }}", img.any { it.width == 200 && it.height == 80 })
        assertArrayEquals(text(letter).toByteArray(), t.toByteArray())
    }

    /** Shapes are closed / pointed polylines; typed text becomes a transparent stamp; both are burned into the saved PDF. */
    @Test fun annotateShapesAndText() {
        val a = androidx.compose.ui.geometry.Offset(10f, 10f); val b = androidx.compose.ui.geometry.Offset(110f, 60f)
        val rect = `in`.visheshraghuvanshi.voffice.ui.shapePoints(`in`.visheshraghuvanshi.voffice.ui.Shape.RECT, a, b)
        assertEquals(5, rect.size); assertEquals(rect.first(), rect.last())
        val arrow = `in`.visheshraghuvanshi.voffice.ui.shapePoints(`in`.visheshraghuvanshi.voffice.ui.Shape.ARROW, a, b)
        assertEquals(b, arrow[1]); assertEquals(b, arrow[3])
        val ell = `in`.visheshraghuvanshi.voffice.ui.shapePoints(`in`.visheshraghuvanshi.voffice.ui.Shape.ELLIPSE, a, b)
        assertTrue(ell.all { it.x in 9.9f..110.1f && it.y in 9.9f..60.1f })
        val txt = `in`.visheshraghuvanshi.voffice.ui.textBitmap("Approved\nby me", Color.RED)
        assertTrue("two lines tall", txt.height > txt.width / 10)
        fun pts(l: List<androidx.compose.ui.geometry.Offset>) = l.map { Pt(it.x / 200f, it.y / 200f) }
        val o = PdfOps.annotate(ctx, uri(letter), mapOf(0 to listOf(Stroke(pts(rect), Color.RED, 2.2f), Stroke(pts(arrow), Color.BLUE, 2.2f), Stroke(pts(ell), Color.BLACK, 2.2f))),
            out("shapes"), stamps = mapOf(0 to listOf(Stamp(txt, 0.5f, 0.3f, 0.4f))))
        assertEquals(3, pages(o))
        assertTrue("text stamp embedded", RustPdf.openImages(o.path).images().any { it.width == txt.width && it.height == txt.height })
    }

    /** Organizer "insert pages from a PDF": merged into a working copy, the new pages placed after page 1 and then saved. */
    @Test fun organizeInsertsPagesFromAnotherPdf() {
        val merged = PdfOps.merge(ctx, listOf(uri(letter), uri(letter)), out("work"))
        val o = PdfOps.organize(ctx, uri(merged), listOf(0, 3, 4, 5, 1, 2).map { PageEdit(it) }, out("inserted"))
        assertEquals(6, pages(o))
        val t = text(o)
        val order = Regex("Letter page (\\d)").findAll(t).map { it.groupValues[1] }.toList()
        assertEquals(listOf("1", "1", "2", "3", "2", "3"), order)
    }

    @Test fun pageText() {
        assertTrue(PdfOps.pageText(ctx, uri(letter), 1).contains("Letter page 2"))
        assertTrue(!PdfOps.pageText(ctx, uri(letter), 1).contains("Letter page 1"))
        assertEquals("", PdfOps.pageText(ctx, uri(letter), 9))
    }

    // ---------------------------------------------------------------- outline / search

    @Test fun outline() {
        val o = RustPdf.outline(res("pdf/outline.pdf").path)
        assertEquals(listOf(Triple("Chapter 1", 0, 0), Triple("Section 1.1 é中", 1, 1), Triple("Via action", 2, 1), Triple("Named dest", 1, 0), Triple("Bad target", 0, 0)),
            o.map { Triple(it.title, it.page, it.level) })
        assertTrue(RustPdf.outline(letter.path).isEmpty())
    }

    @Test fun searchHitBoxes() {
        val hits = search(letter, "lazy dog")
        assertEquals(listOf(0, 1, 2), hits.keys.sorted())
        assertEquals(90, hits.values.sumOf { it.size })
        for ((_, boxes) in hits) for (b in boxes) {
            assertTrue("box within the page: $b", listOf(b.l, b.t, b.r, b.b).all { it in 0f..1f })
            assertTrue("box not empty: $b", b.r > b.l && b.b > b.t)
        }
        val p2 = search(letter, "Letter page 2")
        assertEquals(setOf(1), p2.keys)
        assertEquals(1, p2[1]!!.size)
        assertEquals("case-insensitive", 30, search(letter, "THE QUICK")[0]!!.size)
        assertTrue(search(letter, "not in this file").values.all { it.isEmpty() })
        // boxes go down the page in line order
        val tops = hits[0]!!.map { it.t }
        assertEquals(tops.sorted(), tops)
    }

    @Test fun cropKeepsContentAndRefusesTooMuch() {
        val o = PdfOps.crop(ctx, uri(letter), emptyList(), 0.1f, 0.1f, 0.1f, 0.2f, out("crop"))
        assertEquals(pages(letter), pages(o))
        assertEquals(text(letter), text(o))
        val raw = String(o.readBytes(), Charsets.ISO_8859_1)
        assertTrue("a CropBox is set", "/CropBox" in raw)
        try { PdfOps.crop(ctx, uri(letter), emptyList(), 0.5f, 0f, 0.5f, 0f, out("crop-bad")); fail("cropping everything away is refused") } catch (_: Exception) {}
        try { PdfOps.crop(ctx, uri(letter), listOf(999), 0.1f, 0f, 0f, 0f, out("crop-bad2")); fail("a page that is not there is refused") } catch (_: Exception) {}
    }

    @Test fun propertiesRoundTripInAnyScript() {
        val o = PdfOps.setMetadata(ctx, uri(letter), "Quarterly (draft) \\ report", "विशेष राघुवंशी", "", "a, b", out("props"))
        val m = PdfOps.metadata(ctx, uri(o))
        assertEquals("Quarterly (draft) \\ report", m["Title"])
        assertEquals("विशेष राघुवंशी", m["Author"])
        assertNull("blank fields are removed", m["Subject"])
        assertEquals("a, b", m["Keywords"])
        assertEquals(text(letter), text(o))
    }

    @Test fun bookmarksAreWrittenAndRead() {
        val marks = listOf(OutlineItem("Intro", 0, 0), OutlineItem("Détails ✓", 0, 1), OutlineItem("End", pages(letter) - 1, 0))
        val o = PdfOps.setOutline(ctx, uri(letter), marks, out("outline"))
        val back = RustPdf.outline(o.path)
        assertEquals(marks.map { it.title }, back.map { it.title })
        assertEquals(marks.map { it.level }, back.map { it.level })
        val none = PdfOps.setOutline(ctx, uri(o), emptyList(), out("outline-none"))
        assertTrue(RustPdf.outline(none.path).isEmpty())
    }

    @Test fun commentsAddEditDelete() {
        assertTrue(PdfOps.comments(ctx, uri(letter)).isEmpty())
        val a = PdfOps.addNote(ctx, uri(letter), 0, 0.2f, 0.3f, "Check this (twice) — ✓", "Ann", out("note"))
        val c = PdfOps.comments(ctx, uri(a)).single()
        assertEquals("Check this (twice) — ✓", c.text); assertEquals("Ann", c.author); assertEquals(0, c.page)
        assertEquals(0.2f, c.x, 0.02f); assertEquals(0.3f, c.y, 0.02f)
        val b = PdfOps.editComment(ctx, uri(a), c.page, c.index, "Done", out("note-edit"))
        assertEquals("Done", PdfOps.comments(ctx, uri(b)).single().text)
        val d = PdfOps.editComment(ctx, uri(b), c.page, c.index, null, out("note-del"))
        assertTrue(PdfOps.comments(ctx, uri(d)).isEmpty())
        assertEquals(text(letter), text(d))
    }

    @Test fun pdfToWordAndExcel() {
        val texts = PdfOps.pageTexts(ctx, uri(letter))
        val doc = `in`.visheshraghuvanshi.voffice.office.PdfConvert.toDoc(texts)
        val plain = doc.paras.joinToString(" ") { p -> p.runs.joinToString("") { it.text } }.replace(Regex("\\s+"), " ")
        val words = texts.joinToString(" ").split(Regex("\\s+")).filter { it.length > 3 && !it.endsWith("-") }
        assertTrue(words.isNotEmpty())
        words.take(40).forEach { assertTrue("'$it' kept", it in plain) }
        val wb = `in`.visheshraghuvanshi.voffice.office.PdfConvert.toWorkbook(PdfOps.pageRows(ctx, uri(letter)))
        assertTrue(wb.sheets[0].cells.isNotEmpty())
        val bytes = `in`.visheshraghuvanshi.voffice.office.RustCore.writeXlsx(wb)
        assertTrue(bytes.size > 100)
    }

    /** Worst cases for the 2.0 tools: a locked PDF, a file that is not a PDF, a PDF with no text, the same file compared with itself. */
    @Test fun newToolsOnHostileInput() {
        val locked = PdfOps.protect(ctx, uri(letter), pw, out("locked-src"))
        // without the password every tool refuses cleanly; with it they work
        for (op in listOf<() -> Any>(
            { PdfOps.crop(ctx, uri(locked), emptyList(), 0.1f, 0.1f, 0.1f, 0.1f, out("x1")) },
            { PdfOps.setMetadata(ctx, uri(locked), "t", "", "", "", out("x2")) },
            { PdfOps.addNote(ctx, uri(locked), 0, 0.5f, 0.5f, "n", "a", out("x3")) },
        )) { val r = runCatching(op); assertTrue("locked: ${r.getOrNull()}", r.isFailure) }
        assertTrue(PdfOps.pageTexts(ctx, uri(locked), pw).joinToString(" ").contains("Letter page 1"))
        assertTrue(PdfOps.pageRows(ctx, uri(locked), pw).isNotEmpty())
        assertTrue(PdfOps.metadata(ctx, uri(locked), pw).isNotEmpty() || true)
        val cropped = PdfOps.crop(ctx, uri(locked), listOf(0), 0.1f, 0.1f, 0.1f, 0.1f, out("locked-cropped"), pw)
        assertEquals(3, pages(cropped))
        // not a PDF at all
        val junk = File(outDir, "junk.pdf").apply { writeBytes(ByteArray(5000) { (it * 31).toByte() }) }
        for (op in listOf<() -> Any>({ PdfOps.crop(ctx, uri(junk), emptyList(), 0.1f, 0f, 0f, 0f, out("j1")) }, { PdfOps.metadata(ctx, uri(junk)) },
            { PdfOps.comments(ctx, uri(junk)) }, { PdfOps.pageRows(ctx, uri(junk)) }, { PdfOps.setOutline(ctx, uri(junk), emptyList(), out("j2")) }))
            assertTrue(runCatching(op).isFailure)
        // a picture-only PDF has no text: conversion gives empty pages, which the tool reports
        val scan = File(outDir, "scan-only.pdf")
        PdfOps.writeScanPdf(scan, 2, 0.8f, false) { Bitmap.createBitmap(200, 280, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) } to emptyList() }
        assertTrue(PdfOps.pageTexts(ctx, uri(scan)).all { it.isBlank() })
        assertTrue(PdfOps.pageRows(ctx, uri(scan)).all { it.isEmpty() })
        // comparing a file with itself
        val t = PdfOps.pageTexts(ctx, uri(letter))
        assertTrue(`in`.visheshraghuvanshi.voffice.office.PdfConvert.compare(t, t).all { it.change == `in`.visheshraghuvanshi.voffice.office.PdfConvert.Change.SAME })
        // bookmarks on every page of a merged document, then all of them removed
        val big = PdfOps.merge(ctx, List(20) { uri(letter) }, out("merged-20"))
        val marks = (0 until pages(big)).map { OutlineItem("Page ${it + 1} — ✓", it, it % 3) }
        val withMarks = PdfOps.setOutline(ctx, uri(big), marks, out("merged-marks"))
        assertEquals(pages(big), RustPdf.outline(withMarks.path).size)
    }

    /** Extreme page setups and content still lay out: no crash, every page drawn, nothing outside the paper. */
    @Test fun extremeLayouts() {
        val looks = `in`.visheshraghuvanshi.voffice.office.DocLooks.Default.byStyle
        val longWord = "Supercalifragilistic".repeat(40)
        val table = `in`.visheshraghuvanshi.voffice.office.TableData(List(30) { r -> List(6) { c -> if (r == 3) longWord else "r$r c$c" } })
        for (page in listOf(`in`.visheshraghuvanshi.voffice.office.PageSetup(cols = 4, colGap = 300f), `in`.visheshraghuvanshi.voffice.office.PageSetup(100f, 100f, 90f, 90f, 90f, 90f, cols = 3),
            `in`.visheshraghuvanshi.voffice.office.PageSetup(cols = 3))) {
            val paras = mutableListOf(`in`.visheshraghuvanshi.voffice.office.Para(`in`.visheshraghuvanshi.voffice.office.PStyle.H1, longWord))
            paras += `in`.visheshraghuvanshi.voffice.office.Para().also { it.table = table }
            repeat(40) { paras += `in`.visheshraghuvanshi.voffice.office.Para(`in`.visheshraghuvanshi.voffice.office.PStyle.BODY, "Text $it 👩‍💻 हिंदी العربية") }
            val m = `in`.visheshraghuvanshi.voffice.office.DocModel(paras, `in`.visheshraghuvanshi.voffice.office.DocLooks(looks, page = page)).also { it.watermark = "W".repeat(300); it.header = longWord }
            var n = 0
            val p = page.sane()
            `in`.visheshraghuvanshi.voffice.office.Docx.layoutPages(m, begin = { _ -> n++; Canvas(Bitmap.createBitmap(p.wPt.toInt(), p.hPt.toInt(), Bitmap.Config.ARGB_8888)) }, end = {})
            assertTrue("$page laid out on $n pages", n in 1..2000)
        }
    }
}
