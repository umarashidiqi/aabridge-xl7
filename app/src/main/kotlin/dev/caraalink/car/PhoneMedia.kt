package dev.caraalink.car

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationManagerCompat
import dev.caraalink.aa.NowPlaying
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.video.PanelMedia

/**
 * What plays on the phone, straight from its media sessions, for the car without Android Auto (where
 * Android Auto's media status is not there to tell us). Feeds the same places Android Auto does
 * ([ConnectionStateHolder]'s nowPlaying and [PanelMedia]), so the panel and the dashboard show it alike.
 * Needs notification access ([MediaAccessService]); without it nothing is shown and the controls fall
 * back to media keys.
 */
object PhoneMedia {

    private val main = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var component: ComponentName? = null
    private var controller: MediaController? = null
    @Volatile var running = false
        private set
    /** The drive log, so a steering-wheel press shows up as the track it changed to. */
    private var logger: dev.caraalink.diagnostics.DiagnosticLogger? = null
    private var logged: Triple<String?, String?, Boolean>? = null

    fun granted(context: Context): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { list -> follow(list.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            publish()
            // Another player may have started meanwhile; follow whichever plays.
            component?.let { c -> manager?.let { m -> runCatching { follow(m.getActiveSessions(c)) } } }
        }
        override fun onSessionDestroyed() {
            controller = null
            publish()
        }
    }

    /** Starts following the phone's players. Safe to call again; false without notification access. */
    fun start(context: Context): Boolean {
        val app = context.applicationContext
        if (!granted(app)) return false
        if (running) return true
        val m = app.getSystemService(MediaSessionManager::class.java) ?: return false
        val c = ComponentName(app, MediaAccessService::class.java)
        runCatching {
            m.addOnActiveSessionsChangedListener(sessions, c, main)
            follow(m.getActiveSessions(c))
        }.onFailure { return false }
        manager = m
        component = c
        logger = dev.caraalink.diagnostics.DiagnosticLogger(app, "phone-media")
        running = true
        return true
    }

    fun stop() {
        if (!running) return
        runCatching { manager?.removeOnActiveSessionsChangedListener(sessions) }
        controller?.unregisterCallback(callback)
        controller = null
        manager = null
        component = null
        logger = null
        logged = null
        running = false
    }

    /** The playing session, else the most recent one. */
    private fun follow(list: List<MediaController>) {
        val pick = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (pick?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(callback)
        controller = pick
        pick?.registerCallback(callback, main)
        publish()
    }

    private fun publish() {
        val c = controller
        val meta = c?.metadata
        val state = c?.playbackState
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val playing = state?.state == PlaybackState.STATE_PLAYING
        // Only what changed: the player, the track, or playing and paused.
        val now = Triple(c?.packageName, title, playing)
        if (now != logged) {
            logged = now
            logger?.log("${c?.packageName ?: "no player"}: ${if (playing) "playing" else "paused"} ${title ?: ""}".trimEnd())
        }
        ConnectionStateHolder.update { it.copy(nowPlaying = if (title == null && artist == null) null else NowPlaying(title, artist, playing)) }
        val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 }?.let { (it / 1000).toInt() }
        val cover: Bitmap? = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        PanelMedia.fromPhone(
            durationSec = duration,
            positionSec = state?.position?.takeIf { it >= 0 }?.let { (it / 1000).toInt() },
            positionAtElapsed = state?.lastPositionUpdateTime ?: 0L,
            cover = cover,
            coverKey = cover?.let { System.identityHashCode(it) * 31 + (title?.hashCode() ?: 0) } ?: 0,
        )
    }

    /** Play/pause, next and previous on the followed player; media keys when there is none. */
    fun playPause(context: Context) = controller?.let { c ->
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    } ?: dev.caraalink.link.CarKeys.press(context, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)

    fun next(context: Context) = controller?.transportControls?.skipToNext()
        ?: dev.caraalink.link.CarKeys.press(context, android.view.KeyEvent.KEYCODE_MEDIA_NEXT)

    fun previous(context: Context) = controller?.transportControls?.skipToPrevious()
        ?: dev.caraalink.link.CarKeys.press(context, android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)

    /**
     * Pauses every player that plays now (Spotify and AA Bridge's radio can both be on), for the end of
     * a car session without Android Auto; a pause key for the current player without notification access.
     */
    fun pauseAll(context: Context) {
        val app = context.applicationContext
        val paused = granted(app) && runCatching {
            val m = app.getSystemService(MediaSessionManager::class.java) ?: return@runCatching false
            m.getActiveSessions(ComponentName(app, MediaAccessService::class.java))
                .filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                .forEach { it.transportControls.pause() }
            true
        }.getOrDefault(false)
        if (!paused) dev.caraalink.link.CarKeys.press(app, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
    }
}
