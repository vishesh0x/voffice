package `in`.visheshraghuvanshi.documents.office

import android.content.Context
import android.net.Uri
import java.io.OutputStream

/** One place that knows every supported file extension. Legacy binaries (.doc/.xls/.ppt) are read-only; saving writes a modern copy. */
object Formats {
    val legacy = setOf("doc", "xls", "ppt")
    fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    fun isLegacy(name: String) = ext(name) in legacy

    fun readDoc(ctx: Context, uri: Uri, name: String): DocModel = ctx.contentResolver.openInputStream(uri)!!.use { i ->
        when (ext(name)) {
            "docx" -> Docx.read(i)
            "odt" -> Odf.readOdt(i)
            "rtf" -> Rtf.read(String(i.readBytes(), Charsets.ISO_8859_1))
            "doc" -> Legacy.readDoc(i.readBytes())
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

    fun readSheet(ctx: Context, uri: Uri, name: String): Workbook = ctx.contentResolver.openInputStream(uri)!!.use { i ->
        when (ext(name)) { "csv" -> Xlsx.readCsv(i); "ods" -> Odf.readOds(i); "xls" -> Legacy.readXls(i.readBytes()); else -> Xlsx.read(i) }
    }

    fun writeSheet(wb: Workbook, name: String, os: OutputStream) {
        when (ext(name)) { "csv" -> Xlsx.writeCsv(wb.sheets[0], os); "ods" -> Odf.writeOds(wb, os); else -> Xlsx.write(wb, os) }
    }
}
