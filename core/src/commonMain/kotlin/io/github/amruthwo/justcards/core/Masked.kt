// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * Turns the [PlayerView]s a guest receives into [GameState]s, so a guest can use the same table, layout and
 * engine (for previews) as the host. Cards the guest may not see get stand-in ids below zero and a stand-in face
 * that is never shown (their zone keeps them face down to this viewer).
 *
 * Stand-in ids are kept steady where the guest can tell which card is which: a card at the same place keeps its id,
 * and when [PlayerView.last] says hidden cards went from one zone to another (a draw, a deal), the arriving cards take
 * the ids of the ones that left, so they fly across instead of vanishing and reappearing.
 *
 * Stateful: feed it every view in order. One instance per connection.
 */
class Masker {
    private var previous: GameState? = null
    private var nextId = -1

    fun reset() { previous = null; nextId = -1 }

    fun apply(view: PlayerView): GameState {
        val prev = previous
        val last = view.last
        // Stand-in ids that were at the top of the zone hidden cards left from, oldest first (top is last).
        val carried = ArrayDeque<Int>()
        if (prev != null && last != null && last.from != null && last.to != null && last.count > last.cards.size) {
            val hiddenMoved = last.count - last.cards.size
            val from = prev.zone(last.from)
            if (from != null) {
                val newFromSize = view.zones.firstOrNull { it.id == last.from }?.cards?.size ?: 0
                // The cards that left are those beyond the zone's new size (draws and deals take from the top).
                from.cards.drop(newFromSize).filter { it.id < 0 }.take(hiddenMoved).forEach { carried += it.id }
            }
        }
        val carriedAll = carried.toSet()
        val cards = HashMap<Int, Card>()
        val zones = view.zones.map { z ->
            val before = prev?.zone(z.id)
            val placed = z.cards.mapIndexed { i, c ->
                if (c.id != null && c.rank != null) {
                    cards[c.id] = Card(c.id, c.rank, c.suit, c.red ?: c.suit?.red ?: false, c.face ?: c.kind?.let { TextCards.PREFIX + it }, c.text, c.pick)
                    Placed(c.id, c.up)
                } else {
                    val id = when {
                        // Arrivals in the zone hidden cards went to.
                        last != null && z.id == last.to && i >= (before?.cards?.size ?: 0) && carried.isNotEmpty() -> carried.removeFirst()
                        // Same place, still hidden: keep the id.
                        before != null && i < before.cards.size && before.cards[i].id < 0 && before.cards[i].id !in carriedAll -> before.cards[i].id
                        else -> nextId--
                    }
                    // A stand-in's face is never shown; it carries the back the host named, if any (see [backOf]).
                    cards[id] = STAND_IN.copy(id = id, face = c.back)
                    Placed(id, c.up)
                }
            }
            Zone(z.id, z.kind, z.visibility, z.layout, z.owner, placed, z.vars)
        }
        // An id may only be used once; fix any accidental repeat (a zone growing and shrinking at once).
        val seen = HashSet<Int>()
        val fixed = zones.map { z ->
            z.copy(cards = z.cards.map { p ->
                if (seen.add(p.id)) p else {
                    val id = nextId--
                    cards[id] = STAND_IN.copy(id = id)
                    seen += id
                    p.copy(id = id)
                }
            })
        }
        val state = GameState(view.seq, 0, 0, cards.filterKeys { it in seen }, fixed, view.players, vars = view.vars)
        previous = state
        return state
    }

    companion object {
        private val STAND_IN = Card(-1, Rank.ACE, Suit.SPADES)

        /**
         * The back a card shows face down: a stand-in carries it from the view; a real card's comes from its pack
         * (null for the theme's back, or when this device doesn't have the pack).
         */
        fun backOf(c: Card): String? = if (c.id < 0) c.face else c.face?.let { io.github.amruthwo.justcards.core.pack.Packs.backOf(it) }

        /**
         * Rewrites an action made on a masked state so the host understands it: cards named by stand-in ids become
         * positions ([Action.Move.from] and [Action.Move.at]). Returns null if that can't be expressed (stand-ins from
         * two zones, or mixed with real cards).
         */
        fun unmask(state: GameState, action: Action): Action? {
            fun positions(ids: List<Int>): Pair<String, List<Int>>? {
                val zones = ids.map { state.zoneOf(it) ?: return null }.distinctBy { it.id }
                if (zones.size != 1) return null
                val z = zones.single()
                return z.id to ids.map { id -> z.cards.indexOfFirst { it.id == id } }
            }
            return when (action) {
                is Action.Move -> when {
                    action.cards.none { it < 0 } -> action
                    action.cards.any { it >= 0 } -> null
                    else -> positions(action.cards)?.let { (z, at) -> action.copy(cards = emptyList(), from = z, at = at) }
                }
                is Action.Flip -> when {
                    action.cards.none { it < 0 } -> action
                    action.cards.any { it >= 0 } -> null
                    else -> positions(action.cards)?.let { (z, at) -> action.copy(cards = emptyList(), from = z, at = at) }
                }
                is Action.Reorder -> if (action.order.any { it < 0 }) null else action
                else -> action
            }
        }
    }
}
