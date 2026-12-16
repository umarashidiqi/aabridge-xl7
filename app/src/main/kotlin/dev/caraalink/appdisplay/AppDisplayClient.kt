package dev.caraalink.appdisplay

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import dev.caraalink.BuildConfig
import dev.caraalink.diagnostics.DiagnosticLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

/**
 * The app's side of [AppDisplayService]: whether Shizuku is there and allows us, and the bound
 * service once it does. Phone apps on the car screen need it; nothing else in the app does.
 */
object AppDisplayClient {

    enum class Status { NOT_INSTALLED, NOT_RUNNING, NEEDS_PERMISSION, CONNECTING, READY }

    /** Offered on the car until the driver picks their own (Settings). */
    val DEFAULT_APPS = listOf(
        "com.google.android.apps.maps",
        "com.android.chrome",
        "com.google.android.youtube",
    )

    /** Navigation stays on the car while driving; anything else closes when the car moves. */
    private val NAVIGATION = setOf(
        "com.google.android.apps.maps",
        "com.waze",
        "app.organicmaps",
        "net.osmand",
        "net.osmand.plus",
        "com.here.app.maps",
        "com.sygic.aura",
    )

    fun isNavigation(pkg: String) = pkg in NAVIGATION

    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val SHIZUKU_DOWNLOAD = "https://shizuku.rikka.app/download/"
    private const val PERMISSION_REQUEST = 4207

    private val _status = MutableStateFlow(Status.NOT_RUNNING)
    val status: StateFlow<Status> = _status.asStateFlow()

    @Volatile var service: IAppDisplay? = null
        private set

    private var appContext: Context? = null
    private var logger: DiagnosticLogger? = null
    private var listening = false

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, AppDisplayService::class.java.name))
            .daemon(false)
            .processNameSuffix("appdisplay")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null || !binder.pingBinder()) {
                logger?.log("service connected without a live binder")
                return
            }
            service = IAppDisplay.Stub.asInterface(binder)
            _status.value = Status.READY
            logger?.log("shell display service ready")
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            logger?.log("shell display service gone")
            refresh()
        }
    }

    /** Checks Shizuku again and binds the service when it allows us. Safe to call often. */
    fun refresh(context: Context? = null) {
        context?.let {
            if (appContext == null) {
                appContext = it.applicationContext
                logger = DiagnosticLogger(it.applicationContext, "app-display")
            }
        }
        val ctx = appContext ?: return
        listen()
        _status.value = when {
            service != null -> Status.READY
            !installed(ctx) -> Status.NOT_INSTALLED
            !Shizuku.pingBinder() -> Status.NOT_RUNNING
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> Status.NEEDS_PERMISSION
            else -> {
                bind()
                Status.CONNECTING
            }
        }
    }

    /** Shows Shizuku's own prompt. */
    fun requestPermission() {
        if (Shizuku.pingBinder()) Shizuku.requestPermission(PERMISSION_REQUEST)
    }

    /** The activity [pkg] opens with, as "pkg/class", or null if the app is not on the phone. */
    fun launchComponent(context: Context, pkg: String): String? =
        context.packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToString()

    /** The driver's chosen apps that are still on the phone. */
    fun carApps(context: Context): List<String> =
        dev.caraalink.settings.AppSettings.carApps(context).filter { launchComponent(context, it) != null }

    /** Every app with a launcher icon, for the picker, by name. */
    fun launchableApps(context: Context): List<Pair<String, String>> {
        val pm = context.packageManager
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != context.packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    fun label(context: Context, pkg: String): String = runCatching {
        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** Opens Shizuku, where the driver starts it after a restart. */
    fun openShizuku(context: Context) {
        context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
            ?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            ?.let { context.startActivity(it) }
            ?: context.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(SHIZUKU_DOWNLOAD))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
    }

    private fun bind() {
        runCatching { Shizuku.bindUserService(args, connection) }
            .onFailure { logger?.log("bind failed: $it") }
    }

    private fun listen() {
        if (listening) return
        listening = true
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener {
            service = null
            refresh()
        }
        Shizuku.addRequestPermissionResultListener { code, result ->
            if (code == PERMISSION_REQUEST) {
                logger?.log("Shizuku permission ${if (result == PackageManager.PERMISSION_GRANTED) "granted" else "denied"}")
                refresh()
            }
        }
    }

    private fun installed(context: Context) =
        runCatching { context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0) }.isSuccess
}
