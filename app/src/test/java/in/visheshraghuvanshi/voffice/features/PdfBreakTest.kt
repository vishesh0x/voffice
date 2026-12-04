package `in`.visheshraghuvanshi.voffice.features

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import `in`.visheshraghuvanshi.voffice.core.PdfOps
import `in`.visheshraghuvanshi.voffice.core.RustPdf
import documents.core.pdfPageCount
import documents.core.pdfText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The PDF tools against what people really feed them: odd passwords and text, the wrong password, damaged and fake files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfBreakTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val outDir = File(System.getProperty("user.dir"), "build/outputs/pdf-break").apply { mkdirs() }
    private val letter get() = File(javaClass.classLoader!!.getResource("corpus/letter.pdf").toURI())
    private fun out(name: String) = File(outDir, "$name.pdf").also { it.delete() }
    private fun uri(f: File) = Uri.fromFile(f)

    @Test fun unicodeAndSpacePasswordsRoundTrip() {
        for ((i, pw) in listOf("पासवर्ड", "pass word ", "🔒emoji", "a".repeat(200), "\"quote\\slash(").withIndex()) {
            val locked = PdfOps.protect(ctx, uri(letter), pw, out("pw-$i-locked"))
            val r = runCatching { PdfOps.unlock(ctx, uri(locked), pw, out("pw-$i-open")) }
            assertTrue("password '$pw': ${r.exceptionOrNull()}", r.isSuccess)
            assertEquals(3, pdfPageCount(r.getOrThrow().path).toInt())
        }
    }

    @Test fun wrongPasswordIsAClearError() {
        val locked = PdfOps.protect(ctx, uri(letter), "right", out("wrong-locked"))
        val o = out("wrong-open")
        val e = runCatching { PdfOps.unlock(ctx, uri(locked), "wrong", o) }.exceptionOrNull()
        assertTrue("no error for the wrong password", e != null)
        assertTrue("message: ${e?.message}", e?.message?.contains("password", ignoreCase = true) == true)
        assertTrue("half-written output left behind", !o.exists() || o.length() == 0L)
    }

    @Test fun hostileWatermarkText() {
        for ((i, t) in listOf("गोपनीय", "😀 SECRET 😀", "(unbalanced \\ parens", "X".repeat(500), "ﺱﺮّﻱ").withIndex()) {
            val r = runCatching { PdfOps.watermark(ctx, uri(letter), t, out("wm-$i")) }
            assertTrue("watermark '$t': ${r.exceptionOrNull()}", r.isSuccess)
            assertEquals(3, pdfPageCount(r.getOrThrow().path).toInt())
            val all = pdfText(r.getOrThrow().path, "")
            assertTrue(all.contains("Letter page 1"))
            assertTrue("'$t' was written as question marks", !all.contains("???"))
        }
    }

    @Test fun damagedFilesFailWithoutCrashing() {
        val bytes = letter.readBytes()
        val cases = mapOf(
            "empty" to ByteArray(0), "text" to "hello, not a pdf".toByteArray(), "header-only" to "%PDF-1.7\n".toByteArray(),
            "truncated" to bytes.copyOf(bytes.size / 2), "no-xref" to String(bytes, Charsets.ISO_8859_1).substringBefore("xref").toByteArray(Charsets.ISO_8859_1))
        for ((name, b) in cases) {
            val f = File(outDir, "bad-$name.pdf").apply { writeBytes(b) }
            for (op in listOf<(File) -> Any>(
                { pdfPageCount(it.path) }, { pdfText(it.path, "") }, { RustPdf.search(it.path, "page") }, { RustPdf.outline(it.path) },
                { PdfOps.rotateAll(ctx, uri(it), 90, out("bad-$name-rot")) }, { PdfOps.merge(ctx, listOf(uri(it), uri(letter)), out("bad-$name-merge")) },
                { RustPdf.formFields(it.path) })) {
                val e = runCatching { op(f) }.exceptionOrNull()
                assertTrue("$name: ${e?.javaClass}", e == null || e is Exception)
            }
        }
    }

    @Test fun searchWithOddQueries() {
        for (q in listOf("", " ", "(", "\\", ".*", "Letter page 1".repeat(50), "ﬁ", "😀")) {
            val r = runCatching { RustPdf.search(letter.path, q) }
            assertTrue("'$q': ${r.exceptionOrNull()}", r.isSuccess)
        }
        assertTrue(RustPdf.search(letter.path, "letter PAGE 2").values.flatten().isNotEmpty())
    }
}
