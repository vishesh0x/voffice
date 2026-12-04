package `in`.visheshraghuvanshi.voffice.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.voffice.core.*
import `in`.visheshraghuvanshi.voffice.office.*
import androidx.compose.ui.text.withStyle
import android.graphics.BitmapFactory
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R

/** A picture inside the document. Tap it to resize or remove it. */
@Composable
fun ImageBlockView(p: Para, selected: Boolean, onSelect: () -> Unit, onChanged: () -> Unit, onDelete: () -> Unit) {
    val im = p.image ?: return
    val bmp = remember(im) { BitmapFactory.decodeByteArray(im.bytes, 0, im.bytes.size)?.asImageBitmap() }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Drawn as in the document: square corners, no frame (an outline only while it is selected for resizing).
        if (bmp != null) Image(bmp, stringResource(R.string.picture), Modifier.fillMaxWidth(im.frac)
            .border(if (selected) 2.dp else 0.dp, if (selected) androidx.compose.ui.graphics.Color(0xFF1A73E8) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClickLabel = stringResource(R.string.select_picture)) { onSelect() }, contentScale = ContentScale.FillWidth)
        else Text(stringResource(R.string.picture_cant_be_shown), style = MaterialTheme.typography.bodySmall)
        if (selected) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.PhotoSizeSelectLarge, null, Modifier.padding(end = 8.dp))
            ExSlider(im.frac, { im.frac = it; onChanged() }, Modifier.weight(1f), valueRange = 0.15f..1f)
            IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, stringResource(R.string.remove_picture)) }
        }
    }
}

/** An editable grid of text cells with row / column controls. */
@Composable
fun TableBlockView(p: Para, selected: Boolean, onSelect: () -> Unit, onChanged: () -> Unit, onDelete: () -> Unit) {
    val t = p.table ?: return
    var cell by remember(t) { mutableStateOf(0 to 0) }
    var editing by remember(t) { mutableStateOf<Pair<Int, Int>?>(null) }
    // A plain grid in the document's body text, like Word's "Table Grid": 0.5 pt black lines, 0.08" cell padding.
    val render = LocalDocRender.current
    val body = render.looks.byStyle[PStyle.BODY] ?: render.looks.body
    val cellStyle = docTextStyle(body.copy(line = 1f, after = 0f, before = 0f), null, render)
    val line = InkColor
    val hair = (0.5f * render.scale).dp.coerceAtLeast(1.dp) / 2
    val pad = (5.4f * render.scale).dp
    // A table without lines in the file (a layout table) shows faint guides only while it is being edited, as Word's gridlines do.
    val cellLine = when { t.borders -> line; selected -> MaterialTheme.colorScheme.outlineVariant; else -> androidx.compose.ui.graphics.Color.Transparent }
    val fr = t.fractions()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.fillMaxWidth().border(hair, cellLine)) {
            t.cells.forEachIndexed { r, row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    for (c in 0 until t.colCount) {
                        val v = row.getOrElse(c) { "" }
                        val box = Modifier.weight(fr.getOrElse(c) { 1f }.coerceAtLeast(0.01f)).fillMaxHeight().border(hair, cellLine).padding(horizontal = pad, vertical = pad / 3)
                        val rich = t.richAt(r, c)
                        if (rich != null && editing != r to c) {
                            // The cell as the file formats it; tapping it edits its text (formatting is kept until the text changes).
                            RichCell(rich, render, box.clickable(onClickLabel = stringResource(R.string.edit_cell)) { editing = r to c; cell = r to c; onSelect() })
                        } else {
                            val fr2 = remember { FocusRequester() }
                            if (editing == r to c) LaunchedEffect(Unit) { runCatching { fr2.requestFocus() } }
                            var had by remember { mutableStateOf(false) }
                            BasicTextField(v, { nv -> if (c < row.size) { row[c] = nv; onChanged() } },
                                box.focusRequester(fr2).onFocusChanged { if (it.isFocused) { had = true; cell = r to c; onSelect() } else if (had) { had = false; if (editing == r to c) editing = null } },
                                textStyle = cellStyle,
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color(0xFF1A73E8)))
                        }
                    }
                }
            }
        }
        if (selected) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = { t.addRow(cell.first + 1); onChanged() }, label = { Text(stringResource(R.string.row_below)) }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)) })
            AssistChip(onClick = { t.addCol(cell.second + 1); onChanged() }, label = { Text(stringResource(R.string.column_right)) }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)) })
            AssistChip(onClick = { t.delRow(cell.first); onChanged() }, enabled = t.rowCount > 1, label = { Text(stringResource(R.string.delete_row)) }, leadingIcon = { Icon(Icons.Rounded.Remove, null, Modifier.size(18.dp)) })
            AssistChip(onClick = { t.delCol(cell.second); onChanged() }, enabled = t.colCount > 1, label = { Text(stringResource(R.string.delete_column)) }, leadingIcon = { Icon(Icons.Rounded.Remove, null, Modifier.size(18.dp)) })
            FilterChip(selected = t.borders, onClick = { t.borders = !t.borders; onChanged() }, label = { Text(stringResource(R.string.table_lines)) }, leadingIcon = { Icon(Icons.Rounded.BorderAll, null, Modifier.size(18.dp)) })
            AssistChip(onClick = onDelete, label = { Text(stringResource(R.string.delete_table)) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp)) })
        }
    }
}

/** A table cell's own paragraphs, drawn with their styles and run formatting like body text. */
@Composable
private fun RichCell(ps: List<Para>, render: DocRender, modifier: Modifier) {
    Column(modifier) {
        for (p in ps) {
            if (p.image != null || p.table != null) continue
            val look = render.looks.of(p)
            val style = docTextStyle(look, p, render)
            val text = androidx.compose.ui.text.buildAnnotatedString {
                if (p.style == PStyle.BULLET) append("•  ")
                for (run in p.runs) { val sp = runSpan(run, render); if (sp != null) withStyle(sp) { append(run.text) } else append(run.text) }
            }
            val before = ((p.before ?: look.before) * render.scale).dp; val after = ((p.after ?: look.after) * render.scale).dp
            Text(text, Modifier.fillMaxWidth().padding(start = (p.indent * render.scale).dp, top = before.coerceAtMost(24.dp), bottom = after.coerceAtMost(24.dp)), style = style)
        }
    }
}
