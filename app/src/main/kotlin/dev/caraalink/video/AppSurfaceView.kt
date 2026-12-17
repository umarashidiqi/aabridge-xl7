package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.caraalink.R
import dev.caraalink.appdisplay.AppDisplayClient
import dev.caraalink.appdisplay.IAppDisplay

/**
 * Where a phone app shows on the car: a [SurfaceView] the shell's display ([IAppDisplay]) draws into, with
 * the car's touches handed back to it. The surface goes through [onSurface] (CarDisplay), which ignores a
 * view that has been replaced: its late "gone" would otherwise blank the display under the new one.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class AppSurfaceView(
    context: Context,
    private val service: IAppDisplay,
    private val onSurface: (view: AppSurfaceView, surface: Surface?, width: Int, height: Int, dpi: Int) -> Unit,
    /** Which of the shell's displays: 0 the main app area, 1 the dashboard's small panel. */
    val slot: Int = 0,
) : FrameLayout(context) {

    init {
        setBackgroundColor(Color.BLACK)
        val dpi = context.resources.displayMetrics.densityDpi
        val surface = SurfaceView(context)
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {}
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
                onSurface(this@AppSurfaceView, holder.surface, w, h, dpi)
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                // The apps keep running unseen until the next view brings a surface.
                onSurface(this@AppSurfaceView, null, 0, 0, dpi)
            }
        })
        surface.setOnTouchListener { _, ev ->
            // Already in the surface's own pixels, which are the display's.
            val copy = MotionEvent.obtain(ev)
            runCatching { service.motionIn(slot, copy) }
            copy.recycle()
            true
        }
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }
}

/**
 * The column of round buttons beside a phone app on the car: fixed actions first ([actions]), a line,
 * then the driver's apps with the one on screen outlined. [setCurrent] moves the outline in place.
 */
@SuppressLint("ViewConstructor")
class AppRail(
    context: Context,
    actions: List<Action>,
    apps: List<String>,
    current: String?,
    private val onApp: (String) -> Unit,
) : ScrollView(context) {

    class Action(val glyph: Int, val label: String, val onClick: () -> Unit)

    private val appButtons = HashMap<String, ImageView>()

    init {
        isVerticalScrollBarEnabled = false
        setBackgroundColor(RAIL_BACKGROUND)
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
            actions.forEach { a -> addView(button(null, a.glyph, a.label, false, a.onClick)) }
            if (apps.isNotEmpty()) {
                addView(View(context).apply { setBackgroundColor(Glass.EDGE) },
                    LinearLayout.LayoutParams(dp(40), dp(1)).apply { setMargins(0, dp(6), 0, dp(6)) })
            }
            for (pkg in apps) {
                val icon = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()
                addView(button(icon, R.drawable.ic_apps, AppDisplayClient.label(context, pkg), pkg == current) { onApp(pkg) }
                    .also { appButtons[pkg] = it })
            }
        })
    }

    fun setCurrent(pkg: String) {
        appButtons.forEach { (p, b) -> b.background = background(p == pkg) }
    }

    private fun background(selected: Boolean) =
        CardDrawable(dp(14).toFloat(), dp(if (selected) 2 else 1).toFloat(), edge = if (selected) Glass.GREEN else Glass.EDGE)

    private fun button(icon: android.graphics.drawable.Drawable?, glyph: Int, name: String, selected: Boolean, onClick: () -> Unit) =
        ImageView(context).apply {
            if (icon != null) setImageDrawable(icon) else {
                setImageResource(glyph)
                imageTintList = ColorStateList.valueOf(Glass.TEXT)
            }
            contentDescription = name
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = background(selected)
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { setMargins(0, dp(4), 0, dp(4)) }
        }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    companion object {
        const val WIDTH_DP = 72
        /** The rail's dark night, with a hint of the theme's colour. */
        val RAIL_BACKGROUND: Int get() = Glass.mix(Glass.NIGHT, Glass.GREEN, 0.06f)
    }
}
