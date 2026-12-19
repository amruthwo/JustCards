// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalSerializationApi::class)

package io.github.amruthwo.justcards.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Everything a player (or the host) can do to the table. [by] is the acting player's id. */
@Serializable
sealed interface Action {
    val by: String

    /** Take [count] cards from the top of [from] and put them on [to]. [up] null: face up only onto the table or discard. */
    @Serializable @SerialName("draw")
    data class Draw(override val by: String, val from: String, val to: String, val count: Int = 1, val up: Boolean? = null) : Action

    /**
     * Move specific cards to [to], at [index] (null: on top / at the end). Playing a card is a move to the table or discard.
     * Cards are named by id in [cards], or, for cards the player can't see (so has no ids for), by position: [at] in [from].
     */
    @Serializable @SerialName("move")
    data class Move(
        override val by: String,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val cards: List<Int> = emptyList(),
        val to: String,
        val index: Int? = null,
        val up: Boolean? = null,
        val from: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val at: List<Int> = emptyList(),
    ) : Action

    /** Turn cards over: by id in [cards], or by position [at] in [from]. */
    @Serializable @SerialName("flip")
    data class Flip(
        override val by: String,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val cards: List<Int> = emptyList(),
        val from: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val at: List<Int> = emptyList(),
    ) : Action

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

    /**
     * A player changes their name, emoji or [color] (an avatar color index; 0 keeps the one they have). Done by the
     * host (when a guest renames themselves). A host before 0.3.2 ignores [color].
     */
    @Serializable @SerialName("rename")
    data class Rename(
        override val by: String, val player: String, val name: String, val emoji: String,
        @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER) val color: Int = 0,
    ) : Action

    /** A player leaves: their hand goes onto the discard pile face down. */
    @Serializable @SerialName("leave")
    data class Leave(override val by: String, val player: String) : Action

    /**
     * Free play (protocol 4): change a whole pile, [zone]. [look] "stack", "row" or "column"; [up] how cards put on it
     * from now on lie (true face up); [turn] turns the whole pile over (the bottom card comes to the top, every card
     * flipped); [to] moves it: to a free place on the table ("spot:<col>,<row>") or onto another zone (a pile, an area
     * row, your hand), where its cards go on top with their faces as they are. At least one of these.
     */
    @Serializable @SerialName("pile")
    data class Pile(
        override val by: String,
        val zone: String,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val look: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val up: Boolean? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val turn: Boolean = false,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val to: String? = null,
    ) : Action

    /**
     * Free play: take the table back one step (the last card move, pile change or score), for everyone. The host keeps
     * the last [Undo.KEEP] steps ([Timeline]); seating and renaming are not undone and start the count again.
     */
    @Serializable @SerialName("undo")
    data class Undo(override val by: String) : Action

    /**
     * Free play's score pad: writes [value] in [player]'s column on row [round] (0 first; the row after the last
     * makes a new one); no [value] clears that box. [clear] wipes the whole pad instead. Anyone may write any box.
     */
    @Serializable @SerialName("score")
    data class Score(
        override val by: String,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val player: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val round: Int = 0,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val value: Int? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val clear: Boolean = false,
    ) : Action

    /** Free play's counters (points, chips, lives): adds [add] (negative takes away) to [player]'s; [clear] sets every one back to none. */
    @Serializable @SerialName("counter")
    data class Counter(
        override val by: String,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val player: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val add: Int = 0,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val clear: Boolean = false,
    ) : Action

    /**
     * A move only the current game understands: "ask" (with [target] and [value], Go Fish), "bet" ([value]), "hit",
     * "stand", "suit" ([value] S, H, C or D), "pass", "next"... The game checks and performs it.
     */
    @Serializable @SerialName("choose")
    data class Choose(
        override val by: String,
        val choice: String,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val value: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val target: String? = null,
    ) : Action
}

@Serializable
enum class SortMode {
    /** Suits in alternating colors (spades, hearts, clubs, diamonds), then rank. */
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
    /** For an "undo": the kind of step that was taken back ("move", "pile", "score"...), with its [count]. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val undid: String? = null,
)
