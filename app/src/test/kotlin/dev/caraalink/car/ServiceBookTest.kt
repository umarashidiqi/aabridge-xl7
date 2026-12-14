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

    @Test
    fun papersRemindAMonthAheadExceptTheStnkTax() {
        val insurance = ServiceBook.datedStatus(ServiceBook.Kind.INSURANCE, start + 30 * day, start)
        val stnk = ServiceBook.datedStatus(ServiceBook.Kind.STNK, start + 30 * day, start)

        assertTrue(insurance.due)
        assertFalse(stnk.due)
    }

    @Test
    fun lateOnlyOncePastTheDateOrTheKilometres() {
        assertFalse(ServiceBook.datedStatus(ServiceBook.Kind.SIM, start, start).late)
        assertTrue(ServiceBook.datedStatus(ServiceBook.Kind.SIM, start - day, start).late)
        assertTrue(ServiceBook.status(oil, start, 0, 5_000, 6, 5_100_000, start + day).late)
    }

    @Test
    fun aBatteryCountsOnlyMonths() {
        val s = ServiceBook.status(ServiceBook.Kind.BATTERY, start, 0, 0, 24, 90_000_000, start + day)

        assertNull(s.kmLeft)
        assertFalse(s.due)
    }

    @Test
    fun theBarShowsTheNearerOfKmAndDays() {
        val s = ServiceBook.Status(oil, set = true, kmLeft = 1_000, daysLeft = 150)

        assertEquals(0.2f, ServiceBook.leftFraction(s, 5_000, 6)!!, 0.001f)
        assertNull(ServiceBook.leftFraction(ServiceBook.Status(oil, false, null, null), 5_000, 6))
    }

    @Test
    fun theNotificationComesOnAFewDaysNotEveryDay() {
        val today = 20_000
        fun stnk(days: Int) = ServiceBook.Status(ServiceBook.Kind.STNK, set = true, kmLeft = null, daysLeft = days)

        assertTrue("first day due", ServiceBook.shouldNotify(stnk(14), -1, today))
        assertFalse("not twice a day", ServiceBook.shouldNotify(stnk(14), today, today))
        assertFalse("not the next day", ServiceBook.shouldNotify(stnk(13), today - 1, today))
        assertTrue("a week before", ServiceBook.shouldNotify(stnk(7), today - 1, today))
        assertTrue("a day before", ServiceBook.shouldNotify(stnk(1), today - 1, today))
        assertTrue("on the day", ServiceBook.shouldNotify(stnk(0), today - 1, today))
        assertFalse("late, within the week", ServiceBook.shouldNotify(stnk(-3), today - 3, today))
        assertTrue("late, a week on", ServiceBook.shouldNotify(stnk(-7), today - 7, today))
        assertFalse("not due", ServiceBook.shouldNotify(stnk(40), -1, today))
    }

    @Test
    fun theMostUrgentComeFirst() {
        fun paper(kind: ServiceBook.Kind, days: Int) = ServiceBook.Status(kind, set = true, kmLeft = null, daysLeft = days)
        val lateTax = paper(ServiceBook.Kind.STNK, -1)
        val plate = paper(ServiceBook.Kind.PLATE, 25)
        val sim = paper(ServiceBook.Kind.SIM, 1)
        val oil = ServiceBook.Status(oil, set = true, kmLeft = 200, daysLeft = 180)

        val order = listOf(plate, oil, sim, lateTax).sortedWith(ServiceBook.URGENCY)

        assertEquals(listOf(lateTax, sim, oil, plate), order)
    }
}
