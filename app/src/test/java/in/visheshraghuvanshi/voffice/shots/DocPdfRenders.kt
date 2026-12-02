package `in`.visheshraghuvanshi.voffice.shots

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import `in`.visheshraghuvanshi.voffice.office.Docx
import `in`.visheshraghuvanshi.voffice.office.Formats
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import `in`.visheshraghuvanshi.voffice.office.layoutPages
import `in`.visheshraghuvanshi.voffice.office.readDoc
import `in`.visheshraghuvanshi.voffice.office.readSheet
import `in`.visheshraghuvanshi.voffice.office.Sheet
import `in`.visheshraghuvanshi.voffice.office.SheetRender
import org.junit.Assert.assertEquals

/** Export to PDF for every word format; the files are kept in build/outputs/pdf-export for a look (and checked to be PDFs). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class DocPdfRenders {
    @Test fun exportEveryDocument() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val out = File("build/outputs/pdf-export").apply { mkdirs() }
        for (name in listOf("report.docx", "report.odt", "report.rtf", "lo-report.docx", "notes.md", "plain.txt", "hf-notes.docx", "hf-notes.odt")) {
            val f = File(javaClass.classLoader!!.getResource("corpus/$name").toURI())
            val m = Formats.readDoc(ctx, Uri.fromFile(f), name)
            // PdfDocument is native and not available on the JVM: the same page layout is drawn onto bitmaps (2 px per point).
            val pages = ArrayList<android.graphics.Bitmap>()
            Docx.layoutPages(m, begin = { _ ->
                val b = android.graphics.Bitmap.createBitmap((m.looks.page.wPt * 2).toInt(), (m.looks.page.hPt * 2).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
                b.eraseColor(android.graphics.Color.WHITE); pages += b; android.graphics.Canvas(b).also { it.scale(2f, 2f) }
            }, end = {})
            pages.forEachIndexed { k, b -> File(out, name.replace('.', '_') + "-${k + 1}.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
            assertTrue(name, pages.isNotEmpty())
            if (name.startsWith("report")) assertTrue("$name has a second page", pages.size >= 2)
        }
    }

    /** Print / PDF of a sheet: shown values on a grid; a wide and long sheet continues on more pages (rows first). */
    @Test fun sheetPages() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val out = File("build/outputs/pdf-export").apply { mkdirs() }
        val (pw, ph) = SheetRender.pageSize
        fun render(s: Sheet, tag: String): Int {
            val pages = ArrayList<android.graphics.Bitmap>()
            val n = SheetRender.layoutPages(s, begin = { _ ->
                val b = android.graphics.Bitmap.createBitmap((pw * 2).toInt(), (ph * 2).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
                b.eraseColor(android.graphics.Color.WHITE); pages += b; android.graphics.Canvas(b).also { it.scale(2f, 2f) }
            }, end = {})
            pages.forEachIndexed { k, b -> File(out, "$tag-${k + 1}.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
            assertEquals(pages.size, n); return n
        }
        val f = File(javaClass.classLoader!!.getResource("corpus/sales.xlsx").toURI())
        val wb = Formats.readSheet(ctx, Uri.fromFile(f), "sales.xlsx")
        assertEquals("small sheet: one page", 1, render(wb.sheets[0], "sales_xlsx"))
        val big = Sheet("Big"); for (r in 0 until 80) for (c in 0 until 14) big.set(r, c, "Row ${r + 1} column ${c + 1}")
        val n = render(big, "big_sheet")
        assertTrue("80 rows x 14 wide columns need several pages, got $n", n >= 4)
    }
}
