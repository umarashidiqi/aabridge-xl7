package dev.caraalink.donation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class DonationTest {

    private val day = 86_400_000L
    private val start = 1_764_547_200_000L // 1 Dec 2026, 00:00 UTC

    @Test
    fun beforeTheFirstConnectionTheTrialHasNotStarted() {
        assertFalse(Donation.mustDonate(enabled = true, unlocked = false, carConnected = false, trialStartMs = null, nowMs = start + 400 * day))
    }

    @Test
    fun fifteenCalendarDaysAreFreeAndTheSixteenthAsks() {
        assertEquals(15, Donation.TRIAL_DAYS)
        assertEquals(15, Donation.daysLeft(start, start))
        assertEquals(1, Donation.daysLeft(start, start + 14 * day + 1))
        for (d in 0 until 15) {
            assertFalse(Donation.mustDonate(enabled = true, unlocked = false, carConnected = false, trialStartMs = start, nowMs = start + d * day))
        }
        assertTrue(Donation.mustDonate(enabled = true, unlocked = false, carConnected = false, trialStartMs = start, nowMs = start + 15 * day))
        assertEquals(0, Donation.daysLeft(start, start + 90 * day))
    }

    @Test
    fun aClockSetBeforeTheStartGivesNoExtraDays() {
        assertEquals(15, Donation.daysLeft(start, start - 30 * day))
    }

    @Test
    fun aDonorAConnectedCarOrABuildWithoutServerIsNeverAsked() {
        val late = start + 60 * day
        assertFalse(Donation.mustDonate(enabled = true, unlocked = true, carConnected = false, trialStartMs = start, nowMs = late))
        assertFalse(Donation.mustDonate(enabled = true, unlocked = false, carConnected = true, trialStartMs = start, nowMs = late))
        assertFalse(Donation.mustDonate(enabled = false, unlocked = false, carConnected = false, trialStartMs = start, nowMs = late))
    }

    @Test
    fun deviceCodesAreStableAndShaped() {
        val code = Donation.codeFor("a1b2c3d4e5f6")
        assertEquals(code, Donation.codeFor("a1b2c3d4e5f6"))
        assertTrue(code.matches(Regex("XL7-[0-9A-F]{4}-[0-9A-F]{4}")))
    }

    /** Signs like the Worker does (raw r||s) and checks the app accepts only the right code. */
    @Test
    fun aTokenUnlocksOnlyThePhoneItWasMadeFor() {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val pub = Base64.getEncoder().encodeToString(pair.public.encoded)
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private)
            update("aabridge-xl7:unlock:v1:XL7-4F2A-91C3".toByteArray())
            sign()
        }
        val token = Base64.getEncoder().encodeToString(derToRaw(der))
        assertTrue(Donation.verifyToken(pub, "XL7-4F2A-91C3", token))
        assertFalse(Donation.verifyToken(pub, "XL7-0000-0000", token))
        val tampered = derToRaw(der).also { it[10] = (it[10] + 1).toByte() }
        assertFalse(Donation.verifyToken(pub, "XL7-4F2A-91C3", Base64.getEncoder().encodeToString(tampered)))
        assertFalse(Donation.verifyToken(pub, "XL7-4F2A-91C3", "not base64!"))
    }

    private fun derToRaw(der: ByteArray): ByteArray {
        var i = 2
        fun next(): ByteArray {
            val len = der[i + 1].toInt()
            val v = der.copyOfRange(i + 2, i + 2 + len)
            i += 2 + len
            return v.takeLast(32).toByteArray().let { ByteArray(32 - it.size) + it }
        }
        return next() + next()
    }
}
