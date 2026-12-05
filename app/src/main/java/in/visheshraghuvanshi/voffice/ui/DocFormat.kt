package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.foundation.BorderStroke
import `in`.visheshraghuvanshi.voffice.office.Docx
import `in`.visheshraghuvanshi.voffice.office.pagesOf
import `in`.visheshraghuvanshi.voffice.office.TableData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.rounded.FormatIndentIncrease
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FormatClear
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatAlignJustify
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.FormatPaint
import androidx.compose.material.icons.rounded.FormatLineSpacing
import androidx.compose.material.icons.rounded.FormatStrikethrough
import androidx.compose.material.icons.rounded.InsertLink
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Subscript
import androidx.compose.material.icons.rounded.Superscript
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.office.DocLooks
import `in`.visheshraghuvanshi.voffice.office.DocModel
import `in`.visheshraghuvanshi.voffice.office.Look
import `in`.visheshraghuvanshi.voffice.office.PStyle
import `in`.visheshraghuvanshi.voffice.office.PageSetup
import `in`.visheshraghuvanshi.voffice.office.Para
import `in`.visheshraghuvanshi.voffice.office.Run
import `in`.visheshraghuvanshi.voffice.office.Runs

/** Fonts offered in the font menu (the family each one draws with is in [DocLooks.family]). */
val DocFonts = listOf("Calibri", "Arial", "Helvetica", "Verdana", "Times New Roman", "Georgia", "Cambria", "Garamond", "Courier New", "Consolas")
/** Text colours: Word's standard palette row. */
val TextColors = listOf(0xFFC00000, 0xFFFF0000, 0xFFFFC000, 0xFF00B050, 0xFF0070C0, 0xFF002060, 0xFF7030A0, 0xFF7F7F7F).map { it.toInt() }
/** Highlighter colours (the ones Word's highlight menu has first). */
val HighlightColors = listOf(0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFFFF00FF, 0xFFFF9999).map { it.toInt() }

/**
 * The format panel above the editing toolbar: the font, size, colours and effects of the selected text (or of what is typed next
 * when nothing is selected), and the paragraph's indent, line spacing, spacing and page break. Its controls do not take focus
 * from the text, so the selection stays and the change shows at once.
 */
