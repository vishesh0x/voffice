package `in`.visheshraghuvanshi.voffice.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.visheshraghuvanshi.voffice.R

/*
 * Voffice type: one family, Plus Jakarta Sans (variable, SIL OFL 1.1, res/font/jakarta.ttf), from Regular body text to ExtraBold
 * display. Headlines are tight and heavy for a confident voice; body and labels stay open and calm. Numbers that line up (sheets,
 * page counts, timers) use tabular figures through [Figures]; monospace (cell references) is the system's.
 */
private fun weights(vararg w: Int) = FontFamily(w.map { Font(R.font.jakarta, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
val Jakarta = weights(400, 500, 600, 700, 800)
val Mono = FontFamily.Monospace
/** Tabular figures: digits of equal width, for columns of numbers and counters. */
const val Figures = "tnum"

private fun t(size: Int, line: Int, w: Int, ls: Double = 0.0) =
    TextStyle(fontFamily = Jakarta, fontWeight = FontWeight(w), fontSize = size.sp, lineHeight = line.sp, letterSpacing = ls.sp)

val VofficeType = Typography(
    displayLarge = t(57, 64, 800, -1.6),
    displayMedium = t(45, 52, 800, -1.2),
    displaySmall = t(36, 44, 700, -0.8),
    headlineLarge = t(32, 40, 700, -0.6),
    headlineMedium = t(28, 36, 700, -0.4),
    headlineSmall = t(24, 32, 700, -0.2),
    titleLarge = t(22, 28, 700, -0.1),
    titleMedium = t(16, 24, 600, 0.1),
    titleSmall = t(14, 20, 600, 0.1),
    bodyLarge = t(16, 24, 400, 0.2),
    bodyMedium = t(14, 20, 400, 0.2),
    bodySmall = t(12, 16, 400, 0.3),
    labelLarge = t(14, 20, 600, 0.1),
    labelMedium = t(12, 16, 600, 0.4),
    labelSmall = t(11, 16, 500, 0.4),
    // Emphasized: the same sizes, heavier, for the current selection, primary actions and hero headlines.
    displayLargeEmphasized = t(57, 64, 800, -1.8),
    displayMediumEmphasized = t(45, 52, 800, -1.4),
    displaySmallEmphasized = t(36, 44, 800, -1.0),
    headlineLargeEmphasized = t(32, 40, 800, -0.8),
    headlineMediumEmphasized = t(28, 36, 800, -0.6),
    headlineSmallEmphasized = t(24, 32, 800, -0.3),
    titleLargeEmphasized = t(22, 28, 800, -0.2),
    titleMediumEmphasized = t(16, 24, 700, 0.1),
    titleSmallEmphasized = t(14, 20, 700, 0.1),
    bodyLargeEmphasized = t(16, 24, 600, 0.2),
    bodyMediumEmphasized = t(14, 20, 600, 0.2),
    bodySmallEmphasized = t(12, 16, 600, 0.3),
    labelLargeEmphasized = t(14, 20, 700, 0.1),
    labelMediumEmphasized = t(12, 16, 700, 0.4),
    labelSmallEmphasized = t(11, 16, 700, 0.4),
)

/** Shape scale: soft and generous (10 / 14 / 18 / 22 / 26 / 30 / 36 / 48 dp); fully round controls come from the components. */
val VofficeShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    largeIncreased = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(30.dp),
    extraLargeIncreased = RoundedCornerShape(36.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)
