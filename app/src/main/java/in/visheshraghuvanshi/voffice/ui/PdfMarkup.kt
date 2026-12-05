package `in`.visheshraghuvanshi.voffice.ui

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.rounded.FormatIndentIncrease
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.core.OutlineItem
import `in`.visheshraghuvanshi.voffice.core.PdfComment
import `in`.visheshraghuvanshi.voffice.core.PdfOps
import java.io.File

/** A change to the open PDF: reads [Uri] (the shown file) and writes the result to [File]. The viewer saves it as an edited copy and reloads. */
typealias PdfEdit = (Uri, File) -> Unit

/** Bookmarks of the open PDF, with adding (for the current page), renaming, moving, nesting and deleting. Each change is saved at once. */
@Composable
fun BookmarksEditor(outline: List<OutlineItem>, current: Int, onGo: (Int) -> Unit, onEdit: ((PdfEdit) -> Unit)?) {
    val ctx = LocalContext.current
    var naming by remember { mutableStateOf<Int?>(null) }   // index being renamed, -1 = a new bookmark
    fun save(list: List<OutlineItem>) = onEdit?.invoke { src, out -> PdfOps.setOutline(ctx, src, list, out) }
    Column(Modifier.fillMaxSize()) {
        if (onEdit != null) ExTonalButton(onClick = { naming = -1 }, modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
            Icon(Icons.Rounded.BookmarkAdd, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.add_bookmark_page_n, current + 1))
        }
        if (outline.isEmpty()) Text(stringResource(R.string.this_document_has_no_bookmarks), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(outline) { i, o ->
                Row(Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.go_to_page_2)) { onGo(o.page) }.padding(start = (16 + 14 * o.level).dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(o.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(R.string.page_n, o.page + 1), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (onEdit != null) {
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            ExIconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.bookmark_actions, o.title)) }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; naming = i })
                                DropdownMenuItem(text = { Text(stringResource(R.string.move_up)) }, leadingIcon = { Icon(Icons.Rounded.KeyboardArrowUp, null) }, enabled = i > 0,
                                    onClick = { menu = false; save(outline.toMutableList().also { it.add(i - 1, it.removeAt(i)) }) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.move_down)) }, leadingIcon = { Icon(Icons.Rounded.KeyboardArrowDown, null) }, enabled = i < outline.lastIndex,
                                    onClick = { menu = false; save(outline.toMutableList().also { it.add(i + 1, it.removeAt(i)) }) })
                                // A bookmark can sit at most one level under the one before it.
                                val maxLevel = if (i == 0) 0 else minOf(outline[i - 1].level + 1, 31)
                                DropdownMenuItem(text = { Text(stringResource(R.string.indent_more)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.FormatIndentIncrease, null) }, enabled = o.level < maxLevel,
                                    onClick = { menu = false; save(outline.toMutableList().also { it[i] = o.copy(level = o.level + 1) }) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.indent_less)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.FormatIndentDecrease, null) }, enabled = o.level > 0,
                                    onClick = { menu = false; save(outlevel(outline, i, -1)) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.move_to_page_n, current + 1)) }, leadingIcon = { Icon(Icons.Rounded.Pin, null) }, enabled = o.page != current,
                                    onClick = { menu = false; save(outline.toMutableList().also { it[i] = o.copy(page = current) }) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                    onClick = { menu = false; save(outlevel(outline.filterIndexed { k, _ -> k != i }, -1, 0)) })
                            }
                        }
                    }
                }
            }
        }
    }
    naming?.let { idx ->
        TextPrompt(stringResource(if (idx < 0) R.string.add_bookmark else R.string.rename), if (idx < 0) stringResource(R.string.page_n, current + 1) else outline[idx].title,
            onDone = { t ->
                naming = null
                val name = t.trim(); if (name.isEmpty()) return@TextPrompt
                if (idx < 0) {
                    // New bookmarks go in page order, at the top level.
                    val at = outline.indexOfFirst { it.page > current }.let { if (it < 0) outline.size else it }
                    save(outline.toMutableList().also { it.add(at, OutlineItem(name, current, 0)) })
                } else save(outline.toMutableList().also { it[idx] = it[idx].copy(title = name) })
            }, onDismiss = { naming = null })
    }
}

