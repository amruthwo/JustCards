// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * The 6-digit join code, which also says where the host is, so a home screen app or the GitHub Pages launcher
 * can open the game from the code alone. The host always listens on [HOST_PORT].
 *
 * Format: five digits `v` (00000 to 99999) then one Damm check digit, which catches every single wrong digit and
 * every swap of two neighbouring digits.
 *
 * | v               | address              | typical network                       |
 * |-----------------|----------------------|---------------------------------------|
 * | 0 to 65535      | 192.168.(v/256).(v%256) | most home routers, Android hotspots, Wi-Fi Direct |
 * | 65536 to 65791  | 172.20.10.x          | iPhone personal hotspot               |
 * | 65792 to 66047  | 10.0.0.x             | some ISP routers                      |
 * | 66048 to 66303  | 10.0.1.x             | some ISP routers                      |
 * | 66304 to 99999  | reserved             |                                       |
 *
 * Other addresses have no code: those games are joined by QR code or link.
 */
object JoinCode {
    private val ranges = listOf(
        Range(65536, intArrayOf(172, 20, 10)),
        Range(65792, intArrayOf(10, 0, 0)),
        Range(66048, intArrayOf(10, 0, 1)),
    )

    private class Range(val start: Int, val prefix: IntArray)

    /** The code for a host at [ipv4] (dotted), or null if the address isn't in a covered range. */
    fun encode(ipv4: String): String? {
        val o = parse(ipv4) ?: return null
        val v = when {
            o[0] == 192 && o[1] == 168 -> o[2] * 256 + o[3]
            else -> ranges.firstOrNull { r -> r.prefix.indices.all { o[it] == r.prefix[it] } }?.let { it.start + o[3] } ?: return null
        }
        val body = v.toString().padStart(5, '0')
        return body + damm(body)
    }

    /** The host address for [code] (spaces and dashes ignored), or null if it is mistyped or not a valid code. */
    fun decode(code: String): String? {
        val digits = code.filter { it != ' ' && it != '-' }
        if (digits.length != 6 || digits.any { it !in '0'..'9' }) return null
        if (damm(digits) != 0) return null
        val v = digits.take(5).toInt()
        if (v < 65536) return "192.168.${v / 256}.${v % 256}"
        val r = ranges.lastOrNull { v >= it.start && v < it.start + 256 } ?: return null
        return r.prefix.joinToString(".") + "." + (v - r.start)
    }

    /** "123456" as "123 456", easier to read aloud. */
    fun pretty(code: String) = code.take(3) + " " + code.drop(3)

    private fun parse(ip: String): IntArray? {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        return IntArray(4) { i -> parts[i].toIntOrNull()?.takeIf { it in 0..255 } ?: return null }
    }

    // Damm algorithm (totally anti-symmetric quasigroup of order 10).
    private val table = arrayOf(
        intArrayOf(0, 3, 1, 7, 5, 9, 8, 6, 4, 2),
        intArrayOf(7, 0, 9, 2, 1, 5, 4, 8, 6, 3),
        intArrayOf(4, 2, 0, 6, 8, 7, 1, 3, 5, 9),
        intArrayOf(1, 7, 5, 0, 9, 8, 3, 4, 2, 6),
        intArrayOf(6, 1, 2, 3, 0, 4, 5, 9, 7, 8),
        intArrayOf(3, 6, 7, 4, 2, 0, 9, 5, 8, 1),
        intArrayOf(5, 8, 6, 9, 7, 2, 0, 1, 3, 4),
        intArrayOf(8, 9, 4, 5, 3, 6, 2, 0, 1, 7),
        intArrayOf(9, 4, 3, 8, 6, 1, 7, 2, 0, 5),
        intArrayOf(2, 5, 8, 1, 4, 3, 6, 7, 9, 0),
    )

    /** The Damm interim digit of [digits]: as a check digit when appended; 0 when [digits] already ends in a correct one. */
    private fun damm(digits: String): Int = digits.fold(0) { i, ch -> table[i][ch - '0'] }
}
