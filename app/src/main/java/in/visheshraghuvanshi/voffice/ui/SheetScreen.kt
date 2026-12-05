package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.foundation.gestures.scrollable
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
import `in`.visheshraghuvanshi.voffice.core.Drafts
import `in`.visheshraghuvanshi.voffice.office.AutoFilter
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import `in`.visheshraghuvanshi.voffice.office.Templates
import androidx.compose.material.icons.automirrored.rounded.*
import `in`.visheshraghuvanshi.voffice.office.SheetRender
import `in`.visheshraghuvanshi.voffice.office.SheetClip
import `in`.visheshraghuvanshi.voffice.core.Printing
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.SelectAll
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
import androidx.compose.ui.graphics.compositeOver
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
import androidx.compose.ui.draw.drawBehind
import `in`.visheshraghuvanshi.voffice.office.detect
import `in`.visheshraghuvanshi.voffice.office.readSheet

/** .xlsx / .csv grid with a formula bar, SUM/AVERAGE/IF… and sorting. */
@Composable
fun SheetScreen(uri: Uri?, onBack: () -> Unit, closeIcon: Boolean = false, template: String? = null) {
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
    val draftKey = remember(uri) { Drafts.key(uri, "xlsx") }
    var draft by remember(uri) { mutableStateOf<java.io.File?>(null) }
    var header by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    var showName by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    var showCharts by remember { mutableStateOf(false) }
    var showCond by remember { mutableStateOf(false) }
    var showValid by remember { mutableStateOf(false) }
    var fmtScope by remember { mutableIntStateOf(0) }
    var numMenu by remember { mutableStateOf(false) }
    var fillMenu by remember { mutableStateOf(false) }
    var inkMenu by remember { mutableStateOf(false) }
    val zoom = remember(uri) { ViewZoom(0.5f, 2.5f) }
    KeepScreenOn()
    var showFind by remember { mutableStateOf(false) }
    var tabMenu by remember { mutableIntStateOf(-1) }
    var renaming by remember { mutableIntStateOf(-1) }
    val undo = remember(uri) { mutableStateListOf<Pair<Int, SheetSnap>>() }
    val redo = remember(uri) { mutableStateListOf<Pair<Int, SheetSnap>>() }
    // Range selection: the anchor is the other corner (-1 = just the selected cell). Shift + arrows or Shift + click extend it.
    var ancR by remember(uri) { mutableIntStateOf(-1) }
    var ancC by remember(uri) { mutableIntStateOf(-1) }
    var shiftHeld by remember { mutableStateOf(false) }
    var clip by remember { mutableStateOf<SheetClip.Block?>(null) }
    var editSel by remember { mutableStateOf(TextRange(0)) }
    val fbr = remember { FocusRequester() }
    var filterCol by remember { mutableStateOf<Int?>(null) }
    val selectCellFmt = stringResource(R.string.select_cell)
    val selectRowFmt = stringResource(R.string.select_row)
    val extendLabel = stringResource(R.string.extend_selection)
    val selectAllLabel = stringResource(R.string.select_all)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var sourceName by remember { mutableStateOf<String?>(null) }
    val title = remember(docUri, sourceName) { docUri?.let { ctx.queryMeta(it).name } ?: sourceName ?: "Untitled.xlsx" }
    val fr = remember { FocusRequester() }
    fun toast(s: String) { scope.launch { snack.showSnackbar(s) } }

    LaunchedEffect(uri) {
        if (uri == null) {
            wb = Templates.sheet(template ?: "blank")
            if (template != null && template != "blank") { suggested = templateName(ctx, Kind.SHEET, template); sourceName = "$suggested.xlsx" }
            else draft = withContext(Dispatchers.IO) { Drafts.find(ctx, draftKey) }
            return@LaunchedEffect
        }
        try {
            val nm = ctx.queryMeta(uri).name
            val format = withContext(Dispatchers.IO) { Formats.detect(ctx, uri, nm) }
            wb = withContext(Dispatchers.IO) { Formats.readSheet(ctx, uri, nm, format) }
            ctx.recordOpened(uri)
            if (Formats.opensAsCopy(nm, format)) { docUri = null; sourceName = nm; suggested = nm.substringBeforeLast('.') }
            draft = withContext(Dispatchers.IO) { Drafts.find(ctx, draftKey) }
        } catch (e: Throwable) { error = ctx.openFailure(uri, e, ctx.getString(R.string.cant_open_spreadsheet_msg)) }
    }
    DraftOnStop(draftKey, dirty, wb?.let { b -> { os -> Formats.writeSheet(b, "draft.xlsx", os) } })
    val sheet = wb?.sheets?.getOrNull(si)
    HandoffEffect(docUri, Kind.SHEET, selR, selC)
    LaunchedEffect(wb) { if (wb != null) Handoff.takePending()?.let { selR = it.first; selC = it.second } }
    // Also keyed on the cell's content, so paste, undo and redo refresh the formula bar.
    LaunchedEffect(selR, selC, si, sheet, sheet?.raw(selR, selC)) { if (!editing) { edit = sheet?.raw(selR, selC) ?: ""; editSel = TextRange(edit.length) } }
    val r1 = if (ancR < 0) selR else minOf(selR, ancR); val r2 = if (ancR < 0) selR else maxOf(selR, ancR)
    val c1 = if (ancC < 0) selC else minOf(selC, ancC); val c2 = if (ancC < 0) selC else maxOf(selC, ancC)
    // Whole rows / columns: a range that spans every used column (or row) of the sheet, picked with the row or column headers.
    val lastRow = maxOf(1, sheet?.rows ?: 1) - 1; val lastCol = maxOf(1, sheet?.cols ?: 1) - 1
    val wholeCols = ancR >= 0 && r1 == 0 && r2 >= lastRow && !(c1 == 0 && c2 >= lastCol && lastRow == 0)
    val wholeRows = ancC >= 0 && c1 == 0 && c2 >= lastCol && !wholeCols
    /** Selects columns [a]..[b] (b = the active one) top to bottom. */
    fun selectCols(a: Int, b: Int) { selR = 0; selC = b; ancR = lastRow; ancC = a }
    fun selectRows(a: Int, b: Int) { selC = 0; selR = b; ancC = lastCol; ancR = a }

    fun push() { sheet?.let { undo.add(si to it.snapshot()); if (undo.size > 40) undo.removeAt(0); redo.clear() } }
    fun undoStep() { undo.removeLastOrNull()?.let { (i, snap) -> wb?.sheets?.getOrNull(i)?.let { sh -> redo.add(i to sh.snapshot()); sh.restore(snap); dirty = true } } }
    fun redoStep() { redo.removeLastOrNull()?.let { (i, snap) -> wb?.sheets?.getOrNull(i)?.let { sh -> undo.add(i to sh.snapshot()); sh.restore(snap); dirty = true } } }
    val clipboard = remember { ctx.getSystemService(android.content.ClipboardManager::class.java) }
    fun copyCells(): Boolean {
        val s = sheet ?: return false
        clip = SheetClip.copy(s, r1, c1, r2, c2)
        runCatching { clipboard?.setPrimaryClip(android.content.ClipData.newPlainText(title, clip!!.text)) }
        return true
    }
    fun pasteCells() {
        val s = sheet ?: return
        val text = runCatching { clipboard?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() }.getOrNull() ?: clip?.text ?: return
        push()
        val (h, w) = SheetClip.paste(s, r1, c1, text, clip)
        if (h > 0 && w > 0) { selR = r1; selC = c1; if (h > 1 || w > 1) { ancR = r1 + h - 1; ancC = c1 + w - 1 } else { ancR = -1; ancC = -1 } }
        dirty = true
    }
    fun clearCells() { sheet?.let { push(); SheetClip.clear(it, r1, c1, r2, c2); dirty = true } }
    fun printSheet() {
        val s = sheet ?: return
        toast(ctx.getString(R.string.print_preparing))
        scope.launch {
            val f = withContext(Dispatchers.IO) { runCatching { Printing.render(ctx, title) { SheetRender.exportPdf(s, it) } }.getOrNull() }
            if (f != null) Printing.pdf(ctx, f, title) else toast(ctx.getString(R.string.cant_print))
        }
    }
    fun commit(moveDown: Boolean = true) {
        val s = sheet ?: return
        if (s.raw(selR, selC) != edit) {
            // An entry the cell's validation refuses is not taken: the message says what the cell accepts and editing goes on.
            s.refusal(selR, selC, edit)?.let { v -> toast(refusalMessage(ctx, s, v)); return }
            // A list choice typed in another case is stored as the list has it.
            val typed = s.validationFor(selR, selC)?.takeIf { it.kind == `in`.visheshraghuvanshi.voffice.office.Validation.LIST }
                ?.let { v -> s.choices(v).firstOrNull { it.equals(edit.trim(), ignoreCase = true) } } ?: edit
            push(); s.set(selR, selC, typed); dirty = true
        }
        editing = false; if (moveDown) selR += 1
    }
    fun save(after: () -> Unit = {}) {
        val w = wb ?: return; val t = docUri
        if (t == null) { showName = true; return }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { ctx.writeBack(t) { os -> Formats.writeSheet(w, ctx.queryMeta(t).name, os) } }
            val ext = ctx.queryMeta(t).name.substringAfterLast('.', "").lowercase()
            val extras = w.sheets.any { it.charts.isNotEmpty() || it.fmts.isNotEmpty() }
            if (ok) { dirty = false; Drafts.clear(ctx, draftKey); toast(ctx.getString(if (extras && ext != "xlsx") R.string.saved_xlsx_only else R.string.saved)); after() } else toast(ctx.getString(R.string.read_only_use_copy))
        }
    }
    val xlsxOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { dst ->
        val w = wb; if (dst != null && w != null) scope.launch(Dispatchers.IO) { ctx.contentResolver.openOutputStream(dst)?.use { Formats.writeSheet(w, "export.xlsx", it) } }
    }
    val csvOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { dst ->
        val s = sheet; if (dst != null && s != null) scope.launch(Dispatchers.IO) { ctx.contentResolver.openOutputStream(dst)?.use { Formats.writeSheet(Workbook(mutableListOf(s)), "export.csv", it) }; toast(ctx.getString(R.string.csv_exported)) }
    }
    val pdfOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { dst ->
        val s = sheet; if (dst != null && s != null) scope.launch(Dispatchers.IO) { ctx.contentResolver.openOutputStream(dst)?.use { SheetRender.exportPdf(s, it) }; toast(ctx.getString(R.string.pdf_exported)) }
    }
    BackHandler(enabled = dirty) { showDiscard = true }

    Scaffold(
        modifier = Modifier.focusRequester(fr).focusTarget().onPreviewKeyEvent { e ->
            if (e.key == Key.ShiftLeft || e.key == Key.ShiftRight) { shiftHeld = e.type == KeyEventType.KeyDown; return@onPreviewKeyEvent false }
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            if (zoomKey(e, zoom)) return@onPreviewKeyEvent true
            if (e.isCtrlPressed) when (e.key) {
                Key.S -> { save(); return@onPreviewKeyEvent true }
                Key.Z -> { if (e.isShiftPressed) redoStep() else undoStep(); return@onPreviewKeyEvent true }
                Key.Y -> { redoStep(); return@onPreviewKeyEvent true }
                Key.P -> { printSheet(); return@onPreviewKeyEvent true }
                else -> {}
            }
            if (editing) {
                if (e.key == Key.Escape) { editing = false; edit = sheet?.raw(selR, selC) ?: ""; runCatching { fr.requestFocus() }; return@onPreviewKeyEvent true }
                return@onPreviewKeyEvent false
            }
            if (e.isCtrlPressed) return@onPreviewKeyEvent when (e.key) {
                Key.C -> copyCells()
                Key.X -> { if (copyCells()) clearCells(); true }
                Key.V -> { pasteCells(); true }
                Key.F, Key.H -> { showFind = true; true }
                Key.A -> { selR = 0; selC = 0; ancR = maxOf(0, (sheet?.rows ?: 1) - 1); ancC = maxOf(0, (sheet?.cols ?: 1) - 1); true }
                else -> false
            }
            fun move(dr: Int, dc: Int, extend: Boolean): Boolean {
                if (extend) { if (ancR < 0) { ancR = selR; ancC = selC } } else { ancR = -1; ancC = -1 }
                selR = (selR + dr).coerceAtLeast(0); selC = (selC + dc).coerceAtLeast(0); return true
            }
            when (e.key) {
                // Up / Down skip rows a filter hides.
                Key.DirectionDown -> { val s0 = sheet; var d = 1; if (s0 != null) while (!s0.rowVisible(selR + d) && d < 100_000) d++; move(d, 0, e.isShiftPressed) }
                Key.DirectionUp -> { val s0 = sheet; var d = 1; if (s0 != null) while (selR - d > 0 && !s0.rowVisible(selR - d)) d++; move(-d, 0, e.isShiftPressed) }
                Key.DirectionRight -> move(0, 1, e.isShiftPressed); Key.DirectionLeft -> move(0, -1, e.isShiftPressed)
                Key.Tab -> move(0, if (e.isShiftPressed) -1 else 1, false)
                Key.Enter, Key.NumPadEnter, Key.F2 -> { editing = true; editSel = TextRange(edit.length); runCatching { fbr.requestFocus() }; true }
                Key.Delete, Key.Backspace -> { clearCells(); true }
                else -> {
                    // Typing on a selected cell starts editing it with that character, as in desktop spreadsheets.
                    val cp = e.utf16CodePoint
                    if (cp >= 32 && !e.isAltPressed && !e.isMetaPressed) {
                        edit = String(Character.toChars(cp)); editSel = TextRange(edit.length); editing = true; runCatching { fbr.requestFocus() }; true
                    } else false
                }
            }
        },
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                navigationIcon = { ExIconButton(onClick = { if (dirty) showDiscard = true else onBack() }) { Icon(if (closeIcon) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack, stringResource(if (closeIcon) R.string.close else R.string.back)) } },
                title = { Text((if (dirty) "● " else "") + title, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
                actions = {
                    ExIconButton(onClick = { undoStep() }, enabled = undo.isNotEmpty()) { Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.undo)) }
                    if (!win.compact || redo.isNotEmpty()) ExIconButton(onClick = { redoStep() }, enabled = redo.isNotEmpty()) { Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.redo)) }
                    SaveAction(dirty || docUri == null, wb != null) { save() }
                    Box {
                        ExIconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_actions)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.insert_row_above)) }, leadingIcon = { Icon(Icons.Rounded.TableRows, null) }, onClick = { menu = false; sheet?.let { push(); it.insertRow(selR); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.delete_row)) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; sheet?.let { push(); if (wholeRows) { for (r in r2 downTo r1) it.deleteRow(r); selR = r1; ancR = -1; ancC = -1 } else it.deleteRow(selR); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.insert_column_left)) }, leadingIcon = { Icon(Icons.Rounded.ViewColumn, null) }, onClick = { menu = false; sheet?.let { push(); it.insertCol(selC); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.delete_column)) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; sheet?.let { push(); if (wholeCols) { for (c in c2 downTo c1) it.deleteCol(c); selC = c1; ancR = -1; ancC = -1 } else it.deleteCol(selC); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.sort_column_a_z)) }, leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) }, onClick = { menu = false; sheet?.let { push(); it.sortBy(selC, true, header); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.sort_column_z_a)) }, leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null) }, onClick = { menu = false; sheet?.let { push(); it.sortBy(selC, false, header); dirty = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.row_1_header) + if (header) " ✓" else "") }, leadingIcon = { Icon(Icons.Rounded.VerticalAlignTop, null) }, onClick = { header = !header })
                            DropdownMenuItem(text = { Text(stringResource(R.string.find_replace)) }, leadingIcon = { Icon(Icons.Rounded.FindReplace, null) }, onClick = { menu = false; showFind = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.charts_2)) }, leadingIcon = { Icon(Icons.Rounded.BarChart, null) }, onClick = { menu = false; showCharts = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.conditional_formatting)) }, leadingIcon = { Icon(Icons.Rounded.FormatColorFill, null) }, onClick = { menu = false; showCond = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.data_validation)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Rule, null) }, onClick = { menu = false; showValid = true })
                            sheet?.let { sh ->
                                if (sh.filter != null) DropdownMenuItem(text = { Text(stringResource(R.string.remove_filter)) }, leadingIcon = { Icon(Icons.Rounded.FilterAltOff, null) }, onClick = { menu = false; sh.filter = null; dirty = true })
                                else DropdownMenuItem(text = { Text(stringResource(R.string.filter)) }, leadingIcon = { Icon(Icons.Rounded.FilterAlt, null) }, onClick = {
                                    menu = false
                                    // Header row: the selected row (or the top of the selected range); columns: the selected range, else every used column.
                                    sh.filter = AutoFilter(r1, if (ancR >= 0) c1 else 0, if (ancR >= 0) c2 else maxOf(0, sh.cols - 1)); dirty = true
                                })
                            }
                            sheet?.let { sh ->
                                if (sh.mergeCovering(selR, selC) != null) DropdownMenuItem(text = { Text(stringResource(R.string.unmerge_cells)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.CallSplit, null) }, onClick = { menu = false; push(); sh.unmerge(selR, selC); dirty = true })
                                else if (ancR >= 0 && (r1 != r2 || c1 != c2)) DropdownMenuItem(text = { Text(stringResource(R.string.merge_cells)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.CallMerge, null) }, onClick = {
                                    menu = false; push(); sh.merge(r1, c1, r2, c2); selR = r1; selC = c1; ancR = -1; ancC = -1; dirty = true
                                })
                            }
                            sheet?.let { sh ->
                                if (sh.freezeRows > 0 || sh.freezeCols > 0) DropdownMenuItem(text = { Text(stringResource(R.string.unfreeze)) }, leadingIcon = { Icon(Icons.Rounded.LockOpen, null) }, onClick = { menu = false; sh.freezeRows = 0; sh.freezeCols = 0; dirty = true })
                                else {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.freeze_top_row)) }, leadingIcon = { Icon(Icons.Rounded.VerticalAlignTop, null) }, onClick = { menu = false; sh.freezeRows = 1; dirty = true })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.freeze_first_column)) }, leadingIcon = { Icon(Icons.Rounded.ViewColumn, null) }, onClick = { menu = false; sh.freezeCols = 1; dirty = true })
                                    if (selR > 0 || selC > 0) DropdownMenuItem(text = { Text(stringResource(R.string.freeze_at_cell, refName(selR, selC))) }, leadingIcon = { Icon(Icons.Rounded.Lock, null) }, onClick = { menu = false; sh.freezeRows = selR; sh.freezeCols = selC; dirty = true })
                                }
                            }
                            DropdownMenuItem(text = { Text(stringResource(R.string.print)) }, leadingIcon = { Icon(Icons.Rounded.Print, null) }, onClick = { menu = false; printSheet() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.export_as_pdf)) }, leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null) }, onClick = { menu = false; pdfOut.launch(title.substringBeforeLast('.') + ".pdf") })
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
                        OutlinedTextField(TextFieldValue(edit, editSel), { edit = it.text; editSel = it.selection; editing = true }, Modifier.weight(1f).focusRequester(fbr).onFocusChanged { if (it.isFocused) editing = true }, singleLine = true,
                            placeholder = { Text(stringResource(R.string.value_or_formula)) }, textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { commit(); runCatching { fr.requestFocus() } }),
                            trailingIcon = { if (editing) ExIconButton(onClick = { commit() }) { Icon(Icons.Rounded.Check, stringResource(R.string.apply)) } })
                        s.validationFor(selR, selC)?.takeIf { it.kind == `in`.visheshraghuvanshi.voffice.office.Validation.LIST }?.let { v ->
                            ListPickButton(s.choices(v)) { pick -> push(); s.set(selR, selC, pick); edit = pick; editing = false; dirty = true }
                        }
                        ExIconButton(onClick = { if (selR > 0) { push(); s.set(selR, selC, "=SUM(${refName(0, selC)}:${refName(selR - 1, selC)})"); dirty = true; edit = s.raw(selR, selC) } }) { Icon(Icons.Rounded.Functions, stringResource(R.string.sum_the_column_above)) }
                    }
                    // Format bar: applies to the selected cell, its whole column, or its whole row
                    val cf = s.fmtOf(selR, selC)
                    fun applyFmt(change: (CellFmt) -> CellFmt) {
                        push()
                        val targets = when {
                            ancR >= 0 -> (r1..r2).flatMap { r -> (c1..c2).map { r to it } }   // a selected range wins over the scope chip
                            fmtScope == 0 -> listOf(selR to selC)
                            fmtScope == 1 -> (0 until maxOf(s.rows, selR + 1)).map { it to selC }
                            else -> (0 until maxOf(s.cols, selC + 1)).map { selR to it }
                        }
                        targets.forEach { (r, c) -> s.setFmt(r, c, change(s.fmtOf(r, c))) }
                        dirty = true
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = fmtScope != 0, onClick = { fmtScope = (fmtScope + 1) % 3 }, label = { Text(listOf(stringResource(R.string.cell), stringResource(R.string.column), stringResource(R.string.row))[fmtScope]) })
                        ExIconToggle(checked = cf.bold, onCheckedChange = { applyFmt { c -> c.copy(bold = !cf.bold) } }) { Icon(Icons.Rounded.FormatBold, stringResource(R.string.bold)) }
                        ExIconToggle(checked = cf.italic, onCheckedChange = { applyFmt { c -> c.copy(italic = !cf.italic) } }) { Icon(Icons.Rounded.FormatItalic, stringResource(R.string.italic)) }
                        ExIconToggle(checked = cf.underline, onCheckedChange = { applyFmt { c -> c.copy(underline = !cf.underline) } }) { Icon(Icons.Rounded.FormatUnderlined, stringResource(R.string.underline)) }
                        Box {
                            ExIconButton(onClick = { inkMenu = true }) { Icon(Icons.Rounded.FormatColorText, stringResource(R.string.text_color), tint = if (cf.color != 0) Color(cf.color) else LocalContentColor.current) }
                            DropdownMenu(inkMenu, { inkMenu = false }) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    (listOf(0) + TextColors).forEach { argb ->
                                        Box(Modifier.size(36.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch).background(if (argb == 0) Color.Transparent else Color(argb))
                                            .border(if (cf.color == argb) 3.dp else 1.dp, if (cf.color == argb) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch)
                                            .semantics { contentDescription = if (argb == 0) "auto" else "#%06X".format(argb and 0xFFFFFF) }
                                            .clickable(onClickLabel = stringResource(R.string.text_color)) { inkMenu = false; applyFmt { c -> c.copy(color = argb) } }, contentAlignment = Alignment.Center) {
                                            if (argb == 0) Text("A", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        }
                        ExIconToggle(checked = cf.align == 1, onCheckedChange = { applyFmt { c -> c.copy(align = if (cf.align == 1) 0 else 1) } }) { Icon(Icons.AutoMirrored.Rounded.FormatAlignLeft, stringResource(R.string.align_left)) }
                        ExIconToggle(checked = cf.align == 2, onCheckedChange = { applyFmt { c -> c.copy(align = if (cf.align == 2) 0 else 2) } }) { Icon(Icons.Rounded.FormatAlignCenter, stringResource(R.string.align_centre)) }
                        ExIconToggle(checked = cf.align == 3, onCheckedChange = { applyFmt { c -> c.copy(align = if (cf.align == 3) 0 else 3) } }) { Icon(Icons.AutoMirrored.Rounded.FormatAlignRight, stringResource(R.string.align_right)) }
                        Box {
                            AssistChip(onClick = { numMenu = true }, label = { Text(listOf(stringResource(R.string.general), "0.00", stringResource(R.string.percent), "1,234", "1,234.00", stringResource(R.string.date_format)).getOrElse(cf.num) { "" }) }, trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(18.dp)) })
                            DropdownMenu(numMenu, { numMenu = false }) {
                                listOf(stringResource(R.string.general), stringResource(R.string.number_0_00), stringResource(R.string.percent), stringResource(R.string.thousands_1234), stringResource(R.string.thousands_1234_00), stringResource(R.string.date_format)).forEachIndexed { k, nm -> DropdownMenuItem(text = { Text(nm) }, onClick = { numMenu = false; applyFmt { c -> c.copy(num = k) } }) }
                            }
                        }
                        Box {
                            ExIconButton(onClick = { fillMenu = true }) { Icon(Icons.Rounded.FormatColorFill, stringResource(R.string.fill_colour)) }
                            DropdownMenu(fillMenu, { fillMenu = false }) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(0, 0xFFFFF3C4, 0xFFCDEFD1, 0xFFCFE3FF, 0xFFFFD6D6, 0xFFE8D5FF, 0xFFE0E0E0).forEach { col ->
                                        val argb = col.toInt()
                                        Box(Modifier.size(36.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch).background(if (argb == 0) Color.Transparent else Color(argb))
                                            .border(1.dp, MaterialTheme.colorScheme.outline, `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch)
                                            .clickable(onClickLabel = if (argb == 0) stringResource(R.string.no_fill) else stringResource(R.string.fill_colour)) { fillMenu = false; applyFmt { c -> c.copy(fill = argb) } }, contentAlignment = Alignment.Center) {
                                            if (argb == 0) Icon(Icons.Rounded.Close, null, Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // Grid. Row numbers always stay in view; frozen rows / columns too. All scrollable rows share one horizontal scroll.
                    // Zoom (pinch, Ctrl + wheel, Ctrl +/-) scales cells, headers and text together.
                    val zf = zoom.value
                    val rowH = 40.dp * zf; val headH = 36.dp * zf; val hdrW = 48.dp * zf
                    val defW = if (win.compact) 104.dp else 124.dp
                    fun colW(c: Int): Dp = (s.colWidths[c]?.let { (it * CHAR_DP).dp.coerceIn(24.dp, 640.dp) } ?: defW) * zf
                    val rows = maxOf(100, s.rows + 30); val cols = maxOf(14, s.cols + 4)
                    val fRows = s.freezeRows.coerceIn(0, rows); val fCols = s.freezeCols.coerceIn(0, cols)
                    // Horizontal position of the scrolling columns, in pixels. Kept here rather than in a horizontalScroll: a wide sheet is far
                    // wider than a layout may be (about 262,000 px, so roughly 960 columns), and only the columns in view are composed anyway.
                    val hPos = remember { mutableFloatStateOf(0f) }
                    val line = MaterialTheme.colorScheme.outlineVariant
                    val density = LocalDensity.current
                    val frozenEdge = MaterialTheme.colorScheme.outline
                    // One cell, or the part of a merged range on row r from column c to column `to` (the value and format are the anchor's,
                    // shown on the range's first row; lines inside the range are not drawn).
                    @Composable fun cell(r: Int, c: Int, m: Merge? = null, to: Int = c) {
                        val ar = m?.r1 ?: r; val ac = m?.c1 ?: c
                        val v = if (m == null || (r == ar && c <= ac)) s.value(ar, ac) else ""
                        val sel = if (m == null) r == selR && c == selC else s.mergeCovering(selR, selC) == m
                        val cf = s.lookOf(ar, ac)
                        val inRange = ancR >= 0 && (r in r1..r2 || wholeCols) && (c in c1..c2 || wholeRows)
                        val w = if (to > c) (c..to).fold(0.dp) { a, k -> a + colW(k) } else colW(c)
                        val edge = if (sel) MaterialTheme.colorScheme.primary else line
                        val edgeModifier = if (m == null) Modifier.border(if (sel) 2.dp else 0.5.dp, edge) else Modifier.drawBehind {
                            val t = (if (sel) 2.dp else 0.5.dp).toPx()
                            drawRect(edge, size = androidx.compose.ui.geometry.Size(t, size.height))
                            drawRect(edge, topLeft = androidx.compose.ui.geometry.Offset(size.width - t, 0f), size = androidx.compose.ui.geometry.Size(t, size.height))
                            if (r == m.r1) drawRect(edge, size = androidx.compose.ui.geometry.Size(size.width, t))
                            if (r == m.r2) drawRect(edge, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - t), size = androidx.compose.ui.geometry.Size(size.width, t))
                        }
                        // The cell's own fill stays visible under the selection tint, and its text is drawn in a colour that reads on
                        // what is actually behind it (a file's black text on the dark theme's grid, dark ink on a selected light fill).
                        val base = if (cf.fill != 0) Color(cf.fill) else if (header && r == 0) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface
                        val tint = if (sel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else if (inRange) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f) else null
                        val behind = tint?.compositeOver(base) ?: base
                        val ink = cellInk(cf.color, behind, cf.fill == 0, MaterialTheme.colorScheme.onSurface)
                        Box(Modifier.size(w, rowH).then(edgeModifier)
                            .background(base).then(if (tint != null) Modifier.background(tint) else Modifier)
                            // Tap selects the cell (Shift + click extends); a long press extends the selection to this cell, so a range
                            // can be picked by touch: tap one corner, long-press the other.
                            .combinedClickable(onClickLabel = selectCellFmt.format(refName(ar, ac)), onLongClickLabel = extendLabel, onLongClick = {
                                if (editing) commit(false)
                                if (ancR < 0 || wholeCols || wholeRows) { ancR = selR; ancC = selC }
                                selR = ar; selC = ac; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); runCatching { fr.requestFocus() }
                            }) {
                                if (editing) commit(false)
                                if (shiftHeld) { if (ancR < 0) { ancR = selR; ancC = selC } } else { ancR = -1; ancC = -1 }
                                selR = ar; selC = ac; runCatching { fr.requestFocus() }
                            }.padding(horizontal = 8.dp), contentAlignment = when (cf.align) { 1 -> Alignment.CenterStart; 2 -> Alignment.Center; 3 -> Alignment.CenterEnd; else -> if (v is Double) Alignment.CenterEnd else Alignment.CenterStart }) {
                            Text(if (v is Double) fmtNum(v, cf.num) else fmt(v), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = when (cf.align) { 1 -> TextAlign.Start; 2 -> TextAlign.Center; 3 -> TextAlign.End; else -> if (v is Double) TextAlign.End else TextAlign.Start },
                                // On a fill, ink follows the fill's lightness (a fill comes from the file, so it can be any colour, including dark ones).
                                color = if (v is SheetErr) MaterialTheme.colorScheme.error else ink,
                                style = MaterialTheme.typography.bodyMedium.let { it.copy(fontSize = it.fontSize * zf) }.copy(fontWeight = if (cf.bold) androidx.compose.ui.text.font.FontWeight.Bold else if (header && r == 0) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                                    fontStyle = if (cf.italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
                                    textDecoration = if (cf.underline) androidx.compose.ui.text.style.TextDecoration.Underline else null))
                            val f = s.filter
                            if (m == null && f != null && r == f.row && c in f.c1..f.c2) {
                                val on = c in f.cols
                                ExIconButton(onClick = { filterCol = c }, modifier = Modifier.align(Alignment.CenterEnd).size(28.dp)) {
                                    Icon(if (on) Icons.Rounded.FilterAlt else Icons.Rounded.ArrowDropDown, stringResource(R.string.filter_column, colName(c)), Modifier.size(18.dp),
                                        tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    @Composable fun colHead(c: Int) {
                        // Tap selects the whole column; Shift + click or a long press extends to several columns.
                        val on = if (wholeCols) c in c1..c2 else c == selC
                        Box(Modifier.size(colW(c), headH).border(0.5.dp, line).background(if (wholeCols && on) MaterialTheme.colorScheme.primary else if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .combinedClickable(onClickLabel = stringResource(R.string.select_column, colName(c)), onLongClickLabel = extendLabel,
                                onLongClick = { if (editing) commit(false); selectCols(if (wholeCols) ancC else selC, c); haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }) {
                                if (editing) commit(false); selectCols(if (shiftHeld) (if (wholeCols) ancC else selC) else c, c); runCatching { fr.requestFocus() }
                            }, contentAlignment = Alignment.Center) {
                            Text(colName(c), style = MaterialTheme.typography.labelMedium.let { it.copy(fontSize = it.fontSize * zf.coerceAtMost(1.6f)) }.copy(fontFamily = Mono), color = if (wholeCols && on) MaterialTheme.colorScheme.onPrimary else Color.Unspecified)
                            val resizeLabel = stringResource(R.string.resize_column, colName(c))
                            // Drag the right edge to resize the column (a resize pointer with a mouse).
                            Box(Modifier.align(Alignment.CenterEnd).width(12.dp).fillMaxHeight()
                                .pointerHoverIcon(PointerIcon(android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW))
                                .semantics { contentDescription = resizeLabel }
                                .pointerInput(c) { detectHorizontalDragGestures(onDragEnd = { dirty = true }) { ch, dx ->
                                    ch.consume(); val now = colW(c).value / zf + dx / density.density / zf
                                    s.colWidths[c] = (now / CHAR_DP).coerceIn(2f, 53f)
                                } })
                        }
                    }
                    // Only the scrolling columns in view are composed (a sheet can be 16,384 columns wide): xs holds each column's left edge
                    // in pixels, and the visible window is found by binary search on the scroll position.
                    val xs = FloatArray(cols - fCols + 1).also { a -> for (i in 0 until cols - fCols) a[i + 1] = a[i] + with(density) { colW(fCols + i).toPx() } }
                    val xsNow = rememberUpdatedState(xs)
                    var viewW by remember { mutableIntStateOf(0) }
                    val shown by remember(fCols) { derivedStateOf {
                        val a = xsNow.value; val n = a.size - 1; val left = hPos.floatValue; val right = left + (if (viewW > 0) viewW else 4000).toFloat()
                        var i = java.util.Arrays.binarySearch(a, left).let { if (it < 0) -it - 2 else it }.coerceIn(0, n)
                        var j = java.util.Arrays.binarySearch(a, right).let { if (it < 0) -it - 1 else it + 1 }.coerceIn(0, n)
                        i = (i - 2).coerceAtLeast(0); j = (j + 2).coerceAtMost(n)
                        (fCols + i) to (fCols + j)
                    } }
                    val maxX = (xs.last() - viewW).coerceAtLeast(0f)
                    val maxXNow = rememberUpdatedState(maxX)
                    if (hPos.floatValue > maxX) hPos.floatValue = maxX
                    val hState = androidx.compose.foundation.gestures.rememberScrollableState { d ->
                        val old = hPos.floatValue; val now = (old - d).coerceIn(0f, maxXNow.value); hPos.floatValue = now; old - now
                    }
                    // Keyboard and taps move the selection; keep its column in view.
                    LaunchedEffect(selC, viewW) {
                        val i = selC - fCols
                        if (i in 0 until xs.size - 1 && viewW > 0) {
                            val l = xs[i]; val r = xs[i + 1]; val x = hPos.floatValue
                            val to = if (l < x) l else if (r > x + viewW) r - viewW else x
                            if (to != x) androidx.compose.animation.core.animate(x, to.coerceIn(0f, maxXNow.value)) { v, _ -> hPos.floatValue = v }
                        }
                    }
                    /** The scrolling part of a row: only the columns in view, moved by the scroll position. */
                    @Composable fun scrolled(modifier: Modifier = Modifier, content: @Composable (Int, Int) -> Unit) {
                        val (a, b) = shown
                        Box(modifier.clipToBounds()) {
                            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).offset { IntOffset((xs[a - fCols] - hPos.floatValue).roundToInt(), 0) }) { content(a, b) }
                        }
                    }
                    // Cells from..until-1 of row r; a merged range is one wide cell (split at the frozen edge if it crosses it).
                    @Composable fun cells(r: Int, from: Int, until: Int) {
                        var c = from
                        while (c < until) {
                            val m = s.mergeCovering(r, c)
                            if (m == null) { cell(r, c); c++ } else { val end = minOf(m.c2, until - 1); cell(r, c, m, end); c = end + 1 }
                        }
                    }
                    @Composable fun gridRow(r: Int) {
                        Row(Modifier.fillMaxWidth()) {
                            val on = if (wholeRows) r in r1..r2 else r == selR
                            Box(Modifier.size(hdrW, rowH).border(0.5.dp, line).background(if (wholeRows && on) MaterialTheme.colorScheme.primary else if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                                .combinedClickable(onClickLabel = selectRowFmt.format((r + 1).toString()), onLongClickLabel = extendLabel,
                                    onLongClick = { if (editing) commit(false); selectRows(if (wholeRows) ancR else selR, r); haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }) {
                                    if (editing) commit(false); selectRows(if (shiftHeld) (if (wholeRows) ancR else selR) else r, r); runCatching { fr.requestFocus() }
                                }, contentAlignment = Alignment.Center) {
                                Text("${r + 1}", style = MaterialTheme.typography.labelSmall.let { it.copy(fontSize = it.fontSize * zf.coerceAtMost(1.6f)) }, color = if (wholeRows && on) MaterialTheme.colorScheme.onPrimary else Color.Unspecified)
                            }
                            cells(r, 0, fCols)
                            if (fCols > 0) Box(Modifier.width(2.dp).height(rowH).background(frozenEdge))
                            scrolled(Modifier.weight(1f)) { a, b -> cells(r, a, b) }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().zoomGestures(zoom).scrollable(hState, androidx.compose.foundation.gestures.Orientation.Horizontal)) {
                    LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
                        stickyHeader {
                            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                                Row(Modifier.fillMaxWidth()) {
                                    // The corner selects the whole sheet.
                                    Box(Modifier.size(hdrW, headH).border(0.5.dp, line).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .clickable(onClickLabel = selectAllLabel) { if (editing) commit(false); selR = 0; selC = 0; ancR = lastRow; ancC = lastCol; runCatching { fr.requestFocus() } }, contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.SelectAll, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    for (c in 0 until fCols) colHead(c)
                                    if (fCols > 0) Box(Modifier.width(2.dp).height(headH).background(frozenEdge))
                                    scrolled(Modifier.weight(1f).onSizeChanged { viewW = it.width }) { a, b -> for (c in a until b) colHead(c) }
                                }
                                for (r in 0 until fRows) gridRow(r)
                                if (fRows > 0) HorizontalDivider(thickness = 2.dp, color = frozenEdge)
                            }
                        }
                        val bodyRows = (fRows until rows).filter { s.rowVisible(it) }   // rows a filter hides are left out
                        items(bodyRows, key = { it }) { r -> gridRow(r) }
                    }
                    ZoomBar(zoom, Modifier.align(Alignment.BottomEnd).padding(12.dp))
                    }
                    // Status: column stats + sheet tabs
                    val nums = if (ancR >= 0) (r1..r2).flatMap { r -> (c1..c2).mapNotNull { c -> s.value(r, c) as? Double } } else (0 until s.rows).mapNotNull { r -> s.value(r, selC) as? Double }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            // Tapping the current sheet's tab opens its menu: rename, duplicate, delete.
                            itemsIndexed(wb!!.sheets) { i, sh -> Box {
                                FilterChip(selected = i == si, onClick = { if (i == si) tabMenu = i else { si = i; selR = 0; selC = 0; ancR = -1; ancC = -1 } }, label = { Text(sh.name) },
                                    trailingIcon = if (i == si) ({ Icon(Icons.Rounded.ArrowDropDown, stringResource(R.string.sheet_options), Modifier.size(18.dp)) }) else null)
                                DropdownMenu(tabMenu == i, { tabMenu = -1 }) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { tabMenu = -1; renaming = i })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.duplicate)) }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }, onClick = { tabMenu = -1; if (wb!!.duplicateSheet(i) != null) { si = i + 1; dirty = true } })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, enabled = wb!!.sheets.size > 1, onClick = {
                                        tabMenu = -1; if (wb!!.removeSheet(i)) { undo.clear(); redo.clear(); si = si.coerceAtMost(wb!!.sheets.lastIndex); selR = 0; selC = 0; dirty = true } })
                                }
                            } }
                            item { ExIconButton(onClick = { wb!!.addSheet(Sheet("Sheet${wb!!.sheets.size + 1}")); si = wb!!.sheets.lastIndex; dirty = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.add_sheet)) } }
                        }
                        s.filter?.let { f -> val total = (f.row + 1 until s.rows).count(); val shownN = (f.row + 1 until s.rows).count { s.rowVisible(it) }
                            if (shownN < total) Text(stringResource(R.string.rows_shown, shownN, total), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                        if (nums.isNotEmpty()) Text(if (ancR >= 0) stringResource(R.string.range_stats, refName(r1, c1) + ":" + refName(r2, c2), nums.size, fmt(nums.sum()), fmt(nums.average())) else stringResource(R.string.col_stats, colName(selC), nums.size, fmt(nums.sum()), fmt(nums.average())), style = MaterialTheme.typography.labelSmall.copy(fontFamily = Mono), maxLines = 1)
                    }
                }
            }
        }
    }

    if (showCharts) sheet?.let { sh -> ChartsSheet(sh, { dirty = true }, { showCharts = false }) }
    if (showCond) sheet?.let { sh ->
        // A range selection is used as is; a single cell suggests its column's data (below the header row).
        val start = if (header && sh.rows > 1) 1 else 0
        val initial = if (ancR >= 0 && (r1 != r2 || c1 != c2)) refName(r1, c1) + ":" + refName(r2, c2)
            else refName(start, selC) + ":" + refName(maxOf(start, sh.rows - 1), selC)
        CondFormatSheet(sh, initial, beforeChange = { push() }, onChanged = { dirty = true }, onDismiss = { showCond = false })
    }
    if (showValid) sheet?.let { sh ->
        val start = if (header && sh.rows > 1) 1 else 0
        val initial = if (ancR >= 0 && (r1 != r2 || c1 != c2)) refName(r1, c1) + ":" + refName(r2, c2)
            else refName(start, selC) + ":" + refName(maxOf(start, sh.rows - 1, start + 99), selC)
        ValidationSheet(sh, initial, beforeChange = { push() }, onChanged = { dirty = true }, onDismiss = { showValid = false })
    }
    filterCol?.let { c -> sheet?.let { sh -> FilterSheet(sh, c, { dirty = true }) { filterCol = null } } }
    if (showFind) sheet?.let { sh ->
        var q by remember { mutableStateOf("") }; var rep by remember { mutableStateOf("") }
        val hits = remember(q) { if (q.isEmpty()) emptyList() else findCells(sh, q) }
        AlertDialog(onDismissRequest = { showFind = false }, title = { Text(stringResource(R.string.find_replace)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(q, { q = it }, singleLine = true, label = { Text(stringResource(R.string.find)) },
                    supportingText = { if (q.isNotEmpty() && hits.isEmpty()) Text(stringResource(R.string.no_matches)) else if (hits.isNotEmpty()) Text("${hits.size}") })
                OutlinedTextField(rep, { rep = it }, singleLine = true, label = { Text(stringResource(R.string.replace_with)) })
            } },
            confirmButton = { Row {
                ExTextButton(enabled = hits.isNotEmpty(), onClick = {
                    val next = hits.firstOrNull { (r, c) -> r > selR || (r == selR && c > selC) } ?: hits.first()
                    selR = next.first; selC = next.second; ancR = -1; ancC = -1
                }) { Text(stringResource(R.string.find_next)) }
                ExTextButton(enabled = hits.isNotEmpty(), onClick = {
                    push(); val n = replaceCells(sh, q, rep); if (n > 0) dirty = true; showFind = false; toast(ctx.getString(R.string.replaced_n, n))
                }) { Text(stringResource(R.string.replace_all)) }
            } }, dismissButton = { ExTextButton(onClick = { showFind = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (renaming >= 0) wb?.sheets?.getOrNull(renaming)?.let { sh ->
        var name by remember { mutableStateOf(sh.name) }
        val ok = name.trim() == sh.name || wb!!.nameOk(name, sh)
        AlertDialog(onDismissRequest = { renaming = -1 }, title = { Text(stringResource(R.string.rename)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, isError = !ok, label = { Text(stringResource(R.string.sheet_name)) },
                supportingText = { if (!ok) Text(stringResource(R.string.sheet_name_taken)) }) },
            confirmButton = { ExTextButton(enabled = ok, onClick = { if (name.trim() != sh.name) { wb!!.renameSheet(sh, name); dirty = true }; renaming = -1 }) { Text(stringResource(R.string.rename)) } },
            dismissButton = { ExTextButton(onClick = { renaming = -1 }) { Text(stringResource(R.string.cancel)) } })
    }
    if (showName) {
        var name by remember { mutableStateOf(suggested ?: "Spreadsheet") }; var ext by remember { mutableIntStateOf(0) }
        AlertDialog(onDismissRequest = { showName = false }, title = { Text(stringResource(R.string.save_spreadsheet)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.file_name)) }); ConnectedChoice(listOf(".xlsx", ".ods", ".csv"), ext, { ext = it }) } },
            confirmButton = { ExTextButton(enabled = name.isNotBlank(), onClick = {
                val fname = name.trim().replace('/', '-') + listOf(".xlsx", ".ods", ".csv")[ext]; showName = false
                scope.launch { docUri = withContext(Dispatchers.IO) { ctx.saveToLibrary(fname) { Formats.writeSheet(wb!!, fname, it) } }; dirty = false; Drafts.clear(ctx, draftKey); toast(ctx.getString(R.string.saved_to_folder, APP_FOLDER)) }
            }) { Text(stringResource(R.string.save)) } }, dismissButton = { ExTextButton(onClick = { showName = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (showDiscard) AlertDialog(onDismissRequest = { showDiscard = false }, title = { Text(stringResource(R.string.unsaved_changes)) }, text = { Text(stringResource(R.string.save_before_leaving)) },
        confirmButton = { ExTextButton(onClick = { showDiscard = false; save { onBack() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { Row { ExTextButton(onClick = { showDiscard = false }) { Text(stringResource(R.string.keep_editing)) }; ExTextButton(onClick = { showDiscard = false; dirty = false; Drafts.clear(ctx, draftKey); onBack() }) { Text(stringResource(R.string.discard)) } } })
    draft?.let { f ->
        RestoreDraftDialog(f, onRestore = {
            draft = null
            scope.launch { runCatching { withContext(Dispatchers.IO) { f.inputStream().use { Formats.readSheet(it, "xlsx") } } }.onSuccess { wb = it; si = 0; dirty = true } }
        }, onDiscard = { draft = null; Drafts.clear(ctx, draftKey) })
    }
}

/** WCAG contrast ratio of two colours (1 to 21). */
internal fun contrast(a: Color, b: Color): Float { val x = a.luminance(); val y = b.luminance(); return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f) }

/**
 * A cell's text colour: the file's own colour where it reads on [behind], else dark or light ink by the background's lightness
 * ([theme] on the plain grid, so it follows light and dark mode).
 */
internal fun cellInk(argb: Int, behind: Color, plainGrid: Boolean, theme: Color): Color {
    val auto = if (plainGrid && contrast(theme, behind) >= 3f) theme else if (behind.luminance() > 0.4f) Color(0xFF1B1B1F) else Color.White
    if (argb == 0) return auto
    val own = Color(argb)
    return if (contrast(own, behind) >= 2.2f) own else auto
}

/** Dp per character of column width (Excel's default 8.43 characters is about the default 104 dp column). */
private const val CHAR_DP = 12.3f
