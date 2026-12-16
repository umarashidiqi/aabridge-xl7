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

    /** Phone apps offered on the car screen, by package. */
    val APPS = listOf(
        "com.google.android.apps.maps",
        "com.android.chrome",
        "com.google.android.youtube",
    )

    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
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

    fun installedApps(context: Context): List<String> = APPS.filter { launchComponent(context, it) != null }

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
