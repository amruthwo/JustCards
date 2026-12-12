// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class SeededRandomTest {
    @Test
    fun sameSeedSameShuffle() {
        val deck = (1..52).toList()
        assertEquals(deck.shuffledWith(SeededRandom(42)), deck.shuffledWith(SeededRandom(42)))
        assertNotEquals(deck.shuffledWith(SeededRandom(42)), deck.shuffledWith(SeededRandom(43)))
    }

    @Test
    fun shuffleKeepsEveryCard() {
        val deck = (1..52).toList()
        assertEquals(deck, deck.shuffledWith(SeededRandom(7)).sorted())
    }

    /** Pins the exact output so JVM and JS (and future versions) agree. Reference values: SplitMix64, seed 0. */
    @Test
    fun knownSequence() {
        val r = SeededRandom(0)
        assertEquals(-2152535657050944081L, r.nextLong()) // 0xE220A8397B1DCDAF
        assertEquals(7960286522194355700L, r.nextLong()) // 0x6E789E6AA1B965F4
    }

    @Test
    fun boundsRespected() {
        val r = SeededRandom(1)
        repeat(10_000) { val n = r.nextInt(6); check(n in 0..5) }
    }
}
