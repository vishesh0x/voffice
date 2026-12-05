@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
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
import `in`.visheshraghuvanshi.voffice.ui.theme.LocalKindColors
import `in`.visheshraghuvanshi.voffice.ui.theme.Tone
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.sp

private fun enc(u: Uri) = Uri.encode(u.toString())

@Composable
fun AppNav(external: Uri?, onExternalConsumed: () -> Unit, note: String? = null, onNoteDismiss: () -> Unit = {}, launchedForFile: Boolean = false) {
    val ctx = LocalContext.current
    val win = LocalWin.current
    val reduce = rememberReducedMotion()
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
    fun top(d: Dest) { nav.navigate(d.route) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true } }
    fun newScan() = nav.navigate("camera")
    fun scanImage(u: Uri) { scope.launch { withContext(Dispatchers.IO) { runCatching { scan.importImage(ctx, u) } }; nav.navigate("scanedit") } }
    fun opened(u: Uri) { nav.navigate(routeFor(u)) { popUpTo("home") } }

    // The file another app opened us for: closing it (back, or the X in its bar) returns to that app instead of to Home.
    var outsideEntry by rememberSaveable { mutableStateOf<String?>(null) }
    var firstExternal by remember { mutableStateOf(launchedForFile) }
    LaunchedEffect(external) { external?.let {
        openDoc(it)
        outsideEntry = if (firstExternal) nav.currentBackStackEntry?.id else null
        firstExternal = false
        onExternalConsumed()
    } }
    fun isOutside(b: androidx.navigation.NavBackStackEntry) = b.id == outsideEntry
    fun close(b: androidx.navigation.NavBackStackEntry) { if (isOutside(b)) ctx.findActivity()?.finish() else nav.popBackStack() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { ctx.persistRead(u); openDoc(u) } }

    androidx.compose.runtime.CompositionLocalProvider(LocalScanEnabled provides scanEnabled, LocalReducedMotion provides reduce) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.isCtrlPressed && e.key == Key.O) { picker.launch(Kind.openMimes); true } else false
        }) {
            val entry by nav.currentBackStackEntryAsState()
            val route = entry?.destination?.route
            val shellDest = Dest.entries.firstOrNull { it.route == route }
            fun isTop(r: String?) = r == "home" || r == "tools" || r == "scans" || r == "settings"
            // Fixed-length emphasized tweens: in at 240 ms (decelerating), out at 140 ms (accelerating).
            val slide = Motion.enter<IntOffset>(); val fade = Motion.enter<Float>(40)
            val fastSlide = Motion.exit<IntOffset>(); val fastFade = Motion.exit<Float>()
            // A document opened from a card grows out of that card (DocFrame / docCard), so the page itself only fades; opened any other
            // way (the file picker, a template, another app) it zooms in from slightly smaller and zooms back out on close.
            fun isDoc(r: String?) = r != null && listOf("pdf?", "word?", "deck?", "sheet?", "image?").any { r.startsWith(it) }
            fun fromCard(b: androidx.navigation.NavBackStackEntry) = DocOrigin.has(b.arguments?.getString("uri"))
            val zoom = Motion.enter<Float>(); val zoomOut = Motion.exit<Float>()
            NavShell(shellDest, ::top, { showCreate = true }) {
            SharedTransitionLayout {
            CompositionLocalProvider(LocalSharedScope provides this) {
            NavHost(nav, startDestination = "home", modifier = Modifier.fillMaxSize(),
                // Tabs cross-fade in place; opening a document or tool slides in from the side and pops back the other way.
                enterTransition = { val from = initialState.destination.route; val to = targetState.destination.route
                    when { reduce -> EnterTransition.None; isTop(from) && isTop(to) -> fadeIn(fade) + scaleIn(Motion.enter(), initialScale = 0.98f)
                        isTop(from) && isDoc(to) -> if (fromCard(targetState)) fadeIn(fade) else fadeIn(fade) + scaleIn(zoom, initialScale = 0.92f)
                        else -> slideInHorizontally(slide) { it / 6 } + fadeIn(fade) } },
                exitTransition = { val from = initialState.destination.route; val to = targetState.destination.route
                    when { reduce -> ExitTransition.None; isTop(from) && (isTop(to) || isDoc(to)) -> fadeOut(fastFade); else -> slideOutHorizontally(fastSlide) { -it / 10 } + fadeOut(fastFade) } },
                popEnterTransition = { if (reduce) EnterTransition.None else if (isTop(targetState.destination.route) && isDoc(initialState.destination.route)) fadeIn(fade) else slideInHorizontally(slide) { -it / 10 } + fadeIn(fade) },
                popExitTransition = { if (reduce) ExitTransition.None else if (isTop(targetState.destination.route) && isDoc(initialState.destination.route)) {
                    if (fromCard(initialState)) fadeOut(fastFade) else fadeOut(fastFade) + scaleOut(zoomOut, targetScale = 0.92f)
                } else slideOutHorizontally(fastSlide) { it / 6 } + fadeOut(fastFade) }) {

                composable("home") { NavScope {
                    HomeScreen(openDoc = ::openDoc, onScan = ::newScan, onCreate = { showCreate = true },
                        onTools = { top(Dest.Tools) }, onConvert = { goTool("CONVERT", null) },
                        pane = { uri, close -> DocHost(uri, close, ::goTool, ::scanImage, nav) })
                } }
                composable("tools") { ToolsScreen(onTool = ::goTool, onScan = ::newScan) }
                composable("scans") { NavScope {
                    ScansScreen(onOpen = ::openDoc, onNewScan = ::newScan, onImport = { uris ->
                        scope.launch { withContext(Dispatchers.IO) { uris.forEach { u -> runCatching { scan.importImage(ctx, u) } } }; nav.navigate("scanedit") }
                    })
                } }
                composable("settings") { SettingsScreen() }

                val uriArg = listOf(navArgument("uri") { type = NavType.StringType; defaultValue = "" })
                composable("image?uri={uri}", uriArg) { b ->
                    val u = Uri.parse(b.arguments!!.getString("uri"))
                    BackHandler(isOutside(b)) { close(b) }
                    DocFrame(u.toString()) { ImageScreen(u, { close(b) }, ::scanImage, { goTool("IMAGES_TO_PDF", it) }, closeIcon = isOutside(b)) }
                }
                composable("pdf?uri={uri}", uriArg) { b ->
                    val a = b.arguments!!.getString("uri")!!
                    BackHandler(isOutside(b)) { close(b) }
                    DocFrame(a) { PdfViewerScreen(Uri.parse(a), { close(b) }, ::goTool, closeIcon = isOutside(b)) }
                }
                composable("word?uri={uri}", uriArg) { b ->
                    val a = b.arguments!!.getString("uri")!!
                    BackHandler(isOutside(b)) { close(b) }
                    DocFrame(a) { WordScreen(if (a == "new" || a.startsWith("template:")) null else Uri.parse(a), { close(b) }, ::opened, closeIcon = isOutside(b), template = a.removePrefix("template:").takeIf { a.startsWith("template:") }) }
                }
                composable("deck?uri={uri}", uriArg) { b ->
                    val a = b.arguments!!.getString("uri")!!
                    BackHandler(isOutside(b)) { close(b) }
                    DocFrame(a) { DeckScreen(if (a == "new" || a.startsWith("template:")) null else Uri.parse(a), { close(b) }, closeIcon = isOutside(b), template = a.removePrefix("template:").takeIf { a.startsWith("template:") }) }
                }
                composable("sheet?uri={uri}", uriArg) { b ->
                    val a = b.arguments!!.getString("uri")!!
                    BackHandler(isOutside(b)) { close(b) }
                    DocFrame(a) { SheetScreen(if (a == "new" || a.startsWith("template:")) null else Uri.parse(a), { close(b) }, closeIcon = isOutside(b), template = a.removePrefix("template:").takeIf { a.startsWith("template:") }) }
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
                composable("camera") { ScanScreen(scan, onBack = { nav.popBackStack() }, onReview = { nav.navigate("scanedit") }) }
                composable("scanedit") {
                    // "Add more" goes back to the camera, or opens it when the pages came from the photo picker on the Scans tab.
                    ScanEditScreen(scan, onAddMore = { if (nav.previousBackStackEntry?.destination?.route == "camera") nav.popBackStack() else nav.navigate("camera") { popUpTo("scanedit") { inclusive = true } } },
                        onBack = { nav.popBackStack() },
                        onSaved = { u ->
                            scope.launch { ctx.prefs.addScan(u.toString()) }
                            // Back from the saved scan returns to the tab the scan started from.
                            val fromScans = runCatching { nav.getBackStackEntry("scans") }.isSuccess
                            nav.navigate(routeFor(u)) { popUpTo(if (fromScans) "scans" else "home") }
                        })
                }
            }
            }   // CompositionLocalProvider
            }   // SharedTransitionLayout
            }
        }
    }
    if (showCreate) CreateSheet(
        onDismiss = { showCreate = false },
        onOpen = { showCreate = false; picker.launch(Kind.openMimes) },
        onScan = { showCreate = false; newScan() },
        onNew = { k -> showCreate = false; nav.navigate("templates/${k.name}") },
        onImages = { showCreate = false; goTool("IMAGES_TO_PDF", null) })
    note?.let { n ->
        androidx.compose.material3.AlertDialog(onDismissRequest = onNoteDismiss, title = { androidx.compose.material3.Text(stringResource(R.string.continue_on_this_device)) },
            text = { androidx.compose.material3.Text(n) }, confirmButton = { ExTextButton(onClick = onNoteDismiss) { androidx.compose.material3.Text(stringResource(R.string.ok)) } })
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

/** Everything you can start from the centre "+" button: three "new" tiles in their family colours, then open, scan and images. */
@Composable
private fun CreateSheet(onDismiss: () -> Unit, onOpen: () -> Unit, onScan: () -> Unit, onNew: (Kind) -> Unit, onImages: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val k = LocalKindColors.current
    data class New(@StringRes val title: Int, @StringRes val a11y: Int, val icon: ImageVector, val tone: Tone, val kind: Kind)
    val news = listOf(New(R.string.kind_document, R.string.new_document, Icons.Rounded.Description, k.doc, Kind.DOC), New(R.string.spreadsheet, R.string.new_spreadsheet, Icons.Rounded.TableChart, k.sheet, Kind.SHEET),
        New(R.string.presentation, R.string.new_presentation, Icons.Rounded.Slideshow, k.slides, Kind.SLIDES))
    data class Row_(@StringRes val title: Int, @StringRes val sub: Int, val icon: ImageVector, val bg: Color, val fg: Color, val go: () -> Unit)
    val rows = buildList {
        add(Row_(R.string.open_a_file, R.string.create_open_sub, Icons.Rounded.FileOpen, c.onSurface, c.onSurface, onOpen))
        if (LocalScanEnabled.current) add(Row_(R.string.scan, R.string.create_scan_sub, Icons.Rounded.DocumentScanner, c.tertiary, c.tertiary, onScan))
        add(Row_(R.string.images_to_pdf, R.string.images_to_pdf_sub, Icons.Rounded.PhotoLibrary, k.image.color, k.image.color, onImages))
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.background) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.create_new), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp).semantics { heading() })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                news.forEach { n ->
                    val src = remember { MutableInteractionSource() }
                    val label = stringResource(n.a11y)
                    Surface(onClick = { onNew(n.kind) }, interactionSource = src, shape = MaterialTheme.shapes.large, color = c.surfaceContainerLowest, contentColor = c.onSurface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, c.outlineVariant),
                        modifier = Modifier.weight(1f).heightIn(min = 112.dp).bouncy(src).clearAndSetSemantics { contentDescription = label; role = androidx.compose.ui.semantics.Role.Button }) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            // A small page with its family's coloured spine, like the file thumbnails on Home.
                            Box(Modifier.size(34.dp, 42.dp).clip(MaterialTheme.shapes.extraSmall).background(n.tone.container)) {
                                Box(Modifier.fillMaxHeight().width(4.dp).background(n.tone.color))
                                Icon(n.icon, null, Modifier.size(18.dp).align(Alignment.Center), tint = n.tone.color)
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(stringResource(n.title), style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 1,
                                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = MaterialTheme.typography.titleSmall.fontSize))
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            rows.forEach { r ->
                Surface(onClick = r.go, shape = MaterialTheme.shapes.large, color = c.surfaceContainerLowest, border = androidx.compose.foundation.BorderStroke(1.dp, c.outlineVariant)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        IconTile(r.icon, r.fg, 44.dp)
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(r.title), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(r.sub), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
