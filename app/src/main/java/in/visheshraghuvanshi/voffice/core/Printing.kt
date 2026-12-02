package `in`.visheshraghuvanshi.voffice.core

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Printing through Android's print system (the system dialog picks a printer, or "Save as PDF"). Everything prints as a PDF: PDFs
 * as they are, documents, sheets and decks through their PDF export. [ctx] must be an Activity.
 */
object Printing {
    /** Prints a PDF file; it is read when the print system asks for it, so it must stay until printing ends (cache files do). */
    fun pdf(ctx: Context, file: File, jobName: String) {
        val pm = ctx.getSystemService(PrintManager::class.java) ?: return
        pm.print(jobName, object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, cb: LayoutResultCallback, extras: Bundle?) {
                if (cancel.isCanceled) { cb.onLayoutCancelled(); return }
                cb.onLayoutFinished(PrintDocumentInfo.Builder(jobName).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new)
            }
            override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal, cb: WriteResultCallback) {
                try {
                    file.inputStream().use { i -> FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) } }
                    if (cancel.isCanceled) cb.onWriteCancelled() else cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) { cb.onWriteFailed(e.message) }
            }
        }, PrintAttributes.Builder().build())
    }

    /** Writes a PDF with [write] into the cache (off the main thread is up to the caller) and returns it for [pdf]. */
    fun render(ctx: Context, name: String, write: (OutputStream) -> Unit): File {
        val dir = File(ctx.cacheDir, "print").apply { mkdirs(); listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() } }
        val f = File(dir, name.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").ifBlank { "print" } + ".pdf")
        f.outputStream().use(write)
        return f
    }
}
