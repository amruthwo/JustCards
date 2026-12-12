// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.spike

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import kotlin.concurrent.thread

/**
 * A minimal mDNS responder that answers "justcards.local" with this phone's address on the asking network.
 * If iPhones resolve it, a home screen icon could point at http://justcards.local:8080 and survive address changes.
 * Android's own mDNS stack doesn't let apps publish a host name, so this binds 5353 itself (shared, SO_REUSEADDR).
 */
class MdnsResponder(private val hostname: String = SpikeState.mdnsName) {
    private val group = InetAddress.getByName("224.0.0.251")
    @Volatile private var running = false
    private var socket: MulticastSocket? = null
    private val joined = mutableSetOf<String>()

    fun start() {
        if (running) return
        running = true
        thread(name = "mdns", isDaemon = true) {
            try {
                val s = MulticastSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(5353))
                    timeToLive = 255
                    soTimeout = 3000
                }
                socket = s
                SpikeState.log("mDNS: answering $hostname")
                val buf = ByteArray(9000)
                var lastScan = 0L
                while (running) {
                    if (System.currentTimeMillis() - lastScan > 5000) { joinNew(s); lastScan = System.currentTimeMillis() }
                    val p = DatagramPacket(buf, buf.size)
                    try { s.receive(p) } catch (_: java.net.SocketTimeoutException) { continue }
                    runCatching { handle(s, p) }
                }
            } catch (e: Exception) {
                if (running) SpikeState.log("mDNS failed: ${e.message}")
            } finally {
                runCatching { socket?.close() }
                joined.clear()
            }
        }
    }

    fun stop() { running = false; runCatching { socket?.close() } }

    private fun joinNew(s: MulticastSocket) {
        for (ni in NetworkInterface.getNetworkInterfaces().toList()) {
            if (!ni.isUp || ni.isLoopback || !ni.supportsMulticast() || ni.name in joined) continue
            if (ni.inetAddresses.toList().none { it is Inet4Address }) continue
            if (ni.name.startsWith("rmnet") || ni.name.startsWith("ccmni") || ni.name.startsWith("dummy")) continue
            runCatching { s.joinGroup(InetSocketAddress(group, 5353), ni); joined += ni.name; SpikeState.log("mDNS: joined on ${ni.name}") }
        }
    }

    private fun handle(s: MulticastSocket, p: DatagramPacket) {
        val d = p.data
        val len = p.length
        if (len < 12) return
        val flags = u16(d, 2)
        if (flags and 0x8000 != 0) return // a response, not a query
        val qd = u16(d, 4)
        var off = 12
        var wanted = false
        var unicast = false
        repeat(qd) {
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
        SpikeState.mdnsQueries.value++
        val local = Net.addressFacing(p.address) ?: return
        val reply = answer(InetAddress.getByName(local.ip).address)
        // Multicast on the asker's interface, and unicast straight back (accepted by most resolvers).
        runCatching {
            s.networkInterface = NetworkInterface.getByName(local.iface)
            s.send(DatagramPacket(reply, reply.size, group, 5353))
        }
        if (unicast || p.port != 5353) runCatching { s.send(DatagramPacket(reply, reply.size, p.address, p.port)) }
        SpikeState.mdnsAnswers.value++
    }

    /** One A record (cache-flush, TTL 120) plus an NSEC saying there is no AAAA, so resolvers don't wait for one. */
    private fun answer(ip: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        fun w16(v: Int) { o.write(v shr 8 and 255); o.write(v and 255) }
        fun w32(v: Int) { w16(v ushr 16); w16(v and 0xffff) }
        fun name() { for (l in hostname.split('.')) { o.write(l.length); o.write(l.toByteArray()) }; o.write(0) }
        w16(0); w16(0x8400); w16(0); w16(1); w16(0); w16(1)
        name(); w16(1); w16(0x8001); w32(120); w16(4); o.write(ip)
        val nameLen = hostname.split('.').sumOf { it.length + 1 } + 1
        name(); w16(47); w16(0x8001); w32(120); w16(nameLen + 3); name(); o.write(0); o.write(1); o.write(0x40)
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
