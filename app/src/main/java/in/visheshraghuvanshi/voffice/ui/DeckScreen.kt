package `in`.visheshraghuvanshi.voffice.ui

import `in`.visheshraghuvanshi.voffice.core.Drafts
import `in`.visheshraghuvanshi.voffice.office.Templates
import `in`.visheshraghuvanshi.voffice.core.Printing
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.produceState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.voffice.core.*
import `in`.visheshraghuvanshi.voffice.office.*
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.office.detect
import `in`.visheshraghuvanshi.voffice.office.draw
import `in`.visheshraghuvanshi.voffice.office.exportPdf

@Composable
fun SlideCanvas(slide: SlideM, deck: Deck, modifier: Modifier = Modifier, border: Boolean = true) {
    // A slide is rendered once, on a background thread, into a cached bitmap: scrolling and recomposition only show a picture.
    // (Drawing it in the draw phase ran the whole renderer, text layout and picture scaling, on the UI thread for every redraw.)
    val shape = RoundedCornerShape(8.dp)
    BoxWithConstraints(modifier.aspectRatio(deck.wPt / deck.hPt).clip(shape).background(if (slide.layer) Color.Transparent else Color(slide.bg ?: android.graphics.Color.WHITE))
        .then(if (border) Modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), shape) else Modifier)) {
        val wPx = SlideBitmaps.bucket(constraints.maxWidth)
        if (wPx <= 0) return@BoxWithConstraints
        // produceState keeps its value when the keys change, so a slot that moves to another slide (presenter view, a pager page
        // reused) must replace the picture explicitly, not only when it is empty.
        val bmp by produceState(SlideBitmaps.cached(slide, wPx), slide, wPx) {
            value = SlideBitmaps.cached(slide, wPx) ?: withContext(Dispatchers.Default) { SlideBitmaps.render(slide, deck, wPx) }
        }
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}

/** Rendered slides, by slide and width (rounded up to 64 px so small layout changes reuse them), sized to an eighth of the heap. */
object SlideBitmaps {
    private class Key(val slide: SlideM, val w: Int) {
        override fun equals(other: Any?) = other is Key && other.slide === slide && other.w == w
        override fun hashCode() = System.identityHashCode(slide) * 31 + w
    }
    private val cache = object : android.util.LruCache<Key, android.graphics.Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: Key, value: android.graphics.Bitmap) = value.byteCount
    }
    fun bucket(px: Int) = if (px <= 0) 0 else ((px + 63) / 64) * 64
    fun cached(slide: SlideM, w: Int): android.graphics.Bitmap? = cache.get(Key(slide, w))
    fun render(slide: SlideM, deck: Deck, w: Int): android.graphics.Bitmap {
        cached(slide, w)?.let { return it }
        val h = (w * deck.hPt / deck.wPt).toInt().coerceAtLeast(1)
        val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        Pptx.draw(android.graphics.Canvas(b), slide, w.toFloat(), h.toFloat(), deck.wPt)
        cache.put(Key(slide, w), b)
        return b
    }
}

