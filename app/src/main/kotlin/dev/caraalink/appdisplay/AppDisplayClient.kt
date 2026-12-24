package dev.caraalink.appdisplay

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import dev.caraalink.R
import dev.caraalink.diagnostics.DiagnosticLogger
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom

/**
 * The app's side of the car apps' shell service ([AppDisplayService] in [ShellMain]'s process). AA Bridge
 * starts that process itself over the phone's own Wireless debugging ([LocalAdb]): paired once with the
 * six-digit code, then started with one tap whenever the phone has restarted. The service runs until the
 * next restart, Wireless debugging may be turned off again, and it hands its binder back through
 * [ShellBinderProvider] whenever this app's process comes back.
 */
object AppDisplayClient {

    enum class Status {
        /** Never paired with this phone's Wireless debugging. */
        NEEDS_PAIRING,
        /** Paired, but no service: the phone restarted. Needs Wireless debugging on (on Wi-Fi) and a tap. */
        NOT_RUNNING,
        /** Pairing or starting right now. */
        STARTING,
        READY,
    }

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

    /**
     * Turn-by-turn to [address] in navigation app [pkg]: its own link for Maps and Waze, a plain geo search
     * otherwise. A pin shared from Google Maps ("lat,lng") goes to that exact spot.
     */
    fun navigationUri(pkg: String, address: String): String {
        val spot = address.trim().replace(" ", "")
        if (dev.caraalink.car.SharedPlace.isCoords(spot)) return when (pkg) {
            "com.google.android.apps.maps" -> "google.navigation:q=$spot"
            "com.waze" -> "https://waze.com/ul?ll=$spot&navigate=yes"
            else -> "geo:$spot?q=$spot"
        }
        val q = java.net.URLEncoder.encode(address.trim(), "UTF-8").replace("+", "%20")
        return when (pkg) {
            "com.google.android.apps.maps" -> "google.navigation:q=$q"
            "com.waze" -> "https://waze.com/ul?q=$q&navigate=yes"
            else -> "geo:0,0?q=$q"
        }
    }

    /** The driver's first navigation app, else Google Maps if it is on the phone: what stays on while driving. */
    fun navigationApp(context: Context): String? = carApps(context).firstOrNull(::isNavigation)
        ?: "com.google.android.apps.maps".takeIf { launchComponent(context, it) != null }

    private val _status = MutableStateFlow(Status.NOT_RUNNING)
    val status: StateFlow<Status> = _status.asStateFlow()

    /** Why the last pairing or start failed, for Settings; null when it did not. */
    private val _problem = MutableStateFlow<Int?>(null)
    val problem: StateFlow<Int?> = _problem.asStateFlow()

    /**
     * The service runs and opens apps, but the phone refuses its touches (Xiaomi with "USB debugging (Security
     * settings)" off): the apps show on the car and never react. Shown under "ready" in Settings.
     */
    private val _inputBlocked = MutableStateFlow(false)
    val inputBlocked: StateFlow<Boolean> = _inputBlocked.asStateFlow()

    /**
     * Asks the shell whether touches reach the apps, and updates [inputBlocked]. A binder call: off the main
     * thread. Null when unknown (no service, or a shell process from before this question existed).
     */
    fun checkInput(): String? {
        val shell = service ?: return null
        val problem = runCatching { shell.inputProblem() }.getOrNull() ?: return null
        _inputBlocked.value = problem.isNotEmpty()
        return problem
    }

