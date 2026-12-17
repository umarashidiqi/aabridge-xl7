package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.Surface
import android.view.ViewGroup
import android.widget.LinearLayout
import dev.caraalink.R
import dev.caraalink.appdisplay.IAppDisplay

/**
 * A phone app on the car, over Android Auto (which keeps running underneath): an [AppSurfaceView] and,
 * on the driver's side, an [AppRail] with the way back to Android Auto, Back, and the driver's other apps.
 * The shell's display outlives this window, so a rebuilt window (Android Auto restarting) picks the same
 * apps up again.
 */
class AppCarPresentation(
    context: Context,
    display: Display,
    private val service: IAppDisplay,
    /** The apps on the rail, by package; [current] is highlighted. */
    private val apps: List<String>,
    private val current: String,
    private val onClose: () -> Unit,
    /** Also for [current]: an app that closed itself opens again. */
    private val onSwitch: (String) -> Unit,
    private val onBack: () -> Unit,
    private val onSurface: (view: AppSurfaceView, surface: Surface?, width: Int, height: Int, dpi: Int) -> Unit,
) : Presentation(context, display) {

    lateinit var surfaceView: AppSurfaceView
        private set
    private var rail: AppRail? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        dev.caraalink.LocaleWrap.applyTo(context)
        super.onCreate(savedInstanceState)
        surfaceView = AppSurfaceView(context, service, onSurface)
        val rail = AppRail(
            context,
            listOf(
                AppRail.Action(R.drawable.ic_car, context.getString(R.string.apps_on_car_back), onClose),
                AppRail.Action(R.drawable.ic_arrow_back, context.getString(R.string.car_apps_back_key), onBack),
            ),
            apps, current, onSwitch,
        ).also { rail = it }
        setContentView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(surfaceView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            // Indonesia drives on the left, so the driver sits on the right: the rail goes there.
            addView(rail, LinearLayout.LayoutParams(dp(AppRail.WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT))
        })
    }

    /** Moves the highlight to [pkg] in place: rebuilding the window would drop the display's picture for a moment. */
    fun setCurrent(pkg: String) {
        rail?.setCurrent(pkg)
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}
