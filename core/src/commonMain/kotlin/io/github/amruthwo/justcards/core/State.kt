// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Who may see the faces of the cards in a zone. Face-up cards are always visible to everyone. */
@Serializable
enum class Visibility {
    /** Everyone sees face-down cards' faces too (an open hand). */
    @SerialName("public") PUBLIC,
    /** Only the zone's owner sees its face-down cards (a hand). */
    @SerialName("owner") OWNER,
    /** Nobody sees face-down cards (a draw pile). */
    @SerialName("hidden") HIDDEN,
}

/** How a zone is drawn. A hint for renderers; the engine does not care. */
@Serializable
enum class ZoneLayout {
    @SerialName("stack") STACK,
    @SerialName("spread") SPREAD,
    @SerialName("fan") FAN,
}

@Serializable
enum class ZoneKind {
    @SerialName("deck") DECK,
    @SerialName("discard") DISCARD,
    @SerialName("hand") HAND,
    @SerialName("table") TABLE,
}

/** A card in a zone, and whether it lies face up. */
@Serializable
data class Placed(val id: Int, val up: Boolean)

/** A place cards can be: a pile, a hand, a row on the table. The last card in [cards] is the top. */
@Serializable
data class Zone(
    val id: String,
    val kind: ZoneKind,
    val visibility: Visibility,
    val layout: ZoneLayout,
    val owner: String? = null,
    val cards: List<Placed> = emptyList(),
)

@Serializable
data class Player(
    val id: String,
    val name: String,
    val emoji: String = "🙂",
    val color: Int = 0,
)

/**
 * The whole game, as only the host knows it. Immutable: every action makes a new state.
 * [seq] counts applied actions; [rng] is the shuffle generator's state, so replays shuffle identically.
 */
@Serializable
data class GameState(
    val seq: Long = 0,
    val seed: Long,
    val rng: Long,
    val cards: Map<Int, Card>,
    val zones: List<Zone>,
    val players: List<Player>,
) {
    fun zone(id: String): Zone? = zones.firstOrNull { it.id == id }
    fun handOf(player: String): Zone? = zones.firstOrNull { it.kind == ZoneKind.HAND && it.owner == player }

    /** The zone holding [cardId], if any. */
    fun zoneOf(cardId: Int): Zone? = zones.firstOrNull { z -> z.cards.any { it.id == cardId } }

    fun withZone(z: Zone) = copy(zones = zones.map { if (it.id == z.id) z else it })

    companion object {
        const val DECK = "deck"
        const val DISCARD = "discard"
        const val TABLE = "table"
        fun handId(player: String) = "hand:$player"

        /**
         * A freestyle table: one shuffled deck face down, a discard pile, a shared table row, and a hand per player.
         */
        fun freestyle(seed: Long, players: List<Player>, jokers: Int = 0): GameState {
            val rng = SeededRandom(seed)
            val deck = Decks.standard(jokers)
            val order = deck.shuffledWith(rng)
            val zones = buildList {
                add(Zone(DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = order.map { Placed(it.id, false) }))
                add(Zone(DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK))
                add(Zone(TABLE, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD))
                for (p in players) add(Zone(handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id))
            }
            return GameState(0, seed, rng.state, deck.associateBy { it.id }, zones, players)
        }
    }
}
