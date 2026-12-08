package dev.caraalink.car

/**
 * When to warn about the phone itself on a long drive: hotspot, GPS and a lit screen on a sunny
 * dashboard make it hot, and an unplugged phone runs flat. Pure, so the thresholds are unit tested.
 */
class PhoneHealth {

    enum class Alert { HOT, LOW_20, LOW_10 }

    private var hot = false
    private var lastHotMs = 0L
    private var warned20 = false
    private var warned10 = false

    fun onBattery(nowMs: Long, tempC: Float, levelPercent: Int, charging: Boolean): Alert? {
        // Hot: once, then again every half hour while it stays hot; quiet once it has cooled down.
        if (tempC < COOL_C) hot = false
        if (tempC >= HOT_C && (!hot || nowMs - lastHotMs >= HOT_REPEAT_MS)) {
            hot = true
            lastHotMs = nowMs
            return Alert.HOT
        }
        // Low: one warning under 20%, one more under 10%; plugging in starts over.
        if (charging) {
            warned20 = false
            warned10 = false
            return null
        }
        if (levelPercent in 0 until 10 && !warned10) {
            warned10 = true
            warned20 = true
            return Alert.LOW_10
        }
        if (levelPercent in 0 until 20 && !warned20) {
            warned20 = true
            return Alert.LOW_20
        }
        return null
    }

    companion object {
        const val HOT_C = 42f
        const val COOL_C = 39f
        const val HOT_REPEAT_MS = 30 * 60_000L
    }
}
