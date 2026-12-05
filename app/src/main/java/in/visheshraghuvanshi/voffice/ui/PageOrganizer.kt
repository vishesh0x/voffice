package `in`.visheshraghuvanshi.voffice.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.visheshraghuvanshi.voffice.core.*
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R

/** Pages like cards on a table : select, rotate, delete, duplicate, move, insert blank. */
@Composable
fun PageOrganizerScreen(uri: Uri, onBack: () -> Unit, onSaved: (Uri) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val win = LocalWin.current
    var src by remember { mutableStateOf<PdfSource?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val pages = remember { mutableStateListOf<PageEdit>() }
    var selected by remember { mutableStateOf(setOf<Int>()) }
    var saving by remember { mutableStateOf(false) }
    val history = remember { mutableStateListOf<List<PageEdit>>() }

    LaunchedEffect(uri) {
        try {
            val s = withContext(Dispatchers.IO) { PdfSource.open(ctx, uri) }
            src = s; pages.clear(); pages.addAll((0 until s.pageCount).map { PageEdit(it) })
        } catch (e: PasswordRequired) { error = "This PDF is protected. Unlock it first from Tools." } catch (e: Throwable) { error = e.message }
    }
    DisposableEffect(Unit) { onDispose { src?.close() } }
    // Insert pages from another PDF: the two files are merged into a working copy, so the pages already arranged keep their
    // numbers and the new file's pages follow them; they go in after the selection (or at the end).
    var adding by remember { mutableStateOf(false) }
    val pickPdf = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { other ->
        val cur = src ?: return@rememberLauncherForActivityResult
        if (other != null) scope.launch {
            adding = true
            val r = withContext(Dispatchers.IO) { runCatching {
                val merged = PdfOps.merge(ctx, listOf(cur.effectiveUri, other), java.io.File.createTempFile("organize", ".pdf", ctx.cacheDir))
                PdfSource.open(ctx, Uri.fromFile(merged))
            } }
            adding = false
            r.onSuccess { s2 ->
                val at = (selected.maxOrNull() ?: pages.lastIndex) + 1; val n = cur.pageCount
                history.add(pages.toList()); pages.addAll(at, (n until s2.pageCount).map { PageEdit(it) })
                src = s2; cur.close(); selected = (at until at + s2.pageCount - n).toSet()
            }.onFailure { error = it.message }
        }
    }

    fun edit(block: (MutableList<PageEdit>) -> Unit) { history.add(pages.toList()); val l = pages.toMutableList(); block(l); pages.clear(); pages.addAll(l) }
    val sel = selected.sorted()
    val dirty = history.isNotEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (sel.isEmpty()) stringResource(R.string.organize_pages) else stringResource(R.string.n_selected, sel.size), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { ExIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    ExIconButton(onClick = { selected = if (selected.size == pages.size) emptySet() else pages.indices.toSet() }) { Icon(Icons.Rounded.SelectAll, if (selected.size == pages.size) stringResource(R.string.clear_selection) else stringResource(R.string.select_all)) }
                    ExIconButton(onClick = { pages.clear(); pages.addAll(history.removeAt(history.lastIndex)); selected = emptySet() }, enabled = dirty) { Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.undo)) }
                    ExButton(enabled = dirty && !saving && pages.isNotEmpty(), modifier = Modifier.padding(end = 8.dp), onClick = {
                        scope.launch {
                            saving = true
                            val out = withContext(Dispatchers.IO) {
                                runCatching { ctx.publish(PdfOps.organize(ctx, src!!.effectiveUri, pages.toList(), uniqueFile(ctx.libraryDir(), ctx.queryMeta(uri).name.substringBeforeLast('.') + " (organized).pdf"))) }
                            }
                            saving = false
                            out.onSuccess { onSaved(it) }.onFailure { error = it.message }
                        }
                    }) { Text(if (saving) stringResource(R.string.saving) else stringResource(R.string.save)) }
                },
            )
        },
        bottomBar = {
            val some = sel.isNotEmpty()
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
                HorizontalFloatingToolbar(expanded = true, shape = `in`.visheshraghuvanshi.voffice.ui.theme.LocalControls.current.toolbar,
                    leadingContent = {
                        IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.move_earlier), some && sel.first() > 0) {
                            edit { l -> sel.forEach { val p = l.removeAt(it); l.add(it - 1, p) } }; selected = sel.map { it - 1 }.toSet() }
                        IconBtn(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.move_later), some && sel.last() < pages.lastIndex) {
                            edit { l -> sel.reversed().forEach { val p = l.removeAt(it); l.add(it + 1, p) } }; selected = sel.map { it + 1 }.toSet() }
                    },
                    trailingContent = {
                        IconBtn(Icons.Rounded.Delete, stringResource(R.string.delete), some && sel.size < pages.size) { edit { l -> sel.reversed().forEach { l.removeAt(it) } }; selected = emptySet() }
                    },
                    content = {
                        IconBtn(Icons.AutoMirrored.Rounded.RotateLeft, stringResource(R.string.rotate_left), some) { edit { l -> sel.forEach { l[it] = l[it].copy(rotation = (l[it].rotation + 270) % 360) } } }
                        IconBtn(Icons.AutoMirrored.Rounded.RotateRight, stringResource(R.string.rotate_right), some) { edit { l -> sel.forEach { l[it] = l[it].copy(rotation = (l[it].rotation + 90) % 360) } } }
                        IconBtn(Icons.Rounded.ContentCopy, stringResource(R.string.duplicate), some) { edit { l -> sel.reversed().forEach { l.add(it + 1, l[it]) } }; selected = emptySet() }
                        IconBtn(Icons.Rounded.PostAdd, stringResource(R.string.insert_pages_from_pdf), !adding && src != null) { pickPdf.launch(arrayOf("application/pdf")) }
                        IconBtn(Icons.AutoMirrored.Rounded.NoteAdd, stringResource(R.string.insert_blank_page_after), true) { edit { l -> l.add((sel.lastOrNull() ?: l.lastIndex) + 1, PageEdit(-1)) }; selected = emptySet() }
                    })
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val s = src
            when {
                error != null -> EmptyState(Icons.Rounded.ErrorOutline, stringResource(R.string.cant_organize), error!!, Modifier.align(Alignment.Center))
                s == null -> LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp))
                else -> LazyVerticalGrid(GridCells.Adaptive(if (win.compact) 104.dp else 140.dp), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(pages.toList()) { idx, e ->
                        val bmp by produceState<Bitmap?>(null, s, e.src) { value = if (e.src < 0) null else withContext(Dispatchers.IO) { runCatching { s.render(e.src, 260) }.getOrNull() } }
                        val on = idx in selected
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClickLabel = stringResource(R.string.select_page, idx + 1)) { selected = if (on) selected - idx else selected + idx }) {
                            Box(Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(10.dp)).background(Color.White)
                                .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                bmp?.let { Image(it.asImageBitmap(), stringResource(R.string.page_n, idx + 1), Modifier.fillMaxSize().rotate(e.rotation.toFloat()), contentScale = ContentScale.Fit) }
                                if (e.src < 0) Text(stringResource(R.string.blank), color = Color.Gray)
                                if (on) Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
                            }
                            Text("${idx + 1}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IconBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, enabled: Boolean, onClick: () -> Unit) {
    ExIconButton(onClick = onClick, enabled = enabled) { Icon(icon, desc) }
}
