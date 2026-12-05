package `in`.visheshraghuvanshi.voffice.ui

import android.content.Context
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.office.DocModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** A word the spell checker flagged in a paragraph: where it is and what it could be instead. */
data class Misspelling(val start: Int, val end: Int, val word: String, val suggestions: List<String>)

/**
 * Spelling with the device's spell checker (the one the keyboard uses, in the system language). Checks one text at a time;
 * [available] is false when the device has none, and then nothing is flagged.
 */
class Speller(ctx: Context) {
    private val lock = Mutex()
    private var pending: CompletableDeferred<Array<SentenceSuggestionsInfo>>? = null
    /** Words the person chose to ignore in this session. */
    val ignored = mutableSetOf<String>()
    private val cache = object : LinkedHashMap<String, List<Misspelling>>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<Misspelling>>) = size > 400
    }
    private val session: SpellCheckerSession? = runCatching {
        (ctx.getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE) as? TextServicesManager)?.newSpellCheckerSession(null, null, object : SpellCheckerSession.SpellCheckerSessionListener {
            override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) {}
            override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) { pending?.complete(results?.filterNotNull()?.toTypedArray() ?: emptyArray()) }
        }, true)
    }.getOrNull()
    val available get() = session != null

    /** The misspelt words of [text] (cached; ignored words left out). */
    suspend fun check(text: String): List<Misspelling> {
        val s = session ?: return emptyList()
        if (text.isBlank()) return emptyList()
        synchronized(cache) { cache[text] }?.let { return it.filter { m -> m.word !in ignored } }
        val res = lock.withLock {
            val d = CompletableDeferred<Array<SentenceSuggestionsInfo>>(); pending = d
            runCatching { s.getSentenceSuggestions(arrayOf(TextInfo(text.take(4000))), 5) }.onFailure { return@withLock null }
            withTimeoutOrNull(3000) { d.await() }
        } ?: return emptyList()
        val out = ArrayList<Misspelling>()
        for (info in res) for (i in 0 until info.suggestionsCount) {
            val si = info.getSuggestionsInfoAt(i) ?: continue
            if (si.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO == 0) continue
            val a = info.getOffsetAt(i); val b = a + info.getLengthAt(i)
            if (a < 0 || b > text.length || a >= b) continue
            out += Misspelling(a, b, text.substring(a, b), (0 until si.suggestionsCount.coerceAtLeast(0)).mapNotNull { si.getSuggestionAt(it) })
        }
        synchronized(cache) { cache[text] = out }
        return out.filter { it.word !in ignored }
    }

    fun close() { runCatching { session?.close() } }
}

val LocalSpeller = staticCompositionLocalOf<Speller?> { null }
/** Bumped when ignored words change, so paragraphs check again. */
val LocalSpellRound = androidx.compose.runtime.compositionLocalOf { 0 }

/** Red wavy lines under [ranges] of a laid-out text, as word processors mark spelling mistakes. */
fun DrawScope.drawSquiggles(layout: TextLayoutResult, ranges: List<Misspelling>, textLength: Int) {
    val amp = 1.5.dp.toPx(); val step = 3.dp.toPx(); val stroke = Stroke(width = 1.dp.toPx())
    for (m in ranges) {
        val a = m.start.coerceIn(0, textLength); val b = m.end.coerceIn(0, textLength); if (a >= b) continue
        val first = layout.getLineForOffset(a); val last = layout.getLineForOffset(b - 1)
        for (line in first..last) {
            val x0 = if (line == first) layout.getHorizontalPosition(a, true) else layout.getLineLeft(line)
            val x1 = if (line == last) layout.getHorizontalPosition(b, true) else layout.getLineRight(line)
            val left = minOf(x0, x1); val right = maxOf(x0, x1); if (right - left < 1f) continue
            val y = layout.getLineBaseline(line) + amp * 1.6f
            val path = Path().apply { moveTo(left, y); var x = left; var up = true; while (x < right) { x += step; lineTo(minOf(x, right), if (up) y - amp else y + amp); up = !up } }
            drawPath(path, RevisionColor, style = stroke)
        }
    }
}

/**
 * Word's Spelling pane: each misspelt word in the document in turn, with suggestions to change it everywhere, or Ignore.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpellingDialog(m: DocModel, speller: Speller, onChange: () -> Unit, onDismiss: () -> Unit) {
    var found by remember { mutableStateOf<List<Misspelling>?>(null) }
    var round by remember { mutableStateOf(0) }
    LaunchedEffect(round) {
        val all = LinkedHashMap<String, Misspelling>()
        for (p in m.paras) if (!p.isBlock) for (x in speller.check(p.text)) all.putIfAbsent(x.word, x)
        found = all.values.toList()
    }
    val cur = found?.firstOrNull()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.spelling)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    !speller.available -> Text(stringResource(R.string.no_spell_checker))
                    found == null -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { CircularProgressIndicator(); Text(stringResource(R.string.checking_spelling)) }
                    cur == null -> Text(stringResource(R.string.spelling_done))
                    else -> {
                        Text(stringResource(R.string.not_in_dictionary), style = MaterialTheme.typography.labelLarge)
                        Text(cur.word, style = MaterialTheme.typography.headlineSmall, color = RevisionColor)
                        if (cur.suggestions.isEmpty()) Text(stringResource(R.string.no_suggestions), style = MaterialTheme.typography.bodySmall)
                        else FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            cur.suggestions.forEach { sug -> AssistChip(onClick = {
                                // Change all: every whole-word occurrence, keeping each run's formatting.
                                m.replaceAll(cur.word, sug, matchCase = true, wholeWords = true); onChange()
                                found = found?.drop(1)
                            }, label = { Text(sug) }) }
                        }
                        Text(stringResource(R.string.spelling_left, found!!.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            if (cur != null) ExTextButton(onClick = { speller.ignored += cur.word; found = found?.drop(1); onChange() }) { Text(stringResource(R.string.ignore_all)) }
            else ExTextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
        },
        dismissButton = { if (cur != null) ExTextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } })
}
