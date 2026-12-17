package dev.caraalink.appdisplay

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.util.Log
import java.io.File
import kotlin.system.exitProcess

/**
 * The car apps' shell service as its own process: started by [AppDisplayClient.start] over the phone's
 * Wireless debugging as `app_process … ShellMain <package> <token> <apk>`, so it runs as the shell user
 * and outlives the adb connection (until the phone restarts).
 *
 * It hands [AppDisplayService]'s binder to the app through the app's [ShellBinderProvider], and again
 * whenever the app's process comes back (Android kills it at will), checking every [POLL_MS] with
 * `pidof` so a stopped app is never woken up for nothing. It quits when the APK it runs from is gone
 * (the app was updated or removed), so stale code never serves a newer app.
 */
object ShellMain {

    private const val TAG = "AABridgeShell"
    private const val POLL_MS = 5_000L

    @JvmStatic
    fun main(args: Array<String>) {
        val pkg = args.getOrNull(0) ?: exitProcess(2)
        val token = args.getOrNull(1) ?: exitProcess(2)
        val apk = args.getOrNull(2)
        @Suppress("DEPRECATION")
        Looper.prepareMainLooper()
        // A system context for the display and input services, made here on the main thread: binder
        // threads have no looper to make one on.
        Class.forName("android.app.ActivityThread").getMethod("systemMain").invoke(null)
        val service = AppDisplayService()
        Thread({
            var deliveredTo: String? = null
            while (true) {
                if (apk != null && !File(apk).exists()) {
                    // The app was updated: start the service again from the new APK (the shell may, no
                    // Wireless debugging needed), so an update does not cost the driver a trip to Wi-Fi.
                    val newApk = apkOf(pkg)
                    if (newApk != null) {
                        Log.i(TAG, "$apk replaced by $newApk, restarting from it")
                        runCatching {
                            ProcessBuilder("sh", "-c", AppDisplayClient.startCommand(pkg, token, newApk))
                                .redirectErrorStream(true).start().waitFor()
                        }
                    } else {
                        Log.i(TAG, "$pkg is gone, quitting")
                    }
                    exitProcess(0)
                }
                val pid = pidOf(pkg)
                if (pid != null && pid != deliveredTo) {
                    val ok = runCatching { deliver(pkg, token, service) }
                        .onFailure { Log.w(TAG, "delivery to $pkg failed", it) }
                        .getOrDefault(false)
                    if (ok) deliveredTo = pid
                }
                Thread.sleep(POLL_MS)
            }
        }, "deliver").apply { isDaemon = true }.start()
        Log.i(TAG, "running for $pkg")
        Looper.loop()
    }

    /** Where [pkg]'s APK is now (it moves on every update), or null once it is uninstalled. */
    private fun apkOf(pkg: String): String? = runCatching {
        val p = ProcessBuilder("pm", "path", pkg).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out.lines().firstOrNull { it.startsWith("package:") && it.endsWith("base.apk") }?.removePrefix("package:")?.trim()
    }.getOrNull()

    /** The app's main process id, or null while it is not running. */
    private fun pidOf(pkg: String): String? = runCatching {
        val p = ProcessBuilder("pidof", pkg).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        out.split(' ').firstOrNull()?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
    }.getOrNull()

    /**
     * Calls the app's provider with the binder in the extras. The shell may not bind to an app's service,
     * but it may reach a provider the way `content call` does: through ActivityManager's
     * getContentProviderExternal, then IContentProvider.call, whose parameters changed in API 30 and 31.
     */
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun deliver(pkg: String, token: String, service: IBinder): Boolean {
        val authority = ShellBinderProvider.authority(pkg)
        val am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
        val get = am.javaClass.getMethod(
            "getContentProviderExternal",
            String::class.java, Int::class.javaPrimitiveType, IBinder::class.java, String::class.java,
        )
        val holder = get.invoke(am, authority, 0, null, TAG) ?: return false
        try {
            val provider = holder.javaClass.getField("provider").get(holder) ?: return false
            val extras = Bundle().apply {
                putBinder(ShellBinderProvider.EXTRA_BINDER, service)
                putString(ShellBinderProvider.EXTRA_TOKEN, token)
            }
            val method = ShellBinderProvider.METHOD_ATTACH
            val s = String::class.java
            val b = Bundle::class.java
            // Overloads with fewer parameters exist too; pick the one this API level's caller uses.
            val reply = when {
                Build.VERSION.SDK_INT >= 31 -> provider.javaClass.getMethod("call", AttributionSource::class.java, s, s, s, b)
                    .invoke(provider, AttributionSource.Builder(SHELL_UID).setPackageName(SHELL).build(), authority, method, null, extras)
                Build.VERSION.SDK_INT == 30 -> provider.javaClass.getMethod("call", s, s, s, s, s, b)
                    .invoke(provider, SHELL, null, authority, method, null, extras)
                else -> provider.javaClass.getMethod("call", s, s, s, s, b)
                    .invoke(provider, SHELL, authority, method, null, extras)
            } as Bundle?
            val ok = reply?.getBoolean(ShellBinderProvider.EXTRA_OK) == true
            Log.i(TAG, "binder to $pkg: ${if (ok) "taken" else "refused"}")
            return ok
        } finally {
            runCatching {
                am.javaClass.getMethod("removeContentProviderExternal", String::class.java, IBinder::class.java)
                    .invoke(am, authority, null)
            }
        }
    }

    private const val SHELL = "com.android.shell"
    private const val SHELL_UID = 2000
}
