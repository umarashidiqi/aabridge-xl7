package dev.caraalink.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Socket
import java.net.SocketTimeoutException

/** Gearslip on the same phone dials AA Bridge on loopback; the port must never face the hotspot. */
class AaLoopbackTest {

    @Test
    fun theListenerBindsToLoopbackOnly() {
        AaSessionProbe.bindLoopback(0, 1_000).use { ss ->
            assertTrue(ss.inetAddress.isLoopbackAddress)
        }
    }

    @Test
    fun aClientOnThisPhoneIsAcceptedAndHearsTheHeadUnitFirst() {
        AaSessionProbe.bindLoopback(0, 2_000).use { ss ->
            val client = Thread { Socket("127.0.0.1", ss.localPort).use { it.getInputStream().read() } }.apply { start() }
            AaSessionProbe.acceptLoopbackOnly(ss) {}.use { accepted ->
                assertTrue(accepted.inetAddress.isLoopbackAddress)
                // The head unit speaks first, whichever end opened the connection.
                accepted.getOutputStream().write(AaFraming.versionRequest(AaFraming.PROTOCOL_MAJOR, AaFraming.PROTOCOL_MINOR))
            }
            client.join(2_000)
        }
    }

    @Test(expected = SocketTimeoutException::class)
    fun noGearslipYetIsATimeoutNotAHang() {
        AaSessionProbe.bindLoopback(0, 200).use { ss -> AaSessionProbe.acceptLoopbackOnly(ss) {} }
    }

    @Test
    fun gearslipIsToldTheSamePortAaBridgeListensOn() = assertEquals(5288, AaSessionProbe.GEARSLIP_PORT)
}
