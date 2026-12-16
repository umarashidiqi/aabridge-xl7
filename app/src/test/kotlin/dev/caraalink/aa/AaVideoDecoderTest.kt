package dev.caraalink.aa

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A dropped frame leaves the decoder's reference chain broken. Feeding the following P-frames
 * then paints garbage over the last good picture until the stream's next IDR, which AA sends on
 * its own schedule (up to the 3 s GOP). These pin the rule that made the decoder freeze instead
 * of corrupt.
 */
class AaVideoDecoderTest {

    private fun nal(type: Int): ByteArray = byteArrayOf(0, 0, 0, 1, (0x60 or type).toByte(), 0x11, 0x22)

    @Test
    fun aHealthyStreamAcceptsEveryFrame() {
        assertTrue(AaVideoDecoder.shouldFeed(waitingForKeyframe = false, nal(type = 1)))
        assertTrue(AaVideoDecoder.shouldFeed(waitingForKeyframe = false, nal(type = 5)))
    }

    @Test
    fun afterADropOnlyAnIdrGetsThrough() {
        // P-frame: would reference state the decoder never had.
        assertFalse(AaVideoDecoder.shouldFeed(waitingForKeyframe = true, nal(type = 1)))
        assertTrue(AaVideoDecoder.shouldFeed(waitingForKeyframe = true, nal(type = 5)))
    }

    @Test
    fun aDecoderWaitingForItsKeyframeStillTakesTheCodecConfig() {
        // A fresh decoder starts waiting; SPS/PPS must reach it ahead of the IDR.
        assertTrue(AaVideoDecoder.shouldFeed(waitingForKeyframe = true, nal(type = 7)))
        assertTrue(AaVideoDecoder.shouldFeed(waitingForKeyframe = true, nal(type = 8)))
        assertFalse(AaVideoDecoder.containsConfig(nal(type = 1)))
        assertFalse(AaVideoDecoder.containsConfig(nal(type = 5)))
    }

    @Test
    fun idrIsRecognisedWithBothStartCodeForms() {
        assertTrue(AaVideoDecoder.containsIdr(byteArrayOf(0, 0, 1, 0x65, 0x00)))
        assertTrue(AaVideoDecoder.containsIdr(byteArrayOf(0, 0, 0, 1, 0x65, 0x00)))
        assertFalse(AaVideoDecoder.containsIdr(byteArrayOf(0, 0, 0, 1, 0x41, 0x00)))
        // SPS/PPS ahead of the IDR must not be mistaken for one.
        val spsPpsThenIdr = byteArrayOf(0, 0, 0, 1, 0x67, 0x00, 0, 0, 0, 1, 0x68, 0x00, 0, 0, 0, 1, 0x65, 0x00)
        assertTrue(AaVideoDecoder.containsIdr(spsPpsThenIdr))
    }
}
