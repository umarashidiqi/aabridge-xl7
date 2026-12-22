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
 * The donation gate: [TRIAL_DAYS] calendar days after this phone first connected to the car, the app
 * asks for a QRIS payment ([createQris], through BorderPay) or a donation on Saweria. The trial's start is kept on the Worker too, by device code, so a
 * reinstall does not start it over, and the Worker's clock counts, not one turned back. A donation
 * whose message carries this phone's [deviceCode] reaches server/donation-worker, which hands back a
 * token signed with a key only that Worker holds. The token is checked here, offline, against the
 * public key built into the APK, and unlocks this phone for good.
 *
 * Never a reason to cut a running car session: callers ask [mustDonate] only before connecting.
 */
object Donation {

    const val TRIAL_DAYS = 15
    /** The least a Saweria donation may be; the Worker's MIN_AMOUNT holds the same. */
    const val SAWERIA_MIN = 5_000
    private const val DAY_MS = 86_400_000L
    const val SAWERIA_URL = "https://saweria.co/umardev"

    /** The Saweria page, for a first donation or, from a donor, another one. */
    fun openSaweria(context: Context) {
        runCatching {
            context.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(SAWERIA_URL))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private const val KEY_TOKEN = "donation_token"
    private const val KEY_TRIAL_START = "trial_start_ms"
    private const val KEY_SERVER_NOW = "trial_server_now_ms"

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
        // "XL7-" and the "aabridge-xl7:" salts date from the XL7-only build. The Worker signs over this
        // exact code, so renaming them would lock every donor out again; they stay as they are.
        return "XL7-${hex.substring(0, 4)}-${hex.substring(4, 8)}"
    }

    /** When the trial began, or null before this phone first connected to the car. */
    fun trialStart(context: Context): Long? = prefs(context).getLong(KEY_TRIAL_START, 0L).takeIf { it > 0 }

    /** The later of this phone's clock and the last time the Worker reported, so turning the clock back gains nothing. */
    fun effectiveNow(context: Context): Long = maxOf(System.currentTimeMillis(), prefs(context).getLong(KEY_SERVER_NOW, 0L))

    /** Trial days left, 0 once over, or null before it has started. */
    fun daysLeft(context: Context): Int? = trialStart(context)?.let { daysLeft(it, effectiveNow(context)) }

    internal fun daysLeft(startMs: Long, nowMs: Long): Int =
        (TRIAL_DAYS - ((nowMs - startMs).coerceAtLeast(0) / DAY_MS).toInt()).coerceAtLeast(0)

    /** The car streamed: start the trial if it has not started, here and on the Worker. */
    fun markConnected(context: Context) {
        val p = prefs(context)
        if (p.getLong(KEY_TRIAL_START, 0L) == 0L) p.edit().putLong(KEY_TRIAL_START, effectiveNow(context)).apply()
        if (enabled) Thread({ trialRequest(context, start = true) }, "TrialStart").start()
    }

    /** On launch: learn an earlier start this phone forgot (reinstall, cleared data) and the Worker's clock. */
    fun syncTrial(context: Context) {
        if (enabled) Thread({ trialRequest(context, start = false) }, "TrialSync").start()
    }

    /** Debug builds: `debug_force_doh` in the app's preferences takes the blocked-network way on purpose. */
    private fun debugFallback(context: Context) {
        if (BuildConfig.DEBUG) DonationHttp.forceFallback = prefs(context).getBoolean("debug_force_doh", false)
    }

    private fun trialRequest(context: Context, start: Boolean) = runCatching {
        debugFallback(context)
        val code = URLEncoder.encode(deviceCode(context), "UTF-8")
        DonationHttp.call(
            URL("${BuildConfig.DONATION_API.trimEnd('/')}/trial?device=$code"),
            prepare = { it.requestMethod = if (start) "POST" else "GET" },
        ) { conn ->
            if (conn.responseCode != 200) return@call
            val json = JSONObject(conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
            mergeTrial(context, parseIso(json.optString("start")), parseIso(json.optString("now")))
        }
    }

    private fun mergeTrial(context: Context, serverStart: Long?, serverNow: Long?) {
        val p = prefs(context)
        val edit = p.edit()
        if (serverNow != null) edit.putLong(KEY_SERVER_NOW, maxOf(serverNow, p.getLong(KEY_SERVER_NOW, 0L)))
        val local = p.getLong(KEY_TRIAL_START, 0L)
        if (serverStart != null && (local == 0L || serverStart < local)) edit.putLong(KEY_TRIAL_START, serverStart)
        edit.apply()
    }

    private fun parseIso(text: String?): Long? =
        text?.takeIf { it.isNotBlank() && it != "null" }?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }

    fun isUnlocked(context: Context): Boolean {
        val token = prefs(context).getString(KEY_TOKEN, null) ?: return false
        return verifyToken(BuildConfig.DONATION_PUBKEY, deviceCode(context), token)
    }

