package `in`.visheshraghuvanshi.documents.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuOpen
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.documents.R

/** False on desktop-class devices unless scanning was turned on in Settings: every scan entry point checks it. */
val LocalScanEnabled = androidx.compose.runtime.compositionLocalOf { true }

/** Space screens keep free at the end of scrolling content on compact windows so the floating pill never hides the last item. */
val PillClearance = 104.dp

enum class Dest(@androidx.annotation.StringRes val label: Int, val icon: ImageVector, val route: String) {
    Files(R.string.files, Icons.Rounded.FolderOpen, "home"),
    Tools(R.string.tools, Icons.Rounded.Handyman, "tools"),
    Scan(R.string.scan, Icons.Rounded.DocumentScanner, "scan"),
    Settings(R.string.settings, Icons.Rounded.Tune, "settings"),
}

/**
 * Adaptive navigation. Compact windows get a floating dark "pill" with a centre create button;
 * medium and larger windows get a collapsible [WideNavigationRail] with the create button as its FAB.
 */
@Composable
fun NavShell(current: Dest?, onNavigate: (Dest) -> Unit, onAdd: () -> Unit, content: @Composable () -> Unit) {
    val win = LocalWin.current
    val scanOn = LocalScanEnabled.current
    // One shell for the whole app: it stays put while screens move, and slides away on full-screen destinations.
    var last by remember { mutableStateOf(Dest.Files) }
    if (current != null) last = current
    val visible = current != null
    if (win.compact) {
        // The pill floats over the content (no bottom-bar slot), so nothing is drawn behind it. Screens leave PillClearance at the end of their lists.
        Box(Modifier.fillMaxSize()) {
            content()
            val motion = MaterialTheme.motionScheme
            AnimatedVisibility(visible, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(motion.defaultSpatialSpec()) { it } + fadeIn(motion.defaultEffectsSpec()),
                exit = slideOutVertically(motion.fastSpatialSpec()) { it } + fadeOut(motion.fastEffectsSpec())) { PillNav(last, onNavigate, onAdd) }
        }
    } else {
        val state = rememberWideNavigationRailState(initialValue = if (win.large) WideNavigationRailValue.Expanded else WideNavigationRailValue.Collapsed)
        val scope = rememberCoroutineScope()
        Row(Modifier.fillMaxSize()) {
            val motion = MaterialTheme.motionScheme
            AnimatedVisibility(visible, enter = expandHorizontally(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()), exit = shrinkHorizontally(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec())) {
            WideNavigationRail(
                state = state,
                header = {
                    Column(Modifier.padding(start = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconButton(onClick = { scope.launch { if (state.targetValue == WideNavigationRailValue.Expanded) state.collapse() else state.expand() } }) {
                            Icon(if (state.targetValue == WideNavigationRailValue.Expanded) Icons.AutoMirrored.Rounded.MenuOpen else Icons.Rounded.Menu,
                                stringResource(if (state.targetValue == WideNavigationRailValue.Expanded) R.string.collapse_navigation else R.string.expand_navigation))
                        }
                        FloatingActionButton(onClick = onAdd, containerColor = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary) { Icon(Icons.Rounded.Add, stringResource(R.string.create_or_open)) }
                    }
                },
            ) {
                Dest.entries.filter { it != Dest.Scan || scanOn }.forEach {
                    WideNavigationRailItem(railExpanded = state.targetValue == WideNavigationRailValue.Expanded,
                        icon = { Icon(it.icon, null) }, label = { Text(stringResource(it.label)) },
                        selected = it == last, onClick = { onNavigate(it) })
                }
            }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        }
    }
}

@Composable
private fun PillNav(current: Dest, onNavigate: (Dest) -> Unit, onAdd: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val reduce = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val labels = LocalWin.current.widthDp >= 360 // narrow phones / cover screens: icons only so the pill never overflows
    // Press feedback: the expressive (bouncy) spatial spring; with animations off the press just shows the ripple.
    val press = motion.fastSpatialSpec<Float>()
    val pressDp = motion.fastSpatialSpec<androidx.compose.ui.unit.Dp>()
    @Composable fun Item(d: Dest) {
        val on = d == current
        val label = stringResource(d.label)
        val src = remember { MutableInteractionSource() }
        val pressed by src.collectIsPressedAsState()
        val scale by animateFloatAsState(if (pressed && !reduce) 0.9f else 1f, press, label = "navScale")
        val corner by animateDpAsState(if (pressed && !reduce) 14.dp else 24.dp, pressDp, label = "navCorner")
        val bg by animateColorAsState(if (on) cs.primaryContainer else Color.Transparent, motion.defaultEffectsSpec(), label = "navBg")
        val fg by animateColorAsState(if (on) cs.onPrimaryContainer else cs.onSurfaceVariant, motion.defaultEffectsSpec(), label = "navFg")
        Row(Modifier.height(48.dp).widthIn(min = 48.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(corner)).background(bg)
            // selectable() gives Tab semantics with the selected state; the ripple doubles as the keyboard / D-pad focus indicator.
            .selectable(selected = on, interactionSource = src, indication = ripple(), role = Role.Tab) {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); onNavigate(d)
            }
            .semantics { contentDescription = label }
            .padding(horizontal = if (on && labels) 16.dp else 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            Icon(d.icon, null, Modifier.size(24.dp), tint = fg)
            AnimatedVisibility(on && labels, enter = fadeIn(motion.defaultEffectsSpec()) + expandHorizontally(motion.defaultSpatialSpec()),
                exit = fadeOut(motion.fastEffectsSpec()) + shrinkHorizontally(motion.fastSpatialSpec())) {
                Text(label, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLargeEmphasized, color = fg, maxLines = 1)
            }
        }
    }
    val addSrc = remember { MutableInteractionSource() }
    val addPressed by addSrc.collectIsPressedAsState()
    val addScale by animateFloatAsState(if (addPressed && !reduce) 0.9f else 1f, press, label = "addScale")
    val addCorner by animateDpAsState(if (addPressed && !reduce) 16.dp else 26.dp, pressDp, label = "addCorner")
    val addLabel = stringResource(R.string.create_or_open)
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
        Surface(shape = CircleShape, color = cs.surfaceContainerHighest, shadowElevation = 8.dp, tonalElevation = 2.dp) {
            Row(Modifier.padding(6.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                Item(Dest.Files); Item(Dest.Tools)
                // The single hero action of the shell: primary colour, larger target, shape morph on press.
                Box(Modifier.padding(horizontal = 2.dp).size(56.dp).graphicsLayer { scaleX = addScale; scaleY = addScale }.clip(RoundedCornerShape(addCorner)).background(cs.primary)
                    .clickable(interactionSource = addSrc, indication = ripple(color = cs.onPrimary), role = Role.Button, onClickLabel = addLabel) {
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm); onAdd()
                    }
                    .semantics { contentDescription = addLabel }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, tint = cs.onPrimary, modifier = Modifier.size(28.dp))
                }
                if (LocalScanEnabled.current) Item(Dest.Scan)
                Item(Dest.Settings)
            }
        }
    }
}
