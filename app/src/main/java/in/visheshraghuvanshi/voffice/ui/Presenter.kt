package `in`.visheshraghuvanshi.voffice.ui

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.SideEffect
import `in`.visheshraghuvanshi.voffice.office.Transitions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.automirrored.rounded.SpeakerNotes
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.compose.LocalSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.office.Deck
import `in`.visheshraghuvanshi.voffice.office.SlideM
import `in`.visheshraghuvanshi.voffice.office.Effects
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.material.icons.rounded.AdsClick
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.utf16CodePoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A second screen for presenting (projector, monitor, TV, a Googlebook's external display), followed while the show runs. */
@Composable
private fun rememberPresentationDisplay(): Display? {
    val ctx = LocalContext.current
    val dm = remember { ctx.getSystemService(DisplayManager::class.java) }
    fun find() = dm?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)?.firstOrNull()
    var display by remember { mutableStateOf(find()) }
    DisposableEffect(dm) {
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) { display = find() }
            override fun onDisplayRemoved(id: Int) { display = find() }
            override fun onDisplayChanged(id: Int) {}
        }
        dm?.registerDisplayListener(l, Handler(Looper.getMainLooper()))
        onDispose { dm?.unregisterDisplayListener(l) }
    }
    return display
}

/** The audience's window on a second display: just the slide, black around it. */
private class AudienceWindow(ctx: Context, display: Display, private val view: ComposeView) : Presentation(ctx, display) {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContentView(view) }
}

@Composable
private fun Audience(d: Deck, page: Int, step: Int, st: ShowState) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        TransitionStage(d, page.coerceIn(0, d.slides.lastIndex), step)
        InkLayer(st, page, d.wPt / d.hPt, interactive = false, Modifier.fillMaxSize())
        st.blank?.let { Box(Modifier.fillMaxSize().background(it)) }
    }
}

/** Presenter tools shared by the presenter's screen and the audience's: pen, laser pointer, blank screen, slide grid, typed slide number. */
@androidx.compose.runtime.Stable
class ShowState {
    var tool by mutableIntStateOf(NONE)
    /** Ink per slide, each stroke as points in fractions of the slide (so it lines up on any screen); kept while the show runs. */
    val ink = androidx.compose.runtime.mutableStateMapOf<Int, List<List<Offset>>>()
    val stroke = androidx.compose.runtime.mutableStateListOf<Offset>()
    var laser by mutableStateOf<Offset?>(null)
    var blank by mutableStateOf<Color?>(null)
    var grid by mutableStateOf(false)
    var typed by mutableStateOf("")
    fun toggle(t: Int) { tool = if (tool == t) NONE else t; laser = null }
    fun blankWith(c: Color) { blank = if (blank == c) null else c }
    companion object { const val NONE = 0; const val PEN = 1; const val LASER = 2 }
}

/** Where a slide of [aspect] sits when fitted into [w] x [h], centred: left, top, width, height. */
private fun fit(w: Float, h: Float, aspect: Float): FloatArray =
    if (w / h > aspect) floatArrayOf((w - h * aspect) / 2, 0f, h * aspect, h) else floatArrayOf(0f, (h - w / aspect) / 2, w, w / aspect)

/** Ink and the laser dot over the slide fitted into this box; with [interactive], dragging draws (pen) or points (laser). */
@Composable
fun InkLayer(st: ShowState, page: Int, aspect: Float, interactive: Boolean, modifier: Modifier) {
    val tool = st.tool
    val input = if (!interactive || tool == ShowState.NONE) Modifier else Modifier.pointerInput(tool, page) {
        fun frac(o: Offset): Offset { val r = fit(size.width.toFloat(), size.height.toFloat(), aspect); return Offset((o.x - r[0]) / r[2], (o.y - r[1]) / r[3]) }
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            if (tool == ShowState.PEN) { st.stroke.clear(); st.stroke += frac(down.position) } else st.laser = frac(down.position)
            while (true) {
                val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) break
                c.consume()
                if (tool == ShowState.PEN) st.stroke += frac(c.position) else st.laser = frac(c.position)
            }
            if (tool == ShowState.PEN) { if (st.stroke.isNotEmpty()) st.ink[page] = st.ink[page].orEmpty() + listOf(st.stroke.toList()); st.stroke.clear() }
            else st.laser = null
        }
    }
    androidx.compose.foundation.Canvas(modifier.then(input)) {
        val r = fit(size.width, size.height, aspect)
        fun at(p: Offset) = Offset(r[0] + p.x * r[2], r[1] + p.y * r[3])
        val pen = androidx.compose.ui.graphics.drawscope.Stroke(width = r[2] * 0.005f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        fun draw(pts: List<Offset>) {
            if (pts.size == 1) { drawCircle(InkRed, pen.width / 2, at(pts[0])); return }
            val path = androidx.compose.ui.graphics.Path().apply { moveTo(at(pts[0]).x, at(pts[0]).y); for (q in pts.drop(1)) at(q).let { lineTo(it.x, it.y) } }
            drawPath(path, InkRed, style = pen)
        }
        st.ink[page]?.forEach(::draw)
        if (st.stroke.isNotEmpty()) draw(st.stroke)
        st.laser?.let { l -> val c = at(l); drawCircle(InkRed.copy(alpha = 0.25f), r[2] * 0.018f, c); drawCircle(InkRed, r[2] * 0.008f, c) }
    }
}
private val InkRed = Color(0xFFE5302A)

