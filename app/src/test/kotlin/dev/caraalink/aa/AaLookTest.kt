package dev.caraalink.aa

import dev.caraalink.aa.AaLook.Theme
import dev.caraalink.aa.AaLook.UiSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AaLookTest {

    @Test fun normalSizeKeepsTheBaseDensity() = assertEquals(213, AaLook.uiSizeDpi(AaLook.baseDpi(1280, 720), UiSize.NORMAL))

    @Test fun largerSizesDeclareLessDensity() {
        val base = AaLook.baseDpi(1280, 720)
        assertTrue(AaLook.uiSizeDpi(base, UiSize.LARGE) < AaLook.uiSizeDpi(base, UiSize.NORMAL))
        assertTrue(AaLook.uiSizeDpi(base, UiSize.XLARGE) < AaLook.uiSizeDpi(base, UiSize.LARGE))
        assertTrue(AaLook.uiSizeDpi(base, UiSize.SMALL) > AaLook.uiSizeDpi(base, UiSize.NORMAL))
    }

    @Test fun densityStaysInAndroidAutosRange() {
        assertEquals(120, AaLook.uiSizeDpi(100, UiSize.XLARGE))
        assertEquals(320, AaLook.uiSizeDpi(400, UiSize.SMALL))
    }

    @Test fun themes() {
        assertEquals(true, AaLook.nightFor(Theme.SUN, sunNight = true, phoneNight = false))
        assertNull(AaLook.nightFor(Theme.SUN, sunNight = null, phoneNight = true))
        assertEquals(true, AaLook.nightFor(Theme.PHONE, sunNight = false, phoneNight = true))
        assertEquals(false, AaLook.nightFor(Theme.DAY, sunNight = true, phoneNight = true))
        assertEquals(true, AaLook.nightFor(Theme.NIGHT, sunNight = false, phoneNight = false))
    }

    @Test fun unknownKeysFallBackToDefaults() {
        assertEquals(UiSize.NORMAL, AaLook.uiSize(null))
        assertEquals(Theme.SUN, AaLook.theme("weird"))
    }

    @Test fun names() {
        assertEquals("Suzuki XL7", AaLook.cleanName("   ", "Suzuki XL7"))
        assertEquals("Mobil Ayah", AaLook.cleanName("  Mobil Ayah ", "x"))
        assertEquals(AaLook.NAME_MAX, AaLook.cleanName("a".repeat(40), "x").length)
    }

    @Test fun anUntouchedPanelNeedsNoColourLayer() = assertNull(AaLook.colorMatrix(AaLook.Color()))

    @Test fun brightnessLiftsEveryChannelEqually() {
        val m = AaLook.colorMatrix(AaLook.Color(brightness = 20))!!
        assertEquals(1f, m[0], 0.001f)
        assertEquals(51f, m[4], 0.001f)
        assertEquals(51f, m[9], 0.001f)
        assertEquals(51f, m[14], 0.001f)
        assertEquals(1f, m[18], 0.001f)
    }

    @Test fun contrastPivotsOnMidGreySoGreyStaysGrey() {
        val m = AaLook.colorMatrix(AaLook.Color(contrast = 130))!!
        assertEquals(128f, 128f * m[0] + m[4], 0.01f)
        assertTrue(255f * m[0] + m[4] > 255f)
    }

    @Test fun aChannelGainOnlyTouchesItsOwnChannel() {
        val m = AaLook.colorMatrix(AaLook.Color(blue = 80))!!
        assertEquals(1f, m[0], 0.001f)
        assertEquals(1f, m[6], 0.001f)
        assertEquals(0.8f, m[12], 0.001f)
    }
}
