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
private fun Audience(d: Deck, page: Int) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { TransitionStage(d, page.coerceIn(0, d.slides.lastIndex)) }
}

/**
 * The slide on show, entering with the transition saved for it in the file (fade, push, wipe, cover or zoom; none cuts). Going
 * back plays the transition in reverse direction. Skipped when animations are turned off.
 */
@Composable
fun TransitionStage(d: Deck, page: Int) {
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
            SlideCanvas(d.slides[i.coerceIn(0, d.slides.lastIndex)], d, Modifier.fillMaxWidth().heightIn(max = 4000.dp), border = false)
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
    var presenter by remember { mutableStateOf(false) }
    val external = rememberPresentationDisplay()
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val saved = LocalSavedStateRegistryOwner.current
    val currentPage by rememberUpdatedState(page)
    LaunchedEffect(page) { onPage(page) }
    fun go(to: Int) { page = to.coerceIn(0, d.slides.lastIndex) }

    // Slides on the second display for as long as it is connected.
    DisposableEffect(external, d) {
        val win = external?.let { disp ->
            val v = ComposeView(ctx).apply {
                setViewTreeLifecycleOwner(lifecycle); setViewTreeSavedStateRegistryOwner(saved)
                setContent { MaterialTheme { Audience(d, currentPage) } }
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
            if (e.type != KeyEventType.KeyDown) false else when (e.key) {
                Key.DirectionRight, Key.DirectionDown, Key.PageDown, Key.Spacebar, Key.Enter -> { go(page + 1); true }
                Key.DirectionLeft, Key.DirectionUp, Key.PageUp, Key.Backspace -> { go(page - 1); true }
                Key.MoveHome -> { go(0); true }
                Key.MoveEnd -> { go(d.slides.lastIndex); true }
                Key.N -> { presenter = !presenter; true }
                Key.Escape -> { onExit(); true }
                else -> false
            }
        }
        if (external != null || presenter) PresenterView(d, page, ::go, onExit, keys, external?.name, onAudience = if (external == null) ({ presenter = false }) else null)
        else AudienceOnDevice(d, page, ::go, onExit, { presenter = true }, keys)
    }
}

@Composable
private fun AudienceOnDevice(d: Deck, page: Int, go: (Int) -> Unit, onExit: () -> Unit, onPresenter: () -> Unit, keys: Modifier) {
    val current by rememberUpdatedState(page)
    // Tap the right two thirds (or swipe left) for the next slide, the left third (or swipe right) for the previous one.
    Box(Modifier.fillMaxSize().background(Color.Black).then(keys).pointerInput(Unit) { detectTapGestures { o ->
        if (o.x < size.width / 3f) go(current - 1) else go(current + 1)
    } }.pointerInput(Unit) {
        var dx = 0f
        detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = { if (dx < -60f) go(current + 1) else if (dx > 60f) go(current - 1) }) { _, d -> dx += d }
    }) {
        TransitionStage(d, page)
        Row(Modifier.align(Alignment.TopEnd).padding(12.dp)) {
            IconButton(onClick = onPresenter) { Icon(Icons.AutoMirrored.Rounded.SpeakerNotes, stringResource(R.string.presenter_view), tint = Color.White) }
            IconButton(onClick = onExit) { Icon(Icons.Rounded.Close, stringResource(R.string.exit_presentation), tint = Color.White) }
        }
        Text("${page + 1} / ${d.slides.size}", Modifier.align(Alignment.BottomCenter).padding(12.dp), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PresenterView(d: Deck, page: Int, go: (Int) -> Unit, onExit: () -> Unit, keys: Modifier, screen: String?, onAudience: (() -> Unit)?) {
    var seconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { delay(1000); seconds++ } }
    MaterialTheme(colorScheme = darkColorScheme(), typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        Surface(Modifier.fillMaxSize().then(keys), color = Color(0xFF111111), contentColor = Color.White) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
                val wide = maxWidth > maxHeight
                val current: @Composable (Modifier) -> Unit = { m ->
                    Column(m, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SlideCanvas(d.slides[page], d, Modifier.fillMaxWidth(), border = false)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            FilledTonalIconButton(onClick = { go(page - 1) }, enabled = page > 0) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.previous_slide)) }
                            Text("${page + 1} / ${d.slides.size}", style = MaterialTheme.typography.titleMedium)
                            FilledTonalIconButton(onClick = { go(page + 1) }, enabled = page < d.slides.lastIndex) { Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.next_slide)) }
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
                            onAudience?.let { IconButton(onClick = it) { Icon(Icons.Rounded.Slideshow, stringResource(R.string.audience_view)) } }
                            IconButton(onClick = onExit) { Icon(Icons.Rounded.Close, stringResource(R.string.end_show)) }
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
