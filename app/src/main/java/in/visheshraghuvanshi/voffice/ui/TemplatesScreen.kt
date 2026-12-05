package `in`.visheshraghuvanshi.voffice.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.core.Kind
import `in`.visheshraghuvanshi.voffice.office.BThemes
import `in`.visheshraghuvanshi.voffice.office.Docx
import `in`.visheshraghuvanshi.voffice.office.SheetRender
import `in`.visheshraghuvanshi.voffice.office.Templates
import `in`.visheshraghuvanshi.voffice.office.Pptx
import `in`.visheshraghuvanshi.voffice.office.draw
import `in`.visheshraghuvanshi.voffice.office.layoutPages
import `in`.visheshraghuvanshi.voffice.office.outlineToDeck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** (name, description) string of each shipped template; listed here so release builds keep them (no lookup by name). */
private val TEMPLATE_TEXT: Map<String, Pair<Int, Int>> = mapOf(
    "doc/letter" to (R.string.tpl_doc_letter to R.string.tpl_doc_letter_sub), "doc/resume" to (R.string.tpl_doc_resume to R.string.tpl_doc_resume_sub),
    "doc/meeting" to (R.string.tpl_doc_meeting to R.string.tpl_doc_meeting_sub), "doc/report" to (R.string.tpl_doc_report to R.string.tpl_doc_report_sub),
    "doc/proposal" to (R.string.tpl_doc_proposal to R.string.tpl_doc_proposal_sub),
    "sheet/budget" to (R.string.tpl_sheet_budget to R.string.tpl_sheet_budget_sub), "sheet/invoice" to (R.string.tpl_sheet_invoice to R.string.tpl_sheet_invoice_sub),
    "sheet/tasks" to (R.string.tpl_sheet_tasks to R.string.tpl_sheet_tasks_sub), "sheet/grades" to (R.string.tpl_sheet_grades to R.string.tpl_sheet_grades_sub),
    "sheet/expenses" to (R.string.tpl_sheet_expenses to R.string.tpl_sheet_expenses_sub),
    "deck/pitch" to (R.string.tpl_deck_pitch to R.string.tpl_deck_pitch_sub), "deck/update" to (R.string.tpl_deck_update to R.string.tpl_deck_update_sub),
    "deck/lesson" to (R.string.tpl_deck_lesson to R.string.tpl_deck_lesson_sub), "deck/event" to (R.string.tpl_deck_event to R.string.tpl_deck_event_sub),
)
private fun key(kind: Kind, id: String) = (when (kind) { Kind.SLIDES -> "deck"; Kind.SHEET -> "sheet"; else -> "doc" }) + "/" + id

/** Translated name of a template. */
fun templateName(ctx: Context, kind: Kind, id: String): String =
    if (id == "blank") ctx.getString(R.string.template_blank) else TEMPLATE_TEXT[key(kind, id)]?.let { ctx.getString(it.first) } ?: id

private fun templateSub(ctx: Context, kind: Kind, id: String): String =
    if (id == "blank") ctx.getString(R.string.template_blank_sub) else TEMPLATE_TEXT[key(kind, id)]?.let { ctx.getString(it.second) } ?: ""

/** First page (documents), the top-left of the first page (sheets) or the first slide, drawn by the same renderers as the editors. */
private fun preview(kind: Kind, id: String, w: Int): Bitmap? = runCatching {
    when (kind) {
        Kind.SLIDES -> {
            val (o, t) = Templates.deck(id); val d = outlineToDeck(o, BThemes[t]); val h = (w * d.hPt / d.wPt).toInt()
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Pptx.draw(Canvas(it), d.slides[0], w.toFloat(), h.toFloat(), d.wPt) }
        }
        Kind.SHEET -> {
            val s = Templates.sheet(id).sheets[0]; val (pw, ph) = SheetRender.pageSize
            // the grid's top-left corner, at a readable scale
            val h = (w * 0.75f).toInt(); val k = w / (pw * 0.62f)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
            var first = true; val spare = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            SheetRender.layoutPages(s, begin = { if (first) { first = false; Canvas(out).also { c -> c.scale(k, k); c.translate(-14f, -14f) } } else Canvas(spare) }, end = {})
            out
        }
        else -> {
            val m = Templates.doc(id); val pg = m.looks.page; val h = (w * pg.hPt / pg.wPt).toInt(); val k = w / pg.wPt
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
            var first = true; val spare = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            Docx.layoutPages(m, begin = { if (first) { first = false; Canvas(out).also { c -> c.scale(k, k) } } else Canvas(spare) }, end = {})
            out
        }
    }
}.getOrNull()

/** Template gallery for a new document, sheet or presentation: a card per template with a picture of how it starts. */
@Composable
fun TemplatesScreen(kind: Kind, onBack: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val ids = when (kind) { Kind.SLIDES -> Templates.deckIds; Kind.SHEET -> Templates.sheetIds; else -> Templates.docIds }
    val st = kind.style()
    Scaffold(topBar = {
        TopAppBar(navigationIcon = { ExIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
            title = { Text(stringResource(R.string.choose_template), style = MaterialTheme.typography.headlineSmall) })
    }) { pad ->
        LazyVerticalGrid(GridCells.Adaptive(if (kind == Kind.SLIDES) 220.dp else 160.dp), Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(ids, key = { it }) { id ->
                val name = remember(id) { templateName(ctx, kind, id) }; val sub = remember(id) { templateSub(ctx, kind, id) }
                Surface(onClick = { onPick(id) }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val ratio = when (kind) { Kind.SLIDES -> 16f / 9f; Kind.SHEET -> 4f / 3f; else -> 0.707f }
                        Box(Modifier.fillMaxWidth().aspectRatio(ratio).padding(bottom = 6.dp).clip(MaterialTheme.shapes.small)
                            .background(if (id == "blank") MaterialTheme.colorScheme.surfaceContainer else androidx.compose.ui.graphics.Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
                            if (id == "blank") Box(Modifier.size(52.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.icon).border(1.dp, st.accent, `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.icon), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Add, null, tint = st.accent, modifier = Modifier.size(26.dp))
                            }
                            else {
                                val bmp by produceState<Bitmap?>(null, id) { value = withContext(Dispatchers.Default) { preview(kind, id, 520) } }
                                bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter) }
                            }
                        }
                        Text(name, style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp), overflow = TextOverflow.Ellipsis)
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp))
                    }
                }
            }
        }
    }
}
