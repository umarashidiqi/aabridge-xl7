package dev.caraalink.car

import dev.caraalink.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Places near the car for the panel's Nearby card, from OpenStreetMap: Nominatim's category search in
 * a box around the car (fuel, ATMs, toilets, garages, rest areas), and Photon's name search for mosques,
 * which Nominatim finds too few of. Blocking calls; the panel runs them on its own thread. The parsers
 * are pure, so they are unit tested.
 */
object NearbyPlaces {

    enum class Category(
        /** The search words. */
        val query: String,
        /** OSM key=value pairs a result must carry, so a name that merely contains the word is left out. */
        val tags: Set<String>,
        /** How far to look; rest areas sit on toll roads, farther apart. */
        val radiusKm: Double,
        val photon: Boolean = false,
    ) {
        FUEL("fuel", setOf("amenity=fuel"), 5.0),
        REST_AREA("rest area", setOf("highway=rest_area", "highway=services"), 30.0),
        MOSQUE("masjid", setOf("amenity=place_of_worship"), 5.0, photon = true),
        GARAGE("car repair", setOf("shop=car_repair"), 8.0),
        ATM("atm", setOf("amenity=atm", "amenity=bank"), 5.0),
        TOILET("toilets", setOf("amenity=toilets"), 5.0),
    }

    /** [name] is blank for an unnamed place; [street] then tells where it is. */
    data class Place(val name: String, val lat: Double, val lng: Double, val meters: Double, val street: String = "")

    const val MAX_PLACES = 8

    fun fetch(category: Category, lat: Double, lon: Double): List<Place> {
        val json = if (category.photon) {
            get(
                "https://photon.komoot.io/api/?q=${enc(category.query)}&lat=$lat&lon=$lon&limit=50" +
                    "&location_bias_scale=0.1&zoom=16&osm_tag=${enc(category.tags.first().replace('=', ':'))}",
            )
        } else {
            // A box of the radius around the car; one degree of latitude is about 111 km.
            val d = category.radiusKm / 111.0
            get(
                "https://nominatim.openstreetmap.org/search?q=${enc(category.query)}&format=jsonv2&limit=40&bounded=1" +
                    "&viewbox=${lon - d},${lat + d},${lon + d},${lat - d}",
            )
        }
        return if (category.photon) parsePhoton(json, category, lat, lon) else parseNominatim(json, category, lat, lon)
    }

    fun parseNominatim(json: String, category: Category, lat: Double, lon: Double): List<Place> {
        val arr = JSONArray(json)
        val places = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if ("${o.optString("category")}=${o.optString("type")}" !in category.tags) return@mapNotNull null
            val pLat = o.optString("lat").toDoubleOrNull() ?: return@mapNotNull null
            val pLng = o.optString("lon").toDoubleOrNull() ?: return@mapNotNull null
            // The first part of the address, usually the street, tells an unnamed one apart.
            val street = o.optString("display_name").substringBefore(',').trim()
            Place(o.optString("name").trim(), pLat, pLng, TripMath.haversine(lat, lon, pLat, pLng), street)
        }
        return nearest(places, category)
    }

    fun parsePhoton(json: String, category: Category, lat: Double, lon: Double): List<Place> {
        val features = JSONObject(json).optJSONArray("features") ?: return emptyList()
        val places = (0 until features.length()).mapNotNull { i ->
            val f = features.optJSONObject(i) ?: return@mapNotNull null
            val p = f.optJSONObject("properties") ?: return@mapNotNull null
            if ("${p.optString("osm_key")}=${p.optString("osm_value")}" !in category.tags) return@mapNotNull null
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val pLng = c.optDouble(0)
            val pLat = c.optDouble(1)
            if (pLat.isNaN() || pLng.isNaN()) return@mapNotNull null
            Place(p.optString("name").trim(), pLat, pLng, TripMath.haversine(lat, lon, pLat, pLng), p.optString("street"))
        }
        return nearest(places, category)
    }

    /** Within the radius, nearest first, at most [MAX_PLACES]. */
    private fun nearest(places: List<Place>, category: Category): List<Place> =
        places.filter { it.meters <= category.radiusKm * 1000 }.sortedBy { it.meters }.take(MAX_PLACES)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 12_000
        // Both services ask apps to name themselves; Nominatim refuses anonymous clients.
        conn.setRequestProperty("User-Agent", "AABridge/${BuildConfig.VERSION_NAME} (github.com/umarashidiqi/aabridge-xl7)")
        return try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
