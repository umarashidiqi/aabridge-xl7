package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.link.CarKeys

/**
 * The panel beside Android Auto in split mode: the time, this drive's speed, time and distance, the
 * next prayer (when turned on), the next turn and what is playing, with previous / play-pause /
 * next -- plain views refreshed once a second from [DriveStats] and [ConnectionStateHolder] -- and a
 * row of sites that open in a [WebPanel] in its place. The last open site comes back when the panel
 * is rebuilt (Android Auto restarting rebuilds it).
 */
@SuppressLint("ViewConstructor")
class SidePanel(
    context: Context,
    /** Passed through from [WebPanel]: a video going full screen over the whole car screen. */
    private val onFullscreen: (view: View?, exit: () -> Unit) -> Unit,
) : FrameLayout(context) {

    private val home = LinearLayout(context)
    private var webPanel: WebPanel? = null

    private val speed = label(52f, TEXT, bold = true)
    private val trip = label(16f, MUTED)
    private val prayer = label(18f, ACCENT, bold = true)
    private val sitesRow by lazy { sites() }
    private val turn = label(22f, ACCENT, bold = true)
    private val song = label(22f, TEXT, bold = true)
    private val artist = label(18f, MUTED)
    private val playPause = button("⏯", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)

    private val listener: (ConnectionSnapshot) -> Unit = { snapshot -> post { show(snapshot) } }
    private val tick = object : Runnable {
        override fun run() {
            showDrive()
            // Read every tick, like the prayer time, so the setting applies without a reconnect.
            sitesRow.visibility = if (dev.caraalink.settings.AppSettings.panelSites(context)) View.VISIBLE else View.GONE
            postDelayed(this, 1_000)
        }
    }

    init {
        setBackgroundColor(BACKGROUND)
        home.orientation = LinearLayout.VERTICAL
        home.gravity = Gravity.CENTER
        home.setPadding(dp(20), dp(16), dp(20), dp(16))
        // A short (600 px) screen cannot always fit every line; scrolling beats cutting one off.
        addView(ScrollView(context).apply {
            isFillViewport = true
            addView(home, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        home.addView(TextClock(context).apply {
            format12Hour = "h:mm"
            format24Hour = "HH:mm"
            textSize = 40f
            setTextColor(TEXT)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        home.addView(speed, spaced(dp(8)))
        home.addView(trip, spaced(dp(0)))
        home.addView(prayer, spaced(dp(12)))
        home.addView(turn, spaced(dp(12)))
        home.addView(song, spaced(dp(20)))
        home.addView(artist, spaced(dp(4)))
        home.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(button("⏮", KeyEvent.KEYCODE_MEDIA_PREVIOUS))
            addView(playPause, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(16); marginEnd = dp(16) })
            addView(button("⏭", KeyEvent.KEYCODE_MEDIA_NEXT))
        }, spaced(dp(20)))
        home.addView(sitesRow, spaced(dp(28)))
        show(ConnectionStateHolder.snapshot)
        dev.caraalink.settings.AppSettings.lastWebUrl(context)?.let { openWeb(it) }
    }

    private fun openWeb(url: String) {
        closeWeb()
        val panel = WebPanel(context, url, onClose = { closeWeb() }, onFullscreen = onFullscreen)
        webPanel = panel
        home.visibility = View.GONE
        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun closeWeb() {
        webPanel?.let { removeView(it) }
        webPanel = null
        home.visibility = View.VISIBLE
    }

    /** The sites row: two per line so the labels stay readable on a narrow panel. */
    private fun sites() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        WebPanel.SITES.chunked(2).forEach { pair ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                pair.forEach { site ->
                    addView(siteTile(site) { openWeb(site.url) }, LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
                }
            })
        }
    }

    /**
     * The site's own app icon when that app is on the phone (YouTube, Spotify...), its name otherwise.
     * The icon comes from the installed app, so nothing of theirs is copied into ours.
     */
    private fun siteTile(site: WebPanel.Site, onTap: () -> Unit): View {
        val icon = runCatching { context.packageManager.getApplicationIcon(site.iconPackage) }.getOrNull()
        val tile = if (icon != null) {
            ImageView(context).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                contentDescription = context.getString(site.label)
            }
        } else {
            TextView(context).apply {
                setText(site.label)
                textSize = 18f
                setTextColor(TEXT)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
        }
        return tile.apply {
            background = GradientDrawable().apply { setColor(SURFACE); cornerRadius = dp(14).toFloat() }
            isClickable = true
            setOnClickListener { onTap() }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ConnectionStateHolder.addListener(listener)
        show(ConnectionStateHolder.snapshot)
        removeCallbacks(tick)
        post(tick)
    }

    override fun onDetachedFromWindow() {
        ConnectionStateHolder.removeListener(listener)
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    private fun show(snapshot: ConnectionSnapshot) {
        val next = snapshot.nextTurn?.line()
        turn.text = next.orEmpty()
        turn.visibility = if (next == null) View.GONE else View.VISIBLE
        val playing = snapshot.nowPlaying
        val title = playing?.title?.takeIf { it.isNotBlank() }
        song.text = title ?: context.getString(R.string.panel_nothing_playing)
        song.setTextColor(if (title == null) MUTED else TEXT)
        val by = playing?.artist?.takeIf { it.isNotBlank() }
        artist.text = by.orEmpty()
        artist.visibility = if (by == null) View.GONE else View.VISIBLE
        playPause.text = if (playing?.playing == true) "⏸" else "▶"
    }

    /** Speed, this drive's time and distance, and the next prayer if the driver turned it on. */
    private fun showDrive() {
        val now = System.currentTimeMillis()
        val kmh = dev.caraalink.car.DriveStats.speedKmh(now)
        speed.text = android.text.SpannableStringBuilder().apply {
            append(kmh?.toString() ?: "–")
            val unit = length
            append(" ").append(context.getString(R.string.panel_speed_unit))
            setSpan(android.text.style.RelativeSizeSpan(0.35f), unit, length, 0)
        }
        val minutes = dev.caraalink.car.DriveStats.elapsedMs(now) / 60_000
        trip.text = context.getString(
            R.string.panel_trip,
            "%d:%02d".format(minutes / 60, minutes % 60),
            "%.1f".format(dev.caraalink.car.DriveStats.meters / 1000),
        )
        val lat = dev.caraalink.car.DriveStats.lastLat
        val lon = dev.caraalink.car.DriveStats.lastLon
        if (!dev.caraalink.settings.AppSettings.panelPrayer(context) || lat == null || lon == null) {
            prayer.visibility = View.GONE
            return
        }
        val next = runCatching { dev.caraalink.car.PrayerTimes.next(now, lat, lon) }.getOrNull()
        if (next == null) {
            prayer.visibility = View.GONE
            return
        }
        val name = context.getString(PRAYER_NAMES.getValue(next.prayer))
        val at = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(next.atMillis))
        prayer.text = context.getString(R.string.panel_prayer_next, name, at, next.minutesLeft)
        prayer.visibility = View.VISIBLE
    }

    private fun label(size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun button(glyph: String, keyCode: Int) = TextView(context).apply {
        text = glyph
        textSize = 28f
        setTextColor(TEXT)
        gravity = Gravity.CENTER
        minWidth = dp(72)
        minHeight = dp(72)
        background = GradientDrawable().apply { setColor(SURFACE); cornerRadius = dp(36).toFloat() }
        isClickable = true
        setOnClickListener { CarKeys.press(context, keyCode) }
    }

    private fun spaced(top: Int) =
        LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = top }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private companion object {
        val PRAYER_NAMES = mapOf(
            dev.caraalink.car.PrayerTimes.Prayer.FAJR to R.string.prayer_fajr,
            dev.caraalink.car.PrayerTimes.Prayer.DHUHR to R.string.prayer_dhuhr,
            dev.caraalink.car.PrayerTimes.Prayer.ASR to R.string.prayer_asr,
            dev.caraalink.car.PrayerTimes.Prayer.MAGHRIB to R.string.prayer_maghrib,
            dev.caraalink.car.PrayerTimes.Prayer.ISHA to R.string.prayer_isha,
        )
        // The phone's O21 dashboard palette, as on CarStatusPresentation.
        val BACKGROUND = Color.parseColor("#0A0E12")
        val SURFACE = Color.parseColor("#121A20")
        val ACCENT = Color.parseColor("#5EEAD4")
        val MUTED = Color.parseColor("#8AA3A8")
        val TEXT = Color.parseColor("#E8F1F2")
    }
}
