// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * A small, fully specified random number generator (SplitMix64), so a game's shuffles can be replayed from its
 * seed on any platform. kotlin.random.Random's algorithm is not guaranteed stable across versions or targets.
 * [state] is the whole generator: store it to continue the same sequence later.
 */
class SeededRandom(var state: Long) {

    fun nextLong(): Long {
        state += -0x61c8864680b583ebL // 0x9E3779B97F4A7C15
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L // 0xBF58476D1CE4E5B9
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L // 0x94D049BB133111EB
        return z xor (z ushr 31)
    }

    /** Uniform in 0 until [bound], without modulo bias. */
    fun nextInt(bound: Int): Int {
        require(bound > 0)
        val b = bound.toLong()
        val limit = Long.MAX_VALUE - (Long.MAX_VALUE % b)
        while (true) {
            val r = nextLong() ushr 1
            if (r < limit) return (r % b).toInt()
        }
    }
}

/** Fisher-Yates shuffle driven by [rng]: the same seed always gives the same order. */
fun <T> List<T>.shuffledWith(rng: SeededRandom): List<T> {
    val out = toMutableList()
    for (i in out.lastIndex downTo 1) {
        val j = rng.nextInt(i + 1)
        val t = out[i]; out[i] = out[j]; out[j] = t
    }
    return out
}
