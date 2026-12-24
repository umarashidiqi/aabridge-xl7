package dev.caraalink.link

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LinkTroubleTest {
    private val eio = "read failed: EIO (I/O error)"
    private val min = 60_000L

    @Before
    fun reset() {
        // A long session clears whatever an earlier test left.
        LinkTrouble.onUsbEnded(eio, LinkTrouble.STEADY_MS, 0)
    }

    @Test
    fun threeShortDropsInFiveMinutesAreFlaky() {
        assertFalse(LinkTrouble.onUsbEnded(eio, 10_000, 1 * min))
        assertFalse(LinkTrouble.onUsbEnded(eio, 3_000, 2 * min))
        assertTrue(LinkTrouble.onUsbEnded(eio, 30_000, 3 * min))
        assertTrue(LinkTrouble.usbFlaky.value)
        // Said once: the next drop does not trip it again.
        assertFalse(LinkTrouble.onUsbEnded(eio, 5_000, 4 * min))
    }

    @Test
    fun dropsSpreadOverTenMinutesAreNot() {
        LinkTrouble.onUsbEnded(eio, 10_000, 0)
        LinkTrouble.onUsbEnded(eio, 10_000, 5 * min + 1)
        LinkTrouble.onUsbEnded(eio, 10_000, 10 * min + 2)
        assertFalse(LinkTrouble.usbFlaky.value)
    }

    @Test
    fun otherEndsAndLongSessionsDoNotCount() {
        repeat(3) { LinkTrouble.onUsbEnded("stopped by user", 5_000, it * min) }
        repeat(3) { LinkTrouble.onUsbEnded(eio, 2 * min, it * min) }
        assertFalse(LinkTrouble.usbFlaky.value)
    }

    @Test
    fun aSteadySessionClearsIt() {
        repeat(3) { LinkTrouble.onUsbEnded(eio, 5_000, it * min) }
        assertTrue(LinkTrouble.usbFlaky.value)
        LinkTrouble.onUsbEnded(eio, LinkTrouble.STEADY_MS, 20 * min)
        assertFalse(LinkTrouble.usbFlaky.value)
    }

    @Test
    fun theWindowIsFiveMinutes() {
        assertTrue(LinkTrouble.usbFlakyOf(listOf(0, min, 4 * min), 5 * min))
        assertFalse(LinkTrouble.usbFlakyOf(listOf(0, min, 4 * min), 5 * min + 1))
    }
}
