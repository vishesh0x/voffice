package `in`.visheshraghuvanshi.voffice.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.TableView
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.core.queryMeta
import `in`.visheshraghuvanshi.voffice.office.DocModel
import `in`.visheshraghuvanshi.voffice.office.Formats
import `in`.visheshraghuvanshi.voffice.office.MailMerge
import `in`.visheshraghuvanshi.voffice.office.readSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The data a mail merge fills its fields from: the column names (the first row) and one record per later row. */
class MergeData(val source: String, val names: List<String>, val records: List<Map<String, String>>)

/**
 * Mail merge, as in Word's Mailings tab: choose a spreadsheet or CSV whose first row names the fields, insert «Field»
 * placeholders where the cursor is, look at each record filled in, then save one document with a page per record.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MailMergeDialog(m: DocModel, title: String, data: MergeData?, onData: (MergeData) -> Unit, onInsert: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var record by rememberSaveable { mutableIntStateOf(0) }
    var custom by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            busy = true
            val d = withContext(Dispatchers.IO) { runCatching {
                val name = ctx.queryMeta(u).name
                val (names, recs) = MailMerge.records(Formats.readSheet(ctx, u, name).sheets.first())
                MergeData(name, names, recs)
            }.getOrNull() }
            busy = false
            if (d == null || d.names.isEmpty()) Toast.makeText(ctx, R.string.merge_data_unreadable, Toast.LENGTH_LONG).show() else { record = 0; onData(d) }
        }
    }
    var format by remember { mutableStateOf<CopyFormat?>(null) }
    var whole by remember { mutableStateOf(true) }
    val save = rememberLauncherForActivityResult(CreateTypedDocument) { dst ->
        val f = format; val d = data
        if (dst != null && f != null && d != null) scope.launch {
            val recs = if (whole) d.records else listOfNotNull(d.records.getOrNull(record))
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(dst)!!.use { f.write(MailMerge.merge(m, recs), title, it) } }.isSuccess }
            Toast.makeText(ctx, if (ok) ctx.getString(R.string.merge_saved, recs.size) else ctx.getString(R.string.couldnt_save_reason, f.ext), Toast.LENGTH_LONG).show()
            if (ok) onDismiss()
        }
    }
    val used = MailMerge.fields(m)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.mail_merge)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.mail_merge_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // 1. Data source
                ExTonalButton(onClick = { pick.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/vnd.ms-excel", "application/vnd.oasis.opendocument.spreadsheet")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.TableView, null); Text(if (data == null) stringResource(R.string.merge_choose_data) else data.source, Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (data != null) Text(stringResource(R.string.merge_records, data.records.size), style = MaterialTheme.typography.labelLarge)
                // 2. Fields to insert where the cursor is
                Text(stringResource(R.string.insert_merge_field), style = MaterialTheme.typography.titleSmall)
                val names = (data?.names.orEmpty() + used).distinct()
                var typing by remember { mutableStateOf(false) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEach { n -> AssistChip(onClick = { onInsert(MailMerge.mark(n)) }, label = { Text(n, maxLines = 1, overflow = TextOverflow.Ellipsis) }, modifier = Modifier.widthIn(max = 240.dp), leadingIcon = { Icon(Icons.Rounded.Add, null) }) }
                    AssistChip(onClick = { typing = !typing }, label = { Text(stringResource(R.string.merge_other_field)) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
                }
                // Typing a name is for a field the data does not have yet (the data file can come later).
                if (typing) OutlinedTextField(custom, { custom = it.replace("«", "").replace("»", "").take(64) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.merge_field_name)) },
                    trailingIcon = { ExIconButton(onClick = { if (custom.isNotBlank()) { onInsert(MailMerge.mark(custom)); custom = "" } }, enabled = custom.isNotBlank()) { Icon(Icons.Rounded.Add, stringResource(R.string.insert)) } })
                // 3. Preview, record by record
                if (data != null && data.records.isNotEmpty() && used.isNotEmpty()) {
                    val r = record.coerceIn(0, data.records.lastIndex)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.merge_preview, r + 1, data.records.size), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        ExIconButton(onClick = { record = r - 1 }, enabled = r > 0) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.previous)) }
                        ExIconButton(onClick = { record = r + 1 }, enabled = r < data.records.lastIndex) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.next)) }
                    }
                    val rec = data.records[r]
                    val lines = (listOf(m.header) + m.paras.map { it.text } + m.paras.mapNotNull { it.table?.plain() }).filter { MailMerge.FIELD.containsMatchIn(it) }.take(8)
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.small) {
                        Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            lines.forEach { Text(MailMerge.fill(it, rec), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    val missing = used.filter { u -> data.names.none { it.equals(u, true) } }
                    if (missing.isNotEmpty()) Text(stringResource(R.string.merge_missing, missing.joinToString(", ")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            val ready = data != null && data.records.isNotEmpty() && used.isNotEmpty()
            // Wraps on narrow windows and with long labels (Hindi) instead of pushing a button off the dialog.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                ExTextButton(onClick = { whole = false; format = CopyFormat.DOCX; save.launch(CopyFormat.DOCX.mime to "${title}-${record.coerceIn(0, (data?.records?.size ?: 1) - 1) + 1}.docx") }, enabled = ready) { Text(stringResource(R.string.merge_this_one)) }
                ExButton(onClick = { whole = true; format = CopyFormat.DOCX; save.launch(CopyFormat.DOCX.mime to "$title-merged.docx") }, enabled = ready) { Text(stringResource(R.string.merge_all)) }
            }
        },
        dismissButton = {
            val ready = data != null && data.records.isNotEmpty() && used.isNotEmpty()
            ExTextButton(onClick = { whole = true; format = CopyFormat.PDF; save.launch(CopyFormat.PDF.mime to "$title-merged.pdf") }, enabled = ready) { Text(stringResource(R.string.merge_all_pdf)) }
        })
}
