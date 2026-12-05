package `in`.visheshraghuvanshi.voffice.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.voffice.core.*
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R

/** Fill in AcroForm fields (text, check boxes, radio groups, drop-downs) and save a filled copy. */
@Composable
fun FormScreen(uri: Uri, onBack: () -> Unit, onSaved: (Uri) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var fields by remember { mutableStateOf<List<FormField>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val values = remember { mutableStateMapOf<String, String>() }
    var flatten by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uri) {
        try {
            val f = withContext(Dispatchers.IO) { PdfOps.formFields(ctx, uri) }
            f.forEach { values[it.name] = it.value }; fields = f
        } catch (e: Throwable) { error = if (e.message?.contains("password", true) == true) ctx.getString(R.string.pdf_protected_unlock_first) else (e.message ?: ctx.getString(R.string.cant_read_pdf_msg)) }
    }
    val original = remember(fields) { fields.orEmpty().associate { it.name to it.value } }
    val changed = values.any { (k, v) -> original[k] != v }
    val win = LocalWin.current

    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.fill_form), style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { ExIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
            actions = {
                ExButton(enabled = changed && !saving, modifier = Modifier.padding(end = 8.dp), onClick = {
                    scope.launch {
                        saving = true
                        val r = withContext(Dispatchers.IO) { runCatching {
                            val res = PdfOps.fillForm(ctx, uri, values.toMap(), flatten, uniqueFile(ctx.libraryDir(), ctx.queryMeta(uri).name.substringBeforeLast('.') + " (filled).pdf"))
                            ctx.publish(res.file) to res.skipped } }
                        saving = false
                        r.onSuccess { (u, skipped) -> if (skipped.isEmpty()) onSaved(u) else { note = "Saved, but these fields may need a viewer to redraw them: " + skipped.joinToString(); onSaved(u) } }
                            .onFailure { error = it.message }
                    }
                }) { Text(if (saving) stringResource(R.string.saving) else stringResource(R.string.save)) }
            })
    }) { pad ->
        val list = fields
        when {
            error != null -> EmptyState(Icons.Rounded.ErrorOutline, stringResource(R.string.cant_fill_form), error!!, Modifier.padding(pad).fillMaxSize())
            list == null -> Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(64.dp)) }
            list.isEmpty() -> EmptyState(Icons.Rounded.EditNote, stringResource(R.string.no_fillable_fields), stringResource(R.string.no_form_fields_hint), Modifier.padding(pad).fillMaxSize())
            else -> LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val byPage = list.groupBy { it.page }.toSortedMap()
                byPage.forEach { (pg, fs) ->
                    item(key = "h$pg") { SectionTitle(if (pg >= 0) stringResource(R.string.page_n, pg + 1) else stringResource(R.string.other_fields)) }
                    items(fs, key = { it.name }) { f -> FieldRow(f, values[f.name] ?: "", { values[f.name] = it }, Modifier.widthIn(max = 640.dp)) }
                }
                item(key = "flatten") {
                    Surface(shape = MaterialTheme.shapes.largeIncreased, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.widthIn(max = 640.dp)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.make_answers_permanent), style = MaterialTheme.typography.titleSmall)
                                Text(stringResource(R.string.turns_the_fields_into_plain), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            BoxSwitch(flatten, { flatten = it })
                        }
                    }
                }
                note?.let { n -> item(key = "note") { Text(n, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) } }
            }
        }
    }
}

@Composable
private fun FieldRow(f: FormField, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    val label = f.name.substringAfterLast('.').replace(Regex("[_\\[\\]]+"), " ").trim().ifBlank { f.name }
    when (f.type) {
        FType.TEXT -> OutlinedTextField(value, onChange, modifier.fillMaxWidth(), label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            enabled = !f.readOnly, singleLine = !f.multiline, minLines = if (f.multiline) 3 else 1)
        FType.CHECK -> Surface(shape = MaterialTheme.shapes.largeIncreased, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Checkbox(value == "true", { onChange(it.toString()) }, enabled = !f.readOnly)
            }
        }
        FType.RADIO, FType.CHOICE -> {
            var open by remember { mutableStateOf(false) }
            Box(modifier.fillMaxWidth()) {
                ExOutlinedButton(onClick = { open = true }, enabled = !f.readOnly, modifier = Modifier.fillMaxWidth()) {
                    Text(label + ": ", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    Text(value.ifBlank { stringResource(R.string.choose_ellipsis) }, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.ArrowDropDown, null)
                }
                DropdownMenu(open, { open = false }) {
                    f.options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { open = false; onChange(o) }) }
                }
            }
        }
    }
}
