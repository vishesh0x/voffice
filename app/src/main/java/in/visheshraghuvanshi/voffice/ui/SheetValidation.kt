package `in`.visheshraghuvanshi.voffice.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.office.CondRule
import `in`.visheshraghuvanshi.voffice.office.Sheet
import `in`.visheshraghuvanshi.voffice.office.Validation
import `in`.visheshraghuvanshi.voffice.office.refName

private val compareOps = listOf(R.string.cond_gt, R.string.cond_lt, R.string.cond_ge, R.string.cond_le, R.string.cond_eq, R.string.cond_ne, R.string.cond_between, R.string.cond_not_between)
private val kindNames = listOf(R.string.dv_list, R.string.dv_whole, R.string.dv_decimal, R.string.dv_text_length)

/** What a validation allows, in words ("A whole number · Is between 1 and 10"); also the message when an entry is refused. */
fun describeValidation(ctx: Context, sheet: Sheet, v: Validation): String {
    if (v.kind == Validation.LIST) return ctx.getString(R.string.dv_one_of, sheet.choices(v).take(8).joinToString(", ").ifEmpty { v.v1 })
    val op = ctx.getString(compareOps.getOrElse(v.op) { R.string.cond_between }).lowercase()
    val bound = if (v.op >= CondRule.BETWEEN) ctx.getString(R.string.dv_and, v.v1, v.v2) else v.v1
    return ctx.getString(kindNames[v.kind.coerceIn(0, 3)]) + " · " + op + " " + bound
}

/** The message shown when [v] refuses an entry: the file's own message, or what the cell allows. */
fun refusalMessage(ctx: Context, sheet: Sheet, v: Validation): String =
    v.error.ifBlank { ctx.getString(R.string.dv_refused, describeValidation(ctx, sheet, v)) }

/** A drop-down button offering the choices of a list cell. */
@Composable
fun ListPickButton(choices: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ExIconButton(onClick = { open = true }) { Icon(Icons.Rounded.ArrowDropDown, stringResource(R.string.dv_pick)) }
        DropdownMenu(open, { open = false }) {
            choices.forEach { c -> DropdownMenuItem(text = { Text(c) }, onClick = { open = false; onPick(c) }) }
        }
    }
}

/** Data validation for [sheet]: its rules with a delete button, and a form that adds one for a range prefilled with [initialRange]. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ValidationSheet(sheet: Sheet, initialRange: String, beforeChange: () -> Unit, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var range by remember { mutableStateOf(initialRange) }
    var kind by remember { mutableIntStateOf(Validation.LIST) }
    var op by remember { mutableIntStateOf(CondRule.BETWEEN) }
    var choices by remember { mutableStateOf("") }
    var v1 by remember { mutableStateOf("") }
    var v2 by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var opMenu by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Text(stringResource(R.string.data_validation), style = MaterialTheme.typography.titleLarge) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(range, { range = it; error = null }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.cond_apply_to)) },
                        isError = error != null, supportingText = { Text(error ?: stringResource(R.string.cond_range_hint)) })
                    Text(stringResource(R.string.dv_allow), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        kindNames.forEachIndexed { k, res -> FilterChip(selected = kind == k, onClick = { kind = k; error = null }, label = { Text(stringResource(res)) }) }
                    }
                    if (kind == Validation.LIST) {
                        OutlinedTextField(choices, { choices = it; error = null }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.dv_choices)) },
                            supportingText = { Text(stringResource(R.string.dv_choices_hint)) })
                    } else {
                        ExposedDropdownMenuBox(opMenu, { opMenu = it }) {
                            OutlinedTextField(stringResource(compareOps[op]), {}, Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable), readOnly = true,
                                label = { Text(stringResource(if (kind == Validation.TEXT_LENGTH) R.string.dv_when_length else R.string.dv_when_value)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(opMenu) })
                            ExposedDropdownMenu(opMenu, { opMenu = false }) {
                                compareOps.forEachIndexed { k, res -> DropdownMenuItem(text = { Text(stringResource(res)) }, onClick = { op = k; opMenu = false }) }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(v1, { v1 = it; error = null }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(if (op >= CondRule.BETWEEN) R.string.cond_from else R.string.cond_value)) })
                            if (op >= CondRule.BETWEEN) OutlinedTextField(v2, { v2 = it; error = null }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.cond_to)) })
                        }
                    }
                    OutlinedTextField(message, { message = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.dv_message_optional)) })
                    ExButton(onClick = {
                        val r = parseRange(range.trim().let { if (':' in it) it else "$it:$it" })
                        val items = if (choices.trim().startsWith("=")) emptyList() else choices.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                        error = when {
                            r == null -> ctx.getString(R.string.use_a_range)
                            kind == Validation.LIST && items.isEmpty() && !choices.trim().startsWith("=") -> ctx.getString(R.string.dv_needs_choices)
                            kind == Validation.LIST && choices.trim().startsWith("=") && parseRange(choices.trim().removePrefix("=").replace("$", "")) == null -> ctx.getString(R.string.use_a_range)
                            kind != Validation.LIST && (v1.trim().toDoubleOrNull() == null || op >= CondRule.BETWEEN && v2.trim().toDoubleOrNull() == null) -> ctx.getString(R.string.cond_needs_number)
                            else -> null
                        }
                        if (error == null && r != null) {
                            beforeChange()
                            // A cell has one validation: a new one replaces those it overlaps.
                            sheet.validations.removeAll { it.r1 <= r[2] && r[0] <= it.r2 && it.c1 <= r[3] && r[1] <= it.c2 }
                            sheet.validations += if (kind == Validation.LIST) Validation(r[0], r[1], r[2], r[3], kind, v1 = if (items.isEmpty()) choices.trim() else "", items = items, error = message.trim())
                                else Validation(r[0], r[1], r[2], r[3], kind, op, v1.trim(), if (op >= CondRule.BETWEEN) v2.trim() else "", error = message.trim())
                            onChanged(); choices = ""; v1 = ""; v2 = ""; message = ""
                        }
                    }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.dv_add)) }
                }
            }
            items(sheet.validations.toList()) { v ->
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(describeValidation(ctx, sheet, v), style = MaterialTheme.typography.titleSmall)
                            Text(refName(v.r1, v.c1) + if (v.r1 != v.r2 || v.c1 != v.c2) ":" + refName(v.r2, v.c2) else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ExIconButton(onClick = { beforeChange(); sheet.validations.remove(v); onChanged() }) { Icon(Icons.Rounded.Delete, stringResource(R.string.dv_delete)) }
                    }
                }
            }
        }
    }
}
