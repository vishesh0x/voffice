package `in`.visheshraghuvanshi.documents.ui

import androidx.compose.foundation.background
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
import `in`.visheshraghuvanshi.documents.office.DocLooks
import `in`.visheshraghuvanshi.documents.office.DocModel
import `in`.visheshraghuvanshi.documents.office.Look
import `in`.visheshraghuvanshi.documents.office.Para
import `in`.visheshraghuvanshi.documents.office.Run

/** The page a document is drawn on: its looks, [scale] (dp and sp per point) and the page margins on screen. */
class DocRender(val looks: DocLooks, val scale: Float, val marginL: Dp, val marginR: Dp, val marginT: Dp, val marginB: Dp)

val LocalDocRender = staticCompositionLocalOf { DocRender(DocLooks.Default, 1.4f, 24.dp, 24.dp, 24.dp, 24.dp) }

/** Pages are paper: white, with the document's own (black by default) ink, whatever the app theme. */
val PaperColor = Color.White
val InkColor = Color(0xFF000000)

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
fun runSpan(run: Run, r: DocRender): SpanStyle? {
    if (!(run.b || run.i || run.u || run.strike || run.size > 0f || run.color != 0 || run.font != null)) return null
    val deco = listOfNotNull(if (run.u) TextDecoration.Underline else null, if (run.strike) TextDecoration.LineThrough else null)
    return SpanStyle(
        fontWeight = if (run.b) FontWeight.Bold else null, fontStyle = if (run.i) FontStyle.Italic else null,
        textDecoration = if (deco.isEmpty()) null else TextDecoration.combine(deco),
        fontSize = if (run.size > 0f) (run.size * r.scale).sp else androidx.compose.ui.unit.TextUnit.Unspecified,
        color = if (run.color != 0) Color(run.color) else Color.Unspecified,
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