/** Keeps the nesting valid: changes item [i] by [delta] levels (when i >= 0), then no item is more than one level under the one before. */
internal fun outlevel(list: List<OutlineItem>, i: Int, delta: Int): List<OutlineItem> {
    val out = list.toMutableList()
    if (i in out.indices) out[i] = out[i].copy(level = (out[i].level + delta).coerceAtLeast(0))
    var prev = -1
    for (k in out.indices) { val l = out[k].level.coerceAtMost(prev + 1).coerceAtLeast(0); if (l != out[k].level) out[k] = out[k].copy(level = l); prev = l }
    return out
}

/** Comments in the open PDF (notes, highlights, shapes…): go to one, change its text, delete it, or add a note to the current page. */
@Composable
fun CommentsPane(comments: List<PdfComment>, current: Int, onGo: (Int) -> Unit, onEdit: ((PdfEdit) -> Unit)?) {
    val ctx = LocalContext.current
    var writing by remember { mutableStateOf<PdfComment?>(null) }
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        if (onEdit != null) ExTonalButton(onClick = { adding = true }, modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
            Icon(Icons.Rounded.AddComment, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.add_note_page_n, current + 1))
        }
        if (comments.isEmpty()) Text(stringResource(R.string.no_comments_in_pdf), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(comments) { _, c ->
                Row(Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.go_to_page_2)) { onGo(c.page) }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(listOf(stringResource(R.string.page_n, c.page + 1), kindLabel(c.kind), c.author).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(c.text.ifBlank { stringResource(R.string.no_text) }, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    if (onEdit != null) {
                        ExIconButton(onClick = { writing = c }) { Icon(Icons.Rounded.Edit, stringResource(R.string.edit)) }
                        ExIconButton(onClick = { onEdit { src, out -> PdfOps.editComment(ctx, src, c.page, c.index, null, out) } }) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete)) }
                    }
                }
            }
        }
    }
    writing?.let { c ->
        TextPrompt(stringResource(R.string.edit_comment), c.text, multiline = true, onDone = { t -> writing = null; onEdit?.invoke { src, out -> PdfOps.editComment(ctx, src, c.page, c.index, t, out) } }, onDismiss = { writing = null })
    }
    if (adding) TextPrompt(stringResource(R.string.add_note_page_n, current + 1), "", multiline = true, onDone = { t ->
        adding = false
        if (t.isNotBlank()) {
            val author = authorOf(ctx).ifBlank { "Voffice" }
            // Notes on the same page step down the right margin so they do not cover each other.
            val y = (0.04f + 0.06f * comments.count { it.page == current && it.kind == "Text" }).coerceAtMost(0.9f)
            onEdit?.invoke { src, out -> PdfOps.addNote(ctx, src, current, 0.92f, y, t.trim(), author, out) }
        }
    }, onDismiss = { adding = false })
}

@Composable
private fun kindLabel(kind: String) = stringResource(when (kind) {
    "Text" -> R.string.kind_note; "Highlight" -> R.string.kind_highlight; "Underline", "Squiggly" -> R.string.kind_underline; "StrikeOut" -> R.string.kind_strike
    "FreeText" -> R.string.kind_text_box; "Ink" -> R.string.kind_drawing; else -> R.string.kind_shape
})

/** A one-field dialog for a name or a comment. */
@Composable
fun TextPrompt(title: String, initial: String, multiline: Boolean = false, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var t by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth(), singleLine = !multiline, minLines = if (multiline) 3 else 1) },
        confirmButton = { ExButton(onClick = { onDone(t) }, enabled = t.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { ExTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}
