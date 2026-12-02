package dev.caraalink.diagnostics

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import dev.caraalink.settings.AppSettings

/**
 * Lightweight, purely-local instrumentation of the two video pipelines this
 * app already runs (CarbitLink mirror encode, and the AA receiver's decode).
 * No protocol bytes here -- this only counts and times frames the app itself
 * already produces/consumes, same as any app's own FPS counter.
 */
private class FrameRateCounter {
    private var windowStart = 0L
    private var count = 0
    private var bytes = 0L
    @Volatile var fps = 0f
    @Volatile var kbps = 0f

    @Synchronized
    fun record(size: Int) {
        val now = System.currentTimeMillis()
        if (windowStart == 0L) windowStart = now
        count++
        bytes += size
        val elapsed = now - windowStart
        if (elapsed >= 1000) {
            fps = count * 1000f / elapsed
            kbps = bytes * 8f / elapsed // bytes/ms * 8 = kbit/s
            windowStart = now
            count = 0
            bytes = 0
        }
    }
}

/** How the last car session went, kept after it ends so a driver can say "it stuttered" with numbers. */
data class SessionSummary(
    val endedAt: Long,
    val durationMs: Long,
    val aaFps: Int,
    val aaReconnects: Int,
    val aaDecoderMisses: Long,
    val mirrorFramesDropped: Long,
) {
    fun encode(): String = listOf(endedAt, durationMs, aaFps, aaReconnects, aaDecoderMisses, mirrorFramesDropped).joinToString("|")

    companion object {
        /** Sessions shorter than this were a failed connect, not a drive. */
        const val MIN_DURATION_MS = 10_000L

        /** A session counts as a drive only when it lasted and the car was sent a picture at all. */
        fun worthKeeping(durationMs: Long, aaFrames: Long, mirrorFrames: Long) =
            durationMs >= MIN_DURATION_MS && (aaFrames > 0 || mirrorFrames > 0)

        fun of(endedAt: Long, durationMs: Long, aaFrames: Long, reconnects: Int, misses: Long, dropped: Long) = SessionSummary(
            endedAt, durationMs, if (durationMs > 0) (aaFrames * 1000 / durationMs).toInt() else 0, reconnects, misses, dropped,
        )

        fun decode(text: String?): SessionSummary? {
            val p = text?.split('|')?.takeIf { it.size == 6 } ?: return null
            return runCatching {
                SessionSummary(p[0].toLong(), p[1].toLong(), p[2].toInt(), p[3].toInt(), p[4].toLong(), p[5].toLong())
            }.getOrNull()
        }
    }
}

object PerfStats {
    private val mirror = FrameRateCounter()
    private val aa = FrameRateCounter()
    @Volatile var mirrorFramesDropped = 0L
    @Volatile var aaReconnects = 0
    /** AA frames thrown away because the decoder had no free input buffer. */
    @Volatile var aaDecoderMisses = 0L
    @Volatile private var aaFrames = 0L
    @Volatile private var mirrorFrames = 0L
    @Volatile private var sessionStart = 0L

    fun recordMirrorFrame(size: Int) {
        mirrorFrames++
        mirror.record(size)
    }
    fun recordAaFrame(size: Int) {
        aaFrames++
        aa.record(size)
    }

    /** Zeroes the session counters; a car session calls this when it starts. */
    fun beginSession() {
        mirrorFramesDropped = 0
        aaReconnects = 0
        aaDecoderMisses = 0
        aaFrames = 0
        mirrorFrames = 0
        sessionStart = System.currentTimeMillis()
    }

    /** Saves the session's numbers once, when it ends; one where the car never showed up is left out. */
    fun endSession(context: Context) {
        val start = sessionStart
        if (start == 0L) return
        sessionStart = 0
        val now = System.currentTimeMillis()
        // Waiting on the hotspot for a car that never came is not a drive to report.
        if (!SessionSummary.worthKeeping(now - start, aaFrames, mirrorFrames)) return
        val summary = SessionSummary.of(now, now - start, aaFrames, aaReconnects, aaDecoderMisses, mirrorFramesDropped)
        AppSettings.setLastSession(context, summary.encode())
    }

    fun lastSession(context: Context): SessionSummary? = SessionSummary.decode(AppSettings.lastSession(context))

    fun summary(): String {
        val parts = mutableListOf<String>()
        if (mirror.fps > 0) parts += "Mirror ${mirror.fps.toInt()}fps/${mirror.kbps.toInt()}kbps"
        if (aa.fps > 0) parts += "AA ${aa.fps.toInt()}fps/${aa.kbps.toInt()}kbps"
        if (mirrorFramesDropped > 0) parts += "dropped $mirrorFramesDropped"
        if (aaReconnects > 0) parts += "AA reconnects $aaReconnects"
        if (aaDecoderMisses > 0) parts += "AA decoder misses $aaDecoderMisses"
        return if (parts.isEmpty()) "No active stream" else parts.joinToString("  ")
    }

    /**
     * Adds a small translucent HUD to [root] when Settings > Debug >
     * "On-screen debug overlay" is on -- works the same on the phone
     * (MainActivity, AaPreviewActivity) and the car (AaCarPresentation),
     * ticking every 500ms while attached.
     */
    fun attachHud(context: Context, root: FrameLayout) {
        if (!AppSettings.debugOverlay(context)) return
        val text = TextView(context).apply {
            setTextColor(0xFF9AFF9A.toInt())
            setBackgroundColor(0x99000000.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(context, 6), dp(context, 2), dp(context, 6), dp(context, 2))
        }
        val handler = Handler(Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                text.text = summary()
                handler.postDelayed(this, 500)
            }
        }
        text.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { tick.run() }
            override fun onViewDetachedFromWindow(v: View) { handler.removeCallbacks(tick) }
        })
        root.addView(text, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP or android.view.Gravity.END))
    }

    private fun dp(context: Context, v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}
