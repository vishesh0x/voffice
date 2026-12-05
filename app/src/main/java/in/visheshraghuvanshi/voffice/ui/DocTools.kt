package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.graphicsLayer
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.office.DocModel
import `in`.visheshraghuvanshi.voffice.office.PStyle
import `in`.visheshraghuvanshi.voffice.office.Para
import `in`.visheshraghuvanshi.voffice.office.Run
import `in`.visheshraghuvanshi.voffice.office.Runs
import `in`.visheshraghuvanshi.voffice.office.TextCase
import `in`.visheshraghuvanshi.voffice.office.Docx
import `in`.visheshraghuvanshi.voffice.office.Html
import `in`.visheshraghuvanshi.voffice.office.exportPdf
import `in`.visheshraghuvanshi.voffice.office.Odf
import `in`.visheshraghuvanshi.voffice.office.Rtf
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import java.io.OutputStream
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Word's find bar: the matches are counted as you type, the arrows step through them (each one selected and scrolled to), and the
 * replace row replaces the current match or all of them. Match case and whole words narrow the search.
 */
@Composable
fun FindBar(m: DocModel, onJump: (para: Int, start: Int, end: Int) -> Unit, onChanged: () -> Unit, onClose: () -> Unit) {
    var find by remember { mutableStateOf("") }
    var rep by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    var whole by remember { mutableStateOf(false) }
    var showReplace by remember { mutableStateOf(false) }
    var at by remember { mutableIntStateOf(-1) }
    var ver by remember { mutableIntStateOf(0) }
    val hits = remember(find, matchCase, whole, ver, m.paras.map { it.runs }) { m.matches(find, matchCase, whole) }
    fun go(i: Int) { if (hits.isEmpty()) return; at = ((i % hits.size) + hits.size) % hits.size; val (p, s, e) = hits[at]; onJump(p, s, e) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(find, { find = it; at = -1 }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.find)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go(at + 1) }),
                    supportingText = { if (find.isNotEmpty()) Text(if (hits.isEmpty()) stringResource(R.string.no_matches) else if (at >= 0) stringResource(R.string.n_of_m_matches, at + 1, hits.size) else pluralStringResource(R.plurals.matches, hits.size, hits.size)) })
                ExIconButton(onClick = { go(at - 1) }, enabled = hits.isNotEmpty()) { Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.previous_match)) }
                ExIconButton(onClick = { go(at + 1) }, enabled = hits.isNotEmpty()) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.next_match)) }
                ExIconButton(onClick = onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.close)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(matchCase, { matchCase = !matchCase; at = -1 }, label = { Text(stringResource(R.string.match_case)) })
                FilterChip(whole, { whole = !whole; at = -1 }, label = { Text(stringResource(R.string.whole_words)) })
                FilterChip(showReplace, { showReplace = !showReplace }, label = { Text(stringResource(R.string.replace)) })
            }
            if (showReplace) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(rep, { rep = it }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.replace_with)) })
                ExTextButton(enabled = hits.isNotEmpty(), onClick = {
                    val i = at.coerceAtLeast(0); val (p, s, e) = hits[i]
                    m.replaceAt(p, s, e, rep); onChanged(); ver++
                    // Stay on the next match after the replaced one.
                    val next = m.matches(find, matchCase, whole).indexOfFirst { (pp, ss, _) -> pp > p || (pp == p && ss >= s + rep.length) }
                    if (next >= 0) { at = next; val (np, ns, ne) = m.matches(find, matchCase, whole)[next]; onJump(np, ns, ne) } else at = -1
                }) { Text(stringResource(R.string.replace)) }
                ExTextButton(enabled = hits.isNotEmpty(), onClick = { m.replaceAll(find, rep, matchCase, whole); onChanged(); ver++; at = -1 }) { Text(stringResource(R.string.replace_all)) }
            }
        }
    }
}

