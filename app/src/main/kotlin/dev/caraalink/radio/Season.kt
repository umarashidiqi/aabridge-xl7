package dev.caraalink.radio

import java.time.LocalDate
import java.time.Month

/** When seasonal Radio folders show. Pure, so the dates are unit tested. */
object Season {
    /** Christmas songs from 1 December to Epiphany, 6 January. */
    fun isChristmas(date: LocalDate): Boolean =
        date.month == Month.DECEMBER || (date.month == Month.JANUARY && date.dayOfMonth <= 6)
}
