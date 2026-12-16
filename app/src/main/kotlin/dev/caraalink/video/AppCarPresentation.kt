package dev.caraalink.video

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import dev.caraalink.R
import dev.caraalink.appdisplay.IAppDisplay

/**
 * A phone app on the car, over Android Auto (which keeps running underneath): the shell's display
 * ([IAppDisplay]) draws into a [SurfaceView], and a rail on the driver's side holds the way back to
 * Android Auto, Back, and the driver's other apps. The display outlives this window, so a rebuilt
 * window (Android Auto restarting) picks the same apps up again.
 */
class AppCarPresentation(
    context: Context,
    display: Display,
    private val service: IAppDisplay,
    /** The apps on the rail, by package; [current] is highlighted. */
    private val apps: List<String>,
    private val current: String,
    private val onClose: () -> Unit,
    private val onSwitch: (String) -> Unit,
) : Presentation(context, display) {

    private val logger = dev.caraalink.diagnostics.DiagnosticLogger(context, "app-display")

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dpi = context.resources.displayMetrics.densityDpi
        val surface = SurfaceView(context)
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {}
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
                runCatching { service.setSurface(holder.surface, w, h, dpi) }.onFailure { logger.log("surface: $it") }
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                // The apps keep running unseen until the next window brings a surface.
                runCatching { service.setSurface(null as Surface?, 0, 0, dpi) }
            }
        })
        surface.setOnTouchListener { _, ev ->
            // Already in the surface's own pixels, which are the display's.
            val copy = MotionEvent.obtain(ev)
            runCatching { service.motion(copy) }
            copy.recycle()
            true
        }
        val rail = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
            addView(railButton(null, R.drawable.ic_car, context.getString(R.string.apps_on_car_back), false) { onClose() })
            addView(railButton(null, R.drawable.ic_arrow_back, context.getString(R.string.car_apps_back_key), false) {
                runCatching { service.key(android.view.KeyEvent.KEYCODE_BACK) }
            })
            addView(View(context).apply { setBackgroundColor(Glass.EDGE) },
                LinearLayout.LayoutParams(dp(40), dp(1)).apply { setMargins(0, dp(6), 0, dp(6)) })
            for (pkg in apps) {
                val icon = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()
                addView(railButton(icon, R.drawable.ic_apps, dev.caraalink.appdisplay.AppDisplayClient.label(context, pkg), pkg == current) {
                    if (pkg != current) onSwitch(pkg)
                })
            }
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.BLACK)
            addView(surface, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            // Indonesia drives on the left, so the driver sits on the right: the rail goes there.
            addView(android.widget.ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                setBackgroundColor(Color.parseColor("#14111F"))
                addView(rail)
            }, LinearLayout.LayoutParams(dp(RAIL_DP), ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(root)
    }

    private fun railButton(icon: android.graphics.drawable.Drawable?, glyph: Int, name: String, selected: Boolean, onClick: () -> Unit) =
        ImageView(context).apply {
            if (icon != null) setImageDrawable(icon) else {
                setImageResource(glyph)
                imageTintList = ColorStateList.valueOf(Glass.TEXT)
            }
            contentDescription = name
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = CardDrawable(dp(14).toFloat(), dp(if (selected) 2 else 1).toFloat(), edge = if (selected) Glass.GREEN else Glass.EDGE)
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { setMargins(0, dp(4), 0, dp(4)) }
        }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    companion object {
        const val RAIL_DP = 72
    }
}
