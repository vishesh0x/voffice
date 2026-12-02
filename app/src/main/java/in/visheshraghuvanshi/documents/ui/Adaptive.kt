package `in`.visheshraghuvanshi.documents.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

enum class WSize { Compact, Medium, Expanded }

/** Window size class + fold posture, recomputed on every resize / fold / free-form window change. */
@Immutable
data class WinInfo(val size: WSize, val widthDp: Int, val heightDp: Int, val tabletop: Boolean, val book: Boolean) {
    val compact get() = size == WSize.Compact
    val expanded get() = widthDp >= 840
    /** M3 breakpoints: compact <600, medium 600–839, expanded 840–1199, large 1200–1599, extra-large 1600+. */
    val large get() = widthDp >= 1200
    /** Landscape phones: too short for a large collapsing app bar. */
    val shortH get() = heightDp < 480
}

val LocalWin = staticCompositionLocalOf { WinInfo(WSize.Compact, 360, 800, false, false) }

fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

@Composable
fun rememberWinInfo(): WinInfo {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val size = LocalWindowInfo.current.containerSize
    val wDp = with(density) { size.width.toDp().value }.toInt()
    val hDp = with(density) { size.height.toDp().value }.toInt()
    val activity = ctx.findActivity()
    val fold by produceState<FoldingFeature?>(null, activity) {
        if (activity == null) return@produceState
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
            value = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
        }
    }
    val half = fold?.state == FoldingFeature.State.HALF_OPENED
    return WinInfo(
        size = when { wDp >= 840 -> WSize.Expanded; wDp >= 600 -> WSize.Medium; else -> WSize.Compact },
        widthDp = wDp, heightDp = hDp,
        tabletop = half && fold?.orientation == FoldingFeature.Orientation.HORIZONTAL,
        book = half && fold?.orientation == FoldingFeature.Orientation.VERTICAL,
    )
}

/** True when the user has turned animations off; provided once at the root (see AppNav) for decorative motion such as press bounce. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** True when the user has animations turned off (system animator scale = 0). */
@Composable
fun rememberReducedMotion(): Boolean {
    val ctx = LocalContext.current
    return remember { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}
