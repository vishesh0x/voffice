package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import `in`.visheshraghuvanshi.voffice.prefs
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.isCtrlPressed as ctrlHeld
import androidx.compose.ui.input.pointer.isMetaPressed as metaHeld
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import `in`.visheshraghuvanshi.voffice.R
import kotlin.math.abs
import kotlin.math.roundToInt

/** How far a document, sheet or slide is zoomed: 1 = the normal view, kept between [min] and [max]; close to 100 % snaps to it. */
class ViewZoom(val min: Float = 0.5f, val max: Float = 3f) {
    var value by mutableFloatStateOf(1f)
    fun by(f: Float) { set(value * f) }
    fun set(v: Float) { value = v.coerceIn(min, max).let { if (abs(it - 1f) < 0.03f) 1f else it } }
    fun reset() { value = 1f }
    val percent get() = (value * 100).roundToInt()
}

/**
 * Two-finger pinch and Ctrl + mouse wheel change [z]. One-finger drags, taps and plain scrolling are left alone, so lists still
 * scroll and text fields still take taps.
 */
fun Modifier.zoomGestures(z: ViewZoom): Modifier = pointerInput(z) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            if (ev.changes.count { it.pressed } >= 2) {
                val f = ev.calculateZoom()
                if (f != 1f) z.set(z.value * f)
                ev.changes.forEach { it.consume() }
            }
        } while (ev.changes.any { it.pressed })
    }
}.pointerInput(z) {
    awaitPointerEventScope {
        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            if (ev.type == PointerEventType.Scroll && (ev.keyboardModifiers.ctrlHeld || ev.keyboardModifiers.metaHeld)) {
                val dy = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                if (dy != 0f) z.by(if (dy < 0) 1.1f else 1f / 1.1f)
                ev.changes.forEach { it.consume() }
            }
        }
    }
}

/** Ctrl + = / + zooms in, Ctrl + - zooms out, Ctrl + 0 goes back to 100 %. True when the key was used. */
fun zoomKey(e: KeyEvent, z: ViewZoom): Boolean {
    if (e.type != KeyEventType.KeyDown || !(e.isCtrlPressed || e.isMetaPressed)) return false
    return when (e.key) {
        Key.Equals, Key.Plus, Key.NumPadAdd -> { z.by(1.25f); true }
        Key.Minus, Key.NumPadSubtract -> { z.by(0.8f); true }
        Key.Zero, Key.NumPad0 -> { z.reset(); true }
        else -> false
    }
}

/** The same keys for the pan-and-zoom viewers (pictures, slides): 1× to 5×. */
fun zoomKey(e: KeyEvent, z: ZoomState): Boolean {
    if (e.type != KeyEventType.KeyDown || !(e.isCtrlPressed || e.isMetaPressed)) return false
    val next = when (e.key) {
        Key.Equals, Key.Plus, Key.NumPadAdd -> z.scale * 1.25f
        Key.Minus, Key.NumPadSubtract -> z.scale * 0.8f
        Key.Zero, Key.NumPad0 -> 1f
        else -> return false
    }.coerceIn(1f, 5f)
    z.scale = if (next <= 1.02f) 1f else next
    if (z.scale == 1f) z.offsetX = 0f
    return true
}

/** While zoomed: a small bar with zoom out, the percentage (tap for 100 %) and zoom in. */
@Composable
fun ZoomBar(z: ViewZoom, modifier: Modifier = Modifier) {
    AnimatedVisibility(z.value != 1f, modifier, enter = androidx.compose.animation.fadeIn(Motion.enter()) + androidx.compose.animation.scaleIn(Motion.enter(), initialScale = 0.9f),
        exit = androidx.compose.animation.fadeOut(Motion.exit())) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 3.dp) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                ExIconButton(onClick = { z.by(0.8f) }, enabled = z.value > z.min) { Icon(Icons.Rounded.Remove, stringResource(R.string.zoom_out), Modifier.size(20.dp)) }
                ExTextButton(onClick = { z.reset() }) { Text(stringResource(R.string.zoom_percent, z.percent), color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.labelLarge) }
                ExIconButton(onClick = { z.by(1.25f) }, enabled = z.value < z.max) { Icon(Icons.Rounded.Add, stringResource(R.string.zoom_in), Modifier.size(20.dp)) }
            }
        }
    }
}

/** While a document is on screen, keeps the screen from turning off if "Keep screen on" is set (the default). */
@Composable
fun KeepScreenOn() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val awake by ctx.prefs.settings.collectAsState(`in`.visheshraghuvanshi.voffice.core.Settings())
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(awake.keepAwake) { view.keepScreenOn = awake.keepAwake; onDispose { view.keepScreenOn = false } }
}
