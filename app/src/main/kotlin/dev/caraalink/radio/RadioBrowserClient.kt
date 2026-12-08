package dev.caraalink.radio

import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Indonesian stations from Radio Browser (https://www.radio-browser.info): free, no key, community
 * kept. Its API asks clients to send a telling User-Agent and to count a click when a station is
 * played, which is what [countClick] is for.
 *
 * Blocking calls; [RadioService] runs them on its own thread.
 */
class RadioBrowserClient(appVersion: String) {

    private val userAgent = "AABridge/$appVersion"

    fun popular(limit: Int = 100): List<RadioStation> =
        parseStations(get(searchPath("order=clickcount&reverse=true&limit=$limit")))

    fun search(query: String, limit: Int = 50): List<RadioStation> =
        parseStations(get(searchPath("name=${enc(query)}&order=clickcount&reverse=true&limit=$limit")))

    fun byTag(tag: String, limit: Int = 100): List<RadioStation> =
        parseStations(get(searchPath("tag=${enc(tag)}&order=clickcount&reverse=true&limit=$limit")))

    /** Christmas songs from anywhere: hardly any Indonesian station carries the tag. */
    fun christmas(limit: Int = 100): List<RadioStation> =
        parseStations(get("/json/stations/search?hidebroken=true&tag=christmas&order=clickcount&reverse=true&limit=$limit"))

    /**
     * For the road: Elshinta and RRI's news network by name, then Indonesia's news stations, each
     * station once.
     */
    fun trafficAndNews(): List<RadioStation> = mergeDistinct(
        runCatching { search("elshinta", limit = 20) }.getOrDefault(emptyList()),
        runCatching { search("RRI", limit = 60).filter(::isNewsStation) }.getOrDefault(emptyList()),
        byTag("news", limit = 60),
    )

    /** The raw JSON behind [popular], so it can be cached as is. */
    fun popularJson(limit: Int = 100): String = get(searchPath("order=clickcount&reverse=true&limit=$limit"))

    /** Best effort: a lost click count is not worth an error. */
    fun countClick(uuid: String) {
        runCatching { get("/json/url/${enc(uuid)}") }
    }

    private fun searchPath(query: String) =
        "/json/stations/search?countrycode=ID&hidebroken=true&$query"

    /** Tries each mirror in turn; Radio Browser runs several and any one can be down. */
    private fun get(path: String): String {
        var last: Exception? = null
        for (host in SERVERS) {
            try {
                val conn = URL("https://$host$path").openConnection() as HttpURLConnection
                conn.connectTimeout = 8_000
                conn.readTimeout = 10_000
                conn.setRequestProperty("User-Agent", userAgent)
                conn.setRequestProperty("Accept", "application/json")
                try {
                    if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode} from $host")
                    return conn.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("no Radio Browser server")
    }

    companion object {
        private val SERVERS = listOf("de1.api.radio-browser.info", "nl1.api.radio-browser.info", "at1.api.radio-browser.info")

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        /**
         * Radio Browser's station list, cleaned for a car: `url_resolved` (the stream behind a
         * playlist) before `url`, no entries without a stream, and one entry per station name. The
         * list keeps the order the server sent, so the first copy of a duplicate is the most played.
         */
        fun isNewsStation(s: RadioStation): Boolean =
            listOf("news", "berita", "traffic").any { s.tags.contains(it, ignoreCase = true) } ||
                s.name.contains("pro 3", ignoreCase = true) || s.name.contains("pro3", ignoreCase = true)

        /** The lists in order, without a station seen earlier (same id or same name). */
        fun mergeDistinct(vararg lists: List<RadioStation>): List<RadioStation> {
            val ids = HashSet<String>()
            val names = HashSet<String>()
            return lists.flatMap { it }.filter { ids.add(it.uuid) && names.add(it.name.lowercase()) }
        }

        fun parseStations(json: String): List<RadioStation> {
            val arr = JSONArray(json)
            val seen = HashSet<String>()
            val out = ArrayList<RadioStation>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val uuid = o.optString("stationuuid")
                val url = o.optString("url_resolved").trim().ifBlank { o.optString("url").trim() }
                val name = o.optString("name").trim()
                if (uuid.isBlank() || name.isBlank() || !(url.startsWith("http://") || url.startsWith("https://"))) continue
                if (!seen.add(name.lowercase())) continue
                out += RadioStation(
                    uuid = uuid,
                    name = name,
                    streamUrl = url,
                    favicon = o.optString("favicon").trim(),
                    tags = o.optString("tags"),
                    city = o.optString("state").trim(),
                    codec = o.optString("codec"),
                    bitrate = o.optInt("bitrate"),
                )
            }
            return out
        }
    }
}
