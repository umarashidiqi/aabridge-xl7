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

    @Test
    fun theFreeOpensAreFreeAndTheNextOneAsks() {
        for (opens in 1..Donation.FREE_OPENS) assertFalse(Donation.mustDonate(enabled = true, opens = opens, unlocked = false, carConnected = false))
        assertEquals(10, Donation.FREE_OPENS)
        assertTrue(Donation.mustDonate(enabled = true, opens = 11, unlocked = false, carConnected = false))
    }

    @Test
    fun aDonorAConnectedCarOrABuildWithoutServerIsNeverAsked() {
        assertFalse(Donation.mustDonate(enabled = true, opens = 50, unlocked = true, carConnected = false))
        assertFalse(Donation.mustDonate(enabled = true, opens = 50, unlocked = false, carConnected = true))
        assertFalse(Donation.mustDonate(enabled = false, opens = 50, unlocked = false, carConnected = false))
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
