package `in`.visheshraghuvanshi.voffice.office

import android.content.Context
import android.net.Uri
import `in`.visheshraghuvanshi.voffice.core.Kind

// Android entry points of [Formats]: files arrive as content URIs.

private fun Context.openOrThrow(uri: Uri) = contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException("Can’t open this file")

fun Formats.detect(ctx: Context, uri: Uri, name: String): String = detect(name) { ctx.contentResolver.openInputStream(uri) }
fun Formats.readDoc(ctx: Context, uri: Uri, name: String): DocModel = readDoc(ctx, uri, name, detect(ctx, uri, name))
fun Formats.readDoc(ctx: Context, uri: Uri, @Suppress("UNUSED_PARAMETER") name: String, format: String, rejectChanges: Boolean = false, keepChanges: Boolean = false): DocModel =
    readDoc(ctx.openOrThrow(uri), format, rejectChanges, keepChanges)
fun Formats.readSheet(ctx: Context, uri: Uri, name: String): Workbook = readSheet(ctx, uri, name, detect(ctx, uri, name))
fun Formats.readSheet(ctx: Context, uri: Uri, @Suppress("UNUSED_PARAMETER") name: String, format: String): Workbook = readSheet(ctx.openOrThrow(uri), format)

/** The document family of a detected format. */
fun Formats.kindOf(format: String): Kind? = when (format) {
    "pdf" -> Kind.PDF
    "docx", "doc", "odt", "rtf", "txt", "md" -> Kind.DOC
    "pptx", "ppt", "odp" -> Kind.SLIDES
    "xlsx", "xls", "ods", "csv" -> Kind.SHEET
    else -> null
}
