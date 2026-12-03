package dev.caraalink.car

import dev.caraalink.connection.CarLink
import org.junit.Assert.assertEquals
import org.junit.Test

class CarLeftRuleTest {

    private fun decide(
        streamed: Boolean = true,
        carLeft: Boolean = true,
        link: CarLink = CarLink.HOTSPOT,
        hasFix: Boolean = true,
        hotspotOn: Boolean = true,
        parking: Boolean = true,
        reminder: Boolean = true,
    ) = CarLeft.decide(streamed, carLeft, link, hasFix, hotspotOn, parking, reminder)

    @Test
    fun leavingAfterADriveOverTheHotspotPostsBoth() {
        assertEquals(CarLeft.Decision(parking = true, hotspot = true), decide())
    }

    @Test
    fun tappingDisconnectIsNotLeaving() {
        assertEquals(CarLeft.Decision(parking = false, hotspot = false), decide(carLeft = false))
    }

    @Test
    fun aCarThatNeverShowedUpWasNeverParked() {
        assertEquals(CarLeft.Decision(parking = false, hotspot = false), decide(streamed = false))
    }

    @Test
    fun theCableNeedsNoHotspotReminder() {
        assertEquals(CarLeft.Decision(parking = true, hotspot = false), decide(link = CarLink.USB))
    }

    @Test
    fun aHotspotAlreadyOffNeedsNoReminder() {
        assertEquals(CarLeft.Decision(parking = true, hotspot = false), decide(hotspotOn = false))
    }

    @Test
    fun noFixNoParkingNote() {
        assertEquals(CarLeft.Decision(parking = false, hotspot = true), decide(hasFix = false))
    }

    @Test
    fun eachNoteCanBeTurnedOff() {
        assertEquals(CarLeft.Decision(parking = false, hotspot = false), decide(parking = false, reminder = false))
    }
}
