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
 * Voffice colour — "paper and ink". Documents are the subject, so the app around them is quiet: warm paper surfaces, near-black
 * ink for text, controls and selection, hairline rules instead of tinted blobs, and one vermilion accent (tertiary) kept for the
 * create action and the few moments that need a mark. File types keep their own muted inks (documents blue, sheets green,
 * slides orange, PDFs red, pictures violet), used only where a file's type is the information: tags, spines, the create sheet.
 */

private val Ink = Color(0xFF1A1917)
private val Paper = Color(0xFFF7F5F0)
private val Vermilion = Color(0xFFC4421A)

private val LightScheme = lightColorScheme(
    primary = Ink,
    onPrimary = Paper,
    primaryContainer = Color(0xFFE6E2D8),
    onPrimaryContainer = Ink,
    secondary = Color(0xFF55514A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6E2D8),
    onSecondaryContainer = Ink,
    tertiary = Vermilion,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF9DCD0),
    onTertiaryContainer = Color(0xFF3D1000),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = Color(0xFFE9E5DC),
    onSurfaceVariant = Color(0xFF5C5850),
    outline = Color(0xFF8C877D),
    outlineVariant = Color(0xFFDCD7CC),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF2B2A27),
    inverseOnSurface = Color(0xFFF2EFE8),
    inversePrimary = Color(0xFFEDEAE3),
    surfaceDim = Color(0xFFE2DED5),
    surfaceBright = Color(0xFFFCFBF8),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2EFE9),
    surfaceContainer = Color(0xFFEDEAE3),
    surfaceContainerHigh = Color(0xFFE8E4DC),
    surfaceContainerHighest = Color(0xFFE2DED5),
    surfaceTint = Color.Transparent,
    primaryFixed = Color(0xFFE6E2D8),
    primaryFixedDim = Color(0xFFCFCABE),
    onPrimaryFixed = Ink,
    onPrimaryFixedVariant = Color(0xFF3B3934),
    secondaryFixed = Color(0xFFE6E2D8),
    secondaryFixedDim = Color(0xFFCFCABE),
    onSecondaryFixed = Ink,
    onSecondaryFixedVariant = Color(0xFF3B3934),
    tertiaryFixed = Color(0xFFF9DCD0),
    tertiaryFixedDim = Color(0xFFFFB59A),
    onTertiaryFixed = Color(0xFF3D1000),
    onTertiaryFixedVariant = Color(0xFF8A2B0B),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFEDEAE3),
    onPrimary = Color(0xFF1A1917),
    primaryContainer = Color(0xFF34322E),
    onPrimaryContainer = Color(0xFFEDEAE3),
    secondary = Color(0xFFC9C4B9),
    onSecondary = Color(0xFF1A1917),
    secondaryContainer = Color(0xFF34322E),
    onSecondaryContainer = Color(0xFFEDEAE3),
    tertiary = Color(0xFFFF8F66),
    onTertiary = Color(0xFF3D1000),
    tertiaryContainer = Color(0xFF5C1E08),
    onTertiaryContainer = Color(0xFFFFDBCF),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF141311),
    onBackground = Color(0xFFEDEAE3),
    surface = Color(0xFF141311),
    onSurface = Color(0xFFEDEAE3),
    surfaceVariant = Color(0xFF2A2825),
    onSurfaceVariant = Color(0xFFB3AEA4),
    outline = Color(0xFF85807A),
    outlineVariant = Color(0xFF33312D),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFEDEAE3),
    inverseOnSurface = Color(0xFF2B2A27),
    inversePrimary = Color(0xFF1A1917),
    surfaceDim = Color(0xFF141311),
    surfaceBright = Color(0xFF3A3834),
    surfaceContainerLowest = Color(0xFF0F0E0D),
    surfaceContainerLow = Color(0xFF1B1A18),
    surfaceContainer = Color(0xFF201F1C),
    surfaceContainerHigh = Color(0xFF2A2825),
    surfaceContainerHighest = Color(0xFF34322E),
    surfaceTint = Color.Transparent,
    primaryFixed = Color(0xFFE6E2D8),
    primaryFixedDim = Color(0xFFCFCABE),
    onPrimaryFixed = Color(0xFF1A1917),
    onPrimaryFixedVariant = Color(0xFF3B3934),
    secondaryFixed = Color(0xFFE6E2D8),
    secondaryFixedDim = Color(0xFFCFCABE),
    onSecondaryFixed = Color(0xFF1A1917),
    onSecondaryFixedVariant = Color(0xFF3B3934),
    tertiaryFixed = Color(0xFFF9DCD0),
    tertiaryFixedDim = Color(0xFFFFB59A),
    onTertiaryFixed = Color(0xFF3D1000),
    onTertiaryFixedVariant = Color(0xFF8A2B0B),
)

/** One file-type ink with its text colour and a quiet container pair. */
@Immutable data class Tone(val color: Color, val onColor: Color, val container: Color, val onContainer: Color)
@Immutable data class KindColors(val doc: Tone, val sheet: Tone, val slides: Tone, val pdf: Tone, val image: Tone)
private val LightKinds = KindColors(
    doc = Tone(Color(0xFF2B5BA6), Color.White, Color(0xFFE4EAF4), Color(0xFF14305E)),
    sheet = Tone(Color(0xFF2B7148), Color.White, Color(0xFFE1EEE5), Color(0xFF133D24)),
    slides = Tone(Color(0xFFB9531E), Color.White, Color(0xFFF6E5DA), Color(0xFF5A240A)),
    pdf = Tone(Color(0xFFAF2A22), Color.White, Color(0xFFF5E1DE), Color(0xFF5C120D)),
    image = Tone(Color(0xFF6E4C9A), Color.White, Color(0xFFEBE4F3), Color(0xFF35224F)))
private val DarkKinds = KindColors(
    doc = Tone(Color(0xFF9DB8E8), Color(0xFF0F2547), Color(0xFF1E2D45), Color(0xFFD6E2F7)),
    sheet = Tone(Color(0xFF8FCBA4), Color(0xFF0E2D1A), Color(0xFF1B3325), Color(0xFFD3EEDC)),
    slides = Tone(Color(0xFFF0A57E), Color(0xFF431A06), Color(0xFF3D2618), Color(0xFFF8DFD0)),
    pdf = Tone(Color(0xFFEFA39C), Color(0xFF4A0E0A), Color(0xFF3E201D), Color(0xFFF7DAD6)),
    image = Tone(Color(0xFFC6B0E6), Color(0xFF2A1940), Color(0xFF2D2538), Color(0xFFE8DEF5)))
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
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0B0A09),
            surfaceContainer = Color(0xFF12110F), surfaceContainerHigh = Color(0xFF1A1917),
            surfaceContainerHighest = Color(0xFF23211E), surfaceVariant = Color(0xFF1E1C1A),
            surfaceDim = Color.Black, surfaceBright = Color(0xFF2C2A27), outlineVariant = Color(0xFF2A2825),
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
        MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.standard(), shapes = VofficeShapes, typography = VofficeType, content = content)
    }
}
