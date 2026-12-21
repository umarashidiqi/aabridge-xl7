package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.appdisplay.AppDisplayClient
import dev.caraalink.settings.AppSettings

/**
 * The two-app layout of the car without Android Auto: a rail on the left (clock, speed, the driver's apps,
 * play/pause, back, the layout button), then two phone apps side by side, each in a card with its own app
 * picker, reload and enlarge. The left card is the shell's display slot 0 ([left]), the right one slot 1
 * ([right]). The grip between them moves the divider; the displays resize once, when it is let go.
 * Looks from [Glass]. Refreshes once a second while shown.
 */
@SuppressLint("ViewConstructor")
class TwoPanelLayout(
    context: Context,
    left: AppSurfaceView,
    right: AppSurfaceView,
    private val apps: List<String>,
    current: String,
    rightApp: String?,
    private val actions: AppsHomePresentation.Actions,
) : FrameLayout(context) {

    // Before init, which builds the layout from them.
    private val speedometer = Speedometer(context)
    private val date = label(12f, Glass.MUTED, 600).apply { gravity = Gravity.CENTER }
    private val target = label(11f, Glass.MUTED, 700).apply {
        gravity = Gravity.CENTER
        setPadding(dp(2), dp(6), dp(2), dp(6))
    }
    private val railMarks = HashMap<String, View>()
    private val play = PlayRing(context)
    private val leftPanel = Panel(0, left)
    private val rightPanel = Panel(1, right)
    private val panels = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val grip = FrameLayout(context)
    /** Where the divider would land while it is dragged; the panels change only when it is let go. */
    private val guide = View(context).apply {
        background = GreenDrawable(dp(2).toFloat())
        visibility = GONE
    }
    private var ratio = AppSettings.appsTwoRatio(context)
    private var openRight = AppSettings.appsOpenRight(context)
    /** The panel last touched: Back goes there. */
    private var active = 0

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
            addView(FrameLayout(context).apply {
                addView(panels.apply {
                    addView(leftPanel.card, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, ratio))
                    addView(grip(), LinearLayout.LayoutParams(dp(GRIP_DP), LayoutParams.MATCH_PARENT))
                    addView(rightPanel.card, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f - ratio))
                }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                addView(guide, LayoutParams(dp(4), LayoutParams.MATCH_PARENT))
            }, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginStart = gap })
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        leftPanel.app = current
        // Something else than the left app on the right, so both panels show an app from the start.
        rightPanel.app = rightApp?.takeIf { it != current } ?: apps.firstOrNull { it != current }
        showTarget()
        setActive(0)
        update()
        rightPanel.app?.let { pkg -> post { actions.onSideApp(pkg) } }
        refresh()
    }

    // ---- Rail: the clock and speed, the driver's apps, play/pause, back, layout ----

    private fun rail() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, dp(10), 0, dp(8))
        addView(TextClock(context).apply {
            format12Hour = "HH:mm"
            format24Hour = "HH:mm"
            textSize = 20f
            setTextColor(Glass.TEXT)
            typeface = Glass.font(context, 800)
            includeFontPadding = false
        })
        addView(date, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
        addView(speedometer, LinearLayout.LayoutParams(dp(54), dp(54)).apply { topMargin = dp(6) })
        addView(View(context).apply { setBackgroundColor(Glass.EDGE) },
            LinearLayout.LayoutParams(dp(36), dp(1)).apply { setMargins(0, dp(6), 0, dp(2)) })
        // "Open on the left / right": where a tap on an app below goes; a tap here turns it round.
        addView(target.apply {
            isClickable = true
            setOnClickListener {
                openRight = !openRight
                AppSettings.setAppsOpenRight(context, openRight)
                showTarget()
            }
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                apps.forEach { pkg -> addView(railApp(pkg)) }
            })
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(play.apply {
            contentDescription = context.getString(R.string.dash_now_playing)
            isClickable = true
            setOnClickListener { dev.caraalink.car.PhoneMedia.playPause(context) }
        }, LinearLayout.LayoutParams(dp(50), dp(50)).apply { setMargins(0, dp(6), 0, 0) })
        fun button(glyph: Int, name: Int, accent: Boolean = false, onClick: () -> Unit) = addView(ImageView(context).apply {
            setImageResource(glyph)
            imageTintList = ColorStateList.valueOf(if (accent) Glass.ON_ACCENT else Glass.TEXT)
            contentDescription = context.getString(name)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(13), dp(11), dp(13), dp(11))
            background = if (accent) GreenDrawable(dp(14).toFloat()) else CardDrawable(dp(14).toFloat(), 0f, fill = Glass.alpha(Glass.TEXT, 14))
            isClickable = true
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(dp(56), dp(44)).apply { setMargins(0, dp(6), 0, 0) })
        button(R.drawable.ic_swap_horiz, R.string.apps_two_swap) { swap() }
        button(R.drawable.ic_arrow_back, R.string.car_apps_back_key) { actions.onBackIn(active) }
        button(R.drawable.ic_car, R.string.apps_layout_next, accent = true, onClick = actions.onNextLayout)
    }

    /** One of the driver's apps, with a dot under it while it is in a panel; a tap opens it where the rail says. */
    private fun railApp(pkg: String) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        contentDescription = AppDisplayClient.label(context, pkg)
        setOnClickListener { open(pkg, if (openRight) 1 else 0) }
        addView(ImageView(context).apply { appIcon(pkg)?.let(::setImageDrawable) }, LinearLayout.LayoutParams(dp(36), dp(36)))
        val mark = View(context).apply {
            background = GreenDrawable(dp(3).toFloat())
            visibility = INVISIBLE
        }
        addView(mark, LinearLayout.LayoutParams(dp(5), dp(5)).apply { topMargin = dp(4) })
        railMarks[pkg] = mark
        setPadding(0, dp(6), 0, dp(4))
        layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    }

    private fun showTarget() {
        target.setText(if (openRight) R.string.apps_two_open_right else R.string.apps_two_open_left)
    }

    /** The right app to the left and the left one to the right. */
    private fun swap() {
        val l = leftPanel.app ?: return
        val r = rightPanel.app ?: return
        if (l == r) return
        openPair(r, l)
    }

    /** [left] and [right] in their panels, the left first: it may take the right one's task with it. */
    private fun openPair(left: String, right: String) {
        actions.onApp(left)
        actions.onSideApp(right)
    }

    /** [pkg] into panel [slot], through CarSession so the driving guard sees it. */
    private fun open(pkg: String, slot: Int) {
        setActive(slot)
        if (slot == 0) actions.onApp(pkg) else actions.onSideApp(pkg)
    }

    // ---- The divider ----

    @SuppressLint("ClickableViewAccessibility")
    private fun grip() = grip.apply {
        contentDescription = context.getString(R.string.apps_two_divider)
        addView(View(context).apply { background = CardDrawable(dp(3).toFloat(), 0f, fill = Glass.alpha(Glass.TEXT, 70)) },
            LayoutParams(dp(5), dp(48), Gravity.CENTER))
        setOnTouchListener { _, ev ->
            // The divider's x inside the panels' row.
            val x = ev.rawX - panels.locationOnScreenX()
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    guide.visibility = VISIBLE
                    guide.translationX = x.coerceIn(0f, panels.width.toFloat()) - dp(2)
                }
                MotionEvent.ACTION_UP -> {
                    guide.visibility = GONE
                    val room = (panels.width - dp(GRIP_DP)).toFloat()
                    if (room > 0) setRatio(AppSettings.twoRatioOf((x - dp(GRIP_DP) / 2f) / room))
                }
                MotionEvent.ACTION_CANCEL -> guide.visibility = GONE
            }
            true
        }
    }

    private fun View.locationOnScreenX(): Float = IntArray(2).also { getLocationOnScreen(it) }[0].toFloat()

    /** The panels' new share: each display resizes once, to its new surface. */
    private fun setRatio(value: Float) {
        ratio = value
        AppSettings.setAppsTwoRatio(context, value)
        (leftPanel.card.layoutParams as LinearLayout.LayoutParams).weight = value
        (rightPanel.card.layoutParams as LinearLayout.LayoutParams).weight = 1f - value
        panels.requestLayout()
    }

    // ---- What the car session says ----

    /** The left panel's app now (slot 0). */
    fun setCurrent(pkg: String) {
        val was = leftPanel.app
        leftPanel.app = pkg
        update()
        // The right panel's app went to the left and the left has moved on: back to the right with it.
        val small = rightPanel.app
        if (small != null && was == small && pkg != small) actions.onSideApp(small)
    }

    /** The right panel's app now (slot 1). */
    fun setSideApp(pkg: String) {
        rightPanel.app = pkg
        update()
    }

    private fun update() {
        leftPanel.show(other = rightPanel.app)
        rightPanel.show(other = leftPanel.app)
        val shown = setOfNotNull(leftPanel.app, rightPanel.app)
        railMarks.forEach { (pkg, mark) -> mark.visibility = if (pkg in shown) VISIBLE else INVISIBLE }
    }

    private fun setActive(slot: Int) {
        active = slot
        leftPanel.lit(slot == 0)
        rightPanel.lit(slot == 1)
    }

    // ---- One panel: its header (app, picker, reload, enlarge) and the app ----

    private inner class Panel(val slot: Int, surface: AppSurfaceView) {
        var app: String? = null
        private val icon = ImageView(context)
        private val name = label(16f, Glass.TEXT, 800).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        private val enlarge = headerButton(R.drawable.ic_fullscreen, R.string.dash_enlarge) { toggleEnlarged() }
        /** The panel's app is in the other panel now, or there is none: said here instead of a black square. */
        private val note = label(14f, Glass.MUTED, 600).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(Glass.solid())
            isClickable = true
            setOnClickListener { togglePicker() }
        }
        /** The list over the panel, made again each time it opens so a pair saved a moment ago shows. */
        private val pickerList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }

        private val picker = picker()
        val card: FrameLayout = object : FrameLayout(context) {
            // A touch anywhere in the panel makes it the one Back goes to; the touch itself carries on.
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_DOWN && active != slot) setActive(slot)
                return super.dispatchTouchEvent(ev)
            }
        }

        init {
            card.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), 0, dp(8), 0)
                    // The app's name with a ⌄: a tap lists the driver's apps for this panel.
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(6), dp(4), dp(10), dp(4))
                        background = CardDrawable(dp(14).toFloat(), 0f, fill = Glass.alpha(Glass.TEXT, 10))
                        isClickable = true
                        contentDescription = context.getString(R.string.apps_two_pick)
                        setOnClickListener { togglePicker() }
                        addView(icon, LinearLayout.LayoutParams(dp(28), dp(28)))
                        addView(name, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
                        addView(label(14f, Glass.MUTED, 700).apply { text = "⌄" },
                            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
                    }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
                    addView(headerButton(R.drawable.ic_refresh, R.string.dash_reload) {
                        if (slot == 0) actions.onReload() else actions.onReloadSide()
                    })
                    addView(enlarge)
                }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(HEADER_DP)))
                addView(View(context).apply { setBackgroundColor(Glass.EDGE) }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(1)))
                addView(FrameLayout(context).apply {
                    clipToOutline = true
                    outlineProvider = object : android.view.ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: android.graphics.Outline) =
                            outline.setRoundRect(0, -dp(18), view.width, view.height, dp(18).toFloat())
                    }
                    addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    addView(note, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    addView(picker, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        /** Its header for [app], and the note when [other] (the other panel) holds the same app, or none is set. */
        fun show(other: String?) {
            val pkg = app
            if (pkg == null) {
                icon.setImageDrawable(null)
                name.setText(R.string.apps_two_pick)
                note.setText(R.string.apps_two_pick)
                note.visibility = VISIBLE
                return
            }
            appIcon(pkg)?.let(icon::setImageDrawable)
            val label = AppDisplayClient.label(context, pkg)
            name.text = label
            // One app can be in one display only: it shows where it was opened last.
            val elsewhere = slot == 1 && pkg == other
            note.text = context.getString(R.string.apps_two_in_other, label)
            note.visibility = if (elsewhere) VISIBLE else GONE
        }

        /** The panel Back goes to, outlined in the accent. */
        fun lit(on: Boolean) {
            card.background = CardDrawable(
                dp(18).toFloat(), dp(if (on) 2 else 1).toFloat(),
                edge = if (on) Glass.alpha(Glass.GREEN_TEXT, 150) else Glass.EDGE,
            )
        }

        /** This panel across the whole width beside the rail, the other one hidden, until pressed again. */
        private fun toggleEnlarged() {
            val other = if (slot == 0) rightPanel.card else leftPanel.card
            val enlarged = other.visibility == VISIBLE
            other.visibility = if (enlarged) GONE else VISIBLE
            grip.visibility = other.visibility
            enlarge.setImageResource(if (enlarged) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen)
            enlarge.contentDescription = context.getString(if (enlarged) R.string.dash_shrink else R.string.dash_enlarge)
        }

        /** The driver's apps over the panel, to put one in it; a tap outside the list closes it. */
        fun togglePicker() {
            if (picker.visibility == VISIBLE) {
                picker.visibility = GONE
                return
            }
            fillPicker()
            picker.visibility = VISIBLE
        }

        /** Saved pairs first (a tap opens both, held down it goes), then the driver's apps for this panel. */
        private fun fillPicker() {
            pickerList.removeAllViews()
            val pairs = AppSettings.appsPairs(context).mapNotNull { pair -> AppSettings.appsOfPair(pair)?.let { pair to it } }
                .filter { (_, apps2) -> apps2.first in apps && apps2.second in apps }
            if (pairs.isNotEmpty()) {
                pickerList.addView(heading(R.string.apps_two_pairs))
                pairs.forEach { (pair, two) ->
                    pickerList.addView(row(listOf(two.first, two.second), "${AppDisplayClient.label(context, two.first)} + ${AppDisplayClient.label(context, two.second)}") {
                        picker.visibility = GONE
                        openPair(two.first, two.second)
                    }.apply {
                        setOnLongClickListener {
                            AppSettings.setAppsPairs(context, AppSettings.removePair(AppSettings.appsPairs(context), pair))
                            fillPicker()
                            true
                        }
                    })
                }
                pickerList.addView(label(11f, Glass.MUTED, 600).apply {
                    setText(R.string.apps_two_pair_hold)
                    setPadding(dp(4), 0, dp(4), dp(8))
                })
            }
            val l = leftPanel.app
            val r = rightPanel.app
            if (l != null && r != null && l != r) {
                pickerList.addView(row(emptyList(), "＋  " + context.getString(R.string.apps_two_pair_save)) {
                    AppSettings.setAppsPairs(context, AppSettings.addPair(AppSettings.appsPairs(context), AppSettings.pairOf(l, r)))
                    fillPicker()
                })
            }
            pickerList.addView(heading(R.string.apps_two_pick))
            apps.forEach { pkg ->
                pickerList.addView(row(listOf(pkg), AppDisplayClient.label(context, pkg)) {
                    picker.visibility = GONE
                    open(pkg, slot)
                })
            }
        }

        private fun heading(text: Int) = label(11f, Glass.MUTED, 800).apply {
            this.text = context.getString(text).uppercase(context.resources.configuration.locales[0])
            letterSpacing = 0.12f
            setPadding(dp(4), dp(6), dp(4), dp(8))
        }

        /** One choice: the apps' icons and a name, as a card. */
        private fun row(icons: List<String>, text: String, onClick: () -> Unit) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = CardDrawable(dp(14).toFloat(), dp(1).toFloat())
            isClickable = true
            setOnClickListener { onClick() }
            icons.forEachIndexed { i, pkg ->
                addView(ImageView(context).apply { appIcon(pkg)?.let(::setImageDrawable) },
                    LinearLayout.LayoutParams(dp(30), dp(30)).apply { if (i > 0) marginStart = dp(4) })
            }
            addView(label(15f, Glass.TEXT, 700).apply {
                this.text = text
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (icons.isEmpty()) 0 else dp(12) })
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
        }

        private fun picker(): FrameLayout = FrameLayout(context).apply {
            visibility = GONE
            setBackgroundColor(Glass.alpha(Glass.solid(), 235))
            isClickable = true
            setOnClickListener { visibility = GONE }
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(pickerList)
            }, LayoutParams(dp(300).coerceAtMost(resources.displayMetrics.widthPixels), LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                setMargins(dp(8), dp(8), dp(8), dp(8))
            })
        }
    }

    private fun headerButton(glyph: Int, name: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(glyph)
        imageTintList = ColorStateList.valueOf(Glass.TEXT)
        contentDescription = context.getString(name)
        setPadding(dp(9), dp(9), dp(9), dp(9))
        background = CardDrawable(dp(12).toFloat(), 0f, fill = Glass.alpha(Glass.TEXT, 14))
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(6) }
    }

    // ---- Refresh ----

    private fun refresh() {
        val now = System.currentTimeMillis()
        speedometer.setSpeed(dev.caraalink.car.DriveStats.speedKmh(now))
        date.text = java.text.SimpleDateFormat("EEE d", context.resources.configuration.locales[0]).format(java.util.Date(now))
        val playing = dev.caraalink.connection.ConnectionStateHolder.snapshot.nowPlaying
        val on = playing?.playing == true
        val total = PanelMedia.extras.durationSec
        val at = PanelMedia.positionSec(on)
        play.set(on, if (total != null && at != null && total > 0) at.toFloat() / total else 0f)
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

    private fun appIcon(pkg: String) = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    companion object {
        const val RAIL_DP = 76
        const val HEADER_DP = 52
        const val GRIP_DP = 16
    }
}

