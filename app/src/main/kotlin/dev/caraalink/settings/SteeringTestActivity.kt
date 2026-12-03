package dev.caraalink.settings

import android.app.Activity
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.util.TypedValue
import android.view.KeyEvent
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.diagnostics.DiagnosticLogger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lanjutan → Debug → Uji tombol setir: does the car send its steering-wheel buttons to the phone
 * over Bluetooth (AVRCP)? While open, this screen holds a media session that is "playing" silence,
 * so Android routes media buttons here, and lists each one. It lets go the moment it closes, so it
 * never takes buttons from a real player.
 */
class SteeringTestActivity : Activity() {

    override fun attachBaseContext(newBase: android.content.Context) =
        super.attachBaseContext(dev.caraalink.LocaleWrap.wrap(newBase))

    private lateinit var session: MediaSession
    private var silence: AudioTrack? = null
    private lateinit var list: TextView
    private val logger by lazy { DiagnosticLogger(this, "steering-test") }
    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.steering_test_title)
        val pad = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20f, resources.displayMetrics).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        column.addView(TextView(this).apply {
            setText(R.string.steering_test_body)
            textSize = 16f
            setTextColor(0xFF8AA3A8.toInt())
        })
        list = TextView(this).apply {
            textSize = 18f
            setTextColor(0xFF5EEAD4.toInt())
            setPadding(0, pad, 0, 0)
            setText(R.string.steering_test_waiting)
        }
        column.addView(list)
        // The app's dashboard colours, readable whatever theme the phone is in.
        setContentView(ScrollView(this).apply {
            setBackgroundColor(0xFF0A0E12.toInt())
            addView(column)
        })
        padForSystemBars()

        session = MediaSession(this, "AABridgeSteeringTest").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    @Suppress("DEPRECATION") // the typed overload is API 33+, this app runs from 29
                    val event = mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
                    if (event?.action == KeyEvent.ACTION_DOWN) show(KeyEvent.keyCodeToString(event.keyCode), "media button")
                    return true
                }
                override fun onPlay() = show("PLAY", "transport")
                override fun onPause() = show("PAUSE", "transport")
                override fun onSkipToNext() = show("NEXT", "transport")
                override fun onSkipToPrevious() = show("PREVIOUS", "transport")
            })
            setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                    )
                    .setState(PlaybackState.STATE_PLAYING, 0, 1f)
                    .build(),
            )
            isActive = true
        }
        // Android sends media buttons to the session that played audio last; a quiet track makes that us.
        silence = runCatching {
            val rate = 8_000
            val samples = ShortArray(rate) // one second of silence, looped
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build().apply {
                    write(samples, 0, samples.size)
                    setLoopPoints(0, samples.size, -1)
                    play()
                }
        }.getOrNull()
        logger.log("steering test open")
    }

    private fun show(what: String, via: String) {
        val line = "${time.format(Date())}  $what  ($via)"
        logger.log("steering test: $what via $via")
        runOnUiThread {
            val previous = list.text.toString().takeUnless { it == getString(R.string.steering_test_waiting) }.orEmpty()
            list.text = if (previous.isEmpty()) line else "$line\n$previous"
        }
    }

    override fun onDestroy() {
        silence?.let { runCatching { it.stop(); it.release() } }
        silence = null
        session.isActive = false
        session.release()
        logger.log("steering test closed")
        super.onDestroy()
    }
}
