package `in`.visheshraghuvanshi.voffice.core

import android.content.Context
import android.net.Uri
import android.util.LruCache
import `in`.visheshraghuvanshi.voffice.office.Formats
import `in`.visheshraghuvanshi.voffice.office.PlainText
import `in`.visheshraghuvanshi.voffice.office.detect

/**
 * Text of the files on Home, for searching inside them. Read once per file version (its address and last change) and kept in
 * memory; a file that cannot be read (moved, no permission, password) simply has no text.
 */
object ContentIndex {
    private const val MAX_TEXT = 2_000_000
    private val cache = object : LruCache<String, String>(32_000_000) { override fun sizeOf(key: String, value: String) = value.length * 2 }

    /** The text of [e]; reads the file the first time (call off the main thread). */
    fun textOf(ctx: Context, e: DocEntry): String {
        val key = "${e.uri}@${e.time}@${e.size}"
        cache.get(key)?.let { return it }
        val text = runCatching {
            val uri = Uri.parse(e.uri)
            val format = Formats.detect(ctx, uri, e.name)
            when (format) {
                "pdf" -> PdfOps.text(ctx, uri, null)
                "image" -> ""
                else -> ctx.contentResolver.openInputStream(uri)?.let { PlainText.of(it, format) } ?: ""
            }
        }.getOrDefault("").take(MAX_TEXT)
        cache.put(key, text)
        return text
    }
}
