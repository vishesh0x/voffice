package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.ui.res.pluralStringResource
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.saveable.rememberSaveable
import `in`.visheshraghuvanshi.voffice.prefs
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.voffice.core.*
import java.io.File
import java.lang.ref.SoftReference
import java.util.concurrent.Executors
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R

class ScanPage(val file: File) {
    var rotation by mutableIntStateOf(0)
    var corners by mutableStateOf(FullCorners)
    var filter by mutableStateOf(ScanFilter.ENHANCE)
    private var cache: SoftReference<Bitmap>? = null
    /** Decoded (EXIF-corrected) working copy used for previews. */
    fun base(): Bitmap = cache?.get() ?: ImageProc.decode(file.path, 1400).also { cache = SoftReference(it) }
    /** Finds the page edges; keeps the full frame when nothing convincing is found. */
    fun autoCrop(): Boolean = Detector.detect(ImageProc.rotate(base(), rotation))?.let { corners = it; true } ?: false
    /** Finds the page, then picks the filter that suits what is on it (text, colour, or a photo that is not a page). */
    fun prepare() {
        runCatching { autoCrop() }
        runCatching {
            val b = base(); val r = ImageProc.rotate(b, rotation); val page = ImageProc.warp(r, corners)
            try { Detector.suggestFilter(page)?.let { filter = it } }
            finally { if (page !== r && page !== b) page.recycle(); if (r !== b) r.recycle() }
        }
    }
}

class ScanViewModel : ViewModel() {
    val pages: SnapshotStateList<ScanPage> = mutableStateListOf()
    fun clear() { pages.forEach { it.file.delete() }; pages.clear() }

    fun importImage(ctx: android.content.Context, uri: Uri) {
        val p = ScanPage(ctx.copyToCache(uri, "scan_${System.nanoTime()}.jpg"))
        p.prepare()
        pages.add(p)
    }
    /** Each PDF page becomes a scan page (re-filter, re-crop, re-export). */
    fun importPdf(ctx: android.content.Context, uri: Uri) {
        PdfSource.open(ctx, uri).use { s ->
            for (i in 0 until minOf(s.pageCount, 60)) {
                val f = File(ctx.cacheDir, "scan_${System.nanoTime()}.jpg")
                f.outputStream().use { s.render(i, 1600).compress(Bitmap.CompressFormat.JPEG, 92, it) }
                pages.add(ScanPage(f).also { it.filter = ScanFilter.ORIGINAL })
            }
        }
    }
}

