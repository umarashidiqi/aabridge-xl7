package dev.caraalink.car

/**
 * How long the driver has been at the wheel without a real break, from GPS speed while the car is
 * connected. Kemenhub asks for 30 minutes' rest after 4 hours of driving: stopping in traffic does not
 * count as rest, only standing still for [restMs] does, which starts the count over.
 *
 * Pure, so the rules are unit tested; [TripMonitor] feeds it one fix at a time.
 */
class DriveClock(
    private val remindAfterMs: Long,
    private val repeatMs: Long = 30 * MINUTE,
    private val restMs: Long = 15 * MINUTE,
) {
    var drivingMs = 0L
        private set
    private var lastMs: Long? = null
    private var stillSinceMs: Long? = null
    private var nextReminderAtMs = remindAfterMs

    /**
     * One GPS fix ([speedMps] null when the fix has no speed). Returns true when a rest reminder is due
     * now; after the first one it comes again every [repeatMs] of driving until the driver rests.
     */
    fun onFix(nowMs: Long, speedMps: Float?): Boolean {
        val last = lastMs
        lastMs = nowMs
        if (last == null) return false
        // A long gap (no fixes, the phone asleep) says nothing about driving; count only a short step.
        drivingMs += (nowMs - last).coerceIn(0, MAX_STEP_MS)

        if (speedMps != null && speedMps < STILL_MPS) {
            val since = stillSinceMs ?: nowMs.also { stillSinceMs = it }
            if (nowMs - since >= restMs) {
                drivingMs = 0
                nextReminderAtMs = remindAfterMs
                return false
            }
        } else if (speedMps != null) {
            stillSinceMs = null
        }

        if (drivingMs >= nextReminderAtMs) {
            nextReminderAtMs = drivingMs + repeatMs
            return true
        }
        return false
    }

    companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        /** 5 km/h: below this the car is standing, in a rest area or a jam. */
        const val STILL_MPS = 1.4f
        private const val MAX_STEP_MS = 30_000L
    }
}
