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
}
