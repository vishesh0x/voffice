package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.rounded.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.AlignHorizontalLeft
import androidx.compose.material.icons.automirrored.rounded.AlignHorizontalRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.office.*
import kotlin.math.roundToInt

/** Slide text colours: black and white first (for light and dark slides), then Word's standard row. */
private val SlideTextColors = listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()) + TextColors
/** Slide backgrounds. */
private val SlideBgColors = listOf(0xFFFFFFFF, 0xFFF3F1EC, 0xFFFFF3E7, 0xFFEAF6EC, 0xFFE8F0FE, 0xFF203040, 0xFF161512, 0xFF5B2A86).map { it.toInt() }

/** Layout names, in [SlideLayouts] order. */
@Composable private fun layoutName(l: Int) = stringResource(when (l) {
    SlideLayouts.TITLE -> R.string.layout_title; SlideLayouts.CONTENT -> R.string.layout_content; SlideLayouts.SECTION -> R.string.layout_section
    SlideLayouts.TITLE_ONLY -> R.string.layout_title_only; else -> R.string.layout_blank })
@Composable private fun transitionName(t: Int) = stringResource(when (t) {
    Transitions.FADE -> R.string.tr_fade; Transitions.PUSH -> R.string.tr_push; Transitions.WIPE -> R.string.tr_wipe; Transitions.COVER -> R.string.tr_cover
    Transitions.ZOOM -> R.string.tr_zoom; else -> R.string.tr_none })

/**
 * Editing an opened presentation in place: new slides from layouts, the slide's text (each line with its own format row), text
 * boxes, pictures and shapes (position, size, colour, order), background, transition and speaker notes, and the slide order.
 * [edit] runs a change (recording an undo step first; [edit]'s first argument is true for typing, which groups keystrokes).
 */
