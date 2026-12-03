package dev.caraalink.ui

import dev.caraalink.R
import dev.caraalink.ui.theme.DailyGreeting
import dev.caraalink.ui.theme.DayPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class DailyGreetingTest {

    private fun part(h: Int, m: Int) = DailyGreeting.part(LocalTime.of(h, m))

    @Test
    fun theHoursOfTheDay() {
        assertEquals(DayPart.NIGHT, part(3, 59))
        assertEquals(DayPart.MORNING, part(4, 0))
        assertEquals(DayPart.MORNING, part(10, 59))
        assertEquals(DayPart.NOON, part(11, 0))
        assertEquals(DayPart.NOON, part(14, 59))
        assertEquals(DayPart.EVENING, part(15, 0))
        assertEquals(DayPart.EVENING, part(17, 59))
        assertEquals(DayPart.NIGHT, part(18, 0))
    }

    // 7 Dec 2026 is a Monday.
    private fun on(day: Int, h: Int) = DailyGreeting.message(LocalDateTime.of(2026, 12, day, h, 0))

    @Test
    fun theDaysOfTheWeek() {
        assertEquals(R.string.greet_monday, on(7, 7))
        assertNull(on(7, 13))
        assertNull(on(9, 8)) // Wednesday
        assertNull(on(11, 10)) // Friday morning
        assertEquals(R.string.greet_friday, on(11, 16))
        assertEquals(R.string.greet_weekend, on(12, 9)) // Saturday
        assertEquals(R.string.greet_weekend, on(13, 14)) // Sunday, before three
        assertEquals(R.string.greet_sunday_evening, on(13, 19))
    }
}
