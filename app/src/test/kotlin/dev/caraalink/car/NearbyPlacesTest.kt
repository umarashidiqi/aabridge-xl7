package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nearby keeps only the asked-for kind of place, within reach, nearest first. */
class NearbyPlacesTest {

    private val lat = -6.2
    private val lon = 106.8

    @Test
    fun nominatimKeepsTheCategoryAndSortsByDistance() {
        val json = """[
            {"category":"amenity","type":"atm","lat":"-6.2100","lon":"106.8000","name":"ATM Jauh","display_name":"ATM Jauh, Jalan A"},
            {"category":"amenity","type":"arts_centre","lat":"-6.2001","lon":"106.8001","name":"Galeri ATM","display_name":"x"},
            {"category":"amenity","type":"atm","lat":"-6.2010","lon":"106.8000","name":"","display_name":"Jalan Kendal, Menteng"},
            {"category":"amenity","type":"atm","lat":"-6.5000","lon":"106.8000","name":"ATM Bogor","display_name":"y"}
        ]"""
        val places = NearbyPlaces.parseNominatim(json, NearbyPlaces.Category.ATM, lat, lon)

        assertEquals(listOf("", "ATM Jauh"), places.map { it.name })
        assertEquals("Jalan Kendal", places[0].street)
        assertTrue(places[0].meters in 100.0..120.0)
    }

    @Test
    fun photonReadsLonLatAndKeepsMosquesOnly() {
        val json = """{"features":[
            {"properties":{"osm_key":"amenity","osm_value":"place_of_worship","name":"Masjid Al-Ikhlas"},"geometry":{"coordinates":[106.8030,-6.2000]}},
            {"properties":{"osm_key":"shop","osm_value":"books","name":"Toko Buku Masjid"},"geometry":{"coordinates":[106.8001,-6.2000]}}
        ]}"""
        val places = NearbyPlaces.parsePhoton(json, NearbyPlaces.Category.MOSQUE, lat, lon)

        assertEquals(listOf("Masjid Al-Ikhlas"), places.map { it.name })
        assertTrue(places[0].meters in 300.0..360.0)
    }

    @Test
    fun atMostEightComeBack() {
        val json = (1..12).joinToString(",", "[", "]") {
            """{"category":"amenity","type":"fuel","lat":"${-6.2 - it * 0.001}","lon":"106.8","name":"SPBU $it"}"""
        }
        val places = NearbyPlaces.parseNominatim(json, NearbyPlaces.Category.FUEL, lat, lon)

        assertEquals(NearbyPlaces.MAX_PLACES, places.size)
        assertEquals("SPBU 1", places.first().name)
    }
}