    /** Whether to show the donation screen instead of connecting. */
    fun mustDonate(context: Context, carConnected: Boolean): Boolean =
        mustDonate(enabled, isUnlocked(context), carConnected, trialStart(context), effectiveNow(context))

    internal fun mustDonate(enabled: Boolean, unlocked: Boolean, carConnected: Boolean, trialStartMs: Long?, nowMs: Long): Boolean =
        enabled && !unlocked && !carConnected && trialStartMs != null && daysLeft(trialStartMs, nowMs) == 0

    sealed interface Check {
        data object Unlocked : Check
        data class NotYet(val message: String) : Check
        data class Failed(val message: String) : Check
    }

    /** Asks the Worker whether this phone has donated, and keeps the token if it has. Blocking. */
    fun checkWithServer(context: Context): Check {
        debugFallback(context)
        val code = deviceCode(context)
        val url = URL("${BuildConfig.DONATION_API.trimEnd('/')}/unlock?device=${URLEncoder.encode(code, "UTF-8")}")
        return try { DonationHttp.call(url) { conn ->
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
        } } catch (e: Exception) {
            Check.Failed(e.message ?: e.toString())
        }
    }

    /**
     * A donor who forgot to write the code: the email used on Saweria and the exact amount let the
     * Worker match that donation to this phone, once. Then fetches the token as [checkWithServer]. Blocking.
     */
    fun claim(context: Context, email: String, amount: String): Check {
        debugFallback(context)
        val prepare: (HttpURLConnection) -> Unit = {
            it.requestMethod = "POST"
            it.doOutput = true
            it.setRequestProperty("content-type", "application/json")
        }
        return try { DonationHttp.call(URL("${BuildConfig.DONATION_API.trimEnd('/')}/claim"), prepare = prepare) { conn ->
            val payload = JSONObject().put("device", deviceCode(context)).put("email", email.trim()).put("amount", amount.trim())
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            val body = (if (status in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val error = runCatching { JSONObject(body).optString("error") }.getOrNull().orEmpty()
            when (status) {
                200 -> checkWithServer(context)
                400, 404, 429 -> Check.NotYet(error)
                else -> Check.Failed("HTTP $status")
            }
        } } catch (e: Exception) {
            Check.Failed(e.message ?: e.toString())
        }
    }

    /** A QRIS charge on BorderPay for this phone: the QR to pay, its page, the amount and when it lapses. */
    data class Qris(val reference: String, val qr: String, val payUrl: String?, val amount: Int, val expiresAtMs: Long?)

    sealed interface QrisResult {
        data class Ready(val qris: Qris) : QrisResult
        /** This phone is already paid for; [checkWithServer] fetches the token. */
        data object AlreadyUnlocked : QrisResult
        data class Failed(val message: String) : QrisResult
    }

    /**
     * Asks the Worker for a new QRIS charge (BorderPay) of [amount] rupiah; the Worker refuses one below
     * its minimum or above the QRIS ceiling, with the reason. [again] is a donor giving once more: the
     * Worker makes the charge although this phone is already unlocked. The phone's code travels
     * inside the charge, so paying it unlocks this phone with nothing typed; [checkWithServer] then finds
     * it as it finds a Saweria donation. Blocking.
     */
    fun createQris(context: Context, amount: Int, again: Boolean = false): QrisResult {
        debugFallback(context)
        val prepare: (HttpURLConnection) -> Unit = {
            it.requestMethod = "POST"
            it.doOutput = true
            it.setRequestProperty("content-type", "application/json")
        }
        return try { DonationHttp.call(URL("${BuildConfig.DONATION_API.trimEnd('/')}/pay"), timeoutMs = 15_000, prepare = prepare) { conn ->
            val payload = JSONObject().put("device", deviceCode(context)).put("amount", amount).put("again", again)
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            val body = (if (status in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull()
            val qr = json?.optString("qr").orEmpty()
            when {
                status == 200 && qr.isNotEmpty() -> QrisResult.Ready(
                    Qris(
                        reference = json!!.optString("reference"),
                        qr = qr,
                        payUrl = json.optString("payUrl").takeIf { it.startsWith("https://") },
                        amount = json.optInt("amount"),
                        expiresAtMs = parseIso(json.optString("expiresAt").takeIf { it.isNotEmpty() }),
                    ),
                )
                status == 409 -> QrisResult.AlreadyUnlocked
                else -> QrisResult.Failed(json?.optString("error").orEmpty().ifBlank { "HTTP $status" })
            }
        } } catch (e: Exception) {
            QrisResult.Failed(e.message ?: e.toString())
        }
    }

    /** Whether the QRIS charge [reference] has been paid, for a donor's thank-you; null when the Worker cannot be asked. Blocking. */
    fun qrisPaid(reference: String): Boolean? = runCatching {
        val url = URL("${BuildConfig.DONATION_API.trimEnd('/')}/paid?ref=${URLEncoder.encode(reference, "UTF-8")}")
        DonationHttp.call(url) { conn ->
            if (conn.responseCode != 200) return@call null
            JSONObject(conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }).optBoolean("paid")
        }
    }.getOrNull()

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