@Composable
fun FormatPanel(p: Para, look: Look, onChange: () -> Unit, onLink: () -> Unit, modifier: Modifier = Modifier, paragraphTools: Boolean = false) {
    val here = p.formatHere()
    fun set(f: (Run) -> Run) { p.format(f); onChange() }
    Surface(modifier.widthIn(max = 560.dp), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // Font, size and character effects
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                var fonts by remember { mutableStateOf(false) }
                Box {
                    val name = here.font ?: look.font
                    Surface(onClick = { fonts = true }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontFamily = fontFamilyOf(name), modifier = Modifier.widthIn(max = 120.dp)); Icon(Icons.Rounded.ArrowDropDown, stringResource(R.string.font))
                        }
                    }
                    DropdownMenu(fonts, { fonts = false }) {
                        DocFonts.forEach { f ->
                            DropdownMenuItem(text = { Text(f, fontFamily = fontFamilyOf(f)) }, trailingIcon = { if (f == name) Icon(Icons.Rounded.Check, null) },
                                onClick = { fonts = false; set { it.copy(font = f) } })
                        }
                    }
                }
                val size = if (here.size > 0f) here.size else look.sizePt
                ExIconButton(onClick = { set { it.copy(size = stepSize(size, -1)) } }) { Icon(Icons.Rounded.Remove, stringResource(R.string.smaller_text)) }
                Text(fmtNum(size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(36.dp).semantics { contentDescription = "${fmtNum(size)} pt" },
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                ExIconButton(onClick = { set { it.copy(size = stepSize(size, 1)) } }) { Icon(Icons.Rounded.Add, stringResource(R.string.larger_text)) }
                Divider()
                ExIconToggle(here.strike, { v -> set { it.copy(strike = v) } }) { Icon(Icons.Rounded.FormatStrikethrough, stringResource(R.string.strikethrough)) }
                ExIconToggle(here.va == 1, { v -> set { it.copy(va = if (v) 1 else 0) } }) { Icon(Icons.Rounded.Superscript, stringResource(R.string.superscript)) }
                ExIconToggle(here.va == 2, { v -> set { it.copy(va = if (v) 2 else 0) } }) { Icon(Icons.Rounded.Subscript, stringResource(R.string.subscript)) }
                ExIconToggle(here.link != null, { onLink() }) { Icon(Icons.Rounded.InsertLink, stringResource(R.string.link)) }
                ExIconButton(onClick = { set { it.plainFmt() } }) { Icon(Icons.Rounded.FormatClear, stringResource(R.string.clear_formatting)) }
                var cases by remember { mutableStateOf(false) }
                Box {
                    ExIconButton(onClick = { cases = true }) { Text("Aa", style = MaterialTheme.typography.titleMedium) }
                    DropdownMenu(cases, { cases = false }) {
                        ChangeCaseItems { c ->
                            cases = false
                            val n = p.text.length; var a = minOf(p.sel.start, p.sel.end).coerceIn(0, n); var b = maxOf(p.sel.start, p.sel.end).coerceIn(0, n)
                            if (a == b) { val w = `in`.visheshraghuvanshi.voffice.office.TextCase.wordAt(p.text, a); a = w.first; b = w.last + 1 }
                            if (a < b) { p.runs = `in`.visheshraghuvanshi.voffice.office.TextCase.change(p.runs, a, b, c); onChange() }
                        }
                    }
                }
                ExIconToggle(FormatPainter.armed, { if (FormatPainter.armed) { FormatPainter.paint(p); onChange() } else FormatPainter.copy(p) }) {
                    Icon(Icons.Rounded.FormatPaint, stringResource(if (FormatPainter.armed) R.string.paste_formatting else R.string.copy_formatting)) }
            }
            // Text colour and highlight
            Swatches(stringResource(R.string.text_color), TextColors, here.color, stringResource(R.string.automatic)) { c -> set { it.copy(color = c) } }
            Swatches(stringResource(R.string.highlight), HighlightColors, here.hl, stringResource(R.string.none)) { c -> set { it.copy(hl = c) } }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.outlineVariant)
            // Paragraph: indent, line spacing, space after, page break
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (paragraphTools) {
                    ExIconButton(onClick = { p.align = (p.align + 1) % 4; onChange() }) {
                        Icon(when (p.align) { 1 -> Icons.Rounded.FormatAlignCenter; 2 -> Icons.AutoMirrored.Rounded.FormatAlignRight; 3 -> Icons.Rounded.FormatAlignJustify; else -> Icons.AutoMirrored.Rounded.FormatAlignLeft }, stringResource(R.string.alignment)) }
                    ExIconToggle(p.style == PStyle.BULLET, { p.style = if (p.style == PStyle.BULLET) PStyle.BODY else PStyle.BULLET; onChange() }) { Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, stringResource(R.string.bulleted_list)) }
                    ExIconToggle(p.style == PStyle.NUMBER, { p.style = if (p.style == PStyle.NUMBER) PStyle.BODY else PStyle.NUMBER; onChange() }) { Icon(Icons.Rounded.FormatListNumbered, stringResource(R.string.style_numbered_list)) }
                    Divider()
                }
                // In a list, indent changes the list level (1. → a. → i.); elsewhere the paragraph's left indent.
                val inList = `in`.visheshraghuvanshi.voffice.office.DocLists.isList(p)
                ExIconButton(onClick = { if (inList) p.level = (p.level - 1).coerceAtLeast(0) else p.indent = (p.indent - 36f).coerceAtLeast(0f); onChange() }, enabled = if (inList) p.level > 0 else p.indent > 0f) {
                    Icon(Icons.AutoMirrored.Rounded.FormatIndentDecrease, stringResource(R.string.decrease_indent)) }
                ExIconButton(onClick = { if (inList) p.level = (p.level + 1).coerceAtMost(`in`.visheshraghuvanshi.voffice.office.DocLists.MAX) else p.indent = (p.indent + 36f).coerceAtMost(288f); onChange() }) {
                    Icon(Icons.AutoMirrored.Rounded.FormatIndentIncrease, stringResource(R.string.increase_indent)) }
                var spacing by remember { mutableStateOf(false) }
                Box {
                    ExIconButton(onClick = { spacing = true }) { Icon(Icons.Rounded.FormatLineSpacing, stringResource(R.string.line_spacing)) }
                    DropdownMenu(spacing, { spacing = false }) {
                        val line = p.line ?: look.line
                        listOf(1f, 1.15f, 1.5f, 2f).forEach { v ->
                            DropdownMenuItem(text = { Text(fmtNum(v)) }, trailingIcon = { if (kotlin.math.abs(line - v) < 0.03f) Icon(Icons.Rounded.Check, null) },
                                onClick = { spacing = false; p.line = v; onChange() })
                        }
                        HorizontalDivider()
                        val before = p.before ?: look.before; val after = p.after ?: look.after
                        DropdownMenuItem(text = { Text(stringResource(if (before > 0f) R.string.remove_space_before else R.string.add_space_before)) },
                            onClick = { spacing = false; p.before = if (before > 0f) 0f else 12f; onChange() })
                        DropdownMenuItem(text = { Text(stringResource(if (after > 0f) R.string.remove_space_after else R.string.add_space_after)) },
                            onClick = { spacing = false; p.after = if (after > 0f) 0f else 12f; onChange() })
                    }
                }
                Divider()
                androidx.compose.material3.FilterChip(p.pageBreak, { p.pageBreak = !p.pageBreak; onChange() }, label = { Text(stringResource(R.string.page_break_before)) })
            }
        }
    }
}

