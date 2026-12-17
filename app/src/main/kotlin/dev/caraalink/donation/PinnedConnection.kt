package dev.caraalink.donation

import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * One small HTTPS request to [url]'s host at the address [ip], over a socket of our own: Android's
 * HttpsURLConnection to a bare address sends no server name, which Cloudflare refuses. The TLS socket
 * carries the real name (SNI) and checks the certificate against it (endpoint identification), as a
 * normal request would. Enough of HttpURLConnection for the donation calls: method, headers, a body,
 * the status and the reply (plain or chunked); one request, then the socket closes.
 */
internal class PinnedConnection(url: URL, private val ip: String, private val timeoutMs: Int) : HttpURLConnection(url) {

    private val headers = LinkedHashMap<String, String>()
    private val body = ByteArrayOutputStream()
    private var socket: SSLSocket? = null
    private var status = -1
    private var reply: ByteArray = ByteArray(0)

    override fun setRequestProperty(key: String, value: String) {
        headers[key] = value
    }

    override fun connect() {
        if (connected) return
        val host = url.host
        val port = if (url.port > 0) url.port else 443
        val raw = Socket()
        raw.connect(InetSocketAddress(ip, port), timeoutMs)
        raw.soTimeout = timeoutMs
        val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
        ssl.sslParameters = ssl.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        ssl.startHandshake()
        socket = ssl
        connected = true
    }

    override fun getOutputStream(): OutputStream = body

    override fun getResponseCode(): Int {
        if (status >= 0) return status
        connect()
        val s = socket ?: throw IOException("not connected")
        val path = url.file.ifEmpty { "/" }
        val head = StringBuilder()
            .append(requestMethod).append(' ').append(path).append(" HTTP/1.1\r\n")
            .append("Host: ").append(url.host).append("\r\n")
            .append("Connection: close\r\n")
            .append("Accept-Encoding: identity\r\n")
        headers.forEach { (k, v) -> head.append(k).append(": ").append(v).append("\r\n") }
        if (doOutput || body.size() > 0) head.append("Content-Length: ").append(body.size()).append("\r\n")
        head.append("\r\n")
        s.outputStream.apply {
            write(head.toString().toByteArray(Charsets.ISO_8859_1))
            body.writeTo(this)
            flush()
        }
        val input = BufferedInputStream(s.inputStream)
        val (code, replyHeaders) = readHead(input)
        status = code
        reply = readBody(input, replyHeaders)
        return status
    }

    override fun getInputStream(): InputStream {
        val code = responseCode
        if (code >= 400) throw IOException("HTTP $code")
        return ByteArrayInputStream(reply)
    }

    override fun getErrorStream(): InputStream? = if (status >= 400) ByteArrayInputStream(reply) else null

    override fun disconnect() {
        runCatching { socket?.close() }
        socket = null
    }

    override fun usingProxy() = false

    companion object {
        /** The status line and headers (names lower-cased). */
        internal fun readHead(input: InputStream): Pair<Int, Map<String, String>> {
            val statusLine = readLine(input) ?: throw IOException("no reply")
            val code = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("bad status line: $statusLine")
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
            return code to headers
        }

        /** The body by Content-Length, chunks, or to the end (the connection closes after one request). */
        internal fun readBody(input: InputStream, headers: Map<String, String>): ByteArray {
            val out = ByteArrayOutputStream()
            if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
                while (true) {
                    val size = readLine(input)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: break
                    if (size == 0) break
                    out.write(readExactly(input, size))
                    readLine(input)
                }
            } else {
                val length = headers["content-length"]?.toIntOrNull()
                if (length != null) out.write(readExactly(input, length)) else input.copyTo(out)
            }
            return out.toByteArray()
        }

        private fun readExactly(input: InputStream, n: Int): ByteArray {
            val buf = ByteArray(n)
            var read = 0
            while (read < n) {
                val r = input.read(buf, read, n - read)
                if (r < 0) throw IOException("reply cut short")
                read += r
            }
            return buf
        }

        private fun readLine(input: InputStream): String? {
            val line = ByteArrayOutputStream()
            while (true) {
                val b = input.read()
                if (b < 0) return if (line.size() == 0) null else line.toString(Charsets.ISO_8859_1.name())
                if (b == '\n'.code) return line.toString(Charsets.ISO_8859_1.name()).trimEnd('\r')
                line.write(b)
            }
        }
    }
}
