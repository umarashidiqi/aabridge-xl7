package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Oil, service and STNK come due by kilometres or by time, whichever is first. */
class ServiceBookTest {

    private val day = 24 * 60 * 60 * 1000L
    private val start = 1_780_000_000_000L
    private val oil = ServiceBook.Kind.OIL

    @Test
    fun nothingIsDueUntilTheLastOneIsRecorded() {
        val s = ServiceBook.status(oil, null, 0, 5_000, 6, 99_000_000, start)

        assertFalse(s.set)
        assertFalse(s.due)
        assertNull(s.kmLeft)
    }

    @Test
    fun kilometresCountFromTheLastChange() {
        val s = ServiceBook.status(oil, start, 10_000_000, 5_000, 6, 14_000_000, start + day)

        assertEquals(1_000, s.kmLeft)
        assertFalse(s.due)
    }

    @Test
    fun aFewHundredKmLeftIsDue() {
        val s = ServiceBook.status(oil, start, 0, 5_000, 6, 4_800_000, start + day)

        assertEquals(200, s.kmLeft)
        assertTrue(s.due)
    }

    @Test
    fun monthsCanCallItBeforeTheKilometres() {
        val sixMonthsLater = ServiceBook.addMonths(start, 6)
        val s = ServiceBook.status(oil, start, 0, 5_000, 6, 1_000_000, sixMonthsLater - 3 * day)

        assertEquals(3, s.daysLeft)
        assertTrue(s.due)
    }

    @Test
    fun theStnkIsAnnouncedTwoWeeksAhead() {
        assertFalse(ServiceBook.stnkStatus(start + 20 * day, start).due)
        assertTrue(ServiceBook.stnkStatus(start + 14 * day, start).due)
        assertEquals(-2, ServiceBook.stnkStatus(start - 2 * day, start).daysLeft)
        assertFalse(ServiceBook.stnkStatus(null, start).set)
    }

    @Test
    fun aPartDayCountsAsOne() {
        assertEquals(1, ServiceBook.daysUntil(start + 1, start))
        assertEquals(0, ServiceBook.daysUntil(start, start))
    }
}
