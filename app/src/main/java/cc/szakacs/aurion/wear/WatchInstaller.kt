package cc.szakacs.aurion.wear

import android.content.Context
import cc.szakacs.aurion.wear.adb.AdbManager
import io.github.muntashirakon.adb.AdbPairingRequiredException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.Security

/** Neueste Uhren-App im GitHub-Release */
data class WearRelease(val version: String, val url: String, val size: Long)

/**
 * Installiert/aktualisiert die Aurion-Uhren-App vom Handy aus –
 * per ADB über WLAN („Debugging über WLAN“ auf der Uhr), wie `adb install` am Computer.
 */
object WatchInstaller {
    private const val RELEASES = "https://api.github.com/repos/b05at/AURION/releases/latest"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aurion_wear_install", Context.MODE_PRIVATE)

    /** Von der Uhr gemeldete Version (bei jeder Synchronisierung) */
    fun watchVersion(ctx: Context): String? = prefs(ctx).getString("watchVersion", null)
    fun setWatchVersion(ctx: Context, v: String) { if (v.isNotBlank()) prefs(ctx).edit().putString("watchVersion", v).apply() }

    var lastHost: String? = null
        private set

    fun savedHost(ctx: Context): String? = prefs(ctx).getString("host", null).also { lastHost = it }
    private fun saveHost(ctx: Context, h: String) { prefs(ctx).edit().putString("host", h).apply(); lastHost = h }

    private var providerReady = false
    private fun ensureTls() {
        if (providerReady) return
        // TLS 1.3 für die Kopplung (Wireless Debugging)
        runCatching { Security.insertProviderAt(org.conscrypt.Conscrypt.newProvider(), 1) }
        providerReady = true
    }

    suspend fun latest(): WearRelease? = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(RELEASES).openConnection() as HttpURLConnection
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.connectTimeout = 10000; c.readTimeout = 15000
            val js = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val assets = js.getJSONArray("assets")
            (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name").startsWith("AurionWear-") && it.getString("name").endsWith(".apk") }
                ?.let { a ->
                    WearRelease(
                        a.getString("name").removePrefix("AurionWear-").removeSuffix(".apk"),
                        a.getString("browser_download_url"), a.optLong("size")
                    )
                }
        }.getOrNull()
    }

    /** Ist die Release-Version neuer als die auf der Uhr? */
    fun isNewer(release: String, installed: String?): Boolean {
        if (installed.isNullOrBlank()) return true
        val a = release.split('.').mapNotNull { it.toIntOrNull() }
        val b = installed.split('.').mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Einmalig koppeln (Code und Port von der Uhr: „Gerät mit Kopplungscode koppeln“) */
    suspend fun pair(ctx: Context, host: String, port: Int, code: String): Boolean = runInterruptible(Dispatchers.IO) {
        ensureTls()
        val ok = AdbManager.get(ctx).pair(host.trim(), port, code.trim())
        if (ok) saveHost(ctx, host.trim())
        ok
    }

    class NeedsPairing : Exception("Die Uhr muss zuerst gekoppelt werden")

    /**
     * Verbinden, herunterladen, installieren.
     * @param onStep Fortschrittstext, [progress] 0..1 für den Download/Übertragung
     */
    suspend fun install(
        ctx: Context,
        host: String,
        connectPort: Int,
        release: WearRelease,
        onStep: (String, Float?) -> Unit,
    ): String {
        ensureTls()
        val adb = AdbManager.get(ctx)
        onStep("Verbinde mit der Uhr …", null)
        runInterruptible(Dispatchers.IO) {
            runCatching { adb.disconnect() }
            val ok = try {
                adb.connect(host.trim(), connectPort)
            } catch (e: AdbPairingRequiredException) {
                throw NeedsPairing()
            }
            if (!ok && !adb.isConnected) throw IllegalStateException("Keine Verbindung zur Uhr. Ist „Debugging über WLAN“ an und die Uhr im selben WLAN?")
        }
        saveHost(ctx, host.trim())
        onStep("Lade Uhren-App ${release.version} …", 0f)
        val apk = withContext(Dispatchers.IO) {
            val c = URL(release.url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = true
            c.connectTimeout = 15000; c.readTimeout = 30000
            val total = c.contentLengthLong.takeIf { it > 0 } ?: release.size
            val out = java.io.ByteArrayOutputStream()
            c.inputStream.use { ins ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (total > 0) onStep("Lade Uhren-App ${release.version} …", out.size().toFloat() / total)
                }
            }
            out.toByteArray()
        }
        onStep("Installiere auf der Uhr …", 0f)
        val result = runInterruptible(Dispatchers.IO) {
            adb.install(apk) { p -> onStep("Installiere auf der Uhr …", p) }
        }
        runCatching { withContext(Dispatchers.IO) { adb.disconnect() } }
        if (!result.contains("Success")) throw IllegalStateException("Installation fehlgeschlagen: ${result.ifBlank { "keine Antwort" }}")
        setWatchVersion(ctx, release.version)
        return release.version
    }
}
