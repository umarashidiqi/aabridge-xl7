package dev.caraalink.video

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the car keyboard types is spliced into JavaScript, so it must never break out of the string. */
class WebPanelTest {

    @Test
    fun plainTextIsQuotedAsIs() {
        assertEquals("\"dewa 19\"", WebPanel.jsString("dewa 19"))
    }

    @Test
    fun quotesBackslashesAndNewlinesAreEscaped() {
        assertEquals("\"a\\\"b\\\\c\\nd\"", WebPanel.jsString("a\"b\\c\nd"))
    }

    @Test
    fun lineSeparatorsAndControlCharactersCannotEndTheStatement() {
        assertEquals("\"\\u2028\\u0001\"", WebPanel.jsString(" \u0001"))
    }

    @Test
    fun cinemaModeIsOfferedOnYouTubeButNotYouTubeMusic() {
        assertEquals(true, WebPanel.isYouTube("https://m.youtube.com/"))
        assertEquals(true, WebPanel.isYouTube("https://www.youtube.com/watch?v=abc"))
        assertEquals(false, WebPanel.isYouTube("https://music.youtube.com/watch?v=abc"))
        assertEquals(false, WebPanel.isYouTube("https://open.spotify.com"))
        assertEquals(false, WebPanel.isYouTube(null))
    }

    @Test
    fun onlyAVideoPageIsLaidOutForCinema() {
        assertEquals(true, WebPanel.isYouTubeWatch("https://m.youtube.com/watch?v=abc&list=PL1"))
        assertEquals(false, WebPanel.isYouTubeWatch("https://m.youtube.com/results?search_query=dewa"))
        assertEquals(false, WebPanel.isYouTubeWatch("https://m.youtube.com/"))
    }

    @Test
    fun cinemaModeOpensTheSameVideoAndMixOnDesktopYouTubeFromTheSameSecond() {
        assertEquals(
            "https://www.youtube.com/watch?v=abc&list=RDabc&index=3&t=95s",
            WebPanel.desktopWatchUrl("https://m.youtube.com/watch?v=abc&list=RDabc&t=12s&index=3", 95),
        )
        assertEquals("https://www.youtube.com/watch?v=abc", WebPanel.desktopWatchUrl("https://m.youtube.com/watch?v=abc", 0))
    }

    @Test
    fun leavingCinemaModeGoesBackToMobileYouTube() {
        assertEquals("https://m.youtube.com/watch?v=xyz&list=RDabc&t=7s", WebPanel.mobileUrl("https://www.youtube.com/watch?v=xyz&list=RDabc&t=1s", 7))
        // Away from a video (a search from the desktop page) there is no time to keep.
        assertEquals("https://m.youtube.com/results?search_query=dewa", WebPanel.mobileUrl("https://www.youtube.com/results?search_query=dewa", 7))
        assertEquals("https://m.youtube.com/", WebPanel.mobileUrl("https://www.youtube.com", 0))
    }

    @Test
    fun theSkipButtonIsTappedWhereThePageDrewIt() {
        // Mobile panel: a 300 px page on an 825 px view (density 2.75).
        assertEquals(825f to 275f, WebPanel.skipTapPoint(300f, 100f, 300f, 825))
        // Desktop cinema mode: a 1280 px page scaled onto a 2160 px wide view.
        assertEquals(1080f to 540f, WebPanel.skipTapPoint(640f, 320f, 1280f, 2160))
    }

    @Test
    fun noTapBeforeThePageOrTheViewIsLaidOut() {
        assertEquals(null, WebPanel.skipTapPoint(10f, 10f, 0f, 855))
        assertEquals(null, WebPanel.skipTapPoint(10f, 10f, 311f, 0))
    }

    @Test
    fun onlyNetflixGetsTheDesktopPageAndTheDrm() {
        assertEquals(true, WebPanel.isNetflix("https://www.netflix.com/browse"))
        assertEquals(true, WebPanel.isNetflix("https://netflix.com"))
        assertEquals(false, WebPanel.isNetflix("https://notnetflix.com"))
        assertEquals(false, WebPanel.isNetflix("https://m.youtube.com"))
        assertEquals(false, WebPanel.isNetflix(null))
        assertEquals(true, WebPanel.wantsDesktop("https://www.netflix.com/watch/123"))
        assertEquals(false, WebPanel.wantsDesktop("https://www.google.com"))
    }
}
