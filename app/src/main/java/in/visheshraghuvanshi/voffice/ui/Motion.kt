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

/** A document screen that a file card with the same [key] transforms into. */
@Composable
fun AnimatedVisibilityScope.DocFrame(key: String, content: @Composable () -> Unit) = NavScope {
    Box(Modifier.fillMaxSize().docBounds(key)) { content() }
}

/**
 * Marks a file card (or the document it opens) as one container across the navigation: the bounds animate between the two
 * with the expressive spatial spring, and the contents cross-fade.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.docBounds(key: String): Modifier = composed {
    val shared = LocalSharedScope.current; val nav = LocalNavScope.current
    if (shared == null || nav == null || LocalReducedMotion.current || key.isEmpty()) return@composed this
    val spatial = tween<androidx.compose.ui.geometry.Rect>(Motion.TRANSFORM, 0, Motion.emphasized)
    val shape = MaterialTheme.shapes.extraLarge
    with(shared) {
        this@composed.sharedBounds(
            rememberSharedContentState("doc:$key"), nav,
            // Fade through: the card's own content leaves in the first 60 ms while the document fades in from 30 ms.
            enter = androidx.compose.animation.fadeIn(tween(durationMillis = 150, delayMillis = 30, easing = androidx.compose.animation.core.LinearEasing)),
            exit = androidx.compose.animation.fadeOut(tween(durationMillis = 60, easing = androidx.compose.animation.core.LinearEasing)),
            boundsTransform = { _, _ -> spatial },
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(androidx.compose.ui.layout.ContentScale.Crop, androidx.compose.ui.Alignment.TopCenter),
            clipInOverlayDuringTransition = OverlayClip(shape),
        )
    }
}

/**
 * Entrance for item [index] of a list or grid: it rises a little and fades in, each item slightly after the one before.
 * Only the first screenful animates (items further down appear as they scroll in, without replaying an entrance).
 */
fun Modifier.staggeredEntrance(index: Int): Modifier = composed {
    if (LocalReducedMotion.current || index >= 8) return@composed this
    val p = remember { Animatable(0f) }
    val rise = with(LocalDensity.current) { 12.dp.toPx() }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(durationMillis = 260, delayMillis = 25 * index, easing = Motion.decelerate)) }
    graphicsLayer { alpha = p.value; translationY = (1f - p.value) * rise }
}
