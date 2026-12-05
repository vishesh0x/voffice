package `in`.visheshraghuvanshi.voffice.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.office.Comment
import `in`.visheshraghuvanshi.voffice.office.DocModel

private const val AUTHOR_KEY = "comment_author"
internal fun authorOf(ctx: Context) = ctx.getSharedPreferences("comments", Context.MODE_PRIVATE).getString(AUTHOR_KEY, "") ?: ""
internal fun saveAuthor(ctx: Context, name: String) { ctx.getSharedPreferences("comments", Context.MODE_PRIVATE).edit().putString(AUTHOR_KEY, name).apply() }

/**
 * The document's comments in reading order: what they are about, the comment, who and when; go to the paragraph or delete it.
 * A new comment goes on the paragraph with the cursor ([focused]); the author name is remembered.
 */
@Composable
fun CommentsSheet(m: DocModel, focused: Int, onGo: (Int) -> Unit, onChange: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var author by remember { mutableStateOf(authorOf(ctx)) }
    var text by remember { mutableStateOf("") }
    val ordered = m.comments.sortedBy { c -> m.paras.indexOfFirst { it === c.para }.let { if (it < 0) Int.MAX_VALUE else it } }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text(stringResource(R.string.comments), style = MaterialTheme.typography.titleLarge) }
            item {
                val target = m.paras.getOrNull(focused)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    target?.text?.takeIf { it.isNotBlank() }?.let { Text(stringResource(R.string.comment_on, it.take(80)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.comment_hint)) }, minLines = 2)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(author, { author = it }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.your_name)) })
                        ExButton(enabled = text.isNotBlank() && target != null && !target.isBlock, onClick = {
                            val name = author.trim().ifEmpty { "Voffice" }; saveAuthor(ctx, author.trim())
                            m.comments += Comment(name, java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString(), text.trim(), target)
                            text = ""; onChange()
                        }) { Text(stringResource(R.string.add_comment)) }
                    }
                }
            }
            if (ordered.isEmpty()) item { Text(stringResource(R.string.no_comments), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(ordered, key = { System.identityHashCode(it) }) { c ->
                val at = m.paras.indexOfFirst { it === c.para }
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val about = c.quote.ifBlank { c.para?.text.orEmpty() }
                        if (about.isNotBlank()) Text("“$about”", style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(c.text, style = MaterialTheme.typography.bodyMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(listOf(c.author, c.date.take(10)).filter { it.isNotBlank() }.joinToString(" · "), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (at >= 0) ExTextButton(onClick = { onGo(at) }) { Text(stringResource(R.string.go_to_comment)) }
                            ExTextButton(onClick = { m.comments.remove(c); onChange() }) { Text(stringResource(R.string.delete)) }
                        }
                    }
                }
            }
        }
    }
}