@Composable
fun SlideEditPanel(d: DeckDoc, deck: Deck, current: Int, modifier: Modifier, edit: (Boolean, (DeckDoc) -> Unit) -> Unit, go: (Int) -> Unit,
                   selected: Int? = null, onSelect: (Int?) -> Unit = {}, onPicture: () -> Unit) {
    val slide = deck.slides.getOrNull(current) ?: return
    val count = deck.slides.size
    val titleT = stringResource(R.string.ph_title); val subT = stringResource(R.string.ph_subtitle); val bodyT = stringResource(R.string.ph_body); val textT = stringResource(R.string.ph_text)
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.slide_n, current + 1), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            var layouts by remember { mutableStateOf(false) }
            Box {
                ExTonalButton(onClick = { layouts = true }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.new_slide)) }
                DropdownMenu(layouts, { layouts = false }) {
                    SlideLayouts.ALL.forEach { l ->
                        DropdownMenuItem(text = { Text(layoutName(l)) }, leadingIcon = { LayoutGlyph(l) }, onClick = {
                            layouts = false; edit(false) { it.addSlide(current, l, listOf(titleT, subT, bodyT)) }; go(current + 1)
                        })
                    }
                }
            }
        }

        // Text, line by line
        val lines = slide.shapes.flatMap { it.lines }.filter { it.ref != null }
        if (lines.isEmpty()) Text(stringResource(R.string.this_slide_has_no_editable), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        var open by remember(current) { mutableStateOf<Int?>(null) }
        lines.forEachIndexed { i, l ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(l.words, { v -> edit(true) { it.setText(l, v) } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.text_n, i + 1)) },
                    prefix = if (l.numbered) ({ Text(l.prefix, color = MaterialTheme.colorScheme.onSurfaceVariant) }) else if (l.bullet) ({ Text(l.bulletChar + " ", color = MaterialTheme.colorScheme.onSurfaceVariant) }) else null,
                    trailingIcon = { ExIconToggle(open == i, { open = if (it) i else null }) { Icon(Icons.Rounded.TextFormat, stringResource(R.string.format_line)) } })
                if (open == i) LineFormatRow(l) { f -> edit(false) { it.formatLine(l, f) } }
            }
        }

        if (d.supportsObjects) {
            HorizontalDivider()
            Text(stringResource(R.string.pictures_shapes), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExOutlinedButton(onClick = { edit(false) { it.addTextBox(current, textT) } }) { Icon(Icons.Rounded.TextFields, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.text_box)) }
                ExOutlinedButton(onClick = onPicture) { Icon(Icons.Rounded.AddPhotoAlternate, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.picture)) }
                if (d.supportsTables) {
                    var tables by remember { mutableStateOf(false) }
                    Box {
                        ExOutlinedButton(onClick = { tables = true }) { Icon(Icons.Rounded.TableChart, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.insert_table)) }
                        DropdownMenu(tables, { tables = false }) {
                            listOf(2 to 2, 3 to 2, 3 to 3, 4 to 3, 5 to 4, 6 to 5).forEach { (r, c) ->
                                DropdownMenuItem(text = { Text(stringResource(R.string.table_rows_cols, r, c)) }, leadingIcon = { TableGlyph(r, c) }, onClick = {
                                    tables = false; var id: Int? = null; edit(false) { id = it.addTable(current, r, c) }; onSelect(id)
                                })
                            }
                        }
                    }
                }
                var shapes by remember { mutableStateOf(false) }
                Box {
                    ExOutlinedButton(onClick = { shapes = true }) { Icon(Icons.Rounded.Category, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.insert_shape)) }
                    DropdownMenu(shapes, { shapes = false }) {
                        SlideShapes.ALL.forEach { k ->
                            DropdownMenuItem(text = { Text(kindName(k)) }, leadingIcon = { ShapeGlyph(k) }, onClick = {
                                shapes = false; edit(false) { it.addShape(current, k, ObjColors[0]) }
                                onSelect(d.objects(current).lastOrNull()?.id)
                            })
                        }
                    }
                }
            }
            val objs = remember(d, d.version, current) { d.objects(current) }
            if (objs.isNotEmpty()) {
                // Every shape on the slide, so a small or covered one can be picked too.
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    objs.forEach { o -> FilterChip(selected == o.id, { onSelect(if (selected == o.id) null else o.id) }, label = { Text(objectName(o), maxLines = 1) }) }
                }
                val sel = objs.firstOrNull { it.id == selected }
                if (sel == null) Text(stringResource(R.string.tap_shape_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else ShapeEditor(d, sel,
                    move = { x, y, w, h -> edit(true) { it.updateObject(current, sel.id, x, y, w, h, null) } },
                    fill = { c -> edit(false) { it.setFill(current, sel.id, c) } },
                    outline = { c -> edit(false) { it.setOutline(current, sel.id, c) } },
                    rotate = { r -> edit(true) { it.setRotation(current, sel.id, r) } },
                    duplicate = { var id: Int? = null; edit(false) { id = it.duplicateObject(current, sel.id) }; onSelect(id) },
                    table = if (sel.kind == "table" && d.supportsTables) ({ cells: List<List<String>>, typing: Boolean -> edit(typing) { it.setTable(current, sel.id, cells) } }) else null,
                    cells = if (sel.kind == "table") d.tableCells(current, sel.id) else null,
                    delete = { edit(false) { it.removeObject(current, sel.id) }; onSelect(null) },
                    order = { fwd -> edit(false) { it.reorderObject(current, sel.id, fwd) } })
            }
        }

        // Background and transition
        HorizontalDivider()
        Text(stringResource(R.string.background), style = MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(false, { edit(false) { it.setBackground(current, null) } }, label = { Text(stringResource(R.string.default_bg)) })
            SlideBgColors.forEach { c -> Swatch(c, slide.bg == c, stringResource(R.string.background)) { edit(false) { it.setBackground(current, c) } } }
        }
        if (count > 1) ExTextButton(onClick = { edit(false) { dd -> deck.slides.indices.forEach { dd.setBackground(it, slide.bg) } } }) {
            Icon(Icons.Rounded.DoneAll, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.apply_to_all_slides))
        }
        Text(stringResource(R.string.transition), style = MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Transitions.ALL.forEach { t -> FilterChip(slide.transition == t, { edit(false) { it.setTransition(current, t) } }, label = { Text(transitionName(t)) }) }
        }
        if (count > 1) ExTextButton(onClick = { edit(false) { dd -> deck.slides.indices.forEach { dd.setTransition(it, slide.transition) } } }) {
            Icon(Icons.Rounded.DoneAll, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.apply_to_all_slides))
        }
        if (d.supportsObjects) {
            // Slide show setup: skip this slide when presenting; a number on every slide.
            SwitchRow(Icons.Rounded.VisibilityOff, stringResource(R.string.hide_slide), slide.hidden) { on -> edit(false) { it.setHidden(current, on) } }
            SwitchRow(Icons.Rounded.Numbers, stringResource(R.string.slide_numbers), d.hasSlideNumbers) { on -> edit(false) { it.setSlideNumbers(on) } }
        }
        if (d.supportsBuilds) BuildList(slide) { order, effects -> edit(false) { it.setBuilds(current, order, effects) } }

        // Speaker notes (kept as typed; the file gets them on every change)
        var notes by remember(d, current) { mutableStateOf(slide.notes) }
        OutlinedTextField(notes, { v -> notes = v; edit(true) { it.setNotes(current, v) } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.speaker_notes)) }, minLines = 2)

        HorizontalDivider()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExOutlinedButton(onClick = { edit(false) { it.duplicate(current) }; go(current + 1) }) { Icon(Icons.Rounded.ContentCopy, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.duplicate)) }
            ExOutlinedButton(enabled = current > 0, onClick = { edit(false) { it.move(current, current - 1) }; go(current - 1) }) { Icon(Icons.Rounded.ArrowUpward, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.up)) }
            ExOutlinedButton(enabled = current < count - 1, onClick = { edit(false) { it.move(current, current + 1) }; go(current + 1) }) { Icon(Icons.Rounded.ArrowDownward, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.down)) }
            ExOutlinedButton(enabled = count > 1, onClick = { edit(false) { it.delete(current) }; go((current).coerceAtMost(count - 2).coerceAtLeast(0)) }) { Icon(Icons.Rounded.Delete, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.delete)) }
        }
    }
}