/** Characters people reach for most (punctuation, currency, maths, arrows, Greek, marks). */
private val Symbols = ("© ® ™ § ¶ † ‡ • · … – — ‘ ’ “ ” « » ¡ ¿ € £ ¥ ¢ ₹ ₩ ₽ ₺ ± × ÷ ≠ ≈ ≤ ≥ ∞ √ ∑ ∏ ∫ ∂ ∆ ∇ ∈ ∉ ∩ ∪ ⊂ ⊃ ∧ ∨ ¬ ∀ ∃ ° ′ ″ ‰ ½ ⅓ ¼ ¾ ¹ ² ³ " +
    "← → ↑ ↓ ↔ ⇐ ⇒ ⇔ ✓ ✗ ★ ☆ ♥ ♦ ♣ ♠ ☐ ☑ ■ □ ● ○ ▲ △ ▶ ◀ α β γ δ ε θ λ μ π σ τ φ ω Δ Σ Ω µ ¤ ¦ ¨ ß æ ø å ç ñ").split(' ')

@Composable
fun SymbolDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.symbol)) },
        text = {
            LazyVerticalGrid(GridCells.Adaptive(44.dp), Modifier.heightIn(max = 360.dp)) {
                items(Symbols) { c ->
                    Surface(onClick = { onPick(c) }, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(2.dp).size(44.dp)) {
                        Box(contentAlignment = Alignment.Center) { Text(c, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) }
                    }
                }
            }
        },
        confirmButton = { ExTextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } })
}

/** Today's date and the time in the formats Word offers (in the device's language). */
@Composable
fun DateTimeDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val now = remember { Date() }
    val loc = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val choices = remember(loc) {
        listOf(DateFormat.getDateInstance(DateFormat.FULL, loc), DateFormat.getDateInstance(DateFormat.LONG, loc), DateFormat.getDateInstance(DateFormat.MEDIUM, loc),
            DateFormat.getDateInstance(DateFormat.SHORT, loc), SimpleDateFormat("yyyy-MM-dd", Locale.ROOT), DateFormat.getTimeInstance(DateFormat.SHORT, loc),
            DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, loc)).map { it.format(now) }.distinct()
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.date_and_time)) },
        text = { Column { choices.forEach { c -> Surface(onClick = { onPick(c) }) { ListItem(headlineContent = { Text(c) }) } } } },
        confirmButton = { ExTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/**
 * Format painter: the first tap copies the format where the cursor is (character format, and the paragraph's style, alignment,
 * spacing and indent); the next tap paints it on the selection, or on the whole paragraph when nothing is selected.
 */
object FormatPainter {
    private class Copied(val run: Run, val style: PStyle, val styleId: String?, val align: Int, val before: Float?, val after: Float?, val line: Float?, val indent: Float)
    private var copied by mutableStateOf<Copied?>(null)
    val armed: Boolean get() = copied != null
    fun copy(p: Para) { copied = Copied(p.formatHere(), p.style, p.styleId, p.align, p.before, p.after, p.line, p.indent) }
    fun cancel() { copied = null }
    fun paint(p: Para) {
        val c = copied ?: return
        val fmt: (Run) -> Run = { r -> c.run.copy(text = r.text, link = r.link) }
        val a = minOf(p.sel.start, p.sel.end).coerceIn(0, p.text.length); val b = maxOf(p.sel.start, p.sel.end).coerceIn(0, p.text.length)
        if (a != b) p.runs = Runs.apply(p.runs, a, b, fmt)
        else {
            p.style = c.style; p.styleId = c.styleId; p.align = c.align; p.before = c.before; p.after = c.after; p.line = c.line; p.indent = c.indent
            p.runs = Runs.apply(p.runs, 0, p.text.length, fmt)
        }
        copied = null
    }
}

@Composable
fun ChangeCaseItems(onPick: (TextCase) -> Unit) {
    val labels = listOf(R.string.case_sentence, R.string.case_lower, R.string.case_upper, R.string.case_title, R.string.case_toggle)
    TextCase.entries.forEachIndexed { i, c ->
        androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(labels[i])) }, onClick = { onPick(c) })
    }
}

