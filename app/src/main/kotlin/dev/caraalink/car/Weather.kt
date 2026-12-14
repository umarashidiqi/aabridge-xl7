package dev.caraalink.car

import dev.caraalink.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The weather where the car is, from Open-Meteo (free, no key), for the panel's info pill. A blocking
 * call; [TripMonitor] runs it on its network thread. Any failure means no weather, never an error.
 */
object Weather {

    enum class Sky(val emoji: String) { CLEAR("☀"), CLOUDY("☁"), FOG("🌫"), DRIZZLE("🌦"), RAIN("🌧"), HEAVY_RAIN("🌧"), THUNDER("⛈") }

    data class Now(val tempC: Double, val sky: Sky, val atMs: Long)

    /** Older than this and the panel stops showing it. */
    const val STALE_MS = 45 * 60_000L

    fun fetch(lat: Double, lon: Double, nowMs: Long): Now? = runCatching {
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code"
                .format(java.util.Locale.US, lat, lon),
        )
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", "AABridge/${BuildConfig.VERSION_NAME}")
        try {
            if (conn.responseCode !in 200..299) return null
            parse(conn.inputStream.bufferedReader().use { it.readText() }, nowMs)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    fun parse(json: String, nowMs: Long): Now? = runCatching {
        val current = JSONObject(json).getJSONObject("current")
        Now(current.getDouble("temperature_2m"), sky(current.getInt("weather_code")), nowMs)
    }.getOrNull()

    /** WMO weather codes as Open-Meteo documents them; snow cannot happen here, so it reads as rain. */
    fun sky(code: Int): Sky = when (code) {
        0, 1 -> Sky.CLEAR
        2, 3 -> Sky.CLOUDY
        45, 48 -> Sky.FOG
        in 51..57 -> Sky.DRIZZLE
        65, 67, 82 -> Sky.HEAVY_RAIN
        in 95..99 -> Sky.THUNDER
        else -> if (code in 60..86) Sky.RAIN else Sky.CLOUDY
    }
}
