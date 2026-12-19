// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/** Who makes way when people are waiting for a seat and the table is full. */
enum class Rotation(val label: String) {
    /** Nobody is moved: waiting players get seats only as they free up. */
    STAY("Keep seats"),
    /** Whoever didn't win the last game makes way, longest seated first. */
    LOSERS("Losers out"),
    /** Whoever has been seated longest makes way. */
    LONGEST("Longest seated out"),
}

/** Seating between games, shared by the Android host and the desktop test host. */
object Seating {
    /**
     * The seats for the next game and the new queue. [seated] in seat order, [waiting] in queue order, [since] when
     * each seated player sat down (smaller is longer ago), [winners] of the game just played, [seats] the number of
     * seats. [pinned] players (the host, when playing) always keep their seat. Players who make way go to the back
     * of the queue, in the order they left.
     */
    fun next(
        seated: List<Player>, waiting: List<Player>, seats: Int, rotation: Rotation,
        since: Map<String, Long> = emptyMap(), winners: List<String> = emptyList(), pinned: Set<String> = emptySet(),
    ): Pair<List<Player>, List<Player>> {
        val n = seats.coerceAtLeast(pinned.count { p -> seated.any { it.id == p } })
        val queue = waiting.filter { w -> seated.none { it.id == w.id } }
        // How many must leave so that waiting players can sit (or because there are fewer seats now).
        val over = (seated.size - n).coerceAtLeast(0)
        val toAdmit = if (rotation == Rotation.STAY) 0 else minOf(queue.size, n)
        val mustGo = maxOf(over, seated.size + toAdmit - n)
        val movable = seated.filter { it.id !in pinned }
        val byAge = movable.sortedBy { since[it.id] ?: 0L }
        val leaving = when (rotation) {
            Rotation.STAY -> movable.takeLast(over) // only if seats were cut: newest arrivals stand up
            Rotation.LOSERS -> (byAge.filter { it.id !in winners } + byAge.filter { it.id in winners }).take(mustGo)
            Rotation.LONGEST -> byAge.take(mustGo)
        }.map { it.id }.toSet()
        val kept = seated.filter { it.id !in leaving }
        val admitted = queue.take((n - kept.size).coerceAtLeast(0))
        val newQueue = queue.drop(admitted.size) + seated.filter { it.id in leaving }
        return (kept + admitted) to newQueue
    }

    /**
     * [state] with player ids changed by [ids] (old to new): seats, hands, turn, scores, winners and game values.
     * Used when hosting moves to another phone, whose seat becomes "host".
     */
    fun renameIds(state: GameState, ids: Map<String, String>): GameState {
        fun id(x: String) = ids[x] ?: x
        fun key(k: String): String {
            // A free-play area: "area:<player>:<row>".
            if (k.startsWith("area:")) k.split(":").takeIf { it.size == 3 }?.let { return "area:${id(it[1])}:${it[2]}" }
            val i = k.lastIndexOf(':')
            return if (i >= 0 && k.substring(i + 1) in ids) k.substring(0, i + 1) + id(k.substring(i + 1)) else k
        }
        return state.copy(
            players = state.players.map { it.copy(id = id(it.id)) },
            zones = state.zones.map { z -> z.copy(id = key(z.id), owner = z.owner?.let(::id)) },
            turn = state.turn?.let(::id),
            scores = state.scores.mapKeys { id(it.key) },
            winners = state.winners.map(::id),
            // Values may be one id or a comma-separated list of them (the order players played to a trick).
            vars = state.vars.entries.associate { (k, v) -> key(k) to v.split(",").joinToString(",") { id(it) } },
        )
    }
}