@Composable
private fun effectName(e: Int) = stringResource(when (e) {
    Effects.APPEAR -> R.string.fx_appear; Effects.FLY_IN -> R.string.fx_fly_in; Effects.ZOOM -> R.string.fx_zoom; Effects.WIPE -> R.string.fx_wipe; else -> R.string.tr_fade })

@Composable
private fun SwitchRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = set),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, Modifier.weight(1f))
        BoxSwitch(on, null)
    }
}

/**
 * "Appear on click": the slide's own shapes, each with a switch. Switched on, a shape fades in on the next free click when
 * presenting; the number shows its click. Master and layout artwork is not listed (it belongs to every slide).
 */
@Composable
private fun BuildList(slide: SlideM, set: (List<Int>, List<Int>) -> Unit) {
    val groups = slide.shapes.filter { it.key != null }.groupBy { it.key!! }
    if (groups.isEmpty()) return
    val order = groups.filterValues { g -> g.any { it.build > 0 } }.entries.sortedBy { e -> e.value.maxOf { it.build } }.map { it.key }
    val effectOf = groups.mapValues { (_, g) -> g.firstOrNull { it.build > 0 }?.effect ?: Effects.FADE }
    fun put(keys: List<Int>, change: Pair<Int, Int>? = null) = set(keys, keys.map { k -> if (change?.first == k) change.second else effectOf[k] ?: Effects.FADE })
    val picture = stringResource(R.string.picture); val table = stringResource(R.string.anim_table); val chart = stringResource(R.string.anim_chart); val shape = stringResource(R.string.anim_shape)
    Text(stringResource(R.string.appear_on_click), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.appear_on_click_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    groups.forEach { (k, g) ->
        val label = g.firstNotNullOfOrNull { sh -> sh.lines.firstOrNull { it.text.isNotBlank() }?.text }
            ?: when { g.any { it.image != null } -> picture; g.any { it.table != null } -> table; g.any { it.chart != null } -> chart; else -> shape }
        val at = order.indexOf(k)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(28.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.dot).background(if (at >= 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Text(if (at >= 0) "${at + 1}" else "–", style = MaterialTheme.typography.labelLarge, color = if (at >= 0) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(label, Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (at >= 0) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    AssistChip({ menu = true }, label = { Text(effectName(effectOf[k] ?: Effects.FADE)) }, trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(18.dp)) })
                    DropdownMenu(menu, { menu = false }) {
                        Effects.ALL.forEach { e -> DropdownMenuItem(text = { Text(effectName(e)) }, onClick = { menu = false; put(order, k to e) },
                            trailingIcon = if (e == effectOf[k]) ({ Icon(Icons.Rounded.Check, null) }) else null) }
                    }
                }
            }
            BoxSwitch(at >= 0, { on -> put(if (on) order + k else order - k) }, modifier = Modifier.semantics { contentDescription = label })
        }
    }
}