/** open & present .pptx, build outline decks, export .pptx / PDF. */
@Composable
fun DeckScreen(uri: Uri?, onBack: () -> Unit, closeIcon: Boolean = false, template: String? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val win = LocalWin.current
    val snack = remember { SnackbarHostState() }
    var doc by remember(uri) { mutableStateOf<DeckDoc?>(null) }
    var staticDeck by remember(uri) { mutableStateOf<Deck?>(null) }   // .odp: viewable, convertible
    var editing by remember(uri) { mutableStateOf(false) }
    val outline = remember(uri) { mutableStateListOf<BSlide>() }
    var outlineMode by remember(uri) { mutableStateOf(uri == null) }
    var themeIdx by remember { mutableIntStateOf(0) }
    var current by remember { mutableIntStateOf(0) }
    var docUri by remember(uri) { mutableStateOf(uri) }
    var dirty by remember(uri) { mutableStateOf(false) }
    val draftKey = remember(uri) { Drafts.key(uri, "deck") }
    var draft by remember(uri) { mutableStateOf<java.io.File?>(null) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var presenting by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var showName by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    // Undo / redo for in-place editing: the package as it was before each change (typing is grouped), within a memory budget.
    val undo = remember(uri) { ArrayDeque<ByteArray>() }; val redo = remember(uri) { ArrayDeque<ByteArray>() }
    var historyVer by remember(uri) { mutableIntStateOf(0) }
    var lastTyped by remember(uri) { mutableLongStateOf(0L) }
    var selectedObj by remember(uri) { mutableStateOf<Int?>(null) }
    LaunchedEffect(current) { selectedObj = null }
    fun snap(d: DeckDoc) = java.io.ByteArrayOutputStream().also { d.write(it) }.toByteArray()
    fun reopen(b: ByteArray, like: DeckDoc): DeckDoc = if (like is OdpDoc) OdpDoc(readZip(b.inputStream())) else PptxDoc(readZip(b.inputStream()))
    fun push(stack: ArrayDeque<ByteArray>, b: ByteArray) { stack.addLast(b); while (stack.size > 1 && (stack.size > 30 || stack.sumOf { it.size.toLong() } > 64L shl 20)) stack.removeFirst() }
    fun edit(typing: Boolean, block: (DeckDoc) -> Unit) {
        val d = doc ?: return
        val now = System.currentTimeMillis()
        if (!typing || now - lastTyped > 1500) { push(undo, snap(d)); redo.clear(); historyVer++ }
        lastTyped = if (typing) now else 0L
        block(d); dirty = true
    }
    fun undoStep() { val d = doc ?: return; val b = undo.removeLastOrNull() ?: return; push(redo, snap(d)); doc = reopen(b, d); dirty = true; selectedObj = null; lastTyped = 0L; historyVer++ }
    fun redoStep() { val d = doc ?: return; val b = redo.removeLastOrNull() ?: return; push(undo, snap(d)); doc = reopen(b, d); dirty = true; selectedObj = null; lastTyped = 0L; historyVer++ }
    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            val img = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(u)!!.use { ImageBlock.from(it.readBytes(), maxSide = 2000) } }.getOrNull() }
            var ok = false
            if (img != null) edit(false) { ok = it.addPicture(current, img) }
            if (!ok) snack.showSnackbar(ctx.getString(R.string.cant_add_picture))
        }
    }
    var sourceName by remember { mutableStateOf<String?>(null) }
    val title = remember(docUri, sourceName) { docUri?.let { ctx.queryMeta(it).name } ?: sourceName ?: "Untitled.pptx" }
    fun toast(s: String) { scope.launch { snack.showSnackbar(s) } }

    LaunchedEffect(uri) {
        if (uri == null) {
            if (template != null && template != "blank") { val (o, t) = Templates.deck(template); outline.addAll(o.map { BSlide(it.title, it.body, it.notes) }); themeIdx = t; sourceName = templateName(ctx, Kind.SLIDES, template) + ".pptx" }
            else {
                outline.addAll(listOf(BSlide(ctx.getString(R.string.deck_starter_title_1), ""), BSlide(ctx.getString(R.string.deck_starter_title_2), ctx.getString(R.string.deck_starter_body))))
                draft = withContext(Dispatchers.IO) { Drafts.find(ctx, draftKey) }
            }
            return@LaunchedEffect
        }
        try {
            val nm = ctx.queryMeta(uri).name
            // In-place editing keeps every part of the package, so .pptm / .ppsx / .potx save back as themselves.
            when (withContext(Dispatchers.IO) { Formats.detect(ctx, uri, nm) }) {
                "ppt" -> { // legacy binary: read as real slides into the full editor; Save writes a .pptx copy
                    val bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
                    val imported = withContext(Dispatchers.IO) { runCatching { PptRead.open(bytes) }.getOrNull() }
                    if (imported != null) doc = imported
                    else { outline.addAll(withContext(Dispatchers.IO) { Formats.legacy { Legacy.readPpt(bytes) } }); outlineMode = true }   // damaged drawing: the text at least
                    docUri = null; sourceName = nm.substringBeforeLast('.') + ".pptx"; ctx.recordOpened(uri)
                }
                "odp" -> { doc = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { OdpDoc(readZip(it)) } }; ctx.recordOpened(uri)
                    // Templates and flat files (.otp, .fodp) open as a copy: Save writes a new .odp instead of changing their format.
                    if (Formats.opensAsCopy(nm, "odp")) { docUri = null; sourceName = nm.substringBeforeLast('.') + ".odp" } }
                else -> { doc = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { PptxDoc(readZip(it)) } }; ctx.recordOpened(uri)
                    if (Formats.opensAsCopy(nm, "pptx")) { docUri = null; sourceName = nm.substringBeforeLast('.') + ".pptx" } }
            }
        }
        catch (e: Throwable) { error = ctx.openFailure(uri, e, ctx.getString(R.string.cant_open_presentation_msg)) }
        if (error == null) draft = withContext(Dispatchers.IO) { Drafts.find(ctx, draftKey) }
        // A slide show file (.ppsx, .pps) starts presenting, as in PowerPoint; Back returns to the editor.
        if (error == null && draft == null && ctx.queryMeta(uri).name.substringAfterLast('.', "").lowercase() in setOf("ppsx", "ppsm", "pps")) presenting = true
    }
    val d0 = doc; val ver = d0?.version
    val importedDeck = remember(d0, ver) { d0?.deck() }
    val outlineDeck by remember { derivedStateOf { outlineToDeck(outline.toList(), BThemes[themeIdx]) } }   // re-built only when the outline changes
    val deck: Deck? = if (outlineMode) outlineDeck else (staticDeck ?: importedDeck)
    val count = deck?.slides?.size ?: 0
    HandoffEffect(docUri, Kind.SLIDES, current)
    LaunchedEffect(count > 0) { if (count > 0) Handoff.takePending()?.let { current = it.first.coerceIn(0, count - 1) } }
    if (current >= count && count > 0) current = count - 1

    val pptxOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.presentationml.presentation")) { dst ->
        val d = deck; if (dst != null && d != null) scope.launch(Dispatchers.IO) { ctx.contentResolver.openOutputStream(dst)!!.use { val pd = doc; if (pd is PptxDoc && !outlineMode) pd.write(it) else Pptx.write(d, it) } }
    }
    val pdfOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { dst ->
        val d = deck; if (dst != null && d != null) scope.launch(Dispatchers.IO) { ctx.contentResolver.openOutputStream(dst)!!.use { Pptx.exportPdf(d, it) }; toast(ctx.getString(R.string.pdf_exported)) }
    }
    fun printDeck() {
        val d = deck ?: return
        toast(ctx.getString(R.string.print_preparing))
        scope.launch {
            val f = withContext(Dispatchers.IO) { runCatching { Printing.render(ctx, title) { Pptx.exportPdf(d, it) } }.getOrNull() }
            if (f != null) Printing.pdf(ctx, f, title) else toast(ctx.getString(R.string.cant_print))
        }
    }
    fun save(after: () -> Unit = {}) {
        val d = deck ?: return
        val t = docUri
        if (t == null) { showName = true; return }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { ctx.writeBack(t) { val pd = doc; if (pd != null && !outlineMode) pd.write(it) else Pptx.write(d, it) } }
            if (ok) { dirty = false; Drafts.clear(ctx, draftKey); toast(ctx.getString(R.string.saved)); after() } else { toast(ctx.getString(R.string.read_only_choose_copy)); pptxOut.launch(title) }
        }
    }
    BackHandler(enabled = dirty) { showDiscard = true }
    DraftOnStop(draftKey, dirty, deck?.let { d -> { os -> val pd = doc; if (pd != null && !outlineMode) pd.write(os) else Pptx.write(d, os) } })
    BackHandler(enabled = presenting) { presenting = false }

    fun editorPanel(m: Modifier) = @Composable {
        Column(m.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val s = outline.getOrNull(current)
            if (s != null) {
                Text(stringResource(R.string.slide_n, current + 1), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(s.title, { s.title = it; dirty = true }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.title)) }, singleLine = true)
                OutlinedTextField(s.body, { s.body = it; dirty = true }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.bullets_one_per_line)) }, minLines = 4)
                OutlinedTextField(s.notes, { s.notes = it; dirty = true }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.speaker_notes)) }, minLines = 2)
            }
            Text(stringResource(R.string.theme), style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(BThemes) { i, t ->
                    FilterChip(selected = i == themeIdx, onClick = { themeIdx = i; dirty = true }, label = { Text(t.name) },
                        leadingIcon = { Box(Modifier.size(14.dp).clip(RoundedCornerShape(7.dp)).background(Color(t.accent)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(7.dp))) })
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExOutlinedButton(onClick = { outline.add(current + 1, BSlide(ctx.getString(R.string.new_slide), "")); current += 1; dirty = true }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.add)) }
                ExOutlinedButton(onClick = { outline.getOrNull(current)?.let { outline.add(current + 1, BSlide(it.title, it.body, it.notes)); current += 1; dirty = true } }) { Icon(Icons.Rounded.ContentCopy, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.duplicate)) }
                ExOutlinedButton(enabled = current > 0, onClick = { outline.add(current - 1, outline.removeAt(current)); current -= 1; dirty = true }) { Icon(Icons.Rounded.ArrowUpward, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.up)) }
                ExOutlinedButton(enabled = current < outline.lastIndex, onClick = { outline.add(current + 1, outline.removeAt(current)); current += 1; dirty = true }) { Icon(Icons.Rounded.ArrowDownward, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.down)) }
                ExOutlinedButton(enabled = outline.size > 1, onClick = { outline.removeAt(current); current = current.coerceAtMost(outline.lastIndex); dirty = true }) { Icon(Icons.Rounded.Delete, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.delete)) }
            }
        }
    }

    fun textPanel(m: Modifier) = @Composable {
        val d = doc; val dk = deck
        if (d != null && dk != null) SlideEditPanel(d, dk, current, m, ::edit, { current = it.coerceIn(0, (d.deck().slides.size - 1).coerceAtLeast(0)) }, selectedObj, { selectedObj = it }) { pickPicture.launch(arrayOf("image/*")) }
    }

    // The screen itself takes keyboard focus, so F5 / Ctrl+S / Ctrl+P work before anything is clicked.
    val rootFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { rootFocus.requestFocus() } }
    val slideZoom = remember(uri) { ZoomState() }
    KeepScreenOn()
    LaunchedEffect(current, editing) { if (editing) { slideZoom.scale = 1f; slideZoom.offsetX = 0f } }
    Scaffold(
        modifier = Modifier.focusRequester(rootFocus).focusTarget().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || presenting) return@onPreviewKeyEvent false
            if (!editing && !outlineMode && zoomKey(e, slideZoom)) return@onPreviewKeyEvent true
            when {
                e.isCtrlPressed && e.key == Key.S -> { if (outlineMode || dirty) save(); true }
                e.isCtrlPressed && e.key == Key.P -> { printDeck(); true }
                editing && e.isCtrlPressed && e.key == Key.Z -> { if (e.isShiftPressed) redoStep() else undoStep(); true }
                editing && e.isCtrlPressed && e.key == Key.Y -> { redoStep(); true }
                e.key == Key.F5 -> { if (count > 0) { if (!e.isShiftPressed) current = 0; presenting = true }; true }   // F5 from the start, Shift+F5 from here
                else -> false
            }
        },
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                navigationIcon = { ExIconButton(onClick = { if (dirty) showDiscard = true else onBack() }) { Icon(if (closeIcon) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack, stringResource(if (closeIcon) R.string.close else R.string.back)) } },
                title = { Text((if (dirty) "● " else "") + title, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
                actions = {
                    if (editing && !outlineMode) {
                        val h = historyVer
                        ExIconButton(onClick = { undoStep() }, enabled = h >= 0 && undo.isNotEmpty()) { Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.undo)) }
                        if (!win.compact) ExIconButton(onClick = { redoStep() }, enabled = h >= 0 && redo.isNotEmpty()) { Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.redo)) }
                    }
                    if ((outlineMode || editing) && win.compact) ExIconButton(onClick = { showEditor = true }) { Icon(Icons.Rounded.Edit, stringResource(R.string.edit_slide)) }
                    ExIconButton(onClick = { presenting = true }, enabled = count > 0) { Icon(Icons.Rounded.PlayArrow, stringResource(R.string.present)) }
                    SaveAction(outlineMode || dirty) { save() }
                    Box {
                        ExIconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_actions)) }
                        DropdownMenu(menu, { menu = false }) {
                            if (staticDeck != null) DropdownMenuItem(text = { Text(stringResource(R.string.convert_to_editable_outline)) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; outline.addAll(deckToOutline(staticDeck!!)); outlineMode = true; docUri = null; dirty = true; current = 0 })
                            // A new deck starts as a quick outline with a theme; from here on it is edited like any .pptx (text boxes, layouts,
                            // backgrounds, transitions, notes, pictures, free placement).
                            if (outlineMode) DropdownMenuItem(text = { Text(stringResource(R.string.open_slide_editor)) }, leadingIcon = { Icon(Icons.Rounded.Slideshow, null) }, onClick = {
                                menu = false
                                val bytes = java.io.ByteArrayOutputStream().also { Pptx.write(outlineDeck, it) }.toByteArray()
                                doc = PptxDoc(readZip(bytes.inputStream())); outlineMode = false; editing = true; dirty = true; showEditor = false
                            })
                            if (!outlineMode && staticDeck == null) DropdownMenuItem(text = { Text(if (editing) stringResource(R.string.done_editing) else stringResource(R.string.edit_text_slides)) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; editing = !editing })
                            if (editing && !outlineMode && doc != null) DropdownMenuItem(text = { Text(stringResource(R.string.find_replace)) }, leadingIcon = { Icon(Icons.Rounded.FindReplace, null) }, onClick = { menu = false; showFind = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.print)) }, leadingIcon = { Icon(Icons.Rounded.Print, null) }, onClick = { menu = false; printDeck() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.export_as_pdf)) }, leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null) }, onClick = { menu = false; pdfOut.launch(title.substringBeforeLast('.') + ".pdf") })
                            DropdownMenuItem(text = { Text(stringResource(R.string.save_a_copy_pptx)) }, leadingIcon = { Icon(Icons.Rounded.SaveAlt, null) }, onClick = { menu = false; pptxOut.launch(title) })
                            docUri?.let { u -> DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = { menu = false; ctx.share(u) }) }
                        }
                    }
                })
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
            val d = deck
            when {
                error != null -> EmptyState(Icons.Rounded.ErrorOutline, stringResource(R.string.cant_open_presentation), error!!, Modifier.align(Alignment.Center))
                d == null -> LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp))
                else -> {
                    val thumbs: @Composable () -> Unit = {
                        if (win.compact) LazyRow(contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(d.slides) { i, s -> Thumb(i, s, d, i == current) { current = i } }
                        } else LazyColumn(Modifier.width(200.dp).fillMaxHeight(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(d.slides) { i, s -> Thumb(i, s, d, i == current) { current = i } }
                        }
                    }
                    val stage: @Composable (Modifier) -> Unit = { m ->
                        Box(m.padding(16.dp), contentAlignment = Alignment.Center) { d.slides.getOrNull(current)?.let { sl ->
                            val dd = doc
                            if (editing && !outlineMode && dd != null && dd.supportsObjects) {
                                // Objects added here can be moved and resized right on the slide.
                                Box(Modifier.fillMaxWidth().widthIn(max = 1000.dp).aspectRatio(d.wPt / d.hPt)) {
                                    SlideCanvas(sl, d, Modifier.fillMaxSize())
                                    val objs = remember(dd, dd.version, current) { dd.objects(current) }
                                    ObjectOverlay(objs, selectedObj, { selectedObj = it }, { o, x, y, w, h -> edit(false) { it.updateObject(current, o.id, x, y, w, h, null) } }, Modifier.matchParentSize())
                                }
                            } else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                // Reading: pinch, Ctrl + wheel or Ctrl + = to look closer at small text, then drag to pan.
                                val w = constraints.maxWidth.toFloat()
                                Box(Modifier.fillMaxSize().pinchZoom(slideZoom, null, w), contentAlignment = Alignment.Center) {
                                    SlideCanvas(sl, d, Modifier.fillMaxWidth().widthIn(max = 1000.dp).graphicsLayer { scaleX = slideZoom.scale; scaleY = slideZoom.scale; translationX = slideZoom.offsetX })
                                }
                            }
                        } }
                    }
                    if (win.compact && !editing && !outlineMode) {
                        // Reading on a phone: every slide full width in one scroll (no small stage floating in empty space).
                        val list = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = current.coerceIn(0, d.slides.lastIndex))
                        LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex }.collect { current = it } }
                        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                        val w = constraints.maxWidth.toFloat()
                        LazyColumn(Modifier.fillMaxSize().pinchZoom(slideZoom, list, w).graphicsLayer { scaleX = slideZoom.scale; scaleY = slideZoom.scale; translationX = slideZoom.offsetX },
                            state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            itemsIndexed(d.slides) { i, s ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SlideCanvas(s, d, Modifier.fillMaxWidth().shadow(3.dp, MaterialTheme.shapes.small).clip(MaterialTheme.shapes.small), border = false)
                                    Text("${i + 1} / ${d.slides.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        }
                    } else if (win.compact) Column(Modifier.fillMaxSize()) { stage(Modifier.weight(1f).fillMaxWidth()); thumbs() }
                    else Row(Modifier.fillMaxSize()) {
                        thumbs(); VerticalDivider()
                        stage(Modifier.weight(1f).fillMaxHeight())
                        if (outlineMode) { VerticalDivider(); editorPanel(Modifier.width(340.dp).fillMaxHeight())() } else if (editing) { VerticalDivider(); textPanel(Modifier.width(340.dp).fillMaxHeight())() }
                    }
                }
            }
        }
    }

    if (showEditor && (outlineMode || editing)) ModalBottomSheet(onDismissRequest = { showEditor = false }) { (if (outlineMode) editorPanel(Modifier.fillMaxWidth().padding(bottom = 24.dp)) else textPanel(Modifier.fillMaxWidth().padding(bottom = 24.dp)))() }

    if (presenting && deck != null) {
        // Hidden slides are skipped in the show (as in PowerPoint and Impress), unless every slide is hidden.
        val all = deck!!
        val shown = remember(all) { all.slides.indices.filter { !all.slides[it].hidden }.ifEmpty { all.slides.indices.toList() } }
        val showDeck = remember(all, shown) { Deck(shown.map { all.slides[it] }, all.wPt, all.hPt) }
        val start = remember { shown.indexOfFirst { it >= current }.let { if (it < 0) shown.lastIndex else it } }
        SlideShow(showDeck, start, { current = shown.getOrElse(it) { current } }) { presenting = false }
    }
    if (showFind) doc?.let { dd ->
        FindReplaceDialog(dd, { showFind = false }) { find, rep ->
            var done = 0; edit(false) { done = it.replaceAll(find, rep) }
            showFind = false; toast(ctx.getString(R.string.replaced_n, done))
        }
    }
    if (showName) {
        var name by remember { mutableStateOf(outline.firstOrNull()?.title?.take(40)?.trim().orEmpty().ifBlank { "Presentation" }) }
        AlertDialog(onDismissRequest = { showName = false }, title = { Text(stringResource(R.string.save_presentation)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, suffix = { Text(stringResource(R.string.pptx)) }, label = { Text(stringResource(R.string.file_name)) }) },
            confirmButton = { ExTextButton(enabled = name.isNotBlank(), onClick = {
                val fname = name.trim().replace('/', '-') + ".pptx"; showName = false
                scope.launch { docUri = withContext(Dispatchers.IO) { ctx.saveToLibrary(fname) { val pd = doc; if (pd != null && !outlineMode) pd.write(it) else Pptx.write(deck!!, it) } }; dirty = false; Drafts.clear(ctx, draftKey); toast(ctx.getString(R.string.saved_to_folder, APP_FOLDER)) }
            }) { Text(stringResource(R.string.save)) } }, dismissButton = { ExTextButton(onClick = { showName = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (showDiscard) AlertDialog(onDismissRequest = { showDiscard = false }, title = { Text(stringResource(R.string.unsaved_changes)) }, text = { Text(stringResource(R.string.save_before_leaving)) },
        confirmButton = { ExTextButton(onClick = { showDiscard = false; save { onBack() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { Row { ExTextButton(onClick = { showDiscard = false }) { Text(stringResource(R.string.keep_editing)) }; ExTextButton(onClick = { showDiscard = false; dirty = false; Drafts.clear(ctx, draftKey); onBack() }) { Text(stringResource(R.string.discard)) } } })
    draft?.let { f ->
        RestoreDraftDialog(f, onRestore = {
            draft = null
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { val z = f.inputStream().use { readZip(it) }; if (z.containsKey("content.xml")) OdpDoc(z) else PptxDoc(z) } }
                    .onSuccess { doc = it; outlineMode = false; staticDeck = null; current = 0; dirty = true }
            }
        }, onDiscard = { draft = null; Drafts.clear(ctx, draftKey) })
    }
}

@Composable
private fun Thumb(i: Int, s: SlideM, d: Deck, on: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClickLabel = stringResource(R.string.go_to_slide_n, i + 1)) { onClick() }) {
        Box(Modifier.width(150.dp).border(if (on) 3.dp else 0.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(10.dp)).padding(2.dp)) {
            SlideCanvas(s, d, Modifier.fillMaxWidth().graphicsLayer { alpha = if (s.hidden) 0.45f else 1f })
            if (s.hidden) Icon(Icons.Rounded.VisibilityOff, stringResource(R.string.hidden_slide), Modifier.align(Alignment.Center).size(28.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.icon).padding(4.dp), tint = MaterialTheme.colorScheme.onSurface)
        }
        Text("${i + 1}", style = MaterialTheme.typography.labelSmall, textDecoration = if (s.hidden) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
    }
}



/** Find & replace over the slides' editable text. */
@Composable
private fun FindReplaceDialog(d: DeckDoc, onDismiss: () -> Unit, onReplace: (String, String) -> Unit) {
    var find by remember { mutableStateOf("") }; var rep by remember { mutableStateOf("") }
    val n = remember(find, d.version) { d.countMatches(find) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.find_replace)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(find, { find = it }, singleLine = true, label = { Text(stringResource(R.string.find)) }, supportingText = { if (find.isNotEmpty()) Text(pluralStringResource(R.plurals.matches, n, n)) })
            OutlinedTextField(rep, { rep = it }, singleLine = true, label = { Text(stringResource(R.string.replace_with)) })
        } },
        confirmButton = { ExTextButton(enabled = n > 0, onClick = { onReplace(find, rep) }) { Text(stringResource(R.string.replace_all)) } },
        dismissButton = { ExTextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } })
}
