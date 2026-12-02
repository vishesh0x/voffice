package `in`.visheshraghuvanshi.documents.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import android.content.ClipData
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.documents.core.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.documents.R
import `in`.visheshraghuvanshi.documents.prefs

@Composable
fun ScanEditScreen(vm: ScanViewModel, onAddMore: () -> Unit, onBack: () -> Unit, onSaved: (Uri) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val win = LocalWin.current
    val pages = vm.pages
    if (pages.isEmpty()) { LaunchedEffect(Unit) { onBack() }; return }
    val pager = rememberPagerState { pages.size }
    var crop by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }
    var ocrText by remember { mutableStateOf<String?>(null) }
    var ocrBusy by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    val cur = pages.getOrNull(pager.currentPage.coerceAtMost(pages.lastIndex))!!

    val tools: @Composable (Modifier) -> Unit = { m ->
        Column(m.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ConnectedChoice(listOf(stringResource(R.string.filters), stringResource(R.string.crop)), if (crop) 1 else 0, { crop = it == 1 })
            if (!crop) {
                Text(stringResource(R.string.filter), style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ScanFilter.entries.size) { i -> val f = ScanFilter.entries[i]
                        FilterChip(selected = cur.filter == f, onClick = { cur.filter = f }, label = { Text(stringResource(f.label), style = if (cur.filter == f) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge) }) }
                }
            } else Text(stringResource(R.string.drag_the_four_corners_onto), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExOutlinedButton(onClick = { scope.launch { withContext(Dispatchers.Default) { cur.autoCrop() } } }) { Icon(Icons.Rounded.AutoAwesome, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.auto_crop)) }
                ExOutlinedButton(onClick = { cur.rotation = (cur.rotation + 90) % 360; cur.corners = FullCorners }) { Icon(Icons.AutoMirrored.Rounded.RotateRight, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.rotate)) }
                ExOutlinedButton(onClick = { cur.corners = FullCorners }) { Icon(Icons.Rounded.CropFree, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.reset_crop)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (OCR_AVAILABLE) ExOutlinedButton(enabled = !ocrBusy, onClick = { scope.launch {
                    ocrBusy = true
                    ocrText = withContext(Dispatchers.Default) { ocr(ImageProc.process(cur.base(), cur.rotation, cur.corners, ScanFilter.ORIGINAL), ctx.prefs.settings.first().ocrScript) }.ifBlank { ctx.getString(R.string.no_text_page) }
                    ocrBusy = false } }) { Icon(Icons.Rounded.TextFields, null); Spacer(Modifier.width(6.dp)); Text(if (ocrBusy) stringResource(R.string.reading_ellipsis) else stringResource(R.string.copy_text)) }
                ExOutlinedButton(onClick = { val i = pager.currentPage; pages.removeAt(i).file.delete() }) { Icon(Icons.Rounded.Delete, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.delete_page)) }
            }
            Spacer(Modifier.height(4.dp))
            ExButton(onClick = { showSave = true }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Icon(Icons.Rounded.PictureAsPdf, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.save_as_pdf_count, pages.size)) }
            ExOutlinedButton(onClick = onAddMore, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.AddAPhoto, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.add_another_page)) }
        }
    }
    val pager_: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = !crop, pageSpacing = 16.dp, contentPadding = PaddingValues(16.dp)) { i ->
                pages.getOrNull(i)?.let { EditablePage(it, crop) }
            }
            Text(stringResource(R.string.page_x_of_y, pager.currentPage + 1, pages.size), Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp), style = MaterialTheme.typography.labelMedium)
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.review_scan), style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back_to_camera)) } })
    }) { pad ->
        if (win.compact) Column(Modifier.padding(pad).fillMaxSize()) { pager_(Modifier.weight(1f)); tools(Modifier.heightIn(max = 300.dp).padding(16.dp)) }
        else Row(Modifier.padding(pad).fillMaxSize()) { pager_(Modifier.weight(1f).fillMaxHeight()); tools(Modifier.width(340.dp).fillMaxHeight().padding(16.dp)) }
    }

    if (showSave) {
        var name by remember { mutableStateOf("Scan " + SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.US).format(Date())) }
        var a4 by remember { mutableStateOf(false) }
        var searchable by remember { mutableStateOf(true) }
        AlertDialog(onDismissRequest = { if (!saving) showSave = false }, title = { Text(stringResource(R.string.save_scan)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, suffix = { Text(stringResource(R.string.pdf)) }, label = { Text(stringResource(R.string.file_name)) })
                ConnectedChoice(listOf(stringResource(R.string.fit_page), "A4"), if (a4) 1 else 0, { a4 = it == 1 })
                if (OCR_AVAILABLE) Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(stringResource(R.string.searchable_pdf), style = MaterialTheme.typography.titleSmall); Text(stringResource(R.string.adds_an_invisible_text_layer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Switch(searchable, { searchable = it })
                }
                if (saving) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                saveError?.let { Text(stringResource(R.string.couldnt_save_reason, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            } },
            confirmButton = { ExTextButton(enabled = name.isNotBlank() && !saving, onClick = {
                scope.launch {
                    saving = true; saveError = null
                    val snapshot = pages.toList()
                    val r = withContext(Dispatchers.IO) { runCatching {
                        val out = uniqueFile(ctx.libraryDir(), name.trim() + ".pdf")
                        val cfg = ctx.prefs.settings.first()
                        val script = if (searchable) cfg.ocrScript else OcrScript.LATIN
                        val sq = ScanQuality.of(cfg.scanQuality)
                        PdfOps.writeScanPdf(out, snapshot.size, sq.jpeg, a4) { i ->
                            val p = snapshot[i]
                            val decoded = ImageProc.decode(p.file.path, sq.exportSide)
                            val b = ImageProc.process(decoded, p.rotation, p.corners, p.filter)
                            if (b !== decoded) decoded.recycle()   // writeScanPdf recycles b; the decoded page is ours to free
                            b to (if (searchable) ocrLines(b, script) else emptyList())
                        }
                        ctx.publish(out)
                    } }
                    saving = false
                    r.onSuccess { vm.clear(); showSave = false; onSaved(it) }
                        .onFailure { saveError = (it.message ?: it.javaClass.simpleName) }
                }
            }) { Text(stringResource(R.string.save)) } },
            dismissButton = { ExTextButton(enabled = !saving, onClick = { showSave = false }) { Text(stringResource(R.string.cancel)) } })
    }
    ocrText?.let { t ->
        AlertDialog(onDismissRequest = { ocrText = null }, title = { Text(stringResource(R.string.recognised_text)) },
            text = { Text(t, Modifier.verticalScroll(rememberScrollState()).heightIn(max = 360.dp)) },
            confirmButton = { ExTextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("scan text", t))) }; ocrText = null }) { Text(stringResource(R.string.copy)) } },
            dismissButton = { ExTextButton(onClick = { ocrText = null }) { Text(stringResource(R.string.close)) } })
    }
}

