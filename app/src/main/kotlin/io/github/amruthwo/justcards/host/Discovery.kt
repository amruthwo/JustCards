// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.host

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import android.util.Log
import io.github.amruthwo.justcards.core.HOST_PORT
import io.github.amruthwo.justcards.core.PROTOCOL_VERSION
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/** What a host tells the network about its game, for the join list. */
data class GameInfo(val host: String, val game: String, val players: List<String>, val code: String)

/** A game found on the network. [key] identifies it across both discovery methods. */
data class FoundGame(
    val address: String,
    val port: Int,
    val info: GameInfo,
    val protocol: Int,
    val seenAt: Long,
) {
    val key get() = "$address:$port"
}

/**
 * Finding games without typing anything (Phase 0: NSD answers in tens of ms, UDP broadcast in under a second, and
 * both work on the host's Wi-Fi Direct hotspot). The host advertises with both; guests listen to both and merge.
 * Games vanish and reappear when networks change: the list keeps an entry until neither method has seen it for a while.
 */
object Discovery {
    private const val TAG = "Discovery"
    const val TYPE = "_justcards._tcp"
    const val BEACON_PORT = 47650
    private const val STALE_MS = 9_000L

    private lateinit var nsd: NsdManager
    private lateinit var app: Context

    fun init(c: Context) {
        app = c.applicationContext
        nsd = app.getSystemService(Context.NSD_SERVICE) as NsdManager
    }

    // ---------------------------------------------------------------- advertising (host)

    private var regListener: NsdManager.RegistrationListener? = null
    @Volatile private var beaconing = false
    @Volatile private var info: GameInfo? = null
    private var registeredInfo: GameInfo? = null

    /** Starts advertising, or updates what is advertised. Cheap to call on every change. */
    @Synchronized
    fun advertise(i: GameInfo) {
        info = i
        if (!beaconing) {
            beaconing = true
            thread(name = "beacon", isDaemon = true) { beacon() }
        }
        // NSD can't change a registered service's text record: register again when it changes.
        if (registeredInfo != i) {
            regListener?.let { runCatching { nsd.unregisterService(it) } }
            register(i)
        }
    }

    @Synchronized
    fun stopAdvertising() {
        regListener?.let { runCatching { nsd.unregisterService(it) } }
        regListener = null
        registeredInfo = null
        beaconing = false
        info = null
    }

