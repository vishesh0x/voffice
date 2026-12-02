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

/** Every slide of the corpus decks drawn by Pptx.draw (the code behind the slide view and PDF export). Run with -Pshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class SlideRenders {
    private fun deckOf(name: String): Deck {
        val f = File(javaClass.classLoader!!.getResource("corpus/$name").toURI())
        val z = f.inputStream().use { readZip(it) }
        return if (name.endsWith(".odp")) OdpDoc(z).deck() else PptxDoc(z).deck()
    }

    @Test fun render() {
        assumeTrue(System.getProperty("roborazzi.test.record") == "true")
        val out = File("build/outputs/slides").apply { mkdirs() }
        for (name in listOf("launch.pptx", "lo-launch.pptx", "classic-4x3.pptx", "launch.odp")) {
            val d = deckOf(name)
            d.slides.forEachIndexed { i, s ->
                val w = 960; val h = (w * d.hPt / d.wPt).toInt()
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                Pptx.draw(Canvas(bmp), s, w.toFloat(), h.toFloat(), d.wPt)
                File(out, "${name.replace('.', '_')}-${i + 1}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}
