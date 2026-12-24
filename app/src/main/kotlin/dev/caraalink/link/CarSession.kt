package dev.caraalink.link

import android.content.Context
import android.util.Log
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionStateHolder

import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings
import dev.caraalink.video.CarDisplay
import dev.caraalink.video.CarScreen
import dev.caraalink.video.CarVideoEncoder
import org.json.JSONObject
import java.util.ArrayDeque

/**
 * One connection to the head unit over the phone's hotspot: the car's TCP connections, PXC
 * control, mirror control/data, H.264 encoder and what's on the car screen.
 */
class CarSession(
    private val context: Context,
    private val onEnded: (String) -> Unit,
    /** Set for a USB cable session (the phone is the head unit's AOA accessory); null for the hotspot. */
    private val accessory: android.hardware.usb.UsbAccessory? = null,
) : MirrorHost {

    private val logger = DiagnosticLogger(context, "car-session")
    private var transport: CarTransport? = null
    private var config: CaptureConfig? = null
    private var lastBitRate: Int = -1
    /** What the running encoder is set to now: [lastBitRate], or lower while the phone is hot. */
    private var liveBitRate: Int = -1
    /** The hotspot: the Wi-Fi radio carries the stream as well, so heat is capped one step sooner. */
    private val wireless = accessory == null
    private val thermalListener = android.os.PowerManager.OnThermalStatusChangedListener { onThermalStatus(it) }
    private var encoder: CarVideoEncoder? = null
    private var pxc: PxcChannel? = null
    private val features = CarFeatures(context)
    // In the app's language (Settings → Language), not the phone's: the car's screens are AA Bridge's own.
    private val display = CarDisplay(dev.caraalink.LocaleWrap.wrap(context), onOpenAa = { openAndroidAuto() })

    /** The driver left Android Auto on purpose; stay on Closed until they tap to reopen. */
    private fun closeAa() {
        aaWatchdog.removeCallbacksAndMessages(null)
        stopOwnedProbe()
        display.showStatus(CarScreen.CLOSED)
    }

    @Volatile private var released = false

    private val frameLock = Any()
    @Volatile private var dataStream: MirrorStream? = null
    private var codecConfig: ByteArray? = null
    private var configSent = false
    private val pullQueue = ArrayDeque<ByteArray>()
    private var framesSent = 0L
    private var framesEncoded = 0L
    private var frameRequests = 0L
    private var pendingRequests = 0
    private var waitingForKey = true

    /** Opens the ports the car connects to; the car shows up on its first CLIENT_INFO. */
    /** Music started on the phone: ask the car for Bluetooth audio again, as CarbitLink's app does. */
    private val playbackCallback = object : android.media.AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<android.media.AudioPlaybackConfiguration>) {
            val playing = configs.any { it.audioAttributes.usage == android.media.AudioAttributes.USAGE_MEDIA }
            if (playing && !mediaPlaying) acquireBluetoothAudio(true)
            val changed = playing != mediaPlaying
            mediaPlaying = playing
            // Bluetooth audio and the hotspot share a radio: the video gives way while music plays.
            if (changed) applyLiveBitRate()
        }
    }
    @Volatile private var mediaPlaying = false

    private fun acquireBluetoothAudio(playing: Boolean) {
        val body = JSONObject().put("sendPlayEvent", playing).toString().toByteArray(Charsets.UTF_8)
        if (pxc?.sendP2C(PxcChannel.ACQUIRE_BT_A2DP, body) != true) logger.log("ACQUIRE_BT_A2DP: P2C channel not open yet")
    }

    /** False only when the USB accessory could not be opened; the hotspot always starts. */
    fun start(): Boolean {
        context.getSystemService(android.media.AudioManager::class.java)
            .registerAudioPlaybackCallback(playbackCallback, android.os.Handler(android.os.Looper.getMainLooper()))
        dev.caraalink.aa.AaReconnectBus.onCarColorChanged = { display.refreshColor() }
        // Android Auto's own word that music started, beside the phone's playback callback.
        dev.caraalink.aa.AaReconnectBus.onAaMediaPlaying = { acquireBluetoothAudio(true) }
        dev.caraalink.diagnostics.PerfStats.beginSession()
        // A reconnect mid-drive: what the last session counted goes into the trip book before the reset.
        dev.caraalink.car.TripLog.flush(context)
        dev.caraalink.car.DriveStats.reset(System.currentTimeMillis())
        dev.caraalink.car.TripLog.begin(context, System.currentTimeMillis())
        runCatching { context.getSystemService(android.os.PowerManager::class.java)?.addThermalStatusListener(thermalListener) }
        features.start()
        val usb = accessory
        if (usb != null) {
            val conn = dev.caraalink.usb.UsbAccessoryConnection.open(context, usb)
            if (conn == null) {
                logger.log("USB: openAccessory failed for ${usb.manufacturer}/${usb.model}")
                release()
                return false
            }
            logger.log("USB: ${usb.manufacturer}/${usb.model} opened, starting the ADB link")
            transport = AdbTransport(conn, logger, channels(), ::onTransportClosed).also { it.start() }
            return true
        }
        transport = SocketTransport(logger, channels(), ::onTransportClosed, allowLan = true).also { it.start() }
        return true
    }

    private fun channels(): (String) -> StreamHandler? {
        val pxc = PxcChannel(logger, { info -> onClientInfo(info) }, features::replyBody).also { this.pxc = it }
        val ctrl = MirrorControlChannel(logger, this, context, clamp = { cfg -> cfg.clampedTo(streamLimits()) })
        val data = MirrorDataChannel(logger, this)
        return { service ->
            when (service) {
                "tcp:10922" -> pxc
                "tcp:10921" -> ctrl
                "tcp:10920" -> data
                else -> null
            }
        }
    }

    /**
     * Settings > Video > Lighter stream, plus whatever the phone's thermal state demands. Read per
     * request, not once, so toggling it -- or the phone getting hot -- rebuilds the encoder on the
     * car's next `CONFIG_CAPTURE` instead of needing a reconnect.
     */
    fun streamLimits(): StreamLimits? {
        val thermal = effectiveThermal(thermalStatus())
        val thermalCap = ThermalPolicy.limitsFor(thermal, wireless)
        if (thermalCap != null) logger.log("thermal status $thermal -- capping the stream")
        val presetCap = if (dev.caraalink.settings.AppSettings.lightStream(context)) StreamLimits() else null
        return tightest(presetCap, thermalCap)
    }

    /** 0 on anything before Android 10, which is the only version without thermal status. */
    private fun thermalStatus(): Int = runCatching {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return@runCatching 0
        context.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus ?: 0
    }.getOrDefault(0)

    /**
     * The phone got hotter or cooler mid-drive. The car may not send another `CONFIG_CAPTURE` for the
     * whole trip, so waiting for one let the phone keep heating at full bitrate. Only the bitrate moves
     * here: rebuilding the encoder mid-AA tears the surface AA is streaming into.
     */
    private fun onThermalStatus(osStatus: Int) = applyLiveBitRate(osStatus)

    /** The thermal listener, the playback callback and a new encoder each set the bitrate. */
    private val bitRateLock = Any()

    /**
     * Sets the running encoder to what the phone's heat ([ThermalPolicy]) and Bluetooth audio over the
     * hotspot ([BluetoothAudioPolicy]) allow, whichever is lower. Called on a thermal change, when
     * music starts or stops, and after the encoder is rebuilt.
     */
    private fun applyLiveBitRate(osStatus: Int = thermalStatus()) {
        synchronized(bitRateLock) { applyLiveBitRateLocked(osStatus) }
    }

    private fun applyLiveBitRateLocked(osStatus: Int) {
        val enc = encoder ?: return
        val status = effectiveThermal(osStatus)
        val thermal = ThermalPolicy.liveBitRate(lastBitRate, status, wireless)
        val target = BluetoothAudioPolicy.liveBitRate(
            thermal, BluetoothAudioPolicy.maxBitRate(wireless, mediaPlaying),
        )
        if (target == liveBitRate || target <= 0) return
        logger.log(
            "thermal status $status (os $osStatus, battery ${batteryTempC() ?: "?"}C), " +
                "music ${if (mediaPlaying) "playing" else "stopped"} -- bitrate ${liveBitRate}bps -> ${target}bps",
        )
        enc.setBitRate(target)
        liveBitRate = target
    }

    /** The hotter of what the OS reports and what the battery says; some ROMs never report at all. */
    private fun effectiveThermal(osStatus: Int): Int = maxOf(osStatus, ThermalPolicy.statusFromBattery(batteryTempC()))

    /** Battery temperature in °C for the drive log, or null when the phone does not report it. */
    private fun batteryTempC(): Float? = runCatching {
        val battery = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        battery?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE }?.div(10f)
    }.getOrNull()

    private fun onTransportClosed(reason: String) {
        Log.i(TAG, "transport closed: $reason")
        release()
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = reason) }
        onEnded(reason)
    }

    fun stop() {
        transport?.stop("stopped by user") ?: release()
    }

    /**
     * The driver's own Disconnect: puts "Disconnected from the phone" on the car screen first, so the
     * head unit is not left on a frozen frame, then stops. Without a car taking frames it stops at once.
     */
    fun stopWithNotice(onDone: () -> Unit) {
        if (dataStream == null) {
            stop()
            onDone()
            return
        }
        logger.log("showStatus DISCONNECTED before stopping")
        display.hidePhone()
        display.hideApp()
        display.showStatus(CarScreen.DISCONNECTED)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        // A still screen gives the encoder nothing to send, so ask for a whole frame once it is drawn.
        main.postDelayed({ encoder?.requestKeyFrame() }, NOTICE_KEYFRAME_MS)
        main.postDelayed({ stop(); onDone() }, NOTICE_MS)
    }

    private fun release() {
        released = true
        dev.caraalink.appdisplay.AppDisplayClient.onServiceGone.remove(onShellGone)
        // Without Android Auto nothing else pauses: the apps leave the car with their display and would
        // keep playing on the phone.
        if (appsMode()) dev.caraalink.car.PhoneMedia.pauseAll(context)
        dev.caraalink.car.PhoneMedia.stop()
        runCatching { context.getSystemService(android.os.PowerManager::class.java)?.removeThermalStatusListener(thermalListener) }
        dev.caraalink.diagnostics.PerfStats.endSession(context)
        aaWatchdog.removeCallbacksAndMessages(null)
        pollThread?.interrupt()
        pollThread = null
        AndroidAutoServer.cancelNeedsTap(context)
        dev.caraalink.aa.AaReconnectBus.onVideoSettingsChanged = null
        runCatching { context.getSystemService(android.media.AudioManager::class.java).unregisterAudioPlaybackCallback(playbackCallback) }
        dev.caraalink.aa.AaReconnectBus.onCarColorChanged = null
        dev.caraalink.aa.AaReconnectBus.onAaMediaPlaying = null
        // Android Auto stays up between car connections: the next hotspot session takes it over, and
        // closing it mid-handshake wedges its server ("Already connected" later).
        aaDecoder?.stop()
        aaDecoder = null
        android.os.Handler(android.os.Looper.getMainLooper()).post { features.stop() }
        encoder?.release()
        encoder = null
        display.release()
        ConnectionStateHolder.update { it.copy(phoneScreen = false, needsPhoneConsent = false, nowPlaying = null, nextTurn = null) }
        synchronized(frameLock) { dataStream = null; pullQueue.clear() }
    }

    /** Stops the probe this session started, leaving a Car Preview probe alone. */
    private fun stopOwnedProbe() {
        val probe = dev.caraalink.aa.AaSessionProbe.active ?: return
        if (!dev.caraalink.aa.AaSessionProbe.isOwnedBySession(probe)) {
            logger.log("not stopping the running AA session: this session did not start it")
            return
        }
        dev.caraalink.aa.AaSessionProbe.clearOwnedBySession(probe)
        probe.stop()
    }

    private fun onClientInfo(info: JSONObject) {
        logger.log("Head unit: ${info.optString("HUName")} screenType=${info.optInt("screenType")} " +
            "mirror=${info.optBoolean("supportScreenMirroring")} touch=${info.optBoolean("supportScreenTouch")}")
        ConnectionStateHolder.update {
            val attached = if (it.phase == ConnectionPhase.DISCONNECTED || it.phase == ConnectionPhase.ERROR) ConnectionPhase.ATTACHED else it.phase
            it.copy(carName = info.optString("carBrand").ifBlank { null }, phase = attached, lastError = null)
        }
    }

    // --- car home screen actions ---

    private var aaDecoder: dev.caraalink.aa.AaVideoDecoder? = null

    /**
     * Starts the real AA receiver (dev.caraalink.aa.AaSessionProbe -- the
     * old AaTlsReceiver above this comment used to be wired here, but it's
     * a dead end that never got past a raw TLS handshake; superseded) and
     * shows its decoded video + live touch on the car's own screen, at
     * whatever resolution Settings > Video actually negotiates. Audio plays
     * on the *phone's* speaker -- CarbitLink's own wire protocol doesn't
     * carry audio to the car at all yet (not implemented anywhere, mirroring
     * included), so that's a separate, later piece of work.
     */
    // `active` is null between an old probe stopping and the new one starting on the thread
    // below, so two calls could race through; this flag closes that gap.
    @Volatile private var openingAa = false

    private fun openAndroidAuto() {
        if (released) return
        if (dev.caraalink.aa.AaSessionProbe.active != null) {
            showAaSurface()
            return
        }
        synchronized(this) {
            if (openingAa) {
                logger.log("openAndroidAuto: already opening -- ignoring concurrent call")
                return
            }
            openingAa = true
        }
        display.showStatus(CarScreen.STARTING)
        logger.log("openAndroidAuto: checking 127.0.0.1:5277 before starting")
        Thread({
            if (!AndroidAutoServer.isRunning()) {
                logger.log("openAndroidAuto: server not listening -- waiting for the driver to start it")
                openingAa = false
                main.post {
                    if (released) return@post
                    display.showStatus(CarScreen.WAITING)
                    AndroidAutoServer.notifyNeedsTap(context)
                    startServerPoll(SERVER_POLL_MS)
                }
                return@Thread
            }
            // Gearhead tears down the previous session for ~2s after an exit; don't race it.
            Thread.sleep(2000)
            if (!mayAutoOpenAa(released, display.screen, appsMode())) {
                logger.log("openAndroidAuto: unplugged or closed while starting -- not opening")
                openingAa = false
                return@Thread
            }
            logger.log("openAndroidAuto: starting AA session probe")
            val probe = dev.caraalink.aa.AaSessionProbe(context)
            probe.onEstablished = { AndroidAutoServer.cancelNeedsTap(context) }
            probe.onGaveUp = { main.post { onAaNotResponding() } }
            // Same as the watchdog's no-video path, half a minute sooner.
            probe.onDeaf = {
                main.post {
                    aaWatchdog.removeCallbacks(aaWatchdogTick)
                    dev.caraalink.diagnostics.PerfStats.aaReconnects++
                    stopOwnedProbe()
                    onAaNotResponding()
                }
            }
            dev.caraalink.aa.AaSessionProbe.markOwnedBySession(probe)
            probe.start()
            openingAa = false
            main.post { if (!released) showAaSurface() }
        }, "AA-server-check").start()
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var pollThread: Thread? = null

    /** Server listening but every handshake failed: tell the driver, keep retrying. */
    private fun onAaNotResponding() {
        if (!mayAutoOpenAa(released, display.screen, appsMode())) return
        logger.log("AA handshake retries used up -- server not responding")
        if (!LinkTrouble.aaStuck.value) logger.log("AA stuck: reconnecting the car will not help -- the head unit server needs a restart")
        LinkTrouble.setAaStuck(true)
        display.showStatus(CarScreen.NOT_RESPONDING)
        AndroidAutoServer.notifyNeedsTap(context, notResponding = true)
        startServerPoll(NOT_RESPONDING_RETRY_MS)
    }

    /** While the car waits on the server, check it off the main thread and reopen Android Auto once it's up. */
    private fun startServerPoll(intervalMs: Long) {
        if (released || pollThread?.isAlive == true) return
        pollThread = Thread({
            try {
                while (true) {
                    Thread.sleep(intervalMs)
                    val screen = display.screen
                    val waiting = screen == CarScreen.WAITING || screen == CarScreen.NOT_RESPONDING
                    if (display.mode != CarDisplay.Mode.STATUS || !waiting) return@Thread
                    val running = AndroidAutoServer.isRunning()
                    // Stopped (the driver's Stop head unit server): its next start is a clean one.
                    if (!running && LinkTrouble.aaStuck.value) {
                        logger.log("AA stuck: head unit server stopped -- the next start is clean")
                        LinkTrouble.setAaStuck(false)
                    }
                    if (AndroidAutoServer.shouldAutoOpen(screen, running)) {
                        main.post {
                            if (!released && display.mode == CarDisplay.Mode.STATUS &&
                                AndroidAutoServer.shouldAutoOpen(display.screen, true)
                            ) openAndroidAuto()
                        }
                        return@Thread
                    }
                }
            } catch (_: InterruptedException) {
            }
        }, "AA-server-poll").also { it.isDaemon = true; it.start() }
    }

    /**
     * Auto-recovery for a frozen (not disconnected) AA session: the TCP
     * socket can stay open with no data ever arriving again (head unit
     * reboot on the AA side, a wedged gearhead service, etc.) without
     * throwing anything AaSessionProbe's own reconnect logic would catch --
     * that logic only fires on an actual socket/TLS error. This pings a
     * session whose video went quiet and, if [aaStalled] says it's dead while
     * the car is actually showing the AA screen, tears down and restarts the
     * whole session instead of leaving a dead picture up indefinitely.
     */
    private val aaWatchdog = android.os.Handler(android.os.Looper.getMainLooper())
    // Confirmed from a real log: when gearhead's own head-unit-server is
    // wedged/recovering, a fixed 10s stall timeout fires faster than it can
    // actually come back -- every restarted probe's FIRST attempt alone (TLS
    // handshake against an unresponsive peer) was eating most of that 10s,
    // so the watchdog kept killing and replacing the probe (always logging
    // "attempt 1/8", never getting to attempt 2) every ~10-15s for 42
    // straight seconds before one attempt happened to land. That's a worse,
    // self-inflicted version of "have to restart head unit server" -- back
    // off the stall threshold on each consecutive watchdog-triggered restart
    // instead of hammering it at the same fixed interval forever.
    private var watchdogRestartStreak = 0
    private var inactiveSince = 0L
    private var statsAt = Triple(0L, 0L, 0L)

    /** One line per watchdog tick so a drive log shows the rate at every stage. */
    private fun logStats() {
        val (req, sent, enc) = statsAt
        logger.log("stats 5s: requests=${frameRequests - req} sent=${framesSent - sent} encoded=${framesEncoded - enc} " +
            "queued=${pullQueue.size} pending=$pendingRequests thermal=${thermalStatus()}/${ThermalPolicy.statusFromBattery(batteryTempC())} " +
            "batt=${batteryTempC() ?: "?"}C bitrate=$liveBitRate " +
            "speed=${dev.caraalink.car.DriveStats.speedKmh(System.currentTimeMillis()) ?: "?"} trip=${"%.1f".format(dev.caraalink.car.DriveStats.meters / 1000)}km | ${dev.caraalink.diagnostics.PerfStats.summary()}")
        statsAt = Triple(frameRequests, framesSent, framesEncoded)
        // The OS listener never fires on ROMs without thermal reporting; the battery is checked here instead.
        onThermalStatus(thermalStatus())
    }

    private val aaWatchdogTick = object : Runnable {
        override fun run() {
            logStats()
            val probe = dev.caraalink.aa.AaSessionProbe.active
            if (display.mode == CarDisplay.Mode.AA) {
                if (probe == null) {
                    // Session ended on its own (AA's Exit sends SHUTDOWN_REQUEST); don't leave a frozen frame up.
                    logger.log("AA watchdog: session ended on its own -- showing Closed")
                    watchdogRestartStreak = 0
                    display.showStatus(CarScreen.CLOSED)
                } else {
                    val staleMs = System.currentTimeMillis() - probe.lastVideoFrameAt
                    if (probe.isConnectionActive) inactiveSince = 0L
                    // Pictures again: whatever restarted Android Auto's server worked.
                    if (probe.hasReceivedVideo && probe.isConnectionActive && LinkTrouble.aaStuck.value) {
                        logger.log("AA stuck: video is back")
                        LinkTrouble.setAaStuck(false)
                    }
                    if (probe.hasReceivedVideo && !probe.isConnectionActive) {
                        // The probe owns reconnect backoff, but if it lasts this long the server is gone:
                        // fall back to the Waiting flow instead of leaving the last frame frozen.
                        val now = System.currentTimeMillis()
                        if (inactiveSince == 0L) inactiveSince = now
                        if (lostServer(connectionActive = false, inactiveForMs = now - inactiveSince)) {
                            logger.log("AA watchdog: no connection for ${now - inactiveSince}ms -- server lost")
                            inactiveSince = 0L
                            stopOwnedProbe()
                            if (mayAutoOpenAa(released, display.screen, appsMode())) openAndroidAuto()
                            return
                        }
                        aaWatchdog.postDelayed(this, AA_WATCHDOG_CHECK_MS)
                        return
                    }
                    if (!probe.hasReceivedVideo) {
                        val startupMs = staleMs
                        if (startupMs > AA_WATCHDOG_STARTUP_MS) {
                            // The server accepts but never answers ("goes deaf"); say so instead of a black screen.
                            logger.log("AA watchdog: no video after ${startupMs}ms startup grace -- not responding")
                            dev.caraalink.diagnostics.PerfStats.aaReconnects++
                            stopOwnedProbe()
                            onAaNotResponding()
                            return
                        }
                        aaWatchdog.postDelayed(this, AA_WATCHDOG_CHECK_MS)
                        return
                    }
                    val stallThreshold = (AA_WATCHDOG_STALL_MS * (1 shl watchdogRestartStreak.coerceAtMost(3)))
                        .coerceAtMost(AA_WATCHDOG_STALL_MAX_MS)
                    // Read before the ping goes out: its answer counts on the next tick.
                    val silentMs = System.currentTimeMillis() - probe.lastMessageAt
                    if (staleMs >= AA_WATCHDOG_CHECK_MS) probe.ping()
                    if (aaStalled(silentMs, staleMs, stallThreshold)) {
                        logger.log("AA watchdog: no video frame in ${staleMs}ms, silent for ${silentMs}ms (threshold ${stallThreshold}ms, " +
                            "streak $watchdogRestartStreak) -- restarting session")
                        dev.caraalink.diagnostics.PerfStats.aaReconnects++
                        watchdogRestartStreak++
                        stopOwnedProbe()
                        if (mayAutoOpenAa(released, display.screen, appsMode())) openAndroidAuto()
                    } else if (staleMs < AA_WATCHDOG_CHECK_MS) {
                        // A frame actually arrived since the last tick -- the
                        // session is genuinely healthy again, not just early
                        // in its grace window. Reset the backoff.
                        watchdogRestartStreak = 0
                    }
                }
            }
            aaWatchdog.postDelayed(this, AA_WATCHDOG_CHECK_MS)
        }
    }

    private fun showAaSurface() {
        aaWatchdog.removeCallbacks(aaWatchdogTick)
        aaWatchdog.postDelayed(aaWatchdogTick, AA_WATCHDOG_CHECK_MS)
        // No mid-session resolution/DPI renegotiation exists in AA (confirmed,
        // see roadmap.md) -- the only way to apply a changed video setting is
        // a full reconnect, so arm the bus SettingsActivity signals through.
        dev.caraalink.aa.AaReconnectBus.onVideoSettingsChanged = {
            logger.log("AA video settings changed -- reconnecting session")
            // A tick before the reopen would take the stopped session for an exit and stay on Closed.
            aaWatchdog.removeCallbacks(aaWatchdogTick)
            stopOwnedProbe()
            // A warm restart needs a moment for gearhead to tear down the old session.
            aaWatchdog.postDelayed({ if (mayAutoOpenAa(released, display.screen, appsMode())) openAndroidAuto() }, 1500)
        }
        val config = dev.caraalink.aa.AaServiceDiscovery.configFromSettings(context)
        val fillMode = dev.caraalink.settings.AppSettings.aaFillMode(context)
        logger.log(
            "AA config: resolution=${config.resolution.width}x${config.resolution.height} " +
                "fps=${config.frameRate} density=${config.density} " +
                "widthMargin=${config.widthMargin} heightMargin=${config.heightMargin} " +
                "autoCrop=${dev.caraalink.settings.AppSettings.aaAutoCrop(context)} fillMode=$fillMode " +
                "carScreen=${dev.caraalink.link.CarScreenInfo.width}x${dev.caraalink.link.CarScreenInfo.height}",
        )
        // A restart dismisses the old presentation while staying in AA; only a real exit
        // (showStatus sets mode away from AA first) should stop the probe in onSurface(null).
        val myProbe = dev.caraalink.aa.AaSessionProbe.active
        display.showAa(
            videoWidth = config.resolution.width,
            videoHeight = config.resolution.height,
            widthMargin = config.widthMargin,
            heightMargin = config.heightMargin,
            onSurface = { surface ->
                if (surface != null) {
                    val dec = dev.caraalink.aa.AaVideoDecoder(config.resolution.width, config.resolution.height)
                    dec.start(surface)
                    aaDecoder = dec
                    myProbe?.attachVideoSink(
                        sink = { ts, nal -> aaDecoder?.feed(ts, nal) },
                        replay = { config, keyframe -> aaDecoder?.feedStill(config, keyframe) },
                    )
                } else {
                    // End the session for real when leaving AA, not on a restart's teardown.
                    if (display.mode != dev.caraalink.video.CarDisplay.Mode.AA &&
                        dev.caraalink.aa.AaSessionProbe.active === myProbe
                    ) {
                        myProbe?.stop()
                    }
                    aaDecoder?.stop()
                    aaDecoder = null
                }
            },
            onTouch = { pointers, actionIndex, action ->
                dev.caraalink.aa.AaSessionProbe.active?.sendTouch(pointers, actionIndex, action)
            },
        )
    }

    // --- MirrorHost ---

    override fun onCaptureConfig(config: CaptureConfig) {
        val previous = this.config
        this.config = config
        CarScreenInfo.update(config.width, config.height)
        val fps = if (config.wantFps > 0) config.wantFps else 30
        // The car's own request, as CarbitLink sends it; the setting only covers a car that asks for
        // none. "Lighter stream" caps it first -- see MirrorControlChannel's clamp.
        val bitRate = if (config.bitRate > 0) config.bitRate else dev.caraalink.settings.AppSettings.videoBitrateKbps(context) * 1000
        // The dongle re-sends this CONFIG_CAPTURE control message on its own
        // periodically -- not just on an actual resolution/orientation change
        // -- confirmed from a real log: it showed up twice (~9s apart) during
        // a single unbroken AA session with nothing touched on either end.
        // Tearing down and reallocating the encoder/display on every one of
        // those stomped the surface AA's own video was actively streaming
        // into (BufferQueue abandoned, frames dropped), which is the visible
        // glitch/artifacting the owner reported -- and happened right before
        // that AA session died outright. Skip the rebuild when nothing the
        // encoder actually cares about changed.
        if (encoder != null && previous == config && bitRate == lastBitRate) {
            logger.log("CONFIG_CAPTURE repeated with no change -- not rebuilding encoder")
            return
        }
        lastBitRate = bitRate
        encoder?.release()
        val enc = CarVideoEncoder(config.encodeWidth, config.encodeHeight, fps, bitRate, onFrame = ::onEncodedFrame, log = logger::log)
        try {
            enc.start()
        } catch (e: Exception) {
            logger.log("encoder start failed: $e")
            return
        }
        synchronized(frameLock) {
            codecConfig = null
            configSent = false
            pullQueue.clear()
        }
        encoder = enc
        liveBitRate = bitRate
        // A new encoder starts at the car's bitrate; bring it under any cap that already applies.
        applyLiveBitRate()
        display.attach(enc.inputSurface, config.encodeWidth, config.encodeHeight)
        // First point the car display exists; once per session, since every CONFIG_CAPTURE lands here.
        if (!autoLaunchedAa) {
            autoLaunchedAa = true
            when (AppSettings.carMode(context)) {
                AppSettings.CarMode.AA -> openAndroidAuto()
                AppSettings.CarMode.PHONE -> askForPhoneScreen()
                AppSettings.CarMode.APPS -> openAppsHome()
            }
        }
    }

    @Volatile private var autoLaunchedAa = false

    override fun onStartVideo(): Boolean {
        encoder?.requestKeyFrame()
        return encoder != null
    }

    override fun onTouch(action: Int, x: Int, y: Int) {
        val c = config ?: return
        val enc = encoder ?: return
        // Car coordinates are in its own screen size; the encoder may be a few pixels smaller.
        val fx = x * enc.width.toFloat() / c.width
        val fy = y * enc.height.toFloat() / c.height
        display.touch(action, fx, fy)
        if (action == android.view.MotionEvent.ACTION_DOWN && (display.showingAppsHome || display.showingApp)) {
            Thread(::warnIfInputBlocked, "input-check").apply { isDaemon = true }.start()
        }
    }

    override fun onKey(key: Int) {
        logger.log("car key $key")
        // Steering-wheel next/previous and play/pause: hand them to whatever plays on the phone.
        CarKeys.mediaKeyFor(key)?.let { media ->
            logger.log("car key $key -> media key ${android.view.KeyEvent.keyCodeToString(media)}")
            CarKeys.press(context, media)
            return
        }
        if (key != MirrorControlChannel.KEY_HOME && key != MirrorControlChannel.KEY_BACK) return
        // Without Android Auto: back stays inside the app, home goes to the home app.
        if (display.showingAppsHome) {
            if (key == MirrorControlChannel.KEY_BACK) display.appBack() else openAppsHome()
            return
        }
        // A phone app on the car: back stays inside the app, home returns to Android Auto.
        if (display.showingApp) {
            if (key == MirrorControlChannel.KEY_BACK) display.appBack() else hideAppScreen()
            return
        }
        // In the phone screen mode the mode is changed on the phone, so a passenger's tap cannot end it.
        if (AppSettings.carMode(context) == AppSettings.CarMode.PHONE) return
        closeAa()
    }

    /** The car is ready for the phone screen and the driver has to answer Android's prompt. */
    var onNeedsPhoneConsent: (() -> Unit)? = null

    /** Phone screen mode without a projection yet: Android Auto off, the car says what to do. */
    fun askForPhoneScreen() = main.post {
        if (released) return@post
        aaWatchdog.removeCallbacksAndMessages(null)
        pollThread?.interrupt()
        stopOwnedProbe()
        AndroidAutoServer.cancelNeedsTap(context)
        display.leaveAppsHome()
        sideApp = null
        dev.caraalink.car.PhoneMedia.stop()
        display.showStatus(CarScreen.PHONE_CONSENT)
        ConnectionStateHolder.update { it.copy(needsPhoneConsent = true) }
        onNeedsPhoneConsent?.invoke()
    }

    /** Back to Android Auto from the phone screen mode. */
    fun switchToAa() = main.post {
        if (released) return@post
        if (display.showingPhone) hidePhoneScreen()
        hideAppScreen()
        display.leaveAppsHome()
        sideApp = null
        dev.caraalink.car.PhoneMedia.stop()
        ConnectionStateHolder.update { it.copy(needsPhoneConsent = false) }
        display.showStatus(CarScreen.STARTING)
        openAndroidAuto()
    }

    /** Whether the car is far enough along to show the phone: it has asked for a picture. */
    val canShowPhone: Boolean get() = encoder != null && !released

    /** Opens the phone app [pkg] on the car, on a display the shell owns (appdisplay/). */
    fun showAppScreen(pkg: String) {
        // Without Android Auto the app takes the main area, not an overlay.
        if (appsMode()) return openAppsHome(pkg)
        val client = dev.caraalink.appdisplay.AppDisplayClient
        val service = client.service
        val component = client.launchComponent(context, pkg)
        if (service == null || component == null || released) {
            logger.log("app screen $pkg: not ready (service=${service != null}, component=$component)")
            return
        }
        display.showApp(
            service, pkg, client.carApps(context),
            // Through the service, like the phone's buttons, so the driving guard sees every switch.
            onClose = { sendToService(dev.caraalink.service.UsbLinkForegroundService.ACTION_HIDE_APP, null) },
            onSwitch = { sendToService(dev.caraalink.service.UsbLinkForegroundService.ACTION_SHOW_APP, it) },
        ) { id ->
            if (id < 0) {
                logger.log("app screen $pkg: no display")
                return@showApp
            }
            // am takes a moment; off the main thread so the car keeps drawing meanwhile.
            Thread {
                val out = runCatching { service.launch(component) }.getOrElse { "launch failed: $it" }
                logger.log("app screen $component on display $id: ${out.replace('\n', ' ')}")
                ConnectionStateHolder.update { it.copy(appScreen = pkg) }
                checkDrawn(service, 0, "screen $pkg")
            }.start()
        }
    }

    // ---- The car without Android Auto (AppSettings.CarMode.APPS) ----

    private fun appsMode() = AppSettings.carMode(context) == AppSettings.CarMode.APPS

    /** The app in the APPS mode's main area now. */
    @Volatile private var appsCurrent: String? = null

    /** The first of the driver's apps (Google Maps unless they chose otherwise): Home goes back to it. */
    private fun homeApp(): String? = dev.caraalink.appdisplay.AppDisplayClient.carApps(context).firstOrNull()
        ?: "com.google.android.apps.maps".takeIf { dev.caraalink.appdisplay.AppDisplayClient.launchComponent(context, it) != null }

    /** Out of Android Auto or the phone screen into the APPS mode, while connected. */
    fun switchToApps() = main.post {
        if (released) return@post
        if (display.showingPhone) hidePhoneScreen()
        hideAppScreen()
        ConnectionStateHolder.update { it.copy(needsPhoneConsent = false) }
        openAppsHome()
    }

    /**
     * The car without Android Auto: [pkg] (the home app by default) in the main area of the chosen layout.
     * Android Auto stays shut. Until the apps service runs, the car says so, and it opens by itself once it does.
     */
    fun openAppsHome(pkg: String? = null) {
        main.post {
            if (released || !appsMode()) return@post
            aaWatchdog.removeCallbacksAndMessages(null)
            pollThread?.interrupt()
            stopOwnedProbe()
            AndroidAutoServer.cancelNeedsTap(context)
            // Android Auto's media status is not there to say what plays: read the phone's own players.
            dev.caraalink.car.PhoneMedia.start(context)
            val client = dev.caraalink.appdisplay.AppDisplayClient
            client.refresh(context)
            // The left app of the last drive first, so the last pair (with the right panel's) comes back.
            val target = pkg ?: appsCurrent ?: AppSettings.appsMainApp(context)?.takeIf { it in client.carApps(context) } ?: homeApp()
            val service = client.service
            val component = target?.let { client.launchComponent(context, it) }
            if (service == null || component == null) {
                logger.log("apps home: not ready (service=${service != null}, app=$target)")
                display.showStatus(CarScreen.APPS_NOT_READY)
                main.removeCallbacks(appsRetry)
                main.postDelayed(appsRetry, APPS_RETRY_MS)
                return@post
            }
            appsCurrent = target
            AppSettings.setAppsMainApp(context, target)
            val apps = client.carApps(context)
            val small = AppSettings.sideAppOf(AppSettings.appsSideApp(context), apps, client.navigationApp(context))
            display.showAppsHome(service, AppSettings.appsLayout(context), target, apps, appsActions, small) { id ->
                if (id < 0) {
                    logger.log("apps home $target: no display")
                    return@showAppsHome
                }
                Thread {
                    val out = runCatching { service.launch(component) }.getOrElse { "launch failed: $it" }
                    logger.log("apps home $component on display $id: ${out.replace('\n', ' ')}")
                    ConnectionStateHolder.update { it.copy(appScreen = target) }
                    warnIfInputBlocked()
                    checkDrawn(service, 0, "home $target", target) { if (appsCurrent == target) reloadApp() }
                }.start()
            }
        }
    }

    /**
     * Two seconds after a launch, what the car's display really holds: the app window, and whether it has
     * drawn. A black car screen shows as DRAW_PENDING, NO_SURFACE or none (a 2026-12-21 drive: YouTube's
     * Chrome tab and a Facebook pulled over from the phone, both DRAW_PENDING). Then: the app's state into
     * the log, a redraw, and if it is still black, [reload] -- the reload button's close-and-open -- at most
     * once a minute per app, so a slow one is not reopened over and over. Called on the launch's own thread.
     */
    private fun checkDrawn(
        service: dev.caraalink.appdisplay.IAppDisplay,
        slot: Int,
        what: String,
        pkg: String? = null,
        reload: (() -> Unit)? = null,
    ) {
        fun look(): String? {
            runCatching { Thread.sleep(DRAWN_CHECK_MS) }
            if (released) return null
            return runCatching { service.drawnIn(slot) }.getOrElse { "unknown ($it)" }
                .also { logger.log("apps check $what slot $slot: $it") }
        }
        if (drawnOk(look() ?: return)) return
        val app = runCatching { service.appStateIn(slot) }.getOrElse { "unknown ($it)" }
        val redraw = runCatching { service.redrawIn(slot) }.getOrElse { it.toString() }
        logger.log("apps check $what slot $slot: not drawing ($app), redraw $redraw")
        if (drawnOk(look() ?: return) || reload == null || pkg == null) return
        val now = android.os.SystemClock.elapsedRealtime()
        val last = synchronized(autoReloaded) { autoReloaded[pkg] }
        if (last != null && now - last < AUTO_RELOAD_GAP_MS) {
            logger.log("apps check $what slot $slot: still black, reopened less than a minute ago -- left as is")
            return
        }
        synchronized(autoReloaded) { autoReloaded[pkg] = now }
        logger.log("apps check $what slot $slot: still black, reopening $pkg")
        main.post { if (!released) reload() }
    }

    /**
     * The shell service died under the car's apps: turning Wireless debugging off with USB debugging off stops
     * adbd, and init kills the service with it (reproduced on the Mi 8, 2026-12-22). The display it drew went with
     * it, so the car would keep a dead, untouchable app. Without Android Auto the car says the service is not
     * running and opens the apps again by itself once it is back; an app over Android Auto just goes.
     */
    private val onShellGone: () -> Unit = {
        main.post {
            if (released) return@post
            if (display.showingAppsHome) {
                logger.log("apps: shell service died (adbd stopped: Wireless and USB debugging off?) -- waiting for it")
                display.leaveAppsHome()
                display.showStatus(CarScreen.APPS_NOT_READY)
                main.removeCallbacks(appsRetry)
                main.postDelayed(appsRetry, APPS_RETRY_MS)
            } else if (display.showingApp) {
                logger.log("apps: shell service died -- app screen closed")
                hideAppScreen()
            }
        }
    }

    init {
        dev.caraalink.appdisplay.AppDisplayClient.onServiceGone.add(onShellGone)
    }

    /** When the car last said touches are blocked; a driver tapping a dead app is told again, not on every tap. */
    @Volatile private var inputWarnedAt = 0L

    /**
     * The apps on the car cannot be touched because the phone refuses the shell's input (Xiaomi with "USB
     * debugging (Security settings)" off, a 2026-12-22 driver's log): says so on the car instead of a screen
     * that silently ignores every tap. A binder call: off the main thread.
     */
    private fun warnIfInputBlocked() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (inputWarnedAt != 0L && now - inputWarnedAt < INPUT_WARN_GAP_MS) return
        val problem = dev.caraalink.appdisplay.AppDisplayClient.checkInput()
        if (problem.isNullOrEmpty() || released) return
        inputWarnedAt = now
        logger.log("apps: touch blocked by the phone ($problem)")
        display.notice(context.getString(dev.caraalink.R.string.car_apps_input_blocked_car))
    }

    /** When each app was last reopened by [checkDrawn] itself. */
    private val autoReloaded = HashMap<String, Long>()

    /** The app in the dashboard's small panel (the shell's display slot 1), once one is there. */
    @Volatile var sideApp: String? = null
        private set

    /**
     * [pkg] in the dashboard's small panel, beside the main app. Not opened while it is the main app:
     * the panel says so, and takes it back when the main area moves on. [remember]: the driver picked it.
     */
    fun openSideApp(pkg: String, remember: Boolean = true) {
        main.post {
            if (released || !appsMode()) return@post
            val client = dev.caraalink.appdisplay.AppDisplayClient
            val service = client.service ?: return@post
            val component = client.launchComponent(context, pkg) ?: return@post
            if (remember) AppSettings.setAppsSideApp(context, pkg)
            display.showSideApp(service, pkg) { id ->
                if (id < 0) {
                    logger.log("apps side $pkg: no small panel on the car")
                    return@showSideApp
                }
                sideApp = pkg
                if (pkg == appsCurrent) return@showSideApp
                Thread {
                    val out = runCatching { service.launchIn(1, component) }.getOrElse { "launch failed: $it" }
                    logger.log("apps side $component on display $id: ${out.replace('\n', ' ')}")
                    checkDrawn(service, 1, "side $pkg", pkg) { if (sideApp == pkg) reloadSideApp() }
                }.start()
            }
        }
    }

    /**
     * Turn-by-turn to [address] in the navigation app: in the small panel, or in the main area when the map
     * is there now. Navigation is always allowed while moving, so it does not go through the driving guard.
     */
    private fun navigateTo(address: String) = main.post {
        if (released || !appsMode()) return@post
        val client = dev.caraalink.appdisplay.AppDisplayClient
        val service = client.service ?: return@post
        val nav = client.navigationApp(context) ?: return@post
        val uri = client.navigationUri(nav, address)
        fun go(slot: Int) = Thread {
            val out = runCatching { service.viewIn(slot, uri, nav) }.getOrElse { "failed: $it" }
            logger.log("apps navigate (slot $slot): ${out.replace('\n', ' ')}")
            checkDrawn(service, slot, "navigate $nav")
        }.start()
        if (appsCurrent == nav) return@post go(0)
        display.showSideApp(service, nav) { id ->
            if (id < 0) return@showSideApp go(0)
            sideApp = nav
            go(1)
        }
    }

    /** The main area's app closed and opened again, for one that hangs or stays black. */
    private fun reloadApp() {
        val pkg = appsCurrent ?: return
        val service = dev.caraalink.appdisplay.AppDisplayClient.service ?: return
        Thread {
            val out = runCatching { service.forceStop(pkg) }.getOrElse { it.toString() }
            logger.log("apps home: reload $pkg ($out)")
            main.post { openAppsHome(pkg) }
        }.start()
    }

    /** The same for the second app (the two-app layout's right panel, the shell's slot 1). */
    private fun reloadSideApp() {
        val pkg = sideApp ?: return
        val service = dev.caraalink.appdisplay.AppDisplayClient.service ?: return
        Thread {
            val out = runCatching { service.forceStop(pkg) }.getOrElse { it.toString() }
            logger.log("apps side: reload $pkg ($out)")
            main.post { openSideApp(pkg, remember = false) }
        }.start()
    }

    /** Waiting on the apps service: try again while the car still says it is not ready. */
    private val appsRetry = Runnable {
        if (!released && appsMode() && display.mode == CarDisplay.Mode.STATUS && display.screen == CarScreen.APPS_NOT_READY) openAppsHome()
    }

    private val appsActions: dev.caraalink.video.AppsHomePresentation.Actions by lazy {
        dev.caraalink.video.AppsHomePresentation.Actions(
            // Through the service, like the phone's buttons, so the driving guard sees every switch.
            onApp = { sendToService(dev.caraalink.service.UsbLinkForegroundService.ACTION_SHOW_APP, it) },
            onSideApp = { sendToService(dev.caraalink.service.UsbLinkForegroundService.ACTION_SHOW_APP, it, side = true) },
            onReload = { reloadApp() },
            onReloadSide = { reloadSideApp() },
            onBackIn = { display.appBack(it) },
            onNavigate = { navigateTo(it) },
            onHome = { homeApp()?.let { openAppsHome(it) } },
            onBack = { display.appBack() },
            onAndroidAuto = {
                context.startService(
                    android.content.Intent(context, dev.caraalink.service.UsbLinkForegroundService::class.java)
                        .setAction(dev.caraalink.service.UsbLinkForegroundService.ACTION_SET_MODE)
                        .putExtra(dev.caraalink.service.UsbLinkForegroundService.EXTRA_MODE, AppSettings.CarMode.AA.key),
                )
            },
            onNextLayout = {
                val layouts = AppSettings.AppsLayout.entries
                val next = layouts[(layouts.indexOf(AppSettings.appsLayout(context)) + 1) % layouts.size]
                AppSettings.setAppsLayout(context, next)
                logger.log("apps home: layout $next")
                openAppsHome()
            },
        )
    }

    private fun sendToService(action: String, pkg: String?, side: Boolean = false) {
        context.startService(
            android.content.Intent(context, dev.caraalink.service.UsbLinkForegroundService::class.java).setAction(action)
                .apply { pkg?.let { putExtra(dev.caraalink.service.UsbLinkForegroundService.EXTRA_PACKAGE, it) } }
                .apply { if (side) putExtra(dev.caraalink.service.UsbLinkForegroundService.EXTRA_SIDE, true) },
        )
    }

    /** A few seconds of [text] on the car screen, for what the driver did there. */
    fun carNotice(text: String) = display.notice(text)

    fun hideAppScreen() {
        if (!display.showingApp) return
        display.hideApp()
        ConnectionStateHolder.update { it.copy(appScreen = null) }
        main.postDelayed({ encoder?.requestKeyFrame() }, 100)
    }

    fun showPhoneScreen(projection: android.media.projection.MediaProjection) {
        display.hideApp()
        ConnectionStateHolder.update { it.copy(appScreen = null) }
        display.showPhone(projection)
        ConnectionStateHolder.update { it.copy(phoneScreen = true, needsPhoneConsent = false) }
        encoder?.requestKeyFrame()
    }

    fun hidePhoneScreen() {
        display.hidePhone()
        ConnectionStateHolder.update { it.copy(phoneScreen = false) }
        main.postDelayed({ encoder?.requestKeyFrame() }, 100)
    }

    override fun onDataStreamOpen(stream: MirrorStream) {
        synchronized(frameLock) {
            dataStream = stream
            configSent = false
            waitingForKey = true
            pendingRequests = 0
            pullQueue.clear()
        }
        logger.log("data stream open; encoded so far=$framesEncoded, requesting keyframe")
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.STREAMING) }
        // The car is showing us now: have it play the phone's Bluetooth audio, so its steering-wheel
        // buttons come to the phone too.
        mediaPlaying = context.getSystemService(android.media.AudioManager::class.java).isMusicActive
        acquireBluetoothAudio(mediaPlaying)
        applyLiveBitRate()
        encoder?.requestKeyFrame()
        display.redraw()
    }

    override fun onDataStreamClosed(stream: MirrorStream) {
        synchronized(frameLock) { if (dataStream === stream) dataStream = null }
        logger.log("data stream closed; requests=$frameRequests sent=$framesSent encoded=$framesEncoded")
    }

    override fun onFrameRequested(stream: MirrorStream) {
        frameRequests++
        if (frameRequests <= 3 || frameRequests % 100 == 0L) logger.log("frame request #$frameRequests (queued=${pullQueue.size})")
        synchronized(frameLock) {
            // CarbitLink waits up to 200 ms for the encoder instead of answering "none",
            // so hold the request and answer when the next frame lands.
            val next = pullQueue.poll()
            if (next == null) {
                pendingRequests++
                scheduleStarvationCheck(stream)
                return
            }
            sendFrameLocked(stream, next)
        }
    }

    private val watchdog = android.os.Handler(android.os.Looper.getMainLooper())

    /** If the encoder stalls, answer with an empty frame as CarbitLink does; replaying an old one jumps the picture back. */
    private fun scheduleStarvationCheck(stream: MirrorStream) {
        val sentBefore = framesSent
        watchdog.postDelayed({
            synchronized(frameLock) {
                // Anything sent since this request means the encoder is alive and the request will be answered.
                if (framesSent == sentBefore && pendingRequests > 0 && dataStream === stream) {
                    pendingRequests--
                    stream.write(MirrorDataChannel.NO_FRAME)
                    // A still screen gives the encoder nothing, so a waiting car never got a keyframe.
                    display.redraw()
                }
            }
        }, ENCODER_STALL_MS)
    }

    /** Caller holds [frameLock]. Codec config always precedes the first frame. */
    private fun sendFrameLocked(stream: MirrorStream, frame: ByteArray) {
        val cfg = codecConfig
        if (!configSent && cfg != null) {
            stream.write(MirrorDataChannel.frame(cfg) + MirrorDataChannel.frame(frame))
            configSent = true
        } else {
            stream.write(MirrorDataChannel.frame(frame))
        }
        framesSent++
        if (framesSent <= 3 || framesSent % 300 == 0L) logger.log("frame sent #$framesSent (${frame.size} bytes)")
    }

    private fun onEncodedFrame(data: ByteArray, isConfig: Boolean, isKey: Boolean) {
        framesEncoded++
        if (!isConfig) dev.caraalink.diagnostics.PerfStats.recordMirrorFrame(data.size)
        if (framesEncoded <= 2) logger.log("encoder output #$framesEncoded config=$isConfig key=$isKey ${data.size} bytes")
        val pull = (config?.wantFps ?: 0) == 0
        synchronized(frameLock) {
            if (isConfig) {
                codecConfig = data
                configSent = false
                return
            }
            val stream = dataStream ?: return
            // The car's decoder needs to start on a keyframe, and to restart on one after a dropped frame.
            if (waitingForKey) {
                if (!isKey) {
                    dev.caraalink.diagnostics.PerfStats.mirrorFramesDropped++
                    encoder?.requestKeyFrame()
                    return
                }
                waitingForKey = false
            }
            if (pull) {
                if (pendingRequests > 0) {
                    pendingRequests--
                    sendFrameLocked(stream, data)
                    return
                }
                if (pullQueue.size >= MAX_PULL_QUEUE) {
                    // Every later P-frame references this dropped one, so hold them all until a keyframe.
                    if (!isKey) { waitingForKey = true; encoder?.requestKeyFrame(); return }
                    dev.caraalink.diagnostics.PerfStats.mirrorFramesDropped += pullQueue.size
                    pullQueue.clear()
                }
                pullQueue.add(data)
                return
            }
            if (stream.backlogAgeMs() > MAX_PUSH_LAG_MS) {
                if (!isKey) { waitingForKey = true; encoder?.requestKeyFrame(); return }
                stream.clearBacklog()
            }
            sendFrameLocked(stream, data)
        }
    }

    companion object {
        private const val TAG = "CarSession"
        /** How often the car checks again for the apps service while it says it is not ready. */
        /** How long after a launch (and after a redraw) [checkDrawn] looks at the car's display. */
        private const val DRAWN_CHECK_MS = 2_000L
        private const val AUTO_RELOAD_GAP_MS = 60_000L
        private const val INPUT_WARN_GAP_MS = 15_000L

        /** False for a [checkDrawn] state that leaves the car screen black: nothing drawn, or no app at all. */
        internal fun drawnOk(state: String): Boolean {
            val words = state.split(' ')
            if (state == "none" || state == "no display") return false
            return words.none { it == "DRAW_PENDING" || it == "COMMIT_DRAW_PENDING" || it == "NO_SURFACE" }
        }
        private const val APPS_RETRY_MS = 2_000L
        private const val APPSTATUS_BACKGROUND = 0x20030
        private const val MAX_PULL_QUEUE = 2
        private const val ENCODER_STALL_MS = 200L
        /** How long "Disconnected from the phone" stays up before the link closes, and when its keyframe is asked for. */
        private const val NOTICE_MS = 1_500L
        private const val NOTICE_KEYFRAME_MS = 300L
        /** A frame queued longer than this means the car fell behind: skip ahead to a fresh keyframe. */
        private const val MAX_PUSH_LAG_MS = 150L
        private const val AA_WATCHDOG_CHECK_MS = 5_000L
        private const val AA_WATCHDOG_STALL_MS = 10_000L
        private const val AA_WATCHDOG_STARTUP_MS = 60_000L
        private const val AA_WATCHDOG_STALL_MAX_MS = 60_000L
        private const val AA_VIDEO_STALL_MS = 90_000L
        private const val SERVER_POLL_MS = 2_000L
        private const val NOT_RESPONDING_RETRY_MS = 5_000L

        private const val LOST_SERVER_MS = 30_000L

        /** The first thing a fresh car link shows: Android Auto, or the wait for the phone screen. */
        internal fun opensAaFirst(mode: AppSettings.CarMode): Boolean = mode == AppSettings.CarMode.AA

        /** Automatic reopens (restarts, retries, polls) must not undo an unplug, a deliberate exit or the phone screen mode. */
        internal fun mayAutoOpenAa(released: Boolean, screen: CarScreen, appsMode: Boolean = false): Boolean =
            !released && !appsMode && screen != CarScreen.CLOSED && screen != CarScreen.PHONE_CONSENT &&
                screen != CarScreen.APPS_NOT_READY

        /** A still screen is fine while Android Auto answers pings; its clock still redraws every minute. */
        internal fun aaStalled(silentMs: Long, videoStaleMs: Long, silentLimitMs: Long): Boolean =
            silentMs > silentLimitMs || videoStaleMs > AA_VIDEO_STALL_MS

        /** Reconnect backoff that long means Android Auto's server is gone, not just restarting. */
        internal fun lostServer(connectionActive: Boolean, inactiveForMs: Long): Boolean =
            !connectionActive && inactiveForMs >= LOST_SERVER_MS

        // AA's head unit server never answers again after a connection we close, so probe by bind, not connect.
        internal fun isListening(port: Int): Boolean = runCatching {
            java.net.ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1")).close()
            false
        }.getOrElse { it is java.net.BindException }
    }
}
