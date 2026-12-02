package `in`.visheshraghuvanshi.voffice.ui

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
                HairCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.appearance), style = MaterialTheme.typography.titleLarge)
                    ConnectedChoice(listOf(stringResource(R.string.theme_system), stringResource(R.string.theme_light), stringResource(R.string.theme_dark), "AMOLED"), s.theme.ordinal, { scope.launch { ctx.prefs.setTheme(ThemeMode.entries[it]) } })
                    Text(when (s.theme) { ThemeMode.AMOLED -> stringResource(R.string.amoled_hint); ThemeMode.SYSTEM -> stringResource(R.string.theme_system_hint); else -> "" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (Build.VERSION.SDK_INT >= 31) SwitchRow(stringResource(R.string.material_you_colours), stringResource(R.string.material_you_hint), s.dynamic) { scope.launch { ctx.prefs.setDynamic(it) } }
                } }
                HairCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.reading), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.page_appearance), style = MaterialTheme.typography.titleSmall)
                    ConnectedChoice(PageModes.map { stringResource(it) }, s.pageMode, { scope.launch { ctx.prefs.setPageMode(it) } })
                    Text(stringResource(R.string.pages_always_open_exactly_as), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SwitchRow(stringResource(R.string.keep_screen_on), null, s.keepAwake) { scope.launch { ctx.prefs.setAwake(it) } }
                } }
                if (OCR_AVAILABLE) HairCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.text_recognition), style = MaterialTheme.typography.titleLarge)
                    ConnectedChoice(listOf(stringResource(R.string.latin), "देवनागरी", "中文", "日本語", "한국어"), s.ocrScript.ordinal, { scope.launch { ctx.prefs.setOcrScript(OcrScript.entries[it]) } })
                    Text(stringResource(R.string.ocr_script_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
                if (scanOn) HairCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.scan_quality_title), style = MaterialTheme.typography.titleLarge)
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Icon(Icons.Rounded.FolderOpen, null); Text(stringResource(R.string.where_files_are_saved), style = MaterialTheme.typography.titleLarge) }
                    Text(stringResource(R.string.storage_location_info, APP_FOLDER), style = MaterialTheme.typography.bodyMedium)
                } }
                HairCard(container = LocalExtrasContainer()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Icon(Icons.Rounded.CloudOff, null); Text(stringResource(R.string.fully_offline), style = MaterialTheme.typography.titleLarge) }
                    Text(stringResource(R.string.this_app_has_no_internet), style = MaterialTheme.typography.bodyMedium)
                } }
                HairCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.keyboard_shortcuts), style = MaterialTheme.typography.titleLarge)
                    listOf("Ctrl + O" to stringResource(R.string.open_a_file), "Ctrl + S" to stringResource(R.string.shortcut_save), "Ctrl + F" to stringResource(R.string.shortcut_find), "Ctrl + B / I / U" to stringResource(R.string.shortcut_format),
                        "Ctrl + Z" to stringResource(R.string.shortcut_undo), "← → PgUp PgDn" to stringResource(R.string.shortcut_turn_pages), "Esc" to stringResource(R.string.shortcut_leave)).forEach { (k, v) ->
                        Row { Text(k, Modifier.width(150.dp), style = MaterialTheme.typography.labelLarge); Text(v, style = MaterialTheme.typography.bodyMedium) } }
                } }
                Text(aboutLine(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp))
            }
        }
    }
}

@Composable private fun LocalExtrasContainer() = MaterialTheme.colorScheme.secondaryContainer

@Composable
private fun SwitchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleSmall); sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        Switch(checked, onChange)
    }
}

/** "VOffice 1.1.0 · in.visheshraghuvanshi.voffice": the name, the installed version and the package, read from the app itself. */
@Composable
private fun aboutLine(): String {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
    return stringResource(R.string.app_name) + " " + version + " · " + ctx.packageName
}
