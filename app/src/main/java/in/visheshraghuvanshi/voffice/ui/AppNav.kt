package `in`.visheshraghuvanshi.voffice.ui

import androidx.annotation.StringRes
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.key.*
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import `in`.visheshraghuvanshi.voffice.core.*
import `in`.visheshraghuvanshi.voffice.prefs
import androidx.compose.ui.res.stringResource
import `in`.visheshraghuvanshi.voffice.R

private fun enc(u: Uri) = Uri.encode(u.toString())

@Composable
fun AppNav(external: Uri?, onExternalConsumed: () -> Unit, note: String? = null, onNoteDismiss: () -> Unit = {}) {
    val ctx = LocalContext.current
    val win = LocalWin.current
    val reduce = rememberReducedMotion()
    val motion = MaterialTheme.motionScheme   // expressive springs: spatial for scale/position, effects for opacity
    val nav = rememberNavController()
    val scan: ScanViewModel = viewModel()
    val scope = rememberCoroutineScope()
    var showCreate by remember { mutableStateOf(false) }
    val settings by ctx.prefs.settings.collectAsState(`in`.visheshraghuvanshi.voffice.core.Settings())
    val scanEnabled = remember(settings.scanOnDesktop) { `in`.visheshraghuvanshi.voffice.core.Device.scanAvailable(ctx, settings) }

    fun routeFor(uri: Uri) = when (ctx.kindOf(uri)) {
        Kind.PDF -> "pdf?uri=${enc(uri)}"; Kind.DOC -> "word?uri=${enc(uri)}"
        Kind.SLIDES -> "deck?uri=${enc(uri)}"; Kind.SHEET -> "sheet?uri=${enc(uri)}"; Kind.IMAGE -> "image?uri=${enc(uri)}"
    }
    fun openDoc(uri: Uri) { nav.navigate(routeFor(uri)) }
    fun goTool(id: String, uri: Uri?) {
        nav.navigate(when (id) {
            "organize" -> "organize?uri=${enc(uri!!)}"; "annotate" -> "annotate?uri=${enc(uri!!)}"; "form" -> "form?uri=${enc(uri!!)}"; "redact" -> "redact?uri=${enc(uri!!)}"
            else -> "tool/$id?uri=${uri?.let { enc(it) } ?: ""}"
        })
    }
    fun top(d: Dest) { nav.navigate(d.route) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = d != Dest.Scan } }
    fun scanImage(u: Uri) { scope.launch { withContext(Dispatchers.IO) { runCatching { scan.importImage(ctx, u) } }; nav.navigate("scanedit") } }
    fun opened(u: Uri) { nav.navigate(routeFor(u)) { popUpTo("home") } }

    LaunchedEffect(external) { external?.let { openDoc(it); onExternalConsumed() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { ctx.persistRead(u); openDoc(u) } }

    androidx.compose.runtime.CompositionLocalProvider(LocalScanEnabled provides scanEnabled, LocalReducedMotion provides reduce) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.isCtrlPressed && e.key == Key.O) { picker.launch(Kind.openMimes); true } else false
        }) {
            val entry by nav.currentBackStackEntryAsState()
            val route = entry?.destination?.route
            val shellDest = Dest.entries.firstOrNull { it.route == route && it != Dest.Scan }
            fun isTop(r: String?) = r == "home" || r == "tools" || r == "settings"
            val slide = motion.defaultEffectsSpec<IntOffset>(); val fade = motion.defaultEffectsSpec<Float>()
            val fastSlide = motion.fastEffectsSpec<IntOffset>(); val fastFade = motion.fastEffectsSpec<Float>()
            NavShell(shellDest, ::top, { showCreate = true }) {
            NavHost(nav, startDestination = "home", modifier = Modifier.fillMaxSize(),
                // Tabs cross-fade in place; opening a document or tool slides in from the side and pops back the other way.
                enterTransition = { if (reduce) EnterTransition.None else if (isTop(initialState.destination.route) && isTop(targetState.destination.route)) fadeIn(fade) + scaleIn(fade, initialScale = 0.97f) else slideInHorizontally(slide) { it / 6 } + fadeIn(fade) },
                exitTransition = { if (reduce) ExitTransition.None else if (isTop(initialState.destination.route) && isTop(targetState.destination.route)) fadeOut(fastFade) else slideOutHorizontally(fastSlide) { -it / 10 } + fadeOut(fastFade) },
                popEnterTransition = { if (reduce) EnterTransition.None else slideInHorizontally(slide) { -it / 10 } + fadeIn(fade) },
                popExitTransition = { if (reduce) ExitTransition.None else slideOutHorizontally(fastSlide) { it / 6 } + fadeOut(fastFade) }) {

                composable("home") {
                    HomeScreen(openDoc = ::openDoc, onScan = { top(Dest.Scan) }, onCreate = { showCreate = true },
                        onTools = { top(Dest.Tools) }, onConvert = { goTool("CONVERT", null) },
                        pane = { uri, close -> DocHost(uri, close, ::goTool, ::scanImage, nav) })
                }
                composable("tools") { ToolsScreen(onTool = ::goTool, onScan = { top(Dest.Scan) }) }
                composable("settings") { SettingsScreen() }

                val uriArg = listOf(navArgument("uri") { type = NavType.StringType; defaultValue = "" })
                composable("image?uri={uri}", uriArg) { b ->
                    val u = Uri.parse(b.arguments!!.getString("uri"))
                    ImageScreen(u, { nav.popBackStack() }, ::scanImage, { goTool("IMAGES_TO_PDF", it) })
                }
                composable("pdf?uri={uri}", uriArg) { b ->
                    PdfViewerScreen(Uri.parse(b.arguments!!.getString("uri")), { nav.popBackStack() }, ::goTool)
                }
                composable("word?uri={uri}", uriArg) { b ->
                    val a = b.arguments!!.getString("uri")!!
                    WordScreen(if (a == "new" || a.startsWith("template:")) null else Uri.parse(a), { nav.popBackStack() }, ::opened, template = a.removePrefix("template:").takeIf { a.startsWith("template:") })
                }
                composable("deck?uri={uri}", uriArg) { b ->
                    val a = b.arguments!!.getString("uri")!!
                    DeckScreen(if (a == "new" || a.startsWith("template:")) null else Uri.parse(a), { nav.popBackStack() }, template = a.removePrefix("template:").takeIf { a.startsWith("template:") })
                }
                composable("sheet?uri={uri}", uriArg) { b ->
                    val a = b.arguments!!.getString("uri")!!
                    SheetScreen(if (a == "new" || a.startsWith("template:")) null else Uri.parse(a), { nav.popBackStack() }, template = a.removePrefix("template:").takeIf { a.startsWith("template:") })
                }
                composable("templates/{kind}", listOf(navArgument("kind") { type = NavType.StringType })) { b ->
                    val kind = runCatching { Kind.valueOf(b.arguments!!.getString("kind")!!) }.getOrDefault(Kind.DOC)
                    TemplatesScreen(kind, { nav.popBackStack() }) { id ->
                        val route = when (kind) { Kind.SLIDES -> "deck"; Kind.SHEET -> "sheet"; else -> "word" }
                        nav.navigate("$route?uri=template:$id") { popUpTo("templates/{kind}") { inclusive = true } }
                    }
                }
                composable("organize?uri={uri}", uriArg) { b -> PageOrganizerScreen(Uri.parse(b.arguments!!.getString("uri")), { nav.popBackStack() }, ::opened) }
                composable("annotate?uri={uri}", uriArg) { b -> AnnotateScreen(Uri.parse(b.arguments!!.getString("uri")), { nav.popBackStack() }, ::opened) }
                composable("redact?uri={uri}", uriArg) { b -> RedactScreen(Uri.parse(b.arguments!!.getString("uri")), { nav.popBackStack() }, ::opened) }
                composable("form?uri={uri}", uriArg) { b -> FormScreen(Uri.parse(b.arguments!!.getString("uri")), { nav.popBackStack() }, ::opened) }
                composable("tool/{id}?uri={uri}", listOf(navArgument("id") { type = NavType.StringType }) + uriArg) { b ->
                    val tool = runCatching { Tool.valueOf(b.arguments!!.getString("id")!!) }.getOrDefault(Tool.MERGE)
                    val u = b.arguments!!.getString("uri")!!.ifEmpty { null }?.let { Uri.parse(it) }
                    ToolScreen(tool, u, { nav.popBackStack() }, ::opened)
                }
                composable("scan") { ScanScreen(scan, onBack = { nav.popBackStack() }, onReview = { nav.navigate("scanedit") }) }
                composable("scanedit") { ScanEditScreen(scan, onAddMore = { nav.popBackStack() }, onBack = { nav.popBackStack() }, onSaved = ::opened) }
            }
            }
        }
    }
    if (showCreate) CreateSheet(
        onDismiss = { showCreate = false },
        onOpen = { showCreate = false; picker.launch(Kind.openMimes) },
        onScan = { showCreate = false; top(Dest.Scan) },
        onNew = { k -> showCreate = false; nav.navigate("templates/${k.name}") },
        onImages = { showCreate = false; goTool("IMAGES_TO_PDF", null) })
    note?.let { n ->
        androidx.compose.material3.AlertDialog(onDismissRequest = onNoteDismiss, title = { androidx.compose.material3.Text(stringResource(R.string.continue_on_this_device)) },
            text = { androidx.compose.material3.Text(n) }, confirmButton = { androidx.compose.material3.TextButton(onClick = onNoteDismiss) { androidx.compose.material3.Text(stringResource(R.string.ok)) } })
    }
}

