package dev.caraalink.video

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Car-side view for a live Android Auto session: the decoded video,
 * letterboxed to its real resolution, with touches forwarded live
 * (down/move/up) rather than replayed as a synthesized stroke -- AA expects
 * real-time touch, not a single gesture like phone mirroring does.
 */
class AaCarPresentation(
    context: Context,
    display: Display,
    private val videoWidth: Int,
    private val videoHeight: Int,
    /**
     * What we told AA to pad the frame with (see AaServiceDiscovery's
     * autoMargin()) -- confirmed from mrmees/open-android-auto's own docs
     * (docs/video-resolution.md, GPL-3.0, facts only): the phone renders
     * its UI into a CENTERED sub-region of the frame and fills the margin
     * itself with black, and the head unit is expected to crop that black
     * out, not just scale the whole (content+black) frame to fit. We were
     * doing the latter -- scaling the full frame shrinks the actual
     * content more than necessary, which is the "could be sized bigger"
     * extra black space reported live. Zero when autoCrop/margins aren't
     * in use (e.g. FILL mode, which sends no margin at all).
     */
    private val widthMargin: Int = 0,
    private val heightMargin: Int = 0,
    private val onSurface: (Surface?) -> Unit,
    private val onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
    /** Android Auto's share of the screen width beside [SidePanel]; 0 is full screen, as before. */
    private val splitRatio: Float = 0f,
    /** Split mode puts Android Auto on the right and the panel on the left. */
    private val aaOnRight: Boolean = false,
    /** The driver let go of the divider: Android Auto's new share, to be saved. */
    private val onSplitRatioChanged: (Float) -> Unit = {},
    /** The driver dragged the panel off the screen edge. */
    private val onSplitCollapse: () -> Unit = {},
    /** The panel is hidden: a tab on this edge brings it back. 0 none, -1 left edge, 1 right edge. */
    private val hiddenPanelEdge: Int = 0,
    private val onSplitExpand: () -> Unit = {},
) : Presentation(context, display) {

    private var surface: Surface? = null
    private lateinit var root: FrameLayout
    private var fullscreen: View? = null
    private val touchLogger = dev.caraalink.diagnostics.DiagnosticLogger(context, "aa-touch")

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
        val area = FrameLayout(context)
        val texture = TextureView(context)
        // The handshake can take a while; say so until the first frame lands instead of showing black.
        val starting = TextView(context).apply {
            setText(dev.caraalink.R.string.car_starting)
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                st.setDefaultBufferSize(videoWidth, videoHeight)
                surface = Surface(st).also(onSurface)
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                onSurface(null)
                surface?.release()
                surface = null
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                if (starting.visibility != View.GONE) starting.visibility = View.GONE
            }
        }
        // Multi-touch (pinch/rotate): AA's TouchEvent.touch_location is a
        // repeated field (confirmed from mrmees/open-android-auto's
        // docs/protocol-reference.md, GPL-3.0, field numbers only) -- every
        // currently-down finger goes in one message, with actionIndex saying
        // which one triggered this particular down/up/move.
        var lastMoveAt = 0L
        texture.setOnTouchListener { v, ev ->
            val action = when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> 0
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> 1
                MotionEvent.ACTION_MOVE -> {
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastMoveAt < 30) return@setOnTouchListener true
                    lastMoveAt = now
                    2
                }
                else -> return@setOnTouchListener true
            }
            // AA expects touch already remapped into the CONTENT region's
            // own coordinate space (0..contentWidth, 0..contentHeight), not
            // the full frame -- confirmed from mrmees/open-android-auto's
            // docs/video-resolution.md (GPL-3.0, facts only): "Touches in
            // the content region map to full AA coordinate space
            // (0-remoteWidth x 0-remoteHeight)", remoteWidth/Height being
            // the content dimensions, margins split evenly. We were sending
            // full-FRAME coordinates (margin baked in) unchanged -- off by
            // exactly half the margin on whichever axis has one, which is
            // exactly the "touch registers lower" symptom (half of a 360px
            // heightMargin = 180px low).
            val contentWidth = (videoWidth - widthMargin).coerceAtLeast(1)
            val contentHeight = (videoHeight - heightMargin).coerceAtLeast(1)
            val pointers = (0 until ev.pointerCount).map { i ->
                val fullX = (ev.getX(i) / v.width * videoWidth).toInt()
                val fullY = (ev.getY(i) / v.height * videoHeight).toInt()
                val x = (fullX - widthMargin / 2).coerceIn(0, contentWidth - 1)
                val y = (fullY - heightMargin / 2).coerceIn(0, contentHeight - 1)
                Triple(x, y, ev.getPointerId(i))
            }
            // Owner reports touch registering lower than where they press,
            // for AA specifically -- the render/crop math checks out on
            // paper (touch and render use the identical scale+offset), so
            // rather than guess again, log the actual numbers: raw view
            // coords, view size, and the resulting video-pixel coords. Next
            // capture, compare the logged (x,y) for a tap on a known AA
            // button against that button's real on-screen position.
            if (action == 0) {
                touchLogger.log("DOWN rawX=${ev.getX(0)} rawY=${ev.getY(0)} viewW=${v.width} viewH=${v.height} " +
                    "videoW=$videoWidth videoH=$videoHeight widthMargin=$widthMargin heightMargin=$heightMargin " +
                    "-> mappedX=${pointers[0].first} mappedY=${pointers[0].second}")
            }
            onTouch(pointers, ev.actionIndex, action)
            true
        }
        area.clipChildren = true
        area.addView(texture, FrameLayout.LayoutParams(0, 0, Gravity.CENTER))
        area.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val aw = r - l
            val ah = b - t
            if (aw <= 0 || ah <= 0) return@addOnLayoutChangeListener
            // AA has no resolution matching CarbitLink's 2.67:1 panel (confirmed:
            // the car reports 1920x720, AA only offers 16:9-family sizes), so one
            // of these two tradeoffs is unavoidable. FIT (min) letterboxes/
            // pillarboxes with nothing cropped; FILL (max) covers the whole
            // panel and relies on `area.clipChildren` to cut off the overflow.
            // With a margin in use, the real content region is smaller than
            // the full frame -- scale against THAT so the content (not the
            // content-plus-AA's-own-black-padding) fills the available
            // space; the margin portion then extends past the screen edge
            // and gets clipped by area.clipChildren, cropping the black out
            // exactly as the protocol doc describes.
            val contentWidth = (videoWidth - widthMargin).coerceAtLeast(1)
            val contentHeight = (videoHeight - heightMargin).coerceAtLeast(1)
            val scale = if (dev.caraalink.settings.AppSettings.aaFillMode(context) == dev.caraalink.settings.AppSettings.AaFillMode.FILL) {
                maxOf(aw.toFloat() / contentWidth, ah.toFloat() / contentHeight)
            } else {
                minOf(aw.toFloat() / contentWidth, ah.toFloat() / contentHeight)
            }
            val w = (videoWidth * scale).toInt()
            val h = (videoHeight * scale).toInt()
            val lp = texture.layoutParams as FrameLayout.LayoutParams
            if (lp.width != w || lp.height != h) {
                lp.width = w
                lp.height = h
                texture.post { texture.layoutParams = lp }
            }
        }
        val aaPanel = FrameLayout(context)
        aaPanel.addView(area, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        aaPanel.addView(starting, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(splitOrFull(aaPanel), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dev.caraalink.diagnostics.PerfStats.attachHud(context, root)
        setContentView(root)
    }

    /**
     * [aaPanel] alone, or beside a [SidePanel] with a divider. Moving the divider only re-lays out
     * [aaPanel]; `area`'s layout listener then rescales the video to it, touch mapping included.
     */
    private fun splitOrFull(aaPanel: View): View {
        if (splitRatio <= 0f) {
            if (hiddenPanelEdge == 0) return aaPanel
            return FrameLayout(context).apply {
                addView(aaPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                addView(panelTab(), FrameLayout.LayoutParams(dp(28), dp(96),
                    Gravity.CENTER_VERTICAL or if (hiddenPanelEdge < 0) Gravity.START else Gravity.END))
            }
        }
        val min = dev.caraalink.settings.AppSettings.MIN_SPLIT_RATIO
        val max = dev.caraalink.settings.AppSettings.MAX_SPLIT_RATIO
        // SplitLayout's ratio is its left child's share; with AA on the right that is the panel's.
        return SplitLayout(
            context,
            leftRatio = if (aaOnRight) 1f - splitRatio else splitRatio,
            minLeft = if (aaOnRight) 1f - max else min,
            maxLeft = if (aaOnRight) 1f - min else max,
            dividerPx = dp(16),
            panelOnRight = !aaOnRight,
            onRatioChanged = { left -> onSplitRatioChanged(if (aaOnRight) 1f - left else left) },
            onCollapse = onSplitCollapse,
        ).apply {
            val split = this
            val panel = SidePanel(context, onCinema = { split.panelMaximized = it }, onFullscreen = ::showFullscreen)
            addView(if (aaOnRight) panel else aaPanel)
            addView(if (aaOnRight) aaPanel else panel)
        }
    }

    /** A small half-round tab on the screen edge where the hidden panel was; a tap brings it back. */
    private fun panelTab() = TextView(context).apply {
        val onLeft = hiddenPanelEdge < 0
        text = if (onLeft) "›" else "‹"
        textSize = 22f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        val r = dp(48).toFloat()
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.argb(200, 13, 148, 136))
            cornerRadii = if (onLeft) floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f) else floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        }
        isClickable = true
        setOnClickListener { onSplitExpand() }
    }

    /** A web video going full screen covers the whole car screen, Android Auto included, with a ✕. */
    private fun showFullscreen(video: View?, exit: () -> Unit) {
        fullscreen?.let { root.removeView(it) }
        fullscreen = null
        if (video == null) return
        fullscreen = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(TextView(context).apply {
                text = "✕"
                textSize = 24f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.argb(170, 0, 0, 0)); cornerRadius = dp(28).toFloat()
                }
                isClickable = true
                setOnClickListener { exit() }
            }, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP or Gravity.END).apply { setMargins(dp(16), dp(16), dp(16), dp(16)) })
        }
        root.addView(fullscreen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()
}
