// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name
import io.github.amruthwo.justcards.core.GameRules.plural

/**
 * Old Maid, 2 to 8 players. One queen (clubs) is taken out and the rest dealt. Pairs of the same rank are put down
 * at once. On your turn, draw a card, unseen, from the next player who still has cards; if it pairs, the pair goes
 * down. Players whose cards run out are safe. The last one holding a card, the odd queen, is the Old Maid and loses.
 *
 * vars: "last" = what just happened, "out" = players who are safe, in order.
 */
object OldMaid : Game {
    override val id = "old-maid"
    override val name = "Old Maid"
    override val players = 2..8
    override val fillTo = 3
    override val blurb = "Make pairs and pass the odd queen along. Don't be left holding her."
    override val scoreLabel = "cards"
    override val computers = true
    override val guide = listOf(
        GuideSection("Goal", "Get rid of all your cards by making pairs, and don't be the one left holding the odd queen: the Old Maid."),
        GuideSection("Setup", "The queen of clubs is taken out, so one queen can never be paired. All the other cards are dealt out. Any pairs you're dealt (two cards of the same rank) go down at once."),
        GuideSection("Your turn", "Draw one card, without looking, from the next player who still has cards: tap a number to choose which. If it makes a pair, the pair goes down."),
        GuideSection("Hiding the queen", "Holding the Old Maid? Drag your cards around to move her somewhere else. The other players only see the backs."),
        GuideSection("The end", "When your cards run out, you're safe. The last player holding a card has the Old Maid and loses."),
    )

    private const val LAST = "last"
    private const val OUT = "out"
    const val PICK = "pick"

    override fun setup(seed: Long, players: List<Player>): GameState {
        val all = Decks.standard(0).filterNot { it.rank == Rank.QUEEN && it.suit == Suit.CLUBS }
        var s = GameState.freestyle(seed, players, cards = all).copy(game = id)
        val deck = s.zone(GameState.DECK)!!.cards.reversed()
        s = s.withZone(s.zone(GameState.DECK)!!.copy(cards = emptyList()))
        for ((i, p) in players.withIndex()) {
            val h = s.handOf(p.id)!!
            s = s.withZone(h.copy(cards = deck.filterIndexed { k, _ -> k % players.size == i }))
        }
        for (p in players) s = pairOff(s, p.id).first
        s = s.copy(turn = players.first().id, seq = 0)
        return settle(s.copy(turn = if (hand(s, players.first().id).isEmpty()) next(s, players.first().id) else players.first().id))
    }

    private fun hand(s: GameState, p: String) = s.handOf(p)?.cards.orEmpty()
    private fun out(s: GameState) = s.vars[OUT]?.split(",")?.filter { it.isNotEmpty() }.orEmpty()

    /** Puts [p]'s pairs on the discard pile, face up; answers the ranks paired. */
    private fun pairOff(s: GameState, p: String): Pair<GameState, List<Rank>> {
        val h = s.handOf(p)!!
        val keep = mutableListOf<Placed>()
        val down = mutableListOf<Placed>()
        val ranks = mutableListOf<Rank>()
        for ((rank, cards) in h.cards.groupBy { s.card(it.id).rank }) {
            val pairs = cards.size / 2 * 2
            down += cards.take(pairs).map { it.copy(up = true) }
            keep += cards.drop(pairs)
            if (pairs > 0) ranks += rank
        }
        val order = h.cards.map { it.id }
        val d = s.zone(GameState.DISCARD)!!
        return s.withZone(h.copy(cards = keep.sortedBy { order.indexOf(it.id) })).withZone(d.copy(cards = d.cards + down)) to ranks
    }

    /** The next player after [p] who still has cards. */
    private fun next(s: GameState, p: String): String? = s.nextPlayer(p) { hand(s, it).isEmpty() }?.takeIf { it != p }

    /** Who [p] draws from: the next player who still has cards. */
    fun source(s: GameState, p: String): String? = next(s, p)

