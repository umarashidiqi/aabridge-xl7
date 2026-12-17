package dev.caraalink.appdisplay

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import kotlin.system.exitProcess

/**
 * Runs as the shell user (ShellMain), not in the app: only the shell (or the system) may create
 * a display that other apps' activities can be opened on and receive injected input. The display
 * draws straight into the car encoder's surface, so a phone app shows on the car while the phone's
 * own screen stays free. Same mechanism as `scrcpy --new-display`.
 */
class AppDisplayService : IAppDisplay.Stub() {

    /** Slot 0: the car's main app area; slot 1: the dashboard's small panel. */
    private val displays = HashMap<Int, VirtualDisplay>()

    private fun idOf(slot: Int): Int? = synchronized(this) { displays[slot]?.display?.displayId }

    override fun create(surface: Surface?, width: Int, height: Int, dpi: Int): Int = createIn(0, surface, width, height, dpi)

    @Synchronized
    override fun createIn(slot: Int, surface: Surface?, width: Int, height: Int, dpi: Int): Int {
        releaseSlot(slot)
        val dm = displayManager()
        val vd = dm.createVirtualDisplay("CarAALink-apps-$slot", width, height, dpi, surface, FLAGS)
            ?: return -1
        displays[slot] = vd
        val id = vd.display.displayId
        // A keyboard for Maps or Chrome search shows on the car, not on the phone.
        runCatching { setImePolicyLocal(id) }.onFailure { Log.w(TAG, "IME policy: $it") }
        // Portrait-only apps (Facebook, Instagram) fill the landscape car screen instead of a narrow strip,
        // with [fitToCar]. Only this display: it goes away with it.
        run("wm", "set-ignore-orientation-request", "-d", id.toString(), "true")
        Log.i(TAG, "display $id (slot $slot) at ${width}x$height/$dpi")
        return id
    }

    override fun setSurface(surface: Surface?, width: Int, height: Int, dpi: Int) = setSurfaceIn(0, surface, width, height, dpi)

    @Synchronized
    override fun setSurfaceIn(slot: Int, surface: Surface?, width: Int, height: Int, dpi: Int) {
        val vd = displays[slot] ?: return
        if (surface != null) vd.resize(width, height, dpi)
        vd.surface = surface
    }

    override fun launch(component: String): String = launchIn(0, component)

    override fun launchIn(slot: Int, component: String): String {
        val id = idOf(slot) ?: return "no display"
        // An app already open elsewhere (the phone, the other slot) gets its start delivered there, not here: move its task over first.
        val moved = rootTaskOf(component.substringBefore('/'))
            ?.takeIf { (_, display) -> display != id }
            ?.let { (task, display) -> run("am", "display", "move-stack", task.toString(), id.toString()); "moved task $task from display $display; " }
            ?: ""
        fitToCar(component.substringBefore('/'))
        // NEW_TASK | NO_USER_ACTION: the app it covers is not "left by the user", so Maps navigating does
        // not shrink into a floating picture-in-picture over the new one.
        return moved + run("am", "start", "--display", id.toString(), "--windowingMode", "1",
            "-f", "0x10040000", "-n", component)
    }

    override fun immersiveIn(slot: Int): Boolean {
        val id = idOf(slot) ?: return false
        return immersiveOn(run("dumpsys", "window", "windows"), id)
    }

    override fun forceStop(pkg: String): String = run("am", "force-stop", pkg).ifEmpty { "ok" }

    override fun viewIn(slot: Int, uri: String, pkg: String): String {
        val id = idOf(slot) ?: return "no display"
        val moved = rootTaskOf(pkg)
            ?.takeIf { (_, display) -> display != id }
            ?.let { (task, display) -> run("am", "display", "move-stack", task.toString(), id.toString()); "moved task $task from display $display; " }
            ?: ""
        fitToCar(pkg)
        return moved + run("am", "start", "--display", id.toString(), "--windowingMode", "1",
            "-f", "0x10040000", "-a", "android.intent.action.VIEW", "-d", uri, pkg)
    }

    override fun fitToCar(pkg: String): String =
        run("am", "compat", "enable", "--no-kill", "OVERRIDE_ANY_ORIENTATION_TO_USER", pkg)

    override fun grantSecureSettings(pkg: String): String =
        run("pm", "grant", pkg, "android.permission.WRITE_SECURE_SETTINGS").ifEmpty { "ok" }

    override fun topPackage(): String = topPackageIn(0)

    override fun topPackageIn(slot: Int): String {
        val id = idOf(slot) ?: return ""
        var onOurs = false
        for (line in run("am", "stack", "list").lines()) {
            val rootMatch = ROOT_TASK.find(line)
            if (rootMatch != null) {
                onOurs = rootMatch.groupValues[2].toInt() == id
            } else if (onOurs) {
                TASK.find(line)?.let { return it.groupValues[1] }
            }
        }
        return ""
    }

