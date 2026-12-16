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
        if (AppDisplayClient.status.value == AppDisplayClient.Status.NEEDS_PERMISSION) AppDisplayClient.requestPermission()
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
            service.touch(0, intent.getFloatExtra("x", 640f), intent.getFloatExtra("y", 360f), android.os.SystemClock.uptimeMillis())
            service.touch(1, intent.getFloatExtra("x", 640f), intent.getFloatExtra("y", 360f), android.os.SystemClock.uptimeMillis())
            Thread.sleep(2000)
            main.post { snapshot() }
            Thread.sleep(1500)
            Log.i(TAG, "frames after 7.5 s: $frames")
            service.release()
            reader.close()
            Log.i(TAG, "released")
        }.start()
    }

    companion object { private const val TAG = "AppDisplayProbe" }
}