/** Every slide as a picture; tapping one goes there. */
@Composable
private fun SlideGrid(d: Deck, page: Int, go: (Int) -> Unit, close: () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(), typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF111111), contentColor = Color.White) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.all_slides), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    ExIconButton(onClick = close) { Icon(Icons.Rounded.Close, stringResource(R.string.close)) }
                }
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Adaptive(220.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(d.slides.size) { i ->
                        Column(Modifier.clickable(onClickLabel = stringResource(R.string.go_to_slide_n, i + 1)) { go(i) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            SlideCanvas(d.slides[i], d, Modifier.fillMaxWidth().then(if (i == page) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.RoundedCornerShape(6.dp)) else Modifier), border = false)
                            Text("${i + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Pen, laser, blank and grid buttons, for the slide show on this screen and the presenter view. */
@Composable
private fun ShowTools(st: ShowState, tint: Color) {
    @Composable fun toggle(on: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, click: () -> Unit) =
        androidx.compose.material3.IconToggleButton(on, { click() }, colors = androidx.compose.material3.IconButtonDefaults.iconToggleButtonColors(contentColor = tint, checkedContentColor = Color.Black, checkedContainerColor = Color.White)) { Icon(icon, label) }
    toggle(st.tool == ShowState.PEN, Icons.Rounded.Draw, stringResource(R.string.pen)) { st.toggle(ShowState.PEN) }
    toggle(st.tool == ShowState.LASER, Icons.Rounded.AdsClick, stringResource(R.string.laser_pointer)) { st.toggle(ShowState.LASER) }
    if (st.ink.values.any { it.isNotEmpty() }) ExIconButton(onClick = { st.ink.clear() }) { Icon(Icons.Rounded.LayersClear, stringResource(R.string.clear_ink), tint = tint) }
    toggle(st.blank == Color.Black, Icons.Rounded.DarkMode, stringResource(R.string.black_screen)) { st.blankWith(Color.Black) }
    ExIconButton(onClick = { st.grid = true }) { Icon(Icons.Rounded.GridView, stringResource(R.string.all_slides), tint = tint) }
}

/**
 * The slide on show, entering with the transition saved for it in the file (fade, push, wipe, cover or zoom; none cuts). Going
 * back plays the transition in reverse direction. Skipped when animations are turned off.
 */
@Composable
fun TransitionStage(d: Deck, page: Int, step: Int = Int.MAX_VALUE) {
    val reduced = LocalReducedMotion.current
    var last by remember { mutableIntStateOf(page) }
    val forward = page >= last
    SideEffect { last = page }
    androidx.compose.animation.AnimatedContent(page, Modifier.fillMaxSize(), contentAlignment = Alignment.Center, label = "slide",
        transitionSpec = {
            val kind = if (reduced) Transitions.NONE else d.slides.getOrNull(if (forward) targetState else initialState)?.transition ?: Transitions.NONE
            val dir = if (forward) 1 else -1
            val ms = 450; val ease = Motion.emphasized
            when (kind) {
                Transitions.FADE -> androidx.compose.animation.fadeIn(tween(ms, easing = ease)) togetherWith androidx.compose.animation.fadeOut(tween(ms, easing = ease))
                Transitions.PUSH -> androidx.compose.animation.slideInHorizontally(tween(ms, easing = ease)) { it * dir } togetherWith androidx.compose.animation.slideOutHorizontally(tween(ms, easing = ease)) { -it * dir }
                Transitions.WIPE -> androidx.compose.animation.expandHorizontally(tween(ms, easing = ease), expandFrom = if (forward) Alignment.Start else Alignment.End, clip = true) togetherWith
                    androidx.compose.animation.fadeOut(tween(1, delayMillis = ms))
                Transitions.COVER -> androidx.compose.animation.slideInHorizontally(tween(ms, easing = ease)) { it * dir } togetherWith androidx.compose.animation.fadeOut(tween(1, delayMillis = ms))
                Transitions.ZOOM -> (androidx.compose.animation.scaleIn(tween(ms, easing = ease), initialScale = 0.6f) + androidx.compose.animation.fadeIn(tween(ms, easing = ease))) togetherWith
                    androidx.compose.animation.fadeOut(tween(ms / 2))
                else -> androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
            }.using(androidx.compose.animation.SizeTransform(clip = false))
        }) { i ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // The slide that is leaving is shown as it was left: fully built when going forward, not built yet when going back.
            val s = d.slides[i.coerceIn(0, d.slides.lastIndex)]
            BuildStage(s, d, if (i == page) step else if (i < page) Int.MAX_VALUE else 0, Modifier.fillMaxWidth().heightIn(max = 4000.dp))
        }
    }
}

/**
 * A slide after [step] clicks. Going forward, the shapes of the new click come in with their effect (appear, fade, fly in from the
 * bottom, zoom from their centre, wipe from the left) over what was already there; stepping back removes them at once.
 */
@Composable
fun BuildStage(s: SlideM, d: Deck, step: Int, modifier: Modifier = Modifier) {
    val reduced = LocalReducedMotion.current
    val shown = step.coerceIn(0, s.clicks)
    val progress = remember(s) { androidx.compose.animation.core.Animatable(1f) }
    var playing by remember(s) { mutableIntStateOf(-1) }
    var last by remember(s) { mutableIntStateOf(shown) }
    LaunchedEffect(s, shown) {
        val forward = shown == last + 1
        last = shown
        if (forward && !reduced && s.effectAt(shown) != Effects.APPEAR) {
            playing = shown; progress.snapTo(0f)
            progress.animateTo(1f, tween(500, easing = Motion.decelerate))
        }
        playing = -1
    }
    val anim = playing == shown && shown > 0
    Box(modifier.clipToBounds()) {
        SlideCanvas(s.atStep(if (anim) shown - 1 else shown), d, Modifier.fillMaxWidth(), border = false)
        if (anim) {
            val layer = s.layerAt(shown)
            // Where the click's shapes are, as fractions of the slide: zoom grows from their centre, wipe and fly in cover their box.
            val l = layer.shapes.minOfOrNull { it.x }?.div(d.wPt) ?: 0f; val r = layer.shapes.maxOfOrNull { it.x + it.w }?.div(d.wPt) ?: 1f
            val t = layer.shapes.minOfOrNull { it.y }?.div(d.hPt) ?: 0f; val b = layer.shapes.maxOfOrNull { it.y + it.h }?.div(d.hPt) ?: 1f
            val effect = s.effectAt(shown)
            SlideCanvas(layer, d, Modifier.matchParentSize().graphicsLayer {
                val p = progress.value
                when (effect) {
                    Effects.FLY_IN -> translationY = (1f - p) * size.height * (1f - t).coerceAtLeast(0.1f)
                    Effects.ZOOM -> { transformOrigin = androidx.compose.ui.graphics.TransformOrigin((l + r) / 2, (t + b) / 2); scaleX = 0.2f + 0.8f * p; scaleY = scaleX; alpha = p }
                    Effects.WIPE -> { clip = true; shape = androidx.compose.ui.graphics.RectangleShape }
                    else -> alpha = p
                }
            }.then(if (effect == Effects.WIPE) Modifier.drawWithContent {
                clipRect(right = size.width * (l + (r - l) * progress.value)) { this@drawWithContent.drawContent() }
            } else Modifier), border = false)
        }
    }
}

private fun clock(s: Long) = "%d:%02d".format(s / 60, s % 60)

/**
 * The slide show. With a second display connected, the audience sees the slides there and this screen becomes the presenter view
 * (current and next slide, speaker notes, timer); without one, it shows the slides full screen and the presenter view is one tap
 * (or the N key) away, for rehearsing. Arrows / Page keys / Space / Enter move, Home / End jump, Esc ends.
 */
@Composable
fun SlideShow(d: Deck, start: Int, onPage: (Int) -> Unit, onExit: () -> Unit) {
    var page by remember { mutableIntStateOf(start.coerceIn(0, d.slides.lastIndex)) }
    // Clicks shown on this slide: shapes set to appear on click come in one per step before the next slide.
    var step by remember { mutableIntStateOf(0) }
    var presenter by remember { mutableStateOf(false) }
    val st = remember { ShowState() }
    val external = rememberPresentationDisplay()
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val saved = LocalSavedStateRegistryOwner.current
    val currentPage by rememberUpdatedState(page)
    val currentStep by rememberUpdatedState(step)
    LaunchedEffect(page) { onPage(page) }
    fun go(to: Int) { page = to.coerceIn(0, d.slides.lastIndex); step = 0 }
    fun next() { if (step < d.slides[page].clicks) step++ else if (page < d.slides.lastIndex) { page++; step = 0 } }
    fun prev() { if (step > 0) step-- else if (page > 0) { page--; step = d.slides[page].clicks } }

    // Slides on the second display for as long as it is connected.
    DisposableEffect(external, d) {
        val win = external?.let { disp ->
            val v = ComposeView(ctx).apply {
                setViewTreeLifecycleOwner(lifecycle); setViewTreeSavedStateRegistryOwner(saved)
                setContent { MaterialTheme { Audience(d, currentPage, currentStep, st) } }
            }
            runCatching { AudienceWindow(ctx, disp, v).also { it.show() } }.getOrNull()
        }
        onDispose { runCatching { win?.dismiss() } }
    }

    Dialog(onDismissRequest = onExit, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val fr = remember { FocusRequester() }
        // Switching between the audience and presenter views replaces the focused layout: take focus again so keys keep working.
        LaunchedEffect(presenter, external) { runCatching { fr.requestFocus() } }
        val keys = Modifier.focusRequester(fr).focusTarget().onPreviewKeyEvent { e ->
            val ch = e.utf16CodePoint.toChar()
            if (e.type != KeyEventType.KeyDown) false
            // A typed slide number and Enter go to that slide (as in PowerPoint and Impress).
            else if (ch.isDigit()) { st.typed = (st.typed + ch).takeLast(4); true }
            else if (e.key == Key.Enter && st.typed.isNotEmpty()) { st.typed.toIntOrNull()?.let { go(it - 1) }; st.typed = ""; true }
            else when (e.key) {
                Key.B, Key.Period -> { st.blankWith(Color.Black); true }
                Key.W, Key.Comma -> { st.blankWith(Color.White); true }
                Key.P -> { st.toggle(ShowState.PEN); true }
                Key.L -> { st.toggle(ShowState.LASER); true }
                Key.E -> { st.ink.remove(page); true }
                Key.G -> { st.grid = !st.grid; true }
                Key.DirectionRight, Key.DirectionDown, Key.PageDown, Key.Spacebar, Key.Enter -> { st.blank = null; next(); true }
                Key.DirectionLeft, Key.DirectionUp, Key.PageUp, Key.Backspace -> { prev(); true }
                Key.MoveHome -> { go(0); true }
                Key.MoveEnd -> { go(d.slides.lastIndex); true }
                Key.N -> { presenter = !presenter; true }
                Key.Escape -> { when { st.grid -> st.grid = false; st.blank != null -> st.blank = null; st.tool != ShowState.NONE -> st.toggle(st.tool); else -> onExit() }; true }
                else -> false
            }
        }
        // The show fades up from black rather than cutting in (instant with animations off).
        val reduced = LocalReducedMotion.current
        val shown = remember { androidx.compose.animation.core.Animatable(if (reduced) 1f else 0f) }
        LaunchedEffect(Unit) { shown.animateTo(1f, tween(220, easing = Motion.decelerate)) }
        Box(Modifier.fillMaxSize().background(Color.Black)) { Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }) {
            if (external != null || presenter) PresenterView(d, page, step, st, ::next, ::prev, onExit, keys, external?.name, onAudience = if (external == null) ({ presenter = false }) else null)
            else AudienceOnDevice(d, page, step, st, ::next, ::prev, onExit, { presenter = true }, keys)
            if (st.typed.isNotEmpty()) Text(stringResource(R.string.go_to_slide_n, st.typed.toInt()), Modifier.align(Alignment.BottomStart).padding(16.dp)
                .background(Color.Black.copy(alpha = 0.7f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp), color = Color.White)
            if (st.grid) SlideGrid(d, page, { go(it); st.grid = false }) { st.grid = false }
        } }
    }
}

@Composable
private fun AudienceOnDevice(d: Deck, page: Int, step: Int, st: ShowState, next: () -> Unit, prev: () -> Unit, onExit: () -> Unit, onPresenter: () -> Unit, keys: Modifier) {
    // Tap the right two thirds (or swipe left) for the next slide, the left third (or swipe right) for the previous one; with the pen
    // or laser on, touches draw or point instead. A blanked screen comes back on a tap.
    val drawing = st.tool != ShowState.NONE
    Box(Modifier.fillMaxSize().background(Color.Black).then(keys).pointerInput(drawing) { if (!drawing) detectTapGestures { o ->
        if (st.blank != null) st.blank = null else if (o.x < size.width / 3f) prev() else next()
    } }.pointerInput(drawing) {
        if (drawing) return@pointerInput
        var dx = 0f
        detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = { if (dx < -60f) next() else if (dx > 60f) prev() }) { _, d -> dx += d }
    }) {
        TransitionStage(d, page, step)
        InkLayer(st, page, d.wPt / d.hPt, interactive = true, Modifier.fillMaxSize())
        st.blank?.let { c -> Box(Modifier.fillMaxSize().background(c).pointerInput(Unit) { detectTapGestures { st.blank = null } }) }
        Row(Modifier.align(Alignment.TopEnd).padding(12.dp)) {
            ShowTools(st, if (st.blank == Color.White) Color.Black else Color.White)
            ExIconButton(onClick = onPresenter) { Icon(Icons.AutoMirrored.Rounded.SpeakerNotes, stringResource(R.string.presenter_view), tint = Color.White) }
            ExIconButton(onClick = onExit) { Icon(Icons.Rounded.Close, stringResource(R.string.exit_presentation), tint = Color.White) }
        }
        Text("${page + 1} / ${d.slides.size}", Modifier.align(Alignment.BottomCenter).padding(12.dp), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PresenterView(d: Deck, page: Int, step: Int, st: ShowState, next: () -> Unit, prev: () -> Unit, onExit: () -> Unit, keys: Modifier, screen: String?, onAudience: (() -> Unit)?) {
    var seconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { delay(1000); seconds++ } }
    MaterialTheme(colorScheme = darkColorScheme(), typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        Surface(Modifier.fillMaxSize().then(keys), color = Color(0xFF111111), contentColor = Color.White) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
                val wide = maxWidth > maxHeight
                val current: @Composable (Modifier) -> Unit = { m ->
                    Column(m, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val clicks = d.slides[page].clicks
                        Box {
                            BuildStage(d.slides[page], d, step, Modifier.fillMaxWidth())
                            // Ink drawn here shows on the audience's screen too.
                            InkLayer(st, page, d.wPt / d.hPt, interactive = true, Modifier.matchParentSize())
                            st.blank?.let { Box(Modifier.matchParentSize().background(it.copy(alpha = 0.85f))) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            FilledTonalIconButton(onClick = prev, enabled = page > 0 || step > 0) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.previous_slide)) }
                            Text("${page + 1} / ${d.slides.size}", style = MaterialTheme.typography.titleMedium)
                            FilledTonalIconButton(onClick = next, enabled = page < d.slides.lastIndex || step < clicks) { Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.next_slide)) }
                            if (clicks > 0) Text(stringResource(R.string.build_progress, step.coerceAtMost(clicks), clicks), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.weight(1f))
                            Text(clock(seconds), style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                }
                val side: @Composable (Modifier) -> Unit = { m ->
                    Column(m, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(screen?.let { stringResource(R.string.showing_on, it) } ?: stringResource(R.string.presenter_view), Modifier.weight(1f),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            ShowTools(st, Color.White)
                            onAudience?.let { ExIconButton(onClick = it) { Icon(Icons.Rounded.Slideshow, stringResource(R.string.audience_view)) } }
                            ExIconButton(onClick = onExit) { Icon(Icons.Rounded.Close, stringResource(R.string.end_show)) }
                        }
                        Text(stringResource(R.string.next_slide_label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (page < d.slides.lastIndex) SlideCanvas(d.slides[page + 1], d, Modifier.width(220.dp), border = false)
                        else Text(stringResource(R.string.end_of_show), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.speaker_notes), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val notes = d.slides[page].notes
                        Text(notes.ifBlank { stringResource(R.string.no_notes) }, Modifier.verticalScroll(rememberScrollState()),
                            fontSize = 20.sp, lineHeight = 28.sp, color = if (notes.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    }
                }
                if (wide) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { current(Modifier.weight(0.62f)); side(Modifier.weight(0.38f).fillMaxHeight()) }
                else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { current(Modifier.fillMaxWidth()); side(Modifier.fillMaxWidth().weight(1f)) }
            }
        }
    }
}
