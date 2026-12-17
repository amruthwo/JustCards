// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * Nudges: a friendly "it's your turn" from one player to another. Only for a person (not a computer player) whose
 * turn it is in a game, and not more than once every [GAP_MS] from the same player to the same player.
 */
object Nudges {
    const val GAP_MS = 10_000L

    /** Why [from] can't nudge [to] at [state] now, or null if they can. */
    fun check(state: GameState, from: String, to: String): Reason? = when {
        state.over || state.turn != to -> Reason("not_their_turn", "You can only nudge whoever's turn it is.")
        from == to -> Reason("yourself", "It's your own turn.")
        Bots.isBot(to) -> Reason("computer", "Computer players never forget.")
        state.players.none { it.id == to } || state.players.none { it.id == from } -> GameRules.notInThisGame
        else -> null
    }

    /** Remembers when each player last nudged each other player, to keep nudges friendly. */
    class Limiter {
        private val last = HashMap<Pair<String, String>, Long>()
        /** Whether a nudge from [from] to [to] at [now] (ms) may go; if so, it counts. */
        fun take(from: String, to: String, now: Long): Boolean {
            val k = from to to
            if (now - (last[k] ?: Long.MIN_VALUE / 2) < GAP_MS) return false
            last[k] = now
            return true
        }
    }
}
