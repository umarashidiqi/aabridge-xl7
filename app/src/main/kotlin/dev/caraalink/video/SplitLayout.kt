package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.ViewGroup

/**
 * Two panels side by side with a divider the driver drags on the car screen.
 *
 * Adapted from AA-Bridge-Plus (github.com/IsmanCode/AA-Bridge-Plus, `video/SplitLayout.kt`, GPL-3.0).
 * Child 0 is the left panel, child 1 the right one; [leftRatio] is the left panel's share of the
 * width. The ratio follows the finger live, and [onRatioChanged] fires once on release so the caller
 * saves it only then. [panelMaximized] lets the panel cover the whole screen (YouTube's cinema mode).
 */
@SuppressLint("ViewConstructor")
class SplitLayout(
    context: Context,
    var leftRatio: Float,
    private val minLeft: Float,
    private val maxLeft: Float,
    private val dividerPx: Int,
    /** Which child is the panel that a drag to the screen edge hides: the right one, or the left. */
    private val panelOnRight: Boolean,
    private val onRatioChanged: (Float) -> Unit,
    /** The divider was let go past [COLLAPSE_EDGE] on the panel's side: hide the panel. */
    private val onCollapse: () -> Unit,
) : ViewGroup(context) {

    private var dragging = false
    private var dragStartX = 0f
    private var dragStartRatio = 0f
    /** Where the finger actually is, past the min/max the panels stop at. */
    private var rawRatio = 0f

    /**
     * The panel covers the whole screen and the other child moves off screen at its usual size, so
     * Android Auto's video surface stays alive and comes back as it was.
     */
    var panelMaximized = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
            invalidate()
        }

    private val panelIndex get() = if (panelOnRight) 1 else 0

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1F2A30") }
    private val gripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5EEAD4") }

    init {
        setWillNotDraw(false)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val exactH = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        for (i in 0..1) {
            val (l, r) = childBounds(i, w, dividerPx, leftRatio, panelIndex, panelMaximized)
            getChildAt(i)?.measure(MeasureSpec.makeMeasureSpec(r - l, MeasureSpec.EXACTLY), exactH)
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        for (i in 0..1) {
            val (cl, cr) = childBounds(i, w, dividerPx, leftRatio, panelIndex, panelMaximized)
            getChildAt(i)?.layout(cl, 0, cr, h)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (panelMaximized) return
        val left = leftWidth(width, dividerPx, leftRatio).toFloat()
        canvas.drawRect(left, 0f, left + dividerPx, height.toFloat(), barPaint)
        // A short bright grip in the middle says "drag me" without a label.
        val cx = left + dividerPx / 2f
        val half = dividerPx / 4f
        canvas.drawRoundRect(cx - half, height / 2f - dividerPx * 2, cx + half, height / 2f + dividerPx * 2, half, half, gripPaint)
    }

    /** Takes the gesture only when it starts on the divider (widened so a finger finds it). */
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (panelMaximized) return false
        if (ev.actionMasked != MotionEvent.ACTION_DOWN) return dragging
        val left = leftWidth(width, dividerPx, leftRatio)
        dragging = ev.x >= left - TOUCH_SLOP_PX && ev.x <= left + dividerPx + TOUCH_SLOP_PX
        dragStartX = ev.x
        dragStartRatio = leftRatio
        rawRatio = leftRatio
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!dragging) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                rawRatio = applyDrag(dragStartRatio, ev.x - dragStartX, width, dividerPx)
                leftRatio = rawRatio.coerceIn(minLeft, maxLeft)
                // Dim the panel once letting go would hide it, so the driver sees it coming.
                getChildAt(if (panelOnRight) 1 else 0)?.alpha = if (collapses(rawRatio, panelOnRight)) 0.35f else 1f
                requestLayout()
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                getChildAt(if (panelOnRight) 1 else 0)?.alpha = 1f
                when {
                    ev.actionMasked == MotionEvent.ACTION_UP && collapses(rawRatio, panelOnRight) -> onCollapse()
                    leftRatio != dragStartRatio -> onRatioChanged(leftRatio)
                }
            }
        }
        return true
    }

    companion object {
        private const val TOUCH_SLOP_PX = 24

        /** The panel hides when let go with less than this share of the screen left to it. */
        const val COLLAPSE_EDGE = 0.1f

        /** Whether a divider let go at [rawLeftRatio] hides the panel on the given side. */
        fun collapses(rawLeftRatio: Float, panelOnRight: Boolean): Boolean =
            if (panelOnRight) rawLeftRatio >= 1f - COLLAPSE_EDGE else rawLeftRatio <= COLLAPSE_EDGE

        /** Pixel width of the left panel. Pure, so it is tested without a device. */
        fun leftWidth(totalWidth: Int, dividerPx: Int, ratio: Float): Int =
            ((totalWidth - dividerPx).coerceAtLeast(0) * ratio.coerceIn(0f, 1f)).toInt()

        /**
         * Left and right edges of child [index]. Split, the children sit either side of the divider;
         * with the panel ([panelIndex]) maximized it takes the whole width and the other child keeps
         * its usual width just past the right edge.
         */
        fun childBounds(index: Int, totalWidth: Int, dividerPx: Int, ratio: Float, panelIndex: Int, maximized: Boolean): Pair<Int, Int> {
            val left = leftWidth(totalWidth, dividerPx, ratio)
            val (l, r) = if (index == 0) 0 to left else left + dividerPx to totalWidth.coerceAtLeast(left + dividerPx)
            return when {
                !maximized -> l to r
                index == panelIndex -> 0 to totalWidth
                else -> totalWidth to totalWidth + (r - l)
            }
        }

        /** The left share after a drag of [deltaPx] that started at [startRatio]. */
        fun applyDrag(startRatio: Float, deltaPx: Float, totalWidth: Int, dividerPx: Int): Float =
            (startRatio + deltaPx / (totalWidth - dividerPx).coerceAtLeast(1)).coerceIn(0f, 1f)
    }
}
