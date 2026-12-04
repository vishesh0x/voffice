package `in`.visheshraghuvanshi.voffice.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewZoomTest {
    @Test fun staysInRangeAndSnapsToHundred() {
        val z = ViewZoom(0.5f, 2f)
        repeat(10) { z.by(1.25f) }
        assertEquals(2f, z.value)
        repeat(10) { z.by(0.8f) }
        assertEquals(0.5f, z.value)
        z.set(1.02f)
        assertEquals(1f, z.value)
        z.by(1.25f); assertEquals(125, z.percent)
        z.by(0.8f); assertEquals(1f, z.value)       // in and out again lands on exactly 100 %
        z.set(1.6f); z.reset(); assertEquals(1f, z.value)
    }
}
