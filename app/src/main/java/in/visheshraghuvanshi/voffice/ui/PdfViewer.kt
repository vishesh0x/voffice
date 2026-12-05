package `in`.visheshraghuvanshi.voffice.ui

import `in`.visheshraghuvanshi.voffice.core.copyToCache
import `in`.visheshraghuvanshi.voffice.core.Printing
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.annotation.StringRes
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.ViewSidebar
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.voffice.MainActivity
import `in`.visheshraghuvanshi.voffice.core.*
import `in`.visheshraghuvanshi.voffice.prefs
import kotlin.math.ceil
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R
import androidx.compose.ui.res.pluralStringResource

private sealed interface VState {
    data object Loading : VState
    data class Need(val wrong: Boolean) : VState
    data class Fail(val msg: String) : VState
    data class Ready(val src: PdfSource) : VState
}

enum class ReadMode(@StringRes val label: Int) { Continuous(R.string.read_mode_scroll), Single(R.string.read_mode_single), TwoUp(R.string.read_mode_two_up) }

class ZoomState { var scale by mutableFloatStateOf(1f); var offsetX by mutableFloatStateOf(0f) }

/** Ctrl + mouse wheel (or touchpad scroll) zooms, as in desktop viewers; plain scrolling still scrolls. */
fun Modifier.ctrlWheelZoom(z: ZoomState) = pointerInput(z) {
    awaitPointerEventScope {
        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            if (ev.type == PointerEventType.Scroll && ev.keyboardModifiers.isCtrlPressed) {
                val dy = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                if (dy != 0f) {
                    z.scale = (z.scale * if (dy < 0) 1.1f else 1f / 1.1f).coerceIn(1f, 5f)
                    if (z.scale <= 1.02f) { z.scale = 1f; z.offsetX = 0f }
                }
                ev.changes.forEach { it.consume() }
            }
        }
    }
}

/** Pinch to zoom + pan. Single-finger drags stay with the list unless already zoomed in. */
fun Modifier.pinchZoom(z: ZoomState, list: LazyListState?, width: Float) = ctrlWheelZoom(z).pointerInput(width) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = ev.changes.count { it.pressed }
            if (pressed >= 2 || z.scale > 1.02f) {
                val zoom = ev.calculateZoom(); val pan = ev.calculatePan()
                if (pressed >= 2) z.scale = (z.scale * zoom).coerceIn(1f, 5f)
                val maxX = width * (z.scale - 1f) / 2f
                z.offsetX = if (z.scale <= 1.02f) 0f else (z.offsetX + pan.x).coerceIn(-maxX, maxX)
                list?.dispatchRawDelta(-pan.y / z.scale)
                ev.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (ev.changes.any { it.pressed })
    }
}

/** Invert + 180° hue rotation: light/dark flips but colours keep their hue, so photos and charts stay recognisable. */
private val Invert = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    0.574f, -1.430f, -0.144f, 0f, 255f,
    -0.426f, -0.430f, -0.144f, 0f, 255f,
    -0.426f, -1.430f, 0.856f, 0f, 255f,
    0f, 0f, 0f, 1f, 0f)))
private val Sepia = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    0.62f, 0.31f, 0.07f, 0f, 0f, 0.28f, 0.66f, 0.06f, 0f, 0f, 0.22f, 0.43f, 0.35f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
private val Dim = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    0.72f, 0f, 0f, 0f, 0f, 0f, 0.72f, 0f, 0f, 0f, 0f, 0f, 0.72f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
val PageModes = listOf(R.string.as_printed, R.string.sepia, R.string.dim, R.string.invert)

val PdfToolList = listOf(
    Triple("organize", R.string.organize_pages, Icons.Rounded.ViewModule),
    Triple("annotate", R.string.draw_sign, Icons.Rounded.Draw),
    Triple("form", R.string.fill_form, Icons.Rounded.EditNote),
    Triple("redact", R.string.redact, Icons.Rounded.VisibilityOff),
    Triple("SPLIT", R.string.split, Icons.AutoMirrored.Rounded.CallSplit),
    Triple("EXTRACT", R.string.extract_pages, Icons.Rounded.ContentCut),
    Triple("DELETE", R.string.delete_pages, Icons.Rounded.DeleteSweep),
    Triple("ROTATE", R.string.rotate, Icons.AutoMirrored.Rounded.RotateRight),
    Triple("COMPRESS", R.string.compress, Icons.Rounded.Compress),
    Triple("PROTECT", R.string.protect, Icons.Rounded.Lock),
    Triple("WATERMARK", R.string.watermark, Icons.Rounded.WaterDrop),
    Triple("NUMBERS", R.string.page_numbers, Icons.Rounded.Tag),
    Triple("TEXT", R.string.extract_text, Icons.AutoMirrored.Rounded.Article),
    Triple("TO_IMAGES", R.string.save_as_images, Icons.Rounded.Image),
    Triple("CROP", R.string.crop_pages, Icons.Rounded.Crop),
    Triple("PROPERTIES", R.string.pdf_properties, Icons.Rounded.Info),
    Triple("TO_WORD", R.string.pdf_to_word, Icons.Rounded.Description),
    Triple("TO_EXCEL", R.string.pdf_to_excel, Icons.Rounded.TableChart),
)

