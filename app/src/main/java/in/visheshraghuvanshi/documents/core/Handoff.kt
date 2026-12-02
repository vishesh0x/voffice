package `in`.visheshraghuvanshi.documents.core

import `in`.visheshraghuvanshi.documents.office.readUpTo

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import android.util.Base64

/**
 * Android 17 "Continue On" support. The open document publishes its position here; MainActivity hands it to
 * the system. Extras must stay < 50 KB and carry no secrets, so small documents (<= ~28 KB) travel inside the
 * handoff; larger ones hand over only the position and the receiving device asks you to open the file.
 */
object Handoff {
    private const val MAX = 28_000
    @Volatile private var uri: Uri? = null
    @Volatile private var name = ""
    @Volatile private var kind = Kind.PDF
    @Volatile private var pos = 0
    @Volatile private var pos2 = 0
    @Volatile private var pending: Pair<Int, Int>? = null

    fun publish(u: Uri, n: String, k: Kind, p: Int, p2: Int = 0) { uri = u; name = n; kind = k; pos = p; pos2 = p2 }
    fun clear(u: Uri?) { if (uri == u) uri = null }
    fun takePending(): Pair<Int, Int>? = pending.also { pending = null }

    fun bundle(ctx: Context): PersistableBundle {
        val b = PersistableBundle()
        val u = uri ?: return b
        b.putString("h_name", name); b.putString("h_kind", kind.name); b.putInt("h_pos", pos); b.putInt("h_pos2", pos2)
        runCatching {
            ctx.contentResolver.openInputStream(u)?.use { i ->
                val bytes = i.readUpTo(MAX + 1)
                if (bytes.size <= MAX) b.putString("h_data", Base64.encodeToString(bytes, Base64.NO_WRAP))
            }
        }
        return b
    }

    data class Incoming(val name: String, val position: Int, val file: Uri?)

    /** Materialises an incoming handoff (if any) into the library. */
    fun receive(ctx: Context, i: Intent?): Incoming? {
        val n = i?.getStringExtra("h_name") ?: return null
        val p = i.getIntExtra("h_pos", 0); val p2 = i.getIntExtra("h_pos2", 0)
        val data = i.getStringExtra("h_data")
        if (data == null) return Incoming(n, p, null)
        val bytes = Base64.decode(data, Base64.NO_WRAP)
        val u = ctx.saveToLibrary(n.replace('/', '-')) { it.write(bytes) }
        pending = p to p2
        return Incoming(n, p, u)
    }
}
