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
 * Voffice type. Two voices: Fraunces (SIL OFL 1.1, res/font/fraunces_*) for display and headlines — a warm, bookish serif that
 * says "documents" — and Plus Jakarta Sans (variable, SIL OFL 1.1, res/font/jakarta.ttf) for everything you read or press:
 * titles, body, labels. Headlines are set slightly tight; labels slightly open. Monospace (cell references) is the system's.
 */
private fun weights(vararg w: Int) = FontFamily(w.map { Font(R.font.jakarta, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
val Jakarta = weights(400, 500, 600, 700, 800)
val Serif = FontFamily(Font(R.font.fraunces_medium, FontWeight.Medium), Font(R.font.fraunces_semibold, FontWeight.SemiBold),
    Font(R.font.fraunces_semibold, FontWeight.Bold), Font(R.font.fraunces_italic, FontWeight.Normal, FontStyle.Italic))
val Mono = FontFamily.Monospace

private fun t(size: Int, line: Int, w: Int, ls: Double = 0.0) =
    TextStyle(fontFamily = Jakarta, fontWeight = FontWeight(w), fontSize = size.sp, lineHeight = line.sp, letterSpacing = ls.sp)
private fun s(size: Int, line: Int, w: Int, ls: Double = 0.0) =
    TextStyle(fontFamily = Serif, fontWeight = FontWeight(w), fontSize = size.sp, lineHeight = line.sp, letterSpacing = ls.sp)

val VofficeType = Typography(
    displayLarge = s(57, 62, 500, -1.4),
    displayMedium = s(45, 50, 500, -1.0),
    displaySmall = s(36, 42, 500, -0.6),
    headlineLarge = s(32, 38, 500, -0.5),
    headlineMedium = s(28, 34, 500, -0.4),
    headlineSmall = s(24, 30, 500, -0.2),
    titleLarge = t(20, 26, 600, -0.1),
    titleMedium = t(16, 22, 600, 0.0),
    titleSmall = t(14, 20, 600, 0.0),
    bodyLarge = t(16, 24, 400, 0.1),
    bodyMedium = t(14, 20, 400, 0.1),
    bodySmall = t(12, 16, 400, 0.2),
    labelLarge = t(14, 20, 600, 0.1),
    labelMedium = t(12, 16, 600, 0.3),
    labelSmall = t(11, 14, 600, 0.5),
    displayLargeEmphasized = s(57, 62, 600, -1.6),
    displayMediumEmphasized = s(45, 50, 600, -1.2),
    displaySmallEmphasized = s(36, 42, 600, -0.8),
    headlineLargeEmphasized = s(32, 38, 600, -0.6),
    headlineMediumEmphasized = s(28, 34, 600, -0.5),
    headlineSmallEmphasized = s(24, 30, 600, -0.3),
    titleLargeEmphasized = t(20, 26, 700, -0.2),
    titleMediumEmphasized = t(16, 22, 700, 0.0),
    titleSmallEmphasized = t(14, 20, 700, 0.0),
    bodyLargeEmphasized = t(16, 24, 600, 0.1),
    bodyMediumEmphasized = t(14, 20, 600, 0.1),
    bodySmallEmphasized = t(12, 16, 600, 0.2),
    labelLargeEmphasized = t(14, 20, 700, 0.1),
    labelMediumEmphasized = t(12, 16, 700, 0.3),
    labelSmallEmphasized = t(11, 14, 700, 0.5),
)

/** Shape scale: crisp, like paper and index cards (4 / 8 / 12 / 16 / 20 / 24 / 28 / 36 dp); round controls come from components. */
val VofficeShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    largeIncreased = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
    extraLargeIncreased = RoundedCornerShape(28.dp),
    extraExtraLarge = RoundedCornerShape(36.dp),
)
