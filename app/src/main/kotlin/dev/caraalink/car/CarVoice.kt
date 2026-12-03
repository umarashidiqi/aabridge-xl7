package dev.caraalink.car

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.caraalink.LocaleWrap
import dev.caraalink.R
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings
import java.util.Locale

/**
 * Says a trip reminder through the car's speakers, the way a navigation prompt is: the phone's audio
 * goes to the car over Bluetooth, and music ducks while it speaks. Each reminder is also a
 * notification, so nothing is lost when text-to-speech is missing or the driver turned speech off.
 */
class CarVoice(context: Context) {

    /** Strings and speech in the app's own language (Settings → Language), not just the system's. */
    private val ctx = LocaleWrap.wrap(context.applicationContext)
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val logger = DiagnosticLogger(ctx, "trip")
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()

    private var tts: TextToSpeech? = null
    private var ready = false
    private val waiting = ArrayList<String>()
    private val lastSaid = HashMap<String, Long>()

    fun string(res: Int, vararg args: Any): String = ctx.getString(res, *args)
    fun quantity(res: Int, n: Int, vararg args: Any): String = ctx.resources.getQuantityString(res, n, *args)
    val english: Boolean get() = ctx.resources.configuration.locales[0].language == "en"

    fun start() {
        if (tts != null) return
        tts = TextToSpeech(ctx) { status ->
            if (status != TextToSpeech.SUCCESS) {
                logger.log("text-to-speech unavailable ($status): notifications only")
                return@TextToSpeech
            }
            val engine = tts ?: return@TextToSpeech
            val ui = ctx.resources.configuration.locales[0]
            val speech = if (ui.language == "in" || ui.language == "id") Locale("id", "ID") else ui
            val lang = engine.setLanguage(speech)
            if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                logger.log("no $speech voice; using the engine's default")
            }
            engine.setAudioAttributes(attributes)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { audio.abandonAudioFocusRequest(focus) }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { audio.abandonAudioFocusRequest(focus) }
            })
            ready = true
            waiting.forEach(::speak)
            waiting.clear()
        }
    }

    fun stop() {
        tts?.shutdown()
        tts = null
        ready = false
        waiting.clear()
        audio.abandonAudioFocusRequest(focus)
    }

    /** Speaks [text] (when speech is on) and posts it as a notification; the same words at most once a minute. */
    fun say(text: String, title: String = string(R.string.trip_channel), source: String? = null) {
        val now = System.currentTimeMillis()
        if (now - (lastSaid[text] ?: 0L) < REPEAT_GAP_MS) return
        lastSaid[text] = now
        logger.log("say: $text")
        notify(title, if (source != null) "$text\n$source" else text)
        if (!AppSettings.tripVoice(ctx)) return
        if (ready) speak(text) else waiting += text
    }

    private fun speak(text: String) {
        audio.requestAudioFocus(focus)
        tts?.speak(text, TextToSpeech.QUEUE_ADD, Bundle(), "trip-${text.hashCode()}")
    }

    private fun notify(title: String, text: String) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, string(R.string.trip_channel), NotificationManager.IMPORTANCE_HIGH),
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_car)
            .setContentTitle(title)
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIFICATION_BASE + (title.hashCode() and 0xff), n) }
    }

    private companion object {
        const val CHANNEL_ID = "trip"
        const val NOTIFICATION_BASE = 700
        const val REPEAT_GAP_MS = 60_000L
    }
}
