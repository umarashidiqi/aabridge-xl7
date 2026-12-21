package dev.caraalink.link

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** States as the 2026-12-21 drive logged them after a launch. */
class DrawnCheckTest {
    @Test
    fun aDrawnAppIsFine() = assertTrue(CarSession.drawnOk("com.google.android.youtube HAS_DRAWN visible"))

    @Test
    fun whatLeavesTheCarScreenBlackIsNot() {
        assertFalse(CarSession.drawnOk("com.android.chrome DRAW_PENDING visible"))
        assertFalse(CarSession.drawnOk("com.facebook.katana COMMIT_DRAW_PENDING visible"))
        assertFalse(CarSession.drawnOk("com.spotify.music NO_SURFACE hidden"))
        assertFalse(CarSession.drawnOk("none"))
        assertFalse(CarSession.drawnOk("no display"))
    }

    @Test
    fun anOlderServiceWithoutTheCheckIsLeftAlone() =
        assertTrue(CarSession.drawnOk("unknown (java.lang.SecurityException)"))
}
