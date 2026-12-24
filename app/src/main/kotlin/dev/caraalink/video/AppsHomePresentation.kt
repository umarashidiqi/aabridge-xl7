package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.caraalink.R
import dev.caraalink.appdisplay.IAppDisplay
import dev.caraalink.settings.AppSettings

/**
 * The car without Android Auto (AppSettings.CarMode.APPS): a phone app from the shell's display in the
 * main area, laid out as [layout] says, with AA Bridge's own controls around it.
 */
class AppsHomePresentation(
    context: Context,
    display: Display,
    private val service: IAppDisplay,
    private val layout: AppSettings.AppsLayout,
    private val apps: List<String>,
    private var current: String,
    private val actions: Actions,
    /** The dashboard's small panel app (the navigation app unless the driver picked another); null: none. */
    private val sideApp: String?,
    /** Through CarDisplay, which ignores a replaced view's late "surface gone". */
    private val onSurface: (view: AppSurfaceView, surface: Surface?, width: Int, height: Int, dpi: Int) -> Unit,
    /** Builds this screen again (the panel hidden or brought back); the app keeps running meanwhile. */
    private val onRebuild: () -> Unit = {},
) : Presentation(context, display) {

    /** What the controls do; CarSession routes them so the driving guard sees every switch. */
    class Actions(
        val onApp: (String) -> Unit,
        val onHome: () -> Unit,
        val onBack: () -> Unit,
        val onAndroidAuto: () -> Unit,
        val onNextLayout: () -> Unit,
        /** [pkg] in the dashboard's small panel (a dock tile held down, or the panel showing its app). */
        val onSideApp: (pkg: String) -> Unit = {},
        /** Close the app in the main area and open it again, for one that hangs or stays black. */
        val onReload: () -> Unit = {},
        /** Turn-by-turn to a saved address (Home, Work) in the navigation app. */
        val onNavigate: (address: String) -> Unit = {},
        /** The same as [onReload] for the second app (the two-app layout's right panel, slot 1). */
        val onReloadSide: () -> Unit = {},
        /** Back in the app on display [slot] (the two-app layout's panel last touched). */
        val onBackIn: (slot: Int) -> Unit = { onBack() },
    )

    lateinit var surfaceView: AppSurfaceView
        private set
    /** The second app's view (the shell's second display): the dashboard's small panel or the two-app layout's right one. */
    var sideSurface: AppSurfaceView? = null
        private set
    private var rail: AppRail? = null
    private var dashboard: DashboardLayout? = null
    private var two: TwoPanelLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        dev.caraalink.LocaleWrap.applyTo(context)
        super.onCreate(savedInstanceState)
        surfaceView = AppSurfaceView(context, service, onSurface)
        root = FrameLayout(context)
        root.addView(when (layout) {
            AppSettings.AppsLayout.PANEL -> panel()
            AppSettings.AppsLayout.DASHBOARD -> {
                val side = AppSurfaceView(context, service, onSurface, slot = 1).also { sideSurface = it }
                DashboardLayout(context, surfaceView, apps, current, actions, side, sideApp).also { dashboard = it }
            }
            AppSettings.AppsLayout.TWO -> {
                val side = AppSurfaceView(context, service, onSurface, slot = 1).also { sideSurface = it }
                TwoPanelLayout(context, surfaceView, side, apps, current, sideApp, actions).also { two = it }
            }
            AppSettings.AppsLayout.FULL -> full()
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
    }

    private lateinit var root: FrameLayout
    private var fullscreen: View? = null

    // ---- The app's own full screen (YouTube's ⛶) across the whole car screen ----

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var watching = false
    private var immersive = false
    /** The driver asked for the layout back: stays so until the app leaves its full screen. */
    private var keepLayout = false
    private var appHome: Triple<ViewGroup, Int, ViewGroup.LayoutParams>? = null
    private var exitButton: View? = null

    override fun onStart() {
        super.onStart()
        watching = true
        // Asks the shell about once a second whether the app has hidden its system bars.
        Thread({
            while (watching) {
                val on = try {
                    service.immersiveIn(0)
                } catch (_: android.os.DeadObjectException) {
                    // The shell service is gone (CarSession takes the screen down); asking on only floods the log.
                    break
                } catch (_: Exception) {
                    false
                }
                main.post { setImmersive(on) }
                try { Thread.sleep(WATCH_MS) } catch (_: InterruptedException) { break }
            }
        }, "app-fullscreen").apply { isDaemon = true }.start()
    }

    override fun onStop() {
        watching = false
        super.onStop()
    }

    /**
     * The app went full screen inside its area: lift it over the whole car screen, AA Bridge's own
     * controls hidden, until it comes back out, or the driver taps the small button in the corner. YouTube
     * hides its bars on the whole watch page in landscape, not only behind its ⛶, so that page goes full
     * screen too. Not while the dashboard plays a phone video in its place.
     */
    private fun setImmersive(on: Boolean) {
        if (!on) keepLayout = false
        if (on && keepLayout) return
        if (on == immersive || !watching) return
        val app = surfaceView
        val layoutView = root.getChildAt(0) ?: return
        if (on) {
            if (app.visibility != View.VISIBLE) return
            val parent = app.parent as? ViewGroup ?: return
            appHome = Triple(parent, parent.indexOfChild(app), app.layoutParams)
            parent.removeView(app)
            layoutView.visibility = View.INVISIBLE
            root.addView(app, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            exitButton = layoutButton().also {
                root.addView(it, FrameLayout.LayoutParams(dp(40), dp(40), android.view.Gravity.TOP or android.view.Gravity.START).apply {
                    setMargins(dp(8), dp(8), 0, 0)
                })
            }
        } else {
            val (parent, index, params) = appHome ?: return
            exitButton?.let { root.removeView(it) }
            exitButton = null
            root.removeView(app)
            parent.addView(app, index.coerceAtMost(parent.childCount), params)
            layoutView.visibility = View.VISIBLE
            appHome = null
        }
        immersive = on
    }

    /** The controls without the driver's apps, for layouts where the panel's dock switches them. */
    private fun controls() = listOf(
        AppRail.Action(R.drawable.ic_home, context.getString(R.string.apps_home), actions.onHome),
        AppRail.Action(R.drawable.ic_arrow_back, context.getString(R.string.car_apps_back_key), actions.onBack),
        AppRail.Action(R.drawable.ic_layout, context.getString(R.string.apps_layout_next), actions.onNextLayout),
        AppRail.Action(R.drawable.ic_car, context.getString(R.string.mode_aa), actions.onAndroidAuto),
    )

    /**
     * The app beside AA Bridge's panel, split as in the Android Auto mode (same share, side and hidden-panel
     * tab); a slim rail on the app's outer edge, and the panel's dock switches apps.
     */
    private fun panel(): View {
        val mainOnRight = AppSettings.splitMode(context) == AppSettings.SplitMode.AA_RIGHT
        val rail = AppRail(context, controls(), emptyList(), null) {}
        val main = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            val railParams = LinearLayout.LayoutParams(dp(AppRail.WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT)
            val appParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            if (mainOnRight) {
                addView(surfaceView, appParams)
                addView(rail, railParams)
            } else {
                addView(rail, railParams)
                addView(surfaceView, appParams)
            }
        }
        val hidden = AppSettings.appsPanelHidden(context)
        return CarSplit.build(
            context, main,
            splitRatio = AppSettings.appsSplitRatio(context),
            mainOnRight = mainOnRight,
            hiddenPanelEdge = if (!hidden) 0 else if (mainOnRight) -1 else 1,
            onRatioChanged = { AppSettings.setSplitRatio(context, it) },
            onCollapse = {
                AppSettings.setSplitCollapsed(context, true)
                onRebuild()
            },
            onExpand = {
                AppSettings.setSplitCollapsed(context, false)
                onRebuild()
            },
            onFullscreen = ::showFullscreen,
        )
    }

    /** A web video from the panel going full screen covers the whole car screen, with a ✕. */
    private fun showFullscreen(video: View?, exit: () -> Unit) {
        fullscreen?.let { root.removeView(it) }
        fullscreen = null
        if (video == null) return
        fullscreen = FrameLayout(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(android.widget.TextView(context).apply {
                text = "✕"
                textSize = 24f
                setTextColor(android.graphics.Color.WHITE)
                gravity = android.view.Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.argb(170, 0, 0, 0)); cornerRadius = dp(28).toFloat()
                }
                isClickable = true
                setOnClickListener { exit() }
            }, FrameLayout.LayoutParams(dp(56), dp(56), android.view.Gravity.TOP or android.view.Gravity.END).apply { setMargins(dp(16), dp(16), dp(16), dp(16)) })
        }
        root.addView(fullscreen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** The app across the screen, with the rail on the driver's side. */
    private fun full(): View {
        val rail = AppRail(context, controls(), apps, current, actions.onApp).also { rail = it }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(surfaceView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            addView(rail, LinearLayout.LayoutParams(dp(AppRail.WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    /** The app now in the main area, outlined on the rail or dock without rebuilding anything. */
    fun setCurrent(pkg: String) {
        current = pkg
        rail?.setCurrent(pkg)
        dashboard?.setCurrent(pkg)
        two?.setCurrent(pkg)
    }

    /** The app now in the dashboard's small panel. */
    fun setSideApp(pkg: String) {
        dashboard?.setSideApp(pkg)
        two?.setSideApp(pkg)
    }

    /** A faint round button over the full-screen app: the layout back, the app kept as it is. */
    private fun layoutButton() = android.widget.ImageView(context).apply {
        setImageResource(R.drawable.ic_fullscreen_exit)
        imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
        setPadding(dp(9), dp(9), dp(9), dp(9))
        alpha = 0.75f
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(android.graphics.Color.argb(150, 0, 0, 0))
            shape = android.graphics.drawable.GradientDrawable.OVAL
        }
        contentDescription = context.getString(R.string.dash_shrink)
        isClickable = true
        setOnClickListener {
            setImmersive(false)
            keepLayout = true
        }
    }

    private companion object {
        const val WATCH_MS = 800L
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}
