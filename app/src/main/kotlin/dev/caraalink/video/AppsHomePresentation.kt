package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.Surface
import android.view.View
import android.view.ViewGroup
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
    /** Through CarDisplay, which ignores a replaced view's late "surface gone". */
    private val onSurface: (view: AppSurfaceView, surface: Surface?, width: Int, height: Int, dpi: Int) -> Unit,
) : Presentation(context, display) {

    /** What the controls do; CarSession routes them so the driving guard sees every switch. */
    class Actions(
        val onApp: (String) -> Unit,
        val onHome: () -> Unit,
        val onBack: () -> Unit,
        val onAndroidAuto: () -> Unit,
        val onNextLayout: () -> Unit,
    )

    lateinit var surfaceView: AppSurfaceView
        private set
    private var rail: AppRail? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        surfaceView = AppSurfaceView(context, service, onSurface)
        setContentView(full())
    }

    /** The app across the screen, with the rail on the driver's side. */
    private fun full(): View {
        val rail = AppRail(
            context,
            listOf(
                AppRail.Action(R.drawable.ic_home, context.getString(R.string.apps_home), actions.onHome),
                AppRail.Action(R.drawable.ic_arrow_back, context.getString(R.string.car_apps_back_key), actions.onBack),
                AppRail.Action(R.drawable.ic_layout, context.getString(R.string.apps_layout_next), actions.onNextLayout),
                AppRail.Action(R.drawable.ic_car, context.getString(R.string.mode_aa), actions.onAndroidAuto),
            ),
            apps, current, actions.onApp,
        ).also { rail = it }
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
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}
