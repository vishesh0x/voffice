package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.isSpecified
import `in`.visheshraghuvanshi.voffice.office.DocLooks
import `in`.visheshraghuvanshi.voffice.office.DocModel
import `in`.visheshraghuvanshi.voffice.office.Look
import `in`.visheshraghuvanshi.voffice.office.Para
import `in`.visheshraghuvanshi.voffice.office.Run

/** The page a document is drawn on: its looks, [scale] (dp and sp per point) and the page margins on screen. */
class DocRender(val looks: DocLooks, val scale: Float, val marginL: Dp, val marginR: Dp, val marginT: Dp, val marginB: Dp)

val LocalDocRender = staticCompositionLocalOf { DocRender(DocLooks.Default, 1.4f, 24.dp, 24.dp, 24.dp, 24.dp) }

/** Pages are paper: white, with the document's own (black by default) ink, whatever the app theme. */
val PaperColor = Color.White
val InkColor = Color(0xFF000000)
/** The editor's own marks on the page (cursor, selected picture): the app's document ink, fixed because the page is always white. */
val PageAccent = Color(0xFF2B5BA6)

fun fontFamilyOf(name: String?): FontFamily = when (DocLooks.family(name)) { 1 -> FontFamily.Serif; 2 -> FontFamily.Monospace; else -> FontFamily.SansSerif }

/** The text style of a paragraph from its look (and its own direct spacing / alignment). */
fun docTextStyle(look: Look, p: Para?, r: DocRender): TextStyle {
    val size = look.sizePt * r.scale
    val line = p?.line ?: look.line
    return TextStyle(
        fontFamily = fontFamilyOf(look.font), fontSize = size.sp,
        fontWeight = if (look.bold) FontWeight.Bold else if (DocLooks.isLight(look.font)) FontWeight.Light else FontWeight.Normal,
        fontStyle = if (look.italic) FontStyle.Italic else FontStyle.Normal,
        color = if (look.color != 0) Color(look.color) else InkColor,
        // Word's single line is about 1.17 em for most fonts.
        lineHeight = (size * line * 1.17f).sp,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        textAlign = when (p?.align ?: look.align) { 1 -> TextAlign.Center; 2 -> TextAlign.End; 3 -> TextAlign.Justify; else -> TextAlign.Start },
        textIndent = if (p != null && p.firstLine > 0f) TextIndent(firstLine = (p.firstLine * r.scale).sp) else null,
    )
}

/** Direct run formatting drawn over the paragraph style (null when the run has none). */
/** The colour of tracked insertions and deletions on the page. */
val RevisionColor = Color(0xFFB3261E)

fun runSpan(run: Run, r: DocRender): SpanStyle? {
    if (!run.formatted) return null
    // Tracked changes look as in Word: insertions underlined, deletions struck through, both in the reviewer colour.
    val deco = listOfNotNull(if (run.u || run.link != null || run.rev == 1) TextDecoration.Underline else null, if (run.strike || run.rev == 2) TextDecoration.LineThrough else null)
    val base = if (run.size > 0f) (run.size * r.scale).sp else androidx.compose.ui.unit.TextUnit.Unspecified
    return SpanStyle(
        fontWeight = if (run.b) FontWeight.Bold else null, fontStyle = if (run.i) FontStyle.Italic else null,
        textDecoration = if (deco.isEmpty()) null else TextDecoration.combine(deco),
        // Superscript and subscript sit above or below the line at about 60% of the size, as Word draws them.
        fontSize = if (run.va != 0) (if (base.isSpecified) base * 0.6f else 0.6.em) else base,
        baselineShift = when (run.va) { 1 -> androidx.compose.ui.text.style.BaselineShift.Superscript; 2 -> androidx.compose.ui.text.style.BaselineShift.Subscript; else -> null },
        color = if (run.rev != 0) RevisionColor else if (run.color != 0) Color(run.color) else if (run.link != null) Color(0xFF1155CC) else Color.Unspecified,
        background = if (run.hl != 0) Color(run.hl) else Color.Unspecified,
        fontFamily = run.font?.let { fontFamilyOf(it) },
    )
}

/**
 * Space above or below paragraph [i], as Word lays it out: the paragraph's own spacing or its style's, except that "contextual
 * spacing" styles (list items) leave no gap between neighbours of the same style.
 */
