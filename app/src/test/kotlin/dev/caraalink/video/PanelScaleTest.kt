package dev.caraalink.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** panel-v2-spec.md §3: the size factor and the column count across the divider's range. */
class PanelScaleTest {

    private fun fit(w: Float, was: Boolean = false) = PanelScale.compute(w, 540f, was)

    @Test
    fun theScaleFollowsTheSpecTable() {
        assertEquals(0.85f, fit(272f).scale, 0f)
        assertEquals(1.0f, fit(330f).scale, 0f)
        assertEquals(1.15f, fit(500f).scale, 0f)
        assertEquals(1.35f, fit(848f).scale, 0f)
        assertFalse(fit(500f).twoCol)
    }

    @Test
    fun sixHundredSplitsIntoTwoColumns() {
        val f = fit(600f)
        assertTrue(f.twoCol)
        assertEquals(0.95f, f.scale, 0f)
    }

    @Test
    fun twoColumnsHoldDownToFiveHundredEighty() {
        assertTrue(fit(590f, was = true).twoCol)
        assertFalse(fit(590f, was = false).twoCol)
        assertFalse(fit(575f, was = true).twoCol)
    }

    @Test
    fun aShortScreenCapsTheOneColumnScale() {
        assertEquals(0.85f, PanelScale.compute(500f, 380f, false).scale, 0f)
    }

    @Test
    fun durationsAndTimeLeftReadShort() {
        assertEquals("24", PanelFormat.duration(24))
        assertEquals("1:05", PanelFormat.duration(65))
        assertEquals("7j 22m", PanelFormat.left(442))
        assertEquals("7h 22m", PanelFormat.left(442, "h"))
        assertEquals("22m", PanelFormat.left(22))
    }
}
