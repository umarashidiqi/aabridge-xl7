package dev.caraalink.car

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * This drive's speed, time and distance for the split panel, fed by the location updates the car
 * session already receives (CarFeatures answers the head unit's GPS queries with them), so nothing
 * extra keeps the GPS on.
 */
object DriveStats {

    @Volatile private var startedAt = 0L
    @Volatile private var lastFixAt = 0L
    @Volatile private var speedMps = 0f
    @Volatile var meters = 0.0
        private set
    @Volatile var lastLat: Double? = null
        private set
    @Volatile var lastLon: Double? = null
        private set
    /** The last point counted toward [meters]; null until the first precise fix of the drive. */
    private var anchor: Fix? = null
    /** How much of [meters] [TripLog] already holds. */
    private var flushed = 0.0

    /** A new drive: the car just connected. The last known position is kept for the prayer times. */
    @Synchronized
    fun reset(nowMs: Long) {
        startedAt = nowMs
        lastFixAt = 0L
        speedMps = 0f
        meters = 0.0
        anchor = null
        flushed = 0.0
    }

    /** Metres driven since the last call (or the last [reset]), for [TripLog]; each metre is handed over once. */
    @Synchronized
    fun takeUnflushed(): Double {
        val delta = (meters - flushed).coerceAtLeast(0.0)
        flushed = meters
        return delta
    }

    /**
     * A location update. [counts] is false for a cached last-known position, which tells where the
     * phone is but must not add distance or speed.
     */
    @Synchronized
    fun onFix(lat: Double, lon: Double, speed: Float?, accuracyM: Float?, timeMs: Long, counts: Boolean = true) {
        lastLat = lat
        lastLon = lon
        if (!counts) return
        val fix = Fix(lat, lon, timeMs)
        if (!TripMath.precise(accuracyM)) return
        val from = anchor
        if (from == null) {
            anchor = fix
        } else if (TripMath.moving(speed)) {
            val step = TripMath.step(from, fix) ?: return // a GPS jump: drop it, keep the anchor
            if (step > 0) {
                meters += step
                anchor = fix
            }
        }
        speedMps = speed ?: from?.let { TripMath.impliedSpeed(it, fix) } ?: 0f
        lastFixAt = timeMs
    }

    /** km/h, 0 below walking pace, or null when there has been no fresh fix for 5 seconds. */
    fun speedKmh(nowMs: Long): Int? {
        if (lastFixAt == 0L || nowMs - lastFixAt > 5_000) return null
        val kmh = speedMps * 3.6f
        return if (kmh < 3f) 0 else kmh.toInt()
    }

    fun elapsedMs(nowMs: Long): Long = if (startedAt == 0L) 0L else nowMs - startedAt

    data class Fix(val lat: Double, val lon: Double, val timeMs: Long)
}

/** The distance filter, pure so it is tested without a GPS. */
object TripMath {
    /** Worse than this and a fix is too vague to count. */
    const val MAX_ACCURACY_M = 30f
    /** Smaller steps are a parked phone's GPS wandering, not driving. */
    const val MIN_STEP_M = 5.0
    /** Faster than this (252 km/h) between two fixes is a GPS jump. */
    const val MAX_SPEED_MPS = 70.0
    /** Below this (4 km/h) by the GPS's own speed, the car is parked: a parked test still drifted 100 m. */
    const val MOVING_MPS = 1.1f

    /** Whether a fix may add distance: the GPS says the car moves, or it gives no speed to go by. */
    fun moving(speedMps: Float?): Boolean = speedMps == null || speedMps >= MOVING_MPS

    fun precise(accuracyM: Float?): Boolean = accuracyM == null || accuracyM <= MAX_ACCURACY_M

    /**
     * Metres to add going from [from] to [to]: 0 for a wander (the anchor stays), null for a jump
     * (the fix is dropped), otherwise the distance.
     */
    fun step(from: DriveStats.Fix, to: DriveStats.Fix): Double? {
        val d = haversine(from.lat, from.lon, to.lat, to.lon)
        if (d < MIN_STEP_M) return 0.0
        val seconds = (to.timeMs - from.timeMs) / 1000.0
        if (seconds <= 0 || d / seconds > MAX_SPEED_MPS) return null
        return d
    }

    fun impliedSpeed(from: DriveStats.Fix, to: DriveStats.Fix): Float {
        val seconds = (to.timeMs - from.timeMs) / 1000.0
        return if (seconds <= 0) 0f else (haversine(from.lat, from.lon, to.lat, to.lon) / seconds).toFloat()
    }

    fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(sqrt(a))
    }
}