    /** The root task (and its display) holding [pkg]'s activities, from `am stack list`. */
    private fun rootTaskOf(pkg: String): Pair<Int, Int>? {
        var root: Pair<Int, Int>? = null
        for (line in run("am", "stack", "list").lines()) {
            val rootMatch = ROOT_TASK.find(line)
            if (rootMatch != null) {
                root = rootMatch.groupValues[1].toInt() to rootMatch.groupValues[2].toInt()
            } else if (line.contains(": $pkg/")) {
                return root
            }
        }
        return null
    }

    private fun run(vararg command: String): String {
        val p = ProcessBuilder(*command).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        return out
    }

    override fun motion(event: MotionEvent) = motionIn(0, event)

    override fun motionIn(slot: Int, event: MotionEvent) {
        val id = idOf(slot) ?: return
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        inject(event, id)
    }

    override fun key(keyCode: Int) {
        val id = idOf(0) ?: return
        val now = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val ev = KeyEvent(now, now, action, keyCode, 0, 0, -1, 0, 0, InputDevice.SOURCE_KEYBOARD)
            inject(ev, id)
        }
    }

    /** Every slot: the car is done with apps. */
    @Synchronized
    override fun release() {
        for (slot in displays.keys.toList()) releaseSlot(slot)
    }

    @Synchronized
    override fun releaseIn(slot: Int) = releaseSlot(slot)

    override fun destroy() {
        release()
        exitProcess(0)
    }

    private fun releaseSlot(slot: Int) {
        displays.remove(slot)?.release()
    }

    private fun inject(event: InputEvent, displayId: Int) {
        InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType).invoke(event, displayId)
        val manager = if (Build.VERSION.SDK_INT >= 34) {
            Class.forName("android.hardware.input.InputManagerGlobal").getMethod("getInstance").invoke(null)
        } else {
            Class.forName("android.hardware.input.InputManager").getMethod("getInstance").invoke(null)
        }
        manager.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
            .invoke(manager, event, INJECT_ASYNC)
    }

    private fun setImePolicyLocal(displayId: Int) {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, "window")
        val wm = Class.forName("android.view.IWindowManager\$Stub").getMethod("asInterface", android.os.IBinder::class.java)
            .invoke(null, binder)
        wm.javaClass.getMethod("setDisplayImePolicy", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .invoke(wm, displayId, 0 /* DISPLAY_IME_POLICY_LOCAL */)
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun displayManager(): DisplayManager {
        val ctor = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
        ctor.isAccessible = true
        return ctor.newInstance(ShellContext(systemContext()))
    }

    /** The system checks the caller's package against its uid: as the shell, it has to be the shell's. */
    private class ShellContext(base: Context) : ContextWrapper(base) {
        override fun getPackageName() = SHELL
        override fun getOpPackageName() = SHELL
        override fun getApplicationContext(): Context = this
        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(android.os.Process.SHELL_UID).setPackageName(SHELL).build()
    }

    @SuppressLint("PrivateApi")
    private fun systemContext(): Context {
        val at = Class.forName("android.app.ActivityThread")
        val thread = at.getMethod("currentActivityThread").invoke(null) ?: run {
            if (Looper.getMainLooper() == null) @Suppress("DEPRECATION") Looper.prepareMainLooper()
            at.getMethod("systemMain").invoke(null)
        }
        return at.getMethod("getSystemContext").invoke(thread) as Context
    }

    companion object {
        /**
         * From `dumpsys window windows`: a visible app window on display [id] that asked to hide the status
         * bar, which is what an app's own full screen does (`Requested non-default-visibility types`).
         */
        fun immersiveOn(dump: String, id: Int): Boolean {
            var ours = false
            var app = false
            var visible = false
            for (raw in dump.lineSequence()) {
                val line = raw.trim()
                when {
                    line.startsWith("Window #") -> { ours = false; app = false; visible = false }
                    line.startsWith("mDisplayId=") -> ours = line.startsWith("mDisplayId=$id ")
                    !ours -> {}
                    line.contains("ty=BASE_APPLICATION") -> app = true
                    line == "isVisible=true" -> visible = true
                    line.startsWith("Requested non-default-visibility types:") ->
                        if (app && visible && line.contains("statusBars")) return true
                }
            }
            return false
        }

        private const val TAG = "AppDisplayService"
        private const val SHELL = "com.android.shell"
        private const val INJECT_ASYNC = 0
        private val ROOT_TASK = Regex("""RootTask id=(\d+) .*displayId=(\d+)""")
        private val TASK = Regex("""taskId=\d+: ([^/\s]+)/""")
        private const val FLAGS =
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                (1 shl 6) or // SUPPORTS_TOUCH
                (1 shl 8) or // DESTROY_CONTENT_ON_REMOVAL: apps close with the display, never spill onto the phone
                (1 shl 10) or // TRUSTED
                (1 shl 11) or // OWN_DISPLAY_GROUP
                (1 shl 12) or // ALWAYS_UNLOCKED
                (1 shl 13) or // TOUCH_FEEDBACK_DISABLED
                (1 shl 14) // OWN_FOCUS: typing goes to the car's app, not the phone's
    }
}
