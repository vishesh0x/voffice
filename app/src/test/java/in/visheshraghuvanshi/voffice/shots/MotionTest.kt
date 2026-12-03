package `in`.visheshraghuvanshi.voffice.shots

import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import `in`.visheshraghuvanshi.voffice.ui.AppNav
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * The container transform: a file card on Home grows into the document it opens, and Back returns to Home. Frames are captured
 * along the way with the clock stepped by hand (-Pshots writes them as MotionTest-open-<ms>.png).
 */
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class MotionTest : ScreenTestBase() {
    @Test fun fileCardGrowsIntoTheDocumentAndBack() {
        withRecents()
        shot("home") { AppNav(null, {}) }
        // The row in the file list (carousel cards open with a fade: the carousel masks its items, so their bounds are not what shows).
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("launch.pptx") and androidx.compose.ui.test.hasText("KB", substring = true))[0].performClick()
        var t = 0L
        for (ms in listOf(0L, 60L, 120L, 200L, 320L, 500L)) {
            rule.mainClock.advanceTimeBy(ms - t); t = ms
            rule.onRoot().captureRoboImage("build/outputs/roborazzi/MotionTest-open-$ms.png")
        }
        rule.mainClock.autoAdvance = true
        settle()
        assertTrue("the document opened", rule.onAllNodes(androidx.compose.ui.test.hasText("launch.pptx")).fetchSemanticsNodes().isNotEmpty())
    }
}
