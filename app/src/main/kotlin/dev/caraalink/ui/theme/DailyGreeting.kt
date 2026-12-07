package dev.caraalink.ui.theme

import dev.caraalink.R
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The time of day Home greets with on an ordinary day, and the sky it shows (ui/Festive.kt and the
 * car's side panel): [skyTop] fading to [skyBottom], as ARGB.
 */
enum class DayPart(val greeting: Int, val emoji: String, val skyTop: Long, val skyBottom: Long) {
    MORNING(R.string.greet_morning, "🌅", 0xFF3A1F2A, 0xFF2A1A14),
    NOON(R.string.greet_noon, "☀️", 0xFF0F2B40, 0xFF0C1E2C),
    EVENING(R.string.greet_evening, "🌇", 0xFF3D2010, 0xFF24123A),
    NIGHT(R.string.greet_night, "🌙", 0xFF0B1433, 0xFF0A0F22),
}

/** Pure, so the hours and days are unit tested. */
object DailyGreeting {

    fun part(time: LocalTime): DayPart = when (time.hour) {
        in 4..10 -> DayPart.MORNING
        in 11..14 -> DayPart.NOON
        in 15..17 -> DayPart.EVENING
        else -> DayPart.NIGHT
    }

    /** A line for the day of the week, or null on a plain weekday. */
    fun message(now: LocalDateTime): Int? {
        val h = now.hour
        return when (now.dayOfWeek) {
            DayOfWeek.MONDAY -> if (h in 4..11) R.string.greet_monday else null
            DayOfWeek.FRIDAY -> if (h >= 15) R.string.greet_friday else null
            DayOfWeek.SATURDAY -> R.string.greet_weekend
            DayOfWeek.SUNDAY -> if (h < 15) R.string.greet_weekend else R.string.greet_sunday_evening
            else -> null
        }
    }
}
