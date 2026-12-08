package dev.caraalink.car

import dev.caraalink.car.PhoneHealth.Alert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneHealthTest {

    private val min = 60_000L

    @Test
    fun aHotPhoneIsWarnedOnceThenEveryHalfHour() {
        val h = PhoneHealth()
        assertEquals(Alert.HOT, h.onBattery(0, 42.5f, 80, charging = true))
        assertNull(h.onBattery(10 * min, 43f, 80, charging = true))
        assertEquals(Alert.HOT, h.onBattery(31 * min, 43f, 80, charging = true))
    }

    @Test
    fun itHasToCoolDownBeforeASecondFirstWarning() {
        val h = PhoneHealth()
        h.onBattery(0, 42f, 80, charging = true)
        assertNull(h.onBattery(min, 40f, 80, charging = true))
        assertNull(h.onBattery(2 * min, 42f, 80, charging = true)) // never went below 39
        h.onBattery(3 * min, 38f, 80, charging = true)
        assertEquals(Alert.HOT, h.onBattery(4 * min, 42f, 80, charging = true))
    }

    @Test
    fun lowBatteryWarnsAtTwentyAndTenWhileUnplugged() {
        val h = PhoneHealth()
        assertNull(h.onBattery(0, 30f, 25, charging = false))
        assertEquals(Alert.LOW_20, h.onBattery(min, 30f, 19, charging = false))
        assertNull(h.onBattery(2 * min, 30f, 15, charging = false))
        assertEquals(Alert.LOW_10, h.onBattery(3 * min, 30f, 9, charging = false))
        assertNull(h.onBattery(4 * min, 30f, 5, charging = false))
    }

    @Test
    fun pluggingInStartsTheLowWarningsOver() {
        val h = PhoneHealth()
        h.onBattery(0, 30f, 15, charging = false)
        assertNull(h.onBattery(min, 30f, 15, charging = true))
        assertEquals(Alert.LOW_20, h.onBattery(2 * min, 30f, 15, charging = false))
    }
}
