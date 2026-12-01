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

enum class Dest(val label: String, val icon: ImageVector, val route: String) {
    Files("Files", Icons.Rounded.FolderOpen, "home"),
    Tools("Tools", Icons.Rounded.Handyman, "tools"),
    Scan("Scan", Icons.Rounded.DocumentScanner, "scan"),
    Settings("Settings", Icons.Rounded.Tune, "settings"),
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
            AnimatedVisibility(visible, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(),
                exit = slideOutVertically(spring(stiffness = Spring.StiffnessMedium)) { it } + fadeOut()) { PillNav(last, onNavigate, onAdd) }
        }
    } else {
        val state = rememberWideNavigationRailState(initialValue = if (win.large) WideNavigationRailValue.Expanded else WideNavigationRailValue.Collapsed)
        val scope = rememberCoroutineScope()
        Row(Modifier.fillMaxSize()) {
            AnimatedVisibility(visible, enter = expandHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(), exit = shrinkHorizontally(spring(stiffness = Spring.StiffnessMedium)) + fadeOut()) {
            WideNavigationRail(
                state = state,
                header = {
                    Column(Modifier.padding(start = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconButton(onClick = { scope.launch { if (state.targetValue == WideNavigationRailValue.Expanded) state.collapse() else state.expand() } }) {
                            Icon(if (state.targetValue == WideNavigationRailValue.Expanded) Icons.AutoMirrored.Rounded.MenuOpen else Icons.Rounded.Menu, "Toggle navigation")
                        }
                        FloatingActionButton(onClick = onAdd, containerColor = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary) { Icon(Icons.Rounded.Add, stringResource(R.string.create_or_open)) }
                    }
                },
            ) {
                Dest.entries.filter { it != Dest.Scan || scanOn }.forEach {
                    WideNavigationRailItem(railExpanded = state.targetValue == WideNavigationRailValue.Expanded,
                        icon = { Icon(it.icon, null) }, label = { Text(it.label) },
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
    val haptic = LocalHapticFeedback.current
    val labels = LocalWin.current.widthDp >= 360 // narrow phones / cover screens: icons only so the pill never overflows
    val bounce = spring<Float>(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow)
    @Composable fun Item(d: Dest) {
        val on = d == current
        val src = remember { MutableInteractionSource() }
        val pressed by src.collectIsPressedAsState()
        val scale by animateFloatAsState(if (pressed) 0.88f else 1f, bounce, label = "navScale")
        val corner by animateDpAsState(if (pressed) 14.dp else 24.dp, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow), label = "navCorner")
        val bg by animateColorAsState(if (on) cs.primaryContainer else Color.Transparent, label = "navBg")
        val fg by animateColorAsState(if (on) cs.onPrimaryContainer else cs.onSurfaceVariant, label = "navFg")
        Row(Modifier.height(48.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(corner)).background(bg)
            .semantics { role = Role.Tab; selected = on; contentDescription = d.label }
            .clickable(interactionSource = src, indication = null) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onNavigate(d) }
            .padding(horizontal = if (on && labels) 16.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(d.icon, null, Modifier.size(22.dp), tint = fg)
            AnimatedVisibility(on && labels, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                Text(d.label, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLargeEmphasized, color = fg, maxLines = 1)
            }
        }
    }
    val addSrc = remember { MutableInteractionSource() }
    val addPressed by addSrc.collectIsPressedAsState()
    val addScale by animateFloatAsState(if (addPressed) 0.88f else 1f, bounce, label = "addScale")
    val addCorner by animateDpAsState(if (addPressed) 16.dp else 26.dp, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow), label = "addCorner")
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
        Surface(shape = CircleShape, color = cs.surfaceContainerHighest, shadowElevation = 8.dp, tonalElevation = 2.dp) {
            Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                Item(Dest.Files); Item(Dest.Tools)
                Box(Modifier.padding(horizontal = 2.dp).size(52.dp).graphicsLayer { scaleX = addScale; scaleY = addScale }.clip(RoundedCornerShape(addCorner)).background(cs.primary)
                    .semantics { role = Role.Button; contentDescription = "Create or open" }
                    .clickable(interactionSource = addSrc, indication = null) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onAdd() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, tint = cs.onPrimary, modifier = Modifier.size(28.dp))
                }
                if (LocalScanEnabled.current) Item(Dest.Scan)
                Item(Dest.Settings)
            }
        }
    }
}
