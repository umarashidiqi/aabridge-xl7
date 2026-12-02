package dev.caraalink.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class LogRedactorTest {
    @Test
    fun hidesHeadUnitIdAndSerial() {
        val line = """PXC C2P 0x10010 len=120 {"HUID":"A1B2C3","HUName":"Carbit-36d1","sn": "9947XYZ"}"""
        assertEquals(
            """PXC C2P 0x10010 len=120 {"HUID":"***","HUName":"Carbit-36d1","sn":"***"}""",
            LogRedactor.redact(line),
        )
    }

    @Test
    fun hidesAValueCutByThePreview() {
        assertEquals("""{"client_set":"easy_conn","sn":"***"""", LogRedactor.redact("""{"client_set":"easy_conn","sn":"99471234"""))
    }

    @Test
    fun leavesOtherLinesAlone() {
        val line = "[aa-session] RX MEDIA_START on video session=1"
        assertEquals(line, LogRedactor.redact(line))
    }
}
