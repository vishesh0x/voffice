package `in`.visheshraghuvanshi.voffice.ui

import `in`.visheshraghuvanshi.voffice.core.Drafts
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material3.AssistChip
import `in`.visheshraghuvanshi.voffice.office.Runs
import `in`.visheshraghuvanshi.voffice.office.Notes
import `in`.visheshraghuvanshi.voffice.office.Templates
import androidx.compose.material.icons.automirrored.rounded.*
import `in`.visheshraghuvanshi.voffice.office.DocHistory
import `in`.visheshraghuvanshi.voffice.core.Printing
import androidx.compose.ui.input.key.isShiftPressed
import kotlinx.coroutines.flow.debounce
import androidx.compose.runtime.snapshotFlow
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.focus.focusTarget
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
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R
import androidx.compose.ui.res.pluralStringResource
import `in`.visheshraghuvanshi.voffice.office.detect
import `in`.visheshraghuvanshi.voffice.office.exportPdf
import `in`.visheshraghuvanshi.voffice.office.readDoc

private const val DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

private fun writeDoc(m: DocModel, name: String, os: java.io.OutputStream) = Formats.writeDoc(m, name, os)

/** paragraph-based rich editor for .docx / .md / .txt with PDF export. */
@Composable
fun WordScreen(uri: Uri?, onBack: () -> Unit, onOpenSaved: (Uri) -> Unit, closeIcon: Boolean = false, template: String? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val win = LocalWin.current
    val snack = remember { SnackbarHostState() }
    var model by remember(uri) { mutableStateOf<DocModel?>(null) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var docUri by remember(uri) { mutableStateOf(uri) }
    var suggested by remember(uri) { mutableStateOf<String?>(null) }
    var dirty by remember(uri) { mutableStateOf(false) }
    // Unsaved changes are written to a draft when the app goes to the background (Android may then close it to free memory) and offered back on the next open.
    val draftKey = remember(uri) { Drafts.key(uri, "docx") }
    var draft by remember(uri) { mutableStateOf<java.io.File?>(null) }
    DraftOnStop(draftKey, dirty, model?.let { m -> { os -> Formats.writeDoc(m, "draft.docx", os) } })
    var focused by remember { mutableIntStateOf(0) }
    // Pictures and tables show as selected, and an empty paragraph shows its hint, only once the user has picked a block: a file
    // that starts with a picture should not open with it selected.
    var touched by remember { mutableStateOf(false) }
    // Paragraphs with keyboard focus right now: the formatting toolbar is shown only while typing (reading shows just the page).
    var typing by remember { mutableIntStateOf(0) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var focusPara by remember { mutableStateOf<Para?>(null) }
    var styleMenu by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showName by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var reader by remember { mutableStateOf<ReadAloud?>(null) }
    DisposableEffect(Unit) { onDispose { reader?.shutdown() } }
    var showDiscard by remember { mutableStateOf(false) }
    var showOutline by remember { mutableStateOf(false) }
    var insertMenu by remember { mutableStateOf(false) }
    var showHF by remember { mutableStateOf(false) }
    var showComments by remember { mutableStateOf(false) }
    var changesSeen by remember(uri) { mutableStateOf(false) }
    /** List item of paragraph [i] (the header, when there is one, is item 0). */
    fun itemOf(i: Int) = i + if (model?.headerOn(1)?.isNotBlank() == true) 1 else 0
    var showTable by remember { mutableStateOf(false) }
    var showFormat by remember { mutableStateOf(false) }
    var showLink by remember { mutableStateOf(false) }
    var showPageSetup by remember { mutableStateOf(false) }
    var showWordCount by remember { mutableStateOf(false) }
    var showSymbols by remember { mutableStateOf(false) }
    var showDate by remember { mutableStateOf(false) }
    var showMerge by remember { mutableStateOf(false) }
    var showWatermark by remember { mutableStateOf(false) }
    var showSpelling by remember { mutableStateOf(false) }
    // Spelling as you type, with the device's spell checker; red wavy lines under words it does not know.
    val speller = remember { Speller(ctx) }
    DisposableEffect(speller) { onDispose { speller.close() } }
    var spellOn by rememberSaveable { mutableStateOf(true) }
    var spellRound by remember { mutableIntStateOf(0) }
    var mergeData by remember { mutableStateOf<MergeData?>(null) }
    var sourceName by remember { mutableStateOf<String?>(null) }
    val title = remember(docUri, sourceName) { docUri?.let { ctx.queryMeta(it).name } ?: sourceName ?: "Untitled.docx" }

    LaunchedEffect(uri) {
        if (uri == null) {
            model = if (template != null && template != "blank") Templates.doc(template) else DocModel(listOf(Para(PStyle.TITLE, ""), Para()))
            if (template != null && template != "blank") { suggested = templateName(ctx, Kind.DOC, template); sourceName = "$suggested.docx" }
            else draft = withContext(Dispatchers.IO) { Drafts.find(ctx, draftKey) }
            return@LaunchedEffect
        }
        try {
            val nm = ctx.queryMeta(uri).name
            val format = withContext(Dispatchers.IO) { Formats.detect(ctx, uri, nm) }
            model = withContext(Dispatchers.IO) { Formats.readDoc(ctx, uri, nm, format, keepChanges = true) }
            // Legacy .doc, .docm / .dotx and files whose content is not what the name says are opened as a copy: the first Save asks
            // for a modern name instead of overwriting the original with something else.
            ctx.recordOpened(uri)
            if (Formats.opensAsCopy(nm, format)) { docUri = null; sourceName = nm; suggested = nm.substringBeforeLast('.') }
            draft = withContext(Dispatchers.IO) { Drafts.find(ctx, draftKey) }
        } catch (e: Throwable) { error = ctx.openFailure(uri, e, ctx.getString(R.string.cant_open_document_msg)) }
    }

    fun toast(s: String) { scope.launch { snack.showSnackbar(s) } }
    // Undo / redo: the document's state is recorded when edits pause (and right before an undo).
    val history = remember(model) { model?.let { DocHistory(it) } }
    LaunchedEffect(history) {
        val m = model ?: return@LaunchedEffect; val h = history ?: return@LaunchedEffect
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        snapshotFlow { m.snapshot() to m.looks }.debounce(600).collect { h.record() }
    }
    /** After undo / redo the paragraphs are new objects: put the cursor back in the paragraph that had it, so typing and keys go on. */
    fun afterHistory() {
        val m = model ?: return
        dirty = true; focused = focused.coerceIn(0, m.paras.size - 1)
        m.paras.getOrNull(focused)?.takeIf { !it.isBlock }?.let { focusPara = it }
    }
    fun undoStep() { if (history?.undo() == true) afterHistory() }
    fun redoStep() { if (history?.redo() == true) afterHistory() }
    fun printDoc() {
        val m = model ?: return
        toast(ctx.getString(R.string.print_preparing))
        scope.launch {
            runCatching { refreshToc(m) }
            val f = withContext(Dispatchers.IO) { runCatching { Printing.render(ctx, title) { Docx.exportPdf(m, it) } }.getOrNull() }
            if (f != null) Printing.pdf(ctx, f, title) else toast(ctx.getString(R.string.cant_print))
        }
    }
    /** Inserts a block after the focused paragraph and keeps an empty paragraph after it so typing can continue. */
    fun insertBlock(block: Para) {
        val m = model ?: return
        val at = (focused + 1).coerceIn(0, m.paras.size)
        m.paras.add(at, block)
        if (at + 1 >= m.paras.size || m.paras[at + 1].isBlock) m.paras.add(at + 1, Para())
        focused = at; dirty = true
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            val img = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(u)!!.use { ImageBlock.from(it.readBytes()) } }.getOrNull() }
            if (img == null) toast(ctx.getString(R.string.cant_read_image)) else insertBlock(Para().also { it.image = img })
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DOCX)) { dst ->
        val m = model; if (dst != null && m != null) { runCatching { refreshToc(m) }; scope.launch(Dispatchers.IO) { ctx.contentResolver.openOutputStream(dst)!!.use { Docx.write(m, it) } } }
    }
    val exportPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { dst ->
        val m = model; if (dst != null && m != null) { runCatching { refreshToc(m) }; scope.launch(Dispatchers.IO) { ctx.contentResolver.openOutputStream(dst)!!.use { Docx.exportPdf(m, it) }; toast(ctx.getString(R.string.pdf_exported)) } }
    }
    // Save a copy as any format Word and Writer offer: the format picked decides the file type and how it is written.
    var copyFormat by remember { mutableStateOf<CopyFormat?>(null) }
    var showSaveAs by remember { mutableStateOf(false) }
    val saveCopy = rememberLauncherForActivityResult(CreateTypedDocument) { dst ->
        val m = model; val f = copyFormat
        if (dst != null && m != null && f != null) { runCatching { refreshToc(m) }; scope.launch(Dispatchers.IO) {
            val ok = runCatching { ctx.contentResolver.openOutputStream(dst)!!.use { f.write(m, title.substringBeforeLast('.'), it) } }.isSuccess
            toast(if (ok) ctx.getString(R.string.saved) else ctx.getString(R.string.couldnt_save_reason, f.ext))
        } }
    }

    fun save(after: () -> Unit = {}) {
        val m = model ?: return
        val t = docUri
        if (t == null) { showName = true; return }
        runCatching { refreshToc(m) }   // the contents follow the headings and pages as they are now
        scope.launch {
            val ok = withContext(Dispatchers.IO) { ctx.writeBack(t) { writeDoc(m, ctx.queryMeta(t).name, it) } }
            val ext = ctx.queryMeta(t).name.substringAfterLast('.', "").lowercase()
            val note = when {
                ext != "docx" && ext != "md" && m.paras.any { it.image != null } -> ctx.getString(R.string.saved_pictures_docx_only)
                ext in setOf("odt", "rtf", "txt") && m.paras.any { it.table != null } -> ctx.getString(R.string.saved_tables_plain, ext)
                else -> ctx.getString(R.string.saved)
            }
            if (ok) { dirty = false; Drafts.clear(ctx, draftKey); toast(note); after() } else { toast(ctx.getString(R.string.read_only_choose_copy)); export.launch(title.substringBeforeLast('.') + ".docx") }
        }
    }
    fun attemptBack() { if (dirty) showDiscard = true else onBack() }
    BackHandler(enabled = dirty) { showDiscard = true }
    BackHandler(enabled = typing > 0) { focusManager.clearFocus(); typing = 0 }   // first Back stops typing, the next one leaves

    val cur = model?.paras?.getOrNull(focused)
    HandoffEffect(docUri, Kind.DOC, focused)
    val listState = rememberLazyListState()
    val zoom = remember(uri) { ViewZoom(0.5f, 3f) }
    KeepScreenOn()
    // The format panel covers the lower part of the screen: bring the paragraph being formatted up to the top.
    val readingAt = reader?.at ?: -1
    LaunchedEffect(readingAt) { if (readingAt >= 0) { focused = readingAt; runCatching { listState.animateScrollToItem(itemOf(readingAt)) } } }
    LaunchedEffect(showFormat) { if (showFormat && model != null) runCatching { listState.animateScrollToItem(itemOf(focused)) } }
    LaunchedEffect(model) { if (model != null) Handoff.takePending()?.let { runCatching { listState.scrollToItem(it.first) } } }
    fun fmt(attr: Int) { cur?.let { it.toggle(attr); dirty = true } }

    // The screen itself takes keyboard focus, so Ctrl+S / Ctrl+P / zoom keys work before any paragraph is tapped.
    val rootFocus = remember { FocusRequester() }
    LaunchedEffect(model != null) { runCatching { rootFocus.requestFocus() } }
    Scaffold(
        modifier = Modifier.focusRequester(rootFocus).focusTarget().onPreviewKeyEvent { e ->
            if (zoomKey(e, zoom)) true
            else if (e.type == KeyEventType.KeyDown && e.isCtrlPressed) when (e.key) {
                Key.S -> { save(); true }; Key.B -> { fmt(0); true }
                Key.I -> { fmt(1); true }; Key.U -> { fmt(2); true }
                Key.K -> { if (cur?.isBlock == false) showLink = true; true }
                Key.F, Key.H -> { showFind = true; true }
                Key.P -> { printDoc(); true }
                // Undo / redo of the whole document (a text field's own undo only knows its paragraph).
                Key.Z -> { if (e.isShiftPressed) redoStep() else undoStep(); true }
                Key.Y -> { redoStep(); true }
                else -> false
            } else false
        },
        snackbarHost = { SnackbarHost(snack) },
        topBar = { Column {
            TopAppBar(
                navigationIcon = { ExIconButton(onClick = { attemptBack() }) { Icon(if (closeIcon) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack, stringResource(if (closeIcon) R.string.close else R.string.back)) } },
                title = { Column {
                    Text((if (dirty) "● " else "") + title, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                    model?.let { Text(pluralStringResource(R.plurals.words, it.wordCount, it.wordCount), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } },
                actions = {
                    if (!win.expanded) ExIconButton(onClick = { showOutline = true }, enabled = model != null) { Icon(Icons.Rounded.FormatListNumbered, stringResource(R.string.outline)) }
                    if (!win.compact || history?.canUndo == true) ExIconButton(onClick = { undoStep() }, enabled = history?.canUndo == true) { Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.undo)) }
                    if (!win.compact || history?.canRedo == true) ExIconButton(onClick = { redoStep() }, enabled = history?.canRedo == true) { Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.redo)) }
                    ExIconButton(onClick = { showFind = true }) { Icon(Icons.Rounded.FindReplace, stringResource(R.string.find_and_replace)) }
                    model?.let { mm -> if (mm.comments.isNotEmpty() || !win.compact) ExIconButton(onClick = { showComments = true }) {
                        BadgedBox(badge = { if (mm.comments.isNotEmpty()) Badge { Text("${mm.comments.size}") } }) { Icon(Icons.AutoMirrored.Rounded.Comment, stringResource(R.string.comments)) }
                    } }
                    SaveAction(dirty || docUri == null, model != null) { save() }
                    Box {
                        ExIconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_actions)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.header_footer)) }, leadingIcon = { Icon(Icons.Rounded.VerticalAlignTop, null) }, onClick = { menu = false; showHF = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.page_setup)) }, leadingIcon = { Icon(Icons.Rounded.CropPortrait, null) }, onClick = { menu = false; showPageSetup = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.read_aloud)) }, leadingIcon = { Icon(Icons.Rounded.RecordVoiceOver, null) }, onClick = {
                                menu = false
                                val m = model
                                if (m != null) (reader ?: ReadAloud(ctx).also { reader = it }).start(m.paras.mapIndexed { i, p -> i to (p.table?.cells?.joinToString(". ") { it.joinToString(", ") } ?: p.text) }, focused) { reader?.shutdown(); reader = null }
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.word_count)) }, leadingIcon = { Icon(Icons.Rounded.Numbers, null) }, onClick = { menu = false; showWordCount = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.print)) }, leadingIcon = { Icon(Icons.Rounded.Print, null) }, onClick = { menu = false; printDoc() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.export_as_pdf)) }, leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null) }, onClick = { menu = false; exportPdf.launch(title.substringBeforeLast('.') + ".pdf") })
                            DropdownMenuItem(text = { Text(stringResource(R.string.save_a_copy_as)) }, leadingIcon = { Icon(Icons.Rounded.SaveAlt, null) }, onClick = { menu = false; showSaveAs = true })
                            model?.let { mm ->
                                DropdownMenuItem(text = { Text(stringResource(R.string.track_changes)) }, leadingIcon = { Icon(Icons.Rounded.RateReview, null) },
                                    trailingIcon = { if (mm.trackChanges) Icon(Icons.Rounded.Check, stringResource(R.string.on)) },
                                    onClick = { menu = false; mm.trackChanges = !mm.trackChanges; toast(ctx.getString(if (mm.trackChanges) R.string.tracking_on else R.string.tracking_off)) })
                                if (mm.hasRevisions) {
                                    val here = cur?.takeIf { p -> p.runs.any { it.rev != 0 } }
                                    if (here != null) {
                                        DropdownMenuItem(text = { Text(stringResource(R.string.accept_change_here)) }, leadingIcon = { Icon(Icons.Rounded.Done, null) }, onClick = { menu = false; mm.resolveChanges(true, here); dirty = true })
                                        DropdownMenuItem(text = { Text(stringResource(R.string.reject_change_here)) }, leadingIcon = { Icon(Icons.Rounded.Close, null) }, onClick = { menu = false; mm.resolveChanges(false, here); dirty = true })
                                    }
                                    DropdownMenuItem(text = { Text(stringResource(R.string.accept_all_changes)) }, leadingIcon = { Icon(Icons.Rounded.DoneAll, null) }, onClick = { menu = false; mm.resolveChanges(true); dirty = true; toast(ctx.getString(R.string.changes_accepted)) })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.reject_all_changes)) }, leadingIcon = { Icon(Icons.Rounded.RemoveDone, null) }, onClick = { menu = false; mm.resolveChanges(false); dirty = true; toast(ctx.getString(R.string.changes_rejected)) })
                                }
                            }
                            DropdownMenuItem(text = { Text(stringResource(R.string.spelling)) }, leadingIcon = { Icon(Icons.Rounded.Spellcheck, null) }, onClick = { menu = false; showSpelling = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.check_spelling)) }, leadingIcon = { Icon(Icons.Rounded.FontDownload, null) },
                                trailingIcon = { if (spellOn) Icon(Icons.Rounded.Check, stringResource(R.string.on)) }, onClick = { menu = false; spellOn = !spellOn })
                            DropdownMenuItem(text = { Text(stringResource(R.string.watermark)) }, leadingIcon = { Icon(Icons.Rounded.WaterDrop, null) }, onClick = { menu = false; showWatermark = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.mail_merge)) }, leadingIcon = { Icon(Icons.Rounded.Contacts, null) }, onClick = { menu = false; showMerge = true })
                            docUri?.let { u -> DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = { menu = false; ctx.share(u) }) }
                        }
                    }
                })
            val fm = model
            if (showFind && fm != null) FindBar(fm, onJump = { pi, a, b ->
                val p = fm.paras.getOrNull(pi) ?: return@FindBar
                focused = pi; scope.launch { runCatching { listState.animateScrollToItem(itemOf(pi)) }; p.jump = TextRange(a, b) }
            }, onChanged = { dirty = true }, onClose = { showFind = false })
            reader?.let { r -> ReadAloudBar(r, onClose = { r.shutdown(); reader = null }) }
        } },
    ) { pad ->
        // The desk behind the pages (shows at the sides on wide windows and between pages everywhere).
        Box(Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.TopCenter) {
            val m = model
            when {
                error != null -> EmptyState(Icons.Rounded.ErrorOutline, stringResource(R.string.cant_open_document), error!!, Modifier.align(Alignment.Center))
                m == null -> LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp))
                else -> {
                    if (win.expanded) Surface(Modifier.align(Alignment.CenterStart).width(248.dp).fillMaxHeight().padding(12.dp), shape = MaterialTheme.shapes.largeIncreased, color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) { OutlineList(m) { idx -> scope.launch { listState.animateScrollToItem(itemOf(idx)) } } }
                    // The document as it looks: white pages with its own margins, fonts, sizes, colours and spacing, and a gap where a new page
                    // starts. Narrow windows keep the text readable (at least ~14.5 sp for body text) and reflow it; wide ones show the real page.
                    // Pinch, Ctrl + wheel or Ctrl +/- zoom: the text grows or shrinks and reflows within the window (wider than the window
                    // never, so there is no sideways scrolling while typing).
                    BoxWithConstraints(Modifier.fillMaxSize().padding(start = if (win.expanded) 260.dp else 0.dp).zoomGestures(zoom), contentAlignment = Alignment.TopCenter) {
                        val page = m.looks.page
                        val gutter = if (win.compact) 10.dp else 24.dp
                        val fit = ((maxWidth - gutter * 2) / page.wPt.dp).coerceAtMost(1.6f) * zoom.value   // dp per point for the real page width
                        val scale = maxOf(fit, 14.5f * zoom.value / m.looks.body.sizePt.coerceAtLeast(6f))    // text never smaller than readable
                        val paperW = minOf(maxWidth - gutter * 2, (page.wPt * scale).dp)
                        val render = DocRender(m.looks, scale, (page.left * fit).dp.coerceIn(16.dp, 96.dp), (page.right * fit).dp.coerceIn(16.dp, 96.dp),
                            (page.top * fit).dp.coerceIn(16.dp, 96.dp), (page.bottom * fit).dp.coerceIn(16.dp, 96.dp))
                        CompositionLocalProvider(LocalDocRender provides render, LocalSpeller provides speller.takeIf { spellOn && it.available }, LocalSpellRound provides spellRound) {
                        LazyColumn(state = listState, modifier = Modifier.width(paperW), contentPadding = PaddingValues(top = gutter, bottom = if (showFormat) 460.dp else 140.dp)) {
                            // Header, as on every printed page (tap to edit)
                            if (m.trackedChanges > 0 && !changesSeen) item(key = "changes") {
                                Surface(Modifier.fillMaxWidth().padding(bottom = 8.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Column {
                                    Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Info, null, Modifier.size(20.dp))
                                        Text(pluralStringResource(R.plurals.tracked_changes_notice, m.trackedChanges, m.trackedChanges), Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.bodySmall)
                                        ExIconButton(onClick = { changesSeen = true }) { Icon(Icons.Rounded.Close, stringResource(R.string.close)) }
                                    }
                                    Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ExTextButton(onClick = { changesSeen = true; m.resolveChanges(true); dirty = true; toast(ctx.getString(R.string.changes_accepted)) }) { Text(stringResource(R.string.accept_all)) }
                                        ExTextButton(onClick = {
                                            changesSeen = true
                                            if (m.hasRevisions) { m.resolveChanges(false); dirty = true; toast(ctx.getString(R.string.changes_rejected)); return@ExTextButton }
                                            val u = uri ?: return@ExTextButton
                                            scope.launch {
                                                val nm = ctx.queryMeta(u).name
                                                val again = withContext(Dispatchers.IO) { runCatching { Formats.readDoc(ctx, u, nm, Formats.detect(ctx, u, nm), rejectChanges = true) }.getOrNull() }
                                                if (again != null) { model = again; dirty = true; toast(ctx.getString(R.string.changes_rejected)) }
                                            }
                                        }) { Text(stringResource(R.string.reject_all)) }
                                    }
                                    }
                                }
                            }
                            m.headerOn(1).takeIf { it.isNotBlank() }?.let { h -> item(key = "header") { HeaderFooterStrip(h) { showHF = true } } }
                            val listNumbers = DocLists.numbers(m.paras)
                            itemsIndexed(m.paras, key = { _, p -> System.identityHashCode(p) }) { i, p ->
                              Box {
                              PaperRow(first = i == 0, last = i == m.paras.lastIndex, pageBreak = p.pageBreak && i > 0,
                                spaceTop = spacing(m, i, top = true), spaceBottom = spacing(m, i, top = false), indent = p.indent) {
                                if (p.image != null) { ImageBlockView(p, touched && focused == i, { focused = i; touched = true }, { dirty = true }, { m.paras.removeAt(i); if (m.paras.isEmpty()) m.paras.add(Para()); dirty = true }); return@PaperRow }
                                if (p.table != null) { TableBlockView(p, touched && focused == i, { focused = i; touched = true }, { dirty = true }, { m.paras.removeAt(i); if (m.paras.isEmpty()) m.paras.add(Para()); dirty = true }); return@PaperRow }
                                val n = listNumbers.getOrElse(i) { 0 }
                                ParaField(p, n, requestFocus = focusPara === p, onFocused = { focused = i; touched = true }, hint = m.paras.size == 1 || (touched && focused == i), onTyping = { on -> typing = (typing + if (on) 1 else -1).coerceAtLeast(0) }, onFocusHandled = { focusPara = null }, onEdited = { dirty = true },
                                    onSplit = { after ->
                                        if (p.style in listOf(PStyle.BULLET, PStyle.NUMBER) && p.text.isEmpty() && after.isEmpty()) { if (p.level > 0) p.level-- else p.style = PStyle.BODY }
                                        else { val np = Para(if (p.style in listOf(PStyle.BULLET, PStyle.NUMBER)) p.style else PStyle.BODY, after).also { it.copyFmtFrom(p); if (it.style == p.style) { it.styleId = p.styleId; it.level = p.level } }
                                            m.paras.add(i + 1, np); focusPara = np }
                                        dirty = true
                                    },
                                    onBackspaceAtStart = {
                                        if (DocLists.isList(p) && p.level > 0) { p.level--; dirty = true }
                                        else if (p.style != PStyle.BODY) { p.style = PStyle.BODY; dirty = true }
                                        else if (i > 0 && !m.paras[i - 1].isBlock) { val prev = m.paras[i - 1]; prev.runs = Runs.norm(prev.runs + p.runs); m.paras.removeAt(i); focusPara = prev; dirty = true }
                                    }, track = m.trackChanges)
                              }
                              // A comment marker in the right margin of a commented paragraph.
                              val cs = m.comments.count { it.para === p }
                              if (cs > 0) ExIconButton(onClick = { showComments = true }, modifier = Modifier.align(Alignment.TopEnd).size(36.dp)) {
                                  Icon(Icons.AutoMirrored.Rounded.Comment, stringResource(R.string.comments), Modifier.size(18.dp), tint = Color(0xFFB8860B))
                              }
                              }
                            }
                            if (m.footnotes.isNotEmpty()) item(key = "notes") { FootnotesBlock(m) { dirty = true } }
                            if (m.footer.isNotBlank()) item(key = "footer") { HeaderFooterStrip(m.footer) { showHF = true } }
                        }
                        }
                        // The watermark, faint and diagonal over the page as it prints (it takes no touches).
                        if (m.watermark.isNotBlank()) {
                            // Only over the paper: down to the document's end when that is on screen.
                            val paperEnd by remember { derivedStateOf { listState.layoutInfo.let { li -> li.visibleItemsInfo.lastOrNull()?.takeIf { it.index == li.totalItemsCount - 1 }?.let { it.offset + it.size } } } }
                            val density = androidx.compose.ui.platform.LocalDensity.current
                            WatermarkOverlay(m.watermark, Modifier.width(paperW).then(paperEnd?.let { e -> Modifier.height(with(density) { e.toDp() }) } ?: Modifier.fillMaxHeight()))
                        }
                        ZoomBar(zoom, Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
                    }
                    // Formatting toolbar (expressive floating toolbar): only while typing, or in a new empty document.
                    androidx.compose.animation.AnimatedVisibility(typing > 0 || uri == null, Modifier.align(Alignment.BottomCenter),
                        enter = androidx.compose.animation.slideInVertically(Motion.enter()) { it } + androidx.compose.animation.fadeIn(Motion.enter()),
                        exit = androidx.compose.animation.slideOutVertically(Motion.exit()) { it } + androidx.compose.animation.fadeOut(Motion.exit())) {
                    Column(Modifier.padding(bottom = 16.dp).imePadding().padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val fp = cur
                    androidx.compose.animation.AnimatedVisibility(showFormat && fp != null && !fp.isBlock,
                        enter = androidx.compose.animation.expandVertically(Motion.enter(), expandFrom = Alignment.Bottom) + androidx.compose.animation.fadeIn(Motion.enter()),
                        exit = androidx.compose.animation.shrinkVertically(Motion.exit(), shrinkTowards = Alignment.Bottom) + androidx.compose.animation.fadeOut(Motion.exit())) {
                        if (fp != null) FormatPanel(fp, (model?.looks ?: DocLooks.Default).of(fp), onChange = { dirty = true }, onLink = { showLink = true }, paragraphTools = win.compact)
                    }
                    HorizontalFloatingToolbar(expanded = true, shape = `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.toolbar,
                        leadingContent = {
                            Box {
                                ExTextButton(onClick = { styleMenu = true }) { Text(cur?.style?.localLabel() ?: stringResource(R.string.style_body)); Icon(Icons.Rounded.ArrowDropDown, null) }
                                DropdownMenu(styleMenu, { styleMenu = false }) {
                                    PStyle.entries.forEach { s -> DropdownMenuItem(text = { Text(s.localLabel()) }, onClick = { styleMenu = false; cur?.style = s; dirty = true }) }
                                }
                            }
                        },
                        trailingContent = {
                            // On phones alignment and lists live in the format panel, so Insert always fits on the toolbar.
                            if (!win.compact) {
                                ExIconButton(onClick = { cur?.let { it.align = (it.align + 1) % 4; dirty = true } }) {
                                    Icon(when (cur?.align) { 1 -> Icons.Rounded.FormatAlignCenter; 2 -> Icons.AutoMirrored.Rounded.FormatAlignRight; 3 -> Icons.Rounded.FormatAlignJustify; else -> Icons.AutoMirrored.Rounded.FormatAlignLeft }, stringResource(R.string.alignment)) }
                                ExIconButton(onClick = { cur?.let { it.style = if (it.style == PStyle.BULLET) PStyle.BODY else PStyle.BULLET; dirty = true } }) { Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, stringResource(R.string.bulleted_list)) }
                            }
                            Box {
                                ExIconButton(onClick = { insertMenu = true }) { Icon(Icons.Rounded.AddCircleOutline, stringResource(R.string.insert)) }
                                DropdownMenu(insertMenu, { insertMenu = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.picture)) }, leadingIcon = { Icon(Icons.Rounded.AddPhotoAlternate, null) }, onClick = { insertMenu = false; pickImage.launch(arrayOf("image/*")) })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.table)) }, leadingIcon = { Icon(Icons.Rounded.TableChart, null) }, onClick = { insertMenu = false; showTable = true })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.link)) }, leadingIcon = { Icon(Icons.Rounded.InsertLink, null) }, enabled = cur?.isBlock == false, onClick = { insertMenu = false; showLink = true })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.page_break)) }, leadingIcon = { Icon(Icons.Rounded.InsertPageBreak, null) }, onClick = {
                                        insertMenu = false
                                        val mm = model; val p = cur
                                        if (mm != null) {
                                            // The text after the cursor moves to a new paragraph that starts on a new page.
                                            val at = if (p != null && !p.isBlock) maxOf(p.sel.start, p.sel.end).coerceIn(0, p.text.length) else 0
                                            val rest = if (p != null && !p.isBlock) Runs.slice(p.runs, at, p.text.length) else emptyList()
                                            if (p != null && !p.isBlock) p.runs = Runs.norm(Runs.slice(p.runs, 0, at))
                                            val np = Para(PStyle.BODY, Runs.norm(rest)).also { it.pageBreak = true }
                                            mm.paras.add((focused + 1).coerceIn(0, mm.paras.size), np); focusPara = np; dirty = true
                                        }
                                    })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.table_of_contents)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.List, null) }, onClick = {
                                        insertMenu = false
                                        model?.let { mm -> val at = (focused + 1).coerceIn(0, mm.paras.size); mm.paras.addAll(at, tocParas(mm, ctx.getString(R.string.contents))); runCatching { fillTocPages(mm, at) }; dirty = true }
                                    })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.footnote)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Notes, null) }, onClick = {
                                        insertMenu = false
                                        val mm = model; val p = cur
                                        if (mm != null && p != null && !p.isBlock) {
                                            val at = maxOf(p.sel.start, p.sel.end).coerceIn(0, p.text.length)
                                            val mark = mm.addFootnote()
                                            p.runs = Runs.edit(p.runs, p.text.substring(0, at) + mark + p.text.substring(at), null)
                                            dirty = true
                                        }
                                    })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.symbol)) }, leadingIcon = { Icon(Icons.Rounded.EmojiSymbols, null) }, enabled = cur?.isBlock == false, onClick = { insertMenu = false; showSymbols = true })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.date_and_time)) }, leadingIcon = { Icon(Icons.Rounded.Event, null) }, enabled = cur?.isBlock == false, onClick = { insertMenu = false; showDate = true })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.insert_merge_field)) }, leadingIcon = { Icon(Icons.Rounded.Contacts, null) }, onClick = { insertMenu = false; showMerge = true })
                                }
                            }
                        },
                        content = {
                            ToggleIcon(Icons.Rounded.FormatBold, stringResource(R.string.bold), cur?.isOn(0) == true) { fmt(0) }
                            ToggleIcon(Icons.Rounded.FormatItalic, stringResource(R.string.italic), cur?.isOn(1) == true) { fmt(1) }
                            ToggleIcon(Icons.Rounded.FormatUnderlined, stringResource(R.string.underline), cur?.isOn(2) == true) { fmt(2) }
                            ToggleIcon(Icons.Rounded.TextFormat, stringResource(R.string.text_format), showFormat) { showFormat = !showFormat }
                        })
                    }
                    }
                }
            }
        }
    }

    if (showLink) cur?.takeIf { !it.isBlock }?.let { p -> LinkDialog(p, onDone = { showLink = false; dirty = true }, onDismiss = { showLink = false }) }
    if (showPageSetup) model?.let { mm -> PageSetupDialog(mm, onDone = { showPageSetup = false; dirty = true }, onDismiss = { showPageSetup = false }) }
    if (showWordCount) model?.let { mm -> WordCountDialog(mm) { showWordCount = false } }
    fun insertText(t: String) { cur?.takeIf { !it.isBlock }?.let { p ->
        val a = minOf(p.sel.start, p.sel.end).coerceIn(0, p.text.length); val b = maxOf(p.sel.start, p.sel.end).coerceIn(0, p.text.length)
        p.runs = Runs.edit(p.runs, p.text.substring(0, a) + t + p.text.substring(b), p.pending); p.pending = null
        p.jump = TextRange(a + t.length); dirty = true } }
    if (showSaveAs) SaveAsDialog(onPick = { f -> showSaveAs = false; copyFormat = f; saveCopy.launch(f.mime to title.substringBeforeLast('.') + "." + f.ext) }, onDismiss = { showSaveAs = false })
    if (showSymbols) SymbolDialog(onPick = { showSymbols = false; insertText(it) }, onDismiss = { showSymbols = false })
    if (showSpelling) model?.let { mm -> SpellingDialog(mm, speller, onChange = { dirty = true; spellRound++ }, onDismiss = { showSpelling = false; spellRound++ }) }
    if (showWatermark) model?.let { mm -> WatermarkDialog(mm.watermark, onDone = { mm.watermark = it; dirty = true; showWatermark = false }, onDismiss = { showWatermark = false }) }
    if (showMerge) model?.let { mm -> MailMergeDialog(mm, title.substringBeforeLast('.'), mergeData, onData = { mergeData = it }, onInsert = { insertText(it) }, onDismiss = { showMerge = false }) }
    if (showDate) DateTimeDialog(onPick = { showDate = false; insertText(it) }, onDismiss = { showDate = false })
    if (showTable) {
        var rows by remember { mutableFloatStateOf(3f) }; var cols by remember { mutableFloatStateOf(3f) }
        AlertDialog(onDismissRequest = { showTable = false }, title = { Text(stringResource(R.string.insert_table)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.rows_n, rows.toInt()), style = MaterialTheme.typography.labelLarge); ExSlider(rows, { rows = it }, valueRange = 1f..12f, steps = 10)
                Text(stringResource(R.string.columns_n, cols.toInt()), style = MaterialTheme.typography.labelLarge); ExSlider(cols, { cols = it }, valueRange = 1f..6f, steps = 4)
            } },
            confirmButton = { ExTextButton(onClick = { showTable = false; insertBlock(Para().also { it.table = TableData.blank(rows.toInt(), cols.toInt()) }) }) { Text(stringResource(R.string.insert)) } },
            dismissButton = { ExTextButton(onClick = { showTable = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (showOutline && model != null) ModalBottomSheet(onDismissRequest = { showOutline = false }) {
        Box(Modifier.heightIn(max = 520.dp).padding(bottom = 16.dp)) { OutlineList(model!!) { idx -> showOutline = false; scope.launch { listState.animateScrollToItem(idx) } } }
    }
    if (showName) {
        var name by remember { mutableStateOf(suggested ?: model?.paras?.firstOrNull()?.text?.take(40)?.trim().orEmpty().ifBlank { "Untitled" }) }
        var ext by remember { mutableIntStateOf(0) }
        AlertDialog(onDismissRequest = { showName = false }, title = { Text(stringResource(R.string.save_document)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.file_name)) })
                ConnectedChoice(listOf(".docx", ".odt", ".rtf", ".md", ".txt"), ext, { ext = it })
            } },
            confirmButton = { ExTextButton(enabled = name.isNotBlank(), onClick = {
                val fname = name.trim().replace('/', '-') + listOf(".docx", ".odt", ".rtf", ".md", ".txt")[ext]
                showName = false
                scope.launch { docUri = withContext(Dispatchers.IO) { ctx.saveToLibrary(fname) { writeDoc(model!!, fname, it) } }; dirty = false; Drafts.clear(ctx, draftKey); toast(ctx.getString(R.string.saved_to_folder, APP_FOLDER)) }
            }) { Text(stringResource(R.string.save)) } },
            dismissButton = { ExTextButton(onClick = { showName = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (showComments) model?.let { mm ->
        CommentsSheet(mm, focused, onGo = { i -> showComments = false; scope.launch { listState.animateScrollToItem(itemOf(i)) }; focused = i }, onChange = { dirty = true }) { showComments = false }
    }
    if (showHF) model?.let { mm ->
        var h by remember { mutableStateOf(mm.header) }; var f by remember { mutableStateOf(mm.footer) }
        var first by remember { mutableStateOf(mm.firstPage) }; var fh by remember { mutableStateOf(mm.firstHeader) }; var ff by remember { mutableStateOf(mm.firstFooter) }
        AlertDialog(onDismissRequest = { showHF = false }, title = { Text(stringResource(R.string.header_footer)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.header_footer_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(h, { h = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.header_label)) })
                OutlinedTextField(f, { f = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.footer_label)) })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { f = (f + " " + Notes.PAGE).trim() }, label = { Text(stringResource(R.string.page_number)) })
                    AssistChip(onClick = { f = (f + " / " + Notes.PAGES).trim() }, label = { Text(stringResource(R.string.page_count)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.different_first_page), Modifier.weight(1f)); BoxSwitch(first, { first = it }) }
                if (first) {
                    OutlinedTextField(fh, { fh = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.first_page_header)) })
                    OutlinedTextField(ff, { ff = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.first_page_footer)) })
                }
            } },
            confirmButton = { ExTextButton(onClick = { mm.header = h.trim(); mm.footer = f.trim(); mm.firstPage = first; mm.firstHeader = fh.trim(); mm.firstFooter = ff.trim(); dirty = true; showHF = false }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { ExTextButton(onClick = { showHF = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (showDiscard) AlertDialog(onDismissRequest = { showDiscard = false }, title = { Text(stringResource(R.string.unsaved_changes)) }, text = { Text(stringResource(R.string.save_before_leaving)) },
        confirmButton = { ExTextButton(onClick = { showDiscard = false; save { onBack() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { Row { ExTextButton(onClick = { showDiscard = false }) { Text(stringResource(R.string.keep_editing)) }; ExTextButton(onClick = { showDiscard = false; dirty = false; Drafts.clear(ctx, draftKey); onBack() }) { Text(stringResource(R.string.discard)) } } })
    draft?.let { f ->
        RestoreDraftDialog(f, onRestore = {
            draft = null
            scope.launch { runCatching { withContext(Dispatchers.IO) { f.inputStream().use { Formats.readDoc(it, "docx", keepChanges = true) } } }.onSuccess { model = it; dirty = true } }
        }, onDiscard = { draft = null; Drafts.clear(ctx, draftKey) })
    }
}

@Composable
private fun ToggleIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, on: Boolean, onClick: () -> Unit) {
    ExIconToggle(checked = on, onCheckedChange = { onClick() }) { Icon(icon, desc) }
}

@Composable
private fun ParaField(
    p: Para, number: Int, requestFocus: Boolean, onFocused: () -> Unit, onFocusHandled: () -> Unit, hint: Boolean, onTyping: (Boolean) -> Unit,
    onEdited: () -> Unit, onSplit: (List<Run>) -> Unit, onBackspaceAtStart: () -> Unit, track: Boolean = false,
) {
    var tfv by remember(p) { mutableStateOf(TextFieldValue(p.text)) }
    var wasFocused by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { if (wasFocused) onTyping(false) } }   // a focused paragraph scrolled away or deleted
    // Text changed from outside (undo, replace, change case): keep the selection when the length is the same.
    LaunchedEffect(p.runs) { if (tfv.text != p.text) tfv = TextFieldValue(p.text, if (p.text.length == tfv.text.length) tfv.selection else TextRange(p.text.length)) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(p.jump) { p.jump?.let { j -> val r = TextRange(j.start.coerceIn(0, p.text.length), j.end.coerceIn(0, p.text.length)); tfv = TextFieldValue(p.text, r); p.sel = r; runCatching { fr.requestFocus() }; p.jump = null } }
    LaunchedEffect(requestFocus) { if (requestFocus) { tfv = tfv.copy(selection = TextRange(tfv.text.length)); p.sel = tfv.selection; runCatching { fr.requestFocus() }; onFocusHandled() } }
    // The paragraph looks as it does in the document: its style's font, size, colour and spacing, with run formatting on top.
    val render = LocalDocRender.current
    val look = render.looks.of(p)
    val style: TextStyle = docTextStyle(look, p, render)
    val rich = remember(p.runs, render) {
        VisualTransformation { txt ->
            val a = buildAnnotatedString {
                append(txt.text); var o = 0
                for (r in p.runs) {
                    val e = minOf(o + r.text.length, txt.text.length)
                    if (o < e) runSpan(r, render)?.let { addStyle(it, o, e) }
                    o += r.text.length
                }
            }
            TransformedText(a, OffsetMapping.Identity)
        }
    }
    // Spelling: checked a moment after typing stops; wavy lines are drawn under the words from the text's own layout.
    val speller = LocalSpeller.current
    val round = LocalSpellRound.current
    var misspelt by remember(p) { mutableStateOf<List<Misspelling>>(emptyList()) }
    var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    LaunchedEffect(speller, p.text, round) {
        if (speller == null) { misspelt = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(600)
        val t = p.text
        // Deleted (tracked) text is not checked.
        misspelt = speller.check(t).filter { x -> Runs.slice(p.runs, x.start, x.end).none { it.rev == 2 } }
    }
    val rule = look.ruleBelow
    Row(Modifier.fillMaxWidth().then(if (rule != 0) Modifier.drawBehind {
        // A paragraph border under the text (Word's Title style), 4 pt below it.
        val y = size.height + 4f * render.scale * density
        drawLine(Color(rule), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), strokeWidth = (0.75f * render.scale * density).coerceAtLeast(1f))
    }.padding(bottom = (5f * render.scale).dp) else Modifier)) {
        // List labels hang in the indent, as in Word (0.25" for the label).
        val label = (18f * render.scale).dp
        if (DocLists.isList(p)) {
            // Each level indents a further 0.25"; numbers wider than the label (iii., 10.) widen it rather than wrap.
            if (p.level > 0) Spacer(Modifier.width((18f * render.scale * p.level).dp))
            Text(DocLists.label(p, number), style = style.copy(textAlign = TextAlign.Start, textIndent = null), maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = label).padding(end = 2.dp))
        }
        BasicTextField(
            value = tfv,
            onValueChange = { nv ->
                val typedEnter = nv.text.count { it == '\n' } > p.text.count { it == '\n' }
                if (nv.text != p.text && track && !typedEnter) {
                    // Track Changes: what is typed is marked inserted, what is removed stays, struck through, until accepted.
                    val (nr, at) = Runs.editTracked(p.runs, nv.text, p.pending, tfv.selection.end); p.pending = null
                    p.runs = nr; tfv = TextFieldValue(p.text, TextRange(at.coerceIn(0, p.text.length))); p.sel = tfv.selection; onEdited()
                } else if (nv.text != p.text) {
                    val newRuns = Runs.edit(p.runs, nv.text, p.pending); p.pending = null
                    // Only an Enter typed now splits the paragraph; line breaks that came from the file stay inside it.
                    var common = 0; while (common < p.text.length && common < nv.text.length && p.text[common] == nv.text[common]) common++
                    val nl = if (nv.text.count { it == '\n' } > p.text.count { it == '\n' }) nv.text.indexOf('\n', common) else -1
                    if (nl >= 0) {
                        val before = Runs.slice(newRuns, 0, nl); val after = Runs.slice(newRuns, nl + 1, Runs.plain(newRuns).length)
                        p.runs = Runs.norm(before); tfv = TextFieldValue(p.text, TextRange(p.text.length)); p.sel = tfv.selection; onSplit(Runs.norm(after))
                    } else { p.runs = newRuns; tfv = nv; p.sel = nv.selection; onEdited() }
                } else { if (nv.selection != tfv.selection) p.pending = null; tfv = nv; p.sel = nv.selection }
            },
            textStyle = style, cursorBrush = SolidColor(PageAccent), visualTransformation = rich, onTextLayout = { layout = it },
            modifier = Modifier.weight(1f).drawWithContent { drawContent(); val l = layout; if (l != null && misspelt.isNotEmpty() && l.layoutInput.text.length == tfv.text.length) drawSquiggles(l, misspelt, tfv.text.length) }.focusRequester(fr).onFocusChanged { f -> if (f.isFocused != wasFocused) { wasFocused = f.isFocused; onTyping(f.isFocused) }; if (f.isFocused) onFocused() }
                .onPreviewKeyEvent { e ->
                    when {
                        e.type == KeyEventType.KeyDown && e.key == Key.Backspace && tfv.selection.collapsed && tfv.selection.start == 0 -> { onBackspaceAtStart(); true }
                        // Tab / Shift+Tab in a list item: one level deeper / shallower, as in Word.
                        e.type == KeyEventType.KeyDown && e.key == Key.Tab && DocLists.isList(p) -> { p.level = (p.level + if (e.isShiftPressed) -1 else 1).coerceIn(0, DocLists.MAX); onEdited(); true }
                        else -> false
                    } },
            decorationBox = { inner ->
                Box { if (p.text.isEmpty() && hint) Text(when (p.style) { PStyle.TITLE -> stringResource(R.string.title); PStyle.BODY -> stringResource(R.string.write_something); else -> p.style.localLabel() }, style = style.copy(color = InkColor.copy(alpha = 0.38f))); inner() }
            })
    }
}

/** Headings as a navigable outline. */
@Composable
private fun OutlineList(m: DocModel, onGo: (Int) -> Unit) {
    val heads = m.paras.withIndex().filter { (it.value.style == PStyle.TITLE || it.value.style.isHeading) && it.value.text.isNotBlank() }
    androidx.compose.foundation.lazy.LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item { Text(stringResource(R.string.outline), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) }
        if (heads.isEmpty()) item { Text(stringResource(R.string.add_headings_heading_13_to), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
        items(heads.size) { k ->
            val (idx, p) = heads[k]
            val level = (p.style.outline - 1).coerceAtLeast(0)
            Text(p.text, maxLines = 2, style = if (level == 0) MaterialTheme.typography.titleSmallEmphasized else MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = stringResource(R.string.go_to_heading)) { onGo(idx) }.padding(start = (8 + 14 * level).dp, end = 8.dp, top = 8.dp, bottom = 8.dp))
        }
    }
}


@Composable
private fun PStyle.localLabel(): String {
    val id = when (this) {
        PStyle.BODY -> R.string.style_body; PStyle.TITLE -> R.string.title; PStyle.SUBTITLE -> R.string.style_subtitle
        PStyle.H1 -> R.string.style_heading_1; PStyle.H2 -> R.string.style_heading_2; PStyle.H3 -> R.string.style_heading_3; PStyle.H4 -> R.string.style_heading_4
        PStyle.BULLET -> R.string.bulleted_list; PStyle.NUMBER -> R.string.style_numbered_list; PStyle.QUOTE -> R.string.style_quote; PStyle.CODE -> R.string.style_code
    }
    return stringResource(id)
}
