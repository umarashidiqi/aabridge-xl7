package dev.caraalink.car

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * The five daily prayer times, worked out offline from where the phone is, with Indonesia's
 * Kemenag parameters: Fajr at the sun 20° below the horizon, Isha at 18°, Asr at a shadow of one
 * length (Syafi'i), Maghrib at sunset, and a 2-minute ihtiyat on each.
 *
 * The sun's position follows the standard low-precision formulas (as in PrayTimes.org), good to
 * about a minute, which is all a panel line needs.
 */
object PrayerTimes {

    enum class Prayer { FAJR, DHUHR, ASR, MAGHRIB, ISHA }

    /** One prayer at a moment in time. */
    data class Next(val prayer: Prayer, val atMillis: Long, val minutesLeft: Int)

    private const val FAJR_ANGLE = 20.0
    private const val ISHA_ANGLE = 18.0
    private const val SUNSET_ANGLE = 0.833
    private const val IHTIYAT_MINUTES = 2.0

    /**
     * Local clock times in hours (e.g. 15.2 = 15:12) for [year]-[month]-[day] at [lat]/[lon], in a zone
     * [tzHours] ahead of UTC. In [Prayer] order.
     */
    fun times(year: Int, month: Int, day: Int, lat: Double, lon: Double, tzHours: Double): List<Double> {
        val jd = julian(year, month, day) - lon / (15.0 * 24.0)
        // A first guess per prayer, refined once by evaluating the sun at that time of day.
        val guess = doubleArrayOf(5.0, 12.0, 13.0, 18.0, 18.0).map { it / 24.0 }
        val raw = listOf(
            sunAngleTime(jd, guess[0], FAJR_ANGLE, lat, ccw = true),
            midDay(jd, guess[1]),
            asrTime(jd, guess[2], lat),
            sunAngleTime(jd, guess[3], SUNSET_ANGLE, lat, ccw = false),
            sunAngleTime(jd, guess[4], ISHA_ANGLE, lat, ccw = false),
        )
        return raw.map { it + tzHours - lon / 15.0 + IHTIYAT_MINUTES / 60.0 }
    }

    /** The next prayer after [nowMillis] in [zone], rolling over to tomorrow's Fajr after Isha. */
    fun next(nowMillis: Long, lat: Double, lon: Double, zone: TimeZone = TimeZone.getDefault()): Next {
        val cal = Calendar.getInstance(zone).apply { timeInMillis = nowMillis }
        for (dayOffset in 0..1) {
            val day = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
            val y = day.get(Calendar.YEAR)
            val m = day.get(Calendar.MONTH) + 1
            val d = day.get(Calendar.DAY_OF_MONTH)
            val midnight = (day.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val tz = zone.getOffset(midnight + 12 * 3_600_000L) / 3_600_000.0
            times(y, m, d, lat, lon, tz).forEachIndexed { i, hours ->
                // Rounded to the minute, as the panel shows it.
                val at = midnight + Math.round(hours * 60) * 60_000L
                if (at > nowMillis) {
                    val left = ((at - nowMillis + 59_999) / 60_000).toInt()
                    return Next(Prayer.entries[i], at, left)
                }
            }
        }
        error("no prayer within two days")
    }

    private fun julian(year: Int, month: Int, day: Int): Double {
        var y = year
        var m = month
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
    }

    /** Declination (degrees) and equation of time (hours) at Julian date [jd]. */
    private fun sun(jd: Double): Pair<Double, Double> {
        val d = jd - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * d)
        val q = fixAngle(280.459 + 0.98564736 * d)
        val l = fixAngle(q + 1.915 * dsin(g) + 0.020 * dsin(2 * g))
        val e = 23.439 - 0.00000036 * d
        val ra = fixHour(datan2(dcos(e) * dsin(l), dcos(l)) / 15.0)
        val eqt = q / 15.0 - ra
        val decl = dasin(dsin(e) * dsin(l))
        return decl to eqt
    }

    private fun midDay(jd: Double, t: Double): Double = fixHour(12.0 - sun(jd + t).second)

    private fun sunAngleTime(jd: Double, t: Double, angle: Double, lat: Double, ccw: Boolean): Double {
        val decl = sun(jd + t).first
        val noon = midDay(jd, t)
        val cosT = (-dsin(angle) - dsin(decl) * dsin(lat)) / (dcos(decl) * dcos(lat))
        val span = dacos(cosT.coerceIn(-1.0, 1.0)) / 15.0
        return noon + if (ccw) -span else span
    }

    private fun asrTime(jd: Double, t: Double, lat: Double): Double {
        val decl = sun(jd + t).first
        // The sun's altitude when a shadow is one length plus its noon length (Syafi'i).
        val angle = -Math.toDegrees(atan(1.0 / (1.0 + tan(Math.toRadians(abs(lat - decl))))))
        return sunAngleTime(jd, t, angle, lat, ccw = false)
    }

    private fun dsin(d: Double) = sin(Math.toRadians(d))
    private fun dcos(d: Double) = cos(Math.toRadians(d))
    private fun dasin(x: Double) = Math.toDegrees(asin(x))
    private fun dacos(x: Double) = Math.toDegrees(acos(x))
    private fun datan2(y: Double, x: Double) = Math.toDegrees(atan2(y, x))
    private fun fixAngle(a: Double) = a - 360.0 * floor(a / 360.0)
    private fun fixHour(h: Double) = h - 24.0 * floor(h / 24.0)
}
