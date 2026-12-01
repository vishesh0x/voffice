package `in`.visheshraghuvanshi.documents.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.visheshraghuvanshi.documents.R

private fun variable(res: Int, vararg weights: Int) = FontFamily(weights.map {
    Font(res, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

/** Editorial serif for display + headlines (brand voice). */
val Fraunces = variable(R.font.fraunces, 300, 400, 500, 600, 700)
/** UI + body face. */
val Inter = variable(R.font.inter, 400, 500, 600, 700)
/** Mono face: metadata, page numbers, cell refs. */
val Mono = variable(R.font.papermono, 400, 500)

private fun ser(size: Int, line: Int, w: FontWeight = FontWeight.Normal, ls: Double = 0.0) =
    TextStyle(fontFamily = Fraunces, fontWeight = w, fontSize = size.sp, lineHeight = line.sp, letterSpacing = ls.sp)
private fun sans(size: Int, line: Int, w: FontWeight = FontWeight.Normal, ls: Double = 0.0) =
    TextStyle(fontFamily = Inter, fontWeight = w, fontSize = size.sp, lineHeight = line.sp, letterSpacing = ls.sp)

val DocTypography = Typography(
    displayLarge = ser(57, 62, FontWeight.Light, -1.5),
    displayMedium = ser(45, 50, FontWeight.Light, -1.0),
    displaySmall = ser(36, 42, FontWeight.Normal, -0.5),
    headlineLarge = ser(32, 38, FontWeight.Normal, -0.3),
    headlineMedium = ser(28, 34, FontWeight.Normal, -0.2),
    headlineSmall = ser(24, 30, FontWeight.Normal),
    titleLarge = sans(22, 28, FontWeight.SemiBold),   // titles stay in the plain face; Fraunces is the brand face for headline/display only
    titleMedium = sans(16, 24, FontWeight.SemiBold, 0.1),
    titleSmall = sans(14, 20, FontWeight.SemiBold, 0.1),
    bodyLarge = sans(16, 24, FontWeight.Normal, 0.2),
    bodyMedium = sans(14, 20, FontWeight.Normal, 0.2),
    bodySmall = sans(12, 16, FontWeight.Normal, 0.3),
    labelLarge = sans(14, 20, FontWeight.Medium, 0.1),
    labelMedium = sans(12, 16, FontWeight.Medium, 0.4),
    labelSmall = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
    // Emphasized styles: same size/line-height, heavier weight. Used for selection, primary actions and headlines.
    labelLargeEmphasized = sans(14, 20, FontWeight.Bold, 0.1),
    labelMediumEmphasized = sans(12, 16, FontWeight.Bold, 0.4),
    titleMediumEmphasized = sans(16, 24, FontWeight.Bold, 0.1),
    titleSmallEmphasized = sans(14, 20, FontWeight.Bold, 0.1),
    headlineSmallEmphasized = ser(24, 30, FontWeight.SemiBold),
    headlineMediumEmphasized = ser(28, 34, FontWeight.SemiBold, -0.2),
)

/** M3 shape scale: 4 / 8 / 12 / 16 / 20 / 28 / 32 / 48 dp. Cards use medium (12); hero surfaces use the larger steps. */
val DocShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    largeIncreased = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
    extraLargeIncreased = RoundedCornerShape(32.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)
