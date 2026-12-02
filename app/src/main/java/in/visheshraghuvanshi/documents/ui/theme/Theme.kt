package `in`.visheshraghuvanshi.documents.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import `in`.visheshraghuvanshi.documents.core.ThemeMode

/** Extra brand accent (highlighter lime) that has no Material role. */
@Immutable data class Extras(val lime: Color, val onLime: Color, val sand: Color, val onSand: Color, val orange: Color, val onOrange: Color, val green: Color, val onGreen: Color)
private val LightExtras = Extras(Color(0xFFEDFE5E), Color(0xFF1B2000), Color(0xFFE6DDB8), Color(0xFF2B2810), Color(0xFFFFC46B), Color(0xFF3A2400), Color(0xFFC5E48B), Color(0xFF14260A))
private val DarkExtras = Extras(Color(0xFFEDFE5E), Color(0xFF1B2000), Color(0xFF3B3726), Color(0xFFEFE6C3), Color(0xFF4A3314), Color(0xFFFFDDB0), Color(0xFF2B3A18), Color(0xFFD6F0A8))
val LocalExtras = staticCompositionLocalOf { LightExtras }

// Warm paper canvas, ink primary, pastel containers and a highlighter-lime accent.
private val Canvas = Color(0xFFFFF3E7)
private val Ink = Color(0xFF181816)
private val Marigold = Color(0xFFFDE99B)
private val Mint = Color(0xFF9BD8A9)
private val Periwinkle = Color(0xFFB8CAF5)

private val LightScheme = lightColorScheme(
    primary = Ink, onPrimary = Color(0xFFFFF3E7),
    primaryContainer = Marigold, onPrimaryContainer = Color(0xFF2B2400),
    secondary = Color(0xFF2F5D3D), onSecondary = Color.White,
    secondaryContainer = Color(0xFFB4E3BF), onSecondaryContainer = Color(0xFF0B2A15),
    tertiary = Color(0xFF3D5FA8), onTertiary = Color.White,
    tertiaryContainer = Periwinkle, onTertiaryContainer = Color(0xFF14234A),
    background = Canvas, onBackground = Color(0xFF030302),
    surface = Canvas, onSurface = Color(0xFF030302),
    surfaceVariant = Color(0xFFEFE2D2), onSurfaceVariant = Color(0xFF4A453D),
    surfaceContainerLowest = Color(0xFFFFFBF6), surfaceContainerLow = Color(0xFFFFF8F0),
    surfaceContainer = Color(0xFFF9EBDC), surfaceContainerHigh = Color(0xFFF3E4D3),
    surfaceContainerHighest = Color(0xFFEDDCC9),
    outline = Ink, outlineVariant = Color(0xFFD9CDBE),
    error = Color(0xFFB3261E), onError = Color.White,
    errorContainer = Color(0xFFFFDAD5), onErrorContainer = Color(0xFF410002),
    // Every role is set explicitly: anything left out falls back to Material's baseline (purple-tinted) values,
    // which shows up in snackbars (inverse*), dim/bright surfaces and the fixed accent roles some expressive components use.
    surfaceTint = Ink, surfaceDim = Color(0xFFE6D5C2), surfaceBright = Color(0xFFFFFBF6),
    inverseSurface = Color(0xFF32302B), inverseOnSurface = Color(0xFFFAEFE2), inversePrimary = Marigold,
    scrim = Color.Black,
    primaryFixed = Marigold, primaryFixedDim = Color(0xFFE6CF72), onPrimaryFixed = Color(0xFF221B00), onPrimaryFixedVariant = Color(0xFF4A3F12),
    secondaryFixed = Color(0xFFB4E3BF), secondaryFixedDim = Mint, onSecondaryFixed = Color(0xFF00210E), onSecondaryFixedVariant = Color(0xFF234632),
    tertiaryFixed = Color(0xFFDCE4FF), tertiaryFixedDim = Periwinkle, onTertiaryFixed = Color(0xFF0D1B3E), onTertiaryFixedVariant = Color(0xFF2D3C66),
)

private val DarkScheme = darkColorScheme(
    primary = Marigold, onPrimary = Color(0xFF2B2400),
    primaryContainer = Color(0xFF4A3F12), onPrimaryContainer = Marigold,
    secondary = Mint, onSecondary = Color(0xFF0B2A15),
    secondaryContainer = Color(0xFF234632), onSecondaryContainer = Color(0xFFC5EFD0),
    tertiary = Periwinkle, onTertiary = Color(0xFF14234A),
    tertiaryContainer = Color(0xFF2D3C66), onTertiaryContainer = Color(0xFFDCE4FF),
    background = Color(0xFF161512), onBackground = Color(0xFFF5EFE6),
    surface = Color(0xFF161512), onSurface = Color(0xFFF5EFE6),
    surfaceVariant = Color(0xFF3A372F), onSurfaceVariant = Color(0xFFCFC8BA),
    surfaceContainerLowest = Color(0xFF100F0D), surfaceContainerLow = Color(0xFF1B1A17),
    surfaceContainer = Color(0xFF1F1E1B), surfaceContainerHigh = Color(0xFF2A2825),
    surfaceContainerHighest = Color(0xFF353230),
    outline = Color(0xFF9A9387), outlineVariant = Color(0xFF4A463F),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    surfaceTint = Marigold, surfaceDim = Color(0xFF161512), surfaceBright = Color(0xFF3C3A35),
    inverseSurface = Color(0xFFF5EFE6), inverseOnSurface = Color(0xFF32302B), inversePrimary = Color(0xFF6B5B1E),
    scrim = Color.Black,
    primaryFixed = Marigold, primaryFixedDim = Color(0xFFE6CF72), onPrimaryFixed = Color(0xFF221B00), onPrimaryFixedVariant = Color(0xFF4A3F12),
    secondaryFixed = Color(0xFFB4E3BF), secondaryFixedDim = Mint, onSecondaryFixed = Color(0xFF00210E), onSecondaryFixedVariant = Color(0xFF234632),
    tertiaryFixed = Color(0xFFDCE4FF), tertiaryFixedDim = Periwinkle, onTertiaryFixed = Color(0xFF0D1B3E), onTertiaryFixedVariant = Color(0xFF2D3C66),
)

@Composable
fun DocumentsTheme(mode: ThemeMode, dynamic: Boolean, content: @Composable () -> Unit) {
    val sysDark = isSystemInDarkTheme()
    val dark = when (mode) {
        ThemeMode.SYSTEM -> sysDark
        ThemeMode.LIGHT -> false
        else -> true
    }
    val ctx = LocalContext.current
    var scheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkScheme
        else -> LightScheme
    }
    if (mode == ThemeMode.AMOLED) {
        scheme = scheme.copy(
            background = Color.Black, surface = Color.Black,
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF080808),
            surfaceContainer = Color(0xFF0E0E0E), surfaceContainerHigh = Color(0xFF151515),
            surfaceContainerHighest = Color(0xFF1C1C1C), surfaceVariant = Color(0xFF1A1A1A),
            surfaceDim = Color.Black, surfaceBright = Color(0xFF262626),
            outlineVariant = Color(0xFF2A2A2A),
        )
    }
    val extras = if (dark) DarkExtras else LightExtras
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val w = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalExtras provides extras) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            shapes = DocShapes,
            typography = DocTypography,
            content = content,
        )
    }
}
