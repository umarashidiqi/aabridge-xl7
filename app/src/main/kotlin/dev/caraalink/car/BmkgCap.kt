package dev.caraalink.car

import org.w3c.dom.Element
import java.time.OffsetDateTime
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.cos
import kotlin.math.sqrt

/** One BMKG early weather warning (CAP 1.2), reduced to what the car needs. */
data class WeatherAlert(
    val id: String,
    val headline: String,
    val event: String,
    val effectiveMs: Long,
    val expiresMs: Long,
    /** Each polygon as (lat, lon) points. */
    val polygons: List<List<Pair<Double, Double>>>,
) {
    fun activeAt(nowMs: Long) = nowMs in effectiveMs until expiresMs
}

/** BMKG's public CAP feed: https://cuaca.bmkg.go.id/data/public/cap/feed/id/rss.xml. Pure parsing. */
object BmkgCap {

    /** The alert links in the RSS feed, newest first as BMKG lists them. */
    fun parseFeedLinks(xml: String): List<String> {
        val doc = parse(xml)
        val items = doc.getElementsByTagName("item")
        return (0 until items.length).mapNotNull { i ->
            (items.item(i) as Element).getElementsByTagName("link").item(0)?.textContent?.trim()?.takeIf { it.startsWith("http") }
        }
    }

    /** One alert's CAP XML, or null when it lacks the times or the area. */
    fun parseAlert(xml: String): WeatherAlert? = runCatching {
        val doc = parse(xml)
        fun text(tag: String) = doc.getElementsByTagNameNS("*", tag).item(0)?.textContent?.trim().orEmpty()
        val polygons = doc.getElementsByTagNameNS("*", "polygon").let { nodes ->
            (0 until nodes.length).map { parsePolygon(nodes.item(it).textContent) }.filter { it.size >= 3 }
        }
        val id = text("identifier")
        if (id.isEmpty() || polygons.isEmpty()) return null
        WeatherAlert(
            id = id,
            headline = text("headline"),
            event = text("event"),
            effectiveMs = OffsetDateTime.parse(text("effective")).toInstant().toEpochMilli(),
            expiresMs = OffsetDateTime.parse(text("expires")).toInstant().toEpochMilli(),
            polygons = polygons,
        )
    }.getOrNull()

    /** "lat,lon lat,lon ..." as CAP writes it. */
    fun parsePolygon(text: String): List<Pair<Double, Double>> =
        text.trim().split(Regex("\\s+")).mapNotNull { pair ->
            val (lat, lon) = pair.split(',').takeIf { it.size == 2 } ?: return@mapNotNull null
            val la = lat.toDoubleOrNull() ?: return@mapNotNull null
            val lo = lon.toDoubleOrNull() ?: return@mapNotNull null
            la to lo
        }

    private fun parse(xml: String) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        // Remote XML: no external entities or DTDs.
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        isExpandEntityReferences = false
    }.newDocumentBuilder().parse(xml.byteInputStream())

    /** Whether (lat, lon) is inside the polygon or within [nearKm] of its edge. */
    fun near(polygon: List<Pair<Double, Double>>, lat: Double, lon: Double, nearKm: Double = 10.0): Boolean =
        inside(polygon, lat, lon) || distanceKm(polygon, lat, lon) <= nearKm

    fun inside(polygon: List<Pair<Double, Double>>, lat: Double, lon: Double): Boolean {
        var hit = false
        var j = polygon.size - 1
        for (i in polygon.indices) {
            val (yi, xi) = polygon[i]
            val (yj, xj) = polygon[j]
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) hit = !hit
            j = i
        }
        return hit
    }

    /** Shortest distance to the polygon's edges, on a flat map around the point: fine at these scales. */
    fun distanceKm(polygon: List<Pair<Double, Double>>, lat: Double, lon: Double): Double {
        val kmPerLat = 111.32
        val kmPerLon = 111.32 * cos(Math.toRadians(lat))
        fun xy(p: Pair<Double, Double>) = (p.second - lon) * kmPerLon to (p.first - lat) * kmPerLat
        var best = Double.MAX_VALUE
        for (i in polygon.indices) {
            val (ax, ay) = xy(polygon[i])
            val (bx, by) = xy(polygon[(i + 1) % polygon.size])
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + t * dx
            val py = ay + t * dy
            best = minOf(best, sqrt(px * px + py * py))
        }
        return best
    }
}
