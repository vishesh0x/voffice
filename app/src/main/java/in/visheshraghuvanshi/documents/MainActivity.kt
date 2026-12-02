package `in`.visheshraghuvanshi.documents

import android.content.Intent
import android.net.Uri
import android.app.HandoffActivityData
import android.app.HandoffActivityDataRequestInfo
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import `in`.visheshraghuvanshi.documents.core.Handoff
import `in`.visheshraghuvanshi.documents.ui.LocalWin
import `in`.visheshraghuvanshi.documents.ui.OnboardingScreen
import `in`.visheshraghuvanshi.documents.ui.rememberWinInfo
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
import `in`.visheshraghuvanshi.documents.core.Settings
import `in`.visheshraghuvanshi.documents.ui.AppNav
import `in`.visheshraghuvanshi.documents.ui.theme.DocumentsTheme

class MainActivity : ComponentActivity() {
    private var external by mutableStateOf<Uri?>(null)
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
    }

    /** Settings as first read from DataStore; the splash screen stays up until they arrive (no blocking read on the main thread). */
    private var initial by mutableStateOf<Settings?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { initial == null }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Only a fresh start handles the launch intent: after recreation (process death, language change) the navigation state is
        // restored, and opening the same file again would push a duplicate screen on top of it.
        if (savedInstanceState == null) {
            external = uriFrom(intent)
            if (external == null) takeHandoff(intent)
        }
        if (Build.VERSION.SDK_INT >= 37) enableHandoff()
        lifecycleScope.launch { initial = prefs.settings.first() }
        setContent {
            val first = initial ?: return@setContent
            val s by prefs.settings.collectAsState(first)
            val scope = rememberCoroutineScope()
            DocumentsTheme(s.theme, s.dynamic) {
                val win = rememberWinInfo()
                CompositionLocalProvider(LocalWin provides win) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        if (!s.onboarded) OnboardingScreen { scope.launch { prefs.setOnboarded(true) } }
                        else AppNav(external, { external = null }, note, { note = null })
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
