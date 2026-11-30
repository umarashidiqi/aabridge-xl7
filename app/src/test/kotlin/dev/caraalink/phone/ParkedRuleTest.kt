package dev.caraalink.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParkedRuleTest {

    @Test fun parkedWithAFreshFixMayStart() = assertTrue(ParkedRule.mayStart(0.3f, 2_000))

    @Test fun drivingWithAFreshFixMayNotStart() = assertFalse(ParkedRule.mayStart(8f, 2_000))

    @Test fun noFixAtAllMayStart() = assertTrue(ParkedRule.mayStart(null, null))

    @Test fun aStaleFixIsIgnored() = assertTrue(ParkedRule.mayStart(20f, 60_000))

    @Test fun walkingPaceInACarParkDoesNotStopIt() = assertFalse(ParkedRule.mustStop(2f, 1_000))

    @Test fun drivingOffStopsIt() = assertTrue(ParkedRule.mustStop(4f, 1_000))

    @Test fun aFixWithoutSpeedNeverStopsIt() = assertFalse(ParkedRule.mustStop(null, 1_000))
}
