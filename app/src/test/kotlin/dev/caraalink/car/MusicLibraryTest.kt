package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicLibraryTest {
    @Test
    fun aSongIdComesBackFromItsMediaIdAndNothingElseDoes() {
        assertEquals(42L, MusicLibrary.idOf("song:42"))
        assertNull(MusicLibrary.idOf("st:9617a958-0601-11e8-ae97-52543be04c81"))
        assertNull(MusicLibrary.idOf("folder:songs"))
        assertNull(MusicLibrary.idOf("song:abc"))
    }

    @Test
    fun anUntaggedArtistIsNone() {
        assertNull(MusicLibrary.artistOf("<unknown>"))
        assertNull(MusicLibrary.artistOf(" "))
        assertEquals("Nadhif Basalamah", MusicLibrary.artistOf("Nadhif Basalamah"))
    }
}
