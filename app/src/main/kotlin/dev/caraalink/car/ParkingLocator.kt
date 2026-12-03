package dev.caraalink.car

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Where the phone is right now, taken the moment the car link drops, while the phone is still in
 * the car. Android Auto has had GPS on the whole drive, so the last fix is usually seconds old;
 * only when it is not does this wait (at most [TIMEOUT_MS]) for a fresh one.
 */
class ParkingLocator(context: Context) {

    private val context = context.applicationContext
    private val lm = context.getSystemService(LocationManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    private fun granted() =
        context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Calls [onFix] once on the main thread, with null when there is no permission or no fix. */
    @SuppressLint("MissingPermission")
    fun capture(onFix: (Fix?) -> Unit) {
        if (!granted() || lm == null) return onFix(null)
        val known = ParkingFix.pick(
            last(LocationManager.GPS_PROVIDER),
            last(LocationManager.NETWORK_PROVIDER),
        )
        if (known != null) return onFix(known)

        var done = false
        fun finish(fix: Fix?) {
            if (done) return
            done = true
            onFix(fix)
        }
        val provider = if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cancel = CancellationSignal()
            runCatching {
                lm.getCurrentLocation(provider, cancel, { main.post(it) }) { loc -> finish(loc?.toFix()) }
            }.onFailure { return finish(null) }
            main.postDelayed({ cancel.cancel(); finish(null) }, TIMEOUT_MS)
        } else {
            val listener = object : LocationListener {
                override fun onLocationChanged(loc: Location) = finish(loc.toFix())
            }
            runCatching {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }.onFailure { return finish(null) }
            main.postDelayed({ runCatching { lm.removeUpdates(listener) }; finish(null) }, TIMEOUT_MS)
        }
    }

    @SuppressLint("MissingPermission")
    private fun last(provider: String): Fix? =
        runCatching { lm?.getLastKnownLocation(provider) }.getOrNull()?.toFix()

    private fun Location.toFix() = Fix(
        lat = latitude,
        lng = longitude,
        accuracyM = if (hasAccuracy()) accuracy else Float.MAX_VALUE,
        ageMs = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000,
    )

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