    /** USB debugging (Developer options): it keeps adbd, and so the service, alive once Wireless debugging is off. */
    fun usbDebuggingOn(context: Context): Boolean =
        android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.ADB_ENABLED, 0) == 1

    /**
     * What Settings warns of under "ready", or null: touches refused by the phone first (the apps are useless
     * now), then USB debugging off (they die once Wireless debugging goes off).
     */
    fun readyWarning(ready: Boolean, inputBlocked: Boolean, usbDebugging: Boolean): Int? = when {
        !ready -> null
        inputBlocked -> R.string.car_apps_input_blocked
        !usbDebugging -> R.string.car_apps_usb_debugging_off
        else -> null
    }

    @Volatile var service: IAppDisplay? = null
        private set

    /**
     * Called (on a binder thread) when the shell service dies. Turning Wireless debugging off with USB debugging
     * off stops adbd, and init kills the service with it: the car's apps must not stay on screen dead.
     */
    val onServiceGone = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

    private var appContext: Context? = null
    private var logger: DiagnosticLogger? = null
    private var pairingMdns: AdbMdns? = null
    @Volatile private var pairingHost: String? = null
    @Volatile private var pairingPort = -1

    private fun init(context: Context): Context {
        appContext?.let { return it }
        val app = context.applicationContext
        appContext = app
        logger = DiagnosticLogger(app, "app-display")
        return app
    }

    /** Where things stand. Safe to call often. */
    fun refresh(context: Context) {
        val ctx = init(context)
        if (_status.value == Status.STARTING) return
        _status.value = when {
            service != null -> Status.READY
            !LocalAdb.get(ctx).isPaired() -> Status.NEEDS_PAIRING
            else -> Status.NOT_RUNNING
        }
        if (_status.value == Status.NOT_RUNNING) AutoStartJob.schedule(ctx)
    }

    /** Whether AA Bridge may turn Wireless debugging on by itself (granted by the shell service once). */
    fun canAutoStart(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Whether the service is paired with this phone's Wireless debugging. */
    fun paired(context: Context): Boolean = LocalAdb.get(context).isPaired()

    // ---- The service itself ----

    /** The token [ShellMain] must bring back; a fresh one for every process this app starts. */
    fun token(context: Context): String? = prefs(context).getString(KEY_TOKEN, null)

    /** From [ShellBinderProvider]: the shell's service, live. */
    fun attach(context: Context, binder: IBinder): Boolean {
        init(context)
        if (!binder.pingBinder()) return false
        runCatching {
            binder.linkToDeath({
                service = null
                _inputBlocked.value = false
                logger?.log("shell service gone (phone restarted, or the process was stopped)")
                _status.value = Status.NOT_RUNNING
                appContext?.let { AutoStartJob.schedule(it) }
                onServiceGone.forEach { runCatching(it) }
            }, 0)
        }
        service = IAppDisplay.Stub.asInterface(binder)
        val app = context.applicationContext
        Thread({
            val shell = IAppDisplay.Stub.asInterface(binder)
            // Once, from the shell: lets AA Bridge turn Wireless debugging on by itself to start this again after a restart.
            if (!canAutoStart(app)) {
                val out = runCatching { shell.grantSecureSettings(app.packageName) }.getOrElse { it.toString() }
                logger?.log("auto-start: ${if (canAutoStart(app)) "allowed" else "not allowed ($out)"}")
            }
            // Now, not at launch: an app opened on the phone before it was fitted stays a portrait strip on the car.
            for (pkg in carApps(app)) runCatching { shell.fitToCar(pkg) }.onFailure { logger?.log("fit $pkg: $it") }
            val input = checkInput()
            logger?.log("input: ${when (input) { null -> "unknown"; "" -> "ok"; else -> "blocked ($input)" }}")
        }, "grant").apply { isDaemon = true }.start()
        _status.value = Status.READY
        _problem.value = null
        logger?.log("shell service ready")
        return true
    }

    /**
     * Starts [ShellMain] as the shell user over Wireless debugging, which has to be on (and so the phone on
     * Wi-Fi). The old process, if any, is stopped first; the new one calls [attach] within seconds.
     */
    fun start(context: Context) {
        val ctx = init(context)
        // Already running (started a moment ago, by the driver or after a restart): starting again would only
        // replace it, or fail once Wireless debugging is off and leave an error under "ready".
        if (_status.value == Status.STARTING || service != null) return
        _status.value = Status.STARTING
        _problem.value = null
        Thread({
            val adb = LocalAdb.get(ctx)
            val problem = try {
                if (!onWifi(ctx)) {
                    // Android turns Wireless debugging off without a Wi-Fi network; a hotspot is not one.
                    R.string.car_apps_problem_no_wifi
                } else if (!adb.connectTls(ctx, CONNECT_TIMEOUT_MS)) {
                    R.string.car_apps_problem_wireless_debugging
                } else {
                    val token = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
                    prefs(ctx).edit().putString(KEY_TOKEN, token).commit()
                    val command = startCommand(ctx.packageName, token, ctx.applicationInfo.sourceDir)
                    logger?.log("starting the shell service")
                    val stream = adb.openStream("shell:$command")
                    // The command returns at once, but adbd has to run it first: dropping the connection
                    // straight away cut it off before app_process started. Wait for adbd to close the stream.
                    val output = StringBuilder()
                    val reader = Thread({
                        val input = stream.openInputStream()
                        val buffer = ByteArray(1024)
                        try {
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                synchronized(output) { output.append(String(buffer, 0, n)) }
                            }
                        } catch (e: Exception) {
                            synchronized(output) { output.append("[read: $e]") }
                        }
                    }, "shell-output").apply { isDaemon = true; start() }
                    reader.join(COMMAND_TIMEOUT_MS)
                    val said = synchronized(output) { output.toString().trim() }
                    logger?.log("shell command ${if (reader.isAlive) "still running after ${COMMAND_TIMEOUT_MS}ms" else "done"}" +
                        if (said.isNotEmpty()) ": ${said.take(300)}" else "")
                    runCatching { stream.close() }
                    runCatching { adb.disconnect() }
                    if (waitForService()) null else R.string.car_apps_problem_no_answer
                }
            } catch (e: AdbPairingRequiredException) {
                adb.markUnpaired()
                R.string.car_apps_problem_pair_again
            } catch (e: Exception) {
                logger?.log("start failed: $e")
                R.string.car_apps_problem_wireless_debugging
            }
            if (problem != null) logger?.log("start: ${ctx.getString(problem)}")
            // A service that came up meanwhile (the other start) wins over this one's error.
            _problem.value = problem.takeIf { service == null }
            _status.value = when {
                service != null -> Status.READY
                problem == R.string.car_apps_problem_pair_again -> Status.NEEDS_PAIRING
                else -> Status.NOT_RUNNING
            }
        }, "shell-start").apply { isDaemon = true }.start()
    }

    /** Whether the phone is on a Wi-Fi network as a station (its own hotspot does not count). */
    fun onWifi(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        cm.allNetworks.any { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }.getOrDefault(true)

    private fun waitForService(): Boolean {
        val until = SystemClock.elapsedRealtime() + ATTACH_TIMEOUT_MS
        while (SystemClock.elapsedRealtime() < until) {
            if (service != null) return true
            Thread.sleep(200)
        }
        return service != null
    }

    /**
     * The shell command that starts [ShellMain] from this APK and lets it outlive the adb connection:
     * any earlier one is stopped first, so a new token always wins.
     */
    internal fun startCommand(pkg: String, token: String, apk: String): String {
        fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"
        // Anchored: --nice-name only renames argv[0], so a plain name match misses it, and an unanchored
        // -f would also match this very command line (it holds the name) and kill the shell running it.
        return "pkill -f '^$PROCESS_NAME'; " +
            // adbd hangs up the shell's process group when the stream closes, which killed the child before
            // setsid had moved it out: ignore the hangup from the start (app_process inherits that), give it
            // its own session, and keep the stream open a moment so it is out before the hangup comes.
            "(trap '' HUP; CLASSPATH=${quote(apk)} setsid nohup app_process /system/bin --nice-name=$PROCESS_NAME " +
            "${ShellMain::class.java.name} ${quote(pkg)} ${quote(token)} ${quote(apk)} >/dev/null 2>&1 &); sleep 1"
    }

    // ---- Pairing, once ----

    /**
     * Opens Wireless debugging and waits for its "Pair device with pairing code" dialog: the notification
     * takes the six digits, so the driver never leaves that dialog (it closes when Settings goes away).
     */
    fun beginPairing(context: Context) {
        val ctx = init(context)
        pairingMdns?.stop()
        pairingHost = null
        pairingPort = -1
        pairingMdns = AdbMdns(ctx, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { host, port ->
            if (port > 0) {
                pairingHost = host?.hostAddress
                pairingPort = port
            }
        }.also { it.start() }
        notifyPairing(ctx, ctx.getString(R.string.car_apps_pair_notification_text))
        openWirelessDebugging(ctx)
    }

    /** The code typed into the notification. */
    internal fun pair(context: Context, code: String) {
        val ctx = init(context)
        _status.value = Status.STARTING
        notifyPairing(ctx, ctx.getString(R.string.car_apps_pairing), withReply = false)
        Thread({
            val until = SystemClock.elapsedRealtime() + CONNECT_TIMEOUT_MS
            while (pairingPort <= 0 && SystemClock.elapsedRealtime() < until) Thread.sleep(200)
            val port = pairingPort
            val ok = port > 0 && runCatching {
                LocalAdb.get(ctx).pair(pairingHost ?: "127.0.0.1", port, code.trim())
            }.onFailure { logger?.log("pairing failed: $it") }.getOrDefault(false)
            pairingMdns?.stop()
            pairingMdns = null
            if (ok) {
                LocalAdb.get(ctx).markPaired()
                logger?.log("paired with this phone's Wireless debugging")
                notifyPairing(ctx, ctx.getString(R.string.car_apps_paired), withReply = false)
                _status.value = Status.NOT_RUNNING
                start(ctx)
            } else {
                if (port <= 0) logger?.log("pairing: no pairing dialog found on the network")
                notifyPairing(ctx, ctx.getString(R.string.car_apps_pair_failed))
                _status.value = Status.NEEDS_PAIRING
            }
        }, "adb-pair").apply { isDaemon = true }.start()
    }

    /** Developer options with Wireless debugging highlighted; the page itself has no public intent. */
    fun openWirelessDebugging(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { context.startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Whether Developer options are on at all; Wireless debugging lives there. */
    /**
     * Apps on the car needs Android 11: the service is started over Wireless debugging, which Android 10
     * does not have (and a few display flags it uses arrived in 11-13). On 10 the setup could only fail.
     */
    fun supportedOn(sdk: Int): Boolean = sdk >= android.os.Build.VERSION_CODES.R
    val supported: Boolean get() = supportedOn(android.os.Build.VERSION.SDK_INT)

    fun developerOptionsOn(context: Context): Boolean =
        Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1

    private fun notifyPairing(context: Context, text: String, withReply: Boolean = true) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(PAIR_CHANNEL, context.getString(R.string.car_apps_title), NotificationManager.IMPORTANCE_HIGH),
        )
        val builder = NotificationCompat.Builder(context, PAIR_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(context.getString(R.string.car_apps_pair_notification_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOnlyAlertOnce(true)
            .setAutoCancel(!withReply)
        if (withReply) {
            val reply = PendingIntent.getBroadcast(
                context, 0, Intent(context, PairingCodeReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            val input = RemoteInput.Builder(PairingCodeReceiver.KEY_CODE)
                .setLabel(context.getString(R.string.car_apps_pair_code_hint))
                .build()
            builder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_stat_bridge, context.getString(R.string.car_apps_pair_code_action), reply)
                    .addRemoteInput(input)
                    .build(),
            )
        }
        runCatching { manager.notify(PAIR_NOTIFICATION, builder.build()) }
    }

    // ---- The driver's apps ----

    /** The activity [pkg] opens with, as "pkg/class", or null if the app is not on the phone. */
    fun launchComponent(context: Context, pkg: String): String? =
        context.packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToString()

    /** The driver's chosen apps that are still on the phone. */
    fun carApps(context: Context): List<String> =
        dev.caraalink.settings.AppSettings.carApps(context).filter { launchComponent(context, it) != null }

    /** Every app with a launcher icon, for the picker, by name. */
    fun launchableApps(context: Context): List<Pair<String, String>> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != context.packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    fun label(context: Context, pkg: String): String = runCatching {
        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun prefs(context: Context) = context.getSharedPreferences("app_display", Context.MODE_PRIVATE)

    private const val KEY_TOKEN = "token"
    private const val PROCESS_NAME = "aabridge_shell"
    private const val CONNECT_TIMEOUT_MS = 10_000L
    private const val ATTACH_TIMEOUT_MS = 10_000L
    private const val COMMAND_TIMEOUT_MS = 5_000L
    private const val PAIR_CHANNEL = "car_apps_setup"
    private const val PAIR_NOTIFICATION = 4208
}

/** Takes the pairing code typed into the notification. */
class PairingCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.toString() ?: return
        AppDisplayClient.pair(context, code)
    }

    companion object {
        const val KEY_CODE = "code"
    }
}
