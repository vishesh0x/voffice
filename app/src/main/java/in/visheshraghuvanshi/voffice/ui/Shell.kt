package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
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
import `in`.visheshraghuvanshi.voffice.R

/** False on desktop-class devices unless scanning was turned on in Settings: every scan entry point checks it. */
val LocalScanEnabled = androidx.compose.runtime.compositionLocalOf { true }

/** Space screens keep free at the end of scrolling content (the compact bar is docked, so only breathing room is needed). */
val PillClearance = 16.dp

enum class Dest(@androidx.annotation.StringRes val label: Int, val icon: ImageVector, val route: String) {
    Files(R.string.files, Icons.Rounded.FolderOpen, "home"),
    Tools(R.string.tools, Icons.Rounded.Handyman, "tools"),
    Scan(R.string.scans, Icons.Rounded.DocumentScanner, "scans"),
    Settings(R.string.settings, Icons.Rounded.Tune, "settings"),
}

/**
 * Adaptive navigation. Compact windows get a docked bar (hairline on top, labelled tabs, a vermilion create key in the middle);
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
        // The bar takes the navigation-bar inset itself, so the screen above it does not pad for it again.
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().then(if (visible) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)) { content() }
            AnimatedVisibility(visible,
                enter = expandVertically(Motion.enter(), expandFrom = Alignment.Top) + fadeIn(Motion.enter()),
                exit = shrinkVertically(Motion.exit(), shrinkTowards = Alignment.Top) + fadeOut(Motion.exit())) { PillNav(last, onNavigate, onAdd) }
        }
    } else {
        val state = rememberWideNavigationRailState(initialValue = if (win.large) WideNavigationRailValue.Expanded else WideNavigationRailValue.Collapsed)
        val scope = rememberCoroutineScope()
        Row(Modifier.fillMaxSize()) {
            // The rail's width change re-lays out the page beside it every frame, so it uses short fixed tweens (no spring tail).
            AnimatedVisibility(visible, enter = expandHorizontally(Motion.enter()) + fadeIn(Motion.enter()), exit = shrinkHorizontally(Motion.exit()) + fadeOut(Motion.exit())) {
            WideNavigationRail(
                state = state,
                header = {
                    Column(Modifier.padding(start = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ExIconButton(onClick = { scope.launch { if (state.targetValue == WideNavigationRailValue.Expanded) state.collapse() else state.expand() } }) {
                            Icon(if (state.targetValue == WideNavigationRailValue.Expanded) Icons.AutoMirrored.Rounded.MenuOpen else Icons.Rounded.Menu,
                                stringResource(if (state.targetValue == WideNavigationRailValue.Expanded) R.string.collapse_navigation else R.string.expand_navigation))
                        }
                        FloatingActionButton(onClick = onAdd, shape = `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.fab, containerColor = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary) { Icon(Icons.Rounded.Add, stringResource(R.string.create_or_open)) }
                    }
                },
            ) {
                Dest.entries.filter { it != Dest.Scan || scanOn }.forEach {
                    // Material's indicator is always a pill; the theme's box is drawn behind the selected item instead.
                    val on = it == last
                    WideNavigationRailItem(railExpanded = state.targetValue == WideNavigationRailValue.Expanded,
                        icon = { Icon(it.icon, null) }, label = { Text(stringResource(it.label)) },
                        selected = on, onClick = { onNavigate(it) },
                        colors = WideNavigationRailItemDefaults.colors().copy(selectedIndicatorColor = Color.Transparent),
                        modifier = Modifier.padding(horizontal = 8.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.button)
                            .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent))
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
    @Composable fun RowScope.Item(d: Dest) {
        val on = d == current
        val label = stringResource(d.label)
        val src = remember { MutableInteractionSource() }
        val pressed by src.collectIsPressedAsState()
        val scale by animateFloatAsState(if (pressed && !reduce) 0.94f else 1f, tween(120), label = "navScale")
        val fg by animateColorAsState(if (on) cs.onSurface else cs.onSurfaceVariant, tween(160), label = "navFg")
        val bar by animateDpAsState(if (on) 20.dp else 0.dp, tween(if (reduce) 0 else 200, easing = Motion.emphasized), label = "navBar")
        Column(Modifier.weight(1f).fillMaxHeight()
            // selectable() gives Tab semantics with the selected state; the ripple doubles as the keyboard / D-pad focus indicator.
            .selectable(selected = on, interactionSource = src, indication = ripple(bounded = false, radius = 36.dp), role = Role.Tab) {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); onNavigate(d)
            }
            .semantics { contentDescription = label }
            .graphicsLayer { scaleX = scale; scaleY = scale }, horizontalAlignment = Alignment.CenterHorizontally) {
            // The current tab is marked like a ruled line: a short ink bar on the bar's top edge.
            Box(Modifier.width(bar).height(2.dp).clip(RoundedCornerShape(1.dp)).background(cs.onSurface))
            Spacer(Modifier.height(9.dp))
            Icon(d.icon, null, Modifier.size(24.dp), tint = fg)
            Text(label, Modifier.padding(top = 3.dp), style = if (on) MaterialTheme.typography.labelSmallEmphasized else MaterialTheme.typography.labelSmall,
                color = fg, maxLines = 1)
        }
    }
    val addSrc = remember { MutableInteractionSource() }
    val addPressed by addSrc.collectIsPressedAsState()
    val addScale by animateFloatAsState(if (addPressed && !reduce) 0.94f else 1f, tween(120), label = "addScale")
    val addLabel = stringResource(R.string.create_or_open)
    Surface(color = cs.background) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(color = cs.outlineVariant)
            Row(Modifier.fillMaxWidth().height(64.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                Item(Dest.Files); Item(Dest.Tools)
                // The single hero action of the shell: the vermilion key.
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(48.dp).graphicsLayer { scaleX = addScale; scaleY = addScale }.clip(RoundedCornerShape(14.dp)).background(cs.tertiary)
                        .clickable(interactionSource = addSrc, indication = ripple(color = cs.onTertiary), role = Role.Button, onClickLabel = addLabel) {
                            haptic.performHapticFeedback(HapticFeedbackType.Confirm); onAdd()
                        }
                        .semantics { contentDescription = addLabel }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Add, null, tint = cs.onTertiary, modifier = Modifier.size(26.dp))
                    }
                }
                if (LocalScanEnabled.current) Item(Dest.Scan)
                Item(Dest.Settings)
            }
        }
    }
}
