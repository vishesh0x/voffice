package `in`.visheshraghuvanshi.documents.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.documents.core.*
import `in`.visheshraghuvanshi.documents.office.*
import `in`.visheshraghuvanshi.documents.ui.theme.Mono
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.documents.R
import androidx.compose.ui.text.drawText

private val ChartColors = listOf(0xFF4F7CAC, 0xFFE07A5F, 0xFF81B29A, 0xFFF2CC8F, 0xFF9B72AA, 0xFF5C6B73).map { Color(it) }

/** Parses "A1:C9" (any corner order) into a normalised range, or null. */
fun parseRange(t: String): List<Int>? {
    val p = t.trim().split(':'); if (p.size != 2) return null
    val a = parseRef(p[0].trim()) ?: return null; val b = parseRef(p[1].trim()) ?: return null
    return listOf(minOf(a.first, b.first), minOf(a.second, b.second), maxOf(a.first, b.first), maxOf(a.second, b.second))
}

/** Draws a column, line or pie chart from [data]. */
@Composable
fun ChartCanvas(type: Int, data: ChartData, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val axis = MaterialTheme.colorScheme.outline
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(200.dp)) {
            val n = data.categories.size
            if (n == 0 || data.series.isEmpty()) return@Canvas
            if (type == 2) {
                val vals = data.series.first().second.map { kotlin.math.abs(it) }; val total = vals.sum()
                if (total <= 0.0) return@Canvas
                val d = minOf(size.width, size.height) - 8f; var start = -90f
                vals.forEachIndexed { i, v ->
                    val sweep = (v / total * 360.0).toFloat()
                    drawArc(ChartColors[i % ChartColors.size], start, sweep, true, Offset((size.width - d) / 2, 4f), Size(d, d)); start += sweep
                }
                return@Canvas
            }
            val all = data.series.flatMap { it.second }
            val top = maxOf(all.maxOrNull() ?: 0.0, 0.0); val bottom = minOf(all.minOrNull() ?: 0.0, 0.0)
            val span = (top - bottom).let { if (it == 0.0) 1.0 else it }
            val left = 6f; val right = size.width - 6f; val upper = 8f; val lower = size.height - 22f
            fun y(v: Double) = (lower - (v - bottom) / span * (lower - upper)).toFloat()
            drawLine(axis, Offset(left, y(0.0)), Offset(right, y(0.0)), 1.5f)
            val gw = (right - left) / n
            data.series.forEachIndexed { si, (_, vals) ->
                val color = ChartColors[si % ChartColors.size]
                if (type == 0) {
                    val bw = gw * 0.8f / data.series.size
                    vals.forEachIndexed { i, v ->
                        val x = left + i * gw + gw * 0.1f + si * bw
                        drawRect(color, Offset(x, minOf(y(v), y(0.0))), Size(bw, kotlin.math.abs(y(v) - y(0.0)).coerceAtLeast(1f)))
                    }
                } else {
                    val path = Path()
                    vals.forEachIndexed { i, v -> val x = left + i * gw + gw / 2; if (i == 0) path.moveTo(x, y(v)) else path.lineTo(x, y(v)) }
                    drawPath(path, color, style = Stroke(3f))
                    vals.forEachIndexed { i, v -> drawCircle(color, 4f, Offset(left + i * gw + gw / 2, y(v))) }
                }
            }
            if (n <= 12) data.categories.forEachIndexed { i, t ->
                val l = measurer.measure(t, TextStyle(fontSize = 10.sp, color = label), overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = gw.toInt().coerceAtLeast(1)))
                drawText(l, topLeft = Offset(left + i * gw + (gw - l.size.width) / 2, size.height - 18f))
            }
        }
        val names = if (type == 2) data.categories else data.series.map { it.first }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            names.take(12).forEachIndexed { i, nm ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(ChartColors[i % ChartColors.size]))
                    Text(" " + nm, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Lists the sheet's charts and lets you add one from a cell range. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartsSheet(sheet: Sheet, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var range by remember { mutableStateOf(if (sheet.rows > 0 && sheet.cols > 0) "A1:${refName(sheet.rows - 1, sheet.cols - 1)}" else "A1:B5") }
    var type by remember { mutableIntStateOf(0) }
    var header by remember { mutableStateOf(sheet.value(0, 0) is String && sheet.raw(0, 0).isNotEmpty()) }
    var title by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Text(stringResource(R.string.charts), style = MaterialTheme.typography.titleLarge) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(range, { range = it; error = null }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.data_range)) }, isError = error != null,
                        supportingText = { Text(error ?: stringResource(R.string.range_hint)) })
                    ConnectedChoice(listOf(stringResource(R.string.column), stringResource(R.string.line), stringResource(R.string.pie)), type, { type = it })
                    Row(verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.first_row_holds_names), Modifier.weight(1f)); Switch(header, { header = it }) }
                    OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.title_optional)) })
                    ExButton(onClick = {
                        val r = parseRange(range)
                        if (r == null) error = ctx.getString(R.string.use_a_range)
                        else if (r[2] - r[0] < (if (header) 1 else 0)) error = ctx.getString(R.string.range_needs_data)
                        else { sheet.charts.add(ChartSpec(type, r[0], r[1], r[2], r[3], header, title.trim())); onChanged(); title = "" }
                    }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.add_chart)) }
                }
            }
            itemsIndexed(sheet.charts.toList()) { i, spec ->
                Surface(shape = MaterialTheme.shapes.largeIncreased, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(spec.title.ifBlank { listOf(stringResource(R.string.column_chart), stringResource(R.string.line_chart), stringResource(R.string.pie_chart))[spec.type] }, style = MaterialTheme.typography.titleSmall)
                                Text(spec.range, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { sheet.charts.remove(spec); onChanged() }) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete_chart)) }
                        }
                        ChartCanvas(spec.type, sheet.chartData(spec))
                    }
                }
            }
        }
    }
}
