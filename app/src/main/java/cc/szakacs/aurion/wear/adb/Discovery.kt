package cc.szakacs.aurion.wear.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import java.util.ArrayDeque

/** Ein im WLAN gefundener Uhren mit Wireless Debugging. */
data class FoundWatch(
    val serial: String,
    val host: String,
    val connectPort: Int? = null,
    val pairingPort: Int? = null,
)

/**
 * Sucht Uhren, deren „Kabelloses Debugging“ eingeschaltet ist (mDNS: _adb-tls-connect / _adb-tls-pairing).
 * Den Kopplungs-Port gibt es nur, solange am Uhren „Gerät mit Kopplungscode koppeln“ offen ist.
 */
class Discovery(ctx: Context, private val onChange: (List<FoundWatch>) -> Unit) {

    private val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var lock: WifiManager.MulticastLock? = null
    private val found = LinkedHashMap<String, FoundWatch>()
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()

    private fun serialOf(name: String) = name.removePrefix("adb-").substringBeforeLast('-').ifBlank { name }

    fun start() {
        lock = wifi.createMulticastLock("aurion-wear").apply { setReferenceCounted(false); acquire() }
        listOf("_adb-tls-connect._tcp", "_adb-tls-pairing._tcp").forEach { type ->
            val l = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onServiceFound(info: NsdServiceInfo) {
                    synchronized(queue) { queue.add(info) }
                    next()
                }
                override fun onServiceLost(info: NsdServiceInfo) {}
            }
            listeners += l
            runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l) }
        }
    }

    fun stop() {
        listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
        listeners.clear()
        runCatching { lock?.release() }
    }

    /** Auflösen nacheinander (ältere Android-Versionen können nur eine Auflösung gleichzeitig). */
    @Suppress("DEPRECATION")
    private fun next() {
        val info = synchronized(queue) {
            if (resolving) return
            val i = queue.poll() ?: return
            resolving = true
            i
        }
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = done()
            override fun onServiceResolved(si: NsdServiceInfo) {
                val host = si.host?.hostAddress
                if (host != null && !host.contains(':')) {
                    val serial = serialOf(si.serviceName)
                    val old = found[serial] ?: FoundWatch(serial, host)
                    val pairing = si.serviceType.contains("pairing")
                    found[serial] = if (pairing) old.copy(host = host, pairingPort = si.port)
                    else old.copy(host = host, connectPort = si.port)
                    onChange(found.values.toList())
                }
                done()
            }
        })
    }

    private fun done() {
        synchronized(queue) { resolving = false }
        next()
    }
}
