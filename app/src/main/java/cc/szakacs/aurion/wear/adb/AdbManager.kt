package cc.szakacs.aurion.wear.adb

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * ADB-Verbindung zur Uhr (TCP 5555 oder Wireless Debugging mit Kopplungscode).
 * Schlüssel und Zertifikat werden einmal erzeugt und gespeichert – die Uhr merkt sich das Handy.
 */
class AdbManager private constructor(ctx: Context) : AbsAdbConnectionManager() {

    private val key: PrivateKey
    private val cert: Certificate

    init {
        setApi(Build.VERSION.SDK_INT)
        setTimeout(30, TimeUnit.SECONDS) // Zeit, um an der Uhr „Zulassen“ zu drücken
        val keyFile = File(ctx.filesDir, "wear_adb.key")
        val certFile = File(ctx.filesDir, "wear_adb.crt")
        if (keyFile.exists() && certFile.exists()) {
            key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certFile.readBytes()))
        } else {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048, SecureRandom())
            val kp = kpg.generateKeyPair()
            val name = X500Name("CN=Aurion")
            val now = Date()
            val until = Date(now.time + 20L * 365 * 24 * 3600 * 1000)
            val builder = JcaX509v3CertificateBuilder(name, BigInteger(64, SecureRandom()), now, until, name, kp.public)
            val signer = JcaContentSignerBuilder("SHA256withRSA").build(kp.private)
            cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))
            key = kp.private
            keyFile.writeBytes(key.encoded)
            certFile.writeBytes(cert.encoded)
        }
    }

    override fun getPrivateKey(): PrivateKey = key
    override fun getCertificate(): Certificate = cert
    override fun getDeviceName(): String = "Aurion"

    /** Führt einen Shell-Befehl aus und liefert die Ausgabe. */
    fun shell(cmd: String): String = readAll("shell:$cmd")

    private fun readAll(destination: String): String {
        val stream = openStream(destination)
        val out = StringBuilder()
        stream.use { s ->
            val input = s.openInputStream()
            val buf = ByteArray(16 * 1024)
            try {
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.append(String(buf, 0, n, Charsets.UTF_8))
                }
            } catch (e: IOException) {
                // Stream wurde von der Uhr geschlossen – Ausgabe ist vollständig
                if (out.isEmpty() && e.message != "Stream closed.") throw e
            }
        }
        return out.toString()
    }

    /** Installiert eine APK per Streaming („cmd package install -S“). */
    fun install(apk: ByteArray, onProgress: (Float) -> Unit): String {
        val stream = openStream("exec:cmd package install -r -S ${apk.size}")
        val result = StringBuilder()
        stream.use { s ->
            val os = s.openOutputStream()
            var off = 0
            val chunk = 64 * 1024
            while (off < apk.size) {
                val n = minOf(chunk, apk.size - off)
                os.write(apk, off, n)
                off += n
                onProgress(off.toFloat() / apk.size)
            }
            os.flush()
            val input = s.openInputStream()
            val buf = ByteArray(4096)
            try {
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    result.append(String(buf, 0, n))
                    if (result.contains("Success") || result.contains("Failure")) break
                }
            } catch (_: IOException) {
            }
        }
        return result.toString().trim()
    }

    /** Schickt Daten an einen Befehl, der genau [data].size Bytes von stdin liest (z. B. „head -c N > datei“). */
    fun execWithInput(cmd: String, data: ByteArray, onProgress: (Float) -> Unit): String {
        val stream = openStream("exec:$cmd")
        val result = StringBuilder()
        stream.use { s ->
            val os = s.openOutputStream()
            var off = 0
            while (off < data.size) {
                val n = minOf(64 * 1024, data.size - off)
                os.write(data, off, n)
                off += n
                onProgress(off.toFloat() / data.size)
            }
            os.flush()
            val input = s.openInputStream()
            val buf = ByteArray(4096)
            try {
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    result.append(String(buf, 0, n))
                }
            } catch (_: IOException) {
            }
        }
        return result.toString().trim()
    }

    companion object {
        @Volatile
        private var instance: AdbManager? = null

        fun get(ctx: Context): AdbManager =
            instance ?: synchronized(this) { instance ?: AdbManager(ctx.applicationContext).also { instance = it } }
    }
}
