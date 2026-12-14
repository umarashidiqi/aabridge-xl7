package dev.caraalink.ui

import dev.caraalink.ui.theme.AccentPalette
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Green is everyone's; the other colours wait for a donation, unless the build has no gate. */
class AccentPaletteTest {

    @Test
    fun greenIsAlwaysAllowed() {
        assertTrue(AccentPalette.allowed(AccentPalette.GREEN, unlocked = false, gateOn = true))
    }

    @Test
    fun aDonorColourNeedsTheUnlock() {
        assertFalse(AccentPalette.allowed(AccentPalette.GOLD, unlocked = false, gateOn = true))
        assertTrue(AccentPalette.allowed(AccentPalette.GOLD, unlocked = true, gateOn = true))
    }

    @Test
    fun aBuildWithoutTheGateLocksNothing() {
        assertTrue(AccentPalette.allowed(AccentPalette.VIOLET, unlocked = false, gateOn = false))
    }
}
