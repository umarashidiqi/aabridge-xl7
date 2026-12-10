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

    @Test
    fun splitTheChildrenSitEitherSideOfTheDivider() {
        assertEquals(0 to 1248, SplitLayout.childBounds(0, 1936, 16, 0.65f, panelIndex = 1, maximized = false))
        assertEquals(1264 to 1936, SplitLayout.childBounds(1, 1936, 16, 0.65f, panelIndex = 1, maximized = false))
    }

    @Test
    fun aMaximizedPanelCoversTheScreenAndTheOtherSideWaitsOffScreenAtItsSize() {
        assertEquals(0 to 1936, SplitLayout.childBounds(1, 1936, 16, 0.65f, panelIndex = 1, maximized = true))
        assertEquals(1936 to 1936 + 1248, SplitLayout.childBounds(0, 1936, 16, 0.65f, panelIndex = 1, maximized = true))
        // Panel on the left: Android Auto (child 1) keeps its 672 px off screen.
        assertEquals(0 to 1936, SplitLayout.childBounds(0, 1936, 16, 0.35f, panelIndex = 0, maximized = true))
        assertEquals(1936 to 1936 + 1936 - 16 - 672, SplitLayout.childBounds(1, 1936, 16, 0.35f, panelIndex = 0, maximized = true))
    }
}
