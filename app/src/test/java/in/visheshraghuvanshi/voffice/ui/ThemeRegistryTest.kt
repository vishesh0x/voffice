package `in`.visheshraghuvanshi.voffice.ui

import `in`.visheshraghuvanshi.voffice.ui.theme.AppThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Themes are stored by id: ids must be unique and stable, unknown or missing ids fall back to the default. */
class ThemeRegistryTest {
    @Test fun idsAndFallback() {
        val ids = AppThemes.all.map { it.id }
        assertEquals(ids.toSet().size, ids.size)
        assertEquals(listOf("paper", "classic"), ids.take(2))   // released ids: never rename
        assertEquals(AppThemes.default, AppThemes.byId(null))
        assertEquals(AppThemes.default, AppThemes.byId("gone"))
        assertEquals(AppThemes.Classic, AppThemes.byId("classic"))
        assertTrue(AppThemes.default in AppThemes.all)
    }
}