    /** Notes who is safe, and ends the game when one player is left with cards. */
    private fun settle(s0: GameState): GameState {
        var s = s0
        val safe = out(s).toMutableList()
        for (p in s.players) if (hand(s, p.id).isEmpty() && p.id !in safe) safe += p.id
        s = s.withVar(OUT, safe.joinToString(",")).copy(scores = s.players.associate { it.id to hand(s, it.id).size })
        val holding = s.players.filter { hand(s, it.id).isNotEmpty() }
        if (holding.size <= 1) {
            val loser = holding.firstOrNull()?.id
            return s.copy(over = true, turn = null, winners = s.players.map { it.id }.filter { it != loser },
                vars = s.vars + (LAST to ((s.vars[LAST]?.let { "$it " } ?: "") + (loser?.let { "${name(s, it)} is left with the Old Maid." } ?: ""))))
        }
        if (s.turn == null || hand(s, s.turn!!).isEmpty()) s = s.copy(turn = s.turn?.let { next(s, it) } ?: holding.first().id)
        return s
    }

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (action !is Action.Choose || action.choice != PICK) return Reason("pick", "Draw a card from ${name(state, source(state, action.by))}: tap a number.")
        if (action.by != state.turn) return GameRules.notYourTurn
        val from = source(state, action.by) ?: return Reason("nobody", "Nobody has cards to draw from.")
        val i = action.value?.toIntOrNull()
        if (i == null || i !in hand(state, from).indices) return Reason("bad_pick", "Pick a card from 1 to ${hand(state, from).size}.")
        return null
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> {
        val from = source(state, action.by)!!
        val fh = state.handOf(from)!!
        val card = fh.cards[action.value!!.toInt()]
        val mh = state.handOf(action.by)!!
        var s = state.withZone(fh.copy(cards = fh.cards.filterIndexed { i, _ -> i != action.value.toInt() }))
            .withZone(mh.copy(cards = mh.cards + card.copy(up = false)))
        val (paired, ranks) = pairOff(s, action.by)
        s = paired
        val c = s.card(card.id)
        val words = if (ranks.isNotEmpty()) "${name(s, action.by)} drew from ${name(s, from)} and paired ${plural(ranks.first()).lowercase()}."
            else "${name(s, action.by)} drew a card from ${name(s, from)}."
        s = s.withVar(LAST, words).copy(turn = next(s, action.by) ?: action.by)
        s = settle(s)
        return s to Summary("move", action.by, GameState.handId(from), GameState.handId(action.by), listOf(c.id))
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState =
        if (action is Action.Leave) settle(state.copy(turn = if (state.turn == action.player) state.players.firstOrNull()?.id else state.turn)) else state

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.turn != player) return emptyList()
        val from = source(state, player) ?: return emptyList()
        val n = hand(state, from).size
        val pick = botPick(state, player)
        return (0 until n).map { Option("${it + 1}", Action.Choose(player, PICK, "$it"), primary = it == pick) }
    }

    /** Any card: a computer can't see which is which. A number from the table's state, so it's the same each replay. */
    private fun botPick(s: GameState, p: String): Int {
        val n = source(s, p)?.let { hand(s, it).size } ?: return 0
        return SeededRandom(s.seed * 31 + s.seq * 7919L + s.rng).nextInt(n)
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.over) return null
        if (state.turn == player) return Action.Choose(player, PICK, botPick(state, player).toString())
        return null
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over) return null
        val queen = hand(state, player).firstOrNull { state.card(it.id).rank == Rank.QUEEN }
        if (state.turn != player) return queen?.let { Hint("You have the Old Maid, ${cardName(state.card(it.id))}. Drag it somewhere new so it's hard to find.", listOf(it.id)) }
        return Hint("Any card is a guess: tap a number to draw from ${name(state, source(state, player))}.")
    }

    override fun badges(state: GameState): Map<String, String> = out(state).associateWith { "safe" }

    override fun status(state: GameState, viewer: String?): String {
        val last = state.vars[LAST]?.let { "$it " }.orEmpty()
        if (state.over) return last + if (viewer != null && viewer in state.winners) "You're safe!" else if (viewer != null && state.players.any { it.id == viewer }) "You lose." else ""
        return if (state.turn == viewer) "${last}Your turn: draw a card from ${name(state, source(state, viewer!!))}." else "$last${name(state, state.turn)} draws next."
    }
}
