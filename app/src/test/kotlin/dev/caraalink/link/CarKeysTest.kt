package dev.caraalink.link

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarKeysTest {

    @Test
    fun homeAndBackStayCarKeys() {
        assertNull(CarKeys.mediaKeyFor(MirrorControlChannel.KEY_HOME))
        assertNull(CarKeys.mediaKeyFor(MirrorControlChannel.KEY_BACK))
    }

    @Test
    fun androidMediaKeysPassStraightThrough() {
        assertEquals(KeyEvent.KEYCODE_MEDIA_NEXT, CarKeys.mediaKeyFor(KeyEvent.KEYCODE_MEDIA_NEXT))
        assertEquals(KeyEvent.KEYCODE_MEDIA_PREVIOUS, CarKeys.mediaKeyFor(KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        assertEquals(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, CarKeys.mediaKeyFor(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    }

    @Test
    fun unknownCodesAreOnlyLogged() = assertNull(CarKeys.mediaKeyFor(4242))
}
