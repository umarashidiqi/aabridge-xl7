package dev.caraalink.phone

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock

/**
 * The phone screen (and with it any video) may only reach the car while it is parked. GPS speed is
 * the only motion signal the phone has: CarbitLink does not send the car's speed.
 *
 * Starting needs the car below [START_LIMIT_MPS]; once mirroring, only a clear [STOP_LIMIT_MPS]
 * ends it, so GPS jitter in a car park does not flick the screen back and forth.
 */
object ParkedRule {
    /** 5 km/h. */
    const val START_LIMIT_MPS = 1.4f
    /** 10 km/h. */
    const val STOP_LIMIT_MPS = 2.8f
    /** An older fix says nothing about now: underground or indoors there may be none at all. */
    const val FIX_MAX_AGE_MS = 20_000L

    /** No recent fix counts as parked: a moving car outdoors always has one. */
    fun mayStart(speedMps: Float?, fixAgeMs: Long?): Boolean =
        !isRecent(speedMps, fixAgeMs) || speedMps!! < START_LIMIT_MPS

    fun mustStop(speedMps: Float?, fixAgeMs: Long?): Boolean =
        isRecent(speedMps, fixAgeMs) && speedMps!! > STOP_LIMIT_MPS

    private fun isRecent(speedMps: Float?, fixAgeMs: Long?): Boolean =
        speedMps != null && fixAgeMs != null && fixAgeMs in 0..FIX_MAX_AGE_MS
}

/** Watches GPS speed while the phone screen is on the car, and calls [onMoving] once the car drives off. */
class ParkedGuard(private val context: Context, private val onMoving: (speedKmh: Int) -> Unit) {

    private val lm = context.getSystemService(LocationManager::class.java)
    private var listener: LocationListener? = null

    private fun granted() =
        context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun ageMs(fix: Location) = (SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos) / 1_000_000

    /** Current speed in km/h if a recent fix has one, else null. */
    @SuppressLint("MissingPermission")
    fun lastSpeedKmh(): Int? {
        if (!granted()) return null
        val fix = runCatching { lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull() ?: return null
        if (!fix.hasSpeed() || ageMs(fix) > ParkedRule.FIX_MAX_AGE_MS) return null
        return (fix.speed * 3.6f).toInt()
    }

    @SuppressLint("MissingPermission")
    fun mayStart(): Boolean {
        if (!granted()) return true
        val fix = runCatching { lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
        val speed = fix?.takeIf { it.hasSpeed() }?.speed
        return ParkedRule.mayStart(speed, fix?.let { ageMs(it) })
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (listener != null || !granted()) return
        val l = LocationListener { fix ->
            val speed = fix.takeIf { it.hasSpeed() }?.speed
            if (ParkedRule.mustStop(speed, ageMs(fix))) onMoving((speed!! * 3.6f).toInt())
        }
        listener = l
        runCatching { lm?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, l, Looper.getMainLooper()) }
    }

    fun stop() {
        listener?.let { l -> runCatching { lm?.removeUpdates(l) } }
        listener = null
    }
}
