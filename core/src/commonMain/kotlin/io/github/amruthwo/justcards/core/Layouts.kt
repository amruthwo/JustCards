// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One pile of a [SavedLayout]: its place, its look, how cards land on it, and how many it starts with (face up or down). */
@Serializable
data class LayoutPile(
    val cell: String,
    val look: String = FreePlay.STACK,
    val count: Int = 0,
    val up: Boolean = true,
    val land: String? = null,
)

/**
 * A free-play setup kept on the host's device: the deck, how many cards each player is dealt, where the deck and
 * discard pile sit, and the piles laid out from the deck at the start. Starting it deals a fresh shuffle the same way.
 */
@Serializable
data class SavedLayout(
    val id: String,
    val name: String,
    val deck: String = FreePlay.STANDARD,
    val deal: Int = 0,
    val deckCell: String = "0,0",
    val discardCell: String = "1,0",
    /** Cards turned face up onto the discard pile at the start. */
    val discard: Int = 0,
    val piles: List<LayoutPile> = emptyList(),
    val version: Int = 1,
)

object Layouts {
    const val MAX = 50
    const val NAME_MAX = 40
    private val list = ListSerializer(SavedLayout.serializer())

    fun encode(all: List<SavedLayout>): String = Wire.json.encodeToString(list, all)
    fun decode(text: String?): List<SavedLayout> = text?.let { runCatching { Wire.json.decodeFromString(list, it) }.getOrNull() } ?: emptyList()

    /**
     * The table as a layout named [name]: its deck, the hand size most players hold, every pile on the grid with its
     * look, landing face and card count (face up if its top card is), and the discard pile's count. Areas in front of
     * players are left out: they belong to whoever sits there.
     */
    fun capture(s: GameState, id: String, name: String): SavedLayout {
        val hands = s.players.mapNotNull { s.handOf(it.id)?.cards?.size }
        val deal = hands.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key }).firstOrNull()?.key ?: 0
        val piles = s.zones.filter { FreePlay.isSpot(it.id) && it.cards.isNotEmpty() }
            .mapNotNull { z ->
                val cell = FreePlay.cellOf(z) ?: return@mapNotNull null
                LayoutPile(FreePlay.cellText(cell.first, cell.second), FreePlay.lookOf(z), z.cards.size, z.cards.last().up, z.vars["land"])
            }
            .sortedWith(compareBy({ FreePlay.parseCell(it.cell)?.second }, { FreePlay.parseCell(it.cell)?.first }))
        fun cell(zone: String, default: String) = s.zone(zone)?.let(FreePlay::cellOf)?.let { FreePlay.cellText(it.first, it.second) } ?: default
        return SavedLayout(
            id = id, name = name.trim().take(NAME_MAX).ifEmpty { "Layout" },
            deck = s.vars["deck"] ?: FreePlay.STANDARD, deal = deal,
            deckCell = cell(GameState.DECK, "0,0"), discardCell = cell(GameState.DISCARD, "1,0"),
            discard = s.zone(GameState.DISCARD)?.cards?.size ?: 0, piles = piles,
        )
    }

    /** "3 piles, 7 cards each, Two decks". */
    fun describe(l: SavedLayout): String = listOfNotNull(
        when (l.piles.size) { 0 -> "No piles"; 1 -> "1 pile"; else -> "${l.piles.size} piles" },
        if (l.deal > 0) "${l.deal} ${if (l.deal == 1) "card" else "cards"} each" else null,
        FreePlay.deckName(l.deck),
    ).joinToString(", ")

    /**
     * A new free-play table set up as [l]: shuffled with [seed], each player dealt [SavedLayout.deal] (fewer if the deck
     * is short), then the piles laid out from the deck in reading order, then the discard pile. Pure, like any setup.
     */
    fun start(seed: Long, players: List<Player>, l: SavedLayout): GameState {
        var s = FreePlay.table(seed, players, l.deck)
        fun place(zone: String, cell: String) {
            val z = s.zone(zone) ?: return
            if (FreePlay.parseCell(cell) == null) return
            s = s.withZone(z.copy(vars = z.vars + ("cell" to cell)))
        }
        place(GameState.DECK, l.deckCell)
        place(GameState.DISCARD, l.discardCell)
        val by = players.firstOrNull()?.id ?: return s
        fun left() = s.zone(GameState.DECK)?.cards?.size ?: 0
        fun step(a: Action) { (Engine.apply(s, a, Freestyle) as? Outcome.Applied)?.let { s = it.state } }
        val hands = players.map { GameState.handId(it.id) }
        val deal = minOf(l.deal, left() / maxOf(1, hands.size))
        if (deal > 0) step(Action.Deal(by, GameState.DECK, hands, deal))
        val taken = setOf(FreePlay.cellOf(s.zone(GameState.DECK)!!), s.zone(GameState.DISCARD)?.let(FreePlay::cellOf))
        for (p in l.piles) {
            val c = FreePlay.parseCell(p.cell) ?: continue
            if (c in taken || s.zone(FreePlay.spotId(c.first, c.second)) != null) continue
            val n = minOf(p.count, left())
            if (n <= 0) break
            val spot = FreePlay.spotId(c.first, c.second)
            step(Action.Draw(by, GameState.DECK, spot, n, up = p.up))
            val look = p.look.takeIf { it in setOf(FreePlay.STACK, FreePlay.ROW, FreePlay.COLUMN) }
            val land = p.land?.let { it == "up" }
            val z = s.zone(spot) ?: continue
            if ((look != null && look != FreePlay.lookOf(z)) || (land != null && z.vars["land"] != p.land)) step(Action.Pile(by, spot, look = look, up = land))
        }
        minOf(l.discard, left()).takeIf { it > 0 }?.let { step(Action.Draw(by, GameState.DECK, GameState.DISCARD, it, up = true)) }
        return s.copy(seq = 0)
    }
}
