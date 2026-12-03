package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParkingFixTest {

    private fun fix(acc: Float, ageMs: Long, lat: Double = 0.0) = Fix(lat, 0.0, acc, ageMs)

    @Test
    fun takesTheMostAccurateRecentFix() {
        val gps = fix(acc = 8f, ageMs = 5_000, lat = 1.0)
        val network = fix(acc = 40f, ageMs = 1_000, lat = 2.0)
        assertEquals(gps, ParkingFix.pick(gps, network))
    }

    @Test
    fun aStaleFixIsNotWhereTheCarStopped() {
        val oldGps = fix(acc = 5f, ageMs = ParkingFix.MAX_AGE_MS + 1)
        val network = fix(acc = 50f, ageMs = 10_000, lat = 2.0)
        assertEquals(network, ParkingFix.pick(oldGps, network))
    }

    @Test
    fun noRecentFixAsksForAFreshOne() {
        assertNull(ParkingFix.pick(null, fix(acc = 5f, ageMs = 10 * 60_000)))
    }

    @Test
    fun equalAccuracyPrefersTheNewer() {
        val older = fix(acc = 10f, ageMs = 60_000, lat = 1.0)
        val newer = fix(acc = 10f, ageMs = 2_000, lat = 2.0)
        assertEquals(newer, ParkingFix.pick(older, newer))
    }
}