/** The formats a document can be saved as (a copy: the open file keeps its own format). */
enum class CopyFormat(val ext: String, val mime: String, val label: Int, val write: (DocModel, String, OutputStream) -> Unit) {
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", R.string.fmt_docx, { m, _, o -> Docx.write(m, o) }),
    ODT("odt", "application/vnd.oasis.opendocument.text", R.string.fmt_odt, { m, _, o -> Odf.writeOdt(m.accepted(), o) }),
    RTF("rtf", "application/rtf", R.string.fmt_rtf, { m, _, o -> o.write(Rtf.write(m.accepted()).toByteArray(Charsets.US_ASCII)) }),
    PDF("pdf", "application/pdf", R.string.fmt_pdf, { m, _, o -> Docx.exportPdf(m, o) }),
    HTML("html", "text/html", R.string.fmt_html, { m, t, o -> o.write(Html.write(m.accepted(), t).toByteArray()) }),
    MD("md", "text/markdown", R.string.fmt_md, { m, _, o -> o.write(Docx.toMarkdown(m.accepted()).toByteArray()) }),
    TXT("txt", "text/plain", R.string.fmt_txt, { m, _, o -> o.write(Docx.toPlain(m.accepted()).toByteArray()) }),
}

/** CreateDocument whose file type is chosen at launch: input is (mime type, suggested file name). */
object CreateTypedDocument : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>) =
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(input.first).putExtra(Intent.EXTRA_TITLE, input.second)
    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = if (resultCode == android.app.Activity.RESULT_OK) intent?.data else null
}

@Composable
fun SaveAsDialog(onPick: (CopyFormat) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.save_a_copy_as)) },
        text = { Column { CopyFormat.entries.forEach { f ->
            Surface(onClick = { onPick(f) }) { ListItem(headlineContent = { Text(stringResource(f.label)) }, supportingContent = { Text(".${f.ext}") }) }
        } } },
        confirmButton = { ExTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/**
 * Read aloud with the device's text-to-speech voice, paragraph by paragraph from where the cursor is. [at] is the paragraph
 * being read (the editor scrolls to it); pausing stops the voice and remembers the paragraph, so resuming starts it again.
 */
class ReadAloud(ctx: Context) {
    var at by mutableIntStateOf(-1); private set
    var playing by mutableStateOf(false); private set
    var unavailable by mutableStateOf(false); private set
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var ready = false
    private var queued: List<Pair<Int, String>> = emptyList()
    private var onDone: () -> Unit = {}
    private val tts: android.speech.tts.TextToSpeech = android.speech.tts.TextToSpeech(ctx.applicationContext) { status ->
        main.post {
            if (status == android.speech.tts.TextToSpeech.SUCCESS) { ready = true; if (playing) speakFrom(at.coerceAtLeast(0)) }
            else { unavailable = true; playing = false }
        }
    }.also { t ->
        t.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(id: String) { val i = id.substringBefore('.').toIntOrNull() ?: return; main.post { if (playing) at = i } }
            override fun onDone(id: String) { if (id == "end") main.post { playing = false; at = -1; onDone() } }
            @Deprecated("Deprecated in Java") override fun onError(id: String) { main.post { playing = false } }
        })
    }

    /** Paragraphs as (index, text); chunks longer than the engine's limit are split at sentence ends. */
    fun start(paras: List<Pair<Int, String>>, from: Int, done: () -> Unit) {
        queued = paras; onDone = done; at = from; playing = true; if (ready) speakFrom(from)
    }
    private fun speakFrom(from: Int) {
        tts.stop()
        val max = (android.speech.tts.TextToSpeech.getMaxSpeechInputLength() - 1).coerceAtLeast(200)
        var first = true
        for ((i, t) in queued) {
            if (i < from || t.isBlank()) continue
            chunks(t, max).forEachIndexed { k, c ->
                tts.speak(c, if (first) android.speech.tts.TextToSpeech.QUEUE_FLUSH else android.speech.tts.TextToSpeech.QUEUE_ADD, null, "$i.$k"); first = false
            }
        }
        tts.playSilentUtterance(1, if (first) android.speech.tts.TextToSpeech.QUEUE_FLUSH else android.speech.tts.TextToSpeech.QUEUE_ADD, "end")
    }
    fun pause() { playing = false; tts.stop() }
    fun resume() { if (at < 0) return; playing = true; if (ready) speakFrom(at) }
    fun stop() { playing = false; at = -1; tts.stop() }
    fun shutdown() { tts.stop(); tts.shutdown() }

    companion object {
        fun chunks(t: String, max: Int): List<String> {
            if (t.length <= max) return listOf(t)
            val out = ArrayList<String>(); var s = 0
            while (s < t.length) {
                var e = (s + max).coerceAtMost(t.length)
                if (e < t.length) { val cut = t.lastIndexOfAny(charArrayOf('.', '!', '?', '।', '\n'), e - 1); if (cut > s) e = cut + 1 else t.lastIndexOf(' ', e - 1).let { if (it > s) e = it + 1 } }
                out += t.substring(s, e); s = e
            }
            return out
        }
    }
}

