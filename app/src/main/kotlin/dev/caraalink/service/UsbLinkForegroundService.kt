package dev.caraalink.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import dev.caraalink.MainActivity
import dev.caraalink.R
import dev.caraalink.car.CarLeft
import dev.caraalink.car.Fix
import dev.caraalink.car.ParkingLocator
import dev.caraalink.car.TripMonitor
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.link.CarSession
import dev.caraalink.link.SocketTransport
import dev.caraalink.phone.ParkedGuard
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.HotspotDiscovery
import dev.caraalink.wireless.HotspotStatus

/**
 * Keeps the car link alive while the app is in the background: the phone's hotspot, the ports the
 * car connects back to, and the search that tells the car to do so. A partial wake lock keeps the
 * CPU awake; the screen may go off.
 *
 * The name is historical: it runs both links, the USB cable and the hotspot the head unit joins.
 */
class UsbLinkForegroundService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var session: CarSession? = null
    private var stopping = false

    private val wirelessLog by lazy { DiagnosticLogger(this, "wireless") }
    private val phoneLog by lazy { DiagnosticLogger(this, "phone") }
    /** The car's address once it has dialled in; until then the car is unknown. */
    private var carPeer: String? = null
    private var streamed = false
    private var waitTimeout: Runnable? = null
    /** Bumped on every start so a discovery run from the previous attempt stops working. */
    private var discoveryAttempt = 0

    private val stateListener: (ConnectionSnapshot) -> Unit = {
        updateNotification(it)
        ConnectWidget.refresh(this)
        val nowStreaming = it.phase == ConnectionPhase.STREAMING
        if (nowStreaming && !wasStreaming) handler.post { onCarStreaming() }
        wasStreaming = nowStreaming
        if (it.phase == ConnectionPhase.STREAMING) {
            if (it.link == CarLink.HOTSPOT && it.wireless != WirelessPhase.IDLE) handler.post { onStreaming() }
            AppSettings.setCarConnectedOnce(this)
            dev.caraalink.donation.Donation.markConnected(this)
        }
    }

    // Testers report car blackouts on screen lock; this puts the lock next to them in the log.
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) =
            phoneLog.log(intent.action.orEmpty().substringAfterLast('.'))
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        registerReceiver(usbDetachReceiver, IntentFilter(android.hardware.usb.UsbManager.ACTION_USB_ACCESSORY_DETACHED))
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        ConnectionStateHolder.addListener(stateListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "onStartCommand: action=${intent?.action}")
        when (intent?.action) {
            ACTION_START_HOTSPOT -> beginHotspot()
            ACTION_START_USB -> {
                @Suppress("DEPRECATION")
                val accessory = intent.getParcelableExtra<android.hardware.usb.UsbAccessory>(android.hardware.usb.UsbManager.EXTRA_ACCESSORY)
                beginUsb(accessory)
            }
            ACTION_PHONE_SCREEN_START -> startPhoneScreen(
                intent.getIntExtra(EXTRA_RESULT_CODE, 0),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_RESULT_DATA)
                },
            )
            ACTION_SET_MODE -> setMode(
                AppSettings.carModeOf(intent.getStringExtra(EXTRA_MODE)),
            )
            ACTION_SHOW_APP -> intent.getStringExtra(EXTRA_PACKAGE)?.let {
                if (intent.getBooleanExtra(EXTRA_SIDE, false)) showSideApp(it) else showApp(it)
            }
            ACTION_HIDE_APP -> {
                appGuard.stop()
                session?.hideAppScreen()
            }
            ACTION_STOP -> {
                // Set first: nothing reconnects while the car shows "Disconnected" for a moment. The session
                // reports its end (and clears `session`) before this callback, so only `stopping` is checked:
                // a new start in the meantime clears it, and that one must not be torn down.
                stopping = true
                val s = session
                if (s == null) stopSelfCleanly() else s.stopWithNotice { handler.post { if (stopping) stopSelfCleanly() } }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        cancelHotspotOff()
        tripMonitor.stop()
        stopPhoneScreen("service stopped", restoreForeground = false, askAgain = false)
        appGuard.stop()
        cancelWaitTimeout()
        session?.stop()
        session = null
        ConnectionStateHolder.removeListener(stateListener)
        ConnectWidget.refresh(this)
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(usbDetachReceiver) }
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // --- the phone's own screen on the car, parked only ---

    private var projection: MediaProjection? = null
    private val parkedGuard by lazy {
        ParkedGuard(this) { kmh ->
            handler.post {
                // The guard hands the car back to Android Auto, and the app follows.
                AppSettings.setCarMode(this, AppSettings.CarMode.AA)
                stopPhoneScreen("car moving at $kmh km/h", askAgain = false)
                session?.switchToAa()
            }
        }
    }
    private fun guarded() = AppSettings.limitPhoneWhileDriving(this)

    // --- the driver's phone apps on the car (appdisplay/) ---

    /** Closes anything but navigation once the car moves, like the phone screen's guard. */
    private val appGuard: ParkedGuard by lazy {
        ParkedGuard(this) { kmh ->
            handler.post {
                val client = dev.caraalink.appdisplay.AppDisplayClient
                val pkg = ConnectionStateHolder.snapshot.appScreen
                val small = session?.sideApp
                if (pkg == null && small == null) {
                    appGuard.stop()
                    return@post
                }
                val mainOk = pkg == null || client.isNavigation(pkg)
                val smallOk = small == null || client.isNavigation(small)
                if (mainOk && smallOk) return@post
                phoneLog.log("app on the car: closed, car moving at $kmh km/h")
                appGuard.stop()
                // The small panel's own app gives way to the map, without forgetting the driver's pick.
                if (!smallOk) client.navigationApp(this)?.let { session?.openSideApp(it, remember = false) }
                if (!mainOk) {
                    // Without Android Auto there is nothing to fall back to but a map.
                    if (AppSettings.carMode(this) == AppSettings.CarMode.APPS) {
                        client.navigationApp(this)?.let { session?.openAppsHome(it) }
                    } else {
                        session?.hideAppScreen()
                    }
                }
                // The driver is looking at the car, not the phone.
                session?.carNotice(getString(R.string.car_apps_moving))
            }
        }
    }

    private fun showApp(pkg: String) {
        val nav = dev.caraalink.appdisplay.AppDisplayClient.isNavigation(pkg)
        if (!nav && guarded() && !appGuard.mayStart()) {
            phoneLog.log("app on the car: $pkg refused, car moving")
            session?.carNotice(getString(R.string.car_apps_moving_refused))
            return
        }
        // One thing on the car at a time: the phone screen gives way to the app.
        stopPhoneScreen("phone app on the car", askAgain = false)
        session?.showAppScreen(pkg)
        guardApps(pkg, session?.sideApp)
    }

    /** The guard runs while the main area or the small panel holds anything but navigation. */
    private fun guardApps(main: String?, small: String?) {
        val client = dev.caraalink.appdisplay.AppDisplayClient
        val other = listOfNotNull(main, small).any { !client.isNavigation(it) }
        if (other && guarded()) appGuard.start() else appGuard.stop()
    }

    /** [pkg] in the dashboard's small panel: navigation always, anything else only while parked. */
    private fun showSideApp(pkg: String) {
        val nav = dev.caraalink.appdisplay.AppDisplayClient.isNavigation(pkg)
        if (!nav && guarded() && !appGuard.mayStart()) {
            phoneLog.log("app on the car: $pkg refused for the small panel, car moving")
            session?.carNotice(getString(R.string.dash_side_refused))
            return
        }
        session?.openSideApp(pkg)
        guardApps(ConnectionStateHolder.snapshot.appScreen, pkg)
    }

    /** The driver picked a mode on Home while the car is connected. */
    private fun setMode(mode: AppSettings.CarMode) {
        AppSettings.setCarMode(this, mode)
        val s = session ?: return
        if (!s.canShowPhone) return
        phoneLog.log("mode: $mode")
        when (mode) {
            AppSettings.CarMode.AA -> {
                stopPhoneScreen("switched to Android Auto", askAgain = false)
                cancelPhoneConsent()
                s.switchToAa()
            }
            AppSettings.CarMode.APPS -> {
                stopPhoneScreen("switched to apps without Android Auto", askAgain = false)
                cancelPhoneConsent()
                s.switchToApps()
            }
            AppSettings.CarMode.PHONE -> if (projection == null) s.askForPhoneScreen()
        }
    }

    /** Shown when Home is not in front: Android's prompt needs an activity. */
    private fun notifyPhoneConsent() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(PHONE_CHANNEL_ID, getString(R.string.mode_phone), NotificationManager.IMPORTANCE_HIGH),
        )
        val open = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_ASK_PHONE_SCREEN, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, PHONE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(getString(R.string.notif_phone_consent_title))
            .setContentText(getString(R.string.notif_phone_consent_text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { manager.notify(PHONE_NOTIFICATION_ID, n) }
    }

    /**
     * The hotspot went off mid-drive -- in a Xiaomi driver's log, six of seven wireless drops -- and
     * the car cannot be told: the link to it is what went. So the phone says it, loudly, once.
     */
    private fun notifyHotspotOff() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(HOTSPOT_CHANNEL_ID, getString(R.string.notif_hotspot_channel), NotificationManager.IMPORTANCE_HIGH),
        )
        // The tap opens the page that turns the hotspot back on, and holds the "turn off automatically" switch.
        val tether = Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val target = if (tether.resolveActivity(packageManager) != null) tether
        else Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = PendingIntent.getActivity(this, 2, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, HOTSPOT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(getString(R.string.notif_hotspot_off_title))
            .setContentText(getString(R.string.notif_hotspot_off_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(getString(R.string.notif_hotspot_off_text)))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { manager.notify(HOTSPOT_NOTIFICATION_ID, n) }
    }

    private fun cancelHotspotOff() =
        getSystemService(NotificationManager::class.java).cancel(HOTSPOT_NOTIFICATION_ID)

    private fun cancelPhoneConsent() =
        getSystemService(NotificationManager::class.java).cancel(PHONE_NOTIFICATION_ID)

    /**
     * [resultCode]/[data] are the driver's answer to Android's screen-capture prompt. Android 14
     * wants the mediaProjection service type in place before the projection is taken.
     */
    private fun startPhoneScreen(resultCode: Int, data: Intent?) {
        val s = session
        // Any start command must reach startForeground, or Android kills the app.
        startForegroundWithMic(withProjection = data != null && s?.canShowPhone == true)
        if (data == null || s == null || !s.canShowPhone || projection != null) {
            phoneLog.log("phone screen: not started (consent=${data != null} car=${s?.canShowPhone} running=${projection != null})")
            return
        }
        if (guarded() && !parkedGuard.mayStart()) {
            phoneLog.log("phone screen: refused, car moving at ${parkedGuard.lastSpeedKmh()} km/h")
            toast(R.string.phone_screen_moving)
            startForegroundWithMic()
            return
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val p = runCatching { mpm.getMediaProjection(resultCode, data) }
            .onFailure { phoneLog.log("phone screen: projection refused: $it") }.getOrNull()
        if (p == null) {
            startForegroundWithMic()
            return
        }
        p.registerCallback(object : MediaProjection.Callback() {
            // The driver can end it from the status bar too.
            override fun onStop() { handler.post { if (projection === p) stopPhoneScreen("projection ended") } }
        }, handler)
        projection = p
        cancelPhoneConsent()
        s.showPhoneScreen(p)
        if (guarded()) parkedGuard.start()
        phoneLog.log("phone screen: on the car")
    }

    /**
     * [askAgain]: still in the phone screen mode with the car connected, so the car goes back to
     * asking and the driver gets the prompt again.
     */
    private fun stopPhoneScreen(reason: String, restoreForeground: Boolean = true, askAgain: Boolean = true) {
        val p = projection ?: return
        projection = null
        parkedGuard.stop()
        phoneLog.log("phone screen: off ($reason)")
        if (reason.startsWith("car moving")) toast(R.string.phone_screen_moving)
        session?.hidePhoneScreen()
        runCatching { p.stop() }
        // Drop the mediaProjection type again; Android stops a service that keeps it without a projection.
        if (restoreForeground && !stopping) runCatching { startForegroundWithMic() }
        if (askAgain && !stopping && AppSettings.carMode(this) == AppSettings.CarMode.PHONE) session?.askForPhoneScreen()
    }

    private fun toast(text: Int) = handler.post { android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show() }

    /**
     * Android 14 refuses a microphone- or location-typed start from the background, so fall back
     * type by type to connectedDevice alone rather than failing the session. Location lets the
     * parking note (car/CarLeft.kt) and the parked guard read GPS while the phone is locked.
     */
    private fun startForegroundWithMic(withProjection: Boolean = false) {
        val notification = buildNotification(ConnectionStateHolder.snapshot)
        lastNotifiedText = statusText(ConnectionStateHolder.snapshot)
        val projectionType = if (withProjection) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        val base = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or projectionType
        val micGranted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val locationGranted = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        // The microphone type only exists from Android 11; on 10 it's an undeclared type and throws.
        val mic = if (micGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        val location = if (locationGranted) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        val tries = listOf(base or mic or location, base or mic, base or location).filter { it != base }.distinct()
        for (type in tries) {
            try {
                startForeground(NOTIFICATION_ID, notification, type)
                phoneLog.log("service started with microphone=${type and mic != 0} location=${type and location != 0}")
                return
            } catch (e: SecurityException) {
                Log.w(TAG, "startForeground type $type refused -- trying fewer types", e)
            }
        }
        phoneLog.log("service started without microphone or location (mic=$micGranted location=$locationGranted)")
        startForeground(NOTIFICATION_ID, notification, base)
    }

    /**
     * The phone is a hotspot and the head unit joined it. The car has to reach *us*: the session's
     * listening sockets are the whole entry point, and whatever dials in first is taken to be the
     * car. Only started by the driver -- the ports are reachable by anyone on the hotspot.
     */
    private fun beginHotspot() {
        startForegroundWithMic()
        // A second tap while already waiting or connected must not tear down the search in progress.
        if (session != null && !stopping) {
            wirelessLog.log("start HOTSPOT: already running, ignored")
            return
        }
        wirelessLog.log("start HOTSPOT: waiting for the car to reach ${SocketTransport.PORTS}")
        stopping = false
        resetCarLeft()
        acquireWakeLock()
        cancelWaitTimeout()
        carPeer = null
        streamed = false
        discoveryAttempt++
        ConnectionStateHolder.update {
            it.copy(link = CarLink.HOTSPOT, wireless = WirelessPhase.WAITING_HOTSPOT,
                phase = ConnectionPhase.DISCONNECTED,
                hotspotAddress = HotspotDiscovery.hotspotAddress(), hotspotStatus = HotspotStatus.SEARCHING)
        }
        startSession()
        // Another phone-link app (the head unit's own, often) holds every port: the car would dial it,
        // not us, so searching and greeting the car cannot help. Say so instead of waiting two minutes.
        if (!SocketTransport.listening) {
            wirelessLog.log("hotspot: every port is taken by another app -- not searching")
            ConnectionStateHolder.update { it.copy(hotspotStatus = HotspotStatus.PORTS_BUSY) }
            endWaiting(WirelessPhase.NOT_FOUND)
            return
        }
        armWaitTimeout(HOTSPOT_TIMEOUT_MS) { endWaiting(WirelessPhase.NOT_FOUND) }
        // The car is on our network but not dialling, so go and find it: it is a DHCP client and
        // Android will not say who it is. Runs on its own thread -- mDNS waits are long.
        armHotspotDiscovery()
    }

    /**
     * mDNS first, then a bounded sweep of our own /24, then CarbitLink's "connect back" hello.
     * Cancelled as soon as the session streams or stops, so a slow sweep never outlives the
     * session that asked for it.
     */
    private fun armHotspotDiscovery(attempt: Int = 1) {
        val generation = discoveryAttempt
        Thread({
            val started = System.currentTimeMillis()
            // No address of our own at all: the hotspot itself is off, not just the car missing.
            val hotspotOff = HotspotDiscovery.localNetworks().isEmpty()
            var reply: Int? = null
            val target = HotspotDiscovery.findAndGreet(
                log = { line -> wirelessLog.log(line) },
                mdnsLookup = { timeout -> HotspotDiscovery.mdnsLookup(this, timeout) { line -> wirelessLog.log(line) } },
                networks = HotspotDiscovery.sweepableNetworks(
                    HotspotDiscovery.localNetworks(),
                    HotspotDiscovery.activeWifiInterface(this),
                ),
                cancelled = { stopping || streamed || discoveryAttempt != generation },
                onHello = { reply = it },
            )
            val elapsed = System.currentTimeMillis() - started
            handler.post {
                if (stopping || streamed || discoveryAttempt != generation) return@post
                if (target != null) {
                    wirelessLog.log("hotspot: found ${target.host}:${target.port} (${elapsed}ms)")
                    val silent = reply == dev.caraalink.wireless.CarHello.NO_REPLY
                    ConnectionStateHolder.update {
                        it.copy(hotspotStatus = if (silent) HotspotStatus.SILENT else HotspotStatus.GREETED, hotspotPeer = target.host)
                    }
                    // Keep asking: a head unit that has just shown its phone-link page may take a
                    // moment before it will act on the hello, and a silent one is busy, not gone.
                    val delay = HotspotDiscovery.nextRetryMs(attempt, silent)
                    if (delay != null) {
                        wirelessLog.log("hotspot: asking again in ${delay}ms (attempt ${attempt + 1}${if (silent) ", car silent" else ""})")
                        handler.postDelayed({ retryHotspotDiscovery(generation, attempt + 1) }, delay)
                    } else {
                        wirelessLog.log("hotspot: stopped asking after $attempt attempt(s)")
                    }
                    return@post
                }
                ConnectionStateHolder.update {
                    it.copy(hotspotAddress = HotspotDiscovery.hotspotAddress() ?: it.hotspotAddress,
                        hotspotStatus = if (hotspotOff) HotspotStatus.HOTSPOT_OFF else HotspotStatus.NOT_FOUND)
                }
                if (hotspotOff) notifyHotspotOff() else cancelHotspotOff()
                val delay = HotspotDiscovery.nextRetryMs(attempt, silent = false)
                if (delay != null) {
                    wirelessLog.log("hotspot: retrying in ${delay}ms (attempt ${attempt + 1}/${HotspotDiscovery.MAX_ATTEMPTS})")
                    handler.postDelayed({ retryHotspotDiscovery(generation, attempt + 1) }, delay)
                } else {
                    wirelessLog.log("hotspot: gave up looking for the car after $attempt attempt(s)")
                }
            }
        }, "hotspot-discovery").apply { isDaemon = true }.start()
    }

    /** A retry queued before the car dialled in (or before a stop) must not start another sweep. */
    private fun retryHotspotDiscovery(generation: Int, attempt: Int) {
        if (stopping || streamed || discoveryAttempt != generation) return
        armHotspotDiscovery(attempt)
    }

    // --- USB cable: the phone is the head unit's AOA accessory, as with CarbitLink's own app ---

    /** Unplugged: end the cable session; a hotspot session is left alone. */
    private val usbDetachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (ConnectionStateHolder.snapshot.link != CarLink.USB) return
            phoneLog.log("USB: cable unplugged")
            onCarGone(forGood = true)
            stopping = true
            stopSelfCleanly()
        }
    }

    /**
     * The car's USB port opened AA Bridge. Replaces any hotspot wait or session: one link at a
     * time, and the cable is what the driver just chose. Android Auto keeps running and the new
     * session takes it over.
     */
    private fun beginUsb(accessory: android.hardware.usb.UsbAccessory?) {
        startForegroundWithMic()
        if (accessory == null) {
            phoneLog.log("USB: start without an accessory -- ignored")
            if (session == null) stopSelf()
            return
        }
        phoneLog.log("USB: ${accessory.manufacturer}/${accessory.model} attached")
        stopping = false
        resetCarLeft()
        acquireWakeLock()
        cancelWaitTimeout()
        discoveryAttempt++
        session?.stop()
        session = null
        ConnectionStateHolder.update {
            it.copy(link = CarLink.USB, wireless = WirelessPhase.IDLE, phase = ConnectionPhase.DISCONNECTED, hotspotStatus = HotspotStatus.IDLE)
        }
        lateinit var s: CarSession
        val startedAt = android.os.SystemClock.elapsedRealtime()
        s = CarSession(this, { reason ->
            handler.post {
                if (session !== s) return@post
                phoneLog.log("USB session ended: $reason")
                val now = android.os.SystemClock.elapsedRealtime()
                if (dev.caraalink.link.LinkTrouble.onUsbEnded(reason, now - startedAt, now)) {
                    phoneLog.log("USB: flaky (${dev.caraalink.link.LinkTrouble.SHORT_DROPS} short drops in 5 min) -- the cable or the port")
                }
                session = null
                onCarGone(forGood = true)
                stopping = true
                stopSelfCleanly()
            }
        }, accessory)
        session = s
        s.onNeedsPhoneConsent = { handler.post { if (session === s) notifyPhoneConsent() } }
        if (!s.start()) {
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = getString(R.string.usb_open_failed)) }
            session = null
            stopping = true
            stopSelfCleanly()
        }
    }

    private fun startSession() {
        session?.stop()
        session = null
        lateinit var s: CarSession
        s = CarSession(this, { reason -> handler.post { if (session === s) onSessionEnded(reason) } })
        session = s
        s.onNeedsPhoneConsent = { handler.post { if (session === s) notifyPhoneConsent() } }
        s.start()
    }

    /** The car dialled in: nothing left to search for. */
    private fun onStreaming() {
        val peer = SocketTransport.lastPeer?.hostAddress
        if (peer != null && carPeer == null) {
            carPeer = peer
            wirelessLog.log("hotspot: the car dialled in from $peer")
        }
        // A session that streams is never abandoned to the waiting timeout.
        cancelWaitTimeout()
        streamed = true
        // Stops any discovery run still in flight: the car is here.
        discoveryAttempt++
        wirelessLog.log("hotspot: streaming to '${ConnectionStateHolder.snapshot.carName ?: "the car"}'")
        cancelHotspotOff()
        ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.IDLE, hotspotStatus = HotspotStatus.IDLE) }
    }

    /** The car closed its connections: reopen the ports and let it dial again. */
    private fun onSessionEnded(reason: String) {
        stopPhoneScreen("car link ended", askAgain = false)
        cancelPhoneConsent()
        session = null
        if (stopping) return
        wirelessLog.log("wireless session ended: $reason")
        // The car may only be restarting; whether it left for good is known when the window runs out.
        // Only a session that streamed: a failed redial later in the window may be after the driver walked off.
        if (streamed) onCarGone(forGood = false)
        discoveryAttempt++
        streamed = false
        startSession()
        ConnectionStateHolder.update {
            it.copy(wireless = WirelessPhase.WAITING_HOTSPOT, phase = ConnectionPhase.DISCONNECTED)
        }
        armWaitTimeout(RECONNECT_WINDOW_MS) { endWaiting(WirelessPhase.IDLE) }
        armHotspotDiscovery()
    }

    private fun endWaiting(phase: WirelessPhase) {
        wirelessLog.log("wireless ended: $phase")
        // IDLE is the reconnect window running out after a drive; NOT_FOUND never found the car.
        if (phase == WirelessPhase.IDLE && everStreamed) carLeft = true
        ConnectionStateHolder.update { it.copy(wireless = phase) }
        stopping = true
        stopSelfCleanly()
    }

    private fun armWaitTimeout(ms: Long, onTimeout: () -> Unit) {
        cancelWaitTimeout()
        val r = Runnable { waitTimeout = null; onTimeout() }
        waitTimeout = r
        handler.postDelayed(r, ms)
    }

    private fun cancelWaitTimeout() {
        waitTimeout?.let { handler.removeCallbacks(it) }
        waitTimeout = null
    }

    // --- the car left: where it is parked, and the hotspot still on (car/CarLeft.kt) ---

    private val parkingLocator by lazy { ParkingLocator(this) }
    private val tripMonitor by lazy { TripMonitor(this) }
    @Volatile private var wasStreaming = false
    /** This run has had the car on screen at least once. */
    private var everStreamed = false
    /** The link ended because the car went, not because the driver tapped Disconnect. */
    private var carLeft = false
    private var parkingFix: Fix? = null
    /** Bumped to drop a location fix that is still on its way from an older capture. */
    private var parkingCapture = 0
    private var capturing = false
    /** Set when the service stopped before the fix arrived: the note goes out when it does. */
    private var reportOnFix: CarLink? = null

    private fun onCarStreaming() {
        // Rest, phone and weather reminders run from the first picture until the service stops.
        tripMonitor.start()
        everStreamed = true
        carLeft = false
        forgetParking()
        CarLeft.clear(this)
    }

    /**
     * The car's link dropped after a drive. The phone is still in the car right now, so its
     * location is taken now; [forGood] when nothing will reconnect (the USB cable).
     */
    private fun onCarGone(forGood: Boolean) {
        if (!everStreamed) return
        if (forGood) carLeft = true
        val gen = ++parkingCapture
        capturing = true
        parkingFix = null
        parkingLocator.capture { fix ->
            if (gen != parkingCapture) return@capture
            capturing = false
            parkingFix = fix
            reportOnFix?.let { link ->
                reportOnFix = null
                CarLeft.onCarLeft(applicationContext, streamed = true, carLeft = true, link = link, spot = fix)
            }
        }
    }

    private fun forgetParking() {
        parkingCapture++
        capturing = false
        parkingFix = null
        reportOnFix = null
    }

    private fun reportCarLeft(link: CarLink) {
        if (everStreamed && carLeft && capturing) {
            reportOnFix = link
        } else {
            CarLeft.onCarLeft(applicationContext, everStreamed, carLeft, link, parkingFix)
        }
        everStreamed = false
        carLeft = false
    }

    private fun resetCarLeft() {
        everStreamed = false
        carLeft = false
        forgetParking()
    }

    private var cleaningUp = false

    private fun stopSelfCleanly() {
        // A session stopped in here reports ERROR, which reaches the state listener and calls back in.
        if (cleaningUp) return
        cleaningUp = true
        try {
            cleanUp()
        } finally {
            cleaningUp = false
        }
    }

    private fun cleanUp() {
        reportCarLeft(ConnectionStateHolder.snapshot.link)
        tripMonitor.stop()
        stopPhoneScreen("link stopped", restoreForeground = false, askAgain = false)
        cancelPhoneConsent()
        cancelWaitTimeout()
        discoveryAttempt++
        session?.stop()
        session = null
        dev.caraalink.aa.AaSessionProbe.active?.let { probe ->
            if (dev.caraalink.aa.AaSessionProbe.isOwnedBySession(probe)) probe.stop()
        }
        // Waiting ends with the service; NOT_FOUND stays for Home.
        ConnectionStateHolder.update {
            it.copy(link = CarLink.NONE,
                wireless = if (it.wireless == WirelessPhase.WAITING_HOTSPOT) WirelessPhase.IDLE else it.wireless)
        }
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "caraalink:car-link").apply {
            setReferenceCounted(false)
            acquire(/* no timeout — released explicitly on stop/destroy */)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.fgs_channel), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** What the notification last said; snapshots change many times a second and Android 15 drops most of those posts. */
    private var lastNotifiedText: String? = null

    private fun updateNotification(snapshot: ConnectionSnapshot) {
        val text = statusText(snapshot) + snapshot.driveLine().orEmpty()
        if (text == lastNotifiedText) return
        lastNotifiedText = text
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(snapshot))
    }

    private fun buildNotification(snapshot: ConnectionSnapshot): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, UsbLinkForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        // While driving the second line is the next turn or the song, from Android Auto itself.
        val drive = snapshot.driveLine()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(if (drive != null) statusText(snapshot) else getString(R.string.app_name))
            .setContentText(drive ?: statusText(snapshot))
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.fgs_stop), stopIntent)
            .build()
    }

    // Drivers see this on every drive, so plain words; the raw error stays in the logs.
    private fun statusText(snapshot: ConnectionSnapshot): String = when {
        snapshot.phase == ConnectionPhase.STREAMING && snapshot.link == CarLink.USB -> getString(R.string.fgs_connected_usb, snapshot.carName ?: "")
        snapshot.phase == ConnectionPhase.STREAMING -> getString(R.string.fgs_connected_wireless, snapshot.carName ?: "")
        else -> getString(R.string.fgs_waiting_car)
    }

    companion object {
        private const val TAG = "UsbLinkForegroundService"
        private const val CHANNEL_ID = "usb_link"
        private const val NOTIFICATION_ID = 1
        private const val RECONNECT_WINDOW_MS = 120_000L
        /** Long enough to open the car's phone-link page and join the hotspot by hand. */
        private const val HOTSPOT_TIMEOUT_MS = 120_000L
        /** mDNS plus a /24 sweep takes seconds; several passes cover a car that was still booting. */

        const val ACTION_STOP = "dev.caraalink.service.action.STOP"
        const val ACTION_START_HOTSPOT = "dev.caraalink.service.action.START_HOTSPOT"
        const val ACTION_START_USB = "dev.caraalink.service.action.START_USB"
        const val ACTION_PHONE_SCREEN_START = "dev.caraalink.service.action.PHONE_SCREEN_START"
        const val ACTION_SET_MODE = "dev.caraalink.service.action.SET_MODE"
        const val EXTRA_MODE = "mode"
        const val ACTION_SHOW_APP = "dev.caraalink.service.action.SHOW_APP"
        const val ACTION_HIDE_APP = "dev.caraalink.service.action.HIDE_APP"
        const val EXTRA_PACKAGE = "package"
        /** With [ACTION_SHOW_APP]: in the dashboard's small panel, not the main area. */
        const val EXTRA_SIDE = "side"
        private const val PHONE_CHANNEL_ID = "phone_screen"
        private const val PHONE_NOTIFICATION_ID = 5
        private const val HOTSPOT_CHANNEL_ID = "hotspot_off"
        private const val HOTSPOT_NOTIFICATION_ID = 6
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
    }
}
