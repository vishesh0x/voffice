package `in`.visheshraghuvanshi.voffice.core

import `in`.visheshraghuvanshi.voffice.R
import androidx.annotation.StringRes
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import `in`.visheshraghuvanshi.voffice.ui.persistRead
import java.text.DateFormat
import java.util.Date
import `in`.visheshraghuvanshi.voffice.office.detect
import `in`.visheshraghuvanshi.voffice.office.kindOf
import `in`.visheshraghuvanshi.voffice.prefs

/** The document families Documents understands. */
enum class Kind(@StringRes val label: Int, val exts: Set<String>) {
    PDF(R.string.kind_pdf, setOf("pdf")),
    DOC(R.string.kind_document, setOf("docx", "doc", "odt", "rtf", "txt", "md", "docm", "dotx", "dotm", "dot", "ott", "fodt", "markdown", "text")),
    SLIDES(R.string.slides, setOf("pptx", "ppt", "odp", "pptm", "ppsx", "ppsm", "potx", "potm", "pps", "pot", "otp", "fodp")),
    SHEET(R.string.kind_sheet, setOf("xlsx", "xls", "ods", "csv", "xlsm", "xltx", "xltm", "xlt", "ots", "fods", "tsv")),
    IMAGE(R.string.kind_image, setOf("jpg", "jpeg", "png", "webp", "heic", "heif"));

    companion object {
        fun ofName(name: String): Kind? {
            val ext = name.substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { ext in it.exts }
        }
        val openMimes = arrayOf(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/msword", "application/vnd.oasis.opendocument.text",
            "application/rtf", "text/rtf", "text/plain", "text/markdown",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation", "application/vnd.ms-powerpoint", "application/vnd.oasis.opendocument.presentation",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-excel", "application/vnd.oasis.opendocument.spreadsheet",
            "text/csv", "text/comma-separated-values", "text/tab-separated-values", "text/x-markdown",
            "application/vnd.ms-word.document.macroenabled.12", "application/vnd.openxmlformats-officedocument.wordprocessingml.template",
            "application/vnd.ms-powerpoint.presentation.macroenabled.12", "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
            "application/vnd.openxmlformats-officedocument.presentationml.template", "application/vnd.ms-excel.sheet.macroenabled.12",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.template", "application/x-rtf", "application/mspowerpoint",
            "application/x-mspowerpoint", "application/excel", "application/x-excel", "application/x-msexcel", "application/zip",
            "image/jpeg", "image/png", "image/webp", "image/heic", "image/heif",
            "application/octet-stream",
        )
    }
}

data class DocEntry(val uri: String, val name: String, val size: Long, val time: Long) {
    val kind: Kind get() = Kind.ofName(name) ?: Kind.PDF
}

data class Meta(val name: String, val size: Long)

/** Shared-storage folder for everything the user saves: Documents/<APP_FOLDER>/ (change the name here). */
const val APP_FOLDER = "Voffice"
private const val REL = "Documents/$APP_FOLDER/"

/** Private scratch space where files are written before they are published. */
fun Context.libraryDir(): File = File(cacheDir, "work").apply { mkdirs() }

fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "pdf" -> "application/pdf"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    "doc" -> "application/msword"; "odt" -> "application/vnd.oasis.opendocument.text"; "rtf" -> "application/rtf"
    "ppt" -> "application/vnd.ms-powerpoint"; "odp" -> "application/vnd.oasis.opendocument.presentation"
    "xls" -> "application/vnd.ms-excel"; "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
    "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "webp" -> "image/webp"; "heic" -> "image/heic"; "heif" -> "image/heif"
    "csv" -> "text/csv"; "md" -> "text/markdown"; "txt" -> "text/plain"
    else -> "application/octet-stream"
}

private fun filesUri() = android.provider.MediaStore.Files.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)

