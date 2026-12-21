package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A place shared from Google Maps: its name, its link, and the pin the link ends on. */
class SharedPlaceTest {

    @Test
    fun aNameAndAddressBeforeTheLink() {
        val s = SharedPlace.parse("Monumen Nasional\nGambir, Jakarta Pusat\nhttps://maps.app.goo.gl/AbCd123")
        assertEquals("Monumen Nasional, Gambir, Jakarta Pusat", s.name)
        assertEquals("https://maps.app.goo.gl/AbCd123", s.link)
    }

    @Test
    fun aLinkAloneTakesTheSubjectAsItsName() {
        val s = SharedPlace.parse("https://maps.app.goo.gl/AbCd123", subject = "Kantor Pusat")
        assertEquals("Kantor Pusat", s.name)
        assertEquals("https://maps.app.goo.gl/AbCd123", s.link)
    }

    @Test
    fun thePinComesBeforeTheMapsCentre() {
        val url = "https://www.google.com/maps/place/Monumen+Nasional/@-6.1753924,106.8249641,17z/data=!3m1!4b1!4m6!3m5!1s0x2e69f5d2e764b12d:0x3d2ad6e1e0e9bcc8!8m2!3d-6.1753924!4d106.8271528"
        assertEquals("-6.1753924,106.8271528", SharedPlace.coordsOf(url))
        assertEquals("Monumen Nasional", SharedPlace.nameOf(url))
    }

    @Test
    fun coordinatesInAQueryOrTheCentre() {
        assertEquals("-7.5666,110.8166", SharedPlace.coordsOf("https://maps.google.com/?q=-7.5666,110.8166"))
        assertEquals("-7.5666,110.8166", SharedPlace.coordsOf("https://www.google.com/maps/@-7.5666,110.8166,15z"))
        // A consent page carries the real address encoded in a parameter.
        assertEquals("-6.2,106.8", SharedPlace.coordsOf("https://consent.google.com/m?continue=https://www.google.com/maps/place/X/%40-6.2,106.8,17z"))
        assertNull(SharedPlace.coordsOf("https://maps.app.goo.gl/AbCd123"))
    }

    @Test
    fun onlyLatLngIsTakenAsCoordinates() {
        assertTrue(SharedPlace.isCoords("-6.1753924,106.8271528"))
        assertFalse(SharedPlace.isCoords("Jl. Pramuka 12, Jakarta"))
    }
}
