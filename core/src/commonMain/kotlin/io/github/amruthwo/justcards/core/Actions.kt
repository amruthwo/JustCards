// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Everything a player (or the host) can do to the table. [by] is the acting player's id. */
@Serializable
sealed interface Action {
    val by: String

    /** Take [count] cards from the top of [from] and put them on [to]. [up] null: face up only onto the table or discard. */
    @Serializable @SerialName("draw")
    data class Draw(override val by: String, val from: String, val to: String, val count: Int = 1, val up: Boolean? = null) : Action

    /** Move specific cards to [to], at [index] (null: on top / at the end). Playing a card is a move to the table or discard. */
    @Serializable @SerialName("move")
    data class Move(override val by: String, val cards: List<Int>, val to: String, val index: Int? = null, val up: Boolean? = null) : Action

    @Serializable @SerialName("flip")
    data class Flip(override val by: String, val cards: List<Int>) : Action

    @Serializable @SerialName("shuffle")
    data class Shuffle(override val by: String, val zone: String) : Action

    @Serializable @SerialName("sort")
    data class Sort(override val by: String, val zone: String, val mode: SortMode, val aceHigh: Boolean = true) : Action

    /** Put [zone]'s cards in exactly this [order] (a rearrangement of the same cards). */
    @Serializable @SerialName("reorder")
    data class Reorder(override val by: String, val zone: String, val order: List<Int>) : Action

    /** Deal [count] cards to each of [to], one at a time in turn, from the top of [from]. */
    @Serializable @SerialName("deal")
    data class Deal(override val by: String, val from: String, val to: List<String>, val count: Int) : Action

    /** Gather every card back into [into], face down, then shuffle it. */
    @Serializable @SerialName("gather")
    data class Gather(override val by: String, val into: String = GameState.DECK) : Action

    /** A player sits down: adds them and their hand. Done by the host. */
    @Serializable @SerialName("join")
    data class Join(override val by: String, val player: Player) : Action

    /** A player leaves: their hand goes onto the discard pile face down. */
    @Serializable @SerialName("leave")
    data class Leave(override val by: String, val player: String) : Action
}

@Serializable
enum class SortMode {
    /** Suits in alternating colours (spades, hearts, clubs, diamonds), then rank. */
    @SerialName("suit") SUIT,
    /** Rank, then suit. */
    @SerialName("rank") RANK,
}

/** Why an action was refused: a stable [code] for translations and tests, and an English [message]. */
@Serializable
data class Reason(val code: String, val message: String)

/** What just happened, for animation. Card ids the viewer may not see are removed by [Views]. */
@Serializable
data class Summary(
    val type: String,
    val by: String,
    val from: String? = null,
    val to: String? = null,
    val cards: List<Int> = emptyList(),
    val count: Int = cards.size,
)
