// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Suit(val red: Boolean) {
    @SerialName("S") SPADES(false),
    @SerialName("H") HEARTS(true),
    @SerialName("C") CLUBS(false),
    @SerialName("D") DIAMONDS(true),
}

/** Ranks with their usual values; ace is 1 here and games decide whether it is high. */
@Serializable
enum class Rank(val value: Int, val label: String) {
    @SerialName("A") ACE(1, "A"),
    @SerialName("2") TWO(2, "2"),
    @SerialName("3") THREE(3, "3"),
    @SerialName("4") FOUR(4, "4"),
    @SerialName("5") FIVE(5, "5"),
    @SerialName("6") SIX(6, "6"),
    @SerialName("7") SEVEN(7, "7"),
    @SerialName("8") EIGHT(8, "8"),
    @SerialName("9") NINE(9, "9"),
    @SerialName("10") TEN(10, "10"),
    @SerialName("J") JACK(11, "J"),
    @SerialName("Q") QUEEN(12, "Q"),
    @SerialName("K") KING(13, "K"),
    @SerialName("JK") JOKER(0, "★"),
}

/**
 * One physical card. [id] is unique within a game and stable for its whole life.
 * A joker has no suit; [suit] is null and [red] tells the two jokers apart.
 */
@Serializable
data class Card(
    val id: Int,
    val rank: Rank,
    val suit: Suit? = null,
    val red: Boolean = suit?.red ?: false,
) {
    init {
        require((rank == Rank.JOKER) == (suit == null)) { "only jokers have no suit" }
    }

    override fun toString() = if (rank == Rank.JOKER) (if (red) "RJ" else "BJ") else "${rank.label}${suit!!.name.first()}"
}

object Decks {
    /** A standard 52-card deck plus [jokers] jokers (alternating black and red), ids starting at [firstId]. */
    fun standard(jokers: Int = 0, firstId: Int = 0): List<Card> {
        var id = firstId
        val cards = mutableListOf<Card>()
        for (suit in Suit.entries) for (rank in Rank.entries) if (rank != Rank.JOKER) cards += Card(id++, rank, suit)
        repeat(jokers) { i -> cards += Card(id++, Rank.JOKER, null, red = i % 2 == 1) }
        return cards
    }
}