@Composable
fun ReadAloudBar(r: ReadAloud, onClose: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(androidx.compose.material.icons.Icons.Rounded.RecordVoiceOver, null, Modifier.padding(end = 8.dp))
            Text(stringResource(if (r.unavailable) R.string.tts_unavailable else R.string.reading_aloud), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            if (!r.unavailable) ExIconButton(onClick = { if (r.playing) r.pause() else r.resume() }) {
                Icon(if (r.playing) androidx.compose.material.icons.Icons.Rounded.Pause else androidx.compose.material.icons.Icons.Rounded.PlayArrow, stringResource(if (r.playing) R.string.pause else R.string.resume))
            }
            ExIconButton(onClick = { r.stop(); onClose() }) { Icon(Icons.Rounded.Close, stringResource(R.string.stop_reading)) }
        }
    }
}

/** Watermark text drawn over the editor's page, the way it prints: large, faint, corner to corner. */
@Composable
fun WatermarkOverlay(text: String, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val angle = -Math.toDegrees(kotlin.math.atan2(maxHeight.value.coerceAtMost(maxWidth.value * 1.41f).toDouble(), maxWidth.value.toDouble())).toFloat()
        Text(text, Modifier.graphicsLayer { rotationZ = angle }.semantics { invisibleToUser() }, maxLines = 1, softWrap = false,
            color = androidx.compose.ui.graphics.Color(0x2A888888), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            fontSize = (maxWidth.value * 1.3f / text.length.coerceAtLeast(4)).coerceIn(28f, 140f).sp)
    }
}

/** Word's text watermark: a preset (DRAFT, CONFIDENTIAL…) or custom text; "No watermark" removes it. */
@Composable
fun WatermarkDialog(current: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var t by remember { mutableStateOf(current) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.watermark)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.wm_draft, R.string.wm_confidential, R.string.wm_sample, R.string.wm_do_not_copy, R.string.wm_urgent).forEach { id ->
                    val v = stringResource(id); FilterChip(selected = t == v, onClick = { t = v }, label = { Text(v) })
                }
            }
            OutlinedTextField(t, { t = it.replace("\n", " ").take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.watermark_text)) })
        } },
        confirmButton = { ExTextButton(onClick = { onDone(t.trim()) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { ExTextButton(onClick = { onDone("") }, enabled = current.isNotBlank() || t.isNotBlank()) { Text(stringResource(R.string.no_watermark)) } })
}
