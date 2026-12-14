package dev.caraalink.car

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import java.text.DateFormat
import java.util.Date

/**
 * The long-drive reminders, from the moment the car first shows a picture until the link service
 * stops: a break after hours at the wheel ([DriveClock]), a hot or flat phone ([PhoneHealth]) and BMKG
 * weather warnings where the car is ([BmkgAlerts]). One GPS listener and one battery receiver feed all
 * three; [CarVoice] says what is due. A session that drops and comes back keeps the same clock.
 */
class TripMonitor(context: Context) {

    private val ctx = context.applicationContext
    private val voice = CarVoice(ctx)
    private val main = Handler(Looper.getMainLooper())
    private val lm = ctx.getSystemService(LocationManager::class.java)
    private var net: HandlerThread? = null

    private var clock: DriveClock? = null
    /** An hour on the clock; a minute with the debug fast clock, to try the reminder at the kerb. */
    private var hourMs = DriveClock.HOUR
    private val health = PhoneHealth()
    private var bmkg: BmkgAlerts? = null
    @Volatile private var lastFix: Location? = null
    private var running = false

    private val gps = LocationListener { fix -> onFix(fix) }

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onBattery(intent)
    }

    /** Keeps the trip book current while driving, so a killed app loses a minute at most. */
    private val tripFlush = object : Runnable {
        override fun run() {
            TripLog.flush(ctx)
            main.postDelayed(this, FLUSH_EVERY_MS)
        }
    }

    private val serviceCheck = Runnable { announceService() }

    private val weatherNow = object : Runnable {
        override fun run() {
            fetchWeather()
            main.postDelayed(this, WEATHER_NOW_EVERY_MS)
        }
    }

    private val weatherCheck = object : Runnable {
        override fun run() {
            checkWeather()
            main.postDelayed(this, WEATHER_EVERY_MS)
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true
        voice.start()
        hourMs = if (AppSettings.tripFastClock(ctx)) DriveClock.MINUTE else DriveClock.HOUR
        clock = AppSettings.restReminderHours(ctx).takeIf { it > 0 }?.let { hours ->
            DriveClock(remindAfterMs = hours * hourMs, repeatMs = hourMs / 2, restMs = hourMs / 4)
        }
        if (ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            runCatching { lm?.requestLocationUpdates(LocationManager.GPS_PROVIDER, GPS_EVERY_MS, 0f, gps, Looper.getMainLooper()) }
        }
        ctx.registerReceiver(battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        bmkg = BmkgAlerts(english = voice.english)
        net = HandlerThread("TripWeather").also { it.start() }
        main.postDelayed(weatherCheck, FIRST_WEATHER_MS)
        main.postDelayed(tripFlush, FLUSH_EVERY_MS)
        main.postDelayed(serviceCheck, SERVICE_CHECK_MS)
        main.postDelayed(weatherNow, FIRST_WEATHER_NOW_MS)
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { lm?.removeUpdates(gps) }
        runCatching { ctx.unregisterReceiver(battery) }
        main.removeCallbacks(weatherCheck)
        main.removeCallbacks(tripFlush)
        main.removeCallbacks(serviceCheck)
        main.removeCallbacks(weatherNow)
        TripLog.flush(ctx)
        net?.quitSafely()
        net = null
        voice.stop()
    }

    private fun onFix(fix: Location) {
        lastFix = fix
        val c = clock ?: return
        if (c.onFix(SystemClock.elapsedRealtime(), fix.takeIf { it.hasSpeed() }?.speed)) {
            val hours = (c.drivingMs / hourMs).toInt().coerceAtLeast(1)
            voice.say(voice.quantity(R.plurals.trip_rest, hours, hours), title = voice.string(R.string.trip_rest_title))
        }
    }

    private fun onBattery(intent: Intent) {
        if (!AppSettings.phoneHealthAlerts(ctx)) return
        val tempC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) / 10f
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val percent = if (level < 0) -1 else level * 100 / scale
        val charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val title = voice.string(R.string.trip_phone_title)
        when (health.onBattery(System.currentTimeMillis(), tempC, percent, charging)) {
            PhoneHealth.Alert.HOT -> voice.say(voice.string(R.string.trip_hot), title)
            PhoneHealth.Alert.LOW_20, PhoneHealth.Alert.LOW_10 -> voice.say(voice.string(R.string.trip_low, percent), title)
            null -> {}
        }
    }

    /** The weather where the car is, for the panel's info pill. */
    private fun fetchWeather() {
        if (!AppSettings.panelWeather(ctx)) return
        val lat = lastFix?.latitude ?: DriveStats.lastLat ?: return
        val lon = lastFix?.longitude ?: DriveStats.lastLon ?: return
        val thread = net ?: return
        Handler(thread.looper).post {
            val now = Weather.fetch(lat, lon, System.currentTimeMillis())
            if (now != null) PanelInfo.weather = now
            dev.caraalink.diagnostics.DiagnosticLogger(ctx, "weather")
                .log(now?.let { "weather: ${Math.round(it.tempC)}° ${it.sky}" } ?: "weather: fetch failed")
        }
    }

    /** A part or paper close to due: each said once a day, at the start of a drive. */
    private fun announceService() {
        if (!running || !AppSettings.serviceReminders(ctx)) return
        val title = voice.string(R.string.service_title)
        ServiceBook.toAnnounce(ctx, System.currentTimeMillis()).forEach { s ->
            val days = s.daysLeft
            val km = s.kmLeft
            val oldKind = s.kind == ServiceBook.Kind.OIL || s.kind == ServiceBook.Kind.SERVICE
            val name = voice.string(ServiceBook.nameRes(s.kind))
            val text = when {
                s.kind == ServiceBook.Kind.STNK && days != null && days < 0 -> voice.string(R.string.service_stnk_late)
                s.kind == ServiceBook.Kind.STNK && days != null -> voice.quantity(R.plurals.service_stnk_in, days, days)
                s.kind.dated && days != null && days < 0 -> voice.string(R.string.service_generic_late, name)
                (km != null && km <= 0) || (days != null && days <= 0) ->
                    if (oldKind) voice.string(if (s.kind == ServiceBook.Kind.OIL) R.string.service_oil_now else R.string.service_service_now)
                    else voice.string(R.string.service_generic_now, name)
                km != null && km <= ServiceBook.REMIND_KM ->
                    if (oldKind) voice.string(if (s.kind == ServiceBook.Kind.OIL) R.string.service_oil_km else R.string.service_service_km, km)
                    else voice.string(R.string.service_generic_km, name, km)
                oldKind -> voice.quantity(if (s.kind == ServiceBook.Kind.OIL) R.plurals.service_oil_days else R.plurals.service_service_days, days ?: 0, days ?: 0)
                else -> voice.quantity(R.plurals.service_generic_days, days ?: 0, name, days ?: 0)
            }
            voice.say(text, title)
        }
    }

    private fun checkWeather() {
        if (!AppSettings.bmkgAlerts(ctx)) return
        val fix = lastFix ?: return
        // A fix from long ago may be a different province by now.
        if (SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos > FIX_MAX_AGE_MS * 1_000_000) return
        val source = bmkg ?: return
        val thread = net ?: return
        Handler(thread.looper).post {
            val alerts = source.newAlertsNear(fix.latitude, fix.longitude, System.currentTimeMillis())
            if (alerts.isEmpty()) return@post
            // The panel shows the one in force longest while it lasts.
            PanelInfo.alert = alerts.maxBy { it.expiresMs }
            main.post {
                if (!running) return@post
                val time = DateFormat.getTimeInstance(DateFormat.SHORT)
                alerts.forEach { a ->
                    voice.say(
                        voice.string(R.string.trip_bmkg, a.headline, time.format(Date(a.expiresMs))),
                        title = voice.string(R.string.trip_bmkg_title),
                        source = voice.string(R.string.trip_bmkg_source),
                    )
                }
            }
        }
    }

    private companion object {
        const val GPS_EVERY_MS = 5_000L
        const val WEATHER_EVERY_MS = 10 * 60_000L
        /** Give GPS a minute to find the car before the first look at the weather. */
        const val FIRST_WEATHER_MS = 60_000L
        const val FIX_MAX_AGE_MS = 10 * 60_000L
        const val FLUSH_EVERY_MS = 60_000L
        const val WEATHER_NOW_EVERY_MS = 15 * 60_000L
        /** A first fix is usually there within half a minute. */
        const val FIRST_WEATHER_NOW_MS = 30_000L
        /** After the first minute, when the driver has settled and speech is ready. */
        const val SERVICE_CHECK_MS = 90_000L
    }
}
