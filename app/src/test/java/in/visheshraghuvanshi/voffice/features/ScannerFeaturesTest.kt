package `in`.visheshraghuvanshi.voffice.features

import android.graphics.*
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import `in`.visheshraghuvanshi.voffice.core.*
import `in`.visheshraghuvanshi.voffice.ui.ScanViewModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

/**
 * The scanner after the shutter: a synthetic photo of a tilted page on a shaded desk (corners known exactly) goes through the same
 * code as a real photo: import + auto-crop, live-frame detection, perspective crop, every filter and the searchable PDF.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ScannerFeaturesTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val out = File("build/outputs/scanner").apply { mkdirs() }

    // The page in the photo (TL, TR, BR, BL) in pixels of a 1200 x 1600 photo.
    private val W = 1200; private val H = 1600
    private val truth = listOf(PointF(190f, 230f), PointF(1010f, 270f), PointF(1050f, 1420f), PointF(150f, 1375f))

    /** A photo: brown desk with a light gradient (a shadow), the page drawn in perspective with dark text lines. */
    private fun photo(withPage: Boolean = true): File {
        val b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), 0xFF6B5139.toInt(), 0xFF3A2A1C.toInt(), Shader.TileMode.CLAMP) })
        if (withPage) {
            val pw = 850f; val ph = 1100f
            val m = Matrix().apply { setPolyToPoly(floatArrayOf(0f, 0f, pw, 0f, pw, ph, 0f, ph), 0, truth.flatMap { listOf(it.x, it.y) }.toFloatArray(), 0, 4) }
            c.save(); c.concat(m)
            // the page: white with a soft shadow across the lower half, like a phone held over it
            c.drawRect(0f, 0f, pw, ph, Paint().apply { shader = LinearGradient(0f, 0f, 0f, ph, 0xFFF7F5F0.toInt(), 0xFFC9C5BC.toInt(), Shader.TileMode.CLAMP) })
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF202020.toInt(); textSize = 34f; typeface = Typeface.DEFAULT_BOLD }
            c.drawText("INVOICE 2026-117", 70f, 120f, ink)
            ink.textSize = 22f; ink.typeface = Typeface.DEFAULT
            for (k in 0 until 26) c.drawText("Line $k  The quick brown fox jumps over the lazy dog.", 70f, 190f + k * 34f, ink)
            c.restore()
        }
        val f = File(ctx.cacheDir, "photo_${System.nanoTime()}.jpg")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        f.copyTo(File(out, if (withPage) "photo.jpg" else "photo-empty.jpg"), overwrite = true)
        return f
    }

    private fun assertCornersNear(found: List<Pt>, tol: Float = 0.025f) {
        truth.forEachIndexed { i, t ->
            val p = found[i]
            assertTrue("corner $i: found (${p.x}, ${p.y}) expected (${t.x / W}, ${t.y / H})", abs(p.x - t.x / W) < tol && abs(p.y - t.y / H) < tol)
        }
    }

    @Test fun importAndAutoCropFindsThePage() {
        val vm = ScanViewModel()
        vm.importImage(ctx, Uri.fromFile(photo()))
        assertEquals(1, vm.pages.size)
        val page = vm.pages[0]
        assertNotEquals("auto-crop found a page", FullCorners, page.corners)
        assertCornersNear(page.corners)
        assertEquals("black text on white paper gets Clean paper", ScanFilter.WHITEPAPER, page.filter)
    }

    @Test fun noPageKeepsTheWholePhoto() {
        val vm = ScanViewModel()
        vm.importImage(ctx, Uri.fromFile(photo(withPage = false)))
        assertEquals(FullCorners, vm.pages[0].corners)
        assertEquals("a photo that is not a page is kept as it is", ScanFilter.ORIGINAL, vm.pages[0].filter)
    }

    @Test fun liveFrameDetectionOnACameraYPlane() {
        val b = BitmapFactory.decodeFile(photo().path)
        // the camera's luminance plane, with a row stride wider than the image as on real devices
        val stride = W + 32
        val y = ByteArray(stride * H)
        val px = IntArray(W); for (r in 0 until H) { b.getPixels(px, 0, W, 0, r, W, 1); for (c in 0 until W) { val p = px[c]; y[r * stride + c] = ((0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p))).toInt().toByte() } }
        val (corners, fw, fh) = Detector.detectFrame(y, W, H, stride, 0) ?: error("no frame result")
        // the analysis frame is downscaled; the overlay only needs its aspect ratio
        assertEquals(W.toFloat() / H, fw.toFloat() / fh, 0.01f)
        assertCornersNear(corners ?: error("no page in frame"), 0.04f)
        // rotated sensor (portrait phone): the frame is reported in the rotated orientation
        val rotated = Detector.detectFrame(y, W, H, stride, 90) ?: error("no rotated result")
        assertEquals(H.toFloat() / W, rotated.second.toFloat() / rotated.third, 0.01f)
        assertNotNull(rotated.first)
    }

    @Test fun cropStraightensThePage() {
        val vm = ScanViewModel(); vm.importImage(ctx, Uri.fromFile(photo()))
        val p = vm.pages[0]
        val flat = ImageProc.process(p.base(), 0, p.corners, ScanFilter.ORIGINAL)
        val ratio = flat.width.toFloat() / flat.height
        assertEquals("page aspect 850:1100", 850f / 1100f, ratio, 0.04f)
        // the straightened page is light everywhere (no desk left at the corners)
        for ((x, yy) in listOf(4 to 4, flat.width - 5 to 4, 4 to flat.height - 5, flat.width - 5 to flat.height - 5))
            assertTrue("corner pixel ($x,$yy) is page, not desk", Color.red(flat.getPixel(x, yy)) > 150)
        flat.compress(Bitmap.CompressFormat.PNG, 100, File(out, "cropped.png").outputStream())
        // rotating by 90 swaps the aspect
        val rot = ImageProc.process(p.base(), 90, FullCorners, ScanFilter.ORIGINAL)
        assertEquals(p.base().height, rot.width)
    }

    private fun stats(b: Bitmap, sample: Int = 4): Pair<Double, Double> {
        var n = 0; var s = 0.0; var s2 = 0.0
        for (y in 0 until b.height step sample) for (x in 0 until b.width step sample) { val l = Color.red(b.getPixel(x, y)).toDouble(); s += l; s2 += l * l; n++ }
        val mean = s / n; return mean to Math.sqrt(s2 / n - mean * mean)
    }

    @Test fun everyFilterDoesItsJob() {
        val vm = ScanViewModel(); vm.importImage(ctx, Uri.fromFile(photo()))
        val p = vm.pages[0]
        val original = ImageProc.process(p.base(), 0, p.corners, ScanFilter.ORIGINAL)
        val results = ScanFilter.entries.associateWith { ImageProc.process(p.base(), 0, p.corners, it) }
        results.forEach { (f, b) -> b.compress(Bitmap.CompressFormat.PNG, 100, File(out, "filter-${f.name}.png").outputStream()); assertEquals(f.name, original.width, b.width) }
        // the shadow: the bottom of the page is darker than the top in the photo; clean paper evens it out
        fun band(b: Bitmap, from: Float, to: Float): Double { var s = 0.0; var n = 0; for (y in (b.height * from).toInt() until (b.height * to).toInt() step 6) for (x in b.width / 10 until b.width * 9 / 10 step 6) { val l = Color.red(b.getPixel(x, y)); if (l > 120) { s += l; n++ } }; return s / n }
        val shadowBefore = band(original, 0.05f, 0.15f) - band(original, 0.9f, 0.97f)
        val clean = results.getValue(ScanFilter.WHITEPAPER)
        val shadowAfter = band(clean, 0.05f, 0.15f) - band(clean, 0.9f, 0.97f)
        assertTrue("shadow before $shadowBefore, after $shadowAfter", shadowAfter < shadowBefore / 3)
        assertTrue("clean paper is white", band(clean, 0.4f, 0.6f) > 235)
        // black & white has only (almost) pure black and white pixels
        val bw = results.getValue(ScanFilter.BW)
        var grey = 0; var total = 0
        for (y in 0 until bw.height step 3) for (x in 0 until bw.width step 3) { val l = Color.red(bw.getPixel(x, y)); if (l in 30..225) grey++; total++ }
        assertTrue("black & white: $grey of $total grey", grey < total / 50)
        // the text is still there after every filter: dark pixels in the first text line region
        for ((f, b) in results) { var dark = 0; for (y in (b.height * 0.08f).toInt() until (b.height * 0.13f).toInt()) for (x in 0 until b.width / 2) if (Color.red(b.getPixel(x, y)) < 100) dark++
            assertTrue("$f keeps the heading ($dark dark px)", dark > 200) }
        val gray = results.getValue(ScanFilter.GRAY)
        val px = gray.getPixel(gray.width / 2, gray.height / 2)
        assertTrue("grayscale", abs(Color.red(px) - Color.blue(px)) <= 2)
    }

    @Test fun savedScanIsAPdfWithSearchableText() {
        val vm = ScanViewModel(); vm.importImage(ctx, Uri.fromFile(photo())); vm.importImage(ctx, Uri.fromFile(photo()))
        val pdf = File(out, "scan.pdf")
        PdfOps.writeScanPdf(pdf, vm.pages.size, 0.9f, a4 = true) { i ->
            val p = vm.pages[i]
            val b = ImageProc.process(p.base(), p.rotation, p.corners, p.filter)
            // what the OCR step would hand over: lines with their boxes in bitmap pixels
            b to listOf(OcrLine("INVOICE 2026-117", 60, 80, 600, 120), OcrLine("नमस्ते दुनिया", 60, 140, 500, 180))
        }
        assertTrue(pdf.length() > 10_000)
        assertEquals(2, documents.core.pdfPageCount(pdf.path).toInt())
        val text = documents.core.pdfText(pdf.path, "")
        assertTrue(text, text.contains("INVOICE 2026-117"))
        assertTrue(text, text.contains("नमस्ते"))
    }
}
