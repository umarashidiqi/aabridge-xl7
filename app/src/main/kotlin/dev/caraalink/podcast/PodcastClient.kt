package dev.caraalink.podcast

import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Podcasts from Apple's public directory (search, lookup and the Indonesian top chart; free, no key)
 * and each show's own RSS feed for its episodes. Blocking calls; [PodcastService] runs them on its
 * own thread. The parsers are pure, so they are unit tested.
 */
class PodcastClient(appVersion: String) {

    private val userAgent = "AABridge/$appVersion"

    fun search(term: String, limit: Int = 25): List<Show> =
        parseShows(get("https://itunes.apple.com/search?media=podcast&country=ID&limit=$limit&term=${URLEncoder.encode(term, "UTF-8")}"))

    /** Indonesia's top podcasts: the chart gives ids, a lookup gives their feeds. */
    fun top(limit: Int = 25): List<Show> {
        val ids = parseTopIds(get("https://itunes.apple.com/id/rss/toppodcasts/limit=$limit/json"))
        if (ids.isEmpty()) return emptyList()
        val byId = parseShows(get("https://itunes.apple.com/lookup?id=${ids.joinToString(",")}")).associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    fun episodes(show: Show, limit: Int = 50): List<Episode> = parseRss(get(show.feedUrl), show, limit)

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 15_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", userAgent)
        return try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode} for $url")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        /** Search and lookup results that have a feed. */
        fun parseShows(json: String): List<Show> {
            val results = JSONObject(json).optJSONArray("results") ?: return emptyList()
            return (0 until results.length()).mapNotNull { i ->
                val o = results.optJSONObject(i) ?: return@mapNotNull null
                val feed = o.optString("feedUrl")
                if (feed.isBlank()) return@mapNotNull null
                Show(
                    o.optLong("collectionId"),
                    o.optString("collectionName"),
                    o.optString("artistName"),
                    o.optString("artworkUrl600").ifBlank { o.optString("artworkUrl100") },
                    feed,
                )
            }
        }

        /** The collection ids in the chart, in chart order. */
        fun parseTopIds(json: String): List<Long> {
            val entries = JSONObject(json).optJSONObject("feed")?.optJSONArray("entry") ?: return emptyList()
            return (0 until entries.length()).mapNotNull { i ->
                entries.optJSONObject(i)?.optJSONObject("id")?.optJSONObject("attributes")?.optString("im:id")?.toLongOrNull()
            }
        }

        /** Episodes with an audio enclosure, newest first as the feed lists them. */
        fun parseRss(xml: String, show: Show, limit: Int = 50): List<Episode> {
            val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
            parser.setInput(StringReader(xml))
            val out = ArrayList<Episode>()
            var inItem = false
            var title = ""
            var url = ""
            var duration = 0
            var published = 0L
            var art = ""
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && out.size < limit) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "item" -> { inItem = true; title = ""; url = ""; duration = 0; published = 0L; art = "" }
                        "title" -> if (inItem) title = parser.nextText().trim()
                        "enclosure" -> if (inItem) {
                            val type = parser.getAttributeValue(null, "type").orEmpty()
                            val href = parser.getAttributeValue(null, "url").orEmpty()
                            if (href.isNotBlank() && (type.isBlank() || type.startsWith("audio"))) url = href
                        }
                        "itunes:duration" -> if (inItem) duration = parseDuration(parser.nextText())
                        "pubDate" -> if (inItem) published = parseDate(parser.nextText())
                        "itunes:image" -> if (inItem) art = parser.getAttributeValue(null, "href").orEmpty()
                    }
                    XmlPullParser.END_TAG -> if (parser.name == "item") {
                        inItem = false
                        if (url.isNotBlank()) out += Episode(title.ifBlank { show.title }, url, duration, published, art, show)
                    }
                }
                event = parser.next()
            }
            return out
        }

        /** "3725", "62:05" or "1:02:05" as seconds; 0 when unreadable. */
        fun parseDuration(text: String): Int {
            val parts = text.trim().split(":").map { it.trim().toIntOrNull() ?: return 0 }
            return parts.fold(0) { acc, n -> acc * 60 + n }
        }

        private fun parseDate(text: String): Long = runCatching {
            SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).parse(text.trim())!!.time
        }.getOrDefault(0L)
    }
}
