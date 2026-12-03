package dev.caraalink.radio

import org.junit.Assert.assertEquals
import org.junit.Test

class RadioStoreTest {

    private fun st(id: String) = RadioStation(uuid = id, name = "Radio $id", streamUrl = "http://$id")

    @Test
    fun togglingAddsThenRemovesAFavourite() {
        val added = RadioStore.toggled(listOf(st("a")), st("b"))
        assertEquals(listOf("a", "b"), added.map { it.uuid })
        assertEquals(listOf("a"), RadioStore.toggled(added, st("b")).map { it.uuid })
    }

    @Test
    fun aReplayedStationMovesToTheTopOnce() {
        val list = RadioStore.withRecent(listOf(st("a"), st("b"), st("c")), st("b"), max = 20)
        assertEquals(listOf("b", "a", "c"), list.map { it.uuid })
    }

    @Test
    fun recentsAreCapped() {
        val list = RadioStore.withRecent(listOf(st("a"), st("b"), st("c")), st("d"), max = 3)
        assertEquals(listOf("d", "a", "b"), list.map { it.uuid })
    }

    @Test
    fun stationsSurviveTheRoundTrip() {
        val original = listOf(RadioStation("a", "Prambors", "https://x", "https://x/i.png", "pop", "DKI Jakarta", "AAC", 64))
        assertEquals(original, RadioStore.decode(RadioStore.encode(original)))
    }

    @Test
    fun brokenStorageReadsAsEmpty() {
        assertEquals(emptyList<RadioStation>(), RadioStore.decode("not json"))
        assertEquals(emptyList<RadioStation>(), RadioStore.decode(null))
    }
}
