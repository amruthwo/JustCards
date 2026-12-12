// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.spike

import java.net.Inet4Address
import java.net.NetworkInterface

/** A local IPv4 address and the interface it belongs to (wlan0 = joined Wi-Fi, ap0/swlan0/p2p = hotspots). */
data class LocalAddress(val ip: String, val iface: String, val prefix: Int) {
    val label: String get() = when {
        iface.startsWith("p2p") -> "Wi-Fi Direct hotspot"
        iface.startsWith("ap") || iface.startsWith("swlan") || iface.startsWith("softap") -> "hotspot"
        iface.startsWith("wlan") -> "Wi-Fi"
        iface.startsWith("rndis") || iface.startsWith("usb") -> "USB tether"
        iface.startsWith("rmnet") || iface.startsWith("ccmni") -> "mobile data (not reachable)"
        else -> iface
    }
}

object Net {
    fun addresses(): List<LocalAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni ->
                ni.interfaceAddresses.mapNotNull { ia ->
                    (ia.address as? Inet4Address)?.let { LocalAddress(it.hostAddress!!, ni.name, ia.networkPrefixLength.toInt()) }
                }
            }
            .filterNot { it.label.startsWith("mobile") }
            .sortedBy { if (it.iface.startsWith("wlan")) 0 else 1 }
    }.getOrDefault(emptyList())

    /** The local address on the same subnet as [peer], if any. */
    fun addressFacing(peer: java.net.InetAddress): LocalAddress? {
        val p = (peer as? Inet4Address)?.address ?: return null
        return addresses().firstOrNull { a ->
            val mine = java.net.InetAddress.getByName(a.ip).address
            val mask = if (a.prefix == 0) 0 else (-1 shl (32 - a.prefix))
            fun be(b: ByteArray) = ((b[0].toInt() and 255) shl 24) or ((b[1].toInt() and 255) shl 16) or ((b[2].toInt() and 255) shl 8) or (b[3].toInt() and 255)
            (be(mine) and mask) == (be(p) and mask)
        }
    }
}