@Composable
private fun Divider() = Box(Modifier.padding(horizontal = 6.dp).size(1.dp, 24.dp).background(MaterialTheme.colorScheme.outlineVariant))

/** A row of colour swatches with a first "none" swatch; the current one has a ring. */
@Composable
private fun Swatches(label: String, colors: List<Int>, current: Int, noneLabel: String, onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp), maxLines = 2)
        (listOf(0) + colors).forEach { c ->
            val on = c == current
            Box(Modifier.size(36.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch).clickable(onClickLabel = label) { onPick(c) }
                .semantics { contentDescription = if (c == 0) noneLabel else "#%06X".format(c and 0xFFFFFF); selected = on }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(26.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch).background(if (c == 0) Color.White else Color(c))
                    .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch), contentAlignment = Alignment.Center) {
                    if (c == 0) Box(Modifier.size(18.dp, 2.dp).background(Color(0xFFD93025)))
                }
            }
        }
    }
}

/** Word's font size steps. */
private val Sizes = listOf(8f, 9f, 10f, 10.5f, 11f, 12f, 14f, 16f, 18f, 20f, 22f, 24f, 26f, 28f, 36f, 48f, 72f)
fun stepSize(cur: Float, dir: Int): Float =
    if (dir > 0) Sizes.firstOrNull { it > cur + 0.01f } ?: (cur + 12f).coerceAtMost(400f) else Sizes.lastOrNull { it < cur - 0.01f } ?: (cur - 1f).coerceAtLeast(1f)
private fun fmtNum(v: Float) = if (v == v.toInt().toFloat()) v.toInt().toString() else "%.2f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.')

/**
 * Adds or changes the link on the selection; with nothing selected, inserts [label] linked at the cursor. An empty address removes
 * the link.
 */
fun applyLink(p: Para, url: String, label: String) {
    val n = p.text.length; val a = minOf(p.sel.start, p.sel.end).coerceIn(0, n); val b = maxOf(p.sel.start, p.sel.end).coerceIn(0, n)
    val target = url.trim().ifEmpty { null }?.let { if (it.startsWith("#") || Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(it)) it else "https://$it" }
    if (a != b || target == null) { if (a != b) p.runs = Runs.apply(p.runs, a, b) { it.copy(link = target) } ; return }
    val text = label.ifBlank { url.trim() }
    p.runs = Runs.edit(p.runs, p.text.substring(0, a) + text + p.text.substring(a), Runs.formatAt(p.runs, a).copy(link = target))
    p.sel = androidx.compose.ui.text.TextRange(a + text.length)
}

