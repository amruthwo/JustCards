// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalSerializationApi::class)

package io.github.amruthwo.justcards.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * Something a player can do now, offered by the game so that clients (the web page, Android guests) can show game
 * buttons without knowing any rules. [enabled] false means it is shown grayed out with [reason] as the explanation.
 * [cards]: shown only while exactly these cards (or a subset, see [Option.matches]) are selected, such as "Play"
 * for a card in your hand or "Ask Bob for 7s" while a 7 is selected. [primary] marks the most likely choice.
 * [selection]: a [Action.Move] the client sends with the selected cards in place of its own (empty) list, such as
 * "Lay down" for a hand of melds; shown while the selection is among [cards].
 */
@Serializable
data class Option(
    val label: String,
    val action: Action,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val enabled: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val reason: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val cards: List<Int> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val primary: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val selection: Boolean = false,
) {
    /** Whether this option belongs with the current selection: none for card-less options, or one of its cards. */
    fun matches(selected: Set<Int>): Boolean = if (cards.isEmpty()) selected.isEmpty() else selected.isNotEmpty() && selected.all { it in cards }

    /** The action to send for this option with [selected] cards: [action], filled in when [selection] is set. */
    fun actionFor(selected: Collection<Int>): Action = (action as? Action.Move)?.takeIf { selection }?.copy(cards = selected.toList()) ?: action
}

/** A nudge for beginners: what to look at ([cards]) and what to do ([text]). */
@Serializable
data class Hint(val text: String, @EncodeDefault(EncodeDefault.Mode.NEVER) val cards: List<Int> = emptyList())

/** A part of a game's how-to-play guide, in our own words. */
@Serializable
data class GuideSection(val title: String, val text: String, val markdown: Boolean = false)

/** What clients need to show a game's rules: served once by the host at GET /games, not in every view. */
@Serializable
data class GameGuide(val id: String, val name: String, val blurb: String, val min: Int, val max: Int, val guide: List<GuideSection>)

/** The game, as one seat sees it: put into [PlayerView.game] by the host. */
@Serializable
data class GameView(
    val id: String,
    val name: String,
    val turn: String? = null,
    /** One line for this viewer: "Your turn", "Bob is thinking", "Choose a suit", "Ann wins!" */
    val status: String = "",
    val scores: Map<String, Int> = emptyMap(),
    /** Label for [scores]: "books", "chips", "cards left". */
    val scoreLabel: String = "",
    val vars: Map<String, String> = emptyMap(),
    val over: Boolean = false,
    val winners: List<String> = emptyList(),
    val options: List<Option> = emptyList(),
    val hint: Hint? = null,
    /** A short word for each seat's label: a blackjack hand's total, then how its round went ("19 · won 10"). */
    val badges: Map<String, String> = emptyMap(),
)

/**
 * A game the host can run. It sets up the table, judges moves ([check], through the engine), moves play along after
 * each move ([after]: turns, automatic play, scoring, the end), performs its own [Action.Choose] moves, and tells
 * each player what they can do ([options]). Everything is pure, so games replay exactly from a save.
 */
interface Game : Rules {
    val id: String
    val name: String
    val players: IntRange
    /** One sentence for the game menu. */
    val blurb: String
    val guide: List<GuideSection>
    val scoreLabel: String get() = ""
    /** Which group the game list shows it in: one of [Games.groups]. */
    val group: String get() = Games.FAMILY
    /** Empty seats up to [players]' minimum are filled with computer players ([Bots]), who play by [bot]. */
    val computers: Boolean get() = false
    /** How many seats computer players fill up to, when there are fewer people. */
    val fillTo: Int get() = players.first

    fun setup(seed: Long, players: List<Player>): GameState

    /** Before an action is checked: a chance to make what it needs (free play's new piles), or to point it elsewhere. */
    fun prepare(state: GameState, action: Action): Pair<GameState, Action> = state to action

    /** Performs an [Action.Choose] (already checked); null if this game has no such choice. */
    fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary>? = null

    /** Called after every applied action, with its summary: advance the turn, play automatic moves, score, finish. */
    fun after(state: GameState, action: Action, summary: Summary): GameState = state

    fun options(state: GameState, player: String): List<Option> = emptyList()
    fun hint(state: GameState, player: String): Hint? = null
    fun status(state: GameState, viewer: String?): String = ""
    fun badges(state: GameState): Map<String, String> = emptyMap()
    /** The move a computer player in seat [player] makes now, or null if it has nothing to do. */
    fun bot(state: GameState, player: String): Action? = null

    /** What [viewer] may know of the game; the zones are filtered separately by [Views]. */
    fun view(state: GameState, viewer: String?): GameView = GameView(
        id, name, state.turn, status(state, viewer), state.scores, scoreLabel, state.vars, state.over, state.winners,
        if (viewer == null) emptyList() else options(state, viewer),
        if (viewer == null || state.over) null else hint(state, viewer),
        badges(state),
    )
}

/** Shared helpers for games. */
object GameRules {
    val notYourTurn = Reason("not_your_turn", "It isn't your turn.")
    val notInThisGame = Reason("not_in_game", "That isn't part of this game.")
    val gameOver = Reason("game_over", "The game is over. Start a new one from the menu.")
    fun name(s: GameState, id: String?) = s.players.firstOrNull { it.id == id }?.name ?: "Someone"

    /** Moves anyone may make in any game: arranging your own hand, and the host seating or renaming players. */
    fun alwaysAllowed(s: GameState, a: Action): Boolean = when (a) {
        is Action.Sort, is Action.Reorder -> s.zone((a as? Action.Sort)?.zone ?: (a as Action.Reorder).zone)?.let { it.kind == ZoneKind.HAND && it.owner == a.by } == true
        is Action.Join, is Action.Leave, is Action.Rename -> true
        else -> false
    }

    /** "7s", "Aces", "Kings", "10s": a rank in the plural. */
    fun plural(r: Rank) = when (r) {
        Rank.ACE -> "Aces"; Rank.JACK -> "Jacks"; Rank.QUEEN -> "Queens"; Rank.KING -> "Kings"; Rank.JOKER -> "Jokers"
        Rank.KNIGHT -> "Knights"; Rank.SPECIAL -> "Cards"
        else -> "${r.label}s"
    }

    fun suitName(s: Suit) = when (s) { Suit.SPADES -> "spades"; Suit.HEARTS -> "hearts"; Suit.CLUBS -> "clubs"; Suit.DIAMONDS -> "diamonds"; Suit.STARS -> "stars" }
    fun suitSymbol(s: Suit) = when (s) { Suit.SPADES -> "♠"; Suit.HEARTS -> "♥"; Suit.CLUBS -> "♣"; Suit.DIAMONDS -> "♦"; Suit.STARS -> "★" }
    fun cardName(c: Card) = when {
        c.text != null -> "\u201c${c.text}\u201d"
        else -> plainName(c)
    }

    private fun plainName(c: Card) = when (c.rank) {
        Rank.JOKER -> "joker"
        Rank.SPECIAL -> Decks.name(c.face)
        else -> "${c.rank.label}${suitSymbol(c.suit!!)}"
    }
}
