package `in`.visheshraghuvanshi.documents.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import java.io.Closeable
import java.io.File

class PasswordRequired : Exception("password required")
class WrongPassword : Exception("wrong password")

data class OutlineItem(val title: String, val page: Int, val level: Int)

/** Page renderer on top of android.graphics.pdf.PdfRenderer (fully on-device). */
class PdfSource private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    /** The URI the pages were read from (the original, or a decrypted cache copy). */
    val effectiveUri: Uri,
) : Closeable {
    val pageCount: Int = renderer.pageCount
    private val lock = Any()
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Set under [lock] by [close]; work that arrives later is cancelled instead of touching a closed renderer. */
    private var closed = false
    private fun checkOpen() { if (closed) throw kotlinx.coroutines.CancellationException("PDF closed") }

    fun ratio(i: Int): Float = synchronized(lock) {
        checkOpen()
        renderer.openPage(i).use { it.width.toFloat() / it.height }
    }

    fun render(i: Int, widthPx: Int): Bitmap {
        val key = "$i@$widthPx"
        cache.get(key)?.let { return it }
        val bmp = synchronized(lock) {
            checkOpen()
            renderer.openPage(i).use { p ->
                val h = (widthPx * p.height.toFloat() / p.width).toInt().coerceAtLeast(1)
                Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(Color.WHITE)
                    p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
        cache.put(key, bmp)
        return bmp
    }

    /**
     * Closes the renderer. Takes the same lock as rendering, so a screen that leaves while a page is being drawn on a background thread
     * waits for that page instead of closing the renderer under it; later calls end with a CancellationException, which coroutines ignore.
     */
    override fun close() = synchronized(lock) {
        if (closed) return@synchronized
        closed = true
        runCatching { renderer.close() }; runCatching { pfd.close() }
        cache.evictAll()
    }

    companion object {
        fun open(ctx: Context, uri: Uri, password: String? = null): PdfSource {
            var target = uri
            if (password != null) target = Uri.fromFile(decrypt(ctx, uri, password))
            return try {
                build(ctx, target)
            } catch (e: SecurityException) {
                throw PasswordRequired()
            } catch (e: java.io.IOException) {
                // some providers hand out non-seekable descriptors: work on a cache copy
                build(ctx, Uri.fromFile(ctx.copyToCache(uri)))
            }
        }

        private fun build(ctx: Context, uri: Uri): PdfSource {
            val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: throw java.io.IOException("cannot open")
            return try { PdfSource(pfd, PdfRenderer(pfd), uri) } catch (e: Exception) { pfd.close(); throw e }
        }

        private fun decrypt(ctx: Context, uri: Uri, pw: String): File {
            val out = File(ctx.cacheDir, "dec_${System.nanoTime()}.pdf")
            val tmp = ctx.copyToCache(uri)
            try {
                RustPdf.unlock(tmp.path, pw, out.path)
            } catch (e: Exception) {
                out.delete()
                throw if (e.message?.contains("Incorrect password", ignoreCase = true) == true) WrongPassword() else e
            } finally { tmp.delete() }
            return out
        }

        private val thumbs = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }

        fun thumbnail(ctx: Context, uri: Uri, page: Int = 0, width: Int = 240): Bitmap? {
            val key = "$uri#$page@$width"
            thumbs.get(key)?.let { return it }
            return try {
                open(ctx, uri).use { s -> s.render(page, width).also { thumbs.put(key, it) } }
            } catch (_: Throwable) { null }
        }
    }
}

fun Context.pdfPageCount(uri: Uri, password: String? = null): Int = PdfSource.open(this, uri, password).use { it.pageCount }

/** Bookmarks (outline) of a PDF, flattened with depth; empty when there are none or the file cannot be read. */
fun Context.pdfOutline(uri: Uri): List<OutlineItem> {
    val tmp = copyToCache(uri)
    return try { RustPdf.outline(tmp.path) } catch (_: Throwable) { emptyList() } finally { tmp.delete() }
}

/** A match rectangle in page space, 0..1, origin top-left. */
data class NRect(val l: Float, val t: Float, val r: Float, val b: Float)

/** page index -> highlight rectangles, for every page that contains [q]. */
fun Context.pdfSearchHits(uri: Uri, q: String): Map<Int, List<NRect>> {
    if (q.isBlank()) return emptyMap()
    val tmp = copyToCache(uri)
    return try { RustPdf.search(tmp.path, q.trim()) } finally { tmp.delete() }
}