private fun Context.insertPending(name: String): Uri {
    val v = ContentValues().apply {
        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mimeFor(name))
        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, REL)
        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
    }
    return contentResolver.insert(filesUri(), v) ?: throw java.io.IOException("Can’t create a file in $REL")
}
private fun Context.finish(u: Uri) {
    contentResolver.update(u, ContentValues().apply { put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
}

/** Writes a new document to Documents/<APP_FOLDER>/ (visible in the Files app) and returns its content Uri. */
fun Context.saveToLibrary(name: String, write: (java.io.OutputStream) -> Unit): Uri {
    val u = insertPending(name)
    try { (contentResolver.openOutputStream(u, "w") ?: throw java.io.IOException("Can’t write $name")).use(write); finish(u) } catch (e: Throwable) { contentResolver.delete(u, null, null); throw e }
    return u
}

/** Moves a finished scratch file into Documents/<APP_FOLDER>/. */
fun Context.publish(file: File): Uri = saveToLibrary(file.name) { o -> file.inputStream().use { it.copyTo(o) } }.also { file.delete() }

fun isLibraryUri(u: String) = u.startsWith("content://media/")

/** Files this app saved in Documents/<APP_FOLDER>/ (an app can always list its own files, no permission needed). */
fun Context.libraryEntries(): List<DocEntry> {
    val base = filesUri(); val out = mutableListOf<DocEntry>()
    val cols = arrayOf(android.provider.MediaStore.MediaColumns._ID, android.provider.MediaStore.MediaColumns.DISPLAY_NAME, android.provider.MediaStore.MediaColumns.SIZE, android.provider.MediaStore.MediaColumns.DATE_MODIFIED)
    runCatching {
        contentResolver.query(base, cols, "${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(REL), "${android.provider.MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (Kind.ofName(name) == null) continue
                out += DocEntry(android.content.ContentUris.withAppendedId(base, c.getLong(0)).toString(), name, c.getLong(2), c.getLong(3) * 1000)
            }
        }
    }
    return out
}

fun uniqueFile(dir: File, name: String): File {
    var f = File(dir, name)
    if (!f.exists()) return f
    val base = name.substringBeforeLast('.', name)
    val ext = name.substringAfterLast('.', "")
    var i = 1
    while (f.exists()) { f = File(dir, if (ext.isEmpty()) "$base ($i)" else "$base ($i).$ext"); i++ }
    return f
}

fun Context.queryMeta(uri: Uri): Meta {
    if (uri.scheme == "file") {
        val f = File(uri.path ?: "")
        return Meta(f.name, f.length())
    }
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "document"
    var size = 0L
    try {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val s = c.getColumnIndex(OpenableColumns.SIZE)
                if (n >= 0) name = c.getString(n) ?: name
                if (s >= 0) size = c.getLong(s)
            }
        }
    } catch (_: Exception) {}
    return Meta(name, size)
}

/**
 * Which viewer a file opens in. Office files are recognised by their content ([Formats.detect]), so attachments without an extension,
 * "application/octet-stream" shares and mislabelled files still open in the right place; pictures and PDFs by name, then by content.
 */
fun Context.kindOf(uri: Uri): Kind {
    val name = queryMeta(uri).name
    val byName = Kind.ofName(name)
    if (byName == Kind.IMAGE) return byName
    val format = runCatching { `in`.visheshraghuvanshi.voffice.office.Formats.detect(this, uri, name) }.getOrNull()
    if (format == "image") return Kind.IMAGE
    if (format != null && (byName == null || format != "txt")) `in`.visheshraghuvanshi.voffice.office.Formats.kindOf(format)?.let { return it }
    byName?.let { return it }
    val t = contentResolver.getType(uri) ?: ""
    return when {
        t.contains("pdf") -> Kind.PDF
        t.startsWith("image/") -> Kind.IMAGE
        t.contains("wordprocessing") || t.contains("msword") || t.contains("opendocument.text") || t.contains("rtf") || t.startsWith("text/plain") || t.contains("markdown") -> Kind.DOC
        t.contains("presentation") || t.contains("powerpoint") -> Kind.SLIDES
        t.contains("spreadsheet") || t.contains("excel") || t.contains("csv") -> Kind.SHEET
        else -> Kind.PDF
    }
}


fun Context.shareUri(uri: Uri): Uri =
    if (uri.scheme == "file") FileProvider.getUriForFile(this, "$packageName.fileprovider", File(uri.path!!)) else uri

