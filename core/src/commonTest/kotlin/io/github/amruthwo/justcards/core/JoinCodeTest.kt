// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JoinCodeTest {
    @Test
    fun everyCoveredAddressRoundTrips() {
        for (a in 0..255) for (b in 0..255) {
            val ip = "192.168.$a.$b"
            assertEquals(ip, JoinCode.decode(JoinCode.encode(ip)!!))
        }
        for (prefix in listOf("172.20.10", "10.0.0", "10.0.1")) for (x in 0..255) {
            val ip = "$prefix.$x"
            assertEquals(ip, JoinCode.decode(JoinCode.encode(ip)!!))
        }
    }

    @Test
    fun knownExamples() {
        assertEquals("192.168.1.24", JoinCode.decode(JoinCode.encode("192.168.1.24")!!))
        assertEquals("00280", JoinCode.encode("192.168.1.24")!!.take(5))
        assertEquals("192.168.49.1", JoinCode.decode(JoinCode.encode("192.168.49.1")!!))
        assertEquals("123 456", JoinCode.pretty("123456"))
    }

    @Test
    fun uncoveredAddressesHaveNoCode() {
        assertNull(JoinCode.encode("10.5.6.7"))
        assertNull(JoinCode.encode("172.16.0.1"))
        assertNull(JoinCode.encode("8.8.8.8"))
        assertNull(JoinCode.encode("192.168.1"))
        assertNull(JoinCode.encode("192.168.1.256"))
    }

    @Test
    fun everySingleDigitTypoIsCaught() {
        val code = JoinCode.encode("192.168.1.24")!!
        for (i in code.indices) for (d in '0'..'9') {
            if (d == code[i]) continue
            val typo = code.substring(0, i) + d + code.substring(i + 1)
            assertNull(JoinCode.decode(typo), "typo $typo was accepted")
        }
    }

    @Test
    fun everyNeighbourSwapIsCaught() {
        for (ip in listOf("192.168.1.24", "192.168.0.100", "172.20.10.3", "192.168.49.1")) {
            val code = JoinCode.encode(ip)!!
            for (i in 0 until code.length - 1) {
                if (code[i] == code[i + 1]) continue
                val swapped = code.substring(0, i) + code[i + 1] + code[i] + code.substring(i + 2)
                assertNull(JoinCode.decode(swapped), "swap $swapped was accepted")
            }
        }
    }

    @Test
    fun formattingIsForgiven() {
        val code = JoinCode.encode("192.168.1.24")!!
        assertEquals("192.168.1.24", JoinCode.decode(JoinCode.pretty(code)))
        assertEquals("192.168.1.24", JoinCode.decode(code.take(3) + "-" + code.drop(3)))
        assertNull(JoinCode.decode("12345"))
        assertNull(JoinCode.decode("abcdef"))
    }

    @Test
    fun reservedValuesAreRejected() {
        // A body in the reserved range with a valid check digit still isn't a host.
        var found = 0
        for (d in '0'..'9') {
            val c = "99999$d"
            if (JoinCode.decode(c) == null) found++
        }
        assertEquals(10, found)
        assertNotEquals(JoinCode.encode("192.168.0.0"), JoinCode.encode("192.168.0.1"))
        assertTrue(JoinCode.encode("192.168.0.0")!!.startsWith("00000"))
    }
}
