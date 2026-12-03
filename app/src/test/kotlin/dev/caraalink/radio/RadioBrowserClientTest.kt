package dev.caraalink.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioBrowserClientTest {

    private fun station(uuid: String, name: String, url: String = "", resolved: String = "", state: String = "") =
        """{"stationuuid":"$uuid","name":"$name","url":"$url","url_resolved":"$resolved","state":"$state","tags":"pop,top 40","codec":"MP3","bitrate":128}"""

    @Test
    fun prefersTheResolvedStreamOverThePlaylist() {
        val list = RadioBrowserClient.parseStations("[${station("a", "Prambors", url = "http://x/list.pls", resolved = "https://x/stream")}]")
        assertEquals("https://x/stream", list.single().streamUrl)
    }

    @Test
    fun fallsBackToTheUrlWhenNothingWasResolved() {
        val list = RadioBrowserClient.parseStations("[${station("a", "RRI Pro2", url = "http://rri/pro2")}]")
        assertEquals("http://rri/pro2", list.single().streamUrl)
    }

    @Test
    fun dropsStationsWithoutAPlayableStream() {
        val json = "[${station("a", "Kosong")},${station("b", "FTP", url = "ftp://x")},${station("", "No id", url = "http://y")}]"
        assertTrue(RadioBrowserClient.parseStations(json).isEmpty())
    }

    @Test
    fun keepsTheFirstOfStationsWithTheSameName() {
        val json = "[${station("a", "Gen FM", url = "http://one")},${station("b", "gen fm", url = "http://two")}]"
        val list = RadioBrowserClient.parseStations(json)
        assertEquals(listOf("a"), list.map { it.uuid })
    }

    @Test
    fun showsTheProvinceElseTheTagsUnderTheName() {
        val list = RadioBrowserClient.parseStations(
            "[${station("a", "Suara Surabaya", url = "http://ss", state = "Jawa Timur")},${station("b", "Delta", url = "http://d")}]",
        )
        assertEquals("Jawa Timur", list[0].subtitle)
        assertEquals("pop, top 40", list[1].subtitle)
    }
}
