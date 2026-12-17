package dev.caraalink.appdisplay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersiveTest {
    private fun window(display: Int, type: String, visible: Boolean, hidden: String?) = """
  Window #0 Window{948e8f u0 com.google.android.youtube/com.google.android.youtube.app.honeycomb.Shell${'$'}HomeActivity}:
    mDisplayId=$display taskId=583 mSession=Session{7cbdfe0 7869:u0a10207}
    mAttrs={(0,0)(fillxfill) sim={adjust=resize} ty=$type fmt=TRANSLUCENT
      fl=LAYOUT_IN_SCREEN}
    isOnScreen=true
    isVisible=$visible
""" + (hidden?.let { "    Requested non-default-visibility types: $it\n" } ?: "")

    @Test
    fun youtubeFullScreenOnTheCarDisplayCounts() =
        assertTrue(AppDisplayService.immersiveOn(window(120, "BASE_APPLICATION", true, "statusBars navigationBars"), 120))

    @Test
    fun theSameOnAnotherDisplayDoesNot() =
        assertFalse(AppDisplayService.immersiveOn(window(0, "BASE_APPLICATION", true, "statusBars navigationBars"), 120))

    @Test
    fun barsShownOrOnlyTheKeyboardHiddenDoNot() {
        assertFalse(AppDisplayService.immersiveOn(window(120, "BASE_APPLICATION", true, null), 120))
        assertFalse(AppDisplayService.immersiveOn(window(120, "BASE_APPLICATION", true, "ime"), 120))
    }

    @Test
    fun aHiddenWindowOrAPopupDoesNot() {
        assertFalse(AppDisplayService.immersiveOn(window(120, "BASE_APPLICATION", false, "statusBars"), 120))
        assertFalse(AppDisplayService.immersiveOn(window(120, "APPLICATION_PANEL", true, "statusBars"), 120))
    }
}