@Composable
fun PdfViewerScreen(uri: Uri, onBack: () -> Unit, onTool: (String, Uri) -> Unit, closeIcon: Boolean = false) {
    val ctx = LocalContext.current
    val win = LocalWin.current
    val scope = rememberCoroutineScope()
    val settings by ctx.prefs.settings.collectAsState(Settings())
    // Bookmark and comment changes are saved to an edited copy in the library; the viewer then shows that copy ([shown]).
    var edited by remember(uri) { mutableStateOf<Uri?>(null) }
    var editRev by remember(uri) { mutableIntStateOf(0) }
    val shown = edited ?: uri
    val meta = remember(shown, editRev) { ctx.queryMeta(shown) }
    var password by remember(uri) { mutableStateOf<String?>(null) }
    var state by remember(uri, password) { mutableStateOf<VState>(VState.Loading) }
    var keepPage by remember(uri) { mutableIntStateOf(-1) }

    LaunchedEffect(shown, editRev, password) {
        if (editRev == 0) state = VState.Loading
        state = withContext(Dispatchers.IO) {
            try { VState.Ready(PdfSource.open(ctx, shown, if (edited != null) null else password)) }
            catch (e: PasswordRequired) { VState.Need(false) }
            catch (e: WrongPassword) { VState.Need(true) }
            catch (e: Throwable) { VState.Fail(ctx.openFailure(shown, e, ctx.getString(R.string.file_cant_be_opened))) }
        }
        if (state is VState.Ready) ctx.recordOpened(shown)
    }
    val current0 = state   // capture: onDispose must close the source that was *replaced*, not the new one
    DisposableEffect(current0) { onDispose { (current0 as? VState.Ready)?.src?.close() } }
    KeepScreenOn()

    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { dst ->
        if (dst != null) scope.launch(Dispatchers.IO) { ctx.copyTo((state as? VState.Ready)?.src?.effectiveUri ?: uri, dst) }
    }

    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var hitMap by remember { mutableStateOf<Map<Int, List<NRect>>>(emptyMap()) }
    val hits = remember(hitMap) { hitMap.keys.toList() }
    var hitIdx by remember { mutableIntStateOf(0) }
    var noMatch by remember { mutableStateOf(false) }
    var current by remember { mutableIntStateOf(0) }
    var jump by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var modeSel by remember { mutableStateOf(ReadMode.Continuous) }
    // The page appearance is a reading choice, never a side-effect of the app theme.
    var readMode by remember(settings.pageMode) { mutableIntStateOf(settings.pageMode) }
    val tint: ColorFilter? = when (readMode) { 1 -> Sepia; 2 -> Dim; 3 -> Invert; else -> null }
    var showModes by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showTools by remember { mutableStateOf(false) }
    var showPanel by remember { mutableStateOf(false) }
    var showGoto by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun go(p: Int) { jump = p to System.nanoTime() }
    HandoffEffect(uri, Kind.PDF, current)
    val ready = state as? VState.Ready
    LaunchedEffect(ready) { if (ready != null) Handoff.takePending()?.let { go(it.first) } }
    LaunchedEffect(ready) { if (ready != null && keepPage >= 0) { go(keepPage.coerceAtMost(ready.src.pageCount - 1)); keepPage = -1 } }
    var editing by remember { mutableStateOf(false) }
    /** Runs [op] on the shown file; the first change makes "<name> (edited).pdf" in the library, later ones overwrite it. */
    fun applyEdit(op: PdfEdit) {
        val r = ready ?: return
        if (editing) return
        editing = true
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = java.io.File(ctx.cacheDir, "edit_${System.nanoTime()}.pdf")
                    try {
                        op(r.src.effectiveUri, tmp)
                        val e = edited
                        if (e == null) {
                            val dir = java.io.File(ctx.cacheDir, "edit_${System.nanoTime()}").apply { mkdirs() }
                            val named = java.io.File(dir, meta.name.substringBeforeLast('.') + " (edited).pdf")
                            try { tmp.copyTo(named); ctx.publish(named) } finally { named.delete(); dir.delete() }
                        }
                        else { ctx.contentResolver.openOutputStream(e, "wt")!!.use { o -> tmp.inputStream().use { it.copyTo(o) } }; e }
                    } finally { tmp.delete() }
                }
            }
            editing = false
            res.onSuccess { u ->
                val first = edited == null
                keepPage = current; edited = u; editRev++
                if (first) android.widget.Toast.makeText(ctx, ctx.getString(R.string.pdf_saved_edited, ctx.queryMeta(u).name), android.widget.Toast.LENGTH_SHORT).show()
            }.onFailure { android.widget.Toast.makeText(ctx, ctx.getString(R.string.pdf_edit_failed, it.message ?: ""), android.widget.Toast.LENGTH_LONG).show() }
        }
    }
    val count = ready?.src?.pageCount ?: 0
    val mode = if (win.book) ReadMode.TwoUp else modeSel

    fun runSearch() {
        val s = ready?.src ?: return
        scope.launch {
            noMatch = false
            hitMap = withContext(Dispatchers.IO) { runCatching { ctx.pdfSearchHits(s.effectiveUri, query) }.getOrDefault(emptyMap()) }
            hitIdx = 0
            if (hits.isEmpty()) noMatch = true else go(hits[0])
        }
    }

    val zoom = remember(uri) { ZoomState() }
    fun zoomBy(f: Float) { zoom.scale = (zoom.scale * f).coerceIn(1f, 5f); if (zoom.scale <= 1.02f) { zoom.scale = 1f; zoom.offsetX = 0f } }
    fun printPdf() {
        val src = (state as? VState.Ready)?.src ?: return
        android.widget.Toast.makeText(ctx, R.string.print_preparing, android.widget.Toast.LENGTH_SHORT).show()
        scope.launch {
            val f = withContext(Dispatchers.IO) { runCatching { ctx.copyToCache(src.effectiveUri, "print_${System.nanoTime()}.pdf") }.getOrNull() }
            if (f != null) Printing.pdf(ctx, f, meta.name) else android.widget.Toast.makeText(ctx, R.string.cant_print, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    Scaffold(
        modifier = Modifier.onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when {
                e.isCtrlPressed && e.key == Key.F -> { searching = true; true }
                e.isCtrlPressed && e.key == Key.P -> { printPdf(); true }
                e.isCtrlPressed && (e.key == Key.Equals || e.key == Key.Plus || e.key == Key.NumPadAdd) -> { zoomBy(1.25f); true }
                e.isCtrlPressed && (e.key == Key.Minus || e.key == Key.NumPadSubtract) -> { zoomBy(0.8f); true }
                e.isCtrlPressed && (e.key == Key.Zero || e.key == Key.NumPad0) -> { zoomBy(0f); true }
                e.key == Key.PageDown || e.key == Key.DirectionRight -> { go((current + 1).coerceAtMost(count - 1)); true }
                e.key == Key.PageUp || e.key == Key.DirectionLeft -> { go((current - 1).coerceAtLeast(0)); true }
                e.key == Key.MoveHome -> { go(0); true }
                e.key == Key.MoveEnd -> { go(count - 1); true }
                else -> false
            }
        }.focusRequester(focus).focusTarget(),
        topBar = {
            TopAppBar(
                navigationIcon = { ExIconButton(onClick = { if (searching) { searching = false; hitMap = emptyMap(); query = "" } else onBack() }) {
                    Icon(if (searching || closeIcon) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack, stringResource(if (closeIcon || searching) R.string.close else R.string.back)) } },
                title = {
                    if (searching) {
                        val f = remember { FocusRequester() }
                        LaunchedEffect(Unit) { f.requestFocus() }
                        TextField(query, { query = it; noMatch = false }, Modifier.fillMaxWidth().focusRequester(f), singleLine = true,
                            placeholder = { Text(stringResource(R.string.find_in_document)) }, isError = noMatch,
                            supportingText = if (noMatch) ({ Text(stringResource(R.string.no_matches)) }) else null,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent))
                    } else Text(meta.name, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                },
                actions = {
                    if (!searching) ExIconButton(onClick = { searching = true }, enabled = ready != null) { Icon(Icons.Rounded.Search, stringResource(R.string.search_in_document)) }
                    if (win.compact || win.tabletop) ExIconButton(onClick = { showPanel = true }, enabled = ready != null) { Icon(Icons.AutoMirrored.Rounded.ViewSidebar, stringResource(R.string.pages_and_bookmarks)) }
                    Box {
                        ExIconButton(onClick = { showModes = true }) { Icon(Icons.Rounded.Contrast, stringResource(R.string.page_appearance)) }
                        DropdownMenu(showModes, { showModes = false }) {
                            PageModes.forEachIndexed { i, label ->
                                DropdownMenuItem(text = { Text(stringResource(label)) }, leadingIcon = { if (i == readMode) Icon(Icons.Rounded.Check, null) }, onClick = { readMode = i; showModes = false })
                            }
                        }
                    }
                    Box {
                        ExIconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_actions)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.go_to_page)) }, leadingIcon = { Icon(Icons.Rounded.Pin, null) }, onClick = { menu = false; showGoto = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.pdf_tools)) }, leadingIcon = { Icon(Icons.Rounded.Handyman, null) }, onClick = { menu = false; showTools = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.print)) }, leadingIcon = { Icon(Icons.Rounded.Print, null) }, onClick = { menu = false; printPdf() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = { menu = false; ctx.share(shown) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.save_a_copy)) }, leadingIcon = { Icon(Icons.Rounded.SaveAlt, null) }, onClick = { menu = false; saveCopy.launch(meta.name) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.open_in_new_window)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) }, onClick = {
                                menu = false; ctx.openInNewWindow(shown)
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.copy_page_text)) }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }, onClick = {
                                menu = false
                                val r = state as? VState.Ready
                                if (r != null) scope.launch {
                                    val t = withContext(Dispatchers.IO) { runCatching { PdfOps.pageText(ctx, r.src.effectiveUri, current) }.getOrDefault("") }.trim()
                                    if (t.isEmpty()) android.widget.Toast.makeText(ctx, R.string.no_text_on_page, android.widget.Toast.LENGTH_SHORT).show()
                                    else { runCatching { ctx.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText(ctx.getString(R.string.page_n, current + 1), t)) }
                                        if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(ctx, R.string.page_text_copied, android.widget.Toast.LENGTH_SHORT).show() }
                                }
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.document_info)) }, leadingIcon = { Icon(Icons.Rounded.Info, null) }, onClick = { menu = false; showInfo = true })
                        }
                    }
                },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(if (readMode == 3) Color(0xFF0B0B0B) else MaterialTheme.colorScheme.surfaceContainer)) {
            when (val s = state) {
                is VState.Loading -> LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp))
                is VState.Fail -> EmptyState(Icons.Rounded.ErrorOutline, stringResource(R.string.cant_open_pdf), s.msg, Modifier.align(Alignment.Center))
                is VState.Need -> PasswordDialog(s.wrong, onBack) { password = it }
                is VState.Ready -> {
                    val body: @Composable (Modifier) -> Unit = { m ->
                        Reader(s.src, mode, tint, jump, hitMap, { current = it }, m, zoom)
                    }
                    if (win.tabletop) {
                        Column(Modifier.fillMaxSize()) {
                            body(Modifier.weight(1f))
                            HorizontalDivider()
                            Box(Modifier.weight(1f)) { SidePanel(s.src, current, ::go, ::applyEdit, editRev) }
                        }
                    } else if (win.expanded) {
                        Row(Modifier.fillMaxSize()) {
                            Surface(Modifier.width(280.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surface) { SidePanel(s.src, current, ::go, ::applyEdit, editRev) }
                            VerticalDivider()
                            body(Modifier.weight(1f))
                        }
                    } else body(Modifier.fillMaxSize())

                    if (!win.tabletop) {
                        HorizontalFloatingToolbar(expanded = true, shape = `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.toolbar,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                            leadingContent = {
                                if (hits.isNotEmpty()) ExIconButton(onClick = { hitIdx = (hitIdx - 1 + hits.size) % hits.size; go(hits[hitIdx]) }) { Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.previous_match)) }
                                else ExIconButton(onClick = { go((current - 1).coerceAtLeast(0)) }, enabled = current > 0) { Icon(Icons.AutoMirrored.Rounded.NavigateBefore, stringResource(R.string.previous_page)) }
                            },
                            trailingContent = {
                                if (hits.isNotEmpty()) ExIconButton(onClick = { hitIdx = (hitIdx + 1) % hits.size; go(hits[hitIdx]) }) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.next_match)) }
                                else ExIconButton(onClick = { go((current + 1).coerceAtMost(count - 1)) }, enabled = current < count - 1) { Icon(Icons.AutoMirrored.Rounded.NavigateNext, stringResource(R.string.next_page)) }
                            },
                            content = {
                                ExTextButton(onClick = { showGoto = true }) {
                                    Text(if (hits.isNotEmpty()) stringResource(R.string.match_n_of_m, hitIdx + 1, hits.size, hits[hitIdx] + 1) else "${current + 1} / $count", style = MaterialTheme.typography.labelLarge)
                                }
                                if (!win.book) ExIconButton(onClick = { modeSel = ReadMode.entries[(modeSel.ordinal + 1) % 3] }) {
                                    Icon(when (modeSel) { ReadMode.Continuous -> Icons.Rounded.ViewDay; ReadMode.Single -> Icons.Rounded.CropPortrait; else -> Icons.Rounded.AutoStories }, stringResource(R.string.layout_mode_desc, stringResource(modeSel.label)))
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showPanel && ready != null) ModalBottomSheet(onDismissRequest = { showPanel = false }) {
        Box(Modifier.height(minOf(520, (LocalWin.current.heightDp * 0.7f).toInt()).dp)) { SidePanel(ready.src, current, { showPanel = false; go(it) }, ::applyEdit, editRev) }
    }
    if (showTools) ModalBottomSheet(onDismissRequest = { showTools = false }) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text(stringResource(R.string.tools_for_this_pdf), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PdfToolList.forEach { (id, label, icon) ->
                    AssistChip(onClick = { showTools = false; onTool(id, ready?.src?.effectiveUri ?: uri) }, label = { Text(stringResource(label)) }, leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) })
                }
            }
        }
    }
    if (showGoto) {
        var t by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { showGoto = false }, title = { Text(stringResource(R.string.go_to_page_2)) },
            text = { OutlinedTextField(t, { t = it.filter(Char::isDigit) }, singleLine = true, label = { Text("1 – $count") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
            confirmButton = { ExTextButton(onClick = { t.toIntOrNull()?.let { go((it - 1).coerceIn(0, (count - 1).coerceAtLeast(0))) }; showGoto = false }) { Text(stringResource(R.string.go)) } },
            dismissButton = { ExTextButton(onClick = { showGoto = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (showInfo) AlertDialog(onDismissRequest = { showInfo = false }, title = { Text(stringResource(R.string.document_info)) },
        text = { Text(meta.name + "\n" + pluralStringResource(R.plurals.pages_n, count, count) + "\n" + (if (meta.size > 0) niceSize(meta.size) else "")) },
        confirmButton = { ExTextButton(onClick = { showInfo = false }) { Text(stringResource(R.string.ok)) } })
}

@Composable
private fun PasswordDialog(wrong: Boolean, onCancel: () -> Unit, onSubmit: (String) -> Unit) {
    var pw by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onCancel, icon = { Icon(Icons.Rounded.Lock, null) }, title = { Text(stringResource(R.string.this_pdf_is_protected)) },
        text = { OutlinedTextField(pw, { pw = it }, singleLine = true, label = { Text(stringResource(R.string.password)) }, isError = wrong,
            supportingText = if (wrong) ({ Text(stringResource(R.string.wrong_password_try_again)) }) else null,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onSubmit(pw) })) },
        confirmButton = { ExTextButton(onClick = { onSubmit(pw) }, enabled = pw.isNotEmpty()) { Text(stringResource(R.string.unlock)) } },
        dismissButton = { ExTextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun Reader(src: PdfSource, mode: ReadMode, tint: ColorFilter?, jump: Pair<Int, Long>?, marks: Map<Int, List<NRect>>, onPage: (Int) -> Unit, modifier: Modifier, zoom: ZoomState) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val maxPage: Dp = if (mode == ReadMode.Continuous) minOf(maxWidth, 860.dp) else maxWidth
        if (mode == ReadMode.Continuous) {
            val pageW = maxPage - 24.dp
            val widthPx = with(density) { (pageW.toPx() * 1.3f).toInt() }
            val list = rememberLazyListState()
            LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex }.collect(onPage) }
            LaunchedEffect(jump) { jump?.let { list.animateScrollToItem(it.first) } }
            Box(Modifier.fillMaxSize().pinchZoom(zoom, list, constraints.maxWidth.toFloat())
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoom.scale = if (zoom.scale > 1.2f) 1f else 2.2f; zoom.offsetX = 0f }) }) {
                LazyColumn(Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.scale; scaleY = zoom.scale; translationX = zoom.offsetX },
                    contentPadding = PaddingValues(top = 12.dp, bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    items(src.pageCount) { i -> PageImage(src, i, widthPx, tint, Modifier.width(pageW), marks[i]) }
                }
            }
        } else {
            val spread = if (mode == ReadMode.TwoUp) 2 else 1
            val pager = rememberPagerState { ceil(src.pageCount / spread.toFloat()).toInt() }
            val widthPx = with(density) { (maxWidth / spread).toPx().toInt() }
            LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { onPage(it * spread) } }
            LaunchedEffect(jump) { jump?.let { pager.animateScrollToPage(it.first / spread) } }
            HorizontalPager(pager, Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), pageSpacing = 12.dp) { p ->
                Row(Modifier.fillMaxSize().padding(bottom = 80.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    for (k in 0 until spread) {
                        val idx = p * spread + k
                        if (idx < src.pageCount) Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = if (spread == 2) (if (k == 0) Alignment.CenterEnd else Alignment.CenterStart) else Alignment.Center) {
                            PageImage(src, idx, widthPx, tint, Modifier, marks[idx])
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageImage(src: PdfSource, i: Int, widthPx: Int, tint: ColorFilter?, modifier: Modifier, marks: List<NRect>? = null) {
    val ratio by produceState(0.707f, src, i) { value = withContext(Dispatchers.IO) { runCatching { src.ratio(i) }.getOrDefault(0.707f) } }
    val bmp by produceState<Bitmap?>(null, src, i, widthPx) { value = withContext(Dispatchers.IO) { runCatching { src.render(i, widthPx) }.getOrNull() } }
    Box(modifier.aspectRatio(ratio).clip(RoundedCornerShape(4.dp)).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))) {
        bmp?.let { Image(it.asImageBitmap(), stringResource(R.string.page_n, i + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, colorFilter = tint) }
            ?: LoadingIndicator(Modifier.align(Alignment.Center).size(36.dp))
        if (!marks.isNullOrEmpty()) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            marks.forEach { m -> drawRect(Color(0x80FFD54F), androidx.compose.ui.geometry.Offset(m.l * size.width, m.t * size.height), androidx.compose.ui.geometry.Size((m.r - m.l) * size.width, (m.b - m.t) * size.height)) }
        }
    }
}

/** Thumbnails, bookmarks and comments, shown as a permanent side panel on large windows and in a sheet on phones. */
@Composable
fun SidePanel(src: PdfSource, current: Int, onGo: (Int) -> Unit, onEdit: ((PdfEdit) -> Unit)? = null, rev: Int = 0) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val outline by produceState(emptyList<OutlineItem>(), src, rev) { value = withContext(Dispatchers.IO) { ctx.pdfOutline(src.effectiveUri) } }
    val comments by produceState(emptyList<PdfComment>(), src, rev, tab) { if (tab == 2) value = withContext(Dispatchers.IO) { runCatching { PdfOps.comments(ctx, src.effectiveUri) }.getOrDefault(emptyList()) } }
    Column(Modifier.fillMaxSize()) {
        ConnectedChoice(listOf(stringResource(R.string.pages), stringResource(R.string.bookmarks), stringResource(R.string.comments)), tab, { tab = it }, Modifier.padding(12.dp))
        when (tab) {
            0 -> {
                val list = rememberLazyListState()
                LaunchedEffect(current) { runCatching { list.animateScrollToItem(current) } }
                LazyColumn(state = list, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize()) {
                    items(src.pageCount) { i ->
                        val b by produceState<Bitmap?>(null, src, i) { value = withContext(Dispatchers.IO) { runCatching { src.render(i, 240) }.getOrNull() } }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClickLabel = stringResource(R.string.go_to_page_2)) { onGo(i) }) {
                            Box(Modifier.width(132.dp).aspectRatio(0.707f).clip(RoundedCornerShape(6.dp)).background(Color.White)
                                .border(if (i == current) 3.dp else 1.dp, if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))) {
                                b?.let { Image(it.asImageBitmap(), stringResource(R.string.page_n_thumbnail, i + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                            }
                            Text("${i + 1}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
            1 -> BookmarksEditor(outline, current, onGo, onEdit)
            else -> CommentsPane(comments, current, onGo, onEdit)
        }
    }
}
