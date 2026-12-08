package dev.caraalink.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AaMediaStatusTest {
    private val metadata = AaProtobuf.Writer().string(1, "Bento").string(2, "Iwan Fals").string(3, "Album").int(6, 240).build()

    @Test
    fun readsSongAndArtist() {
        val now = AaMediaStatus.apply(null, AaMediaStatus.MSG_METADATA, metadata)
        assertEquals("Bento – Iwan Fals", now?.line())
        assertFalse(now!!.playing)
    }

    @Test
    fun playingFollowsTheState() {
        val playing = AaMediaStatus.apply(null, AaMediaStatus.MSG_STATUS, AaProtobuf.Writer().int(1, 2).string(2, "Spotify").build())
        assertTrue(playing!!.playing)
        val paused = AaMediaStatus.apply(playing, AaMediaStatus.MSG_STATUS, AaProtobuf.Writer().int(1, 3).build())
        assertFalse(paused!!.playing)
    }

    @Test
    fun keepsTheSongAcrossAStatusUpdate() {
        val withSong = AaMediaStatus.apply(null, AaMediaStatus.MSG_METADATA, metadata)
        val playing = AaMediaStatus.apply(withSong, AaMediaStatus.MSG_STATUS, AaProtobuf.Writer().int(1, 2).build())
        assertEquals("Bento", playing?.title)
        assertTrue(playing!!.playing)
    }

    @Test
    fun ignoresOtherOrBrokenMessages() {
        assertNull(AaMediaStatus.apply(null, 32770, metadata))
        assertNull(AaMediaStatus.apply(null, AaMediaStatus.MSG_METADATA, byteArrayOf(0x0A, 0x7F)))
    }
}

class MediaExtrasTest {
    private val cover = byteArrayOf(1, 2, 3, 4)
    private val metadata = AaProtobuf.Writer().string(1, "Bento").string(3, "Album").bytes(4, cover).int(6, 240).build()

    @Test
    fun readsAlbumCoverAndLength() {
        val extras = MediaExtras.apply(MediaExtras(), AaMediaStatus.MSG_METADATA, metadata)
        assertEquals("Album", extras.album)
        assertTrue(cover.contentEquals(extras.art))
        assertEquals(240, extras.durationSec)
        assertNull(extras.positionSec)
    }

    @Test
    fun statusMovesThePositionAndKeepsTheSong() {
        val song = MediaExtras.apply(MediaExtras(), AaMediaStatus.MSG_METADATA, metadata)
        val at = MediaExtras.apply(song, AaMediaStatus.MSG_STATUS, AaProtobuf.Writer().int(1, 2).string(2, "Spotify").int(3, 75).build())
        assertEquals(75, at.positionSec)
        assertEquals(240, at.durationSec)
        assertEquals(song.artKey, at.artKey)
    }

    @Test
    fun aNewSongWithoutACoverClearsTheOldOne() {
        val song = MediaExtras.apply(MediaExtras(), AaMediaStatus.MSG_METADATA, metadata)
        val next = MediaExtras.apply(song, AaMediaStatus.MSG_METADATA, AaProtobuf.Writer().string(1, "Lain").build())
        assertNull(next.art)
        assertNull(next.durationSec)
        assertEquals(0, next.artKey)
    }

    @Test
    fun ignoresOtherOrBrokenMessages() {
        val song = MediaExtras.apply(MediaExtras(), AaMediaStatus.MSG_METADATA, metadata)
        assertEquals(song, MediaExtras.apply(song, 32770, metadata))
        assertEquals(song, MediaExtras.apply(song, AaMediaStatus.MSG_METADATA, byteArrayOf(0x0A, 0x7F)))
    }
}
