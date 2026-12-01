package dev.caraalink.donation

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import androidx.preference.PreferenceManager
import dev.caraalink.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * The donation gate: after [FREE_OPENS] launches the app asks for a donation on Saweria. A donation
 * whose message carries this phone's [deviceCode] reaches server/donation-worker, which hands back a
 * token signed with a key only that Worker holds. The token is checked here, offline, against the
 * public key built into the APK, and unlocks this phone for good.
 *
 * Never a reason to cut a running car session: callers ask [mustDonate] only before connecting.
 */
object Donation {

    const val FREE_OPENS = 10
    const val SAWERIA_URL = "https://saweria.co/umardev"

    private const val KEY_OPENS = "donation_opens"
    private const val KEY_TOKEN = "donation_token"

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    /** Off when the build has no Worker to ask, so nobody is locked out with no way to unlock. */
    val enabled: Boolean get() = BuildConfig.DONATION_API.isNotBlank()

    /**
     * XL7-XXXX-XXXX from ANDROID_ID, which stays the same across reinstalls of the same signed APK,
     * so a reinstall finds the earlier donation again.
     */
    @SuppressLint("HardwareIds")
    fun deviceCode(context: Context): String {
        val id = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
        return codeFor(id)
    }

    internal fun codeFor(androidId: String): String {
        val hash = MessageDigest.getInstance("SHA-256").digest("aabridge-xl7:$androidId".toByteArray())
        val hex = hash.take(4).joinToString("") { "%02X".format(it) }
        return "XL7-${hex.substring(0, 4)}-${hex.substring(4, 8)}"
    }

    fun opens(context: Context): Int = prefs(context).getInt(KEY_OPENS, 0)

    /** One per fresh launch of the app, not per rotation. */
    fun countOpen(context: Context) = prefs(context).edit().putInt(KEY_OPENS, opens(context) + 1).apply()

    fun isUnlocked(context: Context): Boolean {
        val token = prefs(context).getString(KEY_TOKEN, null) ?: return false
        return verifyToken(BuildConfig.DONATION_PUBKEY, deviceCode(context), token)
    }

    /** Whether to show the donation screen instead of connecting. */
    fun mustDonate(context: Context, carConnected: Boolean): Boolean =
        mustDonate(enabled, opens(context), isUnlocked(context), carConnected)

    internal fun mustDonate(enabled: Boolean, opens: Int, unlocked: Boolean, carConnected: Boolean): Boolean =
        enabled && !unlocked && !carConnected && opens > FREE_OPENS

    sealed interface Check {
        data object Unlocked : Check
        data class NotYet(val message: String) : Check
        data class Failed(val message: String) : Check
    }

    /** Asks the Worker whether this phone has donated, and keeps the token if it has. Blocking. */
    fun checkWithServer(context: Context): Check {
        val code = deviceCode(context)
        val url = URL("${BuildConfig.DONATION_API.trimEnd('/')}/unlock?device=${URLEncoder.encode(code, "UTF-8")}")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
        }
        return try {
            val status = conn.responseCode
            val body = (if (status in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull()
            when {
                status == 200 -> {
                    val token = json?.optString("token").orEmpty()
                    if (verifyToken(BuildConfig.DONATION_PUBKEY, code, token)) {
                        prefs(context).edit().putString(KEY_TOKEN, token).apply()
                        Check.Unlocked
                    } else {
                        Check.Failed("Token dari server tidak valid")
                    }
                }
                status == 404 -> Check.NotYet(json?.optString("error").orEmpty())
                else -> Check.Failed("HTTP $status")
            }
        } catch (e: Exception) {
            Check.Failed(e.message ?: e.toString())
        } finally {
            conn.disconnect()
        }
    }

    /** The token is the Worker's ECDSA P-256 signature, raw r||s, over `aabridge-xl7:unlock:v1:<code>`. */
    internal fun verifyToken(publicKeyB64: String, code: String, tokenB64: String): Boolean = runCatching {
        val raw = Base64.getDecoder().decode(tokenB64)
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyB64)))
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update("aabridge-xl7:unlock:v1:$code".toByteArray())
            verify(p1363ToDer(raw))
        }
    }.getOrDefault(false)

    /** Web Crypto signs as raw r||s; Java verifies ASN.1 DER. */
    internal fun p1363ToDer(raw: ByteArray): ByteArray {
        require(raw.size == 64) { "expected 64 bytes, got ${raw.size}" }
        fun integer(part: ByteArray): ByteArray {
            var bytes = part.dropWhile { it == 0.toByte() }.toByteArray()
            if (bytes.isEmpty()) bytes = byteArrayOf(0)
            if (bytes[0].toInt() and 0x80 != 0) bytes = byteArrayOf(0) + bytes
            return byteArrayOf(0x02, bytes.size.toByte()) + bytes
        }
        val body = integer(raw.copyOfRange(0, 32)) + integer(raw.copyOfRange(32, 64))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }
}
