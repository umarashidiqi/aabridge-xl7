package dev.caraalink.car

import dev.caraalink.BuildConfig
import java.net.HttpURLConnection
import java.net.URL

/**
 * BMKG's live early weather warnings, checked against where the car is. Blocking network calls;
 * [TripMonitor] runs them on its own thread. Any failure means no warning, never an error.
 */
class BmkgAlerts(english: Boolean) {

    /** BMKG publishes the same warnings in Indonesian and English. */
    private val feed = if (english) FEED_EN else FEED_ID

    private val cache = HashMap<String, WeatherAlert?>()
    private val spoken = HashSet<String>()

    /** Warnings active now, at or near ([BmkgCap.near]) this position, not yet announced. */
    fun newAlertsNear(lat: Double, lon: Double, nowMs: Long): List<WeatherAlert> {
        val links = runCatching { BmkgCap.parseFeedLinks(get(feed)) }.getOrElse { return emptyList() }
        // Drop what the feed no longer lists, so the cache stays the size of one feed.
        cache.keys.retainAll(links.toSet())
        return links.mapNotNull { link ->
            val alert = cache.getOrPut(link) { runCatching { BmkgCap.parseAlert(get(link)) }.getOrNull() }
            alert?.takeIf { it.id !in spoken && it.activeAt(nowMs) && it.polygons.any { p -> BmkgCap.near(p, lat, lon) } }
        }.onEach { spoken += it.id }
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", "AABridge/${BuildConfig.VERSION_NAME}")
        return try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val FEED_ID = "https://cuaca.bmkg.go.id/data/public/cap/feed/id/rss.xml"
        const val FEED_EN = "https://cuaca.bmkg.go.id/data/public/cap/feed/en/rss.xml"
    }
}