/** Bold, italic, underline, size, alignment and colour of one line of slide text. */
private fun fmtSpacing(v: Float) = if (v == v.roundToInt().toFloat()) "${v.roundToInt()}" else String.format(java.util.Locale.getDefault(), "%.2f", v).trimEnd('0')

@Composable
private fun LineFormatRow(l: SLine, set: (LineFmt) -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(vertical = 4.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                ExIconToggle(l.bold, { set(LineFmt(bold = it)) }) { Icon(Icons.Rounded.FormatBold, stringResource(R.string.bold)) }
                ExIconToggle(l.italic, { set(LineFmt(italic = it)) }) { Icon(Icons.Rounded.FormatItalic, stringResource(R.string.italic)) }
                ExIconToggle(l.underline, { set(LineFmt(underline = it)) }) { Icon(Icons.Rounded.FormatUnderlined, stringResource(R.string.underline)) }
                ExIconButton(onClick = { set(LineFmt(sizePt = stepSize(l.sizePt, -1))) }) { Icon(Icons.Rounded.Remove, stringResource(R.string.smaller_text)) }
                Text(l.sizePt.roundToInt().toString(), style = MaterialTheme.typography.titleSmall)
                ExIconButton(onClick = { set(LineFmt(sizePt = stepSize(l.sizePt, 1))) }) { Icon(Icons.Rounded.Add, stringResource(R.string.larger_text)) }
                ExIconToggle(l.align == 0, { set(LineFmt(align = 0)) }) { Icon(Icons.AutoMirrored.Rounded.FormatAlignLeft, stringResource(R.string.align_left)) }
                ExIconToggle(l.align == 1, { set(LineFmt(align = 1)) }) { Icon(Icons.Rounded.FormatAlignCenter, stringResource(R.string.align_center)) }
                ExIconToggle(l.align == 2, { set(LineFmt(align = 2)) }) { Icon(Icons.AutoMirrored.Rounded.FormatAlignRight, stringResource(R.string.align_right)) }
            }
            // Lists, indent, font and spacing
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                ExIconToggle(l.bullet && !l.numbered, { set(LineFmt(list = if (it) Lists.BULLET else Lists.NONE)) }) { Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, stringResource(R.string.bulleted_list)) }
                ExIconToggle(l.numbered, { set(LineFmt(list = if (it) Lists.NUMBER else Lists.NONE)) }) { Icon(Icons.Rounded.FormatListNumbered, stringResource(R.string.numbered_list)) }
                ExIconButton(enabled = l.level > 0, onClick = { set(LineFmt(level = l.level - 1)) }) { Icon(Icons.AutoMirrored.Rounded.FormatIndentDecrease, stringResource(R.string.decrease_indent)) }
                ExIconButton(enabled = l.level < 4 && (l.bullet || l.numbered), onClick = { set(LineFmt(level = l.level + 1)) }) { Icon(Icons.AutoMirrored.Rounded.FormatIndentIncrease, stringResource(R.string.increase_indent)) }
                var fonts by remember { mutableStateOf(false) }
                Box {
                    ExTextButton(onClick = { fonts = true }) { Icon(Icons.Rounded.FontDownload, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(l.font ?: stringResource(R.string.theme_font), maxLines = 1) }
                    DropdownMenu(fonts, { fonts = false }) {
                        SlideFonts.forEach { f -> DropdownMenuItem(text = { Text(f) }, trailingIcon = { if (l.font == f) Icon(Icons.Rounded.Check, null) }, onClick = { fonts = false; set(LineFmt(font = f)) }) }
                    }
                }
                var spacing by remember { mutableStateOf(false) }
                Box {
                    ExTextButton(onClick = { spacing = true }) { Icon(Icons.Rounded.FormatLineSpacing, stringResource(R.string.line_spacing), Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.spacing_x, fmtSpacing(l.spacing))) }
                    DropdownMenu(spacing, { spacing = false }) {
                        listOf(1f, 1.15f, 1.5f, 2f).forEach { v -> DropdownMenuItem(text = { Text(stringResource(R.string.spacing_x, fmtSpacing(v))) }, trailingIcon = { if (kotlin.math.abs(l.spacing - v) < 0.01f) Icon(Icons.Rounded.Check, null) }, onClick = { spacing = false; set(LineFmt(spacing = v)) }) }
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SlideTextColors.forEach { c -> Swatch(c, l.color == c, stringResource(R.string.text_color)) { set(LineFmt(color = c)) } }
            }
        }
    }
}

