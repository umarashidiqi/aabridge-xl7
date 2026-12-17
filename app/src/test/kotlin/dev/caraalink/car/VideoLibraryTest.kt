package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoLibraryTest {

    @Test
    fun lengthsReadLikeAPlayerShowsThem() {
        assertEquals("0:42", VideoLibrary.formatDuration(42_000))
        assertEquals("4:12", VideoLibrary.formatDuration(252_000))
        assertEquals("45:00", VideoLibrary.formatDuration(2_700_000))
        assertEquals("1:02:03", VideoLibrary.formatDuration(3_723_000))
        assertEquals("0:00", VideoLibrary.formatDuration(-5))
    }

    @Test
    fun theTitleIsTheFileNameWithoutItsExtension() {
        assertEquals("Ignis Road Trip - Bromo", VideoLibrary.titleOf("Ignis Road Trip - Bromo.mp4"))
        assertEquals("v1.2 final", VideoLibrary.titleOf("v1.2 final.mkv"))
        assertEquals("noext", VideoLibrary.titleOf("noext"))
    }

    @Test
    fun theQualityTagComesFromTheHeight() {
        assertEquals("1080p", VideoLibrary.quality(1080))
        assertNull(VideoLibrary.quality(0))
        // A portrait phone video is 1080x1920: still 1080p.
        assertEquals(1080, VideoLibrary.shortSide(1080, 1920))
        assertEquals(720, VideoLibrary.shortSide(1280, 720))
        assertEquals(1080, VideoLibrary.shortSide(0, 1080))
    }
}
