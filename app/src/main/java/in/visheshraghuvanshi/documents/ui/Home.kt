package `in`.visheshraghuvanshi.documents.ui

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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import `in`.visheshraghuvanshi.documents.core.*
import `in`.visheshraghuvanshi.documents.prefs
import java.io.File
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.documents.R
import androidx.compose.ui.res.pluralStringResource

suspend fun Context.recordOpened(uri: Uri) = withContext(Dispatchers.IO) {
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

    val shown = (if (source == 0) recents else library).filter { e ->
        (query.isBlank() || e.name.contains(query, true)) && when (filter) {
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
                if (win.shortH) TopAppBar(title = { Text(stringResource(R.string.documents) + " · " + count, maxLines = 1, overflow = TextOverflow.Ellipsis) }, scrollBehavior = scroll, colors = barColors)
                else LargeFlexibleTopAppBar(title = { Text(stringResource(R.string.documents)) }, subtitle = { Text(count) }, scrollBehavior = scroll, colors = barColors)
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
                if (query.isBlank()) item(span = { GridItemSpan(maxLineSpan) }) { QuickActions(onScan, onTools, onConvert, onCreate, Modifier.widthIn(max = 560.dp)) }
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
                    items(shown, key = { it.uri }) { e ->
                        DocRow(e, e.uri in starred, selected == e.uri && win.expanded,
                            onClick = { open(Uri.parse(e.uri)) },
                            onStar = { scope.launch { ctx.prefs.toggleStar(e.uri) } },
                            onShare = { ctx.share(Uri.parse(e.uri)) },
                            onRemove = { if (isLibraryUri(e.uri)) deleteTarget = e else scope.launch { ctx.prefs.removeRecent(e.uri) } },
                            onRename = if (isLibraryUri(e.uri)) ({ renameTarget = e }) else null,
                            removeLabel = if (isLibraryUri(e.uri)) stringResource(R.string.delete_file) else stringResource(R.string.remove_from_recents))
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().dragAndDropTarget(shouldStartDragAndDrop = { true }, target = dropTarget)) {
        if (win.expanded) {
            Row(Modifier.fillMaxSize()) {
                list(Modifier.width(420.dp).fillMaxHeight())
                VerticalDivider()
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val sel = selected
                    if (sel == null) EmptyState(Icons.Rounded.AutoStories, stringResource(R.string.select_a_document), stringResource(R.string.opens_right_here), Modifier.align(Alignment.Center))
                    else key(sel) { pane(Uri.parse(sel)) { selected = null } }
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
            confirmButton = { ExTextButton(enabled = name.isNotBlank(), onClick = {
                val ok = runCatching { ctx.contentResolver.update(Uri.parse(t.uri), android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name.trim() + "." + t.name.substringAfterLast('.')) }, null, null) > 0 }.getOrDefault(false)
                if (ok) { scope.launch { ctx.prefs.removeRecent(t.uri) }; if (selected == t.uri) selected = null; tick++ }
                renameTarget = null }) { Text(stringResource(R.string.rename)) } },
            dismissButton = { ExTextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val none = androidx.compose.ui.graphics.Color.Transparent
    TextField(
        value, onChange, modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
        placeholder = { Text(stringResource(R.string.search_files)) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = { if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, stringResource(R.string.clear_search)) } },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerHigh, unfocusedContainerColor = cs.surfaceContainerHigh,
            focusedIndicatorColor = none, unfocusedIndicatorColor = none, disabledIndicatorColor = none, errorIndicatorColor = none),
    )
}

@Composable
private fun DocRow(
    e: DocEntry, starred: Boolean, selected: Boolean, onClick: () -> Unit, onStar: () -> Unit, onShare: () -> Unit,
    onRemove: () -> Unit, onRename: (() -> Unit)?, removeLabel: String,
) {
    var menu by remember { mutableStateOf(false) }
    val src = remember { MutableInteractionSource() }
    Surface(onClick = onClick, interactionSource = src, modifier = Modifier.bouncy(src, 0.98f), shape = MaterialTheme.shapes.largeIncreased,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DocThumb(Uri.parse(e.uri), e.kind, 48.dp)
            Column(Modifier.weight(1f)) {
                Text(e.name, style = if (selected) MaterialTheme.typography.titleMediumEmphasized else MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(stringResource(e.kind.label), if (e.size > 0) niceSize(e.size) else null, if (e.time > 0) niceDate(e.time) else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onStar) { Icon(if (starred) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (starred) stringResource(R.string.remove_star) else stringResource(R.string.add_star), tint = if (starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_actions)) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = { menu = false; onShare() })
                    onRename?.let { DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) }, onClick = { menu = false; it() }) }
                    DropdownMenuItem(text = { Text(removeLabel) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; onRemove() })
                }
            }
        }
    }
}

/** Four compact quick actions in one row: rounded-square tinted tiles with a label underneath. */
@Composable
private fun QuickActions(onScan: () -> Unit, onTools: () -> Unit, onConvert: () -> Unit, onCreate: () -> Unit, modifier: Modifier = Modifier) {
    val x = `in`.visheshraghuvanshi.documents.ui.theme.LocalExtras.current; val c = MaterialTheme.colorScheme
    @Composable fun RowScope.Act(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color, go: () -> Unit) {
        val src = remember { MutableInteractionSource() }
        Column(Modifier.weight(1f).bouncy(src), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(onClick = go, interactionSource = src, shape = MaterialTheme.shapes.extraLarge, color = bg, contentColor = fg,
                modifier = Modifier.fillMaxWidth().height(72.dp).semantics { contentDescription = label }) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(28.dp)) }
            }
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (LocalScanEnabled.current) Act(stringResource(R.string.scan), Icons.Rounded.DocumentScanner, x.sand, x.onSand, onScan)
        Act(stringResource(R.string.convert), Icons.Rounded.SwapHoriz, x.green, x.onGreen, onConvert)
        Act(stringResource(R.string.edit), Icons.Rounded.Edit, c.primaryContainer, c.onPrimaryContainer, onTools)
        Act(stringResource(R.string.create), Icons.Rounded.Add, x.orange, x.onOrange, onCreate)
    }
}
