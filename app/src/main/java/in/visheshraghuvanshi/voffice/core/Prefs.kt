package `in`.visheshraghuvanshi.voffice.core

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.store by preferencesDataStore("documents_prefs")

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamic: Boolean = false,
    /** Id of the look (ui.theme.AppThemes): colours, fonts and shapes. null = the default theme. */
    val look: String? = null,
    /** 0 as printed (default), 1 sepia, 2 dim, 3 invert-keep-colours. Never switched automatically by the app theme. */
    val pageMode: Int = 0,
    val keepAwake: Boolean = true,
    val onboarded: Boolean = false,
    /** Script used by text recognition (play flavour). */
    val ocrScript: OcrScript = OcrScript.LATIN,
    /** 0 standard, 1 high (default), 2 maximum: camera photo size and the detail kept in the saved PDF. */
    val scanQuality: Int = 1,
    /** Desktop-class devices hide the scanner unless this is on. */
    val scanOnDesktop: Boolean = false,
)

class Prefs(private val ctx: Context) {
    private val THEME = stringPreferencesKey("theme")
    private val DYNAMIC = booleanPreferencesKey("dynamic")
    private val LOOK = stringPreferencesKey("look")
    private val PAGEMODE = intPreferencesKey("page_mode")
    private val AWAKE = booleanPreferencesKey("awake")
    private val ONBOARDED = booleanPreferencesKey("onboarded")
    private val OCR = stringPreferencesKey("ocr_script")
    private val SCANQ = intPreferencesKey("scan_quality")
    private val SCANDESK = booleanPreferencesKey("scan_on_desktop")
    private val RECENTS = stringPreferencesKey("recents")
    private val STARRED = stringSetPreferencesKey("starred")
    private val SCANS = stringSetPreferencesKey("scans")

    val settings: Flow<Settings> = ctx.store.data.map { p ->
        Settings(
            theme = runCatching { ThemeMode.valueOf(p[THEME] ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM),
            dynamic = p[DYNAMIC] ?: false,
            look = p[LOOK],
            pageMode = p[PAGEMODE] ?: 0,
            keepAwake = p[AWAKE] ?: true,
            onboarded = p[ONBOARDED] ?: false,
            ocrScript = p[OCR]?.let { runCatching { OcrScript.valueOf(it) }.getOrNull() } ?: OcrScript.forLanguage(java.util.Locale.getDefault().language),
            scanQuality = (p[SCANQ] ?: 1).coerceIn(0, 2),
            scanOnDesktop = p[SCANDESK] ?: false,
        )
    }

    suspend fun setTheme(m: ThemeMode) = ctx.store.edit { it[THEME] = m.name }
    suspend fun setDynamic(v: Boolean) = ctx.store.edit { it[DYNAMIC] = v }
    suspend fun setLook(id: String) = ctx.store.edit { it[LOOK] = id }
    suspend fun setPageMode(v: Int) = ctx.store.edit { it[PAGEMODE] = v }
    suspend fun setAwake(v: Boolean) = ctx.store.edit { it[AWAKE] = v }
    suspend fun setOnboarded(v: Boolean) = ctx.store.edit { it[ONBOARDED] = v }
    suspend fun setOcrScript(v: OcrScript) = ctx.store.edit { it[OCR] = v.name }
    suspend fun setScanQuality(v: Int) = ctx.store.edit { it[SCANQ] = v.coerceIn(0, 2) }
    suspend fun setScanOnDesktop(v: Boolean) = ctx.store.edit { it[SCANDESK] = v }

    val recents: Flow<List<DocEntry>> = ctx.store.data.map { p -> decode(p[RECENTS]) }
    val starred: Flow<Set<String>> = ctx.store.data.map { it[STARRED] ?: emptySet() }
    /** Files the scanner saved, so the Scans tab finds them even after a rename. */
    val scans: Flow<Set<String>> = ctx.store.data.map { it[SCANS] ?: emptySet() }
    suspend fun addScan(uri: String) = ctx.store.edit { p -> p[SCANS] = (p[SCANS] ?: emptySet()) + uri }

    private fun decode(s: String?): List<DocEntry> = runCatching {
        val a = JSONArray(s ?: "[]")
        (0 until a.length()).map { i -> a.getJSONObject(i).let { DocEntry(it.getString("u"), it.getString("n"), it.optLong("s"), it.optLong("t")) } }
    }.getOrDefault(emptyList())

    private fun encode(l: List<DocEntry>) = JSONArray().also { a ->
        l.forEach { a.put(JSONObject().put("u", it.uri).put("n", it.name).put("s", it.size).put("t", it.time)) }
    }.toString()

    suspend fun addRecent(e: DocEntry) = ctx.store.edit { p ->
        val l = decode(p[RECENTS]).filter { it.uri != e.uri }
        p[RECENTS] = encode((listOf(e) + l).take(60))
    }

    suspend fun removeRecent(uri: String) = ctx.store.edit { p ->
        p[RECENTS] = encode(decode(p[RECENTS]).filter { it.uri != uri })
    }

    /** A renamed file keeps its place in Recents and its star. */
    suspend fun renameRecent(old: String, e: DocEntry) = ctx.store.edit { p ->
        p[RECENTS] = encode(decode(p[RECENTS]).filter { it.uri != e.uri || e.uri == old }.map { if (it.uri == old) e else it })
        val s = p[STARRED] ?: emptySet()
        if (old in s && old != e.uri) p[STARRED] = s - old + e.uri
    }

    suspend fun toggleStar(uri: String) = ctx.store.edit { p ->
        val s = (p[STARRED] ?: emptySet()).toMutableSet()
        if (!s.add(uri)) s.remove(uri)
        p[STARRED] = s
    }
}
