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

    @Test
    fun cutsAnOldSocketDumpAfterItsHeader() {
        val header = "10 00 01 00 DB 04 00 00 CB 04 01 00 00 00 00 00 "
        val line = "[car-session] RX tcp:10922 (1243 bytes): " + header + "7B 0A 20 20 20 22 48 55 49 44 22 | .....{\"HUID\" : \"1006519091194671\""
        assertEquals("[car-session] RX tcp:10922 (1243 bytes): " + header + "<redacted>", LogRedactor.redact(line))
    }

    @Test
    fun leavesTheNewHeaderOnlyDumpAlone() {
        val line = "[car-session] RX tcp:10922 head of 1243 (16 bytes): 10 00 01 00 DB 04 00 00 CB 04 01 00 00 00 00 00  | ................"
        assertEquals(line, LogRedactor.redact(line))
    }
}
