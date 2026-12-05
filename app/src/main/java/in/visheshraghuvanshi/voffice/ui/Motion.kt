package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/*
 * Motion shared by the screens:
 *  - a container transform: a file card grows into the document it opens and shrinks back on Back (Material's
 *    "container transform" for a card that leads to its details), and
 *  - a staggered entrance for the first items of a list or grid.
 * Both are skipped when the user has turned animations off (LocalReducedMotion).
 */

/**
 * Durations and easing curves (Material's emphasized set). Short tweens settle at a known time, unlike springs whose long tail
 * reads as sluggish on full-screen moves; everything here finishes within 300 ms.
 */
object Motion {
    val emphasized = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val decelerate = androidx.compose.animation.core.CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val accelerate = androidx.compose.animation.core.CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    const val ENTER = 240; const val EXIT = 140; const val TRANSFORM = 300
    fun <T> enter(delay: Int = 0) = tween<T>(ENTER, delay, decelerate)
    fun <T> exit() = tween<T>(EXIT, 0, accelerate)
}

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** The navigation destination's animation scope (set by [NavScope]), which shared elements animate in. */
val LocalNavScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Makes this destination's animation scope available to the cards and documents inside it. */
@Composable
fun AnimatedVisibilityScope.NavScope(content: @Composable () -> Unit) = CompositionLocalProvider(LocalNavScope provides this, content = content)

/**
 * The card a document was opened from: the same file can show as a "Jump back in" tile and as a row of the list at once, and the
 * document must grow out of the one that was tapped (and shrink back into it), not out of whichever shares its uri.
 */
object DocOrigin {
    var key by androidx.compose.runtime.mutableStateOf("")
        private set
    /** Called by a card when it is tapped: [from] names the kind of card ("row", "hero", "scan"). */
    fun from(from: String, uri: String) { key = "$from|$uri" }
    /** Opening from somewhere that has no card to grow from. */
    fun clear() { key = "" }
    /** Whether [uri] is opening from (or closing into) a card on screen. */
    fun has(uri: String?) = uri != null && uri.isNotEmpty() && key.endsWith("|$uri")
}

/** A document screen that the card it was opened from transforms into (see [DocOrigin]). */
@Composable
fun AnimatedVisibilityScope.DocFrame(key: String, content: @Composable () -> Unit) = NavScope {
    val origin = remember(key) { DocOrigin.key.takeIf { DocOrigin.has(key) } ?: "" }
    Box(Modifier.fillMaxSize().docBounds(origin, card = false)) { content() }
}

/** A card that opens the document [uri]; [from] tells this kind of card apart from others showing the same file. */
fun Modifier.docCard(from: String, uri: String): Modifier = docBounds("$from|$uri", card = true)

/**
 * Marks a file card (or the document it opens) as one container across the navigation: the bounds animate between the two
 * with the expressive spatial spring, and the contents cross-fade.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.docBounds(key: String, card: Boolean): Modifier = composed {
    val shared = LocalSharedScope.current; val nav = LocalNavScope.current
    if (shared == null || nav == null || LocalReducedMotion.current || key.isEmpty()) return@composed this
    val spatial = tween<androidx.compose.ui.geometry.Rect>(Motion.TRANSFORM, 0, Motion.emphasized)
    val shape = MaterialTheme.shapes.extraLarge
    with(shared) {
        this@composed.sharedBounds(
            rememberSharedContentState("doc:$key"), nav,
            // Opening: the card's content leaves in the first 60 ms while the document fades in from 30 ms. Closing: the document stays
            // while it shrinks and the card's content comes back only in the last stretch, once the bounds are near its own size
            // (shown earlier, it would be drawn scaled up to the page: giant text).
            enter = androidx.compose.animation.fadeIn(if (card) tween(100, 190, androidx.compose.animation.core.LinearEasing) else tween(150, 30, androidx.compose.animation.core.LinearEasing)),
            exit = androidx.compose.animation.fadeOut(if (card) tween(45, 0, androidx.compose.animation.core.LinearEasing) else tween(110, 170, androidx.compose.animation.core.LinearEasing)),
            boundsTransform = { _, _ -> spatial },
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(androidx.compose.ui.layout.ContentScale.Crop, androidx.compose.ui.Alignment.TopCenter),
            clipInOverlayDuringTransition = OverlayClip(shape),
        )
    }
}

private object Entrance { var until = 0L }

/**
 * Entrance for item [index] of a list or grid: it rises a little and fades in, each item slightly after the one before.
 * Only the first screenful animates (items further down appear as they scroll in, without replaying an entrance).
 */
fun Modifier.staggeredEntrance(index: Int): Modifier = composed {
    // Once per launch: coming back from a document must not replay the list's entrance (the card it closes into would flicker).
    val now = android.os.SystemClock.uptimeMillis()
    if (Entrance.until == 0L) Entrance.until = now + 900
    if (LocalReducedMotion.current || index >= 8 || now > Entrance.until) return@composed this
    val p = remember { Animatable(0f) }
    val rise = with(LocalDensity.current) { 12.dp.toPx() }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(durationMillis = 260, delayMillis = 25 * index, easing = Motion.decelerate)) }
    graphicsLayer { alpha = p.value; translationY = (1f - p.value) * rise }
}
