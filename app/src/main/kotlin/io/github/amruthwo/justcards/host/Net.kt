// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.host

import java.net.Inet4Address
import java.net.NetworkInterface

/** A local IPv4 address and the interface it belongs to (wlan = joined Wi-Fi, ap/swlan/p2p = hotspots). */
data class LocalAddress(val ip: String, val iface: String) {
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
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map { LocalAddress(it.hostAddress!!, ni.name) } }
            .sortedBy { if (it.iface.startsWith("wlan")) 0 else 1 }
    }.getOrDefault(emptyList())
}
