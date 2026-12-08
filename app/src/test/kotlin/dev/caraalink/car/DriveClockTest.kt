package dev.caraalink.car

import dev.caraalink.car.DriveClock.Companion.HOUR
import dev.caraalink.car.DriveClock.Companion.MINUTE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DriveClockTest {

    private val drive = 20f // m/s, ~72 km/h
    private val stopped = 0f

    /** Feeds a fix every 5 s for [ms] at [speed]; returns how many reminders came. */
    private fun DriveClock.run(fromMs: Long, ms: Long, speed: Float?): Pair<Long, Int> {
        var t = fromMs
        var reminders = 0
        while (t < fromMs + ms) {
            t += 5_000
            if (onFix(t, speed)) reminders++
        }
        return t to reminders
    }

    @Test
    fun fourHoursOfDrivingAsksForARestOnce() {
        val clock = DriveClock(remindAfterMs = 4 * HOUR)
        clock.onFix(0, drive)
        val (_, early) = clock.run(0, 4 * HOUR - MINUTE, drive)
        assertEquals(0, early)
        val (_, due) = clock.run(4 * HOUR - MINUTE, 2 * MINUTE, drive)
        assertEquals(1, due)
    }

    @Test
    fun aDriverWhoKeepsGoingIsRemindedEveryHalfHour() {
        val clock = DriveClock(remindAfterMs = 4 * HOUR)
        clock.onFix(0, drive)
        val (_, reminders) = clock.run(0, 5 * HOUR + MINUTE, drive)
        assertEquals(3, reminders) // at 4:00, 4:30 and 5:00
    }

    @Test
    fun aTrafficJamIsNotARest() {
        val clock = DriveClock(remindAfterMs = 4 * HOUR)
        clock.onFix(0, drive)
        var (t, _) = clock.run(0, 2 * HOUR, drive)
        t = clock.run(t, 10 * MINUTE, stopped).first
        val (_, reminders) = clock.run(t, 2 * HOUR, drive)
        assertEquals(1, reminders)
    }

    @Test
    fun fifteenMinutesStandingStillStartsTheCountOver() {
        val clock = DriveClock(remindAfterMs = 4 * HOUR)
        clock.onFix(0, drive)
        var (t, _) = clock.run(0, 3 * HOUR, drive)
        t = clock.run(t, 16 * MINUTE, stopped).first
        assertEquals(0, clock.drivingMs)
        val (_, reminders) = clock.run(t, 3 * HOUR, drive)
        assertEquals(0, reminders)
    }

    @Test
    fun aGapWithoutFixesIsNotCountedAsDriving() {
        val clock = DriveClock(remindAfterMs = 4 * HOUR)
        clock.onFix(0, drive)
        assertFalse(clock.onFix(5 * HOUR, drive))
        assertEquals(30_000L, clock.drivingMs)
    }
}
