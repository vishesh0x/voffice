package `in`.visheshraghuvanshi.documents.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.Undo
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.documents.core.*
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.documents.R
import androidx.compose.ui.res.pluralStringResource

/** Black out sensitive areas. Affected pages become flat images, so the hidden content is really removed. */
@Composable
fun RedactScreen(uri: Uri, onBack: () -> Unit, onSaved: (Uri) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var src by remember { mutableStateOf<PdfSource?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(0) }
    val boxes = remember { mutableStateMapOf<Int, List<RedactBox>>() }
    var saving by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }

    LaunchedEffect(uri) {
        try { src = withContext(Dispatchers.IO) { PdfSource.open(ctx, uri) } }
        catch (e: PasswordRequired) { error = "This PDF is protected. Unlock it first from Tools." } catch (e: Throwable) { error = e.message }
    }
    DisposableEffect(Unit) { onDispose { src?.close() } }
    val total = src?.pageCount ?: 0
    val marked = boxes.filterValues { it.isNotEmpty() }
    val pageCountMarked = marked.size

    fun save() {
        val s = src ?: return
        scope.launch {
            saving = true
            val r = withContext(Dispatchers.IO) { runCatching {
                val flat = marked.mapValues { (pi, list) ->
                    val bm = s.render(pi, 1654).copy(Bitmap.Config.ARGB_8888, true)
                    val c = android.graphics.Canvas(bm); val paint = android.graphics.Paint().apply { color = android.graphics.Color.BLACK; style = android.graphics.Paint.Style.FILL }
                    val w = bm.width.toFloat(); val h = bm.height.toFloat()
                    list.forEach { b -> c.drawRect(b.l * w - 2f, b.t * h - 2f, b.r * w + 2f, b.b * h + 2f, paint) }
                    bm
                }
                ctx.publish(PdfOps.redact(ctx, s.effectiveUri, flat, uniqueFile(ctx.libraryDir(), ctx.queryMeta(uri).name.substringBeforeLast('.') + " (redacted).pdf")))
            } }
            saving = false
            r.onSuccess { onSaved(it) }.onFailure { error = it.message }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.redact), style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
            actions = {
                IconButton(onClick = { boxes[page] = boxes[page].orEmpty().dropLast(1) }, enabled = boxes[page].orEmpty().isNotEmpty()) { Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.undo_last_box)) }
                ExButton(enabled = pageCountMarked > 0 && !saving, modifier = Modifier.padding(end = 8.dp), onClick = { confirm = true }) { Text(if (saving) stringResource(R.string.saving) else stringResource(R.string.apply)) }
            })
    }, bottomBar = {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
            HorizontalFloatingToolbar(expanded = true,
                leadingContent = { IconButton(onClick = { page = (page - 1).coerceAtLeast(0) }, enabled = page > 0) { Icon(Icons.AutoMirrored.Rounded.NavigateBefore, stringResource(R.string.previous_page)) } },
                trailingContent = { IconButton(onClick = { page = (page + 1).coerceAtMost(total - 1) }, enabled = page < total - 1) { Icon(Icons.AutoMirrored.Rounded.NavigateNext, stringResource(R.string.next_page)) } },
                content = { Text(pluralStringResource(R.plurals.redact_status, boxes[page].orEmpty().size, page + 1, total, boxes[page].orEmpty().size), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 8.dp)) })
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
            val s = src
            when {
                error != null -> EmptyState(Icons.Rounded.ErrorOutline, stringResource(R.string.cant_redact), error!!)
                s == null -> LoadingIndicator(Modifier.size(64.dp))
                else -> key(page) {
                    val ratio by produceState(0.707f, s, page) { value = withContext(Dispatchers.IO) { s.ratio(page) } }
                    val bmp by produceState<Bitmap?>(null, s, page) { value = withContext(Dispatchers.IO) { runCatching { s.render(page, 1400) }.getOrNull() } }
                    var size by remember { mutableStateOf(IntSize(1, 1)) }
                    var start by remember { mutableStateOf<Offset?>(null) }
                    var cur by remember { mutableStateOf(Offset.Zero) }
                    Box(Modifier.padding(12.dp).aspectRatio(ratio).background(Color.White).onSizeChanged { size = it }
                        .pointerInput(page) {
                            detectDragGestures(onDragStart = { start = it; cur = it }, onDragEnd = {
                                val a = start; start = null
                                if (a != null && size.width > 0 && size.height > 0) {
                                    val l = minOf(a.x, cur.x) / size.width; val r = maxOf(a.x, cur.x) / size.width
                                    val t = minOf(a.y, cur.y) / size.height; val b = maxOf(a.y, cur.y) / size.height
                                    if (r - l > 0.01f && b - t > 0.005f) boxes[page] = boxes[page].orEmpty() + RedactBox(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), r.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
                                }
                            }, onDragCancel = { start = null }) { change, _ -> change.consume(); cur = change.position }
                        }) {
                        bmp?.let { Image(it.asImageBitmap(), stringResource(R.string.page_n, page + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                        Canvas(Modifier.fillMaxSize()) {
                            fun box(l: Float, t: Float, r: Float, b: Float) {
                                drawRect(Color.Black.copy(alpha = 0.6f), Offset(l, t), androidx.compose.ui.geometry.Size(r - l, b - t))
                                drawRect(Color(0xFFD32F2F), Offset(l, t), androidx.compose.ui.geometry.Size(r - l, b - t), style = DrawStroke(2f))
                            }
                            boxes[page].orEmpty().forEach { box(it.l * size.width, it.t * size.height, it.r * size.width, it.b * size.height) }
                            start?.let { a -> box(minOf(a.x, cur.x), minOf(a.y, cur.y), maxOf(a.x, cur.x), maxOf(a.y, cur.y)) }
                        }
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text(stringResource(R.string.apply_redaction)) },
        text = { Text(pluralStringResource(R.plurals.redact_confirm, pageCountMarked, pageCountMarked)) },
        confirmButton = { TextButton(onClick = { confirm = false; save() }) { Text(stringResource(R.string.apply)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } })
}
