package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class ServiceBookStatusTabTest {

    private fun day(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, 9, 0) }.timeInMillis

    @Test
    fun nextIsTheLastOnePlusEachInterval() {
        // Oil changed 18 Jun 2026 at 19,620 km, every 5,000 km or 6 months: next 18 Dec 2026 or 24,620 km.
        val next = ServiceBook.next(day(2026, 6, 18), 19_620_000L, everyKm = 5_000, everyMonths = 6)
        assertEquals(day(2026, 12, 18), next.atMs)
        assertEquals(24_620_000L, next.atOdoM)
    }

    @Test
    fun anIntervalNotTrackedHasNoNext() {
        // "Tidak" for kilometres, and the battery, which only counts months.
        val next = ServiceBook.next(day(2026, 1, 1), 1_000_000L, everyKm = 0, everyMonths = 24)
        assertNull(next.atOdoM)
        assertEquals(day(2028, 1, 1), next.atMs)
    }

    @Test
    fun theRingCountsEachItemOnce() {
        val k = ServiceBook.Kind.OIL
        val statuses = listOf(
            ServiceBook.Status(k, set = true, kmLeft = -10, daysLeft = 30), // late
            ServiceBook.Status(k, set = true, kmLeft = 100, daysLeft = 90), // soon (km)
            ServiceBook.Status(k, set = true, kmLeft = 4_000, daysLeft = 120), // fine
            ServiceBook.Status(k, set = false, kmLeft = null, daysLeft = null), // not set
        )
        val c = ServiceBook.counts(statuses)
        assertEquals(1, c.late)
        assertEquals(1, c.soon)
        assertEquals(1, c.ok)
        assertEquals(1, c.unset)
        assertEquals(2, c.attention)
    }
}