@Composable
fun ScanScreen(vm: ScanViewModel, onBack: () -> Unit, onReview: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val win = LocalWin.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) perm.launch(Manifest.permission.CAMERA) }
    var torch by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(true) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf<List<Pt>?>(null) }
    var frame by remember { mutableStateOf(3 to 4) }
    val owner = LocalLifecycleOwner.current
    val settings by ctx.prefs.settings.collectAsState(Settings())
    val quality = ScanQuality.of(settings.scanQuality)
    // The photo is taken at the camera's largest size (or about 12 MP in Standard, or the sensor's full resolution in Maximum, where the device
    // allows it) at JPEG quality 100; the saved PDF then keeps as much of it as the quality setting says (see ScanEdit).
    val capture = remember(quality) {
        val resolution = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).apply {
            when (quality.capture) {
                ScanQuality.Capture.ABOUT_12_MP -> setResolutionStrategy(ResolutionStrategy(android.util.Size(4032, 3024), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                ScanQuality.Capture.LARGEST -> setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                ScanQuality.Capture.FULL_SENSOR -> { setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY); setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE) }
            }
        }.build()
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setJpegQuality(100).setResolutionSelector(resolution).build()
    }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var lenses by remember { mutableStateOf<List<Lens>>(emptyList()) }
    var lensKey by rememberSaveable { mutableStateOf("") }
    val analysis = remember { ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build() }
    val exec = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { analysis.clearAnalyzer(); exec.shutdown() } }

    fun shoot() {
        if (capturing) return
        capturing = true
        val f = File(ctx.cacheDir, "scan_${System.nanoTime()}.jpg")
        capture.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(), ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(o: ImageCapture.OutputFileResults) {
                scope.launch {
                    withContext(Dispatchers.Default) { val p = ScanPage(f); p.prepare(); vm.pages.add(p) }
                    capturing = false
                }
            }
            override fun onError(e: ImageCaptureException) { capturing = false }
        })
    }

    // (Re)bind the camera when the preview, the permission, the quality or the chosen lens changes.
    LaunchedEffect(previewView, granted, quality, lensKey) {
        val pv = previewView ?: return@LaunchedEffect
        if (!granted) return@LaunchedEffect
        val provider = awaitCameraProvider(ctx)
        val lens = lenses.firstOrNull { it.key == lensKey }
        fun bind(sel: CameraSelector): Camera? = try {
            val pr = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
            provider.unbindAll()
            provider.bindToLifecycle(owner, sel, pr, capture, analysis)
        } catch (_: Throwable) { null }
        val cam = bind(lens?.selector ?: CameraSelector.DEFAULT_BACK_CAMERA) ?: bind(CameraSelector.DEFAULT_BACK_CAMERA)
        camera = cam
        if (cam != null) {
            lens?.zoom?.let { cam.cameraControl.setZoomRatio(it) }
            cam.cameraControl.enableTorch(torch)
            if (lenses.isEmpty()) lenses = describeLenses(provider, cam)
        }
    }

    // Live edge detection on the camera feed; a steady quad for ~1 s triggers the shutter when "Auto" is on.
    LaunchedEffect(granted) {
        if (!granted) return@LaunchedEffect
        var last = 0L; var prev: List<Pt>? = null; var stable = 0; var misses = 0
        analysis.setAnalyzer(exec) { img ->
            try {
                val now = System.currentTimeMillis()
                if (now - last < 140) return@setAnalyzer
                last = now
                val plane = img.planes[0]; val buf = plane.buffer; val bytes = ByteArray(buf.remaining()); buf.get(bytes)
                val r = Detector.detectFrame(bytes, img.width, img.height, plane.rowStride, img.imageInfo.rotationDegrees)
                val q = r?.first
                if (r != null) frame = r.second to r.third
                if (q == null) { if (++misses > 3) { live = null; prev = null; stable = 0 } }
                else {
                    misses = 0
                    val sm = prev?.let { p -> q.indices.map { i -> Pt(p[i].x * 0.5f + q[i].x * 0.5f, p[i].y * 0.5f + q[i].y * 0.5f) } } ?: q
                    val moved = prev?.let { p -> q.indices.map { i -> kotlin.math.hypot(p[i].x - q[i].x, p[i].y - q[i].y) }.average() } ?: 1.0
                    stable = if (moved < 0.025) stable + 1 else 0
                    prev = sm; live = sm
                    if (auto && stable >= 7 && !capturing) { stable = 0; ContextCompat.getMainExecutor(ctx).execute { shoot() } }
                }
            } finally { img.close() }
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) scope.launch { busy = true; withContext(Dispatchers.IO) { uris.forEach { runCatching { vm.importImage(ctx, it) } } }; busy = false }
    }
    val pdfPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch { busy = true; withContext(Dispatchers.IO) { runCatching { vm.importPdf(ctx, u) } }; busy = false }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.scan), style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { ExIconButton(onClick = { vm.clear(); onBack() }) { Icon(Icons.Rounded.Close, stringResource(R.string.close_scanner)) } },
            actions = {
                FilterChip(selected = auto, onClick = { auto = !auto }, label = { Text(stringResource(R.string.auto), style = if (auto) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge) },
                    leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp)) })
                ExIconButton(onClick = { torch = !torch; camera?.cameraControl?.enableTorch(torch) }, enabled = granted) { Icon(if (torch) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff, stringResource(R.string.toggle_flash)) }
            })
    }) { pad ->
        val controls: @Composable (Modifier) -> Unit = { m ->
            Column(m, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
                if (vm.pages.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    itemsIndexed(vm.pages) { i, p ->
                        val b by produceState<Bitmap?>(null, p) { value = withContext(Dispatchers.IO) { runCatching { ImageProc.decode(p.file.path, 160) }.getOrNull() } }
                        Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))) {
                            b?.let { Image(it.asImageBitmap(), stringResource(R.string.captured_page_n, i + 1), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        }
                    }
                }
                if (busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth(0.6f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    FilledTonalIconButton(onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.size(52.dp)) { Icon(Icons.Rounded.PhotoLibrary, stringResource(R.string.import_photos)) }
                    FilledTonalIconButton(onClick = { pdfPick.launch(arrayOf("application/pdf")) }, modifier = Modifier.size(52.dp)) { Icon(Icons.Rounded.PictureAsPdf, stringResource(R.string.import_a_pdf)) }
                    Box(Modifier.size(80.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.fab).border(4.dp, MaterialTheme.colorScheme.onSurface, `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.fab).padding(7.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.fab)
                        .background(MaterialTheme.colorScheme.primary).clickable(enabled = granted && !capturing, onClickLabel = stringResource(R.string.capture_page)) { shoot() }, contentAlignment = Alignment.Center) {
                        if (capturing) LoadingIndicator(Modifier.size(36.dp), color = MaterialTheme.colorScheme.onPrimary)
                    }
                    BadgedBox(badge = { if (vm.pages.isNotEmpty()) Badge(containerColor = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary) { Text("${vm.pages.size}", style = MaterialTheme.typography.labelMediumEmphasized) } }) {
                        FilledIconButton(onClick = onReview, enabled = vm.pages.isNotEmpty(), modifier = Modifier.size(52.dp)) { Icon(Icons.Rounded.Check, pluralStringResource(R.plurals.review_n_pages, vm.pages.size, vm.pages.size)) }
                    }
                }
            }
        }
        val preview: @Composable (Modifier) -> Unit = { m ->
            Box(m.clip(MaterialTheme.shapes.extraLarge).border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                if (granted) {
                    val edge = MaterialTheme.colorScheme.tertiary
                    AndroidView(factory = { c -> PreviewView(c).also { it.scaleType = PreviewView.ScaleType.FIT_CENTER } },
                        update = { if (previewView !== it) previewView = it }, modifier = Modifier.fillMaxSize())
                    // Detected page outline, mapped into the letterboxed preview.
                    Canvas(Modifier.fillMaxSize()) {
                        val q = live ?: return@Canvas
                        val (fw, fh) = frame
                        val s = minOf(size.width / fw, size.height / fh)
                        val ox = (size.width - fw * s) / 2f; val oy = (size.height - fh * s) / 2f
                        val pts = q.map { Offset(ox + it.x * fw * s, oy + it.y * fh * s) }
                        val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                        drawPath(path, edge.copy(alpha = 0.18f)); drawPath(path, edge, style = Stroke(3.dp.toPx()))
                        pts.forEach { drawCircle(edge, 6.dp.toPx(), it) }
                    }
                    // Lens picker: ultra-wide / main / telephoto when the device offers them, or zoom stops.
                    if (lenses.size >= 2) Row(Modifier.align(Alignment.BottomCenter).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        lenses.forEach { l ->
                            val sel = if (lensKey.isEmpty()) l.default else l.key == lensKey
                            val desc = stringResource(l.description)
                            FilterChip(selected = sel, onClick = { lensKey = if (l.default) "" else l.key }, label = { Text(l.label) }, modifier = Modifier.semantics { contentDescription = desc })
                        }
                    }
                } else Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.NoPhotography, null, Modifier.size(48.dp))
                    Text(stringResource(R.string.camera_access_is_needed_to), style = MaterialTheme.typography.bodyMedium)
                    ExButton(onClick = { perm.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.allow_camera)) }
                }
            }
        }
        if (win.widthDp > win.heightDp * 1.2f || win.tabletop) {
            Row(Modifier.padding(pad).padding(16.dp).fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                preview(Modifier.weight(1f).fillMaxHeight()); controls(Modifier.width(300.dp).fillMaxHeight())
            }
        } else Column(Modifier.padding(pad).padding(16.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            preview(Modifier.weight(1f).fillMaxWidth()); controls(Modifier.fillMaxWidth())
        }
    }
}
