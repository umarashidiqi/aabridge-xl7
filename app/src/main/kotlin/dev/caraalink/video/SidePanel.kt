package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Handler
import android.os.HandlerThread
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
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
import kotlin.math.roundToInt

/**
 * The panel beside Android Auto in split mode, laid out by panel-v2-spec.md: the clock with the weather
 * and the next prayer, a band for a BMKG warning, odd-even or upkeep due, one card with speed, this
 * drive's time and distance, the next turn with the time of arrival, what is playing, and a dock of
 * sites that open in a [WebPanel] in its place (or the driver's phone apps, with Apps on the car on and its service running),
 * with Nearby last. Every size has a base at a 330 dp wide
 * panel and follows [PanelScale] as the divider moves; at 600 dp and wider it splits into two columns.
 * Plain views refreshed once a second from [DriveStats], [PanelMedia], [PanelNav] and
 * [ConnectionStateHolder]; the look lives in [Glass]. The last open site comes back when the panel is
 * rebuilt (Android Auto restarting rebuilds it).
 */
@SuppressLint("ViewConstructor")
class SidePanel(
    context: Context,
    /** Passed through from [WebPanel]: YouTube's cinema mode wants the whole car screen, or gives it back. */
    private val onCinema: (Boolean) -> Unit = {},
    /** Passed through from [WebPanel]: a video going full screen over the whole car screen. */
    private val onFullscreen: (view: View?, exit: () -> Unit) -> Unit,
) : FrameLayout(context) {

    // ---- Sizes that follow the panel's width ----

    private class ScaledText(val view: TextView, var baseSp: Float, val minSp: Int?)
    private class ScaledDim(val baseDp: () -> Float, val apply: (Int) -> Unit)
    private val scaledTexts = ArrayList<ScaledText>()
    private val scaledDims = ArrayList<ScaledDim>()
    private var scale = 1f
    private var twoCol = false
    /**
     * The music card's larger cover, title and buttons, easier to hit from the driver's seat; used
     * whenever they fit, with the spec's smaller sizes when the screen is short (a turn card showing).
     */
    private var mediaBig = true
    private fun mb(big: Float, small: Float) = if (mediaBig) big else small

    private val backdrop = GlassBackdrop(context)
    private val scroll = ScrollView(context)
    private val home = LinearLayout(context)
    private val colLeft = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val colRight = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var webPanel: WebPanel? = null
    /** The Nearby card while open, in place of [home]. */
    private var nearby: View? = null
    /** Bumped on every Nearby search or back, so a late answer does not land on another screen. */
    private var nearbyRequest = 0
    private var nearbyHandler: Handler? = null
    private val nearbyCache = HashMap<dev.caraalink.car.NearbyPlaces.Category, Pair<Long, List<dev.caraalink.car.NearbyPlaces.Place>>>()

    // ---- Header ----

    private val clock = TextClock(context).apply {
        format12Hour = "h:mm"
        format24Hour = "HH:mm"
        setTextColor(TEXT)
        typeface = Glass.font(context, W600)
        includeFontPadding = false
        letterSpacing = -0.03f
        fontFeatureSettings = "tnum"
        maxLines = 1
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
    }.also { scaledTexts += ScaledText(it, 36f, 26) }
    private val date = label(11f, MUTED, W600).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL; maxLines = 1 }
    private val skyIcon = ImageView(context).apply { imageTintList = ColorStateList.valueOf(Color.parseColor("#E6E2F2")) }
    private val temp = label(24f, TEXT, W700, minSp = 18, numeric = true).apply { gravity = Gravity.END; maxLines = 1 }
    private val sky = label(11f, SOFT, W600).apply { gravity = Gravity.END; maxLines = 1 }
    private val weatherBox = LinearLayout(context)
    private val prayerName = label(11f, AMBER, W700, numeric = true).apply { maxLines = 1 }
    private val prayerLeft = label(10f, PRAYER_LEFT, W600, numeric = true).apply { maxLines = 1 }
    private val prayerPill = LinearLayout(context)
    private val headerTop = LinearLayout(context)
    private val headerBottom = LinearLayout(context)

    private val infoText = label(11f, TEXT, W700).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL; maxLines = 1 }
    private val infoBand = LinearLayout(context)
    /** Upkeep due, read once a minute rather than every tick. */
    private var serviceItem: dev.caraalink.car.PanelInfo.Item? = null
    private var serviceReadAt = 0L
    private var shownInfo: dev.caraalink.car.PanelInfo.Kind? = null

    // ---- Speed, duration and distance ----

    private val arc = SpeedArc(context, dp(5f).toFloat(), ring = true)
    private val speed = label(20f, TEXT, W800, minSp = 14, numeric = true).apply { maxLines = 1 }
    private val ringBox = FrameLayout(context)
    private val durationValue = label(20f, TEXT, W800, numeric = true).apply { gravity = Gravity.START; maxLines = 1 }
    private val distanceValue = label(20f, TEXT, W800, numeric = true).apply { gravity = Gravity.START; maxLines = 1 }
    private val statsCard = LinearLayout(context)

    // ---- The next turn ----

    private val turnIcon = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        imageTintList = ColorStateList.valueOf(ON_GREEN)
    }
    private val turnDistance = label(15f, TEXT, W800, numeric = true).apply { gravity = Gravity.START; maxLines = 1 }
    private val turnRoad = label(11f, ROAD, W600).apply { gravity = Gravity.START; maxLines = 1 }
    private val arrival = label(12f, TEXT, W800, numeric = true).apply { gravity = Gravity.END; maxLines = 1 }
    private val arrivalLine = label(10f, MUTED, W600, numeric = true).apply { gravity = Gravity.END; maxLines = 1 }
    private val arrivalBox = LinearLayout(context)
    private val turnCard = LinearLayout(context)
    private var shownTurnImage = -1

    // ---- What is playing ----

    private val art = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, dp(11f * scale).toFloat())
        }
    }
    private val song = label(13f, TEXT, W800).apply { gravity = Gravity.START; maxLines = 1 }
    private val artist = label(11f, MUTED, W600).apply { gravity = Gravity.START; maxLines = 1 }
    private val progress = GlassProgress(context, dp(3f).toFloat())
    private val elapsed = label(10f, MUTED, W700, numeric = true).apply { gravity = Gravity.START; maxLines = 1 }
    private val length = label(10f, MUTED, W700, numeric = true).apply { gravity = Gravity.END; maxLines = 1 }
    private val progressBox = LinearLayout(context)
    private val playPause = ImageView(context)
    private val mediaCard = LinearLayout(context)
    private var shownArt = -1
    private var shownSong: String? = null

    // ---- The dock ----

    private val dock = LinearLayout(context)
    private val dockLabels = ArrayList<TextView>()
    private val siteTiles = ArrayList<View>()
    private var sitesOn = dev.caraalink.settings.AppSettings.panelSites(context)
    /** Whether the dock holds the driver's phone apps; otherwise the sites, as before Apps on the car. */
    private var dockApps = dockShowsApps()
    private var squeeze = 0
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
            // The shell service can start (or die) mid-drive: swap the dock without a reconnect.
            if (dockShowsApps() != dockApps) rebuildDock()
            postDelayed(this, 1_000)
        }
    }

    init {
        setBackgroundColor(BACKGROUND)
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // [fit] scales and squeezes the panel to the screen; scrolling is only the last resort.
        addView(scroll.apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(home, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        dim(14f) { home.setPadding(it, dp(12f * scale), it, dp(12f * scale)) }

        buildHeader()
        buildInfoBand()
        buildStats()
        buildTurn()
        buildMedia()
        buildDock()
        arrange()
        applyScale()
        squeezeTo(0)
        show(ConnectionStateHolder.snapshot)
        dev.caraalink.settings.AppSettings.lastWebUrl(context)?.let { openWeb(it) }
    }

    // ---- Building ----

    /** Clock and weather on top; the date and the prayer capsule under them. */
    private fun buildHeader() {
        headerTop.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Auto-size needs bounded room to grow into: the clock takes the width the weather leaves.
            addView(clock, LinearLayout.LayoutParams(0, 0, 1f).also { lp -> dim(44f) { lp.height = it } })
            addView(weatherBox.apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(skyIcon, LinearLayout.LayoutParams(0, 0).also { lp -> dim(28f) { lp.width = it; lp.height = it; lp.marginEnd = dp(8f * scale) } })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.END
                    addView(temp, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                    addView(sky, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2f) })
                })
                visibility = View.GONE
            }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) })
        }
        headerBottom.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(date, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(prayerPill.apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = CardDrawable(dp(12f).toFloat(), dp(1f).toFloat(), fill = Glass.alpha(AMBER, 31), edge = Glass.alpha(AMBER, 102))
                dim(10f) { setPadding(it, 0, it, 0) }
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_moon)
                    imageTintList = ColorStateList.valueOf(AMBER)
                }, LinearLayout.LayoutParams(0, 0).also { lp -> dim(12f) { lp.width = it; lp.height = it; lp.marginEnd = dp(6f * scale) } })
                addView(prayerName)
                addView(prayerLeft, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(4f) })
                visibility = View.GONE
            }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, 0).also { lp -> dim(24f) { lp.height = it } })
        }
    }

    /** One slim line for what needs saying: a BMKG warning, odd-even or upkeep due. */
    private fun buildInfoBand() {
        infoBand.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            dim(10f) { setPadding(it, dp(6f * scale), it, dp(6f * scale)) }
            addView(infoText, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            visibility = View.GONE
        }
    }

    /** Speed in a ring, then DURASI and JARAK, split by a hairline. */
    private fun buildStats() {
        ringBox.apply {
            addView(arc, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(speed, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                // Inside the ring's stroke, and shrinking rather than touching it on a narrow panel.
                addView(label(10f, GREEN_TEXT, W700, minSp = 7).apply {
                    text = context.getString(R.string.panel_speed_unit).uppercase()
                    letterSpacing = 0.08f
                    maxLines = 1
                }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0).also { lp -> dim(12f) { lp.height = it; lp.topMargin = dp(1f) } })
            }.also { col -> dim(9f) { col.setPadding(it, 0, it, 0) } }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        statsCard.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = CardDrawable(dp(15f).toFloat(), dp(1f).toFloat())
            dim(12f) { setPadding(it, 0, it, 0) }
            addView(ringBox, LinearLayout.LayoutParams(0, 0).also { lp -> dim(56f) { lp.width = it; lp.height = it } })
            addView(statColumn(R.string.panel_duration, durationValue), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).also { lp -> dim(14f) { lp.marginStart = it } })
            addView(View(context).apply { setBackgroundColor(Color.argb(26, 255, 255, 255)) },
                LinearLayout.LayoutParams(dp(1f), 0).also { lp -> dim(36f) { lp.height = it } })
            addView(statColumn(R.string.panel_distance, distanceValue), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).also { lp -> dim(14f) { lp.marginStart = it } })
        }
    }

    private fun statColumn(title: Int, value: TextView) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(label(10f, FAINT, W700).apply {
            text = context.getString(title).uppercase()
            letterSpacing = 0.12f
            gravity = Gravity.START
            maxLines = 1
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(value, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3f) })
    }

    /** The arrow in an accent tile, the distance and the road, and when we arrive on the right. */
    private fun buildTurn() {
        turnCard.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = CardDrawable(dp(15f).toFloat(), dp(1f).toFloat(), fill = Glass.alpha(Glass.GREEN, 26), edge = Glass.alpha(Glass.GREEN, 80))
            dim(8f) { setPadding(it, it, dp(12f * scale), it) }
            addView(turnIcon, LinearLayout.LayoutParams(0, 0).also { lp -> dim(34f) { lp.width = it; lp.height = it } })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(turnDistance, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                addView(turnRoad, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2f) })
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).also { lp -> dim(10f) { lp.marginStart = it } })
            addView(arrivalBox.apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                addView(arrival, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                addView(arrivalLine, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2f) })
            }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) })
            visibility = View.GONE
        }
        // The tile and its padding follow the scale too; set on every [applyScale].
        dim(10f) { turnIcon.background = GreenDrawable(it.toFloat()); val pad = dp(8f * scale); turnIcon.setPadding(pad, pad, pad, pad) }
    }

    /** Cover and names, the progress with its times under it, and the three buttons; fills what is left. */
    private fun buildMedia() {
        mediaCard.apply {
            orientation = LinearLayout.VERTICAL
            background = CardDrawable(dp(15f).toFloat(), dp(1f).toFloat())
            dim(12f) { setPadding(it, it, it, it) }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(art, LinearLayout.LayoutParams(0, 0).also { lp -> dimOf({ mb(76f, 54f) }) { lp.width = it; lp.height = it } })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(song, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    addView(artist, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3f) })
                }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).also { lp -> dim(12f) { lp.marginStart = it } })
            })
            addView(View(context), LinearLayout.LayoutParams(1, 0, 1f).also { lp -> dim(8f) { lp.height = it } })
            addView(progressBox.apply {
                orientation = LinearLayout.VERTICAL
                addView(progress, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(elapsed, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    addView(length, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5f) })
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(View(context), LinearLayout.LayoutParams(1, 0, 1f).also { lp -> dim(8f) { lp.height = it } })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(roundButton(R.drawable.ic_skip_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS), buttonParams())
                playPause.apply {
                    isClickable = true
                    imageTintList = ColorStateList.valueOf(ON_GREEN)
                    setOnClickListener { CarKeys.press(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
                }
                // The play button's glow is drawn inside its own bounds, so it is laid out that much larger.
                addView(playPause, LinearLayout.LayoutParams(0, 0).also { lp ->
                    dimOf({ mb(60f, 42f) }) {
                        val glow = dp(9f * scale)
                        lp.width = it + 2 * glow
                        lp.height = it + 2 * glow
                        lp.marginStart = dp(mb(28f, 24f) * scale) - glow
                        lp.marginEnd = dp(mb(28f, 24f) * scale) - glow
                        playPause.background = GreenDrawable(it / 2f, glow.toFloat())
                        val pad = glow + (it - dp(mb(24f, 16f) * scale)) / 2
                        playPause.setPadding(pad, pad, pad, pad)
                    }
                })
                addView(roundButton(R.drawable.ic_skip_next, KeyEvent.KEYCODE_MEDIA_NEXT), buttonParams())
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private fun buttonParams() = LinearLayout.LayoutParams(0, 0).also { lp ->
        dimOf({ mb(48f, 36f) }) { lp.width = it; lp.height = it }
    }

    /** Previous / next: a round button, white 6% with a white 10% hairline. */
    private fun roundButton(icon: Int, keyCode: Int) = ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(TEXT)
        scaleType = ImageView.ScaleType.FIT_CENTER
        isClickable = true
        setOnClickListener { CarKeys.press(context, keyCode) }
        dimOf({ mb(48f, 36f) }) {
            background = CardDrawable(it / 2f, dp(1f).toFloat(), fill = Color.argb(15, 255, 255, 255), edge = Color.argb(26, 255, 255, 255))
            val pad = (it - dp(mb(20f, 14f) * scale)) / 2
            setPadding(pad, pad, pad, pad)
        }
    }

    /**
     * The sites, each with its app's own icon and name when the app is on the phone, then Nearby.
     * Nearby stays when the driver hides the sites.
     */
    private fun buildDock() {
        dock.orientation = LinearLayout.HORIZONTAL
        dockApps = dockShowsApps()
        if (dockApps) {
            // The driver's own apps take the sites' place: the real app beats its web page.
            val apps = dev.caraalink.appdisplay.AppDisplayClient.carApps(context)
            val shown = if (apps.size > DOCK_APPS) apps.take(DOCK_APPS - 1) else apps
            shown.forEach { pkg ->
                val label = appLabel(pkg) ?: pkg
                dock.addView(dockTile(appIcon(pkg), R.drawable.ic_apps, label) { openApp(pkg) }, dockParams())
            }
            if (shown.size < apps.size) {
                dock.addView(dockTile(null, R.drawable.ic_apps, context.getString(R.string.car_apps_tile)) { openApps() }, dockParams())
            }
        } else {
            WebPanel.SITES.forEach { site ->
                val label = appLabel(site.iconPackage) ?: context.getString(site.label)
                dock.addView(dockTile(appIcon(site.iconPackage), site.glyph, label) { openWeb(site.url) }.also { siteTiles += it }, dockParams())
            }
        }
        // Nearby is AA Bridge's own, so it wears our pin and name, not Google Maps'.
        dock.addView(dockTile(null, R.drawable.ic_place, context.getString(R.string.nearby_tile)) { openNearby() }, dockParams())
    }

    /**
     * Apps on the car is on *and* its shell service runs. Without the service (Wireless debugging never
     * turned on) an app tile could only say "not running", so the dock keeps the sites the panel had
     * before: YouTube and the rest still play in the browser.
     */
    private fun dockShowsApps() =
        dev.caraalink.settings.AppSettings.carAppsOn(context) && dev.caraalink.appdisplay.AppDisplayClient.service != null

    private fun rebuildDock() {
        dock.removeAllViews()
        dockLabels.clear()
        siteTiles.clear()
        buildDock()
        applyScale()
        squeezeTo(squeeze)
        fit()
    }

    /** Opens [pkg] over the car screen; while the shell service is not running, the Apps page says what to do. */
    private fun openApp(pkg: String) {
        val client = dev.caraalink.appdisplay.AppDisplayClient
        client.refresh(context)
        if (client.status.value != dev.caraalink.appdisplay.AppDisplayClient.Status.READY) return openApps()
        context.startService(
            android.content.Intent(context, dev.caraalink.service.UsbLinkForegroundService::class.java)
                .setAction(dev.caraalink.service.UsbLinkForegroundService.ACTION_SHOW_APP)
                .putExtra(dev.caraalink.service.UsbLinkForegroundService.EXTRA_PACKAGE, pkg),
        )
    }

    private fun appIcon(pkg: String) = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()

    private fun appLabel(pkg: String) = runCatching {
        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()

    private fun dockParams() = LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).also { lp ->
        dim(3f) { lp.marginStart = it; lp.marginEnd = it }
    }

    private fun dockTile(icon: android.graphics.drawable.Drawable?, glyph: Int, name: String, onClick: () -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = CardDrawable(dp(12f).toFloat(), dp(1f).toFloat())
        isClickable = true
        contentDescription = name
        setOnClickListener { onClick() }
        addView(ImageView(context).apply {
            if (icon != null) setImageDrawable(icon)
            else {
                setImageResource(glyph)
                imageTintList = ColorStateList.valueOf(TEXT)
            }
        }, LinearLayout.LayoutParams(0, 0).also { lp -> dim(22f) { lp.width = it; lp.height = it } })
        addView(label(10f, SOFT, W600).apply {
            text = name
            maxLines = 1
            dockLabels += this
        }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) })
    }

    /**
     * Puts the parts in one column, or in two at 600 dp and wider: header, band, stats and turn on the
     * left, the song and the dock on the right.
     */
    private fun arrange() {
        listOf(headerTop, headerBottom, infoBand, statsCard, turnCard, mediaCard, dock, colLeft, colRight).forEach { v ->
            (v.parent as? ViewGroup)?.removeView(v)
        }
        home.removeAllViews()
        fun LinearLayout.put(v: View, weight: Float = 0f) =
            addView(v, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, if (weight > 0f) 0 else LayoutParams.WRAP_CONTENT, weight))
        val left = if (twoCol) colLeft else home
        val right = if (twoCol) colRight else home
        home.orientation = if (twoCol) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        left.put(headerTop)
        left.put(headerBottom)
        left.put(infoBand)
        left.put(statsCard)
        left.put(turnCard)
        right.put(mediaCard, 1f)
        right.put(dock)
        if (twoCol) {
            home.addView(colLeft, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            home.addView(colRight, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        sizeRows()
    }

    /** Row heights and the gaps between them, for the current [scale] and squeeze step. */
    private fun sizeRows() {
        val gap = dp(10f * scale)
        fun lp(v: View) = v.layoutParams as? LinearLayout.LayoutParams
        lp(headerBottom)?.apply { height = dp(24f * scale); topMargin = dp(8f * scale) }
        lp(statsCard)?.height = dp(statsHeight() * scale)
        lp(dock)?.height = dp(52f * scale)
        // The turn card is at least its spec height and grows when the road needs the room.
        turnCard.minimumHeight = dp(48f * scale)
        listOf(infoBand, statsCard, turnCard, mediaCard, dock).forEach { lp(it)?.topMargin = gap }
        if (twoCol) {
            lp(mediaCard)?.topMargin = 0
            lp(colRight)?.marginStart = dp(12f * scale)
        }
    }

    private fun statsHeight() = if (squeeze >= 3) 64f else 72f

    // ---- Scale and squeeze ----

    /** Sizes every registered text and dimension for [scale]. */
    private fun applyScale() {
        // The song's title and artist follow the music card's size.
        scaledTexts.firstOrNull { it.view === song }?.baseSp = mb(15f, 13f)
        scaledTexts.firstOrNull { it.view === artist }?.baseSp = mb(12f, 11f)
        scaledTexts.forEach { s ->
            val max = (s.baseSp * scale).roundToInt().coerceAtLeast(1)
            if (s.minSp != null) {
                s.view.setAutoSizeTextTypeUniformWithConfiguration(minOf(s.minSp, max), max, 1, TypedValue.COMPLEX_UNIT_SP)
            } else {
                s.view.setTextSize(TypedValue.COMPLEX_UNIT_SP, s.baseSp * scale)
            }
        }
        scaledDims.forEach { it.apply(dp(it.baseDp() * scale)) }
        progress.thickness = dp(3f * scale).toFloat()
        sizeRows()
        refreshValues()
    }

    /**
     * Scales to the panel's width ([PanelScale]), then squeezes one step at a time until it fits the
     * screen without scrolling: first the date goes, then the dock's names, then the cover and the stats
     * card shrink, then the dock goes. Done inside the layout pass, and only when the size or a card
     * changed, so a divider drag relayouts only when the 0.05 step changes.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (widthMeasureSpec != fittedWidth || heightMeasureSpec != fittedHeight) refit = true
        if (!refit) return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        refit = false
        fittedWidth = widthMeasureSpec
        fittedHeight = heightMeasureSpec
        val density = resources.displayMetrics.density
        val fitTo = PanelScale.compute(MeasureSpec.getSize(widthMeasureSpec) / density, MeasureSpec.getSize(heightMeasureSpec) / density, twoCol)
        if (fitTo.twoCol != twoCol) {
            twoCol = fitTo.twoCol
            arrange()
        }
        // The width's scale with the big music controls first, then the spec's smaller ones; a screen too
        // short even for those steps the scale down before anything is hidden.
        setScale(fitTo.scale)
        setMediaBig(true)
        squeezeTo(0)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (fits()) return
        setMediaBig(false)
        var tryScale = fitTo.scale
        while (true) {
            setScale(tryScale)
            squeezeTo(0)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            if (fits() || tryScale <= PanelScale.MIN) break
            tryScale = ((tryScale - 0.05f) * 20f).roundToInt() / 20f
        }
        if (fits()) return
        for (step in 1..MAX_SQUEEZE) {
            squeezeTo(step)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            if (fits()) break
        }
    }

    /** With fillViewport, home is exactly the viewport when it fits and taller when it does not. */
    private fun fits() = home.measuredHeight <= scroll.measuredHeight

    private fun setMediaBig(value: Boolean) {
        if (value == mediaBig) return
        mediaBig = value
        applyScale()
    }

    private fun setScale(value: Float) {
        if (value == scale) return
        scale = value
        applyScale()
    }

    /** 0 is roomy, [MAX_SQUEEZE] the tightest. */
    private fun squeezeTo(step: Int) {
        squeeze = step
        date.visibility = if (step >= 1) View.INVISIBLE else View.VISIBLE
        dockLabels.forEach { it.visibility = if (step >= 2) View.GONE else View.VISIBLE }
        val artPx = dp((if (step >= 3) 44f else mb(76f, 54f)) * scale)
        art.layoutParams?.apply { width = artPx; height = artPx }
        (statsCard.layoutParams as? LinearLayout.LayoutParams)?.height = dp(statsHeight() * scale)
        siteTiles.forEach { it.visibility = if (sitesOn) View.VISIBLE else View.GONE }
        // Nearby keeps the dock when the sites are hidden.
        dock.visibility = if (step < MAX_SQUEEZE) View.VISIBLE else View.GONE
    }

    /** Asks for the panel to be fitted again on the next layout pass. */
    private fun fit() {
        refit = true
        requestLayout()
    }

    /** A view coming or going changes the height, so the panel is fitted again. */
    private fun setShown(view: View, shown: Boolean) {
        val v = if (shown) View.VISIBLE else View.GONE
        if (view.visibility == v) return
        view.visibility = v
        fit()
    }

    // ---- Showing ----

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
        // Without a song, a cover or a pause icon left from the last one would say something still plays.
        playPause.setImageResource(if (title != null && playing?.playing == true) R.drawable.ic_pause else R.drawable.ic_play)
        showArt(hasSong = title != null)
        showProgress()
    }

    /** Speed, this drive, the date, the weather, the next prayer and the info band; every second. */
    private fun showDrive() {
        val now = System.currentTimeMillis()
        val kmh = dev.caraalink.car.DriveStats.speedKmh(now)
        speed.text = kmh?.toString() ?: "–"
        arc.kmh = kmh ?: 0
        date.text = java.text.SimpleDateFormat("EEEE, d MMMM", carLocale()).format(java.util.Date(now))
        refreshValues()
        showTurn(ConnectionStateHolder.snapshot.nextTurn)
        val lat = dev.caraalink.car.DriveStats.lastLat
        val lon = dev.caraalink.car.DriveStats.lastLon
        showWeather(now)
        showInfo(now, lat, lon)
        showPrayer(now, lat, lon)
    }

    /** DURASI and JARAK as a big number with its unit small beside it; their sizes follow the scale. */
    private fun refreshValues() {
        val now = System.currentTimeMillis()
        val minutes = dev.caraalink.car.DriveStats.elapsedMs(now) / 60_000
        durationValue.text = valueWithUnit(PanelFormat.duration(minutes), context.getString(if (minutes < 60) R.string.panel_unit_min else R.string.panel_unit_hour))
        val km = dev.caraalink.car.DriveStats.meters / 1000.0
        distanceValue.text = valueWithUnit(String.format(carLocale(), "%.1f", km), "km")
    }

    private fun valueWithUnit(value: String, unit: String): CharSequence = SpannableStringBuilder(value).apply {
        val start = length
        append(" ").append(unit)
        setSpan(AbsoluteSizeSpan((10f * scale).roundToInt(), true), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(ForegroundColorSpan(MUTED), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(TypefaceSpan(Glass.font(context, W600)), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** The weather where the car is, top right; gone when it is off or not known. */
    private fun showWeather(now: Long) {
        val w = if (dev.caraalink.settings.AppSettings.panelWeather(context)) dev.caraalink.car.PanelInfo.freshWeather(now) else null
        if (w == null) {
            setShown(weatherBox, false)
            return
        }
        temp.text = "${Math.round(w.tempC)}°"
        sky.text = context.getString(SKY_NAMES.getValue(w.sky))
        skyIcon.setImageResource(SKY_ICONS.getValue(w.sky))
        setShown(weatherBox, true)
    }

    /** "Subuh 03:51 · 7j 22m" in the amber capsule, when the driver turned prayer times on. */
    private fun showPrayer(now: Long, lat: Double?, lon: Double?) {
        if (!dev.caraalink.settings.AppSettings.panelPrayer(context) || lat == null || lon == null) {
            setShown(prayerPill, false)
            return
        }
        val next = runCatching { dev.caraalink.car.PrayerTimes.next(now, lat, lon) }.getOrNull()
        if (next == null) {
            setShown(prayerPill, false)
            return
        }
        val name = context.getString(PRAYER_NAMES.getValue(next.prayer))
        val at = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(next.atMillis))
        prayerName.text = "$name $at"
        prayerLeft.text = "· " + PanelFormat.left(next.minutesLeft, context.getString(R.string.panel_unit_hour))
        setShown(prayerPill, true)
    }

    /** The most pressing of a BMKG warning, odd-even and upkeep due, or nothing; the weather has its own place. */
    private fun showInfo(now: Long, lat: Double?, lon: Double?) {
        val info = dev.caraalink.car.PanelInfo
        val alert = info.activeAlert(now)?.let { a ->
            val until = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(a.expiresMs))
            dev.caraalink.car.PanelInfo.Item(dev.caraalink.car.PanelInfo.Kind.ALERT, context.getString(R.string.panel_info_alert, a.event.ifBlank { a.headline }, until))
        }
        val plate = dev.caraalink.settings.AppSettings.oddEvenPlate(context)
        val oddEven = if (plate != null && lat != null && lon != null) {
            val state = dev.caraalink.car.OddEven.state(plate, java.time.LocalDateTime.now(), dev.caraalink.car.OddEven.inJakarta(lat, lon))
            val odd = (dev.caraalink.car.OddEven.lastDigit(plate) ?: 0) % 2 == 1
            val parity = context.getString(if (odd) R.string.panel_info_plate_odd else R.string.panel_info_plate_even)
            when (state) {
                dev.caraalink.car.OddEven.State.NOW -> dev.caraalink.car.PanelInfo.Item(dev.caraalink.car.PanelInfo.Kind.ODD_EVEN, context.getString(R.string.panel_info_odd_even_now, parity))
                dev.caraalink.car.OddEven.State.SOON -> dev.caraalink.car.PanelInfo.Item(dev.caraalink.car.PanelInfo.Kind.ODD_EVEN, context.getString(R.string.panel_info_odd_even_soon, parity))
                dev.caraalink.car.OddEven.State.NONE -> null
            }
        } else null
        if (now - serviceReadAt > 60_000) {
            serviceReadAt = now
            serviceItem = dev.caraalink.car.ServiceBook.urgent(context, now)
                .firstOrNull()
                ?.let { dev.caraalink.car.PanelInfo.Item(dev.caraalink.car.PanelInfo.Kind.SERVICE, serviceText(it)) }
        }
        val item = info.pick(alert, oddEven, serviceItem, null)
        if (item == null) {
            setShown(infoBand, false)
            shownInfo = null
            return
        }
        infoText.text = item.text
        if (item.kind != shownInfo) {
            shownInfo = item.kind
            val color = if (item.kind == dev.caraalink.car.PanelInfo.Kind.SERVICE) AMBER else RED
            infoBand.background = CardDrawable(dp(12f).toFloat(), dp(1f).toFloat(), fill = Glass.alpha(color, 36), edge = Glass.alpha(color, 120))
            infoText.setTextColor(color)
        }
        setShown(infoBand, true)
    }

    /** "Ganti oli · 200 km", "STNK · 5 hari", "Servis · sekarang". */
    private fun serviceText(s: dev.caraalink.car.ServiceBook.Status): String {
        val name = context.getString(dev.caraalink.car.ServiceBook.shortNameRes(s.kind))
        val km = s.kmLeft
        val days = s.daysLeft
        val left = when {
            (km != null && km <= 0) || (days != null && days <= 0) -> context.getString(R.string.panel_info_now)
            km != null && km <= dev.caraalink.car.ServiceBook.REMIND_KM -> "$km km"
            else -> context.resources.getQuantityString(R.plurals.panel_info_days, days ?: 0, days ?: 0)
        }
        return "$name · $left"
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
        // When we arrive, as a clock time, and how far there is still to go.
        val eta = turn.arriveInSec
        if (eta != null) {
            arrival.text = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(System.currentTimeMillis() + eta * 1000L))
            val left = turn.remainingMeters
            arrivalLine.text = if (left != null) context.getString(R.string.panel_eta, km(left)) else context.getString(R.string.panel_eta_bare)
        }
        arrivalBox.visibility = if (eta == null) View.GONE else View.VISIBLE
        val image = PanelNav.image
        val version = PanelNav.imageVersion * 64 + (turn.maneuver?.ordinal ?: 63)
        if (version != shownTurnImage) {
            shownTurnImage = version
            if (image != null) turnIcon.setImageBitmap(image)
            else turnIcon.setImageResource(turn.maneuver?.let(TURN_ICONS::getValue) ?: R.drawable.ic_turn_navigation)
        }
    }

    private fun km(meters: Int) = String.format(carLocale(), "%.1f km", meters / 1000.0)

    /** The app's language (LocaleWrap), not the phone's: dates and decimals as the words around them. */
    private fun carLocale(): java.util.Locale = context.resources.configuration.locales[0]

    /** The cover when the phone sent one for a song, a note in a teal square otherwise; the backdrop takes its colour. */
    private fun showArt(hasSong: Boolean) {
        val version = if (hasSong) PanelMedia.artVersion else -2
        if (version == shownArt) return
        shownArt = version
        val cover = PanelMedia.art?.takeIf { hasSong }
        if (cover != null) {
            art.setImageBitmap(cover)
            art.background = null
            art.setPadding(0, 0, 0, 0)
            art.imageTintList = null
        } else {
            art.setImageResource(R.drawable.ic_music_note)
            art.background = CardDrawable(dp(11).toFloat(), dp(1).toFloat(), fill = Glass.alpha(TEAL, 30), edge = Glass.alpha(TEAL, 70))
            art.setPadding(art.layoutParams.width / 4, art.layoutParams.width / 4, art.layoutParams.width / 4, art.layoutParams.width / 4)
            art.imageTintList = ColorStateList.valueOf(TEAL)
        }
        backdrop.setArtColor(PanelMedia.artColor?.takeIf { hasSong })
        fadeIn(art)
    }


    /** How far the song has played, with both times under the bar; hidden when the phone does not say. */
    private fun showProgress() {
        val playing = ConnectionStateHolder.snapshot.nowPlaying
        val total = PanelMedia.extras.durationSec
        val at = PanelMedia.positionSec(playing?.playing == true)
        if (playing?.title.isNullOrBlank() || total == null || at == null) {
            progressBox.visibility = View.INVISIBLE
            return
        }
        progressBox.visibility = View.VISIBLE
        progress.fraction = at.toFloat() / total
        elapsed.text = clock(at)
        length.text = clock(total)
    }

    // ---- Sites and Nearby ----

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
        nearby?.let { removeView(it) }
        nearby = null
        onCinema(false)
        home.visibility = View.VISIBLE
    }

    /**
     * Nearby: a category (fuel, rest area, mosque...), then the closest places from OpenStreetMap, then
     * Google Maps navigation to the one picked. A search opened in Maps stays on the phone, but a route
     * started there is the same route Android Auto shows, so the panel does the searching itself. Shown
     * in place of the panel, like a site, with a way back.
     */
    private fun openNearby() {
        val (body, title, back) = openCard()
        showCategories(body, title, back)
    }

    /** A card in place of the panel with a title, a Back button and a body; the Nearby and Apps pages. */
    private fun openCard(): Triple<FrameLayout, TextView, TextView> {
        closeWeb()
        val body = FrameLayout(context)
        val title = plainLabel(20f, TEXT, W700).apply { gravity = Gravity.START }
        val back = plainLabel(15f, TEXT, W700).apply {
            setText(R.string.nearby_back)
            background = CardDrawable(dp(18).toFloat(), dp(1).toFloat())
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isClickable = true
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(title, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(back)
            })
            addView(body, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(10) })
        }
        nearby = card
        home.visibility = View.GONE
        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        return Triple(body, title, back)
    }

    /**
     * The driver's phone apps (Settings), two to a row; one tap opens the app over the whole car
     * screen through the app's shell service (appdisplay/), with a rail back to Android Auto.
     */
    private fun openApps() {
        val (body, title, back) = openCard()
        title.setText(R.string.car_apps_tile)
        back.setOnClickListener { closeWeb() }
        val client = dev.caraalink.appdisplay.AppDisplayClient
        client.refresh(context)
        if (client.status.value != dev.caraalink.appdisplay.AppDisplayClient.Status.READY) {
            nearbyMessage(body, R.string.car_apps_not_ready)
            return
        }
        val apps = client.carApps(context)
        if (apps.isEmpty()) {
            nearbyMessage(body, R.string.car_apps_none)
            return
        }
        body.addView(ScrollView(context).apply {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                apps.chunked(2).forEachIndexed { row, pair ->
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        pair.forEachIndexed { i, pkg ->
                            addView(LinearLayout(context).apply {
                                orientation = LinearLayout.VERTICAL
                                gravity = Gravity.CENTER
                                background = CardDrawable(dp(16).toFloat(), dp(1).toFloat())
                                isClickable = true
                                val name = client.label(context, pkg)
                                contentDescription = name
                                setPadding(dp(8), dp(14), dp(8), dp(14))
                                setOnClickListener { openApp(pkg) }
                                addView(ImageView(context).apply { appIcon(pkg)?.let(::setImageDrawable) }, LinearLayout.LayoutParams(dp(44), dp(44)))
                                addView(plainLabel(15f, TEXT, W600).apply {
                                    text = name
                                    maxLines = 1
                                    ellipsize = TextUtils.TruncateAt.END
                                }, spaced(dp(8)).apply { width = LayoutParams.WRAP_CONTENT })
                            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(10) })
                        }
                        // An odd last app keeps its half width.
                        if (pair.size == 1) addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(10) })
                    }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { if (row > 0) topMargin = dp(10) })
                }
            })
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** The six categories, a big emoji over each name. */
    private fun showCategories(body: FrameLayout, title: TextView, back: View) {
        nearbyRequest++
        title.setText(R.string.nearby_title)
        back.setOnClickListener { closeWeb() }
        body.removeAllViews()
        body.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            NEARBY.chunked(2).forEachIndexed { row, pair ->
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    pair.forEachIndexed { i, (emoji, name, category) ->
                        addView(LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER
                            background = CardDrawable(dp(16).toFloat(), dp(1).toFloat())
                            isClickable = true
                            contentDescription = context.getString(name)
                            setOnClickListener { showPlaces(body, title, back, "$emoji  ${context.getString(name)}", category) }
                            addView(TextView(context).apply {
                                text = emoji
                                textSize = 30f
                                gravity = Gravity.CENTER
                                includeFontPadding = false
                            })
                            addView(plainLabel(17f, TEXT, W700).apply { setText(name) }, spaced(dp(8)).apply { width = LayoutParams.WRAP_CONTENT })
                        }, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(10) })
                    }
                }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { if (row > 0) topMargin = dp(10) })
            }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** "Searching…", then the closest places of [category] as big rows; one tap starts the route. */
    private fun showPlaces(body: FrameLayout, title: TextView, back: View, heading: String, category: dev.caraalink.car.NearbyPlaces.Category) {
        title.text = heading
        back.setOnClickListener { showCategories(body, title, back) }
        val lat = dev.caraalink.car.DriveStats.lastLat
        val lon = dev.caraalink.car.DriveStats.lastLon
        if (lat == null || lon == null) {
            nearbyMessage(body, R.string.nearby_no_fix)
            return
        }
        val request = ++nearbyRequest
        val now = android.os.SystemClock.elapsedRealtime()
        nearbyCache[category]?.takeIf { now - it.first < NEARBY_CACHE_MS }?.let {
            listPlaces(body, it.second, category)
            return
        }
        nearbyMessage(body, R.string.nearby_searching)
        val log = dev.caraalink.diagnostics.DiagnosticLogger(context.applicationContext, "panel")
        nearbyThread().post {
            val result = runCatching { dev.caraalink.car.NearbyPlaces.fetch(category, lat, lon) }
            log.log("nearby ${category.name}: " + result.fold({ "${it.size} places" }, { "failed $it" }))
            post {
                if (request != nearbyRequest || nearby == null) return@post
                result.onSuccess { places ->
                    nearbyCache[category] = android.os.SystemClock.elapsedRealtime() to places
                    listPlaces(body, places, category)
                }.onFailure { nearbyMessage(body, R.string.nearby_failed) }
            }
        }
    }

    private fun listPlaces(body: FrameLayout, places: List<dev.caraalink.car.NearbyPlaces.Place>, category: dev.caraalink.car.NearbyPlaces.Category) {
        if (places.isEmpty()) {
            body.removeAllViews()
            body.addView(plainLabel(16f, MUTED, W400).apply {
                text = context.getString(R.string.nearby_none, category.radiusKm.toInt())
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            return
        }
        body.removeAllViews()
        body.addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                places.forEachIndexed { i, place ->
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = CardDrawable(dp(14).toFloat(), dp(1).toFloat())
                        setPadding(dp(16), dp(12), dp(16), dp(12))
                        isClickable = true
                        setOnClickListener { navigateTo(place) }
                        addView(plainLabel(16f, TEXT, W700).apply {
                            // An unnamed ATM reads "ATM · Jalan Kendal", not just the street.
                            text = place.name.ifBlank {
                                listOf(context.getString(NEARBY.first { it.third == category }.second), place.street)
                                    .filter { it.isNotBlank() }.joinToString(" · ")
                            }
                            gravity = Gravity.START
                            maxLines = 1
                        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                        addView(plainLabel(15f, GREEN_TEXT, W700).apply {
                            text = if (place.meters < 1000) "${place.meters.toInt()} m" else "%.1f km".format(place.meters / 1000)
                        }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(12) })
                    }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(56)).apply { if (i > 0) topMargin = dp(8) })
                }
            })
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun nearbyMessage(body: FrameLayout, text: Int) {
        body.removeAllViews()
        body.addView(plainLabel(16f, MUTED, W400).apply { setText(text) }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /**
     * Starts Google Maps navigation to [place] on the phone; Android Auto shows the same route on the car,
     * and the panel goes back to its turn and arrival cards.
     */
    private fun navigateTo(place: dev.caraalink.car.NearbyPlaces.Place) {
        val app = context.applicationContext
        val uri = "google.navigation:q=${place.lat},${place.lng}&mode=d"
        val route = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri))
            .setPackage("com.google.android.apps.maps")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        val log = dev.caraalink.diagnostics.DiagnosticLogger(app, "panel")
        runCatching { app.startActivity(route) }
            .onSuccess { log.log("nearby route to '${place.name}' ${place.meters.toInt()} m: $uri") }
            .onFailure { log.log("nearby route failed: $it") }
        closeWeb()
    }

    private fun nearbyThread(): Handler =
        nearbyHandler ?: Handler(HandlerThread("PanelNearby").also { it.start() }.looper).also { nearbyHandler = it }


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
        nearbyHandler?.looper?.quitSafely()
        nearbyHandler = null
        super.onDetachedFromWindow()
    }

    // ---- Helpers ----

    private fun clock(seconds: Int) = "%d:%02d".format(seconds / 60, seconds % 60)

    private fun fadeIn(vararg views: View) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return
        views.forEach { it.alpha = 0f; it.animate().alpha(1f).setDuration(220).start() }
    }

    /**
     * Plus Jakarta Sans at [weight] (400, 600, 700 or 800), [baseSp] at scale 1; [minSp] lets it shrink to
     * fit. [numeric] keeps digits one width, so a ticking number does not shift. Never a glow or a shadow.
     */
    private fun label(baseSp: Float, color: Int, weight: Int, minSp: Int? = null, numeric: Boolean = false) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp)
        setTextColor(color)
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
        typeface = Glass.font(context, weight)
        if (numeric) fontFeatureSettings = "tnum"
    }.also { scaledTexts += ScaledText(it, baseSp, minSp) }

    /** A label for a screen built on demand (Nearby): sized for the scale now, not kept for later changes. */
    private fun plainLabel(baseSp: Float, color: Int, weight: Int) = label(baseSp, color, weight).also {
        scaledTexts.removeAt(scaledTexts.lastIndex)
        it.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * scale)
    }

    /** A size that follows the scale: [apply] gets [baseDp] x scale in pixels now and on every change. */
    private fun dim(baseDp: Float, apply: (Int) -> Unit) = dimOf({ baseDp }, apply)

    /** Like [dim], with a base that can change (the music card's two sizes). */
    private fun dimOf(baseDp: () -> Float, apply: (Int) -> Unit) {
        scaledDims += ScaledDim(baseDp, apply)
        apply(dp(baseDp() * scale))
    }

    private fun spaced(top: Int) =
        LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = top }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics).roundToInt()

    private fun dp(v: Int) = dp(v.toFloat())

    internal companion object {
        const val MAX_SQUEEZE = 4
        /** Phone apps on the dock beside Nearby; more than this and the last place opens the full list. */
        const val DOCK_APPS = 4
        /** Text weights, as Plus Jakarta Sans' variable axis takes them. */
        const val W400 = 400
        const val W600 = 600
        const val W700 = 700
        const val W800 = 800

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
        val TEAL: Int get() = Glass.TEAL
        val GREEN_TEXT: Int get() = Glass.GREEN_TEXT
        val RED = Color.parseColor("#F87171")
        val SOFT = Glass.SOFT
        /** The road under the turn distance, and the prayer pill's time left. */
        val ROAD = Color.parseColor("#D8D4E8")
        val PRAYER_LEFT = Color.parseColor("#C9A98A")
        val SKY_ICONS = mapOf(
            dev.caraalink.car.Weather.Sky.CLEAR to R.drawable.ic_wx_sun,
            dev.caraalink.car.Weather.Sky.CLOUDY to R.drawable.ic_wx_cloud,
            dev.caraalink.car.Weather.Sky.FOG to R.drawable.ic_wx_fog,
            dev.caraalink.car.Weather.Sky.DRIZZLE to R.drawable.ic_wx_rain,
            dev.caraalink.car.Weather.Sky.RAIN to R.drawable.ic_wx_rain,
            dev.caraalink.car.Weather.Sky.HEAVY_RAIN to R.drawable.ic_wx_rain,
            dev.caraalink.car.Weather.Sky.THUNDER to R.drawable.ic_wx_thunder,
        )
        /** Nearby's buttons: emoji, name, and the category searched. */
        val NEARBY = listOf(
            Triple("⛽", R.string.nearby_fuel, dev.caraalink.car.NearbyPlaces.Category.FUEL),
            Triple("🅿", R.string.nearby_rest, dev.caraalink.car.NearbyPlaces.Category.REST_AREA),
            Triple("🕌", R.string.nearby_mosque, dev.caraalink.car.NearbyPlaces.Category.MOSQUE),
            Triple("🔧", R.string.nearby_garage, dev.caraalink.car.NearbyPlaces.Category.GARAGE),
            Triple("🏧", R.string.nearby_atm, dev.caraalink.car.NearbyPlaces.Category.ATM),
            Triple("🚻", R.string.nearby_toilet, dev.caraalink.car.NearbyPlaces.Category.TOILET),
        )
        /** A Nearby answer is reused this long, so going back and forth does not ask again. */
        const val NEARBY_CACHE_MS = 2 * 60_000L
        val SKY_NAMES = mapOf(
            dev.caraalink.car.Weather.Sky.CLEAR to R.string.sky_clear,
            dev.caraalink.car.Weather.Sky.CLOUDY to R.string.sky_cloudy,
            dev.caraalink.car.Weather.Sky.FOG to R.string.sky_fog,
            dev.caraalink.car.Weather.Sky.DRIZZLE to R.string.sky_drizzle,
            dev.caraalink.car.Weather.Sky.RAIN to R.string.sky_rain,
            dev.caraalink.car.Weather.Sky.HEAVY_RAIN to R.string.sky_heavy_rain,
            dev.caraalink.car.Weather.Sky.THUNDER to R.string.sky_thunder,
        )
        /** Icons on the accent fill: near black with a hint of green, as in the mockup; plain near black on a donor colour. */
        val ON_GREEN: Int get() =
            if (dev.caraalink.ui.theme.AccentPalette.current == dev.caraalink.ui.theme.AccentPalette.GREEN) Color.parseColor("#052E16")
            else Color.parseColor("#0F172A")
    }
}
