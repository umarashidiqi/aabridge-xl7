package dev.caraalink.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SeasonAndNewsTest {

    @Test
    fun christmasSongsShowFromDecemberToEpiphany() {
        assertFalse(Season.isChristmas(LocalDate.of(2026, 11, 30)))
        assertTrue(Season.isChristmas(LocalDate.of(2026, 12, 1)))
        assertTrue(Season.isChristmas(LocalDate.of(2026, 12, 24)))
        assertTrue(Season.isChristmas(LocalDate.of(2027, 1, 6)))
        assertFalse(Season.isChristmas(LocalDate.of(2027, 1, 7)))
    }

    private fun st(id: String, name: String, tags: String = "") = RadioStation(id, name, "http://$id", tags = tags)

    @Test
    fun onlyRrisNewsNetworkCountsAsNews() {
        assertTrue(RadioBrowserClient.isNewsStation(st("a", "RRI Pro 3 Jakarta")))
        assertTrue(RadioBrowserClient.isNewsStation(st("b", "RRI Bandung", tags = "berita,info")))
        assertFalse(RadioBrowserClient.isNewsStation(st("c", "RRI Pro 2", tags = "pop")))
    }

    @Test
    fun mergingKeepsTheFirstOfEachStation() {
        val merged = RadioBrowserClient.mergeDistinct(
            listOf(st("e1", "Elshinta"), st("r1", "RRI Pro 3")),
            listOf(st("r1", "RRI Pro 3"), st("x", "elshinta")),
            listOf(st("n1", "Sonora")),
        )
        assertEquals(listOf("e1", "r1", "n1"), merged.map { it.uuid })
    }
}
