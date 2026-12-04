package `in`.visheshraghuvanshi.voffice.core

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Unsaved work kept in app-private storage. When an editor goes to the background with changes, it writes a draft here; Android may
 * then stop the app to free memory, and the next time the same file (or a new blank document) is opened the draft is offered back.
 * A draft is removed once the document is saved or the changes are discarded. Nothing here leaves the device.
 */
object Drafts {
    private fun dir(ctx: Context) = File(ctx.filesDir, "drafts").apply { mkdirs() }

    /** One draft per file; one for a new, never-saved document of each kind ([ext]). */
    fun key(uri: Uri?, ext: String): String =
        if (uri == null) "new-$ext" else MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray()).take(12).joinToString("") { "%02x".format(it) } + "-$ext"

    fun file(ctx: Context, key: String): File = File(dir(ctx), key.substringBeforeLast('-') + "." + key.substringAfterLast('-'))

    /** The draft for [key] when there is one, with the time it was written. */
    fun find(ctx: Context, key: String): File? = file(ctx, key).takeIf { it.isFile && it.length() > 0 }

    /** Writes a draft atomically (to a temporary file, then renamed), so a draft is never half-written. */
    fun save(ctx: Context, key: String, write: (OutputStream) -> Unit) {
        val f = file(ctx, key); val tmp = File(f.parentFile, f.name + ".tmp")
        runCatching { tmp.outputStream().use(write); if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) } }.onFailure { tmp.delete() }
    }

    fun clear(ctx: Context, key: String) { file(ctx, key).delete() }
}
