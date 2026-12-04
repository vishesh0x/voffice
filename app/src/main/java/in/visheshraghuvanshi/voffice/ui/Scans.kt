package `in`.visheshraghuvanshi.voffice.ui

import `in`.visheshraghuvanshi.voffice.ui.theme.LocalKindColors
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.core.*
import `in`.visheshraghuvanshi.voffice.prefs

/** A saved scan: the scanner recorded it, or it is a PDF in the app's folder named the way the scanner names files. */
private fun isScan(e: DocEntry, recorded: Set<String>) = e.uri in recorded || (e.kind == Kind.PDF && e.name.startsWith("Scan "))

/**
 * The Scans tab: what you have scanned, newest first, as page previews, under a header with the two ways to start: the camera and
 * photos from the gallery. The camera only opens when asked for.
 */
@Composable
fun ScansScreen(onOpen: (Uri) -> Unit, onNewScan: () -> Unit, onImport: (List<Uri>) -> Unit,
               source: suspend android.content.Context.() -> List<DocEntry> = { libraryEntries() }) {
    val ctx = LocalContext.current
    val win = LocalWin.current
    val scope = rememberCoroutineScope()
    val recorded by ctx.prefs.scans.collectAsState(emptySet())
    var tick by remember { mutableIntStateOf(0) }
    val library by produceState<List<DocEntry>?>(null, tick) { value = withContext(Dispatchers.IO) { ctx.source() } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    val scans = library?.filter { isScan(it, recorded) }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { if (it.isNotEmpty()) onImport(it) }
    var deleteTarget by remember { mutableStateOf<DocEntry?>(null) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val bg = MaterialTheme.colorScheme.background

    Scaffold(Modifier.nestedScroll(scroll.nestedScrollConnection), containerColor = bg, topBar = {
        LargeFlexibleTopAppBar(title = { Text(stringResource(R.string.scans)) },
            subtitle = { Text(if (scans.isNullOrEmpty()) "" else pluralStringResource(R.plurals.scans_count, scans.size, scans.size)) }, scrollBehavior = scroll,
            colors = TopAppBarDefaults.topAppBarColors(containerColor = bg, scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer))
    }) { pad ->
        LazyVerticalGrid(GridCells.Adaptive(if (win.compact) 150.dp else 180.dp), Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, if (win.compact) PillClearance else 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "start", contentType = "start") {
                StartCard(onNewScan) { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            }
            when {
                scans == null -> item(span = { GridItemSpan(maxLineSpan) }, key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                }
                scans.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                    EmptyState(Icons.Rounded.DocumentScanner, stringResource(R.string.no_scans_yet), stringResource(R.string.no_scans_body), Modifier.padding(top = 16.dp))
                }
                else -> {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "title", contentType = "title") { SectionTitle(stringResource(R.string.your_scans), Modifier.padding(top = 8.dp)) }
                    itemsIndexed(scans, key = { _, e -> e.uri }, contentType = { _, _ -> "scan" }) { i, e ->
                        ScanCard(e, onOpen = { onOpen(Uri.parse(e.uri)) }, onShare = { ctx.share(Uri.parse(e.uri)) }, onDelete = { deleteTarget = e },
                            modifier = Modifier.animateItem().staggeredEntrance(i))
                    }
                }
            }
        }
    }
    deleteTarget?.let { t ->
        AlertDialog(onDismissRequest = { deleteTarget = null }, title = { Text(stringResource(R.string.delete_file_title, t.name)) },
            text = { Text(stringResource(R.string.delete_file_message, APP_FOLDER)) },
            confirmButton = { ExTextButton(onClick = {
                runCatching { ctx.contentResolver.delete(Uri.parse(t.uri), null, null) }
                scope.launch { ctx.prefs.removeRecent(t.uri) }; deleteTarget = null; tick++
            }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { ExTextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** The way in: a large camera button and a quieter photo import, on a sheet of paper with the vermilion accent. */
@Composable
private fun StartCard(onCamera: () -> Unit, onPhotos: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    HairCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.medium).background(cs.tertiary), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.DocumentScanner, null, Modifier.size(28.dp), tint = cs.onTertiary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.scan_to_pdf), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.camera_or_gallery_crop_filters), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onCamera, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.Rounded.PhotoCamera, null); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.new_scan), style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1)
                }
                OutlinedButton(onClick = onPhotos, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.Rounded.PhotoLibrary, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.import_photos), maxLines = 1)
                }
            }
        }
    }
}

/** One saved scan: its first page, name, date and page count; tap opens it, the menu shares or deletes it. */
@Composable
private fun ScanCard(e: DocEntry, onOpen: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val uri = remember(e.uri) { Uri.parse(e.uri) }
    val px = with(LocalDensity.current) { 200.dp.roundToPx() }
    val bmp by produceState(Previews.cached(uri, px), uri) { if (value == null) value = withContext(Dispatchers.IO) { Previews.render(ctx, uri, Kind.PDF, px) } }
    val pages by produceState(0, uri) { value = withContext(Dispatchers.IO) { runCatching { ctx.pdfPageCount(uri) }.getOrDefault(0) } }
    val st = Kind.PDF.style()
    val src = remember { MutableInteractionSource() }
    val label = stringResource(R.string.open_named, e.name)
    var menu by remember { mutableStateOf(false) }
    Surface(onClick = onOpen, interactionSource = src, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.docBounds(e.uri).bouncy(src, 0.97f).semantics { contentDescription = label }.onSecondaryClick { menu = true }) {
        Column(Modifier.padding(10.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(0.78f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
                val b = bmp
                if (b != null) Image(b.asImageBitmap(), null, Modifier.padding(8.dp).fillMaxSize().clip(RoundedCornerShape(2.dp)).background(Color.White),
                    contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                else Icon(st.icon, null, Modifier.size(36.dp), tint = LocalKindColors.current.pdf.color.copy(alpha = 0.7f))
                if (pages > 1) Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp)) {
                    Text(pluralStringResource(R.plurals.pages_n, pages, pages), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
            Row(Modifier.padding(start = 6.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(e.name.removeSuffix(".pdf").removePrefix("Scan ").ifBlank { e.name }, style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(niceDate(e.time) + " · " + niceSize(e.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_actions)) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = { menu = false; onShare() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.delete_file)) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; onDelete() })
                    }
                }
            }
        }
    }
}
