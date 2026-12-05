package `in`.visheshraghuvanshi.voffice.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTransformGestures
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
import `in`.visheshraghuvanshi.voffice.core.*
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R

/** What a drag draws: freehand ink, or a shape from where the drag starts to where it ends. */
internal enum class Shape(val label: Int) { PEN(R.string.pen), LINE(R.string.shape_line), ARROW(R.string.shape_arrow), RECT(R.string.shape_rectangle), ELLIPSE(R.string.shape_ellipse) }

/** A shape as the polyline the core burns in (an arrow's head is drawn as two strokes back from its tip). */
internal fun shapePoints(t: Shape, a: Offset, b: Offset): List<Offset> = when (t) {
    Shape.PEN -> listOf(a, b)
    Shape.LINE -> listOf(a, b)
    Shape.ARROW -> {
        val ang = kotlin.math.atan2(b.y - a.y, b.x - a.x); val len = (b - a).getDistance().coerceAtMost(60f).coerceAtLeast(12f) * 0.35f
        fun head(d: Float) = Offset(b.x - len * kotlin.math.cos(ang + d), b.y - len * kotlin.math.sin(ang + d))
        listOf(a, b, head(0.5f), b, head(-0.5f))
    }
    Shape.RECT -> listOf(a, Offset(b.x, a.y), b, Offset(a.x, b.y), a)
    Shape.ELLIPSE -> { val c = (a + b) / 2f; val rx = kotlin.math.abs(b.x - a.x) / 2; val ry = kotlin.math.abs(b.y - a.y) / 2
        (0..48).map { k -> val t2 = 2 * Math.PI * k / 48; Offset(c.x + rx * kotlin.math.cos(t2).toFloat(), c.y + ry * kotlin.math.sin(t2).toFloat()) } }
}

/** Typed text as a transparent picture in the ink colour, placed like a signature image (drag to move, pinch to size). */
internal fun textBitmap(text: String, argb: Int): Bitmap {
    val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = argb; textSize = 72f }
    val w = text.lines().maxOf { paint.measureText(it) }.toInt().coerceAtLeast(1) + 16
    val layout = android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, w).build()
    val bmp = Bitmap.createBitmap(w, layout.height.coerceAtLeast(1) + 8, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(bmp).apply { translate(8f, 4f); layout.draw(this) }
    return bmp
}

private val Inks = listOf(0xFF181816.toInt(), 0xFF2F5DD0.toInt(), 0xFFC62828.toInt(), 0xFF2E7D32.toInt(), 0xFFFDD835.toInt())