@Composable
fun LinkDialog(p: Para, onDone: () -> Unit, onDismiss: () -> Unit) {
    val hasSel = p.sel.start != p.sel.end
    var url by remember { mutableStateOf(p.formatHere().link.orEmpty()) }
    var label by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.link)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!hasSel) OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.link_text)) })
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.link_address)) },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri))
        } },
        confirmButton = { ExTextButton(enabled = url.isNotBlank(), onClick = { applyLink(p, url, label); onDone() }) { Text(stringResource(R.string.ok)) } },
        dismissButton = {
            Row {
                if (p.formatHere().link != null && hasSel) ExTextButton(onClick = { applyLink(p, "", ""); onDone() }) { Text(stringResource(R.string.remove_link)) }
                ExTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        })
}

/** Paper sizes (points) offered in page setup. */
private val Papers = listOf("A4" to (595.3f to 841.9f), "Letter" to (612f to 792f), "Legal" to (612f to 1008f), "A5" to (419.5f to 595.3f))
/** Margin presets: Word's Normal (1"), Narrow (0.5"), Moderate and Wide. */
private val MarginPresets = listOf(72f to 72f, 36f to 36f, 54f to 72f, 144f to 72f)

@Composable
fun PageSetupDialog(m: DocModel, onDone: () -> Unit, onDismiss: () -> Unit) {
    val page = m.looks.page
    val land = page.wPt > page.hPt
    val short = minOf(page.wPt, page.hPt); val long = maxOf(page.wPt, page.hPt)
    var paper by remember { mutableIntStateOf(Papers.indexOfFirst { kotlin.math.abs(it.second.first - short) < 3f && kotlin.math.abs(it.second.second - long) < 3f }.coerceAtLeast(0)) }
    var orient by remember { mutableIntStateOf(if (land) 1 else 0) }
    var cols by remember { mutableIntStateOf(page.cols.coerceIn(1, 3) - 1) }
    var margins by remember { mutableIntStateOf(MarginPresets.indexOfFirst { kotlin.math.abs(it.first - page.left) < 2f && kotlin.math.abs(it.second - page.top) < 2f }.let { if (it < 0) 0 else it }) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.page_setup)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.paper_size), style = MaterialTheme.typography.labelLarge)
            ConnectedChoice(Papers.map { it.first }, paper, { paper = it })
            Text(stringResource(R.string.orientation), style = MaterialTheme.typography.labelLarge)
            ConnectedChoice(listOf(stringResource(R.string.portrait), stringResource(R.string.landscape)), orient, { orient = it })
            Text(stringResource(R.string.margins), style = MaterialTheme.typography.labelLarge)
            ConnectedChoice(listOf(stringResource(R.string.margins_normal), stringResource(R.string.margins_narrow), stringResource(R.string.margins_moderate), stringResource(R.string.margins_wide)), margins, { margins = it })
            Text(stringResource(R.string.columns), style = MaterialTheme.typography.labelLarge)
            ConnectedChoice(listOf("1", "2", "3"), cols, { cols = it })
        } },
        confirmButton = { ExTextButton(onClick = {
            val (w, h) = Papers[paper].second; val (side, tb) = MarginPresets[margins]
            val np = (if (orient == 1) PageSetup(h, w, side, side, tb, tb) else PageSetup(w, h, side, side, tb, tb)).copy(cols = cols + 1, colGap = page.colGap)
            m.looks = DocLooks(m.looks.byStyle, m.looks.byId, np); onDone()
        }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { ExTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/** Word, character and paragraph counts of the document (body text and tables). */
data class Counts(val words: Int, val chars: Int, val charsNoSpaces: Int, val paras: Int)
fun countWords(m: DocModel): Counts {
    val texts = m.paras.flatMap { p -> p.table?.cells?.flatten() ?: listOf(p.text) }.filter { it.isNotBlank() }
    val words = texts.sumOf { t -> t.split(Regex("\\s+")).count { it.any(Char::isLetterOrDigit) } }
    return Counts(words, texts.sumOf { it.length }, texts.sumOf { t -> t.count { !it.isWhitespace() } }, m.paras.count { !it.isBlock && it.text.isNotBlank() })
}

@Composable
fun WordCountDialog(m: DocModel, onDismiss: () -> Unit) {
    val c = remember(m) { countWords(m) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.word_count)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.words_label to c.words, R.string.characters to c.chars, R.string.characters_no_spaces to c.charsNoSpaces, R.string.paragraphs to c.paras).forEach { (l, v) ->
                Row(Modifier.fillMaxWidth()) {
                    Text(stringResource(l), Modifier.weight(1f)); Text("%,d".format(v), style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Default)
                }
            }
        } },
        confirmButton = { ExTextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } })
}

