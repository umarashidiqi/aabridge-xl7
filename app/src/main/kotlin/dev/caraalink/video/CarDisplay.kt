package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.graphics.PixelFormat
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import dev.caraalink.diagnostics.DiagnosticLogger
import android.view.MotionEvent
import android.view.Surface
import android.view.WindowManager

/**
 * Owns what the car sees. One private virtual display (never seen by DeX)
 * renders into the encoder's surface and shows Android Auto or a status screen.
 * All work happens on the main thread.
 */
class CarDisplay(
    private val context: Context,
    private val onOpenAa: () -> Unit,
) {
    enum class Mode { STATUS, AA, APPS }

    private val main = Handler(Looper.getMainLooper())
    private val logger = DiagnosticLogger(context, "car-display")

    /**
     * A theme picked on the phone redraws the car's own screens at once. Not Android Auto's: rebuilding
     * that window would tear the surface Android Auto streams into; it takes the colour on its next build.
     */
    private val themeListener: () -> Unit = {
        main.post { if (mode == Mode.APPS || mode == Mode.STATUS) showCurrent() }
    }

    init {
        dev.caraalink.ui.theme.AccentPalette.addListener(themeListener)
    }
    private var carDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    @Volatile var mode = Mode.STATUS
        private set
    /** Last status screen shown; stays put while Android Auto is on screen. */
    @Volatile var screen = CarScreen.STARTING
        private set
    private var touchDownAt = 0L

    private var encoderSurface: Surface? = null
    private var encoderSize = 0 to 0
    /** The phone's own screen, mirrored into the encoder while [phoneMirror] is set. */
    private var phoneMirror: VirtualDisplay? = null
    /**
     * Takes our own display's frames while the phone screen is on the car. A display without a
     * surface turns off and takes Android Auto's surface with it; this keeps AA running unseen,
     * so going back to it is instant.
     */
    private var sink: ImageReader? = null
    @Volatile var showingPhone = false
        private set
    /** Shell display the driver's phone apps run on (appdisplay/), shown in [appWindow] over everything else. */
    private var appDisplay: dev.caraalink.appdisplay.IAppDisplay? = null
    private var appDisplayId = -1
    private var appWindow: AppCarPresentation? = null
    private var appWindowArgs: (() -> AppCarPresentation)? = null
    /** The rail's way back to Android Auto, also taken when Back closes the last app. */
    private var appOnClose: (() -> Unit)? = null
    @Volatile var showingApp = false
        private set
    /** The APPS mode's screen (no Android Auto), rebuilt by [showCurrent] like any other. */
    private var appsHomeArgs: (() -> AppsHomePresentation)? = null
    private var appsHomeLayout: dev.caraalink.settings.AppSettings.AppsLayout? = null

    private fun dpiFor(w: Int, h: Int) = (minOf(w, h) / 720f * 213).toInt().coerceIn(120, 320)

    /** Point the car display at a (new) encoder surface of [w]x[h]. */
    fun attach(surface: Surface, w: Int, h: Int) = main.post {
        val dpi = dpiFor(w, h)
        encoderSurface = surface
        encoderSize = w to h
        val mirror = phoneMirror
        if (mirror != null) {
            mirror.resize(w, h, dpi)
            mirror.surface = surface
        }
        val target = if (mirror != null) newSink(w, h) else surface
        val existing = carDisplay
        if (existing == null) {
            val dm = context.getSystemService(DisplayManager::class.java)
            carDisplay = dm.createVirtualDisplay("CarAALink", w, h, dpi, target, 0)
            if (carDisplay == null) logger.log("createVirtualDisplay returned null -- the car gets no picture")
        } else {
            existing.resize(w, h, dpi)
            existing.surface = target
        }
        showCurrent()
    }

    private fun newSink(w: Int, h: Int): Surface {
        sink?.close()
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.close() }, main)
        sink = reader
        return reader.surface
    }

    /** Puts the phone's screen on the car. Android Auto keeps running behind it. */
    fun showPhone(projection: MediaProjection) = main.post {
        val surface = encoderSurface
        if (surface == null || phoneMirror != null) return@post
        val (w, h) = encoderSize
        // A surface takes one producer. Our own display lets go of the encoder first: Android 16
        // connects the mirror the moment it is created, and refused it ("already connected") while
        // ours still held the surface, so the car froze on its last frame.
        carDisplay?.surface = newSink(w, h)
        phoneMirror = runCatching {
            projection.createVirtualDisplay(
                "CarAALink-phone", w, h, dpiFor(w, h),
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, main,
            )
        }.onFailure { logger.log("phone mirror failed: $it") }.getOrNull()
        if (phoneMirror == null) {
            carDisplay?.surface = surface
            sink?.close()
            sink = null
            return@post
        }
        showingPhone = true
        logger.log("phone screen on the car at ${w}x$h")
    }

    /** Back to Android Auto (or the status screen) after [showPhone]. */
    fun hidePhone() = main.post {
        val mirror = phoneMirror ?: return@post
        phoneMirror = null
        showingPhone = false
        mirror.release()
        carDisplay?.surface = encoderSurface
        sink?.close()
        sink = null
        presentation?.window?.decorView?.invalidate()
        logger.log("phone screen off the car")
    }

    /**
     * Puts the phone app [pkg] on the car, in a window over Android Auto (which keeps running) on a
     * display the shell owns, so the phone's own screen stays free. The rail beside it offers [apps],
     * Back and [onClose]. [onShown] gets the display id to open [pkg] on, or -1.
     */
    fun showApp(
        service: dev.caraalink.appdisplay.IAppDisplay,
        pkg: String,
        apps: List<String>,
        onClose: () -> Unit,
        onSwitch: (String) -> Unit,
        onShown: (Int) -> Unit,
    ) = main.post {
        val display = carDisplay?.display
        if (display == null || phoneMirror != null || !ensureAppDisplay(service)) return@post onShown(-1)
        appOnClose = onClose
        appWindowArgs = {
            AppCarPresentation(
                context, display, service, apps, pkg, onClose, onSwitch,
                onBack = { appBack() },
                onSurface = ::onAppSurface,
            )
        }
        // Switching apps keeps the window: a new one blanked the display when the old one's surface went late.
        appWindow?.setCurrent(pkg) ?: showAppWindow()
        showingApp = true
        onShown(appDisplayId)
    }

    /**
     * The car without Android Auto: [pkg] in the main area of [layout], AA Bridge's controls around it.
     * Switching apps or coming back to the same layout keeps the screen; a new layout rebuilds it.
     * [onShown] gets the display id to open [pkg] on, or -1.
     */
    fun showAppsHome(
        service: dev.caraalink.appdisplay.IAppDisplay,
        layout: dev.caraalink.settings.AppSettings.AppsLayout,
        pkg: String,
        apps: List<String>,
        actions: AppsHomePresentation.Actions,
        sideApp: String?,
        onShown: (Int) -> Unit,
    ) = main.post {
        val display = carDisplay?.display
        if (display == null || phoneMirror != null || !ensureAppDisplay(service)) return@post onShown(-1)
        // Back that empties the display opens the home app again rather than leaving a black screen.
        appOnClose = actions.onHome
        appsHomeArgs = {
            AppsHomePresentation(context, display, service, layout, apps, pkg, actions, sideApp, ::onAppSurface,
                onRebuild = { main.post { if (mode == Mode.APPS) showCurrent() } })
        }
        val home = presentation as? AppsHomePresentation
        if (mode == Mode.APPS && home != null && appsHomeLayout == layout) {
            home.setCurrent(pkg)
        } else {
            appsHomeLayout = layout
            mode = Mode.APPS
            showCurrent()
        }
        onShown(appDisplayId)
    }

    /** Out of the APPS mode (to Android Auto or the phone screen): its apps close with the display. */
    fun leaveAppsHome() = main.post {
        if (appsHomeArgs == null) return@post
        appsHomeArgs = null
        appsHomeLayout = null
        if (mode == Mode.APPS) {
            mode = Mode.STATUS
            showCurrent()
        }
        releaseAppDisplay()
    }

    val showingAppsHome: Boolean get() = appsHomeArgs != null

    /** The shell's display the apps run on, made once and shared by the overlay and the APPS mode. */
    private fun ensureAppDisplay(service: dev.caraalink.appdisplay.IAppDisplay): Boolean {
        if (appDisplay != null) return true
        val (w, h) = encoderSize
        // Sized for the surface it is shown in, which resizes it once laid out.
        val id = runCatching { service.create(null, w, h, dpiFor(w, h)) }
            .onFailure { logger.log("app display failed: $it") }.getOrDefault(-1)
        if (id < 0) return false
        appDisplay = service
        appDisplayId = id
        logger.log("app display $id made")
        return true
    }

    /** The view whose surface the shell's display draws into now: the overlay's, else the APPS screen's. */
    private fun currentAppSurface(): AppSurfaceView? =
        appWindow?.surfaceView ?: (presentation as? AppsHomePresentation)?.surfaceView

    /** The dashboard's small panel: a second shell display (slot 1), made when the panel first shows an app. */
    private var sideDisplayId = -1
    /** The small panel's latest surface, kept for when its display is made after the view got one. */
    private var sideSurface: SideSurface? = null
    private class SideSurface(val surface: Surface, val w: Int, val h: Int, val dpi: Int)

    /**
     * [pkg] in the dashboard's small panel. [onShown] gets its display id to open it on, or -1 when the
     * dashboard is not on the car (another layout, Android Auto).
     */
    fun showSideApp(service: dev.caraalink.appdisplay.IAppDisplay, pkg: String, onShown: (Int) -> Unit) = main.post {
        val home = presentation as? AppsHomePresentation
        if (mode != Mode.APPS || home?.sideSurface == null || appDisplay == null) return@post onShown(-1)
        home.setSideApp(pkg)
        if (sideDisplayId < 0) {
            val kept = sideSurface
            val (w, h) = kept?.let { it.w to it.h } ?: (SIDE_W to SIDE_H)
            val id = runCatching { service.createIn(1, kept?.surface, w, h, kept?.dpi ?: dpiFor(w, h)) }
                .onFailure { logger.log("side display failed: $it") }.getOrDefault(-1)
            if (id < 0) return@post onShown(-1)
            sideDisplayId = id
            logger.log("side display $id made")
        }
        onShown(sideDisplayId)
    }

    /** Hands [view]'s surface to the shell's display, unless [view] has been replaced already. */
    /** The last size each slot's surface came at: "(same size)" in the log is where a still app may stay black. */
    private val lastSurfaceSize = HashMap<Int, Pair<Int, Int>>()

    private fun sizeNote(slot: Int, w: Int, h: Int): String =
        if (lastSurfaceSize.put(slot, w to h) == (w to h)) " (same size)" else ""

    private fun onAppSurface(view: AppSurfaceView, surface: Surface?, w: Int, h: Int, dpi: Int) {
        val app = appDisplay ?: return
        if (view.slot == 1) return onSideSurface(app, view, surface, w, h, dpi)
        if (view !== currentAppSurface()) {
            if (surface == null) logger.log("app surface gone (stale view, ignored)")
            return
        }
        logger.log(if (surface != null) "app surface ${w}x$h${sizeNote(0, w, h)}" else "app surface gone")
        runCatching { app.setSurface(surface, w, h, dpi) }.onFailure { logger.log("app surface: $it") }
    }

    private fun onSideSurface(app: dev.caraalink.appdisplay.IAppDisplay, view: AppSurfaceView, surface: Surface?, w: Int, h: Int, dpi: Int) {
        // A replaced panel's late "gone" is ignored; with no panel left (another layout), it takes the surface away.
        val now = (presentation as? AppsHomePresentation)?.sideSurface
        if (view !== now && (now != null || surface != null)) return
        sideSurface = surface?.let { SideSurface(it, w, h, dpi) }
        if (sideDisplayId < 0) return
        logger.log(if (surface != null) "side surface ${w}x$h${sizeNote(1, w, h)}" else "side surface gone")
        runCatching { app.setSurfaceIn(1, surface, w, h, dpi) }.onFailure { logger.log("side surface: $it") }
    }

    /** (Re)builds the app window on top; the shell's display and its apps carry on underneath. */
    private fun showAppWindow() {
        val make = appWindowArgs ?: return
        appWindow?.dismiss()
        appWindow = try {
            make().also { it.show() }
        } catch (e: WindowManager.InvalidDisplayException) {
            logger.log("app window failed: $e")
            null
        }
    }

    /** Back to Android Auto (or the status screen) after [showApp]; the apps close with their display. */
    fun hideApp() = main.post {
        if (appWindow == null && appWindowArgs == null) return@post
        appWindow?.dismiss()
        appWindow = null
        appWindowArgs = null
        showingApp = false
        // The APPS mode shares the display; it keeps it.
        if (appsHomeArgs == null) releaseAppDisplay()
        presentation?.window?.decorView?.invalidate()
    }

    private fun releaseAppDisplay() {
        val app = appDisplay ?: return
        appOnClose = null
        appDisplay = null
        appDisplayId = -1
        sideDisplayId = -1
        sideSurface = null
        // Both slots: the small panel's apps close with the main area's.
        runCatching { app.release() }
        logger.log("app display off the car")
    }

    private var notice: android.widget.TextView? = null

    /** A short message along the bottom of whatever the car shows (the driving guard's), gone after a few seconds. */
    fun notice(text: String) = main.post {
        val root = (appWindow ?: presentation)?.window?.decorView as? android.view.ViewGroup ?: return@post
        notice?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        // The car window's own context: the phone's density would make it three times too big.
        val car = root.context
        val density = car.resources.displayMetrics.density
        val view = android.widget.TextView(car).apply {
            this.text = text
            textSize = 18f
            setTextColor(android.graphics.Color.WHITE)
            gravity = android.view.Gravity.CENTER
            maxWidth = (root.width * 0.7f).toInt().coerceAtLeast((240 * density).toInt())
            val pad = (16 * density).toInt()
            setPadding(pad * 2, pad, pad * 2, pad)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.argb(230, 20, 17, 31))
                cornerRadius = 24 * density
            }
        }
        root.addView(view, android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL,
        ).apply { bottomMargin = (32 * density).toInt() })
        notice = view
        main.postDelayed({ if (notice === view) { root.removeView(view); notice = null } }, NOTICE_MS)
    }

    /**
     * Back in the car's app, from the rail or the head unit's key. Back on an app's first screen closes
     * it and would leave the display empty, so then the car goes back to Android Auto.
     */
    fun appBack(slot: Int = 0) = main.post {
        val app = appDisplay ?: return@post
        // The right-hand panel of the two-app layout: Back stays in it, and an emptied panel just waits for an app.
        if (slot != 0) {
            runCatching { app.keyIn(slot, android.view.KeyEvent.KEYCODE_BACK) }.onFailure { logger.log("back ($slot): $it") }
            return@post
        }
        val close = appOnClose
        Thread {
            runCatching { app.key(android.view.KeyEvent.KEYCODE_BACK) }.onFailure { logger.log("back: $it") }
            Thread.sleep(BACK_SETTLE_MS)
            val top = runCatching { app.topPackage() }.getOrDefault("?")
            logger.log("back: top now ${top.ifEmpty { "nothing" }}")
            if (top.isEmpty()) main.post { if (appDisplay === app) close?.invoke() }
        }.start()
    }

    fun showStatus(screen: CarScreen) = main.post {
        this.screen = screen
        mode = Mode.STATUS
        showCurrent()
    }

    /**
     * Shows a live Android Auto session at [videoWidth]x[videoHeight] (the
     * resolution actually negotiated with the phone -- see
     * AaServiceDiscovery.configFromSettings()). [onSurface]/[onTouch] wire
     * the decoder and touch forwarding; the caller (CarSession) owns the
     * actual AaSessionProbe/AaVideoDecoder/AaAudioPlayer.
     */
    fun showAa(
        videoWidth: Int,
        videoHeight: Int,
        widthMargin: Int = 0,
        heightMargin: Int = 0,
        onSurface: (Surface?) -> Unit,
        onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
    ) = main.post {
        aaVideoSize = videoWidth to videoHeight
        aaMargin = widthMargin to heightMargin
        aaOnSurface = onSurface
        aaOnTouch = onTouch
        mode = Mode.AA
        showCurrent()
    }

    private var aaVideoSize: Pair<Int, Int>? = null
    private var aaMargin: Pair<Int, Int> = 0 to 0
    private var aaOnSurface: ((Surface?) -> Unit)? = null
    private var aaOnTouch: ((pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit)? = null

    private fun showCurrent() {
        val display = carDisplay?.display ?: return
        presentation?.dismiss()
        presentation = try {
            when {
                mode == Mode.APPS && appsHomeArgs != null -> appsHomeArgs!!()
                mode == Mode.AA && aaVideoSize != null -> aaPresentation(display)
                else -> {
                    mode = Mode.STATUS
                    CarStatusPresentation(context, display, screen, onOpenAa)
                }
            }.also { it.show(); applyColor(it) }
        } catch (e: WindowManager.InvalidDisplayException) {
            logger.log("presentation failed: $e")
            null
        }
        // A new Android Auto window lands on top; the driver's app goes back over it.
        if (appWindowArgs != null) showAppWindow()
    }

    private fun aaPresentation(display: Display): Presentation {
        val (w, h) = aaVideoSize!!
        val (wm, hm) = aaMargin
        return AaCarPresentation(
            context, display, w, h, wm, hm,
            onSurface = { s -> aaOnSurface?.invoke(s) },
            onTouch = { pointers, actionIndex, action -> aaOnTouch?.invoke(pointers, actionIndex, action) },
            splitRatio = dev.caraalink.settings.AppSettings.splitRatio(context),
            aaOnRight = dev.caraalink.settings.AppSettings.splitMode(context) == dev.caraalink.settings.AppSettings.SplitMode.AA_RIGHT,
            onSplitRatioChanged = { ratio ->
                dev.caraalink.settings.AppSettings.setSplitRatio(context, ratio)
                logger.log("split: Android Auto now ${(ratio * 100).toInt()}% wide; its layout follows on the next start")
            },
            onSplitCollapse = { setSplitHidden(true) },
            hiddenPanelEdge = CarSplit.hiddenPanelEdge(context),
            onSplitExpand = { setSplitHidden(false) },
        )
    }

    /**
     * Hides or brings back the split panel from the car screen. Android Auto only lays itself out for
     * a new shape when it starts, so it is reopened -- after this touch has finished dispatching, since
     * the reopen dismisses the presentation the touch is in.
     */
    private fun setSplitHidden(hidden: Boolean) {
        // A second tap before Android Auto reopens would reopen it twice; the first one is enough.
        if (dev.caraalink.settings.AppSettings.splitCollapsed(context) == hidden) return
        dev.caraalink.settings.AppSettings.setSplitCollapsed(context, hidden)
        logger.log(if (hidden) "split: collapsed, Android Auto takes the whole screen" else "split: expanded")
        main.post { dev.caraalink.aa.AaReconnectBus.onVideoSettingsChanged?.invoke() }
    }

    /**
     * The panel's colour correction (Tampilan Android Auto), as a hardware layer over everything
     * the car is shown, Android Auto's video included. The phone screen mode bypasses it.
     */
    private fun applyColor(p: Presentation?) {
        val view = p?.window?.decorView ?: return
        val matrix = dev.caraalink.aa.AaLook.colorMatrix(dev.caraalink.settings.AppSettings.carColor(context))
        if (matrix == null) {
            view.setLayerType(android.view.View.LAYER_TYPE_NONE, null)
        } else {
            val paint = android.graphics.Paint().apply {
                colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(matrix))
            }
            view.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, paint)
        }
    }

    /** Re-reads the colour setting, so a slider on the phone shows on the car as it moves. */
    fun refreshColor() = main.post { applyColor(presentation) }

    /** Car touch in car-display pixels, delivered to whatever is on screen. */
    fun touch(action: Int, x: Float, y: Float) = main.post {
        // The phone's own screen takes no touch from the car; the driver uses the phone.
        if (showingPhone) return@post
        val view = (appWindow ?: presentation)?.window?.decorView ?: return@post
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) touchDownAt = now
        val ev = MotionEvent.obtain(touchDownAt, now, action, x, y, 0)
        // WebView (Chromium) ignores touches that do not come from a touchscreen.
        ev.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        view.dispatchTouchEvent(ev)
        ev.recycle()
    }

    /** Draws the current screen again, so a still picture still gives the encoder a fresh frame. */
    fun redraw() = main.post { presentation?.window?.decorView?.invalidate() }

    companion object {
        private const val NOTICE_MS = 4_000L
        /** The small panel's display before its view has a size: about the dashboard's side column. */
        private const val SIDE_W = 300
        private const val SIDE_H = 390
        /** Long enough for an app to finish after Back before the display is checked. */
        private const val BACK_SETTLE_MS = 700L
    }

    fun release() = main.post {
        dev.caraalink.ui.theme.AccentPalette.removeListener(themeListener)
        appWindow?.dismiss()
        appWindow = null
        appWindowArgs = null
        appsHomeArgs = null
        appsHomeLayout = null
        runCatching { appDisplay?.release() }
        appDisplay = null
        sideDisplayId = -1
        sideSurface = null
        showingApp = false
        phoneMirror?.release()
        phoneMirror = null
        showingPhone = false
        sink?.close()
        sink = null
        presentation?.dismiss()
        presentation = null
        carDisplay?.release()
        carDisplay = null
    }
}
