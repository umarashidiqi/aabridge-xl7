package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The trip distance must not grow while parked, and must not leap with a GPS jump. */
class TripMathTest {

    private val start = DriveStats.Fix(-6.2000, 106.8000, 0L)

    @Test
    fun aParkedPhonesWanderingAddsNothing() {
        val wander = DriveStats.Fix(-6.20002, 106.80002, 1_000L) // about 3 m

        assertEquals(0.0, TripMath.step(start, wander)!!, 0.0)
    }

    @Test
    fun aKilometreOfDrivingCountsAsAKilometre() {
        // 0.009° of latitude is about 1 km; a minute later is 60 km/h.
        val ahead = DriveStats.Fix(-6.2090, 106.8000, 60_000L)

        assertEquals(1000.0, TripMath.step(start, ahead)!!, 10.0)
    }

    @Test
    fun aGpsJumpIsDropped() {
        val jump = DriveStats.Fix(-6.2090, 106.8000, 1_000L) // 1 km in one second

        assertNull(TripMath.step(start, jump))
    }

    @Test
    fun vagueFixesDoNotCount() {
        assertEquals(true, TripMath.precise(8f))
        assertEquals(false, TripMath.precise(80f))
    }

    @Test
    fun aParkedCarAddsNoDistanceEvenWhenTheGpsDrifts() {
        // A parked test drifted 100 m with steps over 5 m; the GPS's own speed said ~0.
        assertEquals(false, TripMath.moving(0.3f))
        assertEquals(true, TripMath.moving(8f))
        assertEquals(true, TripMath.moving(null))
    }
}
