package dev.caraalink.appdisplay

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

/**
 * AA Bridge talking to its own phone's adbd over Wireless debugging, the way a computer would. Pairing
 * (once, with the six-digit code) trusts this app's key; after that [connectTls] reaches adbd whenever
 * Wireless debugging is on, and a shell command starts [ShellMain]. The key and its self-signed
 * certificate are made once and kept in the app's private files.
 */
class LocalAdb private constructor(private val context: Context) : AbsAdbConnectionManager() {

    private val keyFile = File(context.filesDir, "adb/key.pk8")
    private val certFile = File(context.filesDir, "adb/cert.der")
    private val privateKey: PrivateKey
    private val certificate: Certificate

    init {
        setApi(Build.VERSION.SDK_INT)
        if (!keyFile.exists() || !certFile.exists()) generate()
        privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
        certificate = CertificateFactory.getInstance("X.509").generateCertificate(certFile.inputStream())
    }

    override fun getPrivateKey(): PrivateKey = privateKey
    override fun getCertificate(): Certificate = certificate
    /** What Wireless debugging lists under "Paired devices". */
    override fun getDeviceName(): String = "AA Bridge"

    /** True once a pairing has gone through, so only Wireless debugging needs to be on to start. */
    fun isPaired(): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PAIRED, false)

    fun markPaired() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_PAIRED, true).apply()

    /** adbd no longer knows this key (the driver removed it under Paired devices): pair again. */
    fun markUnpaired() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_PAIRED, false).apply()

    /** RSA 2048 and a self-signed X.509 certificate for it, with BouncyCastle's ASN.1 only (no bcpkix). */
    private fun generate() {
        keyFile.parentFile?.mkdirs()
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val name = X500Name("CN=AA Bridge")
        val algorithm = AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption, DERNull.INSTANCE)
        val now = System.currentTimeMillis()
        val tbs = V3TBSCertificateGenerator().apply {
            setSerialNumber(ASN1Integer(BigInteger.valueOf(now)))
            setIssuer(name)
            setSubject(name)
            setStartDate(Time(Date(now - DAY_MS)))
            setEndDate(Time(Date(now + 30 * 365 * DAY_MS)))
            setSignature(algorithm)
            setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(pair.public.encoded))
        }.generateTBSCertificate()
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(pair.private)
            update(tbs.encoded)
            sign()
        }
        val certificate = DERSequence(ASN1EncodableVector().apply {
            add(tbs)
            add(algorithm)
            add(DERBitString(signature))
        }).encoded
        keyFile.writeBytes(pair.private.encoded)
        certFile.writeBytes(certificate)
    }

    companion object {
        private const val PREFS = "local_adb"
        private const val KEY_PAIRED = "paired"
        private const val DAY_MS = 24L * 3600 * 1000

        @Volatile private var instance: LocalAdb? = null

        fun get(context: Context): LocalAdb =
            instance ?: synchronized(this) { instance ?: LocalAdb(context.applicationContext).also { instance = it } }
    }
}
