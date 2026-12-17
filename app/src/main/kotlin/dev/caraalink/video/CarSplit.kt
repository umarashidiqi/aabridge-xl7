package dev.caraalink.video

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import dev.caraalink.settings.AppSettings

/**
 * The car screen split between a main view (Android Auto, or a phone app without it) and [SidePanel],
 * with the divider, the saved share and side, and the tab that brings a hidden panel back. Shared so
 * both modes split the screen the same way.
 */
object CarSplit {

    /**
     * [main] alone, beside a [SidePanel] with a divider, or alone with a tab where the hidden panel was.
     * [splitRatio] is the main view's share (0: no panel); [mainOnRight] puts it on the right.
     * [hiddenPanelEdge]: 0 none, -1 left edge, 1 right edge.
     */
    fun build(
        context: Context,
        main: View,
        splitRatio: Float,
        mainOnRight: Boolean,
        hiddenPanelEdge: Int,
        onRatioChanged: (Float) -> Unit,
        onCollapse: () -> Unit,
        onExpand: () -> Unit,
        onFullscreen: (view: View?, exit: () -> Unit) -> Unit,
    ): View {
        if (splitRatio <= 0f) {
            if (hiddenPanelEdge == 0) return main
            return FrameLayout(context).apply {
                addView(main, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                addView(panelTab(context, hiddenPanelEdge < 0, onExpand), FrameLayout.LayoutParams(dp(context, 28), dp(context, 96),
                    Gravity.CENTER_VERTICAL or if (hiddenPanelEdge < 0) Gravity.START else Gravity.END))
            }
        }
        val min = AppSettings.MIN_SPLIT_RATIO
        val max = AppSettings.MAX_SPLIT_RATIO
        // SplitLayout's ratio is its left child's share; with the main view on the right that is the panel's.
        return SplitLayout(
            context,
            leftRatio = if (mainOnRight) 1f - splitRatio else splitRatio,
            minLeft = if (mainOnRight) 1f - max else min,
            maxLeft = if (mainOnRight) 1f - min else max,
            dividerPx = dp(context, 16),
            panelOnRight = !mainOnRight,
            onRatioChanged = { left -> onRatioChanged(if (mainOnRight) 1f - left else left) },
            onCollapse = onCollapse,
        ).apply {
            val split = this
            val panel = SidePanel(context, onCinema = { split.panelMaximized = it }, onFullscreen = onFullscreen)
            addView(if (mainOnRight) panel else main)
            addView(if (mainOnRight) main else panel)
        }
    }

    /** A small half-round tab on the screen edge where the hidden panel was; a tap brings it back. */
    private fun panelTab(context: Context, onLeft: Boolean, onExpand: () -> Unit) = TextView(context).apply {
        text = if (onLeft) "›" else "‹"
        textSize = 22f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        val r = dp(context, 48).toFloat()
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.argb(200, 13, 148, 136))
            cornerRadii = if (onLeft) floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f) else floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        }
        isClickable = true
        setOnClickListener { onExpand() }
    }

    /** Where the hidden panel's tab goes, from the saved split: 0 none, -1 left edge, 1 right edge. */
    fun hiddenPanelEdge(context: Context): Int = when {
        !AppSettings.splitCollapsed(context) -> 0
        AppSettings.splitMode(context) == AppSettings.SplitMode.AA_RIGHT -> -1
        else -> 1
    }

    private fun dp(context: Context, v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}
