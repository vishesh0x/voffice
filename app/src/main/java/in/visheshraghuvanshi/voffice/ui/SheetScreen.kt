package `in`.visheshraghuvanshi.voffice.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.voffice.core.*
import `in`.visheshraghuvanshi.voffice.office.*
import `in`.visheshraghuvanshi.voffice.ui.theme.Mono
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R
import androidx.compose.ui.draw.clip
import `in`.visheshraghuvanshi.voffice.office.detect
import `in`.visheshraghuvanshi.voffice.office.readSheet

/** .xlsx / .csv grid with a formula bar, SUM/AVERAGE/IF… and sorting. */
@Composable
fun SheetScreen(uri: Uri?, onBack: () -> Unit, closeIcon: Boolean = false) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val win = LocalWin.current
    val snack = remember { SnackbarHostState() }
    var wb by remember(uri) { mutableStateOf<Workbook?>(null) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var si by remember(uri) { mutableIntStateOf(0) }
    var selR by remember(uri) { mutableIntStateOf(0) }
    var selC by remember(uri) { mutableIntStateOf(0) }
    var edit by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var docUri by remember(uri) { mutableStateOf(uri) }
    var suggested by remember(uri) { mutableStateOf<String?>(null) }
    var dirty by remember(uri) { mutableStateOf(false) }
    var header by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    var showName by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    var showCharts by remember { mutableStateOf(false) }
    var fmtScope by remember { mutableIntStateOf(0) }
    var numMenu by remember { mutableStateOf(false) }
    var fillMenu by remember { mutableStateOf(false) }
    val undo = remember(uri) { mutableStateListOf<Pair<Int, SheetSnap>>() }
    val selectCellFmt = stringResource(R.string.select_cell)
    var sourceName by remember { mutableStateOf<String?>(null) }
    val title = remember(docUri, sourceName) { docUri?.let { ctx.queryMeta(it).name } ?: sourceName ?: "Untitled.xlsx" }
    val fr = remember { FocusRequester() }
    fun toast(s: String) { scope.launch { snack.showSnackbar(s) } }

    LaunchedEffect(uri) {
        if (uri == null) { wb = Workbook(mutableListOf(Sheet("Sheet1"))); return@LaunchedEffect }
        try {
            val nm = ctx.queryMeta(uri).name
            val format = withContext(Dispatchers.IO) { Formats.detect(ctx, uri, nm) }
            wb = withContext(Dispatchers.IO) { Formats.readSheet(ctx, uri, nm, format) }
            if (Formats.opensAsCopy(nm, format)) { docUri = null; sourceName = nm; suggested = nm.substringBeforeLast('.') } else ctx.recordOpened(uri)
        } catch (e: Throwable) { error = e.message ?: ctx.getString(R.string.cant_open_spreadsheet_msg) }
    }
    val sheet = wb?.sheets?.getOrNull(si)
    HandoffEffect(docUri, Kind.SHEET, selR, selC)
    LaunchedEffect(wb) { if (wb != null) Handoff.takePending()?.let { selR = it.first; selC = it.second } }
    LaunchedEffect(selR, selC, si, sheet) { if (!editing) edit = sheet?.raw(selR, selC) ?: "" }

    fun push() { sheet?.let { undo.add(si to it.snapshot()); if (undo.size > 40) undo.removeAt(0) } }
    fun commit(moveDown: Boolean = true) {
        val s = sheet ?: return
        if (s.raw(selR, selC) != edit) { push(); s.set(selR, selC, edit); dirty = true }
        editing = false; if (moveDown) selR += 1
    }
    fun save(after: () -> Unit = {}) {
        val w = wb ?: return; val t = docUri
        if (t == null) { showName = true; return }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { ctx.writeBack(t) { os -> Formats.writeSheet(w, ctx.queryMeta(t).name, os) } }
            val ext = ctx.queryMeta(t).name.substringAfterLast('.', "").lowercase()
            val extras = w.sheets.any { it.charts.isNotEmpty() || it.fmts.isNotEmpty() }
            if (ok) { dirty = false; toast(ctx.getString(if (extras && ext != "xlsx") R.string.saved_xlsx_only else R.string.saved)); after() } else toast(ctx.getString(R.string.read_only_use_copy))
        }
    }
    val xlsxOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { dst ->
        val w = wb; if (dst != null && w != null) scope.launch(Dispatchers.IO) { ctx.contentResolver.openOutputStream(dst)?.use { Formats.writeSheet(w, "export.xlsx", it) } }
    }
    val csvOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { dst ->
        val s = sheet; if (dst != null && s != null) scope.launch(Dispatchers.IO) { ctx.contentResolver.openOutputStream(dst)?.use { Formats.writeSheet(Workbook(mutableListOf(s)), "export.csv", it) }; toast(ctx.getString(R.string.csv_exported)) }
    }
    BackHandler(enabled = dirty) { showDiscard = true }

    Scaffold(
        modifier = Modifier.focusRequester(fr).focusTarget().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            if (e.isCtrlPressed) when (e.key) {
                Key.S -> { save(); return@onPreviewKeyEvent true }
                Key.Z -> { undo.removeLastOrNull()?.let { (i, snap) -> wb?.sheets?.getOrNull(i)?.restore(snap) }; return@onPreviewKeyEvent true }
                else -> {}
            }
            if (editing) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionDown -> { selR++; true }; Key.DirectionUp -> { selR = (selR - 1).coerceAtLeast(0); true }
                Key.DirectionRight, Key.Tab -> { selC++; true }; Key.DirectionLeft -> { selC = (selC - 1).coerceAtLeast(0); true }
                Key.Delete -> { sheet?.let { push(); it.set(selR, selC, ""); dirty = true }; true }
                else -> false
            }
        },
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { if (dirty) showDiscard = true else onBack() }) { Icon(if (closeIcon) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack, stringResource(if (closeIcon) R.string.close else R.string.back)) } },
                title = { Text((if (dirty) "● " else "") + title, maxLines = 1, style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton(onClick = { undo.removeLastOrNull()?.let { (i, snap) -> wb?.sheets?.getOrNull(i)?.restore(snap) } }, enabled = undo.isNotEmpty()) { Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.undo)) }
                    if (dirty || docUri == null) ExTonalButton(onClick = { save() }, enabled = wb != null) { Text(stringResource(R.string.save)) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_actions)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.insert_row_above)) }, leadingIcon = { Icon(Icons.Rounded.TableRows, null) }, onClick = { menu = false; sheet?.let { push(); it.insertRow(selR); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.delete_row)) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; sheet?.let { push(); it.deleteRow(selR); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.insert_column_left)) }, leadingIcon = { Icon(Icons.Rounded.ViewColumn, null) }, onClick = { menu = false; sheet?.let { push(); it.insertCol(selC); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.delete_column)) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; sheet?.let { push(); it.deleteCol(selC); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.sort_column_a_z)) }, leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) }, onClick = { menu = false; sheet?.let { push(); it.sortBy(selC, true, header); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.sort_column_z_a)) }, leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null) }, onClick = { menu = false; sheet?.let { push(); it.sortBy(selC, false, header); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.row_1_header) + if (header) " ✓" else "") }, leadingIcon = { Icon(Icons.Rounded.VerticalAlignTop, null) }, onClick = { header = !header })
                            DropdownMenuItem(text = { Text(stringResource(R.string.charts_2)) }, leadingIcon = { Icon(Icons.Rounded.BarChart, null) }, onClick = { menu = false; showCharts = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.export_sheet_as_csv)) }, leadingIcon = { Icon(Icons.Rounded.Download, null) }, onClick = { menu = false; csvOut.launch(title.substringBeforeLast('.') + ".csv") })
                            DropdownMenuItem(text = { Text(stringResource(R.string.save_a_copy_xlsx)) }, leadingIcon = { Icon(Icons.Rounded.SaveAlt, null) }, onClick = { menu = false; xlsxOut.launch(title.substringBeforeLast('.') + ".xlsx") })
                            docUri?.let { u -> DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = { menu = false; ctx.share(u) }) }
                        }
                    }
                })
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            val s = sheet
            when {
                error != null -> EmptyState(Icons.Rounded.ErrorOutline, stringResource(R.string.cant_open_spreadsheet), error!!, Modifier.weight(1f))
                s == null -> Box(Modifier.weight(1f).fillMaxWidth()) { LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp)) }
                else -> {
                    // Formula bar
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(refName(selR, selC), Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge.copy(fontFamily = Mono))
                        }
                        OutlinedTextField(edit, { edit = it; editing = true }, Modifier.weight(1f).onFocusChanged { if (it.isFocused) editing = true }, singleLine = true,
                            placeholder = { Text(stringResource(R.string.value_or_formula)) }, textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { commit() }),
                            trailingIcon = { if (editing) IconButton(onClick = { commit() }) { Icon(Icons.Rounded.Check, stringResource(R.string.apply)) } })
                        IconButton(onClick = { if (selR > 0) { push(); s.set(selR, selC, "=SUM(${refName(0, selC)}:${refName(selR - 1, selC)})"); dirty = true; edit = s.raw(selR, selC) } }) { Icon(Icons.Rounded.Functions, stringResource(R.string.sum_the_column_above)) }
                    }
                    // Format bar: applies to the selected cell, its whole column, or its whole row
                    val cf = s.fmtOf(selR, selC)
                    fun applyFmt(change: (CellFmt) -> CellFmt) {
                        push()
                        val targets = when (fmtScope) {
                            0 -> listOf(selR to selC)
                            1 -> (0 until maxOf(s.rows, selR + 1)).map { it to selC }
                            else -> (0 until maxOf(s.cols, selC + 1)).map { selR to it }
                        }
                        targets.forEach { (r, c) -> s.setFmt(r, c, change(s.fmtOf(r, c))) }
                        dirty = true
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = fmtScope != 0, onClick = { fmtScope = (fmtScope + 1) % 3 }, label = { Text(listOf(stringResource(R.string.cell), stringResource(R.string.column), stringResource(R.string.row))[fmtScope]) })
                        IconToggleButton(checked = cf.bold, onCheckedChange = { applyFmt { c -> c.copy(bold = !cf.bold) } }) { Icon(Icons.Rounded.FormatBold, stringResource(R.string.bold)) }
                        IconToggleButton(checked = cf.italic, onCheckedChange = { applyFmt { c -> c.copy(italic = !cf.italic) } }) { Icon(Icons.Rounded.FormatItalic, stringResource(R.string.italic)) }
                        IconToggleButton(checked = cf.align == 1, onCheckedChange = { applyFmt { c -> c.copy(align = if (cf.align == 1) 0 else 1) } }) { Icon(Icons.AutoMirrored.Rounded.FormatAlignLeft, stringResource(R.string.align_left)) }
                        IconToggleButton(checked = cf.align == 2, onCheckedChange = { applyFmt { c -> c.copy(align = if (cf.align == 2) 0 else 2) } }) { Icon(Icons.Rounded.FormatAlignCenter, stringResource(R.string.align_centre)) }
                        IconToggleButton(checked = cf.align == 3, onCheckedChange = { applyFmt { c -> c.copy(align = if (cf.align == 3) 0 else 3) } }) { Icon(Icons.AutoMirrored.Rounded.FormatAlignRight, stringResource(R.string.align_right)) }
                        Box {
                            AssistChip(onClick = { numMenu = true }, label = { Text(listOf(stringResource(R.string.general), "0.00", stringResource(R.string.percent), "1,234", "1,234.00")[cf.num]) }, trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(18.dp)) })
                            DropdownMenu(numMenu, { numMenu = false }) {
                                listOf(stringResource(R.string.general), stringResource(R.string.number_0_00), stringResource(R.string.percent), stringResource(R.string.thousands_1234), stringResource(R.string.thousands_1234_00)).forEachIndexed { k, nm -> DropdownMenuItem(text = { Text(nm) }, onClick = { numMenu = false; applyFmt { c -> c.copy(num = k) } }) }
                            }
                        }
                        Box {
                            IconButton(onClick = { fillMenu = true }) { Icon(Icons.Rounded.FormatColorFill, stringResource(R.string.fill_colour)) }
                            DropdownMenu(fillMenu, { fillMenu = false }) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(0, 0xFFFFF3C4, 0xFFCDEFD1, 0xFFCFE3FF, 0xFFFFD6D6, 0xFFE8D5FF, 0xFFE0E0E0).forEach { col ->
                                        val argb = col.toInt()
                                        Box(Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (argb == 0) Color.Transparent else Color(argb))
                                            .border(1.dp, MaterialTheme.colorScheme.outline, androidx.compose.foundation.shape.CircleShape)
                                            .clickable(onClickLabel = if (argb == 0) stringResource(R.string.no_fill) else stringResource(R.string.fill_colour)) { fillMenu = false; applyFmt { c -> c.copy(fill = argb) } }, contentAlignment = Alignment.Center) {
                                            if (argb == 0) Icon(Icons.Rounded.Close, null, Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // Grid
                    val cw = if (win.compact) 104.dp else 124.dp
                    val rows = maxOf(100, s.rows + 30); val cols = maxOf(14, s.cols + 4)
                    val hScroll = rememberScrollState()
                    val line = MaterialTheme.colorScheme.outlineVariant
                    Box(Modifier.weight(1f).fillMaxWidth().horizontalScroll(hScroll)) {
                        LazyColumn(Modifier.width(48.dp + cw * cols).fillMaxHeight(), state = rememberLazyListState()) {
                            stickyHeader {
                                Row(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                                    Box(Modifier.size(48.dp, 36.dp).border(0.5.dp, line))
                                    for (c in 0 until cols) Box(Modifier.size(cw, 36.dp).border(0.5.dp, line).background(if (c == selC) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                        .clickable(onClickLabel = stringResource(R.string.select_column, colName(c))) { selC = c }, contentAlignment = Alignment.Center) {
                                        Text(colName(c), style = MaterialTheme.typography.labelMedium.copy(fontFamily = Mono))
                                    }
                                }
                            }
                            items(rows) { r ->
                                Row {
                                    Box(Modifier.size(48.dp, 40.dp).border(0.5.dp, line).background(if (r == selR) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                                        Text("${r + 1}", style = MaterialTheme.typography.labelSmall)
                                    }
                                    for (c in 0 until cols) {
                                        val v = s.value(r, c); val sel = r == selR && c == selC; val cf = s.fmtOf(r, c)
                                        Box(Modifier.size(cw, 40.dp).border(if (sel) 2.dp else 0.5.dp, if (sel) MaterialTheme.colorScheme.primary else line)
                                            .background(if (sel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else if (cf.fill != 0) Color(cf.fill) else if (header && r == 0) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent)
                                            .clickable(onClickLabel = selectCellFmt.format(refName(r, c))) { if (editing) commit(false); selR = r; selC = c; runCatching { fr.requestFocus() } }.padding(horizontal = 8.dp), contentAlignment = when (cf.align) { 1 -> Alignment.CenterStart; 2 -> Alignment.Center; 3 -> Alignment.CenterEnd; else -> if (v is Double) Alignment.CenterEnd else Alignment.CenterStart }) {
                                            Text(if (v is Double) fmtNum(v, cf.num) else fmt(v), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = when (cf.align) { 1 -> TextAlign.Start; 2 -> TextAlign.Center; 3 -> TextAlign.End; else -> if (v is Double) TextAlign.End else TextAlign.Start },
                                                // On a fill, ink follows the fill's lightness (a fill comes from the file, so it can be any colour, including dark ones).
                                                color = if (v is SheetErr) MaterialTheme.colorScheme.error else if (cf.fill != 0) { if (Color(cf.fill).luminance() > 0.4f) Color(0xFF1B1B1F) else Color.White } else MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (cf.bold) androidx.compose.ui.text.font.FontWeight.Bold else if (header && r == 0) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                                                    fontStyle = if (cf.italic) androidx.compose.ui.text.font.FontStyle.Italic else null))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // Status: column stats + sheet tabs
                    val nums = (0 until s.rows).mapNotNull { r -> s.value(r, selC) as? Double }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(wb!!.sheets) { i, sh -> FilterChip(selected = i == si, onClick = { si = i; selR = 0; selC = 0 }, label = { Text(sh.name) }) }
                            item { IconButton(onClick = { wb!!.sheets.add(Sheet("Sheet${wb!!.sheets.size + 1}")); si = wb!!.sheets.lastIndex; dirty = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.add_sheet)) } }
                        }
                        if (nums.isNotEmpty()) Text(stringResource(R.string.col_stats, colName(selC), nums.size, fmt(nums.sum()), fmt(nums.average())), style = MaterialTheme.typography.labelSmall.copy(fontFamily = Mono), maxLines = 1)
                    }
                }
            }
        }
    }

    if (showCharts) sheet?.let { sh -> ChartsSheet(sh, { dirty = true }, { showCharts = false }) }
    if (showName) {
        var name by remember { mutableStateOf(suggested ?: "Spreadsheet") }; var ext by remember { mutableIntStateOf(0) }
        AlertDialog(onDismissRequest = { showName = false }, title = { Text(stringResource(R.string.save_spreadsheet)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.file_name)) }); ConnectedChoice(listOf(".xlsx", ".ods", ".csv"), ext, { ext = it }) } },
            confirmButton = { ExTextButton(enabled = name.isNotBlank(), onClick = {
                val fname = name.trim().replace('/', '-') + listOf(".xlsx", ".ods", ".csv")[ext]; showName = false
                scope.launch { docUri = withContext(Dispatchers.IO) { ctx.saveToLibrary(fname) { Formats.writeSheet(wb!!, fname, it) } }; dirty = false; toast(ctx.getString(R.string.saved_to_folder, APP_FOLDER)) }
            }) { Text(stringResource(R.string.save)) } }, dismissButton = { ExTextButton(onClick = { showName = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (showDiscard) AlertDialog(onDismissRequest = { showDiscard = false }, title = { Text(stringResource(R.string.unsaved_changes)) }, text = { Text(stringResource(R.string.save_before_leaving)) },
        confirmButton = { ExTextButton(onClick = { showDiscard = false; save { onBack() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { Row { ExTextButton(onClick = { showDiscard = false }) { Text(stringResource(R.string.keep_editing)) }; ExTextButton(onClick = { showDiscard = false; dirty = false; onBack() }) { Text(stringResource(R.string.discard)) } } })
}