fun Context.share(uri: Uri) {
    val name = queryMeta(uri).name
    val mime = contentResolver.getType(shareUri(uri)) ?: mimeFor(name)
    val i = Intent(Intent.ACTION_SEND).apply {
        type = mime; putExtra(Intent.EXTRA_STREAM, shareUri(uri)); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(i, getString(R.string.share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun Context.copyTo(src: Uri, dst: Uri) {
    val i = contentResolver.openInputStream(src) ?: throw java.io.FileNotFoundException("Can’t open $src")
    i.use { val o = contentResolver.openOutputStream(dst, "wt") ?: throw java.io.FileNotFoundException("Can’t write $dst"); o.use { out -> it.copyTo(out) } }
}

fun Context.copyToCache(uri: Uri, name: String = "tmp_${System.nanoTime()}"): File {
    val f = File(cacheDir, name)
    val input = contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException("Can’t open $uri")
    try { input.use { i -> f.outputStream().use { o -> i.copyTo(o) } } } catch (e: Throwable) { f.delete(); throw e }
    return f
}

/**
 * Writes a document back to where it came from; returns false if the provider is read-only or writing failed.
 * The new content is serialised to a scratch file first, so a failure while encoding (or an exception in [write]) never leaves the
 * original truncated: the original is only opened for writing once the complete new file exists.
 */
fun Context.writeBack(uri: Uri, write: (java.io.OutputStream) -> Unit): Boolean {
    val tmp = File(cacheDir, "wb_${System.nanoTime()}")
    return try {
        tmp.outputStream().buffered().use(write)
        if (uri.scheme == "file") {
            val dst = File(uri.path!!)
            if (!tmp.renameTo(dst)) tmp.inputStream().use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
            true
        } else {
            val os = contentResolver.openOutputStream(uri, "wt") ?: return false
            os.use { o -> tmp.inputStream().use { it.copyTo(o) } }
            true
        }
    } catch (_: Exception) { false } finally { tmp.delete() }
}

fun niceSize(b: Long): String = when {
    b >= 1_048_576 -> "%.1f MB".format(b / 1_048_576.0)
    b >= 1024 -> "${b / 1024} KB"
    else -> "$b B"
}
fun niceDate(t: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t))

fun Context.saveImageToGallery(name: String, mime: String, write: (java.io.OutputStream) -> Unit) {
    val v = ContentValues().apply {
        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
        put(android.provider.MediaStore.Images.Media.MIME_TYPE, mime)
        put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/$APP_FOLDER")
        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)   // hidden from other apps until it is complete
    }
    val u = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
        ?: throw java.io.IOException("Can’t create $name in Pictures/$APP_FOLDER")
    try {
        (contentResolver.openOutputStream(u) ?: throw java.io.IOException("Can’t write $name")).use(write)
        finish(u)
    } catch (e: Throwable) { contentResolver.delete(u, null, null); throw e }
}

/**
 * "1-3,5,7-9" -> list of 0-based ranges (one per token); null when invalid. Also takes what people type: en / em dashes
 * ("1–3", as keyboards autocorrect), spaces or semicolons between pages, and open ends ("5-" to the last page, "-3" from the first).
 */
fun parseRanges(spec: String, n: Int): List<IntRange>? {
    val out = mutableListOf<IntRange>()
    val norm = spec.replace('\u2013', '-').replace('\u2014', '-').replace('\u2212', '-').replace(Regex("\\s*-\\s*"), "-")
    for (tok in norm.split(',', ';', ' ', '\n', '\t').map { it.trim() }.filter { it.isNotEmpty() }) {
        val p = tok.split('-')
        if (p.size > 2) return null
        val a = if (p.size == 2 && p[0].isEmpty()) 1 else p[0].toIntOrNull() ?: return null
        val b = if (p.size == 1) a else if (p[1].isEmpty()) n else p[1].toIntOrNull() ?: return null
        if (a < 1 || b < a || b > n) return null
        out += (a - 1)..(b - 1)
    }
    return out.ifEmpty { null }
}

/**
 * What to tell someone whose file would not open: plain words instead of an exception's text. A file that was deleted or that the
 * app may no longer read is also taken off Recent, so the dead entry does not keep failing. [fallback] covers everything else.
 */
suspend fun Context.openFailure(uri: android.net.Uri, e: Throwable, fallback: String): String {
    val gone = e is java.io.FileNotFoundException || e is SecurityException
    if (gone) runCatching { prefs.removeRecent(uri.toString()) }
    val msg = e.message
    return when {
        e is java.io.FileNotFoundException -> getString(R.string.file_moved_or_deleted)
        e is SecurityException -> getString(R.string.file_access_lost)
        e is OutOfMemoryError -> getString(R.string.file_too_big_for_device)
        msg.isNullOrBlank() || msg.length > 200 || Regex("""Exception|Error:|ENOENT|EACCES|/storage/|content://|\bat [a-z]+\.""").containsMatchIn(msg) -> fallback
        else -> msg
    }
}

/** A file name every storage provider accepts: no path separators, reserved characters or trailing dots and spaces. */
fun cleanFileName(s: String): String = s.trim().replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trimEnd('.', ' ').take(200)

/** Whether the file can be renamed from here: files in the app's folder, local files, and documents whose provider allows it. */
fun Context.canRename(uri: Uri): Boolean = when {
    uri.scheme == "file" || isLibraryUri(uri.toString()) -> true
    android.provider.DocumentsContract.isDocumentUri(this, uri) -> runCatching {
        contentResolver.query(uri, arrayOf(android.provider.DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { c ->
            c.moveToFirst() && (c.getInt(0) and android.provider.DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0
        } ?: false
    }.getOrDefault(false)
    else -> false
}

/** Renames the file to [name] (extension included) and returns its address afterwards, which may differ; null when it failed. */
fun Context.renameDoc(uri: Uri, name: String): Uri? = runCatching {
    when {
        uri.scheme == "file" -> { val f = File(uri.path!!); val t = File(f.parentFile, name); if (t.exists() || !f.renameTo(t)) null else Uri.fromFile(t) }
        isLibraryUri(uri.toString()) -> uri.takeIf { contentResolver.update(it, ContentValues().apply { put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name) }, null, null) > 0 }
        else -> android.provider.DocumentsContract.renameDocument(contentResolver, uri, name)?.also { persistRead(it) }
    }
}.getOrNull()
