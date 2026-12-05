package `in`.visheshraghuvanshi.voffice.corpus

import `in`.visheshraghuvanshi.voffice.office.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

/** Flat OpenDocument (.fodt / .fodp / .fods, saved by LibreOffice) opens like the zipped files and saves as an ordinary package. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FlatOdfTest {
    private fun res(name: String) = File(javaClass.classLoader!!.getResource("corpus/$name").toURI())
    private val outDir = File(System.getProperty("user.dir"), "build/outputs/flat-odf").apply { mkdirs() }

    @Test fun detectedFromContentWhateverTheName() {
        for ((name, kind) in listOf("report.fodt" to "odt", "launch.fodp" to "odp", "sales.fods" to "ods")) {
            val f = res(name)
            assertEquals(kind, Formats.detect(name) { f.inputStream() })
            assertEquals("a flat file sent without its extension", kind, Formats.detect("attachment") { f.inputStream() })
            assertTrue(Formats.opensAsCopy(name, kind))
        }
        assertEquals("txt", Formats.detect("x.txt") { "<office:document>not really</office:document>".byteInputStream() })
    }

    @Test fun textDocumentMatchesTheZippedOne() {
        val flat = res("report.fodt").inputStream().use { Odf.readOdt(it) }
        val zipped = res("report.odt").inputStream().use { Odf.readOdt(it) }
        fun text(m: DocModel) = m.paras.map { p -> p.runs.joinToString("") { it.text } }
        assertEquals(text(zipped), text(flat))
        assertEquals(zipped.paras.count { it.image != null }, flat.paras.count { it.image != null })
        assertEquals(zipped.paras.count { it.table != null }, flat.paras.count { it.table != null })
        val o = ByteArrayOutputStream(); Odf.writeOdt(flat, o)
        File(outDir, "report-from-flat.odt").writeBytes(o.toByteArray())
        assertEquals(text(zipped), text(Odf.readOdt(o.toByteArray().inputStream())))
    }

    @Test fun presentationMatchesTheZippedOne() {
        val flat = res("launch.fodp").inputStream().use { OdpDoc(LinkedHashMap(readZip(it))) }
        val zipped = res("launch.odp").inputStream().use { OdpDoc(LinkedHashMap(readZip(it))) }
        val a = flat.deck(); val b = zipped.deck()
        assertEquals(b.slides.size, a.slides.size)
        assertEquals(b.slides.map { s -> s.shapes.size }, a.slides.map { s -> s.shapes.size })
        val saved = ByteArrayOutputStream().also { flat.write(it) }.toByteArray()
        File(outDir, "launch-from-flat.odp").writeBytes(saved)
        assertEquals(b.slides.size, OdpDoc(LinkedHashMap(readZip(saved.inputStream()))).deck().slides.size)
    }

    @Test fun spreadsheetMatchesTheZippedOne() {
        val flat = res("sales.fods").inputStream().use { Formats.readSheet(it, "ods") }
        val zipped = res("sales.ods").inputStream().use { Formats.readSheet(it, "ods") }
        assertEquals(zipped.sheets.map { it.name }, flat.sheets.map { it.name })
        assertEquals(zipped.sheets[0].cells.toMap(), flat.sheets[0].cells.toMap())
    }

    @Test fun brokenFlatFilesFailCleanly() {
        val junk = """<?xml version="1.0"?><office:document office:mimetype="application/vnd.oasis.opendocument.text"><office:body><text:p>""".toByteArray()
        runCatching { Odf.readOdt(junk.inputStream()) }   // must not hang or crash the process
        val pic = """<?xml version="1.0"?><office:document xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" office:mimetype="application/vnd.oasis.opendocument.text"><office:body><office:text><text:p>Hi</text:p><draw:frame><draw:image><office:binary-data>!!!not base64</office:binary-data></draw:image></draw:frame></office:text></office:body></office:document>""".toByteArray()
        val m = Odf.readOdt(pic.inputStream())
        assertTrue(m.paras.any { p -> p.runs.any { it.text == "Hi" } })
    }
}
