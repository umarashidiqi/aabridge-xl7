package dev.caraalink.car

/** A location fix reduced to what the parking note needs, so the choice below can be unit tested. */
data class Fix(val lat: Double, val lng: Double, val accuracyM: Float, val ageMs: Long)

object ParkingFix {
    /** Older than this, a fix may be from before the last turn into the car park. */
    const val MAX_AGE_MS = 2 * 60 * 1000L

    /**
     * The best of the fixes the phone already has: recent enough to be where the car stopped, then
     * the most accurate. Null when none is recent, and the caller asks for a fresh one.
     */
    fun pick(vararg fixes: Fix?): Fix? =
        fixes.filterNotNull()
            .filter { it.ageMs in 0..MAX_AGE_MS }
            .minWithOrNull(compareBy<Fix> { it.accuracyM }.thenBy { it.ageMs })
}
