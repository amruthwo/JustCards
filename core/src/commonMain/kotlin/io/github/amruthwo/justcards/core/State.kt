// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalSerializationApi::class)

package io.github.amruthwo.justcards.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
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
    /**
     * Facts about the zone itself (protocol 4, free play): "cell" ("col,row" on the table's grid), "look" ("stack",
     * "row" or "column") and "land" ("up" or "down": how cards put on it lie). Sent only when there are any.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val vars: Map<String, String> = emptyMap(),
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
    /** Which game this is ([Games]); "freestyle" enforces nothing. */
    val game: String = "freestyle",
    /** Whose turn it is, in games with turns. */
    val turn: String? = null,
    /** Game-specific public facts (the suit called after an eight, the phase of a blackjack round, bets...). */
    val vars: Map<String, String> = emptyMap(),
    /** Points, books or chips per player. */
    val scores: Map<String, Int> = emptyMap(),
    /** The game is finished; [winners] won it (empty for a draw or a solo game given up). */
    val over: Boolean = false,
    val winners: List<String> = emptyList(),
) {
    fun zone(id: String): Zone? = zones.firstOrNull { it.id == id }
    fun handOf(player: String): Zone? = zones.firstOrNull { it.kind == ZoneKind.HAND && it.owner == player }

    /** The zone holding [cardId], if any. */
    fun zoneOf(cardId: Int): Zone? = zones.firstOrNull { z -> z.cards.any { it.id == cardId } }

    fun withZone(z: Zone) = copy(zones = zones.map { if (it.id == z.id) z else it })

    fun card(id: Int): Card = cards.getValue(id)
    fun top(zoneId: String): Card? = zone(zoneId)?.cards?.lastOrNull()?.let { card(it.id) }
    fun withVar(k: String, v: String?) = copy(vars = if (v == null) vars - k else vars + (k to v))

    /** The player after [player] in seating order, skipping anyone [skip] says to. */
    fun nextPlayer(player: String?, skip: (String) -> Boolean = { false }): String? {
        if (players.isEmpty()) return null
        val i = players.indexOfFirst { it.id == player }
        for (k in 1..players.size) {
            val p = players[(i + k).mod(players.size)].id
            if (!skip(p)) return p
        }
        return null
    }

    companion object {
        const val DECK = "deck"
        const val DISCARD = "discard"
        const val TABLE = "table"
        fun handId(player: String) = "hand:$player"

        /**
         * A freestyle table: one shuffled deck face down, a discard pile, a shared table row, and a hand per player.
         * [cards] replaces the standard deck (tarot, Switcheroo).
         */
        fun freestyle(seed: Long, players: List<Player>, jokers: Int = 0, cards: List<Card>? = null): GameState {
            val rng = SeededRandom(seed)
            val deck = cards ?: Decks.standard(jokers)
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
