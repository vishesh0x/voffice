package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import `in`.visheshraghuvanshi.voffice.core.*
import `in`.visheshraghuvanshi.voffice.prefs
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by ctx.prefs.settings.collectAsState(Settings())
    val desktop = remember { Device.isDesktop(ctx) }
    val scanOn = !desktop || s.scanOnDesktop
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(Modifier.nestedScroll(scroll.nestedScrollConnection), topBar = {
        LargeFlexibleTopAppBar(title = { Text(stringResource(R.string.settings)) },
            subtitle = { Text(stringResource(R.string.appearance_reading_and_storage)) }, scrollBehavior = scroll,
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background, scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer))
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 680.dp).verticalScroll(rememberScrollState()).padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = if (LocalWin.current.compact) PillClearance else 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Who we are: the mark, the version and the offline promise, quietly on paper.
                HairCard {
                    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        BrandMark(48.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(aboutLine(), style = MaterialTheme.typography.headlineSmall)
                            Text(stringResource(R.string.this_app_has_no_internet), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            // The app has no internet permission: this only hands the address to a browser, if there is one.
                            ExOutlinedButton({ runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(SOURCE_URL))) } }, Modifier.padding(top = 8.dp)) {
                                Icon(Icons.Rounded.Code, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.source_code))
                            }
                        }
                    }
                }
                HairCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardTitle(Icons.Rounded.Palette, stringResource(R.string.appearance))
                    Text(stringResource(R.string.look), style = MaterialTheme.typography.titleSmall)
                    LookPicker(s.look) { id -> scope.launch { ctx.prefs.setLook(id) } }
                    ConnectedChoice(listOf(stringResource(R.string.theme_system), stringResource(R.string.theme_light), stringResource(R.string.theme_dark), "AMOLED"), s.theme.ordinal, { scope.launch { ctx.prefs.setTheme(ThemeMode.entries[it]) } })
                    when (s.theme) { ThemeMode.AMOLED -> stringResource(R.string.amoled_hint); ThemeMode.SYSTEM -> stringResource(R.string.theme_system_hint); else -> null }
                        ?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (Build.VERSION.SDK_INT >= 31) SwitchRow(stringResource(R.string.material_you_colours), stringResource(R.string.material_you_hint), s.dynamic) { scope.launch { ctx.prefs.setDynamic(it) } }
                } }
                HairCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardTitle(Icons.Rounded.AutoStories, stringResource(R.string.reading))
                    Text(stringResource(R.string.page_appearance), style = MaterialTheme.typography.titleSmall)
                    ConnectedChoice(PageModes.map { stringResource(it) }, s.pageMode, { scope.launch { ctx.prefs.setPageMode(it) } })
                    Text(stringResource(R.string.pages_always_open_exactly_as), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SwitchRow(stringResource(R.string.keep_screen_on), null, s.keepAwake) { scope.launch { ctx.prefs.setAwake(it) } }
                } }
                if (OCR_AVAILABLE) HairCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardTitle(Icons.Rounded.TextFields, stringResource(R.string.text_recognition))
                    ConnectedChoice(listOf(stringResource(R.string.latin), "देवनागरी", "中文", "日本語", "한국어"), s.ocrScript.ordinal, { scope.launch { ctx.prefs.setOcrScript(OcrScript.entries[it]) } })
                    Text(stringResource(R.string.ocr_script_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
                if (scanOn) HairCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardTitle(Icons.Rounded.DocumentScanner, stringResource(R.string.scan_quality_title))
                    ConnectedChoice(listOf(stringResource(R.string.quality_standard), stringResource(R.string.quality_high), stringResource(R.string.quality_maximum)), s.scanQuality, { scope.launch { ctx.prefs.setScanQuality(it) } })
                    Text(stringResource(R.string.scan_quality_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
                if (desktop) HairCard { Column(Modifier.padding(16.dp)) {
                    SwitchRow(stringResource(R.string.scan_on_computer), stringResource(R.string.scan_on_computer_hint), s.scanOnDesktop) { scope.launch { ctx.prefs.setScanOnDesktop(it) } }
                } }
                if (android.os.Build.VERSION.SDK_INT >= 33) ExOutlinedButton(onClick = { runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_LOCALE_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null))) } }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Language, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.language))
                }
                ExOutlinedButton(onClick = { scope.launch { ctx.prefs.setOnboarded(false) } }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Replay, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.replay_the_intro)) }
                HairCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CardTitle(Icons.Rounded.FolderOpen, stringResource(R.string.where_files_are_saved))
                    Text(stringResource(R.string.storage_location_info, APP_FOLDER), style = MaterialTheme.typography.bodyMedium)
                } }
                HairCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CardTitle(Icons.Rounded.Keyboard, stringResource(R.string.keyboard_shortcuts))
                    listOf("Ctrl + O" to stringResource(R.string.open_a_file), "Ctrl + S" to stringResource(R.string.shortcut_save), "Ctrl + F" to stringResource(R.string.shortcut_find), "Ctrl + B / I / U" to stringResource(R.string.shortcut_format),
                        "Ctrl + Z" to stringResource(R.string.shortcut_undo), "← → PgUp PgDn" to stringResource(R.string.shortcut_turn_pages), "Esc" to stringResource(R.string.shortcut_leave)).forEach { (k, v) ->
                        Row { Text(k, Modifier.width(150.dp), style = MaterialTheme.typography.labelLarge); Text(v, style = MaterialTheme.typography.bodyMedium) } }
                } }
            }
        }
    }
}

/** Card heading: the section icon in plain ink, then the title. */
@Composable
private fun CardTitle(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.semantics { heading() }) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SwitchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleSmall); sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        BoxSwitch(checked, onChange)
    }
}

/** Where the source lives (Apache-2.0). */
private const val SOURCE_URL = "https://github.com/vishesh0x/voffice"

/** "Voffice 2.0.0": the name and the installed version, read from the app itself. */
@Composable
private fun aboutLine(): String {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
    return stringResource(R.string.app_name) + " " + version
}


/** Every theme in the registry as a small preview (its own type, button and card corners); a new AppThemes entry shows up here. */
@Composable
private fun LookPicker(current: String?, onPick: (String) -> Unit) {
    val sel = `in`.visheshraghuvanshi.voffice.ui.theme.AppThemes.byId(current).id
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        `in`.visheshraghuvanshi.voffice.ui.theme.AppThemes.all.forEach { t ->
            val on = t.id == sel
            val card = t.shapes.large
            Column(Modifier.width(132.dp).clip(card).border(if (on) 2.dp else 1.dp, if (on) cs.primary else cs.outlineVariant, card)
                .selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) { onPick(t.id) }.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Aa", style = t.type.headlineSmall, color = cs.onSurface)
                Box(Modifier.height(24.dp).fillMaxWidth().clip(t.controls.button).background(cs.primary), contentAlignment = Alignment.Center) {
                    Text(stringResource(t.name), style = t.type.labelMedium, color = cs.onPrimary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(cs.primary, cs.tertiary, cs.outlineVariant).forEach { Box(Modifier.size(14.dp).clip(t.controls.swatch).background(it)) }
                }
            }
        }
    }
}
