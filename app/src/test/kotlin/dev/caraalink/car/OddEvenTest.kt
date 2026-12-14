package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Odd-even warns only on weekdays, in its hours, in Jakarta, for a plate that does not match the date. */
class OddEvenTest {

    // Monday 14 December 2026: an even date.
    private fun mon(h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, 14, h, m)

    @Test
    fun theLastDigitOfTheNumberCounts() {
        assertEquals(4, OddEven.lastDigit("B 1234 XYZ"))
        assertEquals(7, OddEven.lastDigit("b1237abc"))
        assertNull(OddEven.lastDigit("tanpa angka"))
        assertNull(OddEven.lastDigit(null))
    }

    @Test
    fun anOddPlateOnAnEvenDateIsWarnedInTheMorningHours() {
        assertEquals(OddEven.State.NOW, OddEven.state("B 1235 XYZ", mon(7), inJakarta = true))
        assertEquals(OddEven.State.SOON, OddEven.state("B 1235 XYZ", mon(5, 45), inJakarta = true))
        assertEquals(OddEven.State.NONE, OddEven.state("B 1235 XYZ", mon(11), inJakarta = true))
        assertEquals(OddEven.State.NOW, OddEven.state("B 1235 XYZ", mon(20, 59), inJakarta = true))
        assertEquals(OddEven.State.NONE, OddEven.state("B 1235 XYZ", mon(21), inJakarta = true))
    }

    @Test
    fun aMatchingPlateOutsideJakartaOrAtTheWeekendIsFree() {
        assertEquals(OddEven.State.NONE, OddEven.state("B 1234 XYZ", mon(7), inJakarta = true))
        assertEquals(OddEven.State.NONE, OddEven.state("B 1235 XYZ", mon(7), inJakarta = false))
        assertEquals(OddEven.State.NONE, OddEven.state("B 1235 XYZ", LocalDateTime.of(2026, 12, 12, 7, 0), inJakarta = true))
        assertEquals(OddEven.State.NONE, OddEven.state("B 1234 XYZ", LocalDateTime.of(2026, 12, 25, 7, 0), inJakarta = true))
    }

    @Test
    fun jakartaIsARoughBox() {
        assertTrue(OddEven.inJakarta(-6.2, 106.8))
        assertFalse(OddEven.inJakarta(-6.6, 106.8)) // Bogor
    }
}
