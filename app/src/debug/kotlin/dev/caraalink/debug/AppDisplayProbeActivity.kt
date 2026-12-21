package dev.caraalink.debug

import android.app.Activity
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.caraalink.appdisplay.AppDisplayClient

/**
 * Bench check of the Shizuku display without a car: makes the display into an [ImageReader],
 * opens the app in the "package" extra (Maps by default) on it, counts frames, then closes it.
 * `adb shell am start -n <app id>/dev.caraalink.debug.AppDisplayProbeActivity`, then `logcat -s AppDisplayProbe`.
 */
class AppDisplayProbeActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var frames = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppDisplayClient.refresh(this)
        // --ez start true: "Start the service" as Settings does, over Wireless debugging.
        if (intent.getBooleanExtra("start", false)) AppDisplayClient.start(this)
        waitForService(60)
    }

    private fun waitForService(tries: Int) {
        val service = AppDisplayClient.service
        if (service == null) {
            Log.i(TAG, "status ${AppDisplayClient.status.value}")
            if (tries > 0) main.postDelayed({ AppDisplayClient.refresh(this); waitForService(tries - 1) }, 500)
            return
        }
        val pkg = intent.getStringExtra("package") ?: "com.google.android.apps.maps"
        val component = AppDisplayClient.launchComponent(this, pkg) ?: run { Log.i(TAG, "$pkg not installed"); return }
        if (intent.getBooleanExtra("window", false)) return carWindow(service, pkg, component)
        val reader = ImageReader.newInstance(1280, 720, PixelFormat.RGBA_8888, 2)
        var last: android.media.Image? = null
        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            frames++
            last?.close()
            last = image
        }, main)
        fun snapshot() {
            val image = last ?: return Unit.also { Log.i(TAG, "no frame to save") }
            // Saved for `adb pull`: what the car would see.
            val plane = image.planes[0]
            val bmp = android.graphics.Bitmap.createBitmap(plane.rowStride / plane.pixelStride, 720, android.graphics.Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(plane.buffer)
            java.io.File(getExternalFilesDir(null), "probe.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) }
            Log.i(TAG, "snapshot saved")
        }
        Thread {
            val id = runCatching { service.create(reader.surface, 1280, 720, 213) }.getOrElse { Log.e(TAG, "create", it); -1 }
            Log.i(TAG, "display $id")
            if (id < 0) return@Thread
            Log.i(TAG, "launch: ${runCatching { service.launch(component) }.getOrElse { it.toString() }}")
            Thread.sleep(4000)
            if (intent.getBooleanExtra("hold", false)) Thread.sleep(8000)
            val x = intent.getFloatExtra("x", 640f)
            val y = intent.getFloatExtra("y", 360f)
            val down = android.os.SystemClock.uptimeMillis()
            for (action in intArrayOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                val ev = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
                service.motion(ev)
                ev.recycle()
            }
            Thread.sleep(2000)
            main.post { snapshot() }
            Thread.sleep(1500)
            Log.i(TAG, "frames after 7.5 s: $frames")
            service.release()
            reader.close()
            Log.i(TAG, "released")
        }.start()
    }

    /**
     * The whole car path: a [dev.caraalink.video.CarDisplay] drawing into an ImageReader at the car's
     * 1024x592, the app in its window with the rail, and a tap through CarDisplay.touch as the car sends it.
     */
    private fun carWindow(service: dev.caraalink.appdisplay.IAppDisplay, pkg: String, component: String) {
        val w = 1024
        val h = 592
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        var last: android.media.Image? = null
        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            last?.close()
            last = image
        }, main)
        val display = dev.caraalink.video.CarDisplay(dev.caraalink.LocaleWrap.wrap(this)) {}
        display.attach(reader.surface, w, h)
        display.showStatus(dev.caraalink.video.CarScreen.STARTING)
        val apps = AppDisplayClient.carApps(this)
        // The rail's switch opens the app for real, as CarSession does.
        lateinit var open: (String) -> Unit
        // --es home full|panel|dashboard|two: the car without Android Auto in that layout, as CarSession opens it.
        val home = intent.getStringExtra("home")?.let { dev.caraalink.settings.AppSettings.appsLayoutOf(it) }
        var layout = home
        if (home != null) Log.i(TAG, "phone media: ${dev.caraalink.car.PhoneMedia.start(this)}")
        val launch = { id: Int, target: String ->
            Log.i(TAG, "window display $id for $target")
            val c = AppDisplayClient.launchComponent(this, target)
            if (id >= 0 && c != null) Thread { Log.i(TAG, "launch: ${runCatching { service.launch(c) }.getOrElse { it.toString() }}") }.start()
        }
        open = { target ->
            if (layout != null) {
                val actions = dev.caraalink.video.AppsHomePresentation.Actions(
                    onApp = { Log.i(TAG, "home: app $it"); open(it) },
                    onHome = { Log.i(TAG, "home: home"); open(apps.first()) },
                    onBack = { Log.i(TAG, "home: back"); display.appBack() },
                    onBackIn = { slot -> Log.i(TAG, "home: back in $slot"); display.appBack(slot) },
                    onReloadSide = { Log.i(TAG, "home: reload side") },
                    onAndroidAuto = { Log.i(TAG, "home: android auto") },
                    onSideApp = { side ->
                        Log.i(TAG, "home: side $side")
                        display.showSideApp(service, side) { id ->
                            val c = AppDisplayClient.launchComponent(this, side)
                            if (id >= 0 && c != null && side != target) Thread {
                                Log.i(TAG, "side launch: ${runCatching { service.launchIn(1, c) }.getOrElse { it.toString() }}")
                            }.start()
                        }
                    },
                    onNavigate = { address ->
                        Log.i(TAG, "home: navigate $address")
                        val nav = AppDisplayClient.navigationApp(this) ?: return@Actions
                        display.showSideApp(service, nav) { id ->
                            val slot = if (id >= 0) 1 else 0
                            Thread { Log.i(TAG, "navigate: ${service.viewIn(slot, AppDisplayClient.navigationUri(nav, address), nav)}") }.start()
                        }
                    },
                    onReload = {
                        Log.i(TAG, "home: reload $target")
                        Thread { service.forceStop(target); main.post { open(target) } }.start()
                    },
                    onNextLayout = {
                        val all = dev.caraalink.settings.AppSettings.AppsLayout.entries
                        layout = all[(all.indexOf(layout) + 1) % all.size]
                        Log.i(TAG, "home: layout $layout")
                        open(target)
                    },
                )
                // --es side <pkg>: the small panel's app; else the navigation app, as CarSession picks it.
                val side = intent.getStringExtra("side") ?: AppDisplayClient.navigationApp(this)
                display.showAppsHome(service, layout!!, target, apps, actions, side) { id -> launch(id, target) }
            } else {
                display.showApp(service, target, apps, onClose = { Log.i(TAG, "rail: close") }, onSwitch = { Log.i(TAG, "rail: switch $it"); open(it) }) { id -> launch(id, target) }
            }
        }
        open(pkg)
        Thread {
            Thread.sleep(5000)
            // "x,y;x,y;...": taps through CarDisplay.touch, as the car sends them, 2.5 s apart.
            val taps = intent.getStringExtra("taps") ?: intent.getFloatExtra("x", -1f).takeIf { it >= 0 }?.let { "$it,${intent.getFloatExtra("y", 0f)}" }
            taps?.split(';')?.forEach { tap ->
                // "x,y" taps; "x,y,L" holds for a long press.
                val parts = tap.split(',').map { it.trim() }
                val (x, y) = parts.take(2).map { it.toFloat() }
                Log.i(TAG, "tap $tap")
                display.touch(android.view.MotionEvent.ACTION_DOWN, x, y)
                if (parts.getOrNull(2) == "L") Thread.sleep(900)
                display.touch(android.view.MotionEvent.ACTION_UP, x, y)
                Thread.sleep(intent.getIntExtra("gap", 2500).toLong())
            }
            if (intent.getBooleanExtra("hold", false)) Thread.sleep(8000)
            intent.getStringExtra("notice")?.let { display.notice(it); Thread.sleep(1500) }
            main.post {
                last?.let { image ->
                    val plane = image.planes[0]
                    val bmp = android.graphics.Bitmap.createBitmap(plane.rowStride / plane.pixelStride, h, android.graphics.Bitmap.Config.ARGB_8888)
                    bmp.copyPixelsFromBuffer(plane.buffer)
                    java.io.File(getExternalFilesDir(null), "probe.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) }
                    Log.i(TAG, "snapshot saved")
                }
                display.hideApp()
                display.release()
                main.postDelayed({ reader.close(); Log.i(TAG, "released") }, 500)
            }
        }.start()
    }

    companion object { private const val TAG = "AppDisplayProbe" }
}