/** Draw / sign: freehand ink and a highlighter, burned into the PDF by the Rust core. */
@Composable
fun AnnotateScreen(uri: Uri, onBack: () -> Unit, onSaved: (Uri) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val win = LocalWin.current
    var src by remember { mutableStateOf<PdfSource?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(0) }
    val strokes = remember { mutableStateMapOf<Int, List<Stroke>>() }
    var ink by remember { mutableIntStateOf(Inks[0]) }
    var highlighter by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val stamps = remember { mutableStateMapOf<Int, List<Stamp>>() }
    var stampMode by remember { mutableStateOf(false) }
    var shape by remember { mutableStateOf(Shape.PEN) }
    var shapeMenu by remember { mutableStateOf(false) }
    var askText by remember { mutableStateOf(false) }
    val dens = LocalDensity.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            val bmp = withContext(Dispatchers.IO) { runCatching { loadSignature(ctx, u) }.getOrNull() }
            if (bmp == null) error = ctx.getString(R.string.cant_read_image) else { stamps[page] = stamps[page].orEmpty() + Stamp(bmp, 0.5f, 0.8f, 0.3f); stampMode = true }
        }
    }

    LaunchedEffect(uri) {
        try { src = withContext(Dispatchers.IO) { PdfSource.open(ctx, uri) } }
        catch (e: PasswordRequired) { error = "This PDF is protected. Unlock it first from Tools." } catch (e: Throwable) { error = e.message }
    }
    DisposableEffect(Unit) { onDispose { src?.close() } }
    val total = src?.pageCount ?: 0
    val any = strokes.values.any { it.isNotEmpty() } || stamps.values.any { it.isNotEmpty() }

    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.draw_sign), style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { ExIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
            actions = {
                ExIconButton(onClick = { if (stampMode) { stamps[page] = stamps[page].orEmpty().dropLast(1); if (stamps[page].orEmpty().isEmpty()) stampMode = false } else strokes[page] = strokes[page].orEmpty().dropLast(1) }, enabled = if (stampMode) stamps[page].orEmpty().isNotEmpty() else strokes[page].orEmpty().isNotEmpty()) { Icon(if (stampMode) Icons.Rounded.Delete else Icons.AutoMirrored.Rounded.Undo, if (stampMode) stringResource(R.string.remove_signature_image) else stringResource(R.string.undo_stroke)) }
                ExButton(enabled = any && !saving, modifier = Modifier.padding(end = 8.dp), onClick = {
                    scope.launch {
                        saving = true
                        val r = withContext(Dispatchers.IO) { runCatching { ctx.publish(PdfOps.annotate(ctx, src!!.effectiveUri, strokes.filterValues { it.isNotEmpty() },
                            uniqueFile(ctx.libraryDir(), ctx.queryMeta(uri).name.substringBeforeLast('.') + " (signed).pdf"), stamps.filterValues { it.isNotEmpty() })) } }
                        saving = false
                        r.onSuccess { onSaved(it) }.onFailure { error = it.message }
                    }
                }) { Text(if (saving) stringResource(R.string.saving) else stringResource(R.string.save)) }
            })
    }, bottomBar = {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
            HorizontalFloatingToolbar(expanded = true, shape = `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.toolbar,
                leadingContent = { ExIconButton(onClick = { page = (page - 1).coerceAtLeast(0) }, enabled = page > 0) { Icon(Icons.AutoMirrored.Rounded.NavigateBefore, stringResource(R.string.previous_page)) } },
                trailingContent = { ExIconButton(onClick = { page = (page + 1).coerceAtMost(total - 1) }, enabled = page < total - 1) { Icon(Icons.AutoMirrored.Rounded.NavigateNext, stringResource(R.string.next_page)) } },
                content = {
                    Text("${page + 1}/$total", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 4.dp))
                    Inks.take(4).forEach { c ->
                        Box(Modifier.padding(horizontal = 3.dp).size(if (c == ink) 28.dp else 22.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch).background(Color(c))
                            .border(if (c == ink) 3.dp else 1.dp, MaterialTheme.colorScheme.outline, `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch)
                            .clickable(onClickLabel = stringResource(R.string.pick_ink_colour)) { ink = c })
                    }
                    ExIconToggle(checked = highlighter, onCheckedChange = { highlighter = it; if (it) shape = Shape.PEN }) { Icon(Icons.Rounded.Highlight, stringResource(R.string.highlighter)) }
                    Box {
                        ExIconToggle(checked = shape != Shape.PEN, onCheckedChange = { shapeMenu = true }) {
                            Icon(when (shape) { Shape.PEN -> Icons.Rounded.Category; Shape.LINE -> Icons.Rounded.HorizontalRule; Shape.ARROW -> Icons.Rounded.NorthEast
                                Shape.RECT -> Icons.Rounded.CropSquare; Shape.ELLIPSE -> Icons.Rounded.RadioButtonUnchecked }, stringResource(R.string.shapes))
                        }
                        DropdownMenu(shapeMenu, { shapeMenu = false }) {
                            Shape.entries.forEach { t -> DropdownMenuItem(text = { Text(stringResource(t.label)) }, onClick = { shape = t; shapeMenu = false; if (t != Shape.PEN) highlighter = false; stampMode = false },
                                trailingIcon = { if (t == shape) Icon(Icons.Rounded.Check, null) }) }
                        }
                    }
                    ExIconButton(onClick = { askText = true }) { Icon(Icons.Rounded.TextFields, stringResource(R.string.add_text)) }
                    ExIconButton(onClick = { picker.launch(arrayOf("image/*")) }) { Icon(Icons.Rounded.AddPhotoAlternate, stringResource(R.string.add_a_signature_image)) }
                    if (stampMode) ExIconButton(onClick = { stampMode = false }) { Icon(Icons.Rounded.Check, stringResource(R.string.done_placing_image)) }
                })
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
            val s = src
            when {
                error != null -> EmptyState(Icons.Rounded.ErrorOutline, stringResource(R.string.cant_annotate), error!!)
                s == null -> LoadingIndicator(Modifier.size(64.dp))
                else -> key(page) {
                    val ratio by produceState(0.707f, s, page) { value = withContext(Dispatchers.IO) { s.ratio(page) } }
                    val bmp by produceState<Bitmap?>(null, s, page) { value = withContext(Dispatchers.IO) { runCatching { s.render(page, 1400) }.getOrNull() } }
                    var size by remember { mutableStateOf(IntSize(1, 1)) }
                    var live by remember { mutableStateOf<List<Offset>>(emptyList()) }
                    Box(Modifier.padding(12.dp).aspectRatio(ratio).background(Color.White).onSizeChanged { size = it }
                        .pointerInput(ink, highlighter, stampMode, shape) {
                            if (stampMode) detectTransformGestures { _, pan, zoom, _ ->
                                val list = stamps[page].orEmpty(); val last = list.lastOrNull() ?: return@detectTransformGestures
                                stamps[page] = list.dropLast(1) + Stamp(last.bmp, (last.cx + pan.x / size.width).coerceIn(0f, 1f), (last.cy + pan.y / size.height).coerceIn(0f, 1f), (last.w * zoom).coerceIn(0.05f, 1f))
                            } else detectDragGestures(onDragStart = { live = listOf(it) }, onDragEnd = {
                                val pts = if (shape == Shape.PEN || live.size < 2) live else shapePoints(shape, live.first(), live.last())
                                if (pts.size > 1) strokes[page] = strokes[page].orEmpty() + Stroke(pts.map { Pt(it.x / size.width, it.y / size.height) }, ink,
                                    if (highlighter) 14f else 2.2f, if (highlighter) 0.35f else 1f)
                                live = emptyList()
                            }, onDragCancel = { live = emptyList() }) { change, _ -> change.consume(); live = if (shape == Shape.PEN) live + change.position else listOf(live.first(), change.position) }
                        }) {
                        bmp?.let { Image(it.asImageBitmap(), stringResource(R.string.page_n, page + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                        stamps[page].orEmpty().forEachIndexed { i, st ->
                            val wPx = st.w * size.width; val hPx = wPx * st.bmp.height / st.bmp.width
                            Image(st.bmp.asImageBitmap(), stringResource(R.string.signature_image),
                                Modifier.offset { IntOffset((st.cx * size.width - wPx / 2).roundToInt(), (st.cy * size.height - hPx / 2).roundToInt()) }
                                    .size(with(dens) { wPx.toDp() }, with(dens) { hPx.toDp() })
                                    .then(if (stampMode && i == stamps[page].orEmpty().lastIndex) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier))
                        }
                        Canvas(Modifier.fillMaxSize()) {
                            fun draw(pts: List<Offset>, c: Int, w: Float, a: Float) {
                                if (pts.size < 2) return
                                val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
                                drawPath(path, Color(c).copy(alpha = a), style = DrawStroke(w * size.width / 595f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                            strokes[page].orEmpty().forEach { st -> draw(st.pts.map { Offset(it.x * size.width, it.y * size.height) }, st.argb, st.widthPt, st.alpha) }
                            draw(if (shape == Shape.PEN || live.size < 2) live else shapePoints(shape, live.first(), live.last()), ink, if (highlighter) 14f else 2.2f, if (highlighter) 0.35f else 1f)
                        }
                    }
                }
            }
        }
    }
    if (askText) {
        var t by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { askText = false }, title = { Text(stringResource(R.string.add_text)) },
            text = { OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.text)) }) },
            confirmButton = { ExButton(enabled = t.isNotBlank(), onClick = { askText = false; stamps[page] = stamps[page].orEmpty() + Stamp(textBitmap(t.trimEnd(), ink), 0.5f, 0.3f, 0.4f); stampMode = true }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { ExTextButton(onClick = { askText = false }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** Loads a photo or scan of a signature and makes the paper background transparent so only the ink is stamped. */
private fun loadSignature(ctx: android.content.Context, uri: Uri): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1; while (bounds.outWidth / sample > 1200) sample *= 2
    val src = ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        ?: throw java.io.IOException("Unreadable image")
    val w = src.width; val h = src.height; val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
    var hasAlpha = false
    for (c in px) if (AColor.alpha(c) < 250) { hasAlpha = true; break }
    if (!hasAlpha) for (i in px.indices) {
        val c = px[i]; val lum = (AColor.red(c) * 299 + AColor.green(c) * 587 + AColor.blue(c) * 114) / 1000
        val a = ((225 - lum) * 255 / 85).coerceIn(0, 255) // white paper -> transparent, dark ink -> opaque
        px[i] = AColor.argb(a, AColor.red(c), AColor.green(c), AColor.blue(c))
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); out.setPixels(px, 0, w, 0, 0, w, h)
    if (out !== src) src.recycle()
    return out
}