/** Play/pause on the rail: the song's progress as a ring in the accent around the button. */
private class PlayRing(context: Context) : View(context) {
    private var playing = false
    private var fraction = 0f
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val pause = context.getDrawable(R.drawable.ic_pause)
    private val play = context.getDrawable(R.drawable.ic_play)

    fun set(playing: Boolean, fraction: Float) {
        if (playing == this.playing && kotlin.math.abs(fraction - this.fraction) < 0.002f) return
        this.playing = playing
        this.fraction = fraction.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val stroke = 3 * d
        box.set(stroke, stroke, width - stroke, height - stroke)
        fill.color = Glass.alpha(Glass.TEXT, 14)
        canvas.drawOval(box, fill)
        ring.strokeWidth = stroke
        ring.color = Glass.alpha(Glass.TEXT, 40)
        canvas.drawArc(box, 0f, 360f, false, ring)
        ring.color = Glass.GREEN
        ring.strokeCap = Paint.Cap.ROUND
        if (fraction > 0f) canvas.drawArc(box, -90f, 360f * fraction, false, ring)
        val icon = (if (playing) pause else play) ?: return
        val s = (20 * d).toInt()
        val l = (width - s) / 2
        val t = (height - s) / 2
        icon.setBounds(l, t, l + s, t + s)
        icon.setTint(Glass.TEXT)
        icon.draw(canvas)
    }
}
