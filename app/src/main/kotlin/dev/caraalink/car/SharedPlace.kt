package dev.caraalink.car

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * A place shared from Google Maps (Share → AA Bridge), for the Home and Work buttons. Maps shares a name and
 * address with a short link ("Monas\nGambir, Jakarta\nhttps://maps.app.goo.gl/…"), or the link alone. The link,
 * followed, ends on a URL with the pin's coordinates, so navigation goes to that exact spot.
 */
object SharedPlace {

    data class Shared(val name: String, val link: String?)

    private val LINK = Regex("""https?://\S+""")
    /** The pin itself (`!3d<lat>!4d<lng>`), before the map's centre (`@lat,lng`). */
    private val PIN = Regex("""!3d(-?\d{1,2}\.\d+)!4d(-?\d{1,3}\.\d+)""")
    private val CENTRE = Regex("""@(-?\d{1,2}\.\d+),(-?\d{1,3}\.\d+)""")
    private val QUERY = Regex("""[?&](?:q|ll|query|destination|daddr)=(-?\d{1,2}\.\d+),\s*(-?\d{1,3}\.\d+)""")
    private val PLACE_NAME = Regex("""/maps/place/([^/@?]+)""")

    /** The name (the lines before the link, else [subject]) and the first link in [text]. */
    fun parse(text: String, subject: String? = null): Shared {
        val link = LINK.find(text)?.value?.trimEnd('.', ',', ')')
        val before = (if (link != null) text.substringBefore(link) else text)
            .lines().map { it.trim().trim('·', '-', '|').trim() }.filter { it.isNotEmpty() }
        val name = before.joinToString(", ").ifBlank { subject?.trim().orEmpty() }
        return Shared(name, link)
    }

    /** "lat,lng" from a full Maps URL (decoded first: a consent page carries the real one in a parameter), or null. */
    fun coordsOf(url: String): String? {
        val text = runCatching { URLDecoder.decode(URLDecoder.decode(url, "UTF-8"), "UTF-8") }.getOrDefault(url)
        val m = PIN.find(text) ?: QUERY.find(text) ?: CENTRE.find(text) ?: return null
        val lat = m.groupValues[1].toDouble()
        val lng = m.groupValues[2].toDouble()
        if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
        return "${m.groupValues[1]},${m.groupValues[2]}"
    }

    /** The place's name from a full Maps URL ("/maps/place/Monumen+Nasional/…"), for a share with the link only. */
    fun nameOf(url: String): String? = PLACE_NAME.find(url)?.groupValues?.get(1)
        ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }?.takeIf { it.isNotBlank() }

    /** Follows a short link to where it ends; null on any failure. Blocking: call it off the main thread. */
    fun resolve(link: String): String? = runCatching {
        var url = link
        // Followed by hand: Java does not follow a redirect from http to https by itself.
        repeat(6) {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AABridge")
            try {
                val code = conn.responseCode
                val next = conn.getHeaderField("Location")
                if (code !in 300..399 || next == null) return@runCatching url
                url = URL(URL(url), next).toString()
            } finally {
                conn.disconnect()
            }
        }
        url
    }.getOrNull()

    /** A destination that is coordinates ("lat,lng"), as [coordsOf] makes and the Home/Work buttons store. */
    fun isCoords(destination: String): Boolean = Regex("""^-?\d{1,2}\.\d+,-?\d{1,3}\.\d+$""").matches(destination.trim())
}
