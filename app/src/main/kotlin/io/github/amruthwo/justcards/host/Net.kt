// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.host

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** A local IPv4 address, the interface it belongs to (wlan = joined Wi-Fi, ap/swlan/p2p = hotspots) and its prefix length. */
data class LocalAddress(val ip: String, val iface: String, val prefix: Int = 24) {
    val label: String get() = when {
        iface.startsWith("p2p") -> "Wi-Fi Direct hotspot"
        iface.startsWith("ap") || iface.startsWith("swlan") || iface.startsWith("softap") -> "Hotspot"
        iface.startsWith("wlan") -> "Wi-Fi"
        iface.startsWith("rndis") || iface.startsWith("usb") -> "USB tether"
        else -> iface
    }
}

object Net {
    /** Addresses guests could reach, Wi-Fi first. Mobile data interfaces are left out: nobody can join through them. */
    fun addresses(): List<LocalAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.name.startsWith("rmnet") && !it.name.startsWith("ccmni") && !it.name.startsWith("dummy") }
            .flatMap { ni ->
                ni.interfaceAddresses.filter { it.address is Inet4Address }
                    .map { LocalAddress(it.address.hostAddress!!, ni.name, it.networkPrefixLength.toInt()) }
            }
            .sortedBy { if (it.iface.startsWith("wlan")) 0 else 1 }
    }.getOrDefault(emptyList())

    /** This phone's address on the same network as [peer], if any. */
    fun addressFacing(peer: InetAddress): LocalAddress? {
        val p = (peer as? Inet4Address)?.address ?: return null
        return addresses().firstOrNull { a ->
            val mine = InetAddress.getByName(a.ip).address
            val mask = if (a.prefix == 0) 0 else (-1 shl (32 - a.prefix))
            (be(mine) and mask) == (be(p) and mask)
        }
    }

    private fun be(b: ByteArray) = ((b[0].toInt() and 255) shl 24) or ((b[1].toInt() and 255) shl 16) or ((b[2].toInt() and 255) shl 8) or (b[3].toInt() and 255)
}
