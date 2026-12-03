package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.ui.input.pointer.isSecondaryPressed
import `in`.visheshraghuvanshi.voffice.core.shareUri
import androidx.compose.ui.input.pointer.pointerInput
import android.graphics.Bitmap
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
import `in`.visheshraghuvanshi.voffice.ui.theme.LocalKindColors
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import android.net.Uri

/** Colours and icon of a document family: one tonal hue per kind (blue documents, green sheets, orange slides, red PDFs, magenta images). */
data class KindStyle(val bg: Color, val fg: Color, val icon: ImageVector, val accent: Color)

@Composable
fun Kind.style(): KindStyle {
    val k = LocalKindColors.current
    return when (this) {
        Kind.PDF -> KindStyle(k.pdf.container, k.pdf.onContainer, Icons.Rounded.PictureAsPdf, k.pdf.color)
        Kind.DOC -> KindStyle(k.doc.container, k.doc.onContainer, Icons.Rounded.Description, k.doc.color)
        Kind.SLIDES -> KindStyle(k.slides.container, k.slides.onContainer, Icons.Rounded.Slideshow, k.slides.color)
        Kind.SHEET -> KindStyle(k.sheet.container, k.sheet.onContainer, Icons.Rounded.TableChart, k.sheet.color)
        Kind.IMAGE -> KindStyle(k.image.container, k.image.onContainer, Icons.Rounded.Image, k.image.color)
    }
}

/**
 * The Voffice mark drawn in Compose (same geometry as the launcher icon): a violet gradient tile holding a white page,
 * a "V" stroke and the amber spark. Used in the Files header and onboarding so the brand reads the same everywhere.
 */
@Composable
fun BrandMark(size: Dp = 40.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size).clip(RoundedCornerShape(size * 0.3f))) {
        val w = this.size.width
        drawRect(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF7563FF), Color(0xFF3B22C7)), Offset.Zero, Offset(w, w)))
        drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent), Offset(w * 0.2f, w * 0.1f), w * 0.7f))
        // Page with a folded corner, centred, 56 % of the tile.
        val u = w / 108f
        fun p(x: Float, y: Float) = Offset((x - 54f) * 1.1f * u + w / 2, (y - 54f) * 1.1f * u + w / 2)
        val page = androidx.compose.ui.graphics.Path().apply {
            moveTo(p(36f, 30f).x, p(36f, 30f).y); lineTo(p(62f, 30f).x, p(62f, 30f).y); lineTo(p(72f, 40f).x, p(72f, 40f).y)
            lineTo(p(72f, 78f).x, p(72f, 78f).y); lineTo(p(36f, 78f).x, p(36f, 78f).y); close()
        }
        drawPath(page, Color.White, style = androidx.compose.ui.graphics.drawscope.Fill)
        val fold = androidx.compose.ui.graphics.Path().apply {
            moveTo(p(62f, 30f).x, p(62f, 30f).y); lineTo(p(62f, 40f).x, p(62f, 40f).y); lineTo(p(72f, 40f).x, p(72f, 40f).y); close()
        }
        drawPath(fold, Color(0xFFCFC8FF))
        val v = androidx.compose.ui.graphics.Path().apply {
            moveTo(p(45f, 48f).x, p(45f, 48f).y); lineTo(p(54f, 67f).x, p(54f, 67f).y); lineTo(p(63f, 48f).x, p(63f, 48f).y)
        }
        drawPath(v, Color(0xFF4A33E0), style = androidx.compose.ui.graphics.drawscope.Stroke(7.5f * 1.1f * u,
            cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        drawCircle(Color(0xFFFFB054), 6f * 1.1f * u, p(70f, 31.5f))
    }
}

@Composable
fun ShapeBadge(icon: ImageVector, bg: Color, fg: Color, shape: Shape, size: Dp = 48.dp, desc: String? = null) {
    Box(Modifier.size(size).clip(shape).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = fg, modifier = Modifier.size(size * 0.5f))
    }
}

/** Tonal card: a soft container step above the background, no outline and no shadow. */
@Composable
fun HairCard(
    modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    shape: Shape = MaterialTheme.shapes.large,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.cardColors(containerColor = container)
    if (onClick != null) Card(onClick, modifier, shape = shape, colors = colors, content = content)
    else Card(modifier, shape = shape, colors = colors, content = content)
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
        ShapeBadge(icon, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
            androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape(), 96.dp)
        Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
        Box(Modifier.size(size).clip(shape).background(st.bg).padding(size * 0.08f).clip(RoundedCornerShape(size * 0.12f)).background(Color.White)) {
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


/** The editors' Save button: pops in on a spring when there is something to save and shrinks away once saved. */
@Composable
fun SaveAction(visible: Boolean, enabled: Boolean = true, onSave: () -> Unit) {
    val m = MaterialTheme.motionScheme
    androidx.compose.animation.AnimatedVisibility(visible,
        enter = androidx.compose.animation.scaleIn(m.fastSpatialSpec(), initialScale = 0.6f) + androidx.compose.animation.fadeIn(m.fastEffectsSpec()),
        exit = androidx.compose.animation.scaleOut(m.fastEffectsSpec(), targetScale = 0.8f) + androidx.compose.animation.fadeOut(m.fastEffectsSpec())) {
        ExTonalButton(onClick = onSave, enabled = enabled) {
            Icon(androidx.compose.material.icons.Icons.Rounded.Save, null); Spacer(Modifier.width(6.dp)); Text(androidx.compose.ui.res.stringResource(`in`.visheshraghuvanshi.voffice.R.string.save))
        }
    }
}
