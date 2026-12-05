package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.material.icons.automirrored.rounded.*
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.voffice.core.*
import `in`.visheshraghuvanshi.voffice.prefs
import java.io.File
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R
import androidx.compose.ui.res.pluralStringResource

/** Files another app lent for this session only (no lasting permission): they would not open again later, so they are not kept in Recents. */
object TransientUris {
    private val set = java.util.Collections.synchronizedSet(HashSet<String>())
    fun add(u: Uri) { set.add(u.toString()) }
    operator fun contains(u: Uri) = u.toString() in set
}

suspend fun Context.recordOpened(uri: Uri) = withContext(Dispatchers.IO) {
    if (uri in TransientUris) return@withContext
    val m = queryMeta(uri)
    prefs.addRecent(DocEntry(uri.toString(), m.name, m.size, System.currentTimeMillis()))
}

fun Context.persistRead(uri: Uri) {
    try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    catch (_: Exception) { try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {} }
}

/**
 * Files hub. Compact/Medium: one list/grid, documents open full screen.
 * Expanded (tablet, unfolded foldable, Googlebook): list-detail — the document opens in the right pane.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    openDoc: (Uri) -> Unit,
    onScan: () -> Unit,
    onCreate: () -> Unit,
    onTools: () -> Unit,
    onConvert: () -> Unit,
    pane: @Composable (Uri, () -> Unit) -> Unit,
) {
    val ctx = LocalContext.current
    val win = LocalWin.current
    val scope = rememberCoroutineScope()
    val recents by ctx.prefs.recents.collectAsState(emptyList())
    val starred by ctx.prefs.starred.collectAsState(emptySet())
    var tick by remember { mutableIntStateOf(0) }
    val library by produceState(emptyList<DocEntry>(), tick) { value = withContext(Dispatchers.IO) { ctx.libraryEntries() } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }

    var source by rememberSaveable { mutableIntStateOf(0) }      // 0 recent, 1 library
    var filter by rememberSaveable { mutableIntStateOf(0) }      // 0 all, 1..4 kinds, 5 starred
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<DocEntry?>(null) }
    var renameTarget by remember { mutableStateOf<DocEntry?>(null) }

    fun open(uri: Uri) { if (win.expanded) selected = uri.toString() else openDoc(uri) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { ctx.persistRead(uri); open(uri) }
    }

    val dropTarget = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val dev = event.toAndroidDragEvent()
                val clip = dev.clipData ?: return false
                ctx.findActivity()?.requestDragAndDropPermissions(dev)
                clip.getItemAt(0).uri?.let { open(it) }
                return true
            }
        }
    }

    // Searching inside files: for 2+ characters, the text of every listed file is searched in the background (read once, cached).
    val pool = if (source == 0) recents else library
    var hits by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(query, pool) {
        val q = query.trim()
        if (q.length < 2) { hits = emptyMap(); searching = false; return@LaunchedEffect }
        kotlinx.coroutines.delay(250)
        searching = true
        val found = LinkedHashMap<String, String>()
        for (e in pool) {
            val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { `in`.visheshraghuvanshi.voffice.core.ContentIndex.textOf(ctx, e) }
            `in`.visheshraghuvanshi.voffice.office.PlainText.snippet(text, q)?.let { found[e.uri] = it; hits = LinkedHashMap(found) }
        }
        hits = found; searching = false
    }
    val shown = pool.filter { e ->
        (query.isBlank() || e.name.contains(query, true) || e.uri in hits) && when (filter) {
            1 -> e.kind == Kind.PDF; 2 -> e.kind == Kind.DOC; 3 -> e.kind == Kind.SLIDES; 4 -> e.kind == Kind.SHEET
            5 -> e.kind == Kind.IMAGE; 6 -> e.uri in starred; else -> true
        }
    }

    val list: @Composable (Modifier) -> Unit = { mod ->
        val scroll = if (win.shortH) TopAppBarDefaults.pinnedScrollBehavior() else TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        val bg = MaterialTheme.colorScheme.background
        Scaffold(
            modifier = mod.nestedScroll(scroll.nestedScrollConnection),
            containerColor = bg,
            topBar = {
                val barColors = TopAppBarDefaults.topAppBarColors(containerColor = bg, scrolledContainerColor = bg)
                val count = pluralStringResource(R.plurals.files_offline, shown.size, shown.size)
                if (win.shortH) TopAppBar(title = { Text(stringResource(R.string.app_name) + " · " + count, maxLines = 1, overflow = TextOverflow.Ellipsis) }, scrollBehavior = scroll, colors = barColors)
                else LargeFlexibleTopAppBar(title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { BrandMark(30.dp); Text(stringResource(R.string.app_name)) }
                }, subtitle = { Text(count) }, scrollBehavior = scroll, colors = barColors)
            },
        ) { pad ->
            // One scrolling surface: search, quick actions, filters and files move together.
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (win.expanded) 360.dp else 340.dp),
                modifier = Modifier.padding(pad),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = PillClearance + 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { SearchField(query, { query = it }, Modifier.widthIn(max = 640.dp)) }
                if (searching) item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 8.dp)) {
                        LoadingIndicator(Modifier.size(20.dp)); Text(stringResource(R.string.searching_inside_files), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (query.isBlank()) item(span = { GridItemSpan(maxLineSpan) }) { QuickActions(onScan, { picker.launch(Kind.openMimes) }, onTools, onConvert, Modifier.widthIn(max = 560.dp)) }
                // The one hero moment of the screen: the latest documents with large previews of their real content.
                val hero = if (source == 0 && filter == 0 && query.isBlank()) recents.take(8) else emptyList()
                if (hero.size >= 2) item(span = { GridItemSpan(maxLineSpan) }) { JumpBackIn(hero) { open(Uri.parse(it.uri)) } }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ConnectedChoice(listOf(stringResource(R.string.recent), stringResource(R.string.on_this_device)), source, { source = it })
                        val names = listOf(stringResource(R.string.all), "PDF", stringResource(R.string.documents), stringResource(R.string.slides), stringResource(R.string.sheets), stringResource(R.string.images), stringResource(R.string.starred))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(names.size) { i -> FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(names[i], style = if (filter == i) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge) }) }
                        }
                    }
                }
                if (shown.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        EmptyState(Icons.Rounded.FolderOpen, if (source == 0) stringResource(R.string.nothing_opened) else stringResource(R.string.no_saved_files),
                            if (LocalScanEnabled.current) stringResource(R.string.empty_home_scan) else stringResource(R.string.empty_home),
                            Modifier.fillMaxWidth().padding(top = 32.dp),
                            action = { ExTonalButton(onClick = { picker.launch(Kind.openMimes) }) { Icon(Icons.Rounded.FileOpen, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.open_a_file)) } })
                    }
                } else {
                    var lastGroup = -1
                    for ((n, e) in shown.withIndex()) {
                        val g = dateGroup(e.time)
                        if (g != lastGroup) {
                            lastGroup = g
                            item(span = { GridItemSpan(maxLineSpan) }, key = "group-$g", contentType = "header") {
                                SectionTitle(stringResource(groupLabels[g]), Modifier.padding(top = 8.dp))
                            }
                        }
                    item(key = e.uri, contentType = "row") {
                        DocRow(e, e.uri in starred, enterIndex = n, selected == e.uri && win.expanded, snippet = if (query.isNotBlank() && !e.name.contains(query, true)) hits[e.uri] else null,
                            onClick = { open(Uri.parse(e.uri)) },
                            onStar = { scope.launch { ctx.prefs.toggleStar(e.uri) } },
                            onShare = { ctx.share(Uri.parse(e.uri)) },
                            onRemove = { if (isLibraryUri(e.uri)) deleteTarget = e else scope.launch { ctx.prefs.removeRecent(e.uri) } },
                            onRename = { renameTarget = e },
                            removeLabel = if (isLibraryUri(e.uri)) stringResource(R.string.delete_file) else stringResource(R.string.remove_from_recents))
                    }
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().dragAndDropTarget(shouldStartDragAndDrop = { true }, target = dropTarget)) {
        if (win.expanded) {
            Row(Modifier.fillMaxSize()) {
                // Nothing open: the files use the whole window (a grid of rows). A document opens beside a narrower list.
                val sel = selected
                val listW by androidx.compose.animation.core.animateDpAsState(if (sel == null) win.widthDp.dp else 400.dp, androidx.compose.animation.core.tween(Motion.TRANSFORM, 0, Motion.emphasized), label = "listPane")
                list(Modifier.width(listW).fillMaxHeight())
                if (sel != null) {
                    VerticalDivider()
                    Box(Modifier.weight(1f).fillMaxHeight()) { key(sel) { pane(Uri.parse(sel)) { selected = null } } }
                }
            }
        } else list(Modifier.fillMaxSize())
    }

    deleteTarget?.let { t ->
        AlertDialog(onDismissRequest = { deleteTarget = null }, title = { Text(stringResource(R.string.delete_file_title, t.name)) },
            text = { Text(stringResource(R.string.delete_file_message, APP_FOLDER)) },
            confirmButton = { ExTextButton(onClick = { ctx.contentResolver.delete(Uri.parse(t.uri), null, null); scope.launch { ctx.prefs.removeRecent(t.uri) }; if (selected == t.uri) selected = null; deleteTarget = null; tick++ }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { ExTextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.cancel)) } })
    }
    renameTarget?.let { t ->
        var name by remember { mutableStateOf(t.name.substringBeforeLast('.')) }
        AlertDialog(onDismissRequest = { renameTarget = null }, title = { Text(stringResource(R.string.rename)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, suffix = { Text("." + t.name.substringAfterLast('.')) }) },
            confirmButton = { ExTextButton(enabled = cleanFileName(name).isNotBlank(), onClick = {
                val ext = t.name.substringAfterLast('.', ""); val full = cleanFileName(name) + if (ext.isEmpty()) "" else ".$ext"
                scope.launch {
                    val nu = withContext(Dispatchers.IO) { if (full == t.name) Uri.parse(t.uri) else ctx.renameDoc(Uri.parse(t.uri), full) }
                    if (nu == null) android.widget.Toast.makeText(ctx, R.string.rename_failed, android.widget.Toast.LENGTH_LONG).show()
                    else { val shown = withContext(Dispatchers.IO) { ctx.queryMeta(nu).name }; ctx.prefs.renameRecent(t.uri, t.copy(uri = nu.toString(), name = shown)); if (selected == t.uri) selected = nu.toString(); tick++ }
                }
                renameTarget = null }) { Text(stringResource(R.string.rename)) } },
            dismissButton = { ExTextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val none = androidx.compose.ui.graphics.Color.Transparent
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), singleLine = true, shape = MaterialTheme.shapes.medium,
        placeholder = { Text(stringResource(R.string.search_files), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = { if (value.isNotEmpty()) ExIconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, stringResource(R.string.clear_search)) } },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerLowest, unfocusedContainerColor = cs.surfaceContainerLowest,
            focusedBorderColor = cs.onSurface, unfocusedBorderColor = cs.outlineVariant, unfocusedLeadingIconColor = cs.onSurfaceVariant),
    )
}

@Composable
private fun DocRow(
    e: DocEntry, starred: Boolean, enterIndex: Int, selected: Boolean, snippet: String? = null, onClick: () -> Unit, onStar: () -> Unit, onShare: () -> Unit,
    onRemove: () -> Unit, onRename: (() -> Unit)?, removeLabel: String,
) {
    var menu by remember { mutableStateOf(false) }
    val src = remember { MutableInteractionSource() }
    val ctx = LocalContext.current
    // Right-click (mouse or touchpad) opens the same menu as the ⋮ button.
    Surface(onClick = { DocOrigin.from("row", e.uri); onClick() }, interactionSource = src, modifier = Modifier.staggeredEntrance(enterIndex).docCard("row", e.uri).bouncy(src, 0.985f).onSecondaryClick { menu = true }, shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DocThumb(Uri.parse(e.uri), e.kind, 52.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.name, Modifier.weight(1f, fill = false), style = if (selected) MaterialTheme.typography.titleMediumEmphasized else MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (starred) Icon(Icons.Rounded.Star, stringResource(R.string.starred_badge), Modifier.padding(start = 4.dp).size(15.dp), tint = MaterialTheme.colorScheme.tertiary)
                }
                // A content match: the line it is on, under the name.
                snippet?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic), color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Text(listOfNotNull(stringResource(e.kind.label), if (e.size > 0) niceSize(e.size) else null, if (e.time > 0) niceDate(e.time) else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                ExIconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_actions)) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(if (starred) R.string.unstar else R.string.star)) }, leadingIcon = { Icon(if (starred) Icons.Rounded.StarBorder else Icons.Rounded.Star, null) }, onClick = { menu = false; onStar() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.open_in_new_window)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) }, onClick = { menu = false; ctx.openInNewWindow(Uri.parse(e.uri)) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = { menu = false; onShare() })
                    onRename?.let { DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) }, onClick = { menu = false; it() }) }
                    DropdownMenuItem(text = { Text(removeLabel) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; onRemove() })
                }
            }
        }
    }
}

/** Four quick actions in one row: white index cards edged with a hairline, ink icon over a label; Scan carries the vermilion mark. */
@Composable
private fun QuickActions(onScan: () -> Unit, onOpen: () -> Unit, onTools: () -> Unit, onConvert: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    @Composable fun RowScope.Act(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, go: () -> Unit) {
        val src = remember { MutableInteractionSource() }
        Surface(onClick = go, interactionSource = src, shape = MaterialTheme.shapes.large, color = c.surfaceContainerLowest, contentColor = c.onSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, c.outlineVariant),
            modifier = Modifier.weight(1f).height(76.dp).bouncy(src).semantics { contentDescription = label }) {
            Column(Modifier.padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(icon, null, Modifier.size(24.dp), tint = tint)
                Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (LocalScanEnabled.current) Act(stringResource(R.string.scan), Icons.Rounded.DocumentScanner, c.tertiary, onScan)
        Act(stringResource(R.string.open), Icons.Rounded.FileOpen, c.onSurface, onOpen)
        Act(stringResource(R.string.convert), Icons.Rounded.SwapHoriz, c.onSurface, onConvert)
        Act(stringResource(R.string.pdf_tools), Icons.Rounded.Handyman, c.onSurface, onTools)
    }
}

private val groupLabels = listOf(R.string.group_today, R.string.group_yesterday, R.string.group_this_week, R.string.group_earlier)

/** 0 today, 1 yesterday, 2 earlier this week (last 7 days), 3 earlier. */
private fun dateGroup(time: Long): Int {
    if (time <= 0) return 3
    val day = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
    return when { time >= day -> 0; time >= day - 86_400_000L -> 1; time >= day - 6 * 86_400_000L -> 2; else -> 3 }
}

/** "Jump back in": the latest documents as a carousel of large previews (M3 multi-browse carousel). */
@Composable
private fun JumpBackIn(entries: List<DocEntry>, onOpen: (DocEntry) -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.jump_back_in), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp).semantics { heading() })
        val state = androidx.compose.material3.carousel.rememberCarouselState { entries.size }
        androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel(
            state = state, preferredItemWidth = 200.dp, itemSpacing = 8.dp, modifier = Modifier.fillMaxWidth().height(232.dp),
        ) { i ->
            val e = entries[i]
            val uri = Uri.parse(e.uri)
            val px = with(androidx.compose.ui.platform.LocalDensity.current) { 220.dp.roundToPx() }
            val bmp by produceState(Previews.cached(uri, px), uri) { if (value == null) value = withContext(Dispatchers.IO) { Previews.render(ctx, uri, e.kind, px) } }
            val st = e.kind.style()
            val label = stringResource(R.string.open_named, e.name)
            // No container transform here: the carousel masks its items, so their bounds are not what shows. Clearing the origin makes
            // the document zoom in instead of growing out of its row further down the list.
            Box(Modifier.fillMaxSize().maskClip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(onClickLabel = label) { DocOrigin.clear(); onOpen(e) }.semantics { contentDescription = label }) {
                val b = bmp
                Column(Modifier.fillMaxSize()) {
                    // The preview keeps the file's real shape: a page for documents and PDFs, a 16:9 slide, a sheet corner.
                    val aspect = Previews.aspect(e.kind)
                    Box(Modifier.weight(1f).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp), contentAlignment = if (aspect >= 1f) Alignment.Center else Alignment.TopCenter) {
                        val paper = if (aspect >= 1f) Modifier.fillMaxWidth().aspectRatio(aspect) else Modifier.fillMaxHeight().aspectRatio(aspect, matchHeightConstraintsFirst = true)
                        Box(paper.shadow(1.dp, MaterialTheme.shapes.extraSmall).clip(MaterialTheme.shapes.extraSmall).background(androidx.compose.ui.graphics.Color.White), contentAlignment = Alignment.Center) {
                            if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                            else Icon(st.icon, null, Modifier.size(40.dp), tint = st.accent)
                        }
                    }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(e.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(6.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.dot).background(st.accent))
                            Text(stringResource(e.kind.label), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
