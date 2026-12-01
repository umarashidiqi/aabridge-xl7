package dev.caraalink.link

import android.content.Context
import dev.caraalink.diagnostics.DiagnosticLogger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class PxcClientInfoTest {

    private fun frame(cmd: Int, body: ByteArray): ByteArray {
        val total = 16 + body.size
        return ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(cmd).putInt(total).putInt(cmd xor total).putInt(0).put(body).array()
    }

    @Test
    fun `client info reply names the phone's Bluetooth and echoes supportFunction`() {
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(createTempDir())
        val pxc = PxcChannel(DiagnosticLogger(context, "test"), {}, { null }, { "Mi 8 Umar" }, 23)
        val stream = FakeStream()
        pxc.onOpen(stream)
        pxc.onData(stream, frame(0x10000, ByteArray(0))) // the car's C2P channel open
        pxc.onData(stream, frame(PxcChannel.CLIENT_INFO, """{"HUName":"Carbit-36d1","supportFunction":978}""".toByteArray()))

        val reply = stream.written.last()
        assertEquals(PxcChannel.CLIENT_INFO + 1, ByteBuffer.wrap(reply).order(ByteOrder.LITTLE_ENDIAN).getInt(0))
        val json = JSONObject(String(reply, 16, reply.size - 16, Charsets.UTF_8))
        assertEquals("Mi 8 Umar", json.getString("bluetoothName"))
        assertEquals(978L, json.getLong("supportFunction"))
        assertEquals(23, json.getInt("versionCode"))
    }
}
