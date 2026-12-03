package `in`.visheshraghuvanshi.voffice.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import `in`.visheshraghuvanshi.voffice.R
import `in`.visheshraghuvanshi.voffice.ui.theme.LocalKindColors
import `in`.visheshraghuvanshi.voffice.ui.theme.Tone

/**
 * First-run intro, four pages: the suite, the PDF workshop, the scanner (with the only permission the app asks for) and the
 * offline promise. Each page has a stage tinted in its own colour; the stage colour cross-fades as the pages move.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val win = LocalWin.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val k = LocalKindColors.current
    val brand = Tone(cs.primary, cs.onPrimary, cs.primaryContainer, cs.onPrimaryContainer)
    val titles = listOf(R.string.onb_title_1, R.string.onb_title_2, R.string.onb_title_3, R.string.onb_title_4)
    val bodies = listOf(R.string.onb_body_1, R.string.onb_body_2, R.string.onb_body_3, R.string.onb_body_4)
    val tones = listOf(brand, k.pdf, k.image, k.sheet)
    val pager = rememberPagerState { titles.size }
    var cam by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cam = it }
    val last = pager.currentPage == titles.lastIndex
    val accent by animateColorAsState(tones[pager.currentPage].color, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "accent")

    Surface(Modifier.fillMaxSize(), color = cs.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                BrandMark(32.dp)
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLargeEmphasized, modifier = Modifier.padding(start = 10.dp).weight(1f))
                if (!last) ExTextButton(onClick = onDone) { Text(stringResource(R.string.skip)) }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { i ->
                val tone = tones[i]
                val stage: @Composable (Modifier) -> Unit = { m ->
                    Box(m.clip(RoundedCornerShape(36.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).background(tone.color.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                        // Parallax: the illustration moves slower than its page and turns slightly as the page is dragged.
                        val reduce = LocalReducedMotion.current
                        Box(Modifier.graphicsLayer {
                            if (reduce) return@graphicsLayer
                            val o = pager.getOffsetDistanceInPages(i).coerceIn(-1f, 1f)
                            translationX = o * size.width * 0.35f; rotationZ = o * -10f
                            val k = 1f - kotlin.math.abs(o) * 0.15f; scaleX = k; scaleY = k; alpha = 1f - kotlin.math.abs(o) * 0.5f
                        }, contentAlignment = Alignment.Center) {
                        when (i) {
                            0 -> FannedFiles(if (win.compact) 1f else 1.3f)
                            1 -> Orbit(Icons.Rounded.PictureAsPdf, tone, MaterialShapes.Cookie9Sided, listOf(Icons.AutoMirrored.Rounded.CallMerge, Icons.Rounded.Draw, Icons.Rounded.Lock))
                            2 -> Orbit(Icons.Rounded.DocumentScanner, tone, MaterialShapes.SoftBurst, listOf(Icons.Rounded.Crop, Icons.Rounded.AutoFixHigh, Icons.Rounded.TextFields))
                            else -> Orbit(Icons.Rounded.CloudOff, tone, MaterialShapes.Clover4Leaf, listOf(Icons.Rounded.Shield, Icons.Rounded.PhoneAndroid, Icons.Rounded.Folder))
                        }
                        }
                    }
                }
                val text: @Composable (Modifier) -> Unit = { m ->
                    Column(m.widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(titles[i]), style = MaterialTheme.typography.displaySmallEmphasized, modifier = Modifier.semantics { heading() })
                        Text(stringResource(bodies[i]), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
                        if (i == 2) {
                            Spacer(Modifier.height(4.dp))
                            if (cam) AssistChip(onClick = {}, label = { Text(stringResource(R.string.camera_allowed)) }, leadingIcon = { Icon(Icons.Rounded.CheckCircle, null) })
                            else ExTonalButton(onClick = { perm.launch(Manifest.permission.CAMERA) }) { Icon(Icons.Rounded.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.allow_camera)) }
                            Text(stringResource(R.string.only_used_when_you_open), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
                if (win.compact) Column(Modifier.fillMaxSize().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    stage(Modifier.fillMaxWidth().weight(1f).heightIn(min = 200.dp)); text(Modifier.padding(horizontal = 4.dp))
                } else Row(Modifier.fillMaxSize().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    stage(Modifier.weight(1f).fillMaxHeight()); text(Modifier.weight(1f))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(titles.size) { i ->
                        val on = i == pager.currentPage
                        val w by animateDpAsState(if (on) 32.dp else 8.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "dot")
                        Box(Modifier.height(8.dp).width(w).clip(CircleShape).background(if (on) accent else cs.outlineVariant))
                    }
                }
                Button(onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.heightIn(min = 56.dp), contentPadding = PaddingValues(horizontal = 28.dp)) {
                    Text(stringResource(if (last) R.string.get_started else R.string.next), style = MaterialTheme.typography.titleMediumEmphasized)
                    Spacer(Modifier.width(8.dp)); Icon(if (last) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward, null)
                }
            }
        }
    }
}

/** Page one: a document, a sheet and a deck fanned out like cards, with the Voffice mark in front. */
@Composable
private fun FannedFiles(scale: Float) {
    val k = LocalKindColors.current
    Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }, contentAlignment = Alignment.Center) {
        MiniFile(k.sheet, Icons.Rounded.TableChart, Modifier.offset((-72).dp, 8.dp).rotate(-14f))
        MiniFile(k.slides, Icons.Rounded.Slideshow, Modifier.offset(72.dp, 8.dp).rotate(14f))
        MiniFile(k.doc, Icons.Rounded.Description, Modifier.offset(y = (-10).dp))
        BrandMark(64.dp, Modifier.offset(y = 74.dp))
    }
}

@Composable
private fun MiniFile(tone: Tone, icon: ImageVector, modifier: Modifier) {
    Surface(modifier.size(112.dp, 142.dp), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 6.dp) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(tone.container), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(20.dp), tint = tone.onContainer)
            }
            Spacer(Modifier.height(2.dp))
            listOf(1f, 0.8f, 0.92f, 0.6f).forEach { f -> Box(Modifier.fillMaxWidth(f).height(6.dp).clip(CircleShape).background(tone.color.copy(alpha = 0.22f))) }
        }
    }
}

/** A large shaped badge with three small satellites: the feature and three things it does. */
@Composable
private fun Orbit(icon: ImageVector, tone: Tone, shape: androidx.graphics.shapes.RoundedPolygon, satellites: List<ImageVector>, size: Dp = 156.dp) {
    Box(contentAlignment = Alignment.Center) {
        ShapeBadge(icon, tone.color, tone.onColor, shape.toShape(), size)
        val spots = listOf(Pair(-1f, -0.8f), Pair(1.05f, -0.35f), Pair(-0.7f, 1f))
        satellites.zip(spots).forEach { (ic, s) ->
            Surface(Modifier.offset(size * 0.62f * s.first, size * 0.62f * s.second).size(52.dp), shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = tone.color, shadowElevation = 4.dp) {
                Box(contentAlignment = Alignment.Center) { Icon(ic, null, Modifier.size(24.dp)) }
            }
        }
    }
}
