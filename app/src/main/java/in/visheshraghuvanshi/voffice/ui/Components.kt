package `in`.visheshraghuvanshi.voffice.ui

import `in`.visheshraghuvanshi.voffice.R
import androidx.compose.ui.input.pointer.isSecondaryPressed
import `in`.visheshraghuvanshi.voffice.core.shareUri
import androidx.compose.ui.input.pointer.pointerInput
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.visheshraghuvanshi.voffice.core.Kind
import `in`.visheshraghuvanshi.voffice.core.PdfSource
import `in`.visheshraghuvanshi.voffice.core.ImageProc
import `in`.visheshraghuvanshi.voffice.ui.theme.LocalKindColors
import `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls
import androidx.compose.foundation.selection.toggleable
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

/** The Voffice mark: the launcher icon's own layers in a rounded tile, so the brand reads the same everywhere. */
@Composable
fun BrandMark(size: Dp = 40.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.3f))) {
        // The adaptive layers are 108 dp with the art in the middle 72: draw them 1.5x the tile so the tile shows that part.
        val m = Modifier.requiredSize(size * 1.5f).align(Alignment.Center)
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_background), null, m)
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_foreground), null, m)
    }
}

@Composable
fun ShapeBadge(icon: ImageVector, bg: Color, fg: Color, shape: Shape, size: Dp = 48.dp, desc: String? = null) {
    Box(Modifier.size(size).clip(shape).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = fg, modifier = Modifier.size(size * 0.5f))
    }
}

/** A small square of paper holding an icon in one ink colour: the quiet replacement for coloured blob badges. */
@Composable
fun IconTile(icon: ImageVector, tint: Color, size: Dp = 40.dp, desc: String? = null) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(size).clip(MaterialTheme.shapes.small).background(cs.surfaceContainer), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

/** Card: a sheet of white (a step above the paper background) edged with a hairline; no shadow, no tint. */
@Composable
fun HairCard(
    modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    shape: Shape = MaterialTheme.shapes.large,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.cardColors(containerColor = container)
    val edge = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    if (onClick != null) Card(onClick, modifier, shape = shape, colors = colors, border = edge, content = content)
    else Card(modifier, shape = shape, colors = colors, border = edge, content = content)
}

/** Expressive connected button group (replaces the deprecated segmented button). */
@Composable
fun ConnectedChoice(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, label ->
            ToggleButton(
                checked = selected == i, onCheckedChange = { onSelect(i) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = connectedShapes(i, options.size),
                contentPadding = PaddingValues(horizontal = 6.dp),
            ) {
                // Labels shrink rather than truncate when four choices share a narrow row ("AMOLED", "As printed").
                androidx.compose.foundation.text.BasicText(label, maxLines = 1, style = LocalTextStyle.current.copy(color = LocalContentColor.current),
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = LocalTextStyle.current.fontSize))
            }
        }
    }
}

/** Joined boxes: the outer corners of the first and last choice follow the theme's [ControlShapes.segment], the joins its inner corner. */
@Composable
fun connectedShapes(i: Int, n: Int): ToggleButtonShapes {
    val c = LocalControls.current; val o = c.segment; val inner = c.segmentInner
    val sh = when {
        n == 1 -> RoundedCornerShape(o)
        i == 0 -> RoundedCornerShape(topStart = o, bottomStart = o, topEnd = inner, bottomEnd = inner)
        i == n - 1 -> RoundedCornerShape(topStart = inner, bottomStart = inner, topEnd = o, bottomEnd = o)
        else -> RoundedCornerShape(inner)
    }
    return ToggleButtonShapes(shape = sh, pressedShape = sh, checkedShape = sh)
}

/** Section label: small, spaced capitals in the muted ink, like a running head. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 8.dp).semantics { heading() })
}

/** Nothing to show: a quiet outlined tile with the icon, a serif headline, one line of help and at most one action. */
@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(72.dp).clip(MaterialTheme.shapes.large).border(1.dp, cs.outlineVariant, MaterialTheme.shapes.large).background(cs.surfaceContainerLowest),
            contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(30.dp), tint = cs.onSurfaceVariant) }
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp))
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
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(size * 0.14f)
    val b = bmp
    // A small sheet of paper: the real first page on white, a hairline edge, and a spine in the file type's ink.
    Box(Modifier.size(size).clip(shape).background(Color.White).border(1.dp, cs.outlineVariant, shape)) {
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        else Icon(st.icon, null, Modifier.align(Alignment.Center).size(size * 0.42f), tint = st.accent)
        Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width((size * 0.07f).coerceAtLeast(3.dp)).background(st.accent))
    }
}

// ---- Expressive buttons: pressed buttons morph shape; the filled (primary) button uses the emphasized label. Every button in the
// app goes through these, so sizes, shapes and type match. [big] is the medium (56 dp) size, for a screen's one main action
// (onboarding, the Scan tab), with the padding and label style Material gives that height.
@Composable
private fun sized(big: Boolean) = if (big) ButtonDefaults.MediumContainerHeight else ButtonDefaults.MinHeight
@Composable
fun ExButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, big: Boolean = false, content: @Composable RowScope.() -> Unit) {
    val h = sized(big)
    Button(onClick = onClick, shapes = buttonShapes(), modifier = modifier.heightIn(min = h), enabled = enabled, contentPadding = ButtonDefaults.contentPaddingFor(h)) {
        val scope = this
        ProvideTextStyle(if (big) MaterialTheme.typography.titleMediumEmphasized else MaterialTheme.typography.labelLargeEmphasized) { scope.content() }
    }
}
@Composable
fun ExTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, big: Boolean = false, content: @Composable RowScope.() -> Unit) {
    val h = sized(big)
    FilledTonalButton(onClick = onClick, shapes = buttonShapes(), modifier = modifier.heightIn(min = h), enabled = enabled, contentPadding = ButtonDefaults.contentPaddingFor(h)) {
        val scope = this
        ProvideTextStyle(if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge) { scope.content() }
    }
}
@Composable
fun ExOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, big: Boolean = false, content: @Composable RowScope.() -> Unit) {
    val h = sized(big)
    OutlinedButton(onClick = onClick, shapes = buttonShapes(), modifier = modifier.heightIn(min = h), enabled = enabled, contentPadding = ButtonDefaults.contentPaddingFor(h)) {
        val scope = this
        ProvideTextStyle(if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge) { scope.content() }
    }
}
@Composable
fun ExTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    TextButton(onClick = onClick, shapes = buttonShapes(), modifier = modifier, enabled = enabled, content = content)

/** The theme's button shapes (resting and pressed). */
@Composable
fun buttonShapes(): ButtonShapes { val c = LocalControls.current; return ButtonShapes(shape = c.button, pressedShape = c.buttonPressed) }

/** Icon button with the theme's icon shape (its ripple and pressed shape follow the boxes, not a circle). */
@Composable
fun ExIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
                 content: @Composable () -> Unit) {
    val c = LocalControls.current
    IconButton(onClick = onClick, modifier = modifier, enabled = enabled, colors = colors, shapes = IconButtonShapes(shape = c.icon, pressedShape = c.buttonPressed), content = content)
}

/** Icon toggle with the theme's icon shape; on, it fills with the secondary container like Material's toggle. */
@Composable
fun ExIconToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                 colors: IconToggleButtonColors = IconButtonDefaults.iconToggleButtonColors(checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                     checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer),
                 content: @Composable () -> Unit) {
    val c = LocalControls.current
    IconToggleButton(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled, colors = colors,
        shapes = IconToggleButtonShapes(shape = c.icon, pressedShape = c.buttonPressed, checkedShape = c.icon), content = content)
}

/**
 * On/off switch drawn with the theme's switch shapes (a box track and box thumb in Paper). Same sizes, colours and behaviour as
 * Material's switch: 52×32 track, the thumb grows when on, the whole thing is one toggleable with the Switch role.
 */
@Composable
fun BoxSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = LocalControls.current; val cs = MaterialTheme.colorScheme
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.Dp>()
    val x by androidx.compose.animation.core.animateDpAsState(if (checked) 24.dp else 4.dp, spec, label = "thumb")
    val size by androidx.compose.animation.core.animateDpAsState(if (checked) 24.dp else 16.dp, spec, label = "thumbSize")
    val track = when { !enabled -> cs.onSurface.copy(alpha = 0.12f); checked -> cs.primary; else -> cs.surfaceContainerHighest }
    val thumb = when { !enabled -> cs.onSurface.copy(alpha = 0.38f); checked -> cs.onPrimary; else -> cs.outline }
    val toggle = if (onCheckedChange != null) Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange) else Modifier
    Box(modifier.minimumInteractiveComponentSize().then(toggle), contentAlignment = Alignment.Center) {
        Box(Modifier.size(52.dp, 32.dp).clip(c.switchTrack).background(track).then(if (!checked) Modifier.border(2.dp, if (enabled) cs.outline else cs.onSurface.copy(alpha = 0.12f), c.switchTrack) else Modifier)) {
            Box(Modifier.offset(x = x - (size - 16.dp) / 2, y = (32.dp - size) / 2).size(size).clip(c.switchThumb).background(thumb))
        }
    }
}


/** Springy press feedback (scale down while pressed, bounce back) shared by tiles and rows; off when the user turned animations off. */
@androidx.compose.runtime.Composable
fun Modifier.bouncy(source: androidx.compose.foundation.interaction.MutableInteractionSource, pressedScale: Float = 0.97f): Modifier {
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

/** Writes [write] to the draft [key] when the screen goes to the background while [dirty] (see Drafts). */
@Composable
fun DraftOnStop(key: String, dirty: Boolean, write: ((java.io.OutputStream) -> Unit)?) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val w by androidx.compose.runtime.rememberUpdatedState(write); val d by androidx.compose.runtime.rememberUpdatedState(dirty)
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) {
        val fn = w
        if (d && fn != null) kotlin.concurrent.thread(name = "draft") { `in`.visheshraghuvanshi.voffice.core.Drafts.save(ctx, key, fn) }
    }
}

/** Offers back a draft left when the app was closed with unsaved changes. */
@Composable
fun RestoreDraftDialog(f: java.io.File, onRestore: () -> Unit, onDiscard: () -> Unit) {
    androidx.compose.material3.AlertDialog(onDismissRequest = {}, title = { Text(androidx.compose.ui.res.stringResource(`in`.visheshraghuvanshi.voffice.R.string.restore_draft_title)) },
        text = { Text(androidx.compose.ui.res.stringResource(`in`.visheshraghuvanshi.voffice.R.string.restore_draft_body, `in`.visheshraghuvanshi.voffice.core.niceDate(f.lastModified()))) },
        confirmButton = { ExTextButton(onClick = onRestore) { Text(androidx.compose.ui.res.stringResource(`in`.visheshraghuvanshi.voffice.R.string.restore)) } },
        dismissButton = { ExTextButton(onClick = onDiscard) { Text(androidx.compose.ui.res.stringResource(`in`.visheshraghuvanshi.voffice.R.string.discard)) } })
}
