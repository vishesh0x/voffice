package `in`.visheshraghuvanshi.voffice.office

import java.io.InputStream
import java.io.OutputStream

/** One place that knows every supported file extension. Legacy binaries (.doc/.xls/.ppt) are read-only; saving writes a modern copy. */
object Formats {
    val legacy = setOf("doc", "xls", "ppt")
    fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    fun isLegacy(name: String) = ext(name) in legacy

    /** Extensions that are the same package as a format we read, but that our writers cannot keep (macros, templates, shows). */
    private val variants = mapOf("docm" to "docx", "dotx" to "docx", "dotm" to "docx", "pptm" to "pptx", "ppsx" to "pptx", "ppsm" to "pptx",
        "potx" to "pptx", "potm" to "pptx", "xlsm" to "xlsx", "xltx" to "xlsx", "xltm" to "xlsx", "ott" to "odt", "otp" to "odp", "ots" to "ods",
        "fodt" to "odt", "fodp" to "odp", "fods" to "ods",
        "dot" to "doc", "pps" to "ppt", "pot" to "ppt", "xlt" to "xls", "markdown" to "md", "text" to "txt", "tsv" to "csv")

    /**
     * The real format of a file ("docx", "pptx", "xlsx", "odt", "odp", "ods", "doc", "ppt", "xls", "rtf", "pdf", "csv", "md", "txt"),
     * decided from its content, with the name only as a hint. Files arrive with missing or wrong extensions (mail and chat attachments,
     * "application/octet-stream" from file managers, a .doc that is really RTF), so the bytes decide whenever they can.
     */
    fun detect(name: String, open: () -> InputStream?): String {
        val hint = ext(name).let { variants[it] ?: it }
        val head = runCatching { open()?.use { it.readUpTo(8) } }.getOrNull() ?: return hint
        val n = head.size
        fun starts(vararg b: Int) = n >= b.size && b.indices.all { head[it] == b[it].toByte() }
        return when {
            starts(0x25, 0x50, 0x44, 0x46) -> "pdf"
            starts(0x7B, 0x5C, 0x72, 0x74, 0x66) -> "rtf"
            starts(0xFF, 0xD8, 0xFF) || starts(0x89, 0x50, 0x4E, 0x47) || starts(0x47, 0x49, 0x46) || starts(0x52, 0x49, 0x46, 0x46)
                || (n >= 8 && head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() && head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()) -> "image"
            starts(0x50, 0x4B, 0x03, 0x04) -> zipKind(open) ?: hint
            starts(0xD0, 0xCF, 0x11, 0xE0) -> oleKind(open) ?: hint
            else -> flatKind(open) ?: hint.takeIf { it in setOf("csv", "md", "txt") } ?: "txt"
        }
    }

    /** ODF names itself in its first entry ("mimetype"); OOXML in [Content_Types].xml. Only the first entries are read. */
    private fun zipKind(open: () -> InputStream?): String? = runCatching {
        open()?.use { input ->
            java.util.zip.ZipInputStream(input).use { z ->
                var e = z.nextEntry; var seen = 0
                while (e != null && seen++ < 40) {
                    when {
                        e.name == "mimetype" -> {
                            val m = String(z.readBounded(200) ?: ByteArray(0))
                            return@use when { m.contains("opendocument.text") -> "odt"; m.contains("opendocument.presentation") -> "odp"; m.contains("opendocument.spreadsheet") -> "ods"; else -> null }
                        }
                        e.name == "[Content_Types].xml" -> {
                            val m = String(z.readBounded(2_000_000) ?: ByteArray(0))
                            return@use when { m.contains("wordprocessingml") || m.contains("ms-word.") -> "docx"; m.contains("presentationml") || m.contains("ms-powerpoint.") -> "pptx"
                                m.contains("spreadsheetml") || m.contains("ms-excel.") -> "xlsx"; else -> null }
                        }
                        e.name.startsWith("word/") -> return@use "docx"
                        e.name.startsWith("ppt/") -> return@use "pptx"
                        e.name.startsWith("xl/") -> return@use "xlsx"
                    }
                    e = z.nextEntry
                }
                null
            }
        }
    }.getOrNull()

    /** A flat OpenDocument file is XML that names its type in office:mimetype near the start. */
    private fun flatKind(open: () -> InputStream?): String? = runCatching { open()?.use { it.readUpTo(65_536) }?.let { FlatOdf.kind(it) } }.getOrNull()

