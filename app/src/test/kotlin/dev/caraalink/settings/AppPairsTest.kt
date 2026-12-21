package dev.caraalink.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The two-app layout's saved pairs: newest first, once each, four at most. */
class AppPairsTest {

    @Test
    fun aPairSavedAgainMovesToTheTop() {
        val pairs = AppSettings.addPair(listOf("a|b", "c|d"), "c|d")
        assertEquals(listOf("c|d", "a|b"), pairs)
    }

    @Test
    fun onlyTheNewestFourAreKept() {
        var pairs = emptyList<String>()
        for (i in 1..6) pairs = AppSettings.addPair(pairs, "l$i|r$i")
        assertEquals(listOf("l6|r6", "l5|r5", "l4|r4", "l3|r3"), pairs)
    }

    @Test
    fun aPairCanBeRemovedAndReadBack() {
        assertEquals(listOf("a|b"), AppSettings.removePair(listOf("a|b", "c|d"), "c|d"))
        assertEquals("com.google.android.apps.maps" to "com.spotify.music", AppSettings.appsOfPair(AppSettings.pairOf("com.google.android.apps.maps", "com.spotify.music")))
        assertNull(AppSettings.appsOfPair("broken"))
    }
}
