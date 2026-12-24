package dev.caraalink.link

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Trouble a reconnect does not fix, kept for the whole process so it outlives a Disconnect and Connect:
 * a 2026-12-22 driver tapped those four times while Android Auto's head unit server stayed deaf for 31
 * minutes, after a cable that dropped five times in two minutes. Home says what does help.
 */
object LinkTrouble {

    /** Android Auto's head unit server accepts the car and never answers: it needs Stop and Start. */
    private val _aaStuck = MutableStateFlow(false)
    val aaStuck: StateFlow<Boolean> = _aaStuck.asStateFlow()

    fun setAaStuck(on: Boolean) {
        _aaStuck.value = on
    }

    /** The USB link keeps dropping seconds after it connects: the cable or the port. */
    private val _usbFlaky = MutableStateFlow(false)
    val usbFlaky: StateFlow<Boolean> = _usbFlaky.asStateFlow()

    private val shortEnds = ArrayList<Long>()

    /** A USB session ended after [lastedMs]; true when this end is the one that made the link flaky. */
    @Synchronized
    fun onUsbEnded(reason: String, lastedMs: Long, now: Long): Boolean {
        if (lastedMs >= STEADY_MS) {
            shortEnds.clear()
            _usbFlaky.value = false
            return false
        }
        if (!reason.contains("EIO") || lastedMs >= SHORT_MS) return false
        shortEnds += now
        shortEnds.removeAll { now - it > WINDOW_MS }
        val was = _usbFlaky.value
        _usbFlaky.value = usbFlakyOf(shortEnds, now)
        return !was && _usbFlaky.value
    }

    /** Pure, for tests: [SHORT_DROPS] short drops within [WINDOW_MS] of [now]. */
    fun usbFlakyOf(shortEnds: List<Long>, now: Long): Boolean =
        shortEnds.count { now - it in 0..WINDOW_MS } >= SHORT_DROPS

    const val SHORT_DROPS = 3
    /** A session that ended sooner than this did not get going. */
    const val SHORT_MS = 60_000L
    /** One that lasted this long shows the cable holds now. */
    const val STEADY_MS = 5 * 60_000L
    const val WINDOW_MS = 5 * 60_000L
}
