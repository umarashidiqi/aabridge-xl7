package dev.caraalink.ui

import dev.caraalink.ui.theme.Occasion
import dev.caraalink.ui.theme.Occasions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class OccasionsTest {

    private fun on(y: Int, m: Int, d: Int) = Occasions.on(LocalDate.of(y, m, d))

    @Test
    fun christmasAndTheNewYearFollowEachOther() {
        assertNull(on(2026, 12, 19))
        assertEquals(Occasion.CHRISTMAS, on(2026, 12, 20))
        assertEquals(Occasion.CHRISTMAS, on(2026, 12, 26))
        assertNull(on(2026, 12, 28))
        assertEquals(Occasion.NEW_YEAR, on(2026, 12, 31))
        assertEquals(Occasion.NEW_YEAR, on(2027, 1, 2))
        assertNull(on(2027, 1, 3))
    }

    @Test
    fun nyepiTakesItsDayInsideRamadan() {
        assertEquals(Occasion.RAMADAN, on(2027, 3, 7))
        assertEquals(Occasion.NYEPI, on(2027, 3, 8))
        assertEquals(Occasion.EID_FITR, on(2027, 3, 10))
    }

    @Test
    fun theDecreeDatesOf2027() {
        assertEquals(Occasion.IMLEK, on(2027, 2, 6))
        assertEquals(Occasion.EASTER, on(2027, 3, 28))
        assertEquals(Occasion.ASCENSION, on(2027, 5, 6))
        assertEquals(Occasion.EID_ADHA, on(2027, 5, 17))
        assertEquals(Occasion.VESAK, on(2027, 5, 20))
        assertEquals(Occasion.INDEPENDENCE, on(2027, 8, 17))
        assertNull(on(2027, 8, 18))
        assertNull(on(2027, 10, 10))
    }

    @Test
    fun greetingsCarryTheRightYear() {
        assertEquals(2027, Occasion.NEW_YEAR.number(LocalDate.of(2026, 12, 31)))
        assertEquals(2027, Occasion.NEW_YEAR.number(LocalDate.of(2027, 1, 1)))
        assertEquals(82, Occasion.INDEPENDENCE.number(LocalDate.of(2027, 8, 17)))
        assertEquals(1949, Occasion.NYEPI.number(LocalDate.of(2027, 3, 8)))
    }

    @Test
    fun eachChristmasIsItsOwnCard() {
        assertNotEquals(Occasions.instanceKey(LocalDate.of(2026, 12, 24)), Occasions.instanceKey(LocalDate.of(2027, 12, 24)))
    }
}
