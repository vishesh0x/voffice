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

private fun t(size: Int, line: Int, w: Int, ls: Double = 0.0, f: FontFamily = Jakarta) =
    TextStyle(fontFamily = f, fontWeight = FontWeight(w), fontSize = size.sp, lineHeight = line.sp, letterSpacing = ls.sp)
private fun s(size: Int, line: Int, w: Int, ls: Double = 0.0) =
    TextStyle(fontFamily = Serif, fontWeight = FontWeight(w), fontSize = size.sp, lineHeight = line.sp, letterSpacing = ls.sp)

/** The Classic theme's type: Fraunces headlines over Plus Jakarta Sans. */
val ClassicType = Typography(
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

/*
 * Paper Mono (SIL OFL 1.1, res/font/paper_mono.ttf, variable 100–800, from Geist Mono): one monospaced voice for the Paper theme.
 * Monospace sets wide, so the scale is a step tighter than Material's and headlines are drawn with slightly negative tracking;
 * body and labels keep 0 tracking (a mono's own spacing is already even).
 */
private fun mono(vararg w: Int) = FontFamily(w.map { Font(R.font.paper_mono, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
val PaperMono = mono(300, 400, 500, 600, 700, 800)
private fun m(size: Int, line: Int, w: Int, ls: Double = 0.0) = t(size, line, w, ls, PaperMono)

val PaperType = Typography(
    displayLarge = m(52, 58, 500, -2.0),
    displayMedium = m(42, 48, 500, -1.5),
    displaySmall = m(34, 40, 500, -1.0),
    headlineLarge = m(30, 36, 500, -0.9),
    headlineMedium = m(26, 32, 500, -0.7),
    headlineSmall = m(22, 28, 500, -0.5),
    titleLarge = m(19, 26, 600, -0.3),
    titleMedium = m(15, 22, 600, -0.1),
    titleSmall = m(13, 20, 600, 0.0),
    bodyLarge = m(15, 24, 400),
    bodyMedium = m(13, 20, 400),
    bodySmall = m(12, 16, 400),
    labelLarge = m(13, 20, 600),
    labelMedium = m(12, 16, 600),
    labelSmall = m(11, 14, 600, 0.2),
    displayLargeEmphasized = m(52, 58, 700, -2.2),
    displayMediumEmphasized = m(42, 48, 700, -1.7),
    displaySmallEmphasized = m(34, 40, 700, -1.2),
    headlineLargeEmphasized = m(30, 36, 700, -1.0),
    headlineMediumEmphasized = m(26, 32, 700, -0.8),
    headlineSmallEmphasized = m(22, 28, 700, -0.6),
    titleLargeEmphasized = m(19, 26, 700, -0.3),
    titleMediumEmphasized = m(15, 22, 700, -0.1),
    titleSmallEmphasized = m(13, 20, 700),
    bodyLargeEmphasized = m(15, 24, 600),
    bodyMediumEmphasized = m(13, 20, 600),
    bodySmallEmphasized = m(12, 16, 600),
    labelLargeEmphasized = m(13, 20, 700),
    labelMediumEmphasized = m(12, 16, 700),
    labelSmallEmphasized = m(11, 14, 700, 0.2),
)

/** Classic: index-card corners (4 / 8 / 12 / 16 / 20 / 24 / 28 / 36 dp). */
val ClassicShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    largeIncreased = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
    extraLargeIncreased = RoundedCornerShape(28.dp),
    extraExtraLarge = RoundedCornerShape(36.dp),
)

/** Paper: boxes — small, even corners everywhere (2 / 4 / 6 / 8 / 10 / 12 / 14 / 16 dp), so cards, sheets and controls match. */
val PaperShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    largeIncreased = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(12.dp),
    extraLargeIncreased = RoundedCornerShape(14.dp),
    extraExtraLarge = RoundedCornerShape(16.dp),
)