/**
 * A table of contents for the document's headings, as paragraphs to insert: a "Contents" heading, then a borderless two-column table
 * with one row per heading (indented by level) and the page it is on. Call [fillTocPages] once it is in the document.
 */
fun tocParas(m: DocModel, title: String): List<Para> {
    val heads = tocHeads(m.paras)
    val rows = heads.map { h -> listOf("\u2003".repeat((h.style.outline - 1).coerceAtLeast(0)) + h.text.trim(), "") }
    if (rows.isEmpty()) return listOf(Para(PStyle.H1, title))
    return listOf(Para(PStyle.H1, title), Para(PStyle.BODY).also { it.table = TableData(rows, borders = false, widths = listOf(0.86f, 0.14f)) })
}

private fun tocHeads(paras: List<Para>) = paras.filter { it.style.isHeading && it.text.isNotBlank() }

/** Index of the paragraph holding a contents table made by [tocParas] (heading | page, no borders, most entries headings of the
 *  document), or -1. A user's own two-column table is left alone because its first column does not list the headings. */
fun findToc(m: DocModel): Int = m.paras.indexOfFirst { p ->
    val tb = p.table ?: return@indexOfFirst false
    if (tb.borders || tb.colCount != 2 || tb.rowCount == 0) return@indexOfFirst false
    if (!tb.cells.all { it.getOrElse(1) { "" }.trim().let { n -> n.isEmpty() || n.all(Char::isDigit) } }) return@indexOfFirst false
    val heads = tocHeads(m.paras).map { it.text.trim() }.toSet()
    tb.cells.count { it[0].trim('\u2003', ' ') in heads } * 2 >= tb.rowCount
}

/** Brings a table of contents up to date before saving, printing or exporting: the current headings, then their pages.
 *  Returns true when anything changed. */
fun refreshToc(m: DocModel): Boolean {
    val at = findToc(m); if (at < 0) return false
    val tb = m.paras[at].table!!
    val old = tb.cells.map { it.toList() }
    val titleAt = if (at > 0 && m.paras[at - 1].style == PStyle.H1) at - 1 else -1
    val heads = tocHeads(m.paras.filterIndexed { i, _ -> i != titleAt })
    val rows = heads.map { h -> listOf("\u2003".repeat((h.style.outline - 1).coerceAtLeast(0)) + h.text.trim(), "") }
    if (rows.isEmpty()) return false
    tb.cells.clear(); rows.forEach { r -> tb.cells.add(androidx.compose.runtime.mutableStateListOf<String>().also { it.addAll(r) }) }
    fillTocPages(m, titleAt, at)
    return tb.cells.map { it.toList() } != old
}

/** Writes the page numbers into a table of contents made by [tocParas] (the table right after the title at [titleAt]). Laying out
 *  again after the numbers are in keeps them right when the table itself moves headings to later pages. */
fun fillTocPages(m: DocModel, titleAt: Int, tableAt: Int = titleAt + 1) {
    val tb = m.paras.getOrNull(tableAt)?.table ?: return
    repeat(2) {
        val pages = Docx.pagesOf(m)
        val heads = tocHeads(m.paras.filterIndexed { i, _ -> i != titleAt })
        heads.forEachIndexed { r, h ->
            val i = m.paras.indexOfFirst { it === h }
            if (r < tb.rowCount && i >= 0) tb.cells[r][1] = pages[i].toString()
        }
    }
}
