package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.ui.input.pointer.isSecondaryPressed
import `in`.visheshraghuvanshi.voffice.core.shareUri
import androidx.compose.ui.input.pointer.pointerInput
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.visheshraghuvanshi.voffice.core.Kind
import `in`.visheshraghuvanshi.voffice.core.PdfSource
import `in`.visheshraghuvanshi.voffice.core.ImageProc
import `in`.visheshraghuvanshi.voffice.ui.theme.LocalExtras
import android.net.Uri

/** Pastel container + icon for each document family. */
data class KindStyle(val bg: Color, val fg: Color, val icon: ImageVector)

@Composable
fun Kind.style(): KindStyle {
    val c = MaterialTheme.colorScheme; val x = LocalExtras.current
    return when (this) {
        Kind.PDF -> KindStyle(c.primaryContainer, c.onPrimaryContainer, Icons.Rounded.PictureAsPdf)
        Kind.DOC -> KindStyle(c.tertiaryContainer, c.onTertiaryContainer, Icons.Rounded.Description)
        Kind.SLIDES -> KindStyle(c.secondaryContainer, c.onSecondaryContainer, Icons.Rounded.Slideshow)
        Kind.SHEET -> KindStyle(x.lime, x.onLime, Icons.Rounded.TableChart)
        Kind.IMAGE -> KindStyle(x.orange, x.onOrange, Icons.Rounded.Image)
    }
}

@Composable
fun ShapeBadge(icon: ImageVector, bg: Color, fg: Color, shape: Shape, size: Dp = 48.dp, desc: String? = null) {
    Box(Modifier.size(size).clip(shape).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = fg, modifier = Modifier.size(size * 0.5f))
    }
}

/** Inked card: cream surface + 1dp hairline, no shadow. */
@Composable
fun HairCard(
    modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainerLow,   // M3 default card surface
    shape: Shape = MaterialTheme.shapes.medium,                         // info-dense containers keep a small radius
    content: @Composable ColumnScope.() -> Unit,
) {
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)   // multi-element container => outline variant, not outline
    val colors = CardDefaults.cardColors(containerColor = container)
    if (onClick != null) Card(onClick, modifier, shape = shape, colors = colors, border = border, content = content)
    else Card(modifier, shape = shape, colors = colors, border = border, content = content)
}

/** Expressive connected button group (replaces the deprecated segmented button). */
@Composable
fun ConnectedChoice(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, label ->
            ToggleButton(
                checked = selected == i, onCheckedChange = { onSelect(i) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 6.dp),
            ) {
                // Labels shrink rather than truncate when four choices share a narrow row ("AMOLED", "As printed").
                androidx.compose.foundation.text.BasicText(label, maxLines = 1, style = LocalTextStyle.current.copy(color = LocalContentColor.current),
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = LocalTextStyle.current.fontSize))
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 8.dp))
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShapeBadge(icon, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer,
            androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape(), 96.dp)
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.invoke()
    }
}

/**
 * Thumbnail of the file's real content ([Previews]): first page, first slide, a miniature document page or the corner of a sheet,
 * cropped to a rounded square. The family badge shows while it loads and when the file cannot be read.
 */
@Composable
fun DocThumb(uri: Uri, kind: Kind, size: Dp = 56.dp) {
    val ctx = LocalContext.current
    val st = kind.style()
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 2.4f).roundToPx() }
    val bmp by produceState(Previews.cached(uri, px), uri) { if (value == null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Previews.render(ctx, uri, kind, px) } }
    val shape = RoundedCornerShape(size * 0.24f)
    val b = bmp
    if (b != null) {
        Box(Modifier.size(size).clip(shape).background(androidx.compose.ui.graphics.Color.White)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)) {
            Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        }
    } else ShapeBadge(st.icon, st.bg, st.fg, shape, size)
}

// ---- Expressive buttons: pressed buttons morph shape; the filled (primary) button uses the emphasized label.
@Composable
fun ExButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Button(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = modifier, enabled = enabled) {
        val scope = this
        ProvideTextStyle(MaterialTheme.typography.labelLargeEmphasized) { scope.content() }
    }
}
@Composable
fun ExTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    FilledTonalButton(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = modifier, enabled = enabled, content = content)
@Composable
fun ExOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    OutlinedButton(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = modifier, enabled = enabled, content = content)
@Composable
fun ExTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    TextButton(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = modifier, enabled = enabled, content = content)


/** Springy press feedback (scale down while pressed, bounce back) shared by tiles and rows; off when the user turned animations off. */
@androidx.compose.runtime.Composable
fun Modifier.bouncy(source: androidx.compose.foundation.interaction.MutableInteractionSource, pressedScale: Float = 0.94f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val reduce = LocalReducedMotion.current
    val s by androidx.compose.animation.core.animateFloatAsState(
        if (pressed && !reduce) pressedScale else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "press")
    return this.graphicsLayer { scaleX = s; scaleY = s }
}


/** Slider wrapper. The value-based overload is deprecated in favour of a SliderState API whose signature differs between Material 3 releases, so the deprecation is suppressed here in one place. */
@Suppress("DEPRECATION")
@androidx.compose.runtime.Composable
fun ExSlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier, valueRange: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0) {
    androidx.compose.material3.Slider(value = value, onValueChange = onValueChange, modifier = modifier, valueRange = valueRange, steps = steps)
}

/** Runs [action] on a secondary (right) mouse or touchpad click, leaving other pointer input alone. */
fun Modifier.onSecondaryClick(action: () -> Unit) = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            if (ev.type == androidx.compose.ui.input.pointer.PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                ev.changes.forEach { it.consume() }
                action()
            }
        }
    }
}

/**
 * Opens [uri] in a window of its own (its own task: on a Googlebook, tablet or Chromebook a separate resizable window next to this
 * one; on a phone a separate entry in Recents).
 */
fun android.content.Context.openInNewWindow(uri: android.net.Uri) {
    startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, shareUri(uri), this, `in`.visheshraghuvanshi.voffice.MainActivity::class.java).addFlags(
        android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK or android.content.Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
            android.content.Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
}
