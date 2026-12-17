package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.appdisplay.AppDisplayClient

/**
 * The dashboard layout of the car without Android Auto, after the owner's head-unit mockup, scaled for
 * a 1024x600 screen: a rail of controls on the left; a top row with the clock, date and weather, the
 * speed dial and what is playing; the phone app in the middle with a column beside it ([side]); and a
 * dock of the driver's apps along the bottom. Looks from [Glass]. Refreshes once a second while shown.
 */
@SuppressLint("ViewConstructor")
class DashboardLayout(
    context: Context,
    private val app: View,
    private val apps: List<String>,
    current: String,
    private val actions: AppsHomePresentation.Actions,
) : FrameLayout(context) {

    private val speedometer = Speedometer(context)
    private val date = label(15f, Glass.MUTED, 600)
    private val weather = label(15f, Glass.SOFT, 600)
    private val weatherIcon = ImageView(context)
    private val dockTiles = HashMap<String, View>()
    private var playButton: ImageView? = null
    // Before init, which builds the layout from them.
    private val mainArea = FrameLayout(context)
    private val sideBody = FrameLayout(context)
    private val videoTab = label(14f, Glass.TEXT, 700)
    private val appsTab = label(14f, Glass.TEXT, 700)
    private var player: CarVideoPlayer? = null
    private val notice = label(16f, Glass.TEXT, 600).apply {
        gravity = Gravity.CENTER
        visibility = GONE
    }
    /** The song or video, once known (car/PhoneMedia.kt); a plain line until then. Before init: the player uses it. */
    val nowPlaying = label(15f, Glass.TEXT, 700).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setText(R.string.dash_nothing_playing)
    }
    private var current = current

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            postDelayed(this, 1_000)
        }
    }

    init {
        setBackgroundColor(SidePanel.BACKGROUND)
        addView(GlassBackdrop(context), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val gap = dp(8)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(gap, gap, gap, gap)
            addView(topRow(gap), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(TOP_DP)))
            addView(middle(gap), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = gap })
            addView(dock(gap), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(DOCK_DP)).apply { topMargin = gap })
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(rail(), LinearLayout.LayoutParams(dp(RAIL_DP), LayoutParams.MATCH_PARENT))
            addView(content, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        refresh()
    }

    // ---- Left rail ----

    private fun rail() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(AppRail.RAIL_BACKGROUND)
        setPadding(0, dp(8), 0, dp(8))
        fun button(glyph: Int, name: Int, onClick: () -> Unit) = addView(ImageView(context).apply {
            setImageResource(glyph)
            imageTintList = ColorStateList.valueOf(Glass.TEXT)
            contentDescription = context.getString(name)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = CardDrawable(dp(14).toFloat(), dp(1).toFloat())
            isClickable = true
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { setMargins(0, dp(4), 0, dp(4)) })
        button(R.drawable.ic_home, R.string.apps_home, actions.onHome)
        button(R.drawable.ic_arrow_back, R.string.car_apps_back_key, actions.onBack)
        button(R.drawable.ic_site_video, R.string.dash_videos) { showSide(videos = true) }
        button(R.drawable.ic_layout, R.string.apps_layout_next, actions.onNextLayout)
        button(R.drawable.ic_car, R.string.mode_aa, actions.onAndroidAuto)
    }

    // ---- Top row: clock and weather, speed, what is playing ----

    private fun topRow(gap: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(card(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
            addView(TextClock(context).apply {
                format12Hour = "HH:mm"
                format24Hour = "HH:mm"
                textSize = 44f
                setTextColor(Glass.TEXT)
                typeface = Glass.font(context, 700)
                includeFontPadding = false
            })
            addView(View(context).apply { setBackgroundColor(Glass.EDGE) },
                LinearLayout.LayoutParams(dp(1), LayoutParams.MATCH_PARENT).apply { setMargins(dp(16), dp(16), dp(16), dp(16)) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(date)
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(weatherIcon, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(6) })
                    addView(weather)
                }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(card(speedometer.apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }),
            LinearLayout.LayoutParams(dp(TOP_DP + 16), LayoutParams.MATCH_PARENT).apply { marginStart = gap })
        addView(card(player()), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, SIDE_WEIGHT).apply { marginStart = gap })
    }

    /** What is playing on the phone, with previous / play-pause / next sent as media keys. */
    private fun player() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(8))
        addView(label(12f, Glass.MUTED, 600).apply { setText(R.string.dash_now_playing) })
        addView(nowPlaying)
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            fun key(glyph: Int, onClick: () -> Unit) = ImageView(context).apply {
                setImageResource(glyph)
                imageTintList = ColorStateList.valueOf(Glass.TEXT)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                isClickable = true
                setOnClickListener { onClick() }
            }.also { addView(it, LinearLayout.LayoutParams(dp(40), dp(40)).apply { setMargins(dp(4), 0, dp(4), 0) }) }
            key(R.drawable.ic_skip_previous) { dev.caraalink.car.PhoneMedia.previous(context) }
            playButton = key(R.drawable.ic_play) { player?.toggle() ?: dev.caraalink.car.PhoneMedia.playPause(context) }
            key(R.drawable.ic_skip_next) { dev.caraalink.car.PhoneMedia.next(context) }
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
    }

    // ---- Middle: the phone app and the side column ----

    private fun middle(gap: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(mainArea.apply {
            background = CardDrawable(dp(16).toFloat(), dp(1).toFloat())
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, dp(16).toFloat())
            }
            addView(app, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(notice, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                setMargins(dp(24), dp(24), dp(24), dp(24))
            })
        }, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(card(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(8), dp(8), dp(8), 0)
                fun tab(view: TextView, text: Int, videos: Boolean) = addView(view.apply {
                    setText(text)
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    isClickable = true
                    setOnClickListener { showSide(videos) }
                }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                tab(videoTab, R.string.dash_videos, true)
                tab(appsTab, R.string.car_apps_tile, false)
            })
            addView(sideBody, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, SIDE_WEIGHT).apply { marginStart = gap })
        // Videos when the phone lets us read them, else the driver's apps.
        showSide(videos = dev.caraalink.car.VideoLibrary.granted(context))
    }

    /** The side column's videos or the driver's apps, with its tab lit. */
    private fun showSide(videos: Boolean) {
        sideBody.removeAllViews()
        sideBody.addView(if (videos) videoList() else appList(), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        videoTab.setTextColor(if (videos) Glass.GREEN_TEXT else Glass.MUTED)
        appsTab.setTextColor(if (videos) Glass.MUTED else Glass.GREEN_TEXT)
    }

    /** The phone's videos, newest first, with thumbnails loaded off the main thread. */
    private fun videoList(): View {
        if (!dev.caraalink.car.VideoLibrary.granted(context)) {
            return label(14f, Glass.MUTED, 600).apply {
                setText(R.string.dash_videos_need_access)
                setPadding(dp(14), dp(10), dp(14), dp(10))
            }
        }
        val rows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(6))
        }
        val scroll = android.widget.ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(rows)
        }
        val thumbPx = dp(36)
        Thread({
            val videos = dev.caraalink.car.VideoLibrary.list(context)
            post {
                if (videos.isEmpty()) {
                    rows.addView(label(14f, Glass.MUTED, 600).apply {
                        setText(R.string.dash_videos_none)
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                    })
                }
                videos.forEach { video ->
                    val thumb = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                    rows.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(6), dp(6), dp(6), dp(6))
                        isClickable = true
                        setOnClickListener { playVideo(video) }
                        addView(thumb, LinearLayout.LayoutParams(thumbPx * 16 / 9, thumbPx))
                        addView(LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(label(14f, Glass.TEXT, 600).apply {
                                text = video.title
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                            })
                            addView(label(12f, Glass.MUTED, 600).apply {
                                text = listOfNotNull(
                                    dev.caraalink.car.VideoLibrary.formatDuration(video.durationMs),
                                    dev.caraalink.car.VideoLibrary.quality(video.height),
                                ).joinToString("  ·  ")
                                setPadding(0, dp(3), 0, 0)
                            })
                        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
                    })
                    Thread({
                        val bmp = dev.caraalink.car.VideoLibrary.thumbnail(context, video, thumbPx)
                        if (bmp != null) post { thumb.setImageBitmap(bmp) }
                    }, "video-thumb").apply { isDaemon = true }.start()
                }
            }
        }, "video-list").apply { isDaemon = true }.start()
        return scroll
    }

    // ---- The video player in the middle ----

    /** Plays [video] over the app, unless the car is moving with the driving guard on. */
    private fun playVideo(video: dev.caraalink.car.VideoLibrary.Video) {
        if (moving()) {
            showNotice(R.string.car_apps_moving_refused)
            return
        }
        val p = player ?: CarVideoPlayer(context) { closePlayer() }.also {
            player = it
            // The app's surface goes away while the video plays; the app runs on unseen.
            app.visibility = GONE
            mainArea.addView(it, 1, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        p.play(video)
    }

    private fun closePlayer() {
        val p = player ?: return
        player = null
        p.release()
        mainArea.removeView(p)
        app.visibility = VISIBLE
    }

    /** The driving guard (Settings → Advanced) is on and the car is going faster than walking pace. */
    private fun moving(): Boolean {
        if (!dev.caraalink.settings.AppSettings.limitPhoneWhileDriving(context)) return false
        val kmh = dev.caraalink.car.DriveStats.speedKmh(System.currentTimeMillis()) ?: return false
        return kmh >= MOVING_KMH
    }

    private fun showNotice(text: Int) {
        notice.setText(text)
        notice.setPadding(dp(20), dp(14), dp(20), dp(14))
        notice.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(android.graphics.Color.argb(230, 20, 17, 31))
            cornerRadius = dp(20).toFloat()
        }
        notice.visibility = VISIBLE
        notice.bringToFront()
        removeCallbacks(hideNotice)
        postDelayed(hideNotice, 4_000)
    }

    private val hideNotice = Runnable { notice.visibility = GONE }

    /** The driver's apps as big rows. */
    private fun appList() = android.widget.ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            addView(label(12f, Glass.MUTED, 600).apply {
                setText(R.string.car_apps_tile)
                setPadding(dp(6), 0, 0, dp(6))
            })
            apps.forEach { pkg ->
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    isClickable = true
                    setOnClickListener { actions.onApp(pkg) }
                    addView(ImageView(context).apply { appIcon(pkg)?.let(::setImageDrawable) }, LinearLayout.LayoutParams(dp(32), dp(32)))
                    addView(label(15f, Glass.TEXT, 600).apply {
                        text = AppDisplayClient.label(context, pkg)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
                })
            }
        })
    }

    // ---- Bottom dock ----

    private fun dock(gap: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        // The rest are in the side column.
        apps.take(DOCK_APPS).forEachIndexed { i, pkg ->
            addView(dockTile(appIcon(pkg), R.drawable.ic_apps, AppDisplayClient.label(context, pkg), pkg == current) { actions.onApp(pkg) }
                .also { dockTiles[pkg] = it },
                LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) marginStart = gap })
        }
    }

    private fun dockTile(icon: android.graphics.drawable.Drawable?, glyph: Int, name: String, selected: Boolean, onClick: () -> Unit) =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = tileBackground(selected)
            isClickable = true
            contentDescription = name
            setOnClickListener { onClick() }
            addView(ImageView(context).apply {
                if (icon != null) setImageDrawable(icon) else {
                    setImageResource(glyph)
                    imageTintList = ColorStateList.valueOf(Glass.TEXT)
                }
            }, LinearLayout.LayoutParams(dp(28), dp(28)))
            addView(label(14f, Glass.TEXT, 600).apply {
                text = name
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        }

    private fun tileBackground(selected: Boolean) =
        CardDrawable(dp(14).toFloat(), dp(if (selected) 2 else 1).toFloat(), edge = if (selected) Glass.GREEN else Glass.EDGE)

    /** The app now in the middle, outlined on the dock. */
    fun setCurrent(pkg: String) {
        // An app picked on the dock or rail replaces the video.
        closePlayer()
        current = pkg
        dockTiles.forEach { (p, tile) -> tile.background = tileBackground(p == pkg) }
    }

    // ---- Refresh ----

    private fun refresh() {
        val now = System.currentTimeMillis()
        // The video in the middle first; else whatever plays on the phone.
        val video = player
        if (video != null) {
            if (moving()) {
                closePlayer()
                showNotice(R.string.car_apps_moving)
            } else {
                nowPlaying.text = video.videoTitle
                playButton?.setImageResource(if (video.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
            }
        }
        if (player == null) {
            val playing = dev.caraalink.connection.ConnectionStateHolder.snapshot.nowPlaying
            nowPlaying.text = playing?.line() ?: context.getString(
                if (dev.caraalink.car.PhoneMedia.granted(context)) R.string.dash_nothing_playing else R.string.dash_media_needs_access,
            )
            playButton?.setImageResource(if (playing?.playing == true) R.drawable.ic_pause else R.drawable.ic_play)
        }
        speedometer.setSpeed(dev.caraalink.car.DriveStats.speedKmh(now))
        date.text = android.text.format.DateFormat.format("EEEE, d MMMM", now)
        val w = dev.caraalink.car.PanelInfo.freshWeather(now)
        if (w == null) {
            weather.visibility = GONE
            weatherIcon.visibility = GONE
        } else {
            weather.visibility = VISIBLE
            weatherIcon.visibility = VISIBLE
            weather.text = "${Math.round(w.tempC)}° ${context.getString(SidePanel.SKY_NAMES.getValue(w.sky))}"
            weatherIcon.setImageResource(SidePanel.SKY_ICONS.getValue(w.sky))
            weatherIcon.imageTintList = ColorStateList.valueOf(Glass.AMBER)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(tick)
        post(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    // ---- Parts ----

    private fun card(child: View) = FrameLayout(context).apply {
        background = CardDrawable(dp(16).toFloat(), dp(1).toFloat())
        addView(child, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun label(sp: Float, color: Int, weight: Int) = TextView(context).apply {
        textSize = sp
        setTextColor(color)
        typeface = Glass.font(context, weight)
        includeFontPadding = false
    }

    private fun appIcon(pkg: String) = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    companion object {
        const val RAIL_DP = 64
        const val TOP_DP = 96
        const val DOCK_DP = 60
        /** The right-hand column's share against the middle's 1f: about 30% of the width. */
        const val SIDE_WEIGHT = 0.42f
        const val DOCK_APPS = 6
        /** ParkedRule.STOP_LIMIT_MPS (2.8 m/s) in km/h: above this the guard stops a video. */
        const val MOVING_KMH = 10
    }
}
