package `in`.visheshraghuvanshi.voffice.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cell text stays readable whatever is behind it: the dark theme's grid, a file's fill, a selected cell. */
class CellInkTest {
    private val darkGrid = Color(0xFF131318); private val lightGrid = Color(0xFFFCF8FF)
    private val onDark = Color(0xFFE5E1E9); private val onLight = Color(0xFF1B1B1F)

    @Test fun ownColourIsKeptWhereItReads() {
        assertEquals(Color(0xFFC00000), cellInk(0xFFC00000.toInt(), lightGrid, true, onLight))
        assertEquals(Color(0xFFFFC000), cellInk(0xFFFFC000.toInt(), darkGrid, true, onDark))
    }

    @Test fun blackTextOnTheDarkGridBecomesLight() {
        val ink = cellInk(0xFF000000.toInt(), darkGrid, true, onDark)
        assertEquals(onDark, ink); assertTrue(contrast(ink, darkGrid) > 7f)
    }

    @Test fun fillsGetInkByTheirLightness() {
        assertTrue(cellInk(0, Color(0xFFFDE99B), false, onDark).luminance() < 0.1f)   // light fill in dark mode: dark ink
        assertEquals(Color.White, cellInk(0, Color(0xFF004561), false, onLight))      // dark fill in light mode: white ink
        assertEquals(Color.White, cellInk(0xFF004561.toInt(), Color(0xFF004561), false, onLight))   // text the colour of its fill
    }
}
