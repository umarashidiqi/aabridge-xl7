package dev.caraalink.link

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent

/**
 * Car buttons that should act on whatever plays on the phone: the steering-wheel next/previous
 * and play/pause. Sent as media keys, so they reach the app holding the phone's media session
 * (Spotify, YouTube Music, Android Auto's or Gearslip's player) whichever source is on the car.
 *
 * CarbitLink's own codes for these are not known yet; HOME (1042) and BACK (1044) are the only
 * confirmed ones. Android's media key codes are passed through, and every other code is only
 * logged by [CarSession.onKey], so a car test fills this table.
 */
object CarKeys {

    private val passThrough = setOf(
        KeyEvent.KEYCODE_MEDIA_NEXT,
        KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_STOP,
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        KeyEvent.KEYCODE_MEDIA_REWIND,
    )

    /** The Android media key for car key [code], or null when it is not a media button. */
    fun mediaKeyFor(code: Int): Int? = code.takeIf { it in passThrough }

    /** Presses and releases [keyCode] for the phone's current media session. */
    fun press(context: Context, keyCode: Int) {
        val audio = context.getSystemService(AudioManager::class.java)
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0))
    }
}
