// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * What a client needs to lay out and play a one-player patience game without knowing its rules: which zones are
 * columns (cascading down) and which sit in the row along the top, what tapping the stock does, which cards can be
 * picked up and what comes with them, and where a tap sends a card. Klondike, FreeCell and Spider.
 */
interface Solitaire : Game {
    override val group: String get() = Games.SOLITAIRE
    /** Columns, left to right, each cascading down the screen. */
    val columns: List<String>
    /** Where finished cards go; the victory cascade plays from these. */
    val foundations: List<String>
    /** The row along the top: zone id to its slot, counted from the left, out of [across] slots. */
    val topRow: Map<String, Int>
    /** How many card widths the top row and the columns need across the screen. */
    val across: Int get() = maxOf(columns.size, (topRow.values.maxOrNull() ?: 0) + 1)

    /** What tapping the stock ([GameState.DECK]) does, or null if this game has no stock to tap. */
    fun stockTap(s: GameState, player: String): Action? = null

    /** Whether [card] can be picked up now (with everything [runFrom] gives). */
    fun canLift(s: GameState, card: Int): Boolean

    /** The cards that move if [card] is picked up: it and those on top of it in a column, or just it. */
    fun runFrom(s: GameState, card: Int): List<Int> {
        val z = s.zoneOf(card) ?: return emptyList()
        val i = z.cards.indexOfFirst { it.id == card }
        return if (z.id in columns) z.cards.drop(i).map { it.id } else listOf(card)
    }

    /** Where a tap on [card] sends it (home if it can go, else the best column), or null. */
    fun autoTarget(s: GameState, card: Int): Action.Move?

    companion object {
        fun of(id: String?): Solitaire? = Games.byId(id ?: return null) as? Solitaire

        fun red(c: Card) = c.suit == Suit.HEARTS || c.suit == Suit.DIAMONDS

        /** The rank one above [r] ("a 6 needs a 7"), for messages. */
        fun above(r: Rank) = Rank.entries.firstOrNull { it.value == r.value + 1 && it != Rank.JOKER }

        /** Turns the top card of every column in [columns] face up, if it is face down. */
        fun turnUp(state: GameState, columns: List<String>): GameState {
            var s = state
            for (c in columns) {
                val z = s.zone(c) ?: continue
                if (z.cards.isNotEmpty() && !z.cards.last().up) s = s.withZone(z.copy(cards = z.cards.dropLast(1) + z.cards.last().copy(up = true)))
            }
            return s
        }
    }
}
