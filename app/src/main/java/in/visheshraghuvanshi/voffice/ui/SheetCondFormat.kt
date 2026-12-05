package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.office.CondRule
import `in`.visheshraghuvanshi.voffice.office.Sheet
import `in`.visheshraghuvanshi.voffice.office.refName

/** Excel's standard highlight looks: (fill, text colour, bold). */
private val condPresets = listOf(
    Triple(0xFFFFC7CE.toInt(), 0xFF9C0006.toInt(), false),
    Triple(0xFFFFEB9C.toInt(), 0xFF9C5700.toInt(), false),
    Triple(0xFFC6EFCE.toInt(), 0xFF006100.toInt(), false),
    Triple(0, 0xFFC00000.toInt(), false),
    Triple(0, 0, true),
)
private val condPresetNames = listOf(R.string.cond_light_red, R.string.cond_yellow, R.string.cond_green, R.string.cond_red_text, R.string.cond_bold)
private val condOpNames = listOf(R.string.cond_gt, R.string.cond_lt, R.string.cond_ge, R.string.cond_le, R.string.cond_eq, R.string.cond_ne,
    R.string.cond_between, R.string.cond_not_between, R.string.cond_contains, R.string.cond_blank, R.string.cond_not_blank)

/** A sample of how a rule draws a cell ("Aa" on its fill, in its colour). */
@Composable
private fun CondSwatch(fill: Int, color: Int, bold: Boolean) {
    val bg = if (fill != 0) Color(fill) else MaterialTheme.colorScheme.surface
    Box(Modifier.size(width = 44.dp, height = 32.dp).clip(MaterialTheme.shapes.small).background(bg), contentAlignment = Alignment.Center) {
        Text("Aa", color = if (color != 0) Color(color) else if (fill != 0) Color(0xFF1A1917) else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (bold) FontWeight.Bold else null, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun condText(r: CondRule): String {
    val op = stringResource(condOpNames.getOrElse(r.op) { R.string.cond_gt })
    val v = when (r.op) { CondRule.BLANK, CondRule.NOT_BLANK -> ""; CondRule.BETWEEN, CondRule.NOT_BETWEEN -> " ${r.v1} – ${r.v2}"; else -> " “${r.v1}”" }
    return op + v
}

/**
 * Conditional formatting for [sheet]: the rules it has (with a sample and a delete button) and a form that adds one for a range,
 * prefilled with [initialRange]. [beforeChange] runs before every change (undo), [onChanged] after.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CondFormatSheet(sheet: Sheet, initialRange: String, beforeChange: () -> Unit, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var range by remember { mutableStateOf(initialRange) }
    var op by remember { mutableIntStateOf(CondRule.GT) }
    var v1 by remember { mutableStateOf("") }
    var v2 by remember { mutableStateOf("") }
    var look by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var opMenu by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Text(stringResource(R.string.conditional_formatting), style = MaterialTheme.typography.titleLarge) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(range, { range = it; error = null }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.cond_apply_to)) },
                        isError = error != null, supportingText = { Text(error ?: stringResource(R.string.cond_range_hint)) })
                    ExposedDropdownMenuBox(opMenu, { opMenu = it }) {
                        OutlinedTextField(stringResource(condOpNames[op]), {}, Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable), readOnly = true,
                            label = { Text(stringResource(R.string.cond_when_cell)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(opMenu) })
                        ExposedDropdownMenu(opMenu, { opMenu = false }) {
                            condOpNames.forEachIndexed { k, res -> DropdownMenuItem(text = { Text(stringResource(res)) }, onClick = { op = k; opMenu = false; error = null }) }
                        }
                    }
                    if (op != CondRule.BLANK && op != CondRule.NOT_BLANK) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(v1, { v1 = it; error = null }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(if (op == CondRule.BETWEEN || op == CondRule.NOT_BETWEEN) R.string.cond_from else R.string.cond_value)) })
                        if (op == CondRule.BETWEEN || op == CondRule.NOT_BETWEEN)
                            OutlinedTextField(v2, { v2 = it; error = null }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.cond_to)) })
                    }
                    Text(stringResource(R.string.cond_look), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        condPresets.forEachIndexed { k, (f, c, b) ->
                            FilterChip(selected = look == k, onClick = { look = k }, leadingIcon = { CondSwatch(f, c, b) }, label = { Text(stringResource(condPresetNames[k])) })
                        }
                    }
                    ExButton(onClick = {
                        val r = parseRange(range.trim().let { if (':' in it) it else "$it:$it" })
                        val needs2 = op == CondRule.BETWEEN || op == CondRule.NOT_BETWEEN
                        val needs1 = op != CondRule.BLANK && op != CondRule.NOT_BLANK
                        when {
                            r == null -> error = ctx.getString(R.string.use_a_range)
                            needs1 && v1.isBlank() || needs2 && v2.isBlank() -> error = ctx.getString(R.string.cond_needs_value)
                            op in CondRule.GT..CondRule.LE || needs2 -> if (v1.trim().toDoubleOrNull() == null || needs2 && v2.trim().toDoubleOrNull() == null) error = ctx.getString(R.string.cond_needs_number)
                        }
                        if (error == null && r != null) {
                            val (f, c, b) = condPresets[look]
                            beforeChange()
                            sheet.cond += CondRule(r[0], r[1], r[2], r[3], op, if (needs1) v1.trim() else "", if (needs2) v2.trim() else "", f, c, b)
                            onChanged(); v1 = ""; v2 = ""
                        }
                    }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.cond_add_rule)) }
                }
            }
            if (sheet.cond.isNotEmpty()) item { Text(stringResource(R.string.cond_rules_first_wins), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(sheet.cond.toList()) { rule ->
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CondSwatch(rule.fill, rule.color, rule.bold)
                        Column(Modifier.weight(1f)) {
                            Text(condText(rule), style = MaterialTheme.typography.titleSmall)
                            Text(refName(rule.r1, rule.c1) + if (rule.r1 != rule.r2 || rule.c1 != rule.c2) ":" + refName(rule.r2, rule.c2) else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ExIconButton(onClick = { beforeChange(); sheet.cond.remove(rule); onChanged() }) { Icon(Icons.Rounded.Delete, stringResource(R.string.cond_delete_rule)) }
                    }
                }
            }
        }
    }
}
