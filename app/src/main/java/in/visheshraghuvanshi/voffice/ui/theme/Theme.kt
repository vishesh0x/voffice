package `in`.visheshraghuvanshi.voffice.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import `in`.visheshraghuvanshi.voffice.core.ThemeMode

/*
 * Voffice colour. One brand violet (#5B4CF0) drives every Material role (generated with Material Color Utilities, "fidelity"
 * scheme: a vivid violet primary, a warm orange tertiary for rare accents, near-neutral surfaces so documents stay the focus).
 * File types have their own family (documents blue, sheets green, slides orange, PDFs red, pictures purple), used only where a
 * file's type is the information: badges, previews, the create sheet.
 */

private val LightScheme = lightColorScheme(
    primary = Color(0xFF422CD8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE3DFFF),
    onPrimaryContainer = Color(0xFF130068),
    secondary = Color(0xFF5A569E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6E2F6),
    onSecondaryContainer = Color(0xFF1C1A33),
    tertiary = Color(0xFF873600),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDBCB),
    onTertiaryContainer = Color(0xFF341000),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    background = Color(0xFFFCF8FF),
    onBackground = Color(0xFF1B1B24),
    surface = Color(0xFFFCF8FF),
    onSurface = Color(0xFF1B1B24),
    surfaceVariant = Color(0xFFE4E0F5),
    onSurfaceVariant = Color(0xFF474555),
    outline = Color(0xFF777587),
    outlineVariant = Color(0xFFC8C4D8),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF302F39),
    inverseOnSurface = Color(0xFFF3EFFC),
    inversePrimary = Color(0xFFC4C0FF),
    surfaceDim = Color(0xFFDCD8E6),
    surfaceBright = Color(0xFFFCF8FF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F2FF),
    surfaceContainer = Color(0xFFF0ECFA),
    surfaceContainerHigh = Color(0xFFEAE6F4),
    surfaceContainerHighest = Color(0xFFE4E0EE),
    surfaceTint = Color(0xFF5141E6),
    primaryFixed = Color(0xFFE3DFFF),
    primaryFixedDim = Color(0xFFC4C0FF),
    onPrimaryFixed = Color(0xFF130068),
    onPrimaryFixedVariant = Color(0xFF381DCF),
    secondaryFixed = Color(0xFFE3DFFF),
    secondaryFixedDim = Color(0xFFC4C0FF),
    onSecondaryFixed = Color(0xFF150C57),
    onSecondaryFixedVariant = Color(0xFF423E84),
    tertiaryFixed = Color(0xFFFFDBCB),
    tertiaryFixedDim = Color(0xFFFFB692),
    onTertiaryFixed = Color(0xFF341000),
    onTertiaryFixedVariant = Color(0xFF7A3000),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFC4C0FF),
    onPrimary = Color(0xFF2300A3),
    primaryContainer = Color(0xFF381DCF),
    onPrimaryContainer = Color(0xFFE3DFFF),
    secondary = Color(0xFFC4C0FF),
    onSecondary = Color(0xFF2B266C),
    secondaryContainer = Color(0xFF3A3850),
    onSecondaryContainer = Color(0xFFE3DFFF),
    tertiary = Color(0xFFFFB692),
    onTertiary = Color(0xFF562000),
    tertiaryContainer = Color(0xFF7A3000),
    onTertiaryContainer = Color(0xFFFFDBCB),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF13121C),
    onBackground = Color(0xFFE4E0EE),
    surface = Color(0xFF13121C),
    onSurface = Color(0xFFE4E0EE),
    surfaceVariant = Color(0xFF474555),
    onSurfaceVariant = Color(0xFFC8C4D8),
    outline = Color(0xFF918FA1),
    outlineVariant = Color(0xFF474555),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFE4E0EE),
    inverseOnSurface = Color(0xFF302F39),
    inversePrimary = Color(0xFF5141E6),
    surfaceDim = Color(0xFF13121C),
    surfaceBright = Color(0xFF393842),
    surfaceContainerLowest = Color(0xFF0E0D16),
    surfaceContainerLow = Color(0xFF1B1B24),
    surfaceContainer = Color(0xFF1F1F28),
    surfaceContainerHigh = Color(0xFF2A2933),
    surfaceContainerHighest = Color(0xFF35343E),
    surfaceTint = Color(0xFFC4C0FF),
    primaryFixed = Color(0xFFE3DFFF),
    primaryFixedDim = Color(0xFFC4C0FF),
    onPrimaryFixed = Color(0xFF130068),
    onPrimaryFixedVariant = Color(0xFF381DCF),
    secondaryFixed = Color(0xFFE3DFFF),
    secondaryFixedDim = Color(0xFFC4C0FF),
    onSecondaryFixed = Color(0xFF150C57),
    onSecondaryFixedVariant = Color(0xFF423E84),
    tertiaryFixed = Color(0xFFFFDBCB),
    tertiaryFixedDim = Color(0xFFFFB692),
    onTertiaryFixed = Color(0xFF341000),
    onTertiaryFixedVariant = Color(0xFF7A3000),
)

