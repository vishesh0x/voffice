package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.office.Sheet
import `in`.visheshraghuvanshi.voffice.office.colName

/**
 * The values of column [col] under the filter's header, each with how often it appears and a tick: ticked values stay shown.
 * Ticking everything takes the column out of the filter.
 */
@Composable
fun FilterSheet(s: Sheet, col: Int, onChange: () -> Unit, onDismiss: () -> Unit) {
    val f = s.filter ?: return
    // Distinct shown texts below the header, numbers in numeric order, then text; empty cells last.
    val counts = remember(col) {
        val m = LinkedHashMap<String, Int>()
        for (r in f.row + 1 until s.rows) { val v = s.shown(r, col); m[v] = (m[v] ?: 0) + 1 }
        m.entries.sortedWith(compareBy({ it.key.isEmpty() }, { it.key.replace(",", "").toDoubleOrNull() == null }, { it.key.replace(",", "").toDoubleOrNull() ?: 0.0 }, { it.key.lowercase() }))
    }
    val picked = remember(col) { mutableStateListOf<String>().also { l -> l.addAll(f.cols[col] ?: counts.map { it.key }) } }
    fun apply() {
        val all = counts.all { it.key in picked }
        s.filter = f.copy(cols = if (all) f.cols - col else f.cols + (col to picked.toSet())); onChange()
    }
    ModalBottomSheet(onDismissRequest = { apply(); onDismiss() }) {
        LazyColumn(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.filter_column, (s.shown(f.row, col).ifBlank { colName(col) })), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    ExTextButton(onClick = { picked.clear(); picked.addAll(counts.map { it.key }) }) { Text(stringResource(R.string.select_all)) }
                    ExTextButton(onClick = { picked.clear() }) { Text(stringResource(R.string.clear)) }
                }
            }
            items(counts, key = { it.key }) { (v, n) ->
                val on = v in picked
                Row(Modifier.fillMaxWidth().clickable { if (on) picked.remove(v) else picked.add(v) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, { if (it) picked.add(v) else picked.remove(v) })
                    Text(v.ifEmpty { stringResource(R.string.empty_cells) }, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text("$n", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { ExButton(onClick = { apply(); onDismiss() }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(stringResource(R.string.apply)) } }
        }
    }
}
