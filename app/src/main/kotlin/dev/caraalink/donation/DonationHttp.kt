package dev.caraalink.donation

import org.json.JSONObject
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

/**
 * Connections to the donation Worker that survive a blocked `*.workers.dev`. Some Indonesian mobile
 * networks answer that name with their own block server (seen: 16.78.17.99), which never accepts on
 * port 443, so every check timed out. A request is tried as usual first; when it cannot connect, the
 * Worker's address is looked up over DNS-over-HTTPS (Cloudflare, then Google, both by IP so the
 * network's DNS is not involved) and the request goes to that address over [PinnedConnection], with
 * the real name for SNI: the certificate is still checked against the Worker's name, so this is no
 * weaker than the normal way.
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
        } catch (e: Exception) {
            android.util.Log.w(TAG, "$host at $ip failed too: $e")
            throw e
        } finally {
            conn.disconnect()
        }
    }

    private fun plain(url: URL, timeoutMs: Int) = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
    }

    /** [url] at [ip], with the Worker's name for SNI, the certificate check and the Host header. */
    private fun pinned(url: URL, ip: String, timeoutMs: Int): HttpURLConnection = PinnedConnection(url, ip, timeoutMs)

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
}
