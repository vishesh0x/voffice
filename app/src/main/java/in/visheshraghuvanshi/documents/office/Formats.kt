package `in`.visheshraghuvanshi.documents.office

import android.content.Context
import android.net.Uri
import java.io.OutputStream

/** One place that knows every supported file extension. Legacy binaries (.doc/.xls/.ppt) are read-only; saving writes a modern copy. */
object Formats {
    val legacy = setOf("doc", "xls", "ppt")
    fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    fun isLegacy(name: String) = ext(name) in legacy

    private fun open(ctx: Context, uri: Uri) = ctx.contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException("Can’t open this file")

    /** Hand-written binary readers report corrupt input as index errors; turn those into one readable message. */
    internal inline fun <T> legacy(read: () -> T): T = try { read() } catch (e: java.io.IOException) { throw e } catch (e: RuntimeException) {
        throw java.io.IOException("This file is damaged or uses a version that isn’t supported", e)
    }

    /** Whole-file reads are capped (the packages themselves are capped again when unzipped). */
    private fun java.io.InputStream.readBoundedOrThrow(limit: Int = 200_000_000): ByteArray =
        readBounded(limit) ?: throw java.io.IOException("This file is too large to open")

    fun readDoc(ctx: Context, uri: Uri, name: String): DocModel = open(ctx, uri).use { i ->
        when (ext(name)) {
            "docx" -> Docx.read(i)
            "odt" -> Odf.readOdt(i)
            "rtf" -> Rtf.read(String(i.readBytes(), Charsets.ISO_8859_1))
            "doc" -> legacy { Legacy.readDoc(i.readBytes()) }
            "md" -> Docx.readText(i, true)
            else -> Docx.readText(i, false)
        }
    }

    fun writeDoc(m: DocModel, name: String, os: OutputStream) {
        when (ext(name)) {
            "md" -> os.write(Docx.toMarkdown(m).toByteArray())
            "txt" -> os.write(Docx.toPlain(m).toByteArray())
            "odt" -> Odf.writeOdt(m, os)
            "rtf" -> os.write(Rtf.write(m).toByteArray(Charsets.ISO_8859_1))
            else -> Docx.write(m, os)
        }
    }

    fun readSheet(ctx: Context, uri: Uri, name: String): Workbook = open(ctx, uri).use { i ->
        // xlsx / ods / csv are decoded by the Rust core; the legacy .xls reader is still Kotlin.
        when (ext(name)) {
            "csv" -> RustCore.readCsv(i.readBoundedOrThrow())
            "ods" -> RustCore.readOds(i.readBoundedOrThrow())
            "xls" -> legacy { Legacy.readXls(i.readBoundedOrThrow()) }
            else -> RustCore.readXlsx(i.readBoundedOrThrow())
        }
    }

    fun writeSheet(wb: Workbook, name: String, os: OutputStream) {
        os.write(when (ext(name)) { "csv" -> RustCore.writeCsv(wb.sheets[0]); "ods" -> RustCore.writeOds(wb); else -> RustCore.writeXlsx(wb) })
    }
}