    private fun register(i: GameInfo) {
        val service = NsdServiceInfo().apply {
            serviceName = "Just Cards: ${i.host}".take(60)
            serviceType = TYPE
            port = HOST_PORT
            setAttribute("host", i.host.take(40))
            setAttribute("game", i.game.take(40))
            setAttribute("n", i.players.size.toString())
            setAttribute("names", i.players.joinToString(",").take(160))
            setAttribute("code", i.code)
            setAttribute("proto", PROTOCOL_VERSION.toString())
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(s: NsdServiceInfo) { Log.d(TAG, "registered ${s.serviceName}") }
            override fun onRegistrationFailed(s: NsdServiceInfo, e: Int) { Log.w(TAG, "register failed ($e)") }
            override fun onServiceUnregistered(s: NsdServiceInfo) {}
            override fun onUnregistrationFailed(s: NsdServiceInfo, e: Int) {}
        }
        regListener = l
        registeredInfo = i
        runCatching { nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { Log.w(TAG, "NSD: ${it.message}") }
    }

    private fun beacon() {
        runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                while (beaconing) {
                    val i = info ?: break
                    val msg = JSONObject()
                        .put("app", "justcards").put("proto", PROTOCOL_VERSION).put("port", HOST_PORT)
                        .put("host", i.host).put("game", i.game).put("names", org.json.JSONArray(i.players)).put("code", i.code)
                        .toString().toByteArray()
                    for (target in broadcastTargets()) runCatching { s.send(DatagramPacket(msg, msg.size, target, BEACON_PORT)) }
                    Thread.sleep(2000)
                }
            }
        }.onFailure { Log.w(TAG, "beacon: ${it.message}") }
    }

    private fun broadcastTargets(): List<InetAddress> = buildList {
        add(InetAddress.getByName("255.255.255.255"))
        runCatching {
            for (ni in NetworkInterface.getNetworkInterfaces()) if (ni.isUp && !ni.isLoopback)
                for (ia in ni.interfaceAddresses) ia.broadcast?.let { add(it) }
        }
    }.distinct()

    // ---------------------------------------------------------------- browsing (guest)

    private var discListener: NsdManager.DiscoveryListener? = null
    @Volatile private var listening = false
    private var listenSocket: DatagramSocket? = null
    private val _found = MutableStateFlow<Map<String, FoundGame>>(emptyMap())
    private val nsdKeys = mutableMapOf<String, String>() // NSD service name -> key

    /** Games on the network, this phone's own left out. Old entries are dropped by [prune]. */
    val found: StateFlow<Map<String, FoundGame>> = _found.asStateFlow()

    private fun selfIps() = Net.addresses().map { it.ip }.toSet()

    private fun add(f: FoundGame) {
        if (f.address in selfIps()) return
        _found.update { it + (f.key to f) }
    }

    /** Drops games neither method has seen recently. Call now and then while the list is on screen. */
    fun prune() {
        val now = SystemClock.elapsedRealtime()
        _found.update { m -> m.filterValues { now - it.seenAt < STALE_MS || it.key in nsdKeys.values } }
    }

    @Synchronized
    fun browse() {
        if (discListener != null) return
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { Log.w(TAG, "discovery failed ($e)") }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) {
                synchronized(nsdKeys) { nsdKeys.remove(i.serviceName) }
            }
            override fun onServiceFound(i: NsdServiceInfo) = resolve(i)
        }
        discListener = l
        runCatching { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { Log.w(TAG, "NSD: ${it.message}") }

        listening = true
        thread(name = "beacon-listen", isDaemon = true) {
            try {
                val s = DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(InetSocketAddress(BEACON_PORT)); soTimeout = 2000 }
                listenSocket = s
                val buf = ByteArray(4096)
                while (listening) {
                    val p = DatagramPacket(buf, buf.size)
                    try { s.receive(p) } catch (_: SocketTimeoutException) { continue }
                    val j = runCatching { JSONObject(String(p.data, 0, p.length)) }.getOrNull() ?: continue
                    if (j.optString("app") != "justcards") continue
                    val ip = p.address.hostAddress ?: continue
                    val names = j.optJSONArray("names")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                    add(FoundGame(ip, j.optInt("port", HOST_PORT), GameInfo(j.optString("host"), j.optString("game"), names, j.optString("code")),
                        j.optInt("proto"), SystemClock.elapsedRealtime()))
                }
                s.close()
            } catch (e: Exception) {
                if (listening) Log.w(TAG, "UDP listen failed: ${e.message}")
            }
        }
    }

    @Synchronized
    fun stopBrowsing() {
        discListener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discListener = null
        listening = false
        runCatching { listenSocket?.close() }
    }

    private fun fromNsd(r: NsdServiceInfo, ip: String) {
        fun attr(k: String) = r.attributes[k]?.let { String(it) }.orEmpty()
        val names = attr("names").split(',').filter { it.isNotBlank() }
        val f = FoundGame(ip, r.port, GameInfo(attr("host"), attr("game"), names, attr("code")), attr("proto").toIntOrNull() ?: 0, SystemClock.elapsedRealtime())
        synchronized(nsdKeys) { nsdKeys[r.serviceName] = f.key }
        add(f)
    }

    private fun resolve(i: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= 34) {
            runCatching {
                nsd.registerServiceInfoCallback(i, app.mainExecutor, object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(e: Int) { Log.d(TAG, "resolve failed ($e)") }
                    override fun onServiceUpdated(r: NsdServiceInfo) {
                        r.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress?.let { fromNsd(r, it) }
                    }
                    override fun onServiceLost() {}
                    override fun onServiceInfoCallbackUnregistered() {}
                })
            }.onFailure { Log.d(TAG, "NSD: ${it.message}") }
        } else {
            @Suppress("DEPRECATION")
            nsd.resolveService(i, object : NsdManager.ResolveListener {
                override fun onResolveFailed(s: NsdServiceInfo, e: Int) { Log.d(TAG, "resolve failed ($e)") }
                override fun onServiceResolved(r: NsdServiceInfo) {
                    @Suppress("DEPRECATION") val ip = (r.host as? Inet4Address)?.hostAddress ?: return
                    fromNsd(r, ip)
                }
            })
        }
    }
}
