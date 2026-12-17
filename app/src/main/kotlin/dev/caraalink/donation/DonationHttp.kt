package dev.caraalink.donation

import org.json.JSONObject
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Connections to the donation Worker that survive a blocked `*.workers.dev`. Some Indonesian mobile
 * networks answer that name with their own block server (seen: 16.78.17.99), which never accepts on
 * port 443, so every check timed out. A request is tried as usual first; when it cannot connect, the
 * Worker's address is looked up over DNS-over-HTTPS (Cloudflare, then Google, both by IP so the
 * network's DNS is not involved) and the request goes to that address with the real name for TLS:
 * the certificate is still checked against the Worker's name, so this is no weaker than the normal way.
 */
object DonationHttp {

    /** The Worker's address from DNS-over-HTTPS once it worked, for the rest of this run. */
    @Volatile private var known: Pair<String, String>? = null

    /** Debug only: skip the normal lookup, as on a network that blocks the Worker. */
    @Volatile var forceFallback = false

    /**
     * Opens [url], lets [prepare] set the method and headers, connects, then runs [request] and returns
     * its result. Only a failure to connect (before anything is sent) is tried again over the looked-up
     * address, so a request is never sent twice; other errors are thrown as they are.
     */
    fun <T> call(
        url: URL,
        timeoutMs: Int = 5000,
        prepare: (HttpURLConnection) -> Unit = {},
        request: (HttpURLConnection) -> T,
    ): T {
        val host = url.host
        val cached = known?.takeIf { it.first == host }?.second
        if (cached == null && !forceFallback) {
            val conn = plain(url, timeoutMs)
            var connected = false
            try {
                prepare(conn)
                conn.connect()
                connected = true
                return request(conn)
            } catch (e: Exception) {
                if (connected || !blocked(e)) throw e
            } finally {
                conn.disconnect()
            }
        }
        val ip = cached ?: lookUp(host) ?: throw ConnectException("$host is blocked on this network and could not be looked up")
        android.util.Log.i(TAG, "$host unreachable as usual; trying $ip from DNS-over-HTTPS")
        val conn = pinned(url, ip, timeoutMs)
        try {
            prepare(conn)
            conn.connect()
            return request(conn).also {
                if (known == null) android.util.Log.i(TAG, "$host reached at $ip")
                known = host to ip
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun plain(url: URL, timeoutMs: Int) = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
    }

    /** [url] at [ip], with the Worker's name for SNI, the certificate check and the Host header. */
    private fun pinned(url: URL, ip: String, timeoutMs: Int): HttpURLConnection {
        val host = url.host
        val target = URL(url.protocol, ip, url.port, url.file)
        val conn = target.openConnection() as HttpsURLConnection
        conn.sslSocketFactory = SniFactory(HttpsURLConnection.getDefaultSSLSocketFactory(), host)
        conn.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, session ->
            HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)
        }
        conn.setRequestProperty("Host", host)
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        return conn
    }

    /** Errors that mean "could not reach the Worker", worth the second way; an HTTP answer never is. */
    internal fun blocked(e: Throwable): Boolean =
        e is ConnectException || e is SocketTimeoutException || e is UnknownHostException || e is SSLHandshakeException ||
            (e.cause?.let(::blocked) ?: false)

    /** The Worker's IPv4 address over DNS-over-HTTPS, or null when neither resolver answers. */
    private fun lookUp(host: String): String? {
        for (resolver in RESOLVERS) {
            val ip = runCatching {
                val conn = (URL(resolver + host).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    setRequestProperty("accept", "application/dns-json")
                }
                try {
                    if (conn.responseCode != 200) null
                    else firstIpv4(conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            if (ip != null) return ip
        }
        return null
    }

    /** The first A record in a DNS-over-HTTPS JSON answer (both Cloudflare's and Google's shape). */
    internal fun firstIpv4(json: String): String? {
        val answers = runCatching { JSONObject(json).optJSONArray("Answer") }.getOrNull() ?: return null
        for (i in 0 until answers.length()) {
            val a = answers.optJSONObject(i) ?: continue
            val data = a.optString("data")
            if (a.optInt("type") == 1 && IPV4.matches(data)) return data
        }
        return null
    }

    private const val TAG = "DonationHttp"
    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
    private val RESOLVERS = listOf(
        "https://1.1.1.1/dns-query?type=A&name=",
        "https://8.8.8.8/resolve?type=A&name=",
    )

    /** Sets the Worker's name as SNI on every socket, since the URL holds a bare address. */
    private class SniFactory(private val base: SSLSocketFactory, private val host: String) : SSLSocketFactory() {
        private fun named(s: Socket): Socket {
            (s as? SSLSocket)?.let { ssl ->
                ssl.sslParameters = ssl.sslParameters.apply { serverNames = listOf(SNIHostName(host)) }
            }
            return s
        }
        override fun getDefaultCipherSuites(): Array<String> = base.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = base.supportedCipherSuites
        override fun createSocket(s: Socket, h: String, port: Int, autoClose: Boolean): Socket =
            named(base.createSocket(s, host, port, autoClose))
        override fun createSocket(h: String, port: Int): Socket = named(base.createSocket(h, port))
        override fun createSocket(h: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            named(base.createSocket(h, port, localHost, localPort))
        override fun createSocket(address: InetAddress, port: Int): Socket = named(base.createSocket(address, port))
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            named(base.createSocket(address, port, localAddress, localPort))
    }
}
