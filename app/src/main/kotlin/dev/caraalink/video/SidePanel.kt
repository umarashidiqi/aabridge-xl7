package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.content.res.ColorStateList
import android.graphics.Typeface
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
 * The panel beside Android Auto in split mode: the time and date with the next prayer (when turned on)
 * in an amber pill, a speedometer arc, the time to arrive (or this drive's time and distance), the
 * next turn with its arrow, what is playing -- its cover, how far it has played, previous / play-pause
 * / next -- and a row of sites that open in a [WebPanel] in its place. Plain views refreshed once a
 * second from [DriveStats], [PanelMedia], [PanelNav] and [ConnectionStateHolder]; the look lives in
 * [Glass]. The last open site comes back when the panel is rebuilt (Android Auto restarting rebuilds it).
 */
@SuppressLint("ViewConstructor")
class SidePanel(
    context: Context,
    /** Passed through from [WebPanel]: YouTube's cinema mode wants the whole car screen, or gives it back. */
    private val onCinema: (Boolean) -> Unit = {},
    /** Passed through from [WebPanel]: a video going full screen over the whole car screen. */
    private val onFullscreen: (view: View?, exit: () -> Unit) -> Unit,
) : FrameLayout(context) {

    private val backdrop = GlassBackdrop(context)
    private val scroll = ScrollView(context)
    private val home = LinearLayout(context)
    private var webPanel: WebPanel? = null

    private val date = label(14f, MUTED, Typeface.NORMAL).apply { gravity = Gravity.START; maxLines = 1 }
    private val prayerTime = label(14f, AMBER, Typeface.BOLD).apply { maxLines = 1 }
    private val prayerLeft = label(12f, MUTED, Typeface.NORMAL).apply { gravity = Gravity.END; maxLines = 1 }
    private val prayerBox by lazy { prayer() }

    private val arc = SpeedArc(context, dp(7).toFloat())
    private val speed = label(46f, TEXT, Typeface.BOLD).apply { fitOneLine(22, 46) }
    private val speedCard by lazy { speedCard() }
    private val tripLabel = label(11f, FAINT, Typeface.BOLD).apply { gravity = Gravity.START; letterSpacing = 0.14f; maxLines = 1 }
    private val tripValue = label(40f, TEXT, Typeface.BOLD).apply { gravity = Gravity.START; fitOneLine(20, 40) }
    private val tripBar = GlassProgress(context, dp(5).toFloat())
    private val tripDistance = label(12f, GREEN_TEXT, Typeface.BOLD).apply { maxLines = 1 }

    private val turnIcon = ImageView(context).apply {
        background = GreenDrawable(dp(14).toFloat())
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(14), dp(14), dp(14), dp(14))
        imageTintList = ColorStateList.valueOf(ON_GREEN)
    }
    private val turnDistance = label(22f, TEXT, Typeface.BOLD).apply { gravity = Gravity.START; maxLines = 1 }
    private val turnRoad = label(14f, GREEN_TEXT, Typeface.BOLD).apply { gravity = Gravity.START; maxLines = 1 }
    private val turnCard by lazy { turnCard() }
    private var shownTurnImage = -1

    private val art = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, dp(14).toFloat())
        }
    }
    private val song = label(18f, TEXT, Typeface.BOLD).apply { gravity = Gravity.START; maxLines = 1 }
    private val artist = label(14f, MUTED, Typeface.NORMAL).apply { gravity = Gravity.START; maxLines = 1 }
    private val progress = GlassProgress(context, dp(4).toFloat())
    private val elapsed = label(11f, MUTED, Typeface.BOLD).apply { maxLines = 1 }
    private val length = label(11f, MUTED, Typeface.BOLD).apply { maxLines = 1 }
    private val progressRow = LinearLayout(context)
    private val playPause = ImageView(context)
    private var shownArt = -1
    private var shownSong: String? = null

    private val sitesRow by lazy { sites() }
    private val siteLabels = ArrayList<TextView>()
    private var sitesOn = dev.caraalink.settings.AppSettings.panelSites(context)
    private var refit = true
    private var fittedWidth = 0
    private var fittedHeight = 0

    private val listener: (ConnectionSnapshot) -> Unit = { snapshot -> post { show(snapshot) } }
    private val tick = object : Runnable {
        override fun run() {
            showDrive()
            showProgress()
            // Read every tick, like the prayer time, so the setting applies without a reconnect.
            val sites = dev.caraalink.settings.AppSettings.panelSites(context)
            if (sites != sitesOn) { sitesOn = sites; fit() }
            postDelayed(this, 1_000)
        }
    }

    init {
        setBackgroundColor(BACKGROUND)
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        home.orientation = LinearLayout.VERTICAL
        home.gravity = Gravity.CENTER_VERTICAL
        home.setPadding(dp(16), dp(14), dp(16), dp(14))
        // [fit] squeezes the panel to the screen; scrolling is only the last resort on a very short one.
        addView(scroll.apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(home, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        home.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextClock(context).apply {
                    format12Hour = "h:mm"
                    format24Hour = "HH:mm"
                    setTextColor(TEXT)
                    typeface = Glass.font(context, 300)
                    includeFontPadding = false
                    // One line always: on a narrow panel the time shrinks instead of breaking "17:0 / 6".
                    fitOneLine(28, 56)
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                // Auto-size needs a bounded height to grow into; 72dp holds 56sp on one line.
                }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(72)))
                addView(date, spaced(dp(2)))
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(prayerBox, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        })
        home.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(speedCard, LinearLayout.LayoutParams(0, dp(130), 1f).apply { marginEnd = dp(6) })
            addView(tripCard(), LinearLayout.LayoutParams(0, dp(130), 1f).apply { marginStart = dp(6) })
        }, spaced(dp(12)))
        home.addView(turnCard, spaced(dp(12)))
        home.addView(media(), spaced(dp(12)))
        home.addView(sitesRow, spaced(dp(12)))
        squeezeTo(0)
        show(ConnectionStateHolder.snapshot)
        dev.caraalink.settings.AppSettings.lastWebUrl(context)?.let { openWeb(it) }
    }

    /** The next prayer: an amber pill with a moon, and the minutes left under it. */
    private fun prayer() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.END
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val glow = dp(5)
            background = CardDrawable(dp(20).toFloat(), dp(1).toFloat(), fill = Color.argb(34, 253, 186, 116), edge = Color.argb(150, 253, 186, 116), glow = glow.toFloat())
            setPadding(dp(14) + glow, dp(8) + glow, dp(16) + glow, dp(8) + glow)
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_moon)
                imageTintList = ColorStateList.valueOf(AMBER)
            }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(8) })
            addView(prayerTime)
        }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(prayerLeft, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2); marginEnd = dp(6) })
    }

    /** The speedometer: the arc, the number inside it and KM/H under the number. */
    private fun speedCard() = FrameLayout(context).apply {
        background = CardDrawable(dp(20).toFloat(), dp(1).toFloat())
        setPadding(dp(14), dp(14), dp(14), dp(8))
        addView(arc, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(speed, LinearLayout.LayoutParams(dp(110), LayoutParams.WRAP_CONTENT))
            addView(label(11f, GREEN_TEXT, Typeface.BOLD).apply {
                text = context.getString(R.string.panel_speed_unit).uppercase()
                letterSpacing = 0.14f
            })
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    /** Time to arrive and the route done while navigating; this drive's time and distance otherwise. */
    private fun tripCard() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        background = CardDrawable(dp(20).toFloat(), dp(1).toFloat())
        setPadding(dp(18), dp(12), dp(18), dp(12))
        addView(tripLabel)
        addView(tripValue, spaced(dp(2)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(tripBar, LinearLayout.LayoutParams(0, dp(5), 1f).apply { marginEnd = dp(10) })
            addView(tripDistance)
        }, spaced(dp(8)))
    }

    /** The next turn: a green square with the arrow, the distance large, what to do and the road in green. */
    private fun turnCard() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = CardDrawable(dp(20).toFloat(), dp(1).toFloat(), fill = Color.argb(30, 34, 197, 94), edge = Color.argb(90, 34, 197, 94))
        setPadding(dp(12), dp(12), dp(16), dp(12))
        addView(turnIcon, LinearLayout.LayoutParams(dp(60), dp(60)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(turnDistance)
            addView(turnRoad, spaced(dp(2)))
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
    }

    /** The song card: cover and names side by side, how far it has played, and the three buttons. */
    private fun media() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = CardDrawable(dp(20).toFloat(), dp(1).toFloat())
        setPadding(dp(18), dp(16), dp(18), dp(14))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(art, LinearLayout.LayoutParams(dp(64), dp(64)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(song)
                addView(artist, spaced(dp(2)))
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
        })
        progressRow.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(elapsed, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(10) })
            addView(progress, LinearLayout.LayoutParams(0, dp(4), 1f))
            addView(length, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) })
        }
        addView(progressRow, spaced(dp(12)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(roundButton(R.drawable.ic_skip_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS), LinearLayout.LayoutParams(dp(52), dp(52)))
            playPause.apply {
                val glow = dp(8)
                background = GreenDrawable(dp(40).toFloat(), glow.toFloat())
                imageTintList = ColorStateList.valueOf(ON_GREEN)
                setPadding(dp(19) + glow, dp(19) + glow, dp(19) + glow, dp(19) + glow)
                isClickable = true
                setOnClickListener { CarKeys.press(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
            }
            // The play button's glow is drawn inside its own bounds, so it is laid out that much larger.
            addView(playPause, LinearLayout.LayoutParams(dp(62 + 16), dp(62 + 16)).apply { marginStart = dp(18) - dp(8); marginEnd = dp(18) - dp(8) })
            addView(roundButton(R.drawable.ic_skip_next, KeyEvent.KEYCODE_MEDIA_NEXT), LinearLayout.LayoutParams(dp(52), dp(52)))
        }, spaced(dp(4)))
    }

    private fun openWeb(url: String) {
        closeWeb()
        val panel = WebPanel(context, url, onClose = { closeWeb() }, onFullscreen = onFullscreen, onCinema = onCinema)
        webPanel = panel
        home.visibility = View.GONE
        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun closeWeb() {
        webPanel?.let { removeView(it) }
        webPanel = null
        onCinema(false)
        home.visibility = View.VISIBLE
    }

    /** The sites in one row of tiles, a line icon over the name; the names go first when space is short. */
    private fun sites() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        WebPanel.SITES.forEachIndexed { i, site ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = CardDrawable(dp(16).toFloat(), dp(1).toFloat())
                isClickable = true
                contentDescription = context.getString(site.label)
                setOnClickListener { openWeb(site.url) }
                addView(ImageView(context).apply {
                    setImageResource(site.glyph)
                    imageTintList = ColorStateList.valueOf(TEXT)
                }, LinearLayout.LayoutParams(dp(22), dp(22)))
                addView(label(12f, MUTED, Typeface.BOLD).apply {
                    setText(site.label)
                    maxLines = 1
                    siteLabels += this
                }, spaced(dp(4)).apply { width = LayoutParams.WRAP_CONTENT })
            }, LinearLayout.LayoutParams(0, dp(68), 1f).apply { if (i > 0) marginStart = dp(10) })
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
        showTurn(snapshot.nextTurn)
        val playing = snapshot.nowPlaying
        val title = playing?.title?.takeIf { it.isNotBlank() }
        if (title != shownSong) {
            shownSong = title
            fadeIn(song, artist)
        }
        song.text = title ?: context.getString(R.string.panel_nothing_playing)
        song.setTextColor(if (title == null) MUTED else TEXT)
        val by = playing?.artist?.takeIf { it.isNotBlank() }
        artist.text = by.orEmpty()
        artist.visibility = if (by == null) View.GONE else View.VISIBLE
        playPause.setImageResource(if (playing?.playing == true) R.drawable.ic_pause else R.drawable.ic_play)
        showArt()
        showProgress()
        showTrip(snapshot.nextTurn)
    }

    /** The turn card while navigating: Android Auto's own arrow when it sends one, ours for the maneuver otherwise. */
    private fun showTurn(turn: dev.caraalink.aa.NextTurn?) {
        setShown(turnCard, turn?.line() != null)
        if (turn == null) return
        turnDistance.text = turn.distance.orEmpty()
        turnDistance.visibility = if (turn.distance == null) View.GONE else View.VISIBLE
        val what = turn.maneuver?.let { m ->
            if (m == dev.caraalink.aa.Maneuver.ROUNDABOUT && turn.exit != null) context.getString(R.string.turn_roundabout_exit, turn.exit)
            else context.getString(TURN_NAMES.getValue(m))
        }
        turnRoad.text = listOfNotNull(what, turn.road?.takeIf { it.isNotBlank() }).joinToString(" · ")
        val image = PanelNav.image
        val version = PanelNav.imageVersion * 64 + (turn.maneuver?.ordinal ?: 63)
        if (version != shownTurnImage) {
            shownTurnImage = version
            if (image != null) turnIcon.setImageBitmap(image)
            else turnIcon.setImageResource(turn.maneuver?.let(TURN_ICONS::getValue) ?: R.drawable.ic_turn_navigation)
        }
    }

    /** Arrive in / the route done while Android Auto says so; this drive's time and distance otherwise. */
    private fun showTrip(turn: dev.caraalink.aa.NextTurn?) {
        val eta = turn?.arriveInSec
        val left = turn?.remainingMeters
        if (eta != null) {
            tripLabel.text = context.getString(R.string.panel_arrive_in).uppercase()
            val minutes = (eta + 59) / 60
            tripValue.text = "%d:%02d".format(minutes / 60, minutes % 60)
            val route = PanelNav.routeMeters
            if (left != null && route != null && route > 0) {
                tripBar.visibility = View.VISIBLE
                tripBar.fraction = 1f - left.toFloat() / route
            } else {
                tripBar.visibility = View.GONE
            }
            tripDistance.text = left?.let(::km).orEmpty()
            return
        }
        val now = System.currentTimeMillis()
        tripLabel.text = context.getString(R.string.panel_drive).uppercase()
        // Hours, minutes and seconds, ticking with the panel's once-a-second refresh.
        val seconds = dev.caraalink.car.DriveStats.elapsedMs(now) / 1000
        tripValue.text = "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
        tripBar.visibility = View.GONE
        tripDistance.text = km(dev.caraalink.car.DriveStats.meters.toInt())
    }

    private fun km(meters: Int) = "%.1f km".format(meters / 1000.0)

    /** The cover when the phone sent one, a note in a teal square otherwise; the backdrop takes its colour. */
    private fun showArt() {
        val version = PanelMedia.artVersion
        if (version == shownArt) return
        shownArt = version
        val cover = PanelMedia.art
        if (cover != null) {
            art.setImageBitmap(cover)
            art.background = null
            art.setPadding(0, 0, 0, 0)
            art.imageTintList = null
        } else {
            art.setImageResource(R.drawable.ic_music_note)
            art.background = CardDrawable(dp(14).toFloat(), dp(1).toFloat(), fill = Color.argb(30, 45, 212, 191), edge = Color.argb(70, 45, 212, 191))
            art.setPadding(dp(18), dp(18), dp(18), dp(18))
            art.imageTintList = ColorStateList.valueOf(TEAL)
        }
        backdrop.setArtColor(PanelMedia.artColor)
        fadeIn(art)
    }

    /** How far the song has played, hidden when the phone does not say how long it is. */
    private fun showProgress() {
        val playing = ConnectionStateHolder.snapshot.nowPlaying
        val total = PanelMedia.extras.durationSec
        val at = PanelMedia.positionSec(playing?.playing == true)
        if (playing?.title.isNullOrBlank() || total == null || at == null) {
            setShown(progressRow, false)
            return
        }
        setShown(progressRow, true)
        progress.fraction = at.toFloat() / total
        elapsed.text = clock(at)
        length.text = clock(total)
    }

    /** A view coming or going changes the height, so the panel is fitted again. */
    private fun setShown(view: View, shown: Boolean) {
        val v = if (shown) View.VISIBLE else View.GONE
        if (view.visibility == v) return
        view.visibility = v
        fit()
    }

    /** Asks for the panel to be fitted again on the next layout pass. */
    private fun fit() {
        refit = true
        requestLayout()
    }

    /**
     * Squeezes the panel one step at a time until it fits the screen without scrolling: first the date
     * goes, then the site names, then the cover and the speed and trip cards shrink, then the sites go.
     * Done inside the layout pass, and only when the size or a card changed, so the steps never flash
     * and a settled panel is measured once.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (widthMeasureSpec != fittedWidth || heightMeasureSpec != fittedHeight) refit = true
        if (!refit) return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        refit = false
        fittedWidth = widthMeasureSpec
        fittedHeight = heightMeasureSpec
        for (step in 0..MAX_SQUEEZE) {
            squeezeTo(step)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            // With fillViewport, home is exactly the viewport when it fits and taller when it does not.
            if (home.measuredHeight <= scroll.measuredHeight) break
        }
    }

    /** 0 is roomy, [MAX_SQUEEZE] the tightest. */
    private fun squeezeTo(step: Int) {
        date.visibility = if (step >= 1) View.GONE else View.VISIBLE
        siteLabels.forEach { it.visibility = if (step >= 2) View.GONE else View.VISIBLE }
        for (i in 0 until sitesRow.childCount) sitesRow.getChildAt(i).layoutParams.height = dp(if (step >= 2) 48 else 68)
        val artPx = dp(if (step >= 3) 52 else 64)
        art.layoutParams.apply { width = artPx; height = artPx }
        (speedCard.parent as? LinearLayout)?.let { row ->
            for (i in 0 until row.childCount) row.getChildAt(i).layoutParams.height = dp(if (step >= 3) 116 else 130)
        }
        sitesRow.visibility = if (sitesOn && step < MAX_SQUEEZE) View.VISIBLE else View.GONE
    }

    private fun clock(seconds: Int) = "%d:%02d".format(seconds / 60, seconds % 60)

    private fun fadeIn(vararg views: View) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return
        views.forEach { it.alpha = 0f; it.animate().alpha(1f).setDuration(220).start() }
    }

    /** Speed, the date, the trip card, and the next prayer if the driver turned it on. */
    private fun showDrive() {
        val now = System.currentTimeMillis()
        val kmh = dev.caraalink.car.DriveStats.speedKmh(now)
        speed.text = kmh?.toString() ?: "–"
        arc.kmh = kmh ?: 0
        date.text = android.text.format.DateFormat.format("EEEE, d MMMM", now)
        showTrip(ConnectionStateHolder.snapshot.nextTurn)
        val lat = dev.caraalink.car.DriveStats.lastLat
        val lon = dev.caraalink.car.DriveStats.lastLon
        if (!dev.caraalink.settings.AppSettings.panelPrayer(context) || lat == null || lon == null) {
            prayerBox.visibility = View.INVISIBLE
            return
        }
        val next = runCatching { dev.caraalink.car.PrayerTimes.next(now, lat, lon) }.getOrNull()
        if (next == null) {
            prayerBox.visibility = View.INVISIBLE
            return
        }
        val name = context.getString(PRAYER_NAMES.getValue(next.prayer))
        val at = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(next.atMillis))
        prayerTime.text = "$name $at"
        prayerLeft.text = context.getString(R.string.panel_minutes_left, next.minutesLeft)
        prayerBox.visibility = View.VISIBLE
    }

    private fun label(size: Float, color: Int, weight: Int) = TextView(context).apply {
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
        typeface = Glass.font(context, if (weight == Typeface.BOLD) 700 else 400)
    }

    /** Previous / next: a dark round button with a hairline edge. */
    private fun roundButton(icon: Int, keyCode: Int) = ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(TEXT)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(15), dp(15), dp(15), dp(15))
        background = CardDrawable(dp(26).toFloat(), dp(1).toFloat(), fill = Color.argb(16, 255, 255, 255), edge = Color.argb(30, 255, 255, 255))
        isClickable = true
        setOnClickListener { CarKeys.press(context, keyCode) }
    }

    /** Shrinks to fit a narrow card instead of cutting the number off. */
    private fun TextView.fitOneLine(minSp: Int, maxSp: Int) {
        maxLines = 1
        ellipsize = null
        setAutoSizeTextTypeUniformWithConfiguration(minSp, maxSp, 1, TypedValue.COMPLEX_UNIT_SP)
    }

    private fun spaced(top: Int) =
        LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = top }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private companion object {
        const val MAX_SQUEEZE = 4

        val PRAYER_NAMES = mapOf(
            dev.caraalink.car.PrayerTimes.Prayer.FAJR to R.string.prayer_fajr,
            dev.caraalink.car.PrayerTimes.Prayer.DHUHR to R.string.prayer_dhuhr,
            dev.caraalink.car.PrayerTimes.Prayer.ASR to R.string.prayer_asr,
            dev.caraalink.car.PrayerTimes.Prayer.MAGHRIB to R.string.prayer_maghrib,
            dev.caraalink.car.PrayerTimes.Prayer.ISHA to R.string.prayer_isha,
        )
        val TURN_NAMES = mapOf(
            dev.caraalink.aa.Maneuver.LEFT to R.string.turn_left,
            dev.caraalink.aa.Maneuver.RIGHT to R.string.turn_right,
            dev.caraalink.aa.Maneuver.SLIGHT_LEFT to R.string.turn_slight_left,
            dev.caraalink.aa.Maneuver.SLIGHT_RIGHT to R.string.turn_slight_right,
            dev.caraalink.aa.Maneuver.KEEP_LEFT to R.string.turn_keep_left,
            dev.caraalink.aa.Maneuver.KEEP_RIGHT to R.string.turn_keep_right,
            dev.caraalink.aa.Maneuver.U_TURN to R.string.turn_u,
            dev.caraalink.aa.Maneuver.ROUNDABOUT to R.string.turn_roundabout,
            dev.caraalink.aa.Maneuver.STRAIGHT to R.string.turn_straight,
            dev.caraalink.aa.Maneuver.DESTINATION to R.string.turn_destination,
        )
        val TURN_ICONS = mapOf(
            dev.caraalink.aa.Maneuver.LEFT to R.drawable.ic_turn_left,
            dev.caraalink.aa.Maneuver.RIGHT to R.drawable.ic_turn_right,
            dev.caraalink.aa.Maneuver.SLIGHT_LEFT to R.drawable.ic_turn_slight_left,
            dev.caraalink.aa.Maneuver.SLIGHT_RIGHT to R.drawable.ic_turn_slight_right,
            dev.caraalink.aa.Maneuver.KEEP_LEFT to R.drawable.ic_turn_slight_left,
            dev.caraalink.aa.Maneuver.KEEP_RIGHT to R.drawable.ic_turn_slight_right,
            dev.caraalink.aa.Maneuver.U_TURN to R.drawable.ic_turn_u,
            dev.caraalink.aa.Maneuver.ROUNDABOUT to R.drawable.ic_turn_roundabout,
            dev.caraalink.aa.Maneuver.STRAIGHT to R.drawable.ic_turn_straight,
            dev.caraalink.aa.Maneuver.DESTINATION to R.drawable.ic_turn_destination,
        )
        // Under the backdrop, for the instant before it draws.
        val BACKGROUND = Color.parseColor("#09090B")
        val TEXT = Glass.TEXT
        val MUTED = Glass.MUTED
        val FAINT = Glass.FAINT
        val AMBER = Glass.AMBER
        val TEAL = Glass.TEAL
        val GREEN_TEXT = Glass.GREEN_TEXT
        /** Icons on a green fill: near black with a hint of green, as in the mockup. */
        val ON_GREEN = Color.parseColor("#052E16")
    }
}
