package dev.caraalink.car

import android.content.Context
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** One drive, from the car's first picture until it was left. */
data class Trip(val startMs: Long, val endMs: Long, val meters: Long, val endLat: Double? = null, val endLng: Double? = null)

/**
 * The trip book: every drive and the kilometres AA Bridge has counted, kept across reconnects.
 * [DriveStats] counts this session's metres; [flush] moves them here before a reconnect resets them,
 * every minute while driving, and when the car is left, so nothing is counted twice or lost.
 */
object TripLog {
    private const val KEY_ODO = "trip_odo_m"
    private const val KEY_CURRENT = "trip_current"
    private const val KEY_TRIPS = "trip_list"

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    /** Every metre AA Bridge has counted on this phone. */
    fun odometerMeters(context: Context): Long = prefs(context).getLong(KEY_ODO, 0L)

    /** Drives, newest first. */
    fun trips(context: Context): List<Trip> = TripBook.decode(prefs(context).getString(KEY_TRIPS, null))

    /** The car showed a picture: a drive begins unless one is already under way (a reconnect). */
    @Synchronized
    fun begin(context: Context, nowMs: Long) {
        val p = prefs(context)
        if (p.getString(KEY_CURRENT, null) == null) {
            p.edit().putString(KEY_CURRENT, JSONObject().put("start", nowMs).put("m", 0L).toString()).apply()
        }
    }

    /** Moves the metres [DriveStats] counted since the last flush into the book. */
    @Synchronized
    fun flush(context: Context) {
        val delta = DriveStats.takeUnflushed().toLong()
        if (delta <= 0) return
        val p = prefs(context)
        val current = p.getString(KEY_CURRENT, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val edit = p.edit().putLong(KEY_ODO, p.getLong(KEY_ODO, 0L) + delta)
        if (current != null) edit.putString(KEY_CURRENT, current.put("m", current.optLong("m") + delta).toString())
        edit.apply()
    }

    /** The car was left: the drive under way goes into the book if it went anywhere. */
    @Synchronized
    fun finish(context: Context, nowMs: Long, endLat: Double?, endLng: Double?) {
        flush(context)
        val p = prefs(context)
        val current = p.getString(KEY_CURRENT, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val edit = p.edit().remove(KEY_CURRENT)
        if (current != null) {
            val trip = Trip(current.optLong("start", nowMs), nowMs, current.optLong("m"), endLat, endLng)
            if (trip.meters >= TripBook.MIN_TRIP_M) {
                edit.putString(KEY_TRIPS, TripBook.encode(TripBook.add(trips(context), trip)))
            }
        }
        edit.apply()
    }
}

/** The trip list's rules and storage format, pure so they are unit tested. */
object TripBook {
    /** Shorter than this is moving the car in the driveway, not a drive. */
    const val MIN_TRIP_M = 200L
    const val MAX_TRIPS = 200

    fun add(trips: List<Trip>, trip: Trip): List<Trip> = (listOf(trip) + trips).take(MAX_TRIPS)

    /** Metres driven in the calendar month that holds [nowMs], in the phone's time zone. */
    fun metersThisMonth(trips: List<Trip>, nowMs: Long, calendar: Calendar = Calendar.getInstance()): Long {
        calendar.timeInMillis = nowMs
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH)
        return trips.filter {
            calendar.timeInMillis = it.startMs
            calendar.get(Calendar.YEAR) == year && calendar.get(Calendar.MONTH) == month
        }.sumOf { it.meters }
    }

    fun encode(trips: List<Trip>): String = JSONArray().apply {
        trips.forEach { t ->
            put(JSONObject().put("s", t.startMs).put("e", t.endMs).put("m", t.meters).apply {
                t.endLat?.let { put("lat", it) }
                t.endLng?.let { put("lng", it) }
            })
        }
    }.toString()

    fun decode(json: String?): List<Trip> {
        val array = json?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            Trip(
                o.optLong("s"), o.optLong("e"), o.optLong("m"),
                o.optDouble("lat").takeUnless { it.isNaN() }, o.optDouble("lng").takeUnless { it.isNaN() },
            )
        }
    }

    /** A CSV of the trips for a spreadsheet: start, end, km, minutes, where it ended. */
    fun csv(trips: List<Trip>, format: (Long) -> String): String = buildString {
        append("mulai,selesai,km,menit,lokasi_akhir\n")
        trips.forEach { t ->
            val where = if (t.endLat != null && t.endLng != null) "%.5f %.5f".format(java.util.Locale.US, t.endLat, t.endLng) else ""
            append("${format(t.startMs)},${format(t.endMs)},${"%.1f".format(java.util.Locale.US, t.meters / 1000.0)},${(t.endMs - t.startMs) / 60_000},$where\n")
        }
    }
}