    private fun oleKind(open: () -> InputStream?): String? = runCatching {
        val bytes = open()?.use { it.readBounded(200_000_000) } ?: return null
        val cfb = Cfb(bytes)
        when { cfb.open("WordDocument") != null -> "doc"; cfb.open("PowerPoint Document") != null -> "ppt"; cfb.open("Workbook") != null || cfb.open("Book") != null -> "xls"; else -> null }
    }.getOrNull()

    /**
     * True when saving cannot write back to the same file: legacy binaries, macro / template / show variants, and files whose content
     * is not what their name says. Those open as an editable copy and Save writes a new modern file.
     */
    fun opensAsCopy(name: String, format: String) = format in legacy || ext(name) in variants || ext(name) != format && ext(name) !in setOf("md", "txt", "csv") && ext(name).isNotEmpty()

    /** Hand-written binary readers report corrupt input as index errors; turn those into one readable message. */
    inline fun <T> legacy(read: () -> T): T = try { read() } catch (e: java.io.IOException) { throw e } catch (e: RuntimeException) {
        throw java.io.IOException("This file is damaged or uses a version that isn’t supported", e)
    }

    /**
     * Text from another program as a string: UTF-8 (with or without BOM), UTF-16 when it starts with a byte-order mark (Excel's
     * "Unicode text"), and otherwise Windows-1252 when the bytes are not valid UTF-8 (Excel's CSV on Windows, old Notepad files).
     */
    fun decodeText(b: ByteArray): String {
        fun at(i: Int) = b.getOrNull(i)?.toInt()?.and(0xFF)
        return when {
            at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF -> String(b, 3, b.size - 3, Charsets.UTF_8)
            at(0) == 0xFF && at(1) == 0xFE -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
            at(0) == 0xFE && at(1) == 0xFF -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
            else -> {
                val dec = Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                runCatching { dec.decode(java.nio.ByteBuffer.wrap(b)).toString() }.getOrElse { String(b, charset("windows-1252")) }
            }
        }
    }

    /** Whole-file reads are capped (the packages themselves are capped again when unzipped). */
    private fun java.io.InputStream.readBoundedOrThrow(limit: Int = 200_000_000): ByteArray =
        readBounded(limit) ?: throw java.io.IOException("This file is too large to open")

    /** Reads a document of a detected [format] (see [detect]). */
    fun readDoc(input: InputStream, format: String, rejectChanges: Boolean = false, keepChanges: Boolean = false): DocModel = input.use { i ->
        when (format) {
            "docx" -> Docx.read(i, rejectChanges, keepChanges)
            "odt" -> Odf.readOdt(i, rejectChanges)
            "rtf" -> Rtf.read(String(i.readBytes(), Charsets.ISO_8859_1))
            "doc" -> legacy { Legacy.readDoc(i.readBytes()) }
            "md" -> Docx.readText(i, true)
            else -> Docx.readText(i, false)
        }
    }

    fun writeDoc(doc: DocModel, name: String, os: OutputStream) {
        // Only .docx keeps tracked changes; other formats get the text with them accepted.
        val m = if (ext(name) in setOf("docx", "")) doc else doc.accepted()
        when (ext(name)) {
            "md" -> os.write(Docx.toMarkdown(m).toByteArray())
            "txt" -> os.write(Docx.toPlain(m).toByteArray())
            "odt" -> Odf.writeOdt(m, os)
            "rtf" -> os.write(Rtf.write(m).toByteArray(Charsets.ISO_8859_1))
            else -> Docx.write(m, os)
        }
    }

    /** Reads a sheet of a detected [format]: xlsx / ods / csv are decoded by the Rust core; the legacy .xls reader is still Kotlin. */
    fun readSheet(input: InputStream, format: String): Workbook = input.use { i ->
        when (format) {
            "csv" -> RustCore.readCsv(decodeText(i.readBoundedOrThrow()).toByteArray(Charsets.UTF_8))
            "ods" -> i.readBoundedOrThrow().let { b -> RustCore.readOds(if (FlatOdf.kind(b) != null) FlatOdf.toZip(b) else b) }
            "xls" -> legacy { Legacy.readXls(i.readBoundedOrThrow()) }
            else -> RustCore.readXlsx(i.readBoundedOrThrow())
        }
    }

    fun writeSheet(wb: Workbook, name: String, os: OutputStream) {
        os.write(when (ext(name)) { "csv" -> RustCore.writeCsv(wb.sheets[0]); "ods" -> RustCore.writeOds(wb); else -> RustCore.writeXlsx(wb) })
    }
}
