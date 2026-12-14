package dev.caraalink.car

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.MonthDay

/**
 * Jakarta's odd-even plate rule (ganjil-genap): on weekdays, 06:00-10:00 and 16:00-21:00, a car may
 * use the listed roads only on dates whose parity matches the last digit of its plate number. Pure,
 * so the rule is unit tested. It is a reminder, not a map: the rule covers certain roads only.
 */
object OddEven {

    enum class State { NONE, SOON, NOW }

    /** Starts and ends of the two daily windows, in minutes after midnight. */
    private val windows = listOf(6 * 60 until 10 * 60, 16 * 60 until 21 * 60)
    /** How long before a window the panel starts warning. */
    private const val SOON_MIN = 30

    /**
     * Fixed-date national holidays, when the rule is off. Holidays that move with the moon are not
     * listed, so on those days the reminder may show though the rule is lifted.
     */
    private val holidays = setOf(MonthDay.of(1, 1), MonthDay.of(5, 1), MonthDay.of(6, 1), MonthDay.of(8, 17), MonthDay.of(12, 25))

    /** DKI Jakarta, roughly, as a box. */
    fun inJakarta(lat: Double, lon: Double): Boolean = lat in -6.38..-6.08 && lon in 106.68..106.98

    /** The last digit of the plate's number ("B 1234 XYZ" -> 4), or null without one. */
    fun lastDigit(plate: String?): Int? =
        Regex("\\d+").find(plate.orEmpty())?.value?.last()?.digitToInt()

    fun state(plate: String?, now: LocalDateTime, inJakarta: Boolean): State {
        val digit = lastDigit(plate) ?: return State.NONE
        if (!inJakarta) return State.NONE
        if (now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY) return State.NONE
        if (MonthDay.from(now) in holidays) return State.NONE
        // The plate matches today's date: free to drive.
        if (digit % 2 == now.dayOfMonth % 2) return State.NONE
        val minute = now.hour * 60 + now.minute
        return when {
            windows.any { minute in it } -> State.NOW
            windows.any { minute in (it.first - SOON_MIN) until it.first } -> State.SOON
            else -> State.NONE
        }
    }
}
