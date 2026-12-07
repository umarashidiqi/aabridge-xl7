package dev.caraalink.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AaNavStatusTest {
    private fun w() = AaProtobuf.Writer()

    @Test
    fun readsTheOldTurnAndDistanceEvents() {
        val turn = AaNavStatus.apply(null, AaNavStatus.MSG_TURN_EVENT, w().string(1, "Jl. Sudirman").int(2, 2).int(3, 4).build())
        val both = AaNavStatus.apply(turn, AaNavStatus.MSG_DISTANCE_EVENT, w().int(1, 1250).int(2, 90).build())
        assertEquals("1.3 km · Jl. Sudirman", both?.line())
    }

    @Test
    fun readsTheNewStateAndPosition() {
        val road = w().string(1, "Tol Jagorawi").build()
        val step = w().message(1, w().int(1, 8).build()).message(2, road).build()
        val state = AaNavStatus.apply(null, AaNavStatus.MSG_STATE, w().message(1, step).build())
        val distance = w().int(1, 400).string(2, "400").int(3, 1).build()
        val position = w().message(1, w().message(1, distance).varint(2, 30).build()).build()
        val next = AaNavStatus.apply(state, AaNavStatus.MSG_CURRENT_POSITION, position)
        assertEquals("400 m · Tol Jagorawi", next?.line())
    }

    @Test
    fun clearsWhenGuidanceStops() {
        val turn = AaNavStatus.apply(null, AaNavStatus.MSG_TURN_EVENT, w().string(1, "Jl. Thamrin").build())
        assertEquals(turn, AaNavStatus.apply(turn, AaNavStatus.MSG_STATUS, w().int(1, 1).build()))
        assertNull(AaNavStatus.apply(turn, AaNavStatus.MSG_STATUS, w().int(1, 2).build()))
    }

    @Test
    fun shortDistancesStayInMeters() {
        assertEquals("80 m", AaNavStatus.apply(null, AaNavStatus.MSG_DISTANCE_EVENT, w().int(1, 80).int(2, 5).build())?.distance)
    }

    @Test
    fun readsWhichWayFromTheOldEvent() {
        val right = AaNavStatus.apply(null, AaNavStatus.MSG_TURN_EVENT, w().string(1, "Jl. Sudirman").int(2, 2).int(3, 4).build())
        assertEquals(Maneuver.RIGHT, right?.maneuver)
        val round = AaNavStatus.apply(null, AaNavStatus.MSG_TURN_EVENT, w().string(1, "Bundaran HI").int(2, 3).int(3, 11).int(5, 2).build())
        assertEquals(Maneuver.ROUNDABOUT, round?.maneuver)
        assertEquals(2, round?.exit)
    }

    @Test
    fun readsWhichWayAndTheDestinationFromTheNewMessages() {
        val step = w().message(1, w().int(1, 8).build()).message(2, w().string(1, "Tol Jagorawi").build()).build()
        val state = AaNavStatus.apply(null, AaNavStatus.MSG_STATE, w().message(1, step).build())
        assertEquals(Maneuver.RIGHT, state?.maneuver)
        val toTurn = w().message(1, w().int(1, 400).build()).build()
        val toEnd = w().message(1, w().int(1, 1300).build()).string(2, "16:57").int(3, 2820).build()
        val next = AaNavStatus.apply(state, AaNavStatus.MSG_CURRENT_POSITION, w().message(1, toTurn).message(2, toEnd).build())
        assertEquals(1300, next?.remainingMeters)
        assertEquals(2820, next?.arriveInSec)
        assertEquals(Maneuver.RIGHT, next?.maneuver)
    }
}
