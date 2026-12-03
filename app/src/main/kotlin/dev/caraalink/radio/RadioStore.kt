package dev.caraalink.radio

import android.content.Context
import org.json.JSONArray
import java.io.File

/**
 * Favourites and recently played stations, in their own preferences file, plus a day-old copy of
 * the popular list so Android Auto's Radio fills at once and still works with a weak signal.
 */
class RadioStore(context: Context) {

    private val prefs = context.getSharedPreferences("radio", Context.MODE_PRIVATE)
    private val popularCache = File(context.cacheDir, "radio_popular.json")

    fun favorites(): List<RadioStation> = read(KEY_FAVORITES)
    fun recents(): List<RadioStation> = read(KEY_RECENTS)

    fun isFavorite(uuid: String): Boolean = favorites().any { it.uuid == uuid }

    /** Returns whether the station is a favourite now. */
    @Synchronized
    fun toggleFavorite(station: RadioStation): Boolean {
        val next = toggled(favorites(), station)
        write(KEY_FAVORITES, next)
        return next.any { it.uuid == station.uuid }
    }

    @Synchronized
    fun addRecent(station: RadioStation) = write(KEY_RECENTS, withRecent(recents(), station, MAX_RECENTS))

    /** The cached popular list, or null when there is none or it is older than [maxAgeMs] (unless [anyAge]). */
    fun cachedPopularJson(maxAgeMs: Long = DAY_MS, anyAge: Boolean = false): String? {
        if (!popularCache.isFile) return null
        if (!anyAge && System.currentTimeMillis() - popularCache.lastModified() > maxAgeMs) return null
        return runCatching { popularCache.readText() }.getOrNull()
    }

    fun savePopularJson(json: String) {
        runCatching { popularCache.writeText(json) }
    }

    private fun read(key: String): List<RadioStation> = decode(prefs.getString(key, null))

    private fun write(key: String, stations: List<RadioStation>) =
        prefs.edit().putString(key, encode(stations)).apply()

    companion object {
        private const val KEY_FAVORITES = "favorites"
        private const val KEY_RECENTS = "recents"
        const val MAX_RECENTS = 20
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        /** Adds [station] to the end of the favourites, or takes it out if it is already there. */
        fun toggled(list: List<RadioStation>, station: RadioStation): List<RadioStation> =
            if (list.any { it.uuid == station.uuid }) list.filter { it.uuid != station.uuid } else list + station

        /** Puts [station] first, once, and keeps at most [max]. */
        fun withRecent(list: List<RadioStation>, station: RadioStation, max: Int): List<RadioStation> =
            (listOf(station) + list.filter { it.uuid != station.uuid }).take(max)

        fun encode(stations: List<RadioStation>): String =
            JSONArray().apply { stations.forEach { put(it.toJson()) } }.toString()

        fun decode(json: String?): List<RadioStation> {
            if (json.isNullOrBlank()) return emptyList()
            val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(RadioStation::fromJson) }
        }
    }
}
