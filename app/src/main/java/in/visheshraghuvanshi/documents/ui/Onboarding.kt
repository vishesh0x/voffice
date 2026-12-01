package `in`.visheshraghuvanshi.documents.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import `in`.visheshraghuvanshi.documents.ui.theme.LocalExtras
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.documents.R

private data class Page(val icon: ImageVector, val title: String, val body: String, val shape: Int)

/** First-run intro: what the app does, the (only) camera permission, and the offline promise. */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val win = LocalWin.current
    val scope = rememberCoroutineScope()
    val x = LocalExtras.current
    val cs = MaterialTheme.colorScheme
    val pages = listOf(
        Page(Icons.Rounded.AutoStories, "All your documents,\nin one calm place", "PDFs, Word files, slides and spreadsheets open, edit and save right here.", 0),
        Page(Icons.Rounded.Handyman, "A full PDF workshop", "Read, search, organize pages, draw & sign, merge, split, compress and protect — no upload, no account.", 1),
        Page(Icons.Rounded.DocumentScanner, "Scan anything", "Turn paper into clean PDFs with edge crop, filters and text recognition that all run on this device.", 2),
        Page(Icons.Rounded.CloudOff, "Offline by design", "This app has no internet permission. You choose each file through the system picker, so it never needs storage access either.", 3),
    )
    val bg = listOf(cs.primaryContainer, cs.tertiaryContainer, x.lime, cs.secondaryContainer)
    val fg = listOf(cs.onPrimaryContainer, cs.onTertiaryContainer, x.onLime, cs.onSecondaryContainer)
    val shapes = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst, MaterialShapes.Flower)
    val pager = rememberPagerState { pages.size }
    var cam by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cam = it }
    val last = pager.currentPage == pages.lastIndex

    Surface(Modifier.fillMaxSize(), color = cs.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (!last) ExTextButton(onClick = onDone) { Text(stringResource(R.string.skip)) }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { i ->
                val pg = pages[i]
                val body: @Composable () -> Unit = {
                    Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = if (win.compact) Alignment.CenterHorizontally else Alignment.Start, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(pg.title, style = MaterialTheme.typography.displaySmall, textAlign = if (win.compact) TextAlign.Center else TextAlign.Start)
                        Text(pg.body, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, textAlign = if (win.compact) TextAlign.Center else TextAlign.Start)
                        if (i == 2) {
                            if (cam) AssistChip(onClick = {}, label = { Text(stringResource(R.string.camera_allowed)) }, leadingIcon = { Icon(Icons.Rounded.CheckCircle, null) })
                            else ExTonalButton(onClick = { perm.launch(Manifest.permission.CAMERA) }) { Icon(Icons.Rounded.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.allow_camera)) }
                            Text(stringResource(R.string.only_used_when_you_open), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
                val art: @Composable () -> Unit = { ShapeBadge(pg.icon, bg[i], fg[i], shapes[i].toShape(), if (win.compact) 168.dp else 260.dp) }
                if (win.compact) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterVertically)) { art(); body() }
                else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(48.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) { art(); body() }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(pages.size) { i ->
                        val on = i == pager.currentPage
                        val w by animateDpAsState(if (on) 28.dp else 8.dp, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.Dp>(), label = "dot")
                        val c by animateColorAsState(if (on) cs.primary else cs.outlineVariant, animationSpec = MaterialTheme.motionScheme.fastEffectsSpec<Color>(), label = "dotc")
                        Box(Modifier.height(8.dp).width(w).clip(CircleShape).background(c))
                    }
                }
                Button(onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, shapes = ButtonDefaults.shapes(), colors = ButtonDefaults.buttonColors(containerColor = cs.inverseSurface, contentColor = cs.inverseOnSurface), modifier = Modifier.heightIn(min = 56.dp)) {
                    Text(if (last) "Get started" else "Next"); Spacer(Modifier.width(8.dp)); Icon(if (last) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.NavigateNext, null)
                }
            }
        }
    }
}