@Composable
fun spacing(m: DocModel, i: Int, top: Boolean): Dp {
    val r = LocalDocRender.current
    val p = m.paras[i]
    if (p.isBlock) return (6f * r.scale).dp
    val look = m.looks.of(p)
    val neighbour = m.paras.getOrNull(if (top) i - 1 else i + 1)
    if (look.contextual && neighbour != null && !neighbour.isBlock && (neighbour.styleId ?: neighbour.style.name) == (p.styleId ?: p.style.name)) return 0.dp
    val pt = if (top) (p.before ?: look.before) else (p.after ?: look.after)
    return (pt * r.scale).dp
}

/**
 * One block of the page: white paper with the page margins left and right, the page's top margin on the first block and bottom
 * margin on the last, and at a page break the bottom of one sheet, a gap showing the desk, and the top of the next.
 */
@Composable
fun PaperRow(first: Boolean, last: Boolean, pageBreak: Boolean, spaceTop: Dp, spaceBottom: Dp, indent: Float, content: @Composable () -> Unit) {
    val r = LocalDocRender.current
    Column(Modifier.fillMaxWidth()) {
        if (pageBreak) {
            Spacer(Modifier.fillMaxWidth().height(r.marginB).background(PaperColor))
            Spacer(Modifier.fillMaxWidth().height(16.dp))
            Spacer(Modifier.fillMaxWidth().height(r.marginT).background(PaperColor))
        }
        Box(Modifier.fillMaxWidth().background(PaperColor)
            .padding(start = r.marginL + (indent * r.scale).dp, end = r.marginR, top = spaceTop + if (first) r.marginT else 0.dp, bottom = spaceBottom + if (last) r.marginB else 0.dp)) {
            content()
        }
    }
}


/** A header or footer on the paper, as on every printed page ({PAGE} shown as 1); tap to edit. */
@Composable
fun HeaderFooterStrip(text: String, onEdit: () -> Unit) {
    val r = LocalDocRender.current
    androidx.compose.material3.Text(`in`.visheshraghuvanshi.voffice.office.Notes.fields(text, 1, 1),
        Modifier.fillMaxWidth().background(PaperColor).clickable(onClick = onEdit).padding(start = r.marginL, end = r.marginR, top = 10.dp, bottom = 10.dp),
        color = androidx.compose.ui.graphics.Color(0xFF6B6B6B), fontSize = (9f * r.scale).coerceAtLeast(11f).sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

/** The document's footnotes after its text: number, editable text, remove. */
@Composable
fun FootnotesBlock(m: `in`.visheshraghuvanshi.voffice.office.DocModel, onChange: () -> Unit) {
    val r = LocalDocRender.current
    val ink = androidx.compose.ui.graphics.Color(0xFF2B2B2B)
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().background(PaperColor).padding(start = r.marginL, end = r.marginR, top = 8.dp, bottom = r.marginB),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
        Spacer(Modifier.width(80.dp).height(1.dp).background(androidx.compose.ui.graphics.Color(0xFF9E9E9E)))
        m.footnotes.forEachIndexed { k, t ->
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.Top) {
                androidx.compose.material3.Text(`in`.visheshraghuvanshi.voffice.office.Notes.sup(k + 1), color = ink, fontSize = 13.sp)
                androidx.compose.foundation.text.BasicTextField(t, { v -> m.footnotes[k] = v; onChange() }, Modifier.weight(1f).padding(start = 4.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(color = ink, fontSize = (9f * r.scale).coerceAtLeast(13f).sp),
                    decorationBox = { inner -> if (t.isEmpty()) androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(`in`.visheshraghuvanshi.voffice.R.string.footnote_hint), color = androidx.compose.ui.graphics.Color(0xFF9E9E9E), fontSize = 13.sp); inner() })
                androidx.compose.material3.IconButton(onClick = { m.removeFootnote(k + 1); onChange() }, modifier = Modifier.size(32.dp)) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Close, androidx.compose.ui.res.stringResource(`in`.visheshraghuvanshi.voffice.R.string.remove_footnote, k + 1), Modifier.size(16.dp), tint = ink)
                }
            }
        }
    }
}
