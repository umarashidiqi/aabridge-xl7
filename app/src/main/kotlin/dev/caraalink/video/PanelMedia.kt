package dev.caraalink.video

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.SystemClock
import dev.caraalink.aa.MediaExtras

/**
 * The latest [MediaExtras] from Android Auto, with the cover decoded once per song for [SidePanel].
 * Written on the session thread, read on the main thread; every field is replaced whole.
 */
object PanelMedia {

    @Volatile var extras = MediaExtras()
        private set

    /** The cover, scaled down to [ART_PX], or null when the phone sent none. */
    @Volatile var art: Bitmap? = null
        private set

    /** The cover's average colour, for the glow behind the panel; null without a cover. */
    @Volatile var artColor: Int? = null
        private set

    /** When [MediaExtras.positionSec] arrived, so the position can run on between status messages. */
    @Volatile private var positionAt = 0L

    /** Bumped when the cover changes, so the panel only redraws it then. */
    @Volatile var artVersion = 0
        private set

    /** Returns a line for the log the first time a song arrives, null otherwise. */
    fun onMessage(messageId: Int, body: ByteArray): String? {
        val before = extras
        val after = MediaExtras.apply(before, messageId, body)
        if (after === before) return null
        if (after.positionSec != before.positionSec) positionAt = SystemClock.elapsedRealtime()
        extras = after
        if (after.artKey == before.artKey) return null
        val decoded = after.art?.let(::decode)
        art = decoded
        artColor = decoded?.let(::average)
        artVersion++
        return "media extras: album_art=${after.art?.size ?: 0} bytes duration=${after.durationSec}s"
    }

    @Volatile private var phoneCoverKey = 0

    /**
     * The same, from the phone's own media session (car/PhoneMedia.kt) when Android Auto is not running.
     * [positionAtElapsed] is the session's elapsedRealtime of [positionSec].
     */
    fun fromPhone(durationSec: Int?, positionSec: Int?, positionAtElapsed: Long, cover: Bitmap?, coverKey: Int) {
        extras = MediaExtras(durationSec = durationSec, positionSec = positionSec)
        positionAt = if (positionAtElapsed > 0) positionAtElapsed else SystemClock.elapsedRealtime()
        if (coverKey == phoneCoverKey) return
        phoneCoverKey = coverKey
        val scaled = cover?.let { c ->
            val s = ART_PX.toFloat() / maxOf(c.width, c.height)
            if (s >= 1f) c else Bitmap.createScaledBitmap(c, (c.width * s).toInt().coerceAtLeast(1), (c.height * s).toInt().coerceAtLeast(1), true)
        }
        art = scaled
        artColor = scaled?.let(::average)
        artVersion++
    }

    /** Seconds into the song now, running on while it plays; null when the phone never said. */
    fun positionSec(playing: Boolean): Int? {
        val at = extras.positionSec ?: return null
        val run = if (playing) ((SystemClock.elapsedRealtime() - positionAt) / 1000).toInt() else 0
        return (at + run).coerceAtMost(extras.durationSec ?: Int.MAX_VALUE)
    }

    private fun decode(bytes: ByteArray): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= ART_PX && bounds.outHeight / (sample * 2) >= ART_PX) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    private fun average(bitmap: Bitmap): Int {
        val tiny = Bitmap.createScaledBitmap(bitmap, 1, 1, true)
        return tiny.getPixel(0, 0).also { if (tiny !== bitmap) tiny.recycle() } or Color.BLACK
    }

    private const val ART_PX = 256
}

/**
 * What the side panel needs from navigation beyond [dev.caraalink.aa.NextTurn]: Android Auto's own turn
 * picture when it sends one (old TURN_EVENT, field 4), and the distance left when guidance began, so a
 * bar can show how much of the route is done.
 */
object PanelNav {

    @Volatile var image: Bitmap? = null
        private set
    @Volatile var imageVersion = 0
        private set
    @Volatile private var imageKey = 0

    /** The largest distance left seen this route; the bar's 0 %. */
    @Volatile var routeMeters: Int? = null
        private set

    fun onMessage(messageId: Int, body: ByteArray, after: dev.caraalink.aa.NextTurn?) {
        if (after == null) {
            routeMeters = null
            setImage(null)
            return
        }
        after.remainingMeters?.let { left -> if (left > (routeMeters ?: 0)) routeMeters = left }
        if (messageId != dev.caraalink.aa.AaNavStatus.MSG_TURN_EVENT) return
        val fields = runCatching { dev.caraalink.aa.AaProtobuf.parse(body) }.getOrNull() ?: return
        setImage(fields.firstOrNull { it.number == 4 }?.bytes?.takeIf { it.isNotEmpty() })
    }

    private fun setImage(bytes: ByteArray?) {
        val key = bytes?.contentHashCode() ?: 0
        if (key == imageKey) return
        imageKey = key
        image = bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
        imageVersion++
    }
}
