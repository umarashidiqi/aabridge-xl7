package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** The trip book keeps every drive once, the newest first, and never grows past its cap. */
class TripBookTest {

    private val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    private fun at(y: Int, m: Int, d: Int): Long =
        (utc.clone() as Calendar).apply { clear(); set(y, m - 1, d, 8, 0) }.timeInMillis

    @Test
    fun aNewDriveGoesFirstAndTheOldestFallsOff() {
        val many = (1..TripBook.MAX_TRIPS).map { Trip(it.toLong(), it.toLong(), 1000) }
        val after = TripBook.add(many, Trip(999, 999, 5000))

        assertEquals(TripBook.MAX_TRIPS, after.size)
        assertEquals(999L, after.first().startMs)
        assertEquals(TripBook.MAX_TRIPS - 1L, after.last().startMs)
    }

    @Test
    fun thisMonthCountsOnlyThisMonthsDrives() {
        val trips = listOf(
            Trip(at(2026, 12, 2), at(2026, 12, 2), 12_000),
            Trip(at(2026, 12, 10), at(2026, 12, 10), 3_000),
            Trip(at(2026, 11, 30), at(2026, 11, 30), 50_000),
        )

        assertEquals(15_000L, TripBook.metersThisMonth(trips, at(2026, 12, 13), utc.clone() as Calendar))
    }

    @Test
    fun theStoredListReadsBackTheSame() {
        val trips = listOf(Trip(1, 2, 3000, -6.2, 106.8), Trip(4, 5, 600))
        val back = TripBook.decode(TripBook.encode(trips))

        assertEquals(trips, back)
        assertNull(back[1].endLat)
        assertTrue(TripBook.decode("rubbish").isEmpty())
        assertTrue(TripBook.decode(null).isEmpty())
    }

    @Test
    fun theCsvHasAHeaderAndOneLinePerDrive() {
        val csv = TripBook.csv(listOf(Trip(0, 30 * 60_000L, 12_345, -6.2, 106.8))) { it.toString() }
        val lines = csv.trim().lines()

        assertEquals(2, lines.size)
        assertEquals("0,1800000,12.3,30,-6.20000 106.80000", lines[1])
    }

    @Test
    fun eachMetreIsHandedToTheBookOnce() {
        DriveStats.reset(0L)
        DriveStats.onFix(-6.2000, 106.8000, 10f, 5f, 0L)
        DriveStats.onFix(-6.2090, 106.8000, 10f, 5f, 60_000L) // about 1 km south
        val first = DriveStats.takeUnflushed()

        assertTrue(first > 900)
        assertEquals(0.0, DriveStats.takeUnflushed(), 0.0)
        DriveStats.reset(0L)
        assertEquals(0.0, DriveStats.takeUnflushed(), 0.0)
        assertFalse(first.isNaN())
    }
}
