package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Checked against Kemenag's parameters as served by api.aladhan.com (method 20) for 4 December 2026,
 * which adds no ihtiyat: ours should be the same minute plus the 2-minute ihtiyat, give or take one.
 */
class PrayerTimesTest {

    private fun minutes(hhmm: String) = hhmm.substring(0, 2).toInt() * 60 + hhmm.substring(3).toInt()

    private fun assertNear(expectedNoIhtiyat: List<String>, actualHours: List<Double>) {
        expectedNoIhtiyat.zip(actualHours).forEachIndexed { i, (expected, hours) ->
            val diff = Math.round(hours * 60).toInt() - minutes(expected)
            assertTrue("${PrayerTimes.Prayer.entries[i]}: $expected vs ${hours * 60} (diff $diff)", diff in 1..3)
        }
    }

    @Test
    fun jakartaMatchesKemenag() {
        val times = PrayerTimes.times(2026, 12, 4, -6.2088, 106.8456, 7.0)
        assertNear(listOf("04:04", "11:43", "15:09", "17:57", "19:12"), times)
    }

    @Test
    fun makassarInWitaMatchesKemenag() {
        val times = PrayerTimes.times(2026, 12, 4, -5.1477, 119.4327, 8.0)
        assertNear(listOf("04:16", "11:52", "15:19", "18:04", "19:20"), times)
    }

    @Test
    fun afterIshaTheNextPrayerIsTomorrowsFajr() {
        val jakarta = TimeZone.getTimeZone("Asia/Jakarta")
        val lateEvening = Calendar.getInstance(jakarta).apply { clear(); set(2026, Calendar.DECEMBER, 4, 21, 0) }.timeInMillis

        val next = PrayerTimes.next(lateEvening, -6.2088, 106.8456, jakarta)

        assertEquals(PrayerTimes.Prayer.FAJR, next.prayer)
        val at = Calendar.getInstance(jakarta).apply { timeInMillis = next.atMillis }
        assertEquals(5, at.get(Calendar.DAY_OF_MONTH))
        assertEquals(4, at.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun midAfternoonTheNextPrayerIsAsrWithTheMinutesLeft() {
        val jakarta = TimeZone.getTimeZone("Asia/Jakarta")
        val afternoon = Calendar.getInstance(jakarta).apply { clear(); set(2026, Calendar.DECEMBER, 4, 14, 50) }.timeInMillis

        val next = PrayerTimes.next(afternoon, -6.2088, 106.8456, jakarta)

        assertEquals(PrayerTimes.Prayer.ASR, next.prayer)
        assertTrue("minutes left ${next.minutesLeft}", next.minutesLeft in 20..23)
    }
}
