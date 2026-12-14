package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The info pill shows the most pressing thing, and the weather only when nothing else needs saying. */
class PanelInfoTest {

    private fun item(kind: PanelInfo.Kind) = PanelInfo.Item(kind, kind.name)

    @Test
    fun aWarningBeatsEverythingElse() {
        val all = PanelInfo.pick(item(PanelInfo.Kind.ALERT), item(PanelInfo.Kind.ODD_EVEN), item(PanelInfo.Kind.SERVICE), item(PanelInfo.Kind.WEATHER))
        assertEquals(PanelInfo.Kind.ALERT, all?.kind)
    }

    @Test
    fun theWeatherIsTheLastResort() {
        assertEquals(PanelInfo.Kind.SERVICE, PanelInfo.pick(null, null, item(PanelInfo.Kind.SERVICE), item(PanelInfo.Kind.WEATHER))?.kind)
        assertEquals(PanelInfo.Kind.WEATHER, PanelInfo.pick(null, null, null, item(PanelInfo.Kind.WEATHER))?.kind)
        assertNull(PanelInfo.pick(null, null, null, null))
    }

    @Test
    fun openMeteoReadsAsTemperatureAndSky() {
        val now = Weather.parse("""{"current":{"time":"2026-12-13T13:00","temperature_2m":27.4,"weather_code":63}}""", 5L)

        assertEquals(27.4, now!!.tempC, 0.0)
        assertEquals(Weather.Sky.RAIN, now.sky)
        assertEquals(Weather.Sky.THUNDER, Weather.sky(95))
        assertEquals(Weather.Sky.CLOUDY, Weather.sky(3))
        assertNull(Weather.parse("rubbish", 0L))
    }
}
