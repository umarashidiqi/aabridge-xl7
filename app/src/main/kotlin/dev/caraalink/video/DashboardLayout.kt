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
 * The dashboard layout of the car without Android Auto, after the owner's head-unit redesign, scaled for a
 * 1024x600 screen: a full-height rail on the left (clock, the driver's apps, back / layout / Android Auto);
 * the phone app in a card with its name, reload and enlarge; and a column on the right with the speed and
 * this drive, what is playing, and tabs for the phone's videos, the apps and the small panel ([side]).
 * Looks from [Glass]. Refreshes once a second while shown.
 */
@SuppressLint("ViewConstructor")
class DashboardLayout(
    context: Context,
    private val app: View,
    private val apps: List<String>,
    current: String,
    private val actions: AppsHomePresentation.Actions,
    /** The small panel: a second phone app (the shell's display slot 1), shown in the side column's third tab. */
    private val side: AppSurfaceView,
    sideApp: String?,
) : FrameLayout(context) {

    // Before init, which builds the layout from them.
    private val speedometer = Speedometer(context)
    private val date = label(13f, Glass.MUTED, 600).apply { gravity = Gravity.CENTER }
    private val railTiles = HashMap<String, View>()
    private val railMarks = HashMap<String, View>()
    private val tripLine = label(20f, Glass.TEXT, 800).apply { maxLines = 1 }
    private val prayerPill = label(12f, Glass.AMBER, 700).apply {
        maxLines = 1
        // Shrinks to fit the narrow column rather than cutting the time off.
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 8, 12, 1, TypedValue.COMPLEX_UNIT_SP)
    }
    private val appIconView = ImageView(context)
    private val appName = label(17f, Glass.TEXT, 800).apply { maxLines = 1 }
    private val appHint = label(13f, Glass.MUTED, 600).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val cover = ImageView(context)
    private val songTitle = label(15f, Glass.TEXT, 800).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val songArtist = label(12f, Glass.MUTED, 600).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val progress = GlassProgress(context, dp(4).toFloat())
    private var playButton: ImageView? = null
    private var coverVersion = -1
    private val mainArea = FrameLayout(context)
    private lateinit var rightColumn: View
    private lateinit var enlargeButton: ImageView
    private val sideBody = FrameLayout(context)
    private val videoTab = label(14f, Glass.TEXT, 700)
    private val appsTab = label(14f, Glass.TEXT, 700)
    private val sideTab = label(14f, Glass.TEXT, 700)
    private val radioTab = label(14f, Glass.TEXT, 700)
    /** Home and Work above the small panel, when the driver saved them; navigation goes to the panel. */
    private val navRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val sideColumn = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var sideApp = sideApp
    /** The small panel's app is in the middle now: the panel says so instead of a black square. */
    private val sideNote = label(13f, Glass.MUTED, 600).apply {
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(12), dp(12), dp(12))
        setBackgroundColor(Glass.solid())
    }
    private val sidePanel = FrameLayout(context)
    private var shownTab = TAB_VIDEOS
    private var player: CarVideoPlayer? = null
    private val notice = label(16f, Glass.TEXT, 600).apply {
        gravity = Gravity.CENTER
        visibility = GONE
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
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(gap, gap, gap, gap)
            addView(card(rail()), LinearLayout.LayoutParams(dp(RAIL_DP), LayoutParams.MATCH_PARENT))
            addView(appCard(), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginStart = gap })
            rightColumn = column(gap)
            addView(rightColumn, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, SIDE_WEIGHT).apply { marginStart = gap })
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        setCurrentLook(current)
        markRail(current)
        startSide()
        refresh()
    }

    // ---- Left rail: the clock, the driver's apps, back / layout / Android Auto ----

    private fun rail() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, dp(12), 0, dp(8))
        addView(TextClock(context).apply {
            format12Hour = "HH:mm"
            format24Hour = "HH:mm"
            textSize = 21f
            setTextColor(Glass.TEXT)
            typeface = Glass.font(context, 800)
            includeFontPadding = false
        })
        addView(date, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
        addView(View(context).apply { setBackgroundColor(Glass.EDGE) },
            LinearLayout.LayoutParams(dp(36), dp(1)).apply { setMargins(0, dp(8), 0, dp(4)) })
        addView(android.widget.ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                apps.forEach { pkg -> addView(railApp(pkg)) }
            })
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        fun button(glyph: Int, name: Int, accent: Boolean = false, onClick: () -> Unit) = addView(ImageView(context).apply {
            setImageResource(glyph)
            imageTintList = ColorStateList.valueOf(if (accent) Glass.ON_ACCENT else Glass.TEXT)
            contentDescription = context.getString(name)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(13), dp(11), dp(13), dp(11))
            background = if (accent) GreenDrawable(dp(14).toFloat()) else CardDrawable(dp(14).toFloat(), 0f, fill = Glass.alpha(Glass.TEXT, 14))
            isClickable = true
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(dp(56), dp(46)).apply { setMargins(0, dp(6), 0, 0) })
        button(R.drawable.ic_arrow_back, R.string.car_apps_back_key, onClick = actions.onBack)
        button(R.drawable.ic_grid, R.string.apps_layout_next, onClick = actions.onNextLayout)
        button(R.drawable.ic_car, R.string.mode_aa, accent = true, onClick = actions.onAndroidAuto)
    }

    /** One of the driver's apps: a tap opens it in the middle, held down it goes to the small panel. */
    private fun railApp(pkg: String) = FrameLayout(context).apply {
        val mark = View(context).apply {
            background = GreenDrawable(dp(2).toFloat())
            visibility = INVISIBLE
        }
        addView(mark, LayoutParams(dp(4), dp(26), Gravity.START or Gravity.CENTER_VERTICAL))
        val tile = FrameLayout(context).apply {
            isClickable = true
            contentDescription = AppDisplayClient.label(context, pkg)
            setOnClickListener { actions.onApp(pkg) }
            setOnLongClickListener { actions.onSideApp(pkg); true }
            addView(ImageView(context).apply { appIcon(pkg)?.let(::setImageDrawable) },
                LayoutParams(dp(34), dp(34), Gravity.CENTER))
        }
        addView(tile, LayoutParams(dp(54), dp(54), Gravity.CENTER))
        railTiles[pkg] = tile
        railMarks[pkg] = mark
        layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(60))
    }

    // ---- The app card: its name, reload and enlarge, then the app ----

    private fun appCard() = FrameLayout(context).apply {
        background = CardDrawable(dp(18).toFloat(), dp(1).toFloat())
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(10), 0)
                addView(appIconView, LinearLayout.LayoutParams(dp(30), dp(30)))
                addView(appName, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) })
                addView(appHint, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
                addView(headerButton(R.drawable.ic_refresh, R.string.dash_reload) { actions.onReload() })
                enlargeButton = headerButton(R.drawable.ic_fullscreen, R.string.dash_enlarge) { toggleEnlarged() }
                addView(enlargeButton)
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(HEADER_DP)))
            addView(View(context).apply { setBackgroundColor(Glass.EDGE) }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(1)))
            addView(mainArea.apply {
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) =
                        outline.setRoundRect(0, -dp(18), view.width, view.height, dp(18).toFloat())
                }
                addView(app, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                addView(notice, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                    setMargins(dp(24), dp(24), dp(24), dp(24))
                })
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun headerButton(glyph: Int, name: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(glyph)
        imageTintList = ColorStateList.valueOf(Glass.TEXT)
        contentDescription = context.getString(name)
        setPadding(dp(9), dp(9), dp(9), dp(9))
        background = CardDrawable(dp(12).toFloat(), 0f, fill = Glass.alpha(Glass.TEXT, 14))
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(8) }
    }

    /** The app across the right-hand column too, until pressed again; not kept. */
    private fun toggleEnlarged() {
        val enlarge = rightColumn.visibility == VISIBLE
        rightColumn.visibility = if (enlarge) GONE else VISIBLE
        enlargeButton.setImageResource(if (enlarge) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen)
        enlargeButton.contentDescription = context.getString(if (enlarge) R.string.dash_shrink else R.string.dash_enlarge)
    }

    /** The card's head for [pkg]: its icon and name, what kind of app, and whether it stops when the car moves. */
    private fun setCurrentLook(pkg: String) {
        appIcon(pkg)?.let(appIconView::setImageDrawable)
        appName.text = AppDisplayClient.label(context, pkg)
        val nav = AppDisplayClient.isNavigation(pkg)
        val kind = when {
            nav -> R.string.dash_kind_navigation
            isVideoApp(pkg) -> R.string.dash_kind_video
            else -> R.string.dash_kind_app
        }
        val guarded = !nav && dev.caraalink.settings.AppSettings.limitPhoneWhileDriving(context)
        appHint.text = context.getString(kind) + if (guarded) " · " + context.getString(R.string.dash_stops_moving) else ""
    }

    private fun isVideoApp(pkg: String) = runCatching {
        context.packageManager.getApplicationInfo(pkg, 0).category == android.content.pm.ApplicationInfo.CATEGORY_VIDEO
    }.getOrDefault(false)

    // ---- Right-hand column: speed and this drive, what is playing, the tabs ----

    private fun column(gap: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(card(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(12), dp(6))
            addView(speedometer, LinearLayout.LayoutParams(dp(SPEED_DP), dp(SPEED_DP)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(tripLine)
                addView(prayerPill.apply {
                    setPadding(dp(8), 0, dp(8), 0)
                    gravity = Gravity.CENTER_VERTICAL
                    background = CardDrawable(dp(14).toFloat(), dp(1).toFloat(), fill = Glass.alpha(Glass.AMBER, 22), edge = Glass.alpha(Glass.AMBER, 110))
                }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(24)).apply { topMargin = dp(6) })
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        }), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(SPEED_DP + 12)))
        addView(card(media()), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(MEDIA_DP)).apply { topMargin = gap })
        addView(card(tabs()), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = gap })
    }

    /** What is playing on the phone (or the dashboard's own video), with previous / play-pause / next. */
    private fun media() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(8))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(cover.apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = CardDrawable(dp(10).toFloat(), dp(1).toFloat())
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) =
                        outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
                }
            }, LinearLayout.LayoutParams(dp(42), dp(42)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(10f, Glass.MUTED, 700).apply {
                    setText(R.string.dash_now_playing)
                    letterSpacing = 0.12f
                })
                addView(songTitle, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
                addView(songArtist, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(progress, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
            fun key(glyph: Int, big: Boolean, onClick: () -> Unit) = ImageView(context).apply {
                setImageResource(glyph)
                imageTintList = ColorStateList.valueOf(if (big) Glass.ON_ACCENT else Glass.TEXT)
                val pad = dp(if (big) 10 else 9)
                setPadding(pad, pad, pad, pad)
                background = if (big) GreenDrawable(dp(22).toFloat()) else CardDrawable(dp(18).toFloat(), 0f, fill = Glass.alpha(Glass.TEXT, 14))
                isClickable = true
                setOnClickListener { onClick() }
            }.also { addView(it, LinearLayout.LayoutParams(dp(if (big) 42 else 34), dp(if (big) 42 else 34)).apply { marginStart = dp(6) }) }
            key(R.drawable.ic_skip_previous, false) { dev.caraalink.car.PhoneMedia.previous(context) }
            playButton = key(R.drawable.ic_play, true) { player?.toggle() ?: dev.caraalink.car.PhoneMedia.playPause(context) }
            key(R.drawable.ic_skip_next, false) { dev.caraalink.car.PhoneMedia.next(context) }
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** Video | Apps | the small panel's app, as a segmented control over its body. */
    private fun tabs() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = CardDrawable(dp(14).toFloat(), 0f, fill = Glass.alpha(android.graphics.Color.BLACK, 70))
            fun tab(view: TextView, which: Int) = addView(view.apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(2), dp(7), dp(2), dp(7))
                isClickable = true
                setOnClickListener { showSide(which) }
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            videoTab.setText(R.string.dash_videos)
            appsTab.setText(R.string.car_apps_tile)
            radioTab.setText(R.string.radio_label)
            for (t in listOf(videoTab, appsTab, radioTab, sideTab)) t.textSize = 13f
            tab(videoTab, TAB_VIDEOS)
            tab(appsTab, TAB_APPS)
            tab(radioTab, TAB_RADIO)
            tab(sideTab, TAB_SIDE)
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { setMargins(dp(6), dp(6), dp(6), dp(2)) })
        addView(sideBody, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** The tab to start on: the small panel's app (navigation) when there is one, else videos or the apps. */
    private fun startSide() {
        sidePanel.apply {
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, dp(12).toFloat())
            }
            addView(side, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(sideNote, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        sideColumn.addView(navRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        sideColumn.addView(sidePanel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        updateSide()
        when {
            sideApp != null -> {
                showSide(TAB_SIDE)
                sideApp?.let { pkg -> post { if (pkg != current) actions.onSideApp(pkg) } }
            }
            dev.caraalink.car.VideoLibrary.granted(context) -> showSide(TAB_VIDEOS)
            else -> showSide(TAB_APPS)
        }
    }

    /** The side column's videos, the driver's apps or the small panel's app, with its tab lit. */
    private fun showSide(which: Int) {
        if (which == TAB_SIDE && sideApp == null) return
        shownTab = which
        sideBody.removeAllViews()
        val body = when (which) {
            TAB_VIDEOS -> videoList()
            TAB_APPS -> appList()
            TAB_RADIO -> RadioTab(context)
            else -> sideColumn
        }
        sideBody.addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            if (which == TAB_SIDE) setMargins(dp(6), dp(4), dp(6), dp(6))
        })
        for ((view, tab) in listOf(videoTab to TAB_VIDEOS, appsTab to TAB_APPS, radioTab to TAB_RADIO, sideTab to TAB_SIDE)) {
            val on = tab == which
            view.setTextColor(if (on) Glass.TEXT else Glass.MUTED)
            view.background = if (on) CardDrawable(dp(11).toFloat(), 0f, fill = Glass.alpha(Glass.GREEN, 70)) else null
        }
    }

    /** The third tab's name and the panel's note, for [sideApp] beside [current]. */
    private fun updateSide() {
        val pkg = sideApp
        sideTab.visibility = if (pkg == null) GONE else VISIBLE
        if (pkg == null) return
        val name = AppDisplayClient.label(context, pkg)
        sideTab.text = name
        sideNote.text = context.getString(R.string.dash_side_in_main, name)
        sideNote.visibility = if (pkg == current) VISIBLE else GONE
        showNavButtons(pkg)
    }

    /** Home and Work, when saved and the small panel holds a navigation app. */
    private fun showNavButtons(pkg: String) {
        navRow.removeAllViews()
        if (!AppDisplayClient.isNavigation(pkg)) return
        val places = listOf(
            R.drawable.ic_home to (R.string.dash_nav_home to dev.caraalink.settings.AppSettings.navHome(context)),
            R.drawable.ic_work to (R.string.dash_nav_work to dev.caraalink.settings.AppSettings.navWork(context)),
        ).filter { (_, p) -> p.second.isNotBlank() }
        places.forEachIndexed { i, (glyph, p) ->
            val (name, address) = p
            navRow.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(6), dp(8), dp(6))
                background = CardDrawable(dp(12).toFloat(), dp(1).toFloat())
                isClickable = true
                contentDescription = address
                setOnClickListener { actions.onNavigate(address) }
                addView(ImageView(context).apply {
                    setImageResource(glyph)
                    imageTintList = ColorStateList.valueOf(Glass.GREEN_TEXT)
                }, LinearLayout.LayoutParams(dp(16), dp(16)))
                addView(label(13f, Glass.TEXT, 700).apply { setText(name) },
                    LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(if (i == 0) 0 else dp(6), 0, 0, dp(6))
            })
        }
    }

    /** The driver held an app (or the car put a map there): [pkg] now in the small panel, shown. */
    fun setSideApp(pkg: String) {
        sideApp = pkg
        updateSide()
        showSide(TAB_SIDE)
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
                    setOnLongClickListener { actions.onSideApp(pkg); true }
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

    /** The app now in the middle: its head, and its mark on the rail. */
    fun setCurrent(pkg: String) {
        // An app picked on the rail replaces the video.
        closePlayer()
        val was = current
        current = pkg
        setCurrentLook(pkg)
        markRail(pkg)
        updateSide()
        // The small panel's app went to the middle and the middle has moved on: back to the panel with it.
        val small = sideApp
        if (small != null && was == small && pkg != small) actions.onSideApp(small)
    }

    private fun markRail(pkg: String) {
        railTiles.forEach { (p, tile) -> tile.background = if (p == pkg) railSelected() else null }
        railMarks.forEach { (p, mark) -> mark.visibility = if (p == pkg) VISIBLE else INVISIBLE }
    }

    private fun railSelected() =
        CardDrawable(dp(16).toFloat(), dp(2).toFloat(), fill = Glass.alpha(Glass.TEXT, 16), edge = Glass.alpha(Glass.GREEN_TEXT, 170))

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
                songTitle.text = video.videoTitle
                songArtist.setText(R.string.dash_videos)
                playButton?.setImageResource(if (video.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
                progress.fraction = 0f
            }
        }
        if (player == null) showPhoneMedia()
        speedometer.setSpeed(dev.caraalink.car.DriveStats.speedKmh(now))
        date.text = java.text.SimpleDateFormat("EEE d", carLocale()).format(java.util.Date(now))
        val minutes = dev.caraalink.car.DriveStats.elapsedMs(now) / 60_000
        val km = dev.caraalink.car.DriveStats.meters / 1000.0
        tripLine.text = android.text.SpannableStringBuilder().apply {
            append(PanelFormat.duration(minutes))
            unit(" " + context.getString(R.string.panel_unit_min))
            append("  ·  ")
            append(String.format(carLocale(), "%.1f", km))
            unit(" km")
        }
        showPrayer(now)
    }

    private fun android.text.SpannableStringBuilder.unit(text: String) {
        val start = length
        append(text)
        setSpan(android.text.style.RelativeSizeSpan(0.6f), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(android.text.style.ForegroundColorSpan(Glass.MUTED), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun showPhoneMedia() {
        val playing = dev.caraalink.connection.ConnectionStateHolder.snapshot.nowPlaying
        if (playing?.title.isNullOrBlank()) {
            songTitle.text = context.getString(
                if (dev.caraalink.car.PhoneMedia.granted(context)) R.string.dash_nothing_playing else R.string.dash_media_needs_access,
            )
            songArtist.text = ""
        } else {
            songTitle.text = playing?.title
            songArtist.text = playing?.artist.orEmpty()
        }
        playButton?.setImageResource(if (playing?.playing == true) R.drawable.ic_pause else R.drawable.ic_play)
        val total = PanelMedia.extras.durationSec
        val at = PanelMedia.positionSec(playing?.playing == true)
        progress.fraction = if (total != null && at != null && total > 0) at.toFloat() / total else 0f
        val version = if (playing?.title.isNullOrBlank()) -2 else PanelMedia.artVersion
        if (version != coverVersion) {
            coverVersion = version
            val art = PanelMedia.art?.takeIf { version >= 0 }
            if (art != null) {
                cover.setImageBitmap(art)
                cover.imageTintList = null
                cover.setPadding(0, 0, 0, 0)
            } else {
                cover.setImageResource(R.drawable.ic_music_note)
                cover.imageTintList = ColorStateList.valueOf(Glass.GREEN_TEXT)
                cover.setPadding(dp(10), dp(10), dp(10), dp(10))
            }
        }
    }

    /** "Asar 15:02 · 1j 27m" under this drive, when the driver turned prayer times on (as the side panel shows it). */
    private fun showPrayer(now: Long) {
        val lat = dev.caraalink.car.DriveStats.lastLat
        val lon = dev.caraalink.car.DriveStats.lastLon
        val next = if (!dev.caraalink.settings.AppSettings.panelPrayer(context) || lat == null || lon == null) null
        else runCatching { dev.caraalink.car.PrayerTimes.next(now, lat, lon) }.getOrNull()
        if (next == null) {
            prayerPill.visibility = GONE
            return
        }
        val name = context.getString(SidePanel.PRAYER_NAMES.getValue(next.prayer))
        val at = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(next.atMillis))
        prayerPill.text = "☾  $name $at · " + PanelFormat.left(next.minutesLeft, context.getString(R.string.panel_unit_hour))
        prayerPill.visibility = VISIBLE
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
        background = CardDrawable(dp(18).toFloat(), dp(1).toFloat())
        addView(child, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun label(sp: Float, color: Int, weight: Int) = TextView(context).apply {
        textSize = sp
        setTextColor(color)
        typeface = Glass.font(context, weight)
        includeFontPadding = false
    }

    /** The app's language (LocaleWrap), not the phone's: dates and decimals as the words around them. */
    private fun carLocale(): java.util.Locale = context.resources.configuration.locales[0]

    private fun appIcon(pkg: String) = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    companion object {
        const val RAIL_DP = 76
        const val HEADER_DP = 54
        const val SPEED_DP = 84
        const val MEDIA_DP = 112
        /** The right-hand column's share against the app card's 1f: about 30% of the width. */
        const val SIDE_WEIGHT = 0.46f
        /** ParkedRule.STOP_LIMIT_MPS (2.8 m/s) in km/h: above this the guard stops a video. */
        const val MOVING_KMH = 10
        private const val TAB_VIDEOS = 0
        private const val TAB_APPS = 1
        private const val TAB_SIDE = 2
        private const val TAB_RADIO = 3
    }
}