/** One accent with its text colour and a container pair (Material tones 40 / 100 / 90 / 10, or 80 / 20 / 30 / 90 in dark). */
@Immutable data class Tone(val color: Color, val onColor: Color, val container: Color, val onContainer: Color)
@Immutable data class KindColors(val doc: Tone, val sheet: Tone, val slides: Tone, val pdf: Tone, val image: Tone)
private val LightKinds = KindColors(doc = Tone(Color(0xFF0051E0), Color(0xFFFFFFFF), Color(0xFFDBE1FF), Color(0xFF00174D)), sheet = Tone(Color(0xFF006D3A), Color(0xFFFFFFFF), Color(0xFF80FBA9), Color(0xFF00210E)), slides = Tone(Color(0xFF984800), Color(0xFFFFFFFF), Color(0xFFFFDBC8), Color(0xFF311300)), pdf = Tone(Color(0xFFBB1522), Color(0xFFFFFFFF), Color(0xFFFFDAD7), Color(0xFF410004)), image = Tone(Color(0xFF981DBD), Color(0xFFFFFFFF), Color(0xFFFBD7FF), Color(0xFF330043)))
private val DarkKinds = KindColors(doc = Tone(Color(0xFFB5C4FF), Color(0xFF00297A), Color(0xFF003CAC), Color(0xFFDBE1FF)), sheet = Tone(Color(0xFF62DE8F), Color(0xFF00391B), Color(0xFF00522A), Color(0xFF80FBA9)), slides = Tone(Color(0xFFFFB689), Color(0xFF512300), Color(0xFF743500), Color(0xFFFFDBC8)), pdf = Tone(Color(0xFFFFB3AE), Color(0xFF68000B), Color(0xFF930014), Color(0xFFFFDAD7)), image = Tone(Color(0xFFF1AFFF), Color(0xFF54006C), Color(0xFF780098), Color(0xFFFBD7FF)))
val LocalKindColors = staticCompositionLocalOf { LightKinds }

@Composable
fun VofficeTheme(mode: ThemeMode, dynamic: Boolean, content: @Composable () -> Unit) {
    val sysDark = isSystemInDarkTheme()
    val dark = when (mode) { ThemeMode.SYSTEM -> sysDark; ThemeMode.LIGHT -> false; else -> true }
    val ctx = LocalContext.current
    var scheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkScheme
        else -> LightScheme
    }
    if (mode == ThemeMode.AMOLED) {
        scheme = scheme.copy(
            background = Color.Black, surface = Color.Black,
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF09090C),
            surfaceContainer = Color(0xFF101014), surfaceContainerHigh = Color(0xFF17171C),
            surfaceContainerHighest = Color(0xFF1F1F25), surfaceVariant = Color(0xFF1C1C22),
            surfaceDim = Color.Black, surfaceBright = Color(0xFF29292F), outlineVariant = Color(0xFF2C2C33),
        )
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val w = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
        }
    }
    CompositionLocalProvider(LocalKindColors provides if (dark) DarkKinds else LightKinds) {
        MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), shapes = VofficeShapes, typography = VofficeType, content = content)
    }
}
