package dev.caraalink.donation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class DonationHttpTest {

    @Test
    fun theFirstARecordIsTakenFromEitherResolversAnswer() {
        // Cloudflare's and Google's JSON look alike; a CNAME may come first.
        val json = """{"Status":0,"Answer":[
            {"name":"x.workers.dev","type":5,"TTL":300,"data":"x.cdn.cloudflare.net."},
            {"name":"x.workers.dev","type":1,"TTL":300,"data":"104.21.78.76"},
            {"name":"x.workers.dev","type":1,"TTL":300,"data":"172.67.217.224"}]}"""
        assertEquals("104.21.78.76", DonationHttp.firstIpv4(json))
    }

    @Test
    fun noAnswerOrNoJsonIsNoAddress() {
        assertNull(DonationHttp.firstIpv4("""{"Status":3}"""))
        assertNull(DonationHttp.firstIpv4("<html>blocked</html>"))
        assertNull(DonationHttp.firstIpv4("""{"Answer":[{"type":28,"data":"2606:4700::6815:4e4c"}]}"""))
    }

    @Test
    fun onlyFailuresToReachTheWorkerTakeTheOtherWay() {
        assertTrue(DonationHttp.blocked(SocketTimeoutException("failed to connect to x/16.78.17.99 (port 443) after 5000ms")))
        assertTrue(DonationHttp.blocked(ConnectException("refused")))
        assertTrue(DonationHttp.blocked(UnknownHostException("x")))
        assertTrue(DonationHttp.blocked(IOException("wrapped", ConnectException("refused"))))
        assertFalse(DonationHttp.blocked(IOException("unexpected end of stream")))
        assertFalse(DonationHttp.blocked(IllegalStateException("bug")))
    }

    @Test
    fun aChunkedReplyIsReadWhole() {
        val raw = "HTTP/1.1 404 Not Found\r\nContent-Type: application/json\r\nTransfer-Encoding: chunked\r\n\r\n" +
            "7\r\n{\"error\r\n9\r\n\":\"none\"}\r\n0\r\n\r\n"
        val input = raw.byteInputStream(Charsets.ISO_8859_1)
        val (code, headers) = PinnedConnection.readHead(input)
        assertEquals(404, code)
        assertEquals("{\"error\":\"none\"}", String(PinnedConnection.readBody(input, headers)))
    }

    @Test
    fun aSizedReplyStopsAtItsLength() {
        val input = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\n{}trailing".byteInputStream(Charsets.ISO_8859_1)
        val (code, headers) = PinnedConnection.readHead(input)
        assertEquals(200, code)
        assertEquals("{}", String(PinnedConnection.readBody(input, headers)))
    }
}
