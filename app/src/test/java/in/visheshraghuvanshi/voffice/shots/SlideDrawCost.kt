package `in`.visheshraghuvanshi.voffice.shots

import android.graphics.Bitmap
import android.graphics.Canvas
import `in`.visheshraghuvanshi.voffice.office.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import `in`.visheshraghuvanshi.voffice.office.draw

/** Opt-in (BENCH=1): how long one slide takes to draw at phone width. Indicative only (host CPU, Robolectric graphics). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class SlideDrawCost {
    @Test fun cost() {
        assumeTrue(System.getenv("BENCH") == "1")
        for (name in listOf("launch.pptx", "lo-launch.pptx")) {
            val d = File(javaClass.classLoader!!.getResource("corpus/$name").toURI()).inputStream().use { PptxDoc(readZip(it)) }.deck()
            val w = 1080; val h = (w * d.hPt / d.wPt).toInt()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp)
            repeat(3) { d.slides.forEach { Pptx.draw(c, it, w.toFloat(), h.toFloat(), d.wPt) } }
            val n = 20; val t0 = System.nanoTime()
            repeat(n) { d.slides.forEach { Pptx.draw(c, it, w.toFloat(), h.toFloat(), d.wPt) } }
            println("SLIDECOST $name: ${"%.1f".format((System.nanoTime() - t0) / 1e6 / (n * d.slides.size))} ms per slide draw")
        }
    }
}
