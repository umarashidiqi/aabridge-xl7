package dev.caraalink.appdisplay

import org.junit.Assert.assertEquals
import org.junit.Test

class DrawStateTest {
    private fun window(pkg: String, display: Int, type: String, state: String, visible: Boolean) = """
  Window #0 Window{948e8f u0 $pkg/$pkg.MainActivity}:
    mDisplayId=$display taskId=583 mSession=Session{7cbdfe0 7869:u0a10207}
    mAttrs={(0,0)(fillxfill) sim={adjust=resize} ty=$type fmt=TRANSLUCENT
    mHasSurface=true isReadyForDisplay()=true mWindowRemovalAllowed=false
      Surface: shown=true      mDrawState=$state       mLastHidden=false
    isVisible=$visible
"""

    @Test
    fun aDrawnAppOnTheCarDisplay() = assertEquals(
        "com.google.android.youtube HAS_DRAWN visible",
        AppDisplayService.drawStateOn(window("com.google.android.youtube", 120, "BASE_APPLICATION", "HAS_DRAWN", true), 120),
    )

    @Test
    fun theVisibleWindowWinsOverAHiddenOneBehindIt() {
        val dump = window("com.facebook.katana", 120, "BASE_APPLICATION", "NO_SURFACE", false) +
            window("com.instagram.android", 120, "BASE_APPLICATION", "DRAW_PENDING", true)
        assertEquals("com.instagram.android DRAW_PENDING visible", AppDisplayService.drawStateOn(dump, 120))
    }

    @Test
    fun otherDisplaysAndNonAppWindowsAreIgnored() {
        val dump = window("com.google.android.youtube", 0, "BASE_APPLICATION", "HAS_DRAWN", true) +
            window("com.android.systemui", 120, "STATUS_BAR", "HAS_DRAWN", true)
        assertEquals("none", AppDisplayService.drawStateOn(dump, 120))
        // 12 is not 120: the display id is matched whole.
        assertEquals("none", AppDisplayService.drawStateOn(window("a.b", 120, "BASE_APPLICATION", "HAS_DRAWN", true), 12))
    }
}
