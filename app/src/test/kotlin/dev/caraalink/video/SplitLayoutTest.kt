package dev.caraalink.video

import org.junit.Assert.assertEquals
import org.junit.Test

/** The divider arithmetic, without a device: where the panels split and how a drag moves it. */
class SplitLayoutTest {

    @Test
    fun theLeftPanelGetsItsShareOfTheWidthLeftAfterTheDivider() {
        assertEquals(1248, SplitLayout.leftWidth(1936, 16, 0.65f))
        assertEquals(0, SplitLayout.leftWidth(10, 16, 0.5f))
    }

    @Test
    fun aDragMovesTheRatioByTheDistanceOverTheUsableWidth() {
        assertEquals(0.75f, SplitLayout.applyDrag(0.65f, 192f, 1936, 16), 0.001f)
        assertEquals(0.55f, SplitLayout.applyDrag(0.65f, -192f, 1936, 16), 0.001f)
    }

    @Test
    fun aDragPastTheEdgeStaysInsideTheScreen() {
        assertEquals(1f, SplitLayout.applyDrag(0.9f, 5000f, 1936, 16), 0f)
        assertEquals(0f, SplitLayout.applyDrag(0.1f, -5000f, 1936, 16), 0f)
    }

    @Test
    fun lettingGoAtTheEdgeHidesThePanelOnThatSideOnly() {
        // Panel on the right: dragging the divider right past 90% hides it.
        assertEquals(true, SplitLayout.collapses(0.95f, panelOnRight = true))
        assertEquals(false, SplitLayout.collapses(0.85f, panelOnRight = true))
        assertEquals(false, SplitLayout.collapses(0.02f, panelOnRight = true))
        // Panel on the left: dragging left past 10% hides it.
        assertEquals(true, SplitLayout.collapses(0.05f, panelOnRight = false))
        assertEquals(false, SplitLayout.collapses(0.95f, panelOnRight = false))
    }
}