@Composable
private fun Swatch(c: Int, on: Boolean, label: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch).clickable(onClickLabel = label, onClick = onClick).semantics { contentDescription = "#%06X".format(c and 0xFFFFFF); selected = on },
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(28.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch).background(Color(c)).border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch))
    }
}

/** A small picture of a layout's boxes for the New slide menu. */
@Composable
private fun LayoutGlyph(l: Int) {
    val c = MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.size(32.dp, 20.dp).border(1.dp, c, MaterialTheme.shapes.extraSmall)) {
        when (l) {
            SlideLayouts.TITLE -> { Box(Modifier.align(Alignment.Center).offset(y = (-2).dp).size(20.dp, 3.dp).background(c)); Box(Modifier.align(Alignment.Center).offset(y = 3.dp).size(12.dp, 2.dp).background(c)) }
            SlideLayouts.CONTENT -> { Box(Modifier.padding(start = 4.dp, top = 3.dp).size(18.dp, 3.dp).background(c)); Column(Modifier.padding(start = 4.dp, top = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { repeat(3) { Box(Modifier.size(14.dp, 1.dp).background(c)) } } }
            SlideLayouts.SECTION -> Box(Modifier.align(Alignment.CenterStart).padding(start = 4.dp).size(20.dp, 3.dp).background(c))
            SlideLayouts.TITLE_ONLY -> Box(Modifier.padding(start = 4.dp, top = 3.dp).size(18.dp, 3.dp).background(c))
            else -> {}
        }
    }
}

/**
 * Handles over the objects added in this app, on the slide itself: tap one to select it, drag it to move, drag its corner to
 * resize. The slide picture is redrawn when a gesture ends.
 */
@Composable
fun ObjectOverlay(objs: List<SObject>, selected: Int?, onSelect: (Int?) -> Unit, onMoved: (SObject, Float, Float, Float, Float) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.pointerInput(objs) { detectTapGestures { onSelect(null) } }) {
        val wPx = constraints.maxWidth.toFloat(); val hPx = constraints.maxHeight.toFloat()
        val density = LocalDensity.current
        val primary = MaterialTheme.colorScheme.primary
        for (o in objs) key(o.id) {
            var move by remember(o.x, o.y, o.w, o.h) { mutableStateOf(Offset.Zero) }
            var grow by remember(o.x, o.y, o.w, o.h) { mutableStateOf(Offset.Zero) }
            val on = selected == o.id
            // a picture keeps its shape: its height follows the width
            val w = (o.w * wPx + grow.x).coerceAtLeast(24f)
            val boxH = if (o.kind == "picture") w * (o.h * hPx) / (o.w * wPx).coerceAtLeast(1f) else (o.h * hPx + grow.y).coerceAtLeast(24f)
            fun commit() {
                val nx = ((o.x * wPx + move.x) / wPx).coerceIn(0f, 1f - 0.02f); val ny = ((o.y * hPx + move.y) / hPx).coerceIn(0f, 1f - 0.02f)
                onMoved(o, nx, ny, (w / wPx).coerceIn(0.03f, 1f), (boxH / hPx).coerceIn(0.03f, 1f))
            }
            Box(Modifier.offset { IntOffset((o.x * wPx + move.x).roundToInt(), (o.y * hPx + move.y).roundToInt()) }
                .size(with(density) { w.toDp() }, with(density) { boxH.toDp() })
                .border(if (on) 2.dp else 1.dp, if (on) primary else primary.copy(alpha = if (o.fromFile) 0.22f else 0.35f))
                .background(if (on && (move != Offset.Zero || grow != Offset.Zero)) primary.copy(alpha = 0.12f) else Color.Transparent)
                .semantics { contentDescription = o.kind; this.selected = on }
                .pointerInput(o) { detectTapGestures { onSelect(o.id) } }
                .pointerInput(o) { detectDragGestures(onDragStart = { onSelect(o.id) }, onDragEnd = { commit() }, onDragCancel = { move = Offset.Zero }) { ch, d -> ch.consume(); move += d } }) {
                if (on) Box(Modifier.align(Alignment.BottomEnd).offset(10.dp, 10.dp).size(22.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.dot).background(primary).border(2.dp, Color.White, `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.dot)
                    .pointerInput(o) { detectDragGestures(onDragEnd = { commit() }, onDragCancel = { grow = Offset.Zero }) { ch, d -> ch.consume(); grow += d } })
            }
        }
    }
}

internal val ObjColors = listOf(0xFF4F7CAC, 0xFFE07A5F, 0xFF81B29A, 0xFFF2CC8F, 0xFF9B72AA, 0xFF181816, 0xFFFFFFFF).map { it.toInt() }

/** What a shape is called in the editor: its own text when it has some, else its kind. */
@Composable
internal fun objectName(o: SObject): String = o.label.takeIf { it.isNotBlank() && o.kind != "picture" }?.let { if (it.length > 24) it.take(23) + "…" else it } ?: kindName(o.kind)

@Composable
private fun kindName(k: String) = stringResource(when (k) {
    "picture" -> R.string.picture; "text" -> R.string.text_box; "roundRect" -> R.string.shape_rounded; "ellipse" -> R.string.shape_ellipse
    "triangle" -> R.string.shape_triangle; "rightArrow" -> R.string.shape_arrow; "star5" -> R.string.shape_star; "rect" -> R.string.shape_rectangle
    "diamond" -> R.string.shape_diamond; "pentagon" -> R.string.shape_pentagon; "hexagon" -> R.string.shape_hexagon; "octagon" -> R.string.shape_octagon
    "parallelogram" -> R.string.shape_parallelogram; "leftArrow" -> R.string.shape_left_arrow; "upArrow" -> R.string.shape_up_arrow; "downArrow" -> R.string.shape_down_arrow
    "chevron" -> R.string.shape_chevron; "heart" -> R.string.shape_heart; "plus" -> R.string.shape_plus; "wedgeRectCallout" -> R.string.shape_callout
    "table" -> R.string.anim_table; "chart" -> R.string.anim_chart; "line" -> R.string.line; "group" -> R.string.shape_group; else -> R.string.anim_shape })

/** A small drawing of a preset shape for the Shape menu (the same outline the slide renderer draws). */
@Composable
private fun ShapeGlyph(k: String) {
    val c = MaterialTheme.colorScheme.primary
    androidx.compose.foundation.Canvas(Modifier.size(24.dp, 20.dp)) {
        drawIntoCanvas { cv -> val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = c.toArgb() }
            Pptx.drawShape(cv.nativeCanvas, k, 1f, 1f, size.width - 2f, size.height - 2f, p) }
    }
}

/** A small grid for the Table menu. */
@Composable
private fun TableGlyph(rows: Int, cols: Int) {
    val c = MaterialTheme.colorScheme.onSurfaceVariant; val head = MaterialTheme.colorScheme.primary
    androidx.compose.foundation.Canvas(Modifier.size(24.dp, 20.dp)) {
        val cw = size.width / cols; val rh = size.height / rows
        drawRect(head, size = androidx.compose.ui.geometry.Size(size.width, rh))
        for (r in 0..rows) drawLine(c, Offset(0f, r * rh), Offset(size.width, r * rh), 1.5f)
        for (k in 0..cols) drawLine(c, Offset(k * cw, 0f), Offset(k * cw, size.height), 1.5f)
    }
}

/**
 * Everything for the selected shape: order, duplicate and delete; aligning it to the slide's edges or centre; position and
 * size; rotation (where the format keeps it); fill and outline colours, each with "none".
 */
@Composable
internal fun ShapeEditor(d: DeckDoc, o: SObject, move: (Float, Float, Float, Float) -> Unit, fill: (Int?) -> Unit, outline: (Int?) -> Unit, rotate: (Float) -> Unit,
                         duplicate: () -> Unit, delete: () -> Unit, order: (Boolean) -> Unit,
                         table: ((List<List<String>>, Boolean) -> Unit)? = null, cells: List<List<String>>? = null) {
    val name = kindName(o.kind)
    Surface(shape = MaterialTheme.shapes.largeIncreased, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                ExIconButton(onClick = { order(false) }) { Icon(Icons.Rounded.FlipToBack, stringResource(R.string.send_backward)) }
                ExIconButton(onClick = { order(true) }) { Icon(Icons.Rounded.FlipToFront, stringResource(R.string.bring_forward)) }
                ExIconButton(onClick = duplicate) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.duplicate_x, name)) }
                ExIconButton(onClick = delete) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete_x, name)) }
            }
            // Align to the slide
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.align_on_slide), Modifier.width(72.dp), style = MaterialTheme.typography.labelMedium)
                ExIconButton(onClick = { move(0f, o.y, o.w, o.h) }) { Icon(Icons.AutoMirrored.Rounded.AlignHorizontalLeft, stringResource(R.string.align_slide_left)) }
                ExIconButton(onClick = { move((1f - o.w) / 2f, o.y, o.w, o.h) }) { Icon(Icons.Rounded.AlignHorizontalCenter, stringResource(R.string.align_slide_hcentre)) }
                ExIconButton(onClick = { move(1f - o.w, o.y, o.w, o.h) }) { Icon(Icons.AutoMirrored.Rounded.AlignHorizontalRight, stringResource(R.string.align_slide_right)) }
                ExIconButton(onClick = { move(o.x, 0f, o.w, o.h) }) { Icon(Icons.Rounded.AlignVerticalTop, stringResource(R.string.align_slide_top)) }
                ExIconButton(onClick = { move(o.x, (1f - o.h) / 2f, o.w, o.h) }) { Icon(Icons.Rounded.AlignVerticalCenter, stringResource(R.string.align_slide_vcentre)) }
                ExIconButton(onClick = { move(o.x, 1f - o.h, o.w, o.h) }) { Icon(Icons.Rounded.AlignVerticalBottom, stringResource(R.string.align_slide_bottom)) }
            }
            @Composable fun row(label: String, v: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) {
                Row(verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.width(72.dp), style = MaterialTheme.typography.labelMedium); ExSlider(v.coerceIn(range), set, Modifier.weight(1f), range) }
            }
            row(stringResource(R.string.left_pos), o.x, 0f..(1f - o.w).coerceAtLeast(0.01f)) { move(it, o.y, o.w, o.h) }
            row(stringResource(R.string.top_pos), o.y, 0f..(1f - o.h).coerceAtLeast(0.01f)) { move(o.x, it, o.w, o.h) }
            row(stringResource(R.string.width), o.w, 0.03f..1f) { move(o.x, o.y, it, if (o.kind == "picture") it * o.h / o.w.coerceAtLeast(0.001f) else o.h) }
            if (o.kind != "picture") row(stringResource(R.string.height), o.h, 0.03f..1f) { move(o.x, o.y, o.w, it) }
            if (d.supportsRotation && o.kind != "table" && o.kind != "chart") row(stringResource(R.string.rotation_deg, o.rotation.roundToInt()), ((o.rotation + 180f) % 360f + 360f) % 360f - 180f, -180f..180f) { rotate(((it.roundToInt() + 360) % 360).toFloat()) }
            val fills = o.kind !in setOf("picture", "line", "group", "table", "chart")
            val lines = o.kind !in setOf("group", "table", "chart")
            if (table != null && cells != null) TableCells(cells, table)
            if (fills) ColourRow(stringResource(R.string.fill), o.color, stringResource(R.string.no_fill), fill)
            if (lines) ColourRow(stringResource(R.string.outline_colour), o.outline, stringResource(R.string.no_outline), outline)
        }
    }
}

@Composable
private fun ColourRow(label: String, current: Int?, noneLabel: String, set: (Int?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(72.dp), style = MaterialTheme.typography.labelMedium)
        Box(Modifier.size(40.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch).clickable(onClickLabel = noneLabel) { set(null) }.semantics { contentDescription = noneLabel; selected = current == null }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(28.dp).clip(`in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch).border(if (current == null) 3.dp else 1.dp, if (current == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.swatch), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.FormatColorReset, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ObjColors.forEach { c -> Swatch(c, current == c, label) { set(c) } }
    }
}

/**
 * A slide table's cells as text fields, row by row, with buttons to add or remove the last row and column. Every change rewrites
 * the table in the file ([set]'s second argument: typing, so keystrokes share one undo step).
 */
@Composable
private fun TableCells(cells: List<List<String>>, set: (List<List<String>>, Boolean) -> Unit) {
    val cols = cells.maxOfOrNull { it.size } ?: 0
    val grid = cells.map { r -> r + List(cols - r.size) { "" } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
        Text(stringResource(R.string.table_rows_cols, grid.size, cols), style = MaterialTheme.typography.labelMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                grid.forEachIndexed { r, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEachIndexed { c, v ->
                            val label = stringResource(R.string.cell_rc, r + 1, c + 1)
                            OutlinedTextField(v, { nv -> set(grid.mapIndexed { ri, rr -> if (ri == r) rr.mapIndexed { ci, x -> if (ci == c) nv else x } else rr }, true) },
                                Modifier.width(120.dp).semantics { contentDescription = label },
                                textStyle = MaterialTheme.typography.bodyMedium.let { if (r == 0) it.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) else it })
                        }
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExOutlinedButton(onClick = { set(grid + listOf(List(cols) { "" }), false) }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.add_row)) }
            ExOutlinedButton(enabled = grid.size > 1, onClick = { set(grid.dropLast(1), false) }) { Icon(Icons.Rounded.Remove, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.remove_row)) }
            ExOutlinedButton(onClick = { set(grid.map { it + "" }, false) }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.add_column)) }
            ExOutlinedButton(enabled = cols > 1, onClick = { set(grid.map { it.dropLast(1) }, false) }) { Icon(Icons.Rounded.Remove, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.remove_column)) }
        }
    }
}
