package dev.caraalink.settings

import dev.caraalink.settings.AppSettings.Quality
import org.junit.Assert.assertEquals
import org.junit.Test

class QualityPresetTest {

    @Test
    fun `Lancar is the light 720p stream`() {
        assertEquals(Triple("2500", true, true), AppSettings.qualityValues(Quality.SMOOTH))
    }

    @Test
    fun `Jernih is the full-size higher-bitrate stream`() {
        assertEquals(Triple("6000", false, false), AppSettings.qualityValues(Quality.CLEAR))
    }

    @Test
    fun theStoredValuesNameTheirPresetOrManual() {
        assertEquals(AppSettings.Quality.SMOOTH, AppSettings.presetOf("2500", true, true, "30"))
        assertEquals(AppSettings.Quality.CLEAR, AppSettings.presetOf("6000", false, false, "30"))
        // Anything tuned by hand is Manual: another bitrate, or 60 fps on a preset's values.
        assertEquals(null, AppSettings.presetOf("4000", false, false, "30"))
        assertEquals(null, AppSettings.presetOf("6000", false, false, "60"))
    }

    @Test
    fun bitrateReadsAsMbpsWithADecimalComma() {
        assertEquals("6", AppSettings.mbpsLabel(6000))
        assertEquals("2,5", AppSettings.mbpsLabel(2500))
    }
}
