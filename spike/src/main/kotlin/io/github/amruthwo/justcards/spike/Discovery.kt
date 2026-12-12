// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.spike

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import kotlin.concurrent.thread

/** A game found on the network, and how long after discovery started it was first seen. */
data class Found(val via: String, val name: String, val address: String, val port: Int, val afterMs: Long, val self: Boolean)

/** Two discovery methods side by side, to compare on real phones: Android NSD (mDNS/DNS-SD) and UDP broadcast. */
class Discovery(context: Context) {
    private val app = context.applicationContext
    private val nsd = app.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var regListener: NsdManager.RegistrationListener? = null
    private var discListener: NsdManager.DiscoveryListener? = null
    @Volatile private var beaconing = false
    @Volatile private var listening = false
    private var listenSocket: DatagramSocket? = null
    private var startedAt = 0L

    val found = MutableStateFlow<Map<String, Found>>(emptyMap())
    val status = MutableStateFlow("Stopped")

    private fun selfIps() = Net.addresses().map { it.ip }.toSet()

    private fun add(f: Found) = found.update { m ->
        val key = "${f.via}:${f.address}:${f.port}"
        if (key in m) m else m + (key to f).also { SpikeState.log("Found via ${f.via}: ${f.name} at ${f.address}:${f.port} after ${f.afterMs} ms") }
    }

    // ---------------------------------------------------------------- advertising (host side)

    fun advertise(port: Int) {
        if (regListener != null) return
        val info = NsdServiceInfo().apply {
            serviceName = "Just Cards spike on ${Build.MODEL}"
            serviceType = TYPE
            setPort(port)
            setAttribute("code", SpikeState.code.value)
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) = SpikeState.log("NSD: registered as ${i.serviceName}")
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) = SpikeState.log("NSD: register failed ($e)")
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        regListener = l
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { SpikeState.log("NSD: ${it.message}") }
        beaconing = true
        thread(name = "beacon", isDaemon = true) {
            DatagramSocket().use { s ->
                s.broadcast = true
                while (beaconing) {
                    val msg = JSONObject().put("app", "justcards-spike").put("name", Build.MODEL).put("port", port)
                        .put("code", SpikeState.code.value).toString().toByteArray()
                    for (target in broadcastTargets()) runCatching { s.send(DatagramPacket(msg, msg.size, target, BEACON_PORT)) }
                    Thread.sleep(2000)
                }
            }
        }
    }

    fun stopAdvertising() {
        regListener?.let { runCatching { nsd.unregisterService(it) } }
        regListener = null
        beaconing = false
    }

    private fun broadcastTargets(): List<InetAddress> = buildList {
        add(InetAddress.getByName("255.255.255.255"))
        runCatching {
            for (ni in NetworkInterface.getNetworkInterfaces()) if (ni.isUp && !ni.isLoopback)
                for (ia in ni.interfaceAddresses) ia.broadcast?.let { add(it) }
        }
    }.distinct()

    // ---------------------------------------------------------------- discovering (guest side)

    fun discover() {
        if (discListener != null) return
        startedAt = System.currentTimeMillis()
        found.value = emptyMap()
        status.value = "Searching…"
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) = SpikeState.log("NSD: discovery started")
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { status.value = "NSD failed ($e)"; SpikeState.log("NSD: discovery failed ($e)") }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) = SpikeState.log("NSD: lost ${i.serviceName}")
            override fun onServiceFound(i: NsdServiceInfo) = resolve(i)
        }
        discListener = l
        runCatching { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { status.value = "NSD: ${it.message}" }

        listening = true
        thread(name = "beacon-listen", isDaemon = true) {
            try {
                val s = DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(InetSocketAddress(BEACON_PORT)); soTimeout = 2000 }
                listenSocket = s
                val buf = ByteArray(2048)
                while (listening) {
                    val p = DatagramPacket(buf, buf.size)
                    try { s.receive(p) } catch (_: java.net.SocketTimeoutException) { continue }
                    val j = runCatching { JSONObject(String(p.data, 0, p.length)) }.getOrNull() ?: continue
                    if (j.optString("app") != "justcards-spike") continue
                    val ip = p.address.hostAddress ?: continue
                    add(Found("UDP", j.optString("name"), ip, j.optInt("port"), System.currentTimeMillis() - startedAt, ip in selfIps()))
                }
                s.close()
            } catch (e: Exception) {
                if (listening) SpikeState.log("UDP listen failed: ${e.message}")
            }
        }
    }

    fun stopDiscovery() {
        discListener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discListener = null
        listening = false
        runCatching { listenSocket?.close() }
        status.value = "Stopped"
    }

    private fun resolve(i: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= 34) {
            runCatching {
                nsd.registerServiceInfoCallback(i, app.mainExecutor, object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(e: Int) = SpikeState.log("NSD: resolve failed ($e)")
                    override fun onServiceUpdated(r: NsdServiceInfo) {
                        val self = selfIps()
                        for (a in r.hostAddresses) if (a is java.net.Inet4Address)
                            add(Found("NSD", r.serviceName, a.hostAddress!!, r.port, System.currentTimeMillis() - startedAt, a.hostAddress in self))
                    }
                    override fun onServiceLost() {}
                    override fun onServiceInfoCallbackUnregistered() {}
                })
            }.onFailure { SpikeState.log("NSD: ${it.message}") }
        } else {
            @Suppress("DEPRECATION")
            nsd.resolveService(i, object : NsdManager.ResolveListener {
                override fun onResolveFailed(s: NsdServiceInfo, e: Int) = SpikeState.log("NSD: resolve failed ($e)")
                override fun onServiceResolved(r: NsdServiceInfo) {
                    @Suppress("DEPRECATION") val ip = r.host?.hostAddress ?: return
                    add(Found("NSD", r.serviceName, ip, r.port, System.currentTimeMillis() - startedAt, ip in selfIps()))
                }
            })
        }
    }

    companion object {
        const val TYPE = "_justcards._tcp"
        const val BEACON_PORT = 47650
    }
}