@Composable
private fun EditablePage(p: ScanPage, crop: Boolean) {
    val bmp by produceState<Bitmap?>(null, p, p.rotation, p.filter, if (crop) null else p.corners, crop) {
        value = withContext(Dispatchers.Default) {
            runCatching { if (crop) ImageProc.rotate(p.base(), p.rotation) else ImageProc.process(p.base(), p.rotation, p.corners, p.filter) }.getOrNull()
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b == null) { LoadingIndicator(Modifier.size(48.dp)); return@Box }
        var size by remember { mutableStateOf(IntSize(1, 1)) }
        var active by remember { mutableIntStateOf(-1) }
        val handle = MaterialTheme.colorScheme.primary
        val ink = MaterialTheme.colorScheme.onSurface
        Box(Modifier.aspectRatio(b.width.toFloat() / b.height).border(1.dp, MaterialTheme.colorScheme.outline).onSizeChanged { size = it }
            .then(if (crop) Modifier.pointerInput(p) {
                detectDragGestures(onDragStart = { o ->
                    active = p.corners.indices.minByOrNull { i -> (Offset(p.corners[i].x * size.width, p.corners[i].y * size.height) - o).getDistance() } ?: -1
                }, onDragEnd = { active = -1 }, onDragCancel = { active = -1 }) { ch, drag ->
                    ch.consume()
                    if (active >= 0) {
                        val c = p.corners[active]
                        p.corners = p.corners.toMutableList().also { it[active] = Pt((c.x + drag.x / size.width).coerceIn(0f, 1f), (c.y + drag.y / size.height).coerceIn(0f, 1f)) }
                    }
                }
            } else Modifier)) {
            Image(b.asImageBitmap(), stringResource(R.string.scanned_page), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            if (crop) Canvas(Modifier.fillMaxSize()) {
                val pts = p.corners.map { Offset(it.x * size.width, it.y * size.height) }
                val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                drawPath(path, handle.copy(alpha = 0.14f))
                drawPath(path, handle, style = Stroke(3.dp.toPx()))
                pts.forEachIndexed { i, o -> drawCircle(Color.White, if (i == active) 16.dp.toPx() else 12.dp.toPx(), o); drawCircle(ink, if (i == active) 16.dp.toPx() else 12.dp.toPx(), o, style = Stroke(2.dp.toPx())) }
            }
        }
    }
}
