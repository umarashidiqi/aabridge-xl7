package dev.caraalink.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The video gives way to Bluetooth audio only where they share a radio: over the hotspot, while media plays. */
class BluetoothAudioPolicyTest {

    @Test
    fun noCapOverACableOrWithNothingPlaying() {
        assertNull(BluetoothAudioPolicy.maxBitRate(wireless = false, mediaPlaying = true))
        assertNull(BluetoothAudioPolicy.maxBitRate(wireless = true, mediaPlaying = false))
    }

    @Test
    fun musicOverTheHotspotCapsTheVideo() {
        // A steady 2.5 Mbps still crackled on a MediaTek Xiaomi, so the cap sits below it.
        assertEquals(1_500_000, BluetoothAudioPolicy.maxBitRate(wireless = true, mediaPlaying = true))
    }

    @Test
    fun theLowerOfHeatAndAudioWins() {
        assertEquals(1_500_000, BluetoothAudioPolicy.liveBitRate(4_194_304, 1_500_000))
        // Already lower for heat: the audio cap does not raise it.
        assertEquals(1_000_000, BluetoothAudioPolicy.liveBitRate(1_000_000, 1_500_000))
        assertEquals(4_194_304, BluetoothAudioPolicy.liveBitRate(4_194_304, null))
        // Zero is the encoder's own default, left alone.
        assertEquals(0, BluetoothAudioPolicy.liveBitRate(0, 1_500_000))
    }
}