/** Renders the right editor/viewer for a file — used by the expanded list-detail pane. */
@Composable
private fun DocHost(uri: Uri, close: () -> Unit, onTool: (String, Uri?) -> Unit, onScanImage: (Uri) -> Unit, nav: NavHostController) {
    val ctx = LocalContext.current
    when (ctx.kindOf(uri)) {
        Kind.PDF -> PdfViewerScreen(uri, close, { id, u -> onTool(id, u) }, closeIcon = true)
        Kind.DOC -> WordScreen(uri, close, { u -> nav.navigate("word?uri=${enc(u)}") }, closeIcon = true)
        Kind.SLIDES -> DeckScreen(uri, close, closeIcon = true)
        Kind.SHEET -> SheetScreen(uri, close, closeIcon = true)
        Kind.IMAGE -> ImageScreen(uri, close, onScanImage, { onTool("IMAGES_TO_PDF", it) }, closeIcon = true)
    }
}

/** Everything you can start from the centre "+" button. */
@Composable
private fun CreateSheet(onDismiss: () -> Unit, onOpen: () -> Unit, onScan: () -> Unit, onNew: (Kind) -> Unit, onImages: () -> Unit) {
    val x = `in`.visheshraghuvanshi.voffice.ui.theme.LocalExtras.current; val c = androidx.compose.material3.MaterialTheme.colorScheme
    data class Row_(@StringRes val title: Int, @StringRes val sub: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector, val bg: androidx.compose.ui.graphics.Color, val fg: androidx.compose.ui.graphics.Color, val go: () -> Unit, val scan: Boolean = false)
    val rows = listOf(
        Row_(R.string.open_a_file, R.string.create_open_sub, Icons.Rounded.FileOpen, c.primaryContainer, c.onPrimaryContainer, onOpen),
        Row_(R.string.scan, R.string.create_scan_sub, Icons.Rounded.DocumentScanner, x.sand, x.onSand, onScan, scan = true),
        Row_(R.string.new_document, R.string.new_document_sub, Icons.Rounded.Description, c.tertiaryContainer, c.onTertiaryContainer, { onNew(Kind.DOC) }),
        Row_(R.string.new_presentation, R.string.new_presentation_sub, Icons.Rounded.Slideshow, c.secondaryContainer, c.onSecondaryContainer, { onNew(Kind.SLIDES) }),
        Row_(R.string.new_spreadsheet, R.string.new_spreadsheet_sub, Icons.Rounded.TableChart, x.lime, x.onLime, { onNew(Kind.SHEET) }),
        Row_(R.string.images_to_pdf, R.string.images_to_pdf_sub, Icons.Rounded.PhotoLibrary, x.orange, x.onOrange, onImages),
    ).let { l -> if (LocalScanEnabled.current) l else l.filterNot { it.scan } }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            rows.forEach { r ->
                androidx.compose.material3.Surface(onClick = r.go, shape = androidx.compose.material3.MaterialTheme.shapes.largeIncreased, color = c.surfaceContainerLow) {
                    androidx.compose.foundation.layout.Row(Modifier.padding(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                        ShapeBadge(r.icon, r.bg, r.fg, androidx.compose.foundation.shape.RoundedCornerShape(14.dp), 48.dp)
                        androidx.compose.foundation.layout.Column {
                            androidx.compose.material3.Text(stringResource(r.title), style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                            androidx.compose.material3.Text(stringResource(r.sub), style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
