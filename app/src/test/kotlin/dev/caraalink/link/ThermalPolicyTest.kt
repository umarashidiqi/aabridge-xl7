package dev.caraalink.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Thermal back-off is arithmetic, so it is tested without an Android runtime: the decision matters
 * more than the constant names. A long drive under a windscreen throttles the phone, and the
 * encoder is one of the first things to start dropping frames.
 */
class ThermalPolicyTest {

    @Test
    fun aCoolPhoneIsNotCappedAtAll() {
        assertNull(ThermalPolicy.limitsFor(ThermalPolicy.NONE))
        assertNull(ThermalPolicy.limitsFor(ThermalPolicy.LIGHT))
    }

    @Test
    fun theHotspotBacksOffAlreadyAtLightHeat() {
        // Over Wi-Fi the radio sends the whole stream on top of the encoding, so it starts sooner.
        val cap = ThermalPolicy.limitsFor(ThermalPolicy.LIGHT, wireless = true)

        assertEquals(1280, cap?.maxWidth)
        assertEquals(2_500_000, cap?.maxBitRate)
        assertNull(ThermalPolicy.limitsFor(ThermalPolicy.NONE, wireless = true))
    }

    @Test
    fun theLiveBitrateDropsWhenHotAndComesBackWhenCool() {
        val carAsked = 4_194_304

        assertEquals(carAsked, ThermalPolicy.liveBitRate(carAsked, ThermalPolicy.LIGHT, wireless = false))
        assertEquals(2_500_000, ThermalPolicy.liveBitRate(carAsked, ThermalPolicy.LIGHT, wireless = true))
        assertEquals(1_500_000, ThermalPolicy.liveBitRate(carAsked, ThermalPolicy.SEVERE, wireless = false))
        assertEquals(carAsked, ThermalPolicy.liveBitRate(carAsked, ThermalPolicy.NONE, wireless = true))
    }

    @Test
    fun aHotBatteryStandsInForAPhoneThatReportsNoThermalStatus() {
        // A Mi 8 on LineageOS reported NONE all drive while its battery reached 50 °C.
        assertEquals(ThermalPolicy.NONE, ThermalPolicy.statusFromBattery(null))
        assertEquals(ThermalPolicy.NONE, ThermalPolicy.statusFromBattery(41f))
        assertEquals(ThermalPolicy.LIGHT, ThermalPolicy.statusFromBattery(42f))
        assertEquals(ThermalPolicy.MODERATE, ThermalPolicy.statusFromBattery(46f))
        assertEquals(ThermalPolicy.SEVERE, ThermalPolicy.statusFromBattery(50f))
        assertEquals(ThermalPolicy.CRITICAL, ThermalPolicy.statusFromBattery(52f))
    }

    @Test
    fun theLiveBitrateNeverRaisesALowerConfiguredOne() {
        assertEquals(1_000_000, ThermalPolicy.liveBitRate(1_000_000, ThermalPolicy.MODERATE, wireless = true))
    }

    @Test
    fun moderateHeatStopsTheCarFromAskingForMoreThanThePhoneCanEncode() {
        val cap = ThermalPolicy.limitsFor(ThermalPolicy.MODERATE)

        assertEquals(1280, cap?.maxWidth)
        assertEquals(720, cap?.maxHeight)
        assertEquals(30, cap?.maxFps)
        assertEquals(2_500_000, cap?.maxBitRate)
    }

    @Test
    fun severeHeatBacksOffFurtherThanCriticalDoesNotHaveTo() {
        val severe = ThermalPolicy.limitsFor(ThermalPolicy.SEVERE)
        val critical = ThermalPolicy.limitsFor(ThermalPolicy.CRITICAL)

        assertEquals(24, severe?.maxFps)
        assertEquals(1_500_000, severe?.maxBitRate)
        assertEquals(20, critical?.maxFps)
        assertEquals(1_000_000, critical?.maxBitRate)
    }

    @Test
    fun worseThanCriticalNeverLoosensTheCap() {
        // EMERGENCY and SHUTDOWN must not fall through to "no cap" because of a missing branch.
        val shutdown = ThermalPolicy.limitsFor(ThermalPolicy.SHUTDOWN)

        assertEquals(960, shutdown?.maxWidth)
        assertEquals(1_000_000, shutdown?.maxBitRate)
    }

    @Test
    fun theTighterOfTwoCapsWins() {
        val preset = StreamLimits()
        val thermal = StreamLimits(maxWidth = 960, maxHeight = 540, maxFps = 20, maxBitRate = 1_000_000)

        val merged = tightest(preset, thermal)

        assertEquals(960, merged?.maxWidth)
        assertEquals(540, merged?.maxHeight)
        assertEquals(20, merged?.maxFps)
        assertEquals(1_000_000, merged?.maxBitRate)
    }

    @Test
    fun aMissingCapNeverLoosensTheOther() {
        val thermal = StreamLimits(maxWidth = 1280, maxHeight = 720, maxFps = 24, maxBitRate = 1_500_000)

        assertEquals(thermal, tightest(null, thermal))
        assertEquals(thermal, tightest(thermal, null))
        assertNull(tightest(null, null))
    }

    @Test
    fun aThermalCapAppliesEvenWhenThePresetIsOff() {
        // The preset is a preference; thermal is a fact about the phone. The cap must still bite:
        // 1920x720 scaled by 1280/1920 = 1280x480, at 24 fps and 1.5 Mbps.
        val carRequest = CaptureConfig(1920, 720, 30, 1, 4_194_304, 1, 0, 0)

        val capped = carRequest.clampedTo(ThermalPolicy.limitsFor(ThermalPolicy.SEVERE))

        assertEquals(1280 to 480, capped.width to capped.height)
        assertEquals(24, capped.wantFps)
        assertEquals(1_500_000, capped.bitRate)
    }
}
