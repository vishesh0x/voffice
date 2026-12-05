package `in`.visheshraghuvanshi.voffice

import android.content.Intent
import `in`.visheshraghuvanshi.voffice.ui.TransientUris
import `in`.visheshraghuvanshi.voffice.ui.persistRead
import android.net.Uri
import android.app.HandoffActivityData
import android.app.HandoffActivityDataRequestInfo
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import androidx.annotation.RequiresApi
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import `in`.visheshraghuvanshi.voffice.core.Handoff
import `in`.visheshraghuvanshi.voffice.ui.LocalWin
import `in`.visheshraghuvanshi.voffice.ui.OnboardingScreen
import `in`.visheshraghuvanshi.voffice.ui.rememberWinInfo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import kotlinx.coroutines.flow.first
import androidx.lifecycle.lifecycleScope
import `in`.visheshraghuvanshi.voffice.core.Settings
import `in`.visheshraghuvanshi.voffice.ui.AppNav
import `in`.visheshraghuvanshi.voffice.ui.theme.VofficeTheme

class MainActivity : ComponentActivity() {
    /** The list the system shows for Meta + / (Search + / on Googlebooks and Chromebooks): every keyboard shortcut of the app. */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: android.view.Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        val ctrl = KeyEvent.META_CTRL_ON; val shift = KeyEvent.META_SHIFT_ON
        fun k(label: Int, key: Int, mods: Int = ctrl) = KeyboardShortcutInfo(getString(label), key, mods)
        data += KeyboardShortcutGroup(getString(R.string.shortcuts_general), listOf(k(R.string.open_file, KeyEvent.KEYCODE_O), k(R.string.save, KeyEvent.KEYCODE_S),
            k(R.string.print, KeyEvent.KEYCODE_P), k(R.string.find_and_replace, KeyEvent.KEYCODE_F), k(R.string.undo, KeyEvent.KEYCODE_Z), k(R.string.redo, KeyEvent.KEYCODE_Y)))
        data += KeyboardShortcutGroup(getString(R.string.shortcuts_document), listOf(k(R.string.bold, KeyEvent.KEYCODE_B), k(R.string.italic, KeyEvent.KEYCODE_I),
            k(R.string.underline, KeyEvent.KEYCODE_U), k(R.string.redo, KeyEvent.KEYCODE_Z, ctrl or shift)))
        data += KeyboardShortcutGroup(getString(R.string.shortcuts_sheet), listOf(k(R.string.copy, KeyEvent.KEYCODE_C), k(R.string.cut, KeyEvent.KEYCODE_X),
            k(R.string.paste, KeyEvent.KEYCODE_V), k(R.string.select_all, KeyEvent.KEYCODE_A), k(R.string.extend_selection, KeyEvent.KEYCODE_DPAD_RIGHT, shift),
            k(R.string.start_editing_cell, KeyEvent.KEYCODE_F2, 0)))
        data += KeyboardShortcutGroup(getString(R.string.shortcuts_slides), listOf(k(R.string.present, KeyEvent.KEYCODE_F5, 0),
            k(R.string.next_slide, KeyEvent.KEYCODE_DPAD_RIGHT, 0), k(R.string.previous_slide, KeyEvent.KEYCODE_DPAD_LEFT, 0)))
        data += KeyboardShortcutGroup(getString(R.string.shortcuts_pdf), listOf(k(R.string.zoom_in, KeyEvent.KEYCODE_EQUALS), k(R.string.zoom_out, KeyEvent.KEYCODE_MINUS),
            k(R.string.actual_size, KeyEvent.KEYCODE_0)))
    }

    private var external by mutableStateOf<Uri?>(null)
    /** True when this window was started to show a file from another app: closing that file then goes back to the other app. */
    private var launchedForFile = false
    private var note by mutableStateOf<String?>(null)

    private fun takeHandoff(i: Intent?) {
        Handoff.receive(this, i)?.let { h ->
            if (h.file != null) external = h.file else note = getString(R.string.handoff_too_large, h.name, h.position + 1)
        }
    }

    @RequiresApi(37)
    private fun enableHandoff() { setHandoffEnabled(true, null) }

    /** Android 17 Continue On: called when the user picks this app in the Googlebook taskbar (or when we go to background). */
    @RequiresApi(37)
    override fun onHandoffActivityDataRequested(handoffRequestInfo: HandoffActivityDataRequestInfo): HandoffActivityData =
        HandoffActivityData.Builder(componentName).setExtras(Handoff.bundle(this)).build()

    private fun uriFrom(i: Intent?): Uri? = when (i?.action) {
        Intent.ACTION_VIEW, Intent.ACTION_EDIT -> i.data
        Intent.ACTION_SEND -> @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
        else -> null
    }?.also { u ->
        // Keep access when the other app allows it; otherwise the grant ends with this window, so the file stays out of Recents.
        if (u.scheme == "content") {
            persistRead(u)
            if (contentResolver.persistedUriPermissions.none { it.uri == u && it.isReadPermission }) TransientUris.add(u)
        }
    }

    /** Settings as first read from DataStore; the splash screen stays up until they arrive (no blocking read on the main thread). */
    private var initial by mutableStateOf<Settings?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().apply {
            setKeepOnScreenCondition { initial == null }
            // Out with the splash: the mark settles a little smaller while the screen fades to the app (no hard cut). Animators follow
            // the system's animation scale, so with animations off this is instant.
            setOnExitAnimationListener { splash ->
                runCatching { splash.iconView }.getOrNull()?.animate()?.scaleX(0.86f)?.scaleY(0.86f)?.setDuration(220)?.setInterpolator(android.view.animation.PathInterpolator(0.3f, 0f, 0.8f, 0.15f))?.start()
                splash.view.animate().alpha(0f).setStartDelay(60).setDuration(200).setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                    .withEndAction { splash.remove() }.start()
            }
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Only a fresh start handles the launch intent: after recreation (process death, language change) the navigation state is
        // restored, and opening the same file again would push a duplicate screen on top of it.
        if (savedInstanceState == null) {
            external = uriFrom(intent)
            launchedForFile = external != null && !intent.hasCategory(Intent.CATEGORY_LAUNCHER)
            if (external == null) takeHandoff(intent)
        }
        if (Build.VERSION.SDK_INT >= 37) enableHandoff()
        lifecycleScope.launch { initial = prefs.settings.first() }
        setContent {
            val first = initial ?: return@setContent
            val s by prefs.settings.collectAsState(first)
            val scope = rememberCoroutineScope()
            VofficeTheme(s.theme, s.dynamic, s.look) {
                val win = rememberWinInfo()
                CompositionLocalProvider(LocalWin provides win) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        if (!s.onboarded) OnboardingScreen { scope.launch { prefs.setOnboarded(true) } }
                        else AppNav(external, { external = null }, note, { note = null }, launchedForFile)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        uriFrom(intent)?.let { external = it } ?: takeHandoff(intent)
    }
}
