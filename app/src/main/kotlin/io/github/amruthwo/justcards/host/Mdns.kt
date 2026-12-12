// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.host

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/**
 * A minimal mDNS responder for the host's name, so guests (and home screen icons) can use http://justcards.local:8080
 * on any network. Android's own mDNS stack doesn't let apps publish a host name, so this binds 5353 itself (shared).
 * Measured in Phase 0: iPhone, Linux and Chrome resolve it.
 *
 * Only one phone per network can own a name: before answering, it asks for "justcards.local" and listens briefly;
 * if another host answers, it tries "justcards-2.local", and so on.
 */
object Mdns {
    private const val TAG = "Mdns"
    private val group: InetAddress = InetAddress.getByName("224.0.0.251")
    @Volatile private var running = false
    private var socket: MulticastSocket? = null
    private val joined = mutableSetOf<String>()
    private val _name = MutableStateFlow<String?>(null)
    /** The name this host answers to, such as "justcards.local", once claimed; null when not running. */
    val name: StateFlow<String?> = _name.asStateFlow()

    fun start() {
        if (running) return
        running = true
        thread(name = "mdns", isDaemon = true) {
            try {
                val s = MulticastSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(5353))
                    timeToLive = 255
                    soTimeout = 400
                }
                socket = s
                joinNew(s)
                val hostname = claim(s)
                _name.value = hostname
                Log.i(TAG, "answering $hostname")
                val buf = ByteArray(9000)
                var lastScan = System.currentTimeMillis()
                while (running) {
                    if (System.currentTimeMillis() - lastScan > 5000) { joinNew(s); lastScan = System.currentTimeMillis() }
                    val p = DatagramPacket(buf, buf.size)
                    try { s.receive(p) } catch (_: SocketTimeoutException) { continue }
                    runCatching { handle(s, p, hostname) }
                }
            } catch (e: Exception) {
                if (running) Log.w(TAG, "failed: ${e.message}")
            } finally {
                runCatching { socket?.close() }
                joined.clear()
                _name.value = null
                running = false
            }
        }
    }

    fun stop() { running = false; runCatching { socket?.close() } }

    /** Finds a free name: asks for each candidate and takes the first nobody else answers for. */
    private fun claim(s: MulticastSocket): String {
        val mine = Net.addresses().map { it.ip }.toSet()
        for (n in 1..9) {
            val candidate = if (n == 1) "justcards.local" else "justcards-$n.local"
            val q = query(candidate)
            for (iface in joined) runCatching {
                s.networkInterface = NetworkInterface.getByName(iface)
                s.send(DatagramPacket(q, q.size, group, 5353))
            }
            val until = System.currentTimeMillis() + 900
            var taken = false
            val buf = ByteArray(9000)
            while (System.currentTimeMillis() < until && !taken) {
                val p = DatagramPacket(buf, buf.size)
                try { s.receive(p) } catch (_: SocketTimeoutException) { continue }
                if (p.address.hostAddress in mine) continue
                if (answersFor(p, candidate)) taken = true
            }
            if (!taken) return candidate
        }
        return "justcards-${(10..99).random()}.local"
    }

    private fun joinNew(s: MulticastSocket) {
        for (ni in NetworkInterface.getNetworkInterfaces().toList()) {
            if (!ni.isUp || ni.isLoopback || !ni.supportsMulticast() || ni.name in joined) continue
            if (ni.inetAddresses.toList().none { it is Inet4Address }) continue
            if (ni.name.startsWith("rmnet") || ni.name.startsWith("ccmni") || ni.name.startsWith("dummy")) continue
            runCatching { s.joinGroup(InetSocketAddress(group, 5353), ni); joined += ni.name }
        }
    }

    private fun handle(s: MulticastSocket, p: DatagramPacket, hostname: String) {
        val d = p.data
        val len = p.length
        if (len < 12) return
        if (u16(d, 2) and 0x8000 != 0) return // a response, not a query
        var off = 12
        var wanted = false
        var unicast = false
        repeat(u16(d, 4)) {
            val (name, next) = readName(d, off, len)
            if (next + 4 > len) return
            val type = u16(d, next)
            val cls = u16(d, next + 2)
            off = next + 4
            if (name.equals(hostname, ignoreCase = true) && type in setOf(1, 28, 255)) {
                wanted = true
                if (cls and 0x8000 != 0) unicast = true
            }
        }
        if (!wanted) return
        val local = Net.addressFacing(p.address) ?: return
        val reply = answer(hostname, InetAddress.getByName(local.ip).address)
        // Multicast on the asker's interface, and unicast straight back (accepted by most resolvers).
        runCatching {
            s.networkInterface = NetworkInterface.getByName(local.iface)
            s.send(DatagramPacket(reply, reply.size, group, 5353))
        }
        if (unicast || p.port != 5353) runCatching { s.send(DatagramPacket(reply, reply.size, p.address, p.port)) }
    }

    /** Whether [p] is a response with an answer record for [name]. */
    private fun answersFor(p: DatagramPacket, name: String): Boolean {
        val d = p.data
        val len = p.length
        if (len < 12 || u16(d, 2) and 0x8000 == 0) return false
        var off = 12
        repeat(u16(d, 4)) { val (_, next) = readName(d, off, len); off = next + 4 }
        repeat(u16(d, 6)) {
            val (n, next) = readName(d, off, len)
            if (next + 10 > len) return false
            if (n.equals(name, ignoreCase = true)) return true
            off = next + 10 + u16(d, next + 8)
        }
        return false
    }

    private fun writeName(o: ByteArrayOutputStream, name: String) {
        for (l in name.split('.')) { o.write(l.length); o.write(l.toByteArray()) }
        o.write(0)
    }

    private fun query(name: String): ByteArray {
        val o = ByteArrayOutputStream()
        fun w16(v: Int) { o.write(v shr 8 and 255); o.write(v and 255) }
        w16(0); w16(0); w16(1); w16(0); w16(0); w16(0)
        writeName(o, name); w16(1); w16(1)
        return o.toByteArray()
    }

    /** One A record (cache-flush, TTL 120) plus an NSEC saying there is no AAAA, so resolvers don't wait for one. */
    private fun answer(hostname: String, ip: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        fun w16(v: Int) { o.write(v shr 8 and 255); o.write(v and 255) }
        fun w32(v: Int) { w16(v ushr 16); w16(v and 0xffff) }
        w16(0); w16(0x8400); w16(0); w16(1); w16(0); w16(1)
        writeName(o, hostname); w16(1); w16(0x8001); w32(120); w16(4); o.write(ip)
        val nameLen = hostname.split('.').sumOf { it.length + 1 } + 1
        writeName(o, hostname); w16(47); w16(0x8001); w32(120); w16(nameLen + 3); writeName(o, hostname); o.write(0); o.write(1); o.write(0x40)
        return o.toByteArray()
    }

    private fun u16(d: ByteArray, i: Int) = ((d[i].toInt() and 255) shl 8) or (d[i + 1].toInt() and 255)

    /** Reads a (possibly compressed) DNS name; returns it and the offset just past it. */
    private fun readName(d: ByteArray, start: Int, len: Int): Pair<String, Int> {
        val labels = mutableListOf<String>()
        var i = start
        var end = -1
        var hops = 0
        while (i < len) {
            val l = d[i].toInt() and 255
            when {
                l == 0 -> { if (end < 0) end = i + 1; break }
                l and 0xC0 == 0xC0 -> {
                    if (i + 1 >= len || ++hops > 10) break
                    if (end < 0) end = i + 2
                    i = ((l and 0x3F) shl 8) or (d[i + 1].toInt() and 255)
                }
                else -> {
                    if (i + 1 + l > len) break
                    labels += String(d, i + 1, l)
                    i += l + 1
                }
            }
        }
        return labels.joinToString(".") to (if (end < 0) len else end)
    }
}
