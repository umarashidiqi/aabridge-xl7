package dev.caraalink.podcast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Apple's directory, a show's RSS feed, and where an episode was left. */
class PodcastTest {

    private val show = Show(1484709007, "PODKESMAS", "Podkesmas Asia", "https://art/600.jpg", "https://anchor.fm/s/f8e43c4/podcast/rss")

    @Test
    fun searchResultsWithoutAFeedAreDropped() {
        val json = """{"resultCount":2,"results":[
            {"collectionId":1484709007,"collectionName":"PODKESMAS","artistName":"Podkesmas Asia","feedUrl":"https://anchor.fm/s/f8e43c4/podcast/rss","artworkUrl600":"https://art/600.jpg"},
            {"collectionId":2,"collectionName":"No feed"}]}"""

        assertEquals(listOf(show), PodcastClient.parseShows(json))
    }

    @Test
    fun theChartGivesIdsInOrder() {
        val json = """{"feed":{"entry":[{"id":{"attributes":{"im:id":"11"}}},{"id":{"attributes":{"im:id":"22"}}}]}}"""

        assertEquals(listOf(11L, 22L), PodcastClient.parseTopIds(json))
    }

    @Test
    fun episodesComeFromAudioEnclosures() {
        val rss = """<?xml version="1.0"?><rss xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel>
            <title>PODKESMAS</title>
            <item><title><![CDATA[Episode 2]]></title><enclosure url="https://a/2.mp3" type="audio/mpeg"/>
              <itunes:duration>1:02:05</itunes:duration><pubDate>Fri, 11 Dec 2026 03:28:16 GMT</pubDate></item>
            <item><title>Trailer video</title><enclosure url="https://a/t.mp4" type="video/mp4"/></item>
            <item><title>Episode 1</title><enclosure url="https://a/1.mp3" type="audio/mpeg"/><itunes:duration>3600</itunes:duration></item>
            </channel></rss>"""
        val eps = PodcastClient.parseRss(rss, show)

        assertEquals(listOf("Episode 2", "Episode 1"), eps.map { it.title })
        assertEquals(3725, eps[0].durationSec)
        assertTrue(eps[0].publishedMs > 0)
        assertEquals(show, eps[0].show)
    }

    @Test
    fun durationsReadInEveryShape() {
        assertEquals(3725, PodcastClient.parseDuration("1:02:05"))
        assertEquals(3725, PodcastClient.parseDuration("62:05"))
        assertEquals(90, PodcastClient.parseDuration("90"))
        assertEquals(0, PodcastClient.parseDuration("lama"))
    }

    @Test
    fun anEpisodeNearlyHeardCountsAsPlayed() {
        val ep = Episode("E", "https://a/1.mp3", 3600, 0, "", show)
        val half = PodcastStore.withProgress(emptyList(), ep, 1_800_000, 3_600_000, 1)
        assertFalse(half.single().played)
        assertEquals(1_800_000L, half.single().positionMs)

        val done = PodcastStore.withProgress(half, ep, 3_500_000, 3_600_000, 2)
        assertTrue(done.single().played)
        assertEquals(0L, done.single().positionMs)
    }

    @Test
    fun progressReadsBackTheSame() {
        val ep = Episode("E", "https://a/1.mp3", 3600, 7, "", show)
        val list = PodcastStore.withProgress(emptyList(), ep, 5_000, 3_600_000, 9)

        assertEquals(list, PodcastStore.decodeProgress(PodcastStore.encodeProgress(list)))
        assertEquals(ep.id, Episode("other title", "https://a/1.mp3", 0, 0, "", show).id)
    }
}
