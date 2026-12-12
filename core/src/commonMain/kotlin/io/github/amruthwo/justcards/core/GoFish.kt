// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.name
import io.github.amruthwo.justcards.core.GameRules.plural

/**
 * Go Fish, 2 to 6 players. On your turn, ask another player for a rank you hold. If they have any, they hand them
 * all over and you go again; if not, "go fish": draw from the deck, and if it's the rank you asked for, go again.
 * Four of a kind is a book, laid face up on the table. When a hand runs out, it is refilled from the deck. The game
 * ends when all 13 books are made; most books wins.
 *
 * vars: "last" = what just happened, for everyone's status line; "again" = "1" while the asker keeps the turn.
 */
object GoFish : Game {
    override val id = "go-fish"
    override val name = "Go Fish"
    override val players = 2..6
    override val blurb = "Ask for cards to collect sets of four. Most sets wins."
    override val scoreLabel = "books"
    override val guide = listOf(
        GuideSection("Goal", "Collect the most books. A book is all four cards of one rank, such as four 7s."),
        GuideSection("Setup", "Two or three players get 7 cards each; four or more get 5. The rest is the pond (the deck)."),
        GuideSection("Asking", "On your turn, pick a card from your hand and ask another player for that rank. You can only ask for ranks you already have."),
        GuideSection("Got them?", "If they have any cards of that rank, they must give you all of them, and you ask again."),
        GuideSection("Go fish", "If they have none, you draw a card from the pond. If it's the rank you asked for, show it and go again. Otherwise it's the next player's turn."),
        GuideSection("Books", "When you have all four of a rank, they go face up on the table as a book. If your hand runs out, you draw five new cards."),
        GuideSection("The end", "When all 13 books are made, the player with the most books wins."),
    )

    private const val LAST = "last"
    private const val AGAIN = "again"

    override fun setup(seed: Long, players: List<Player>): GameState {
        var s = GameState.freestyle(seed, players).copy(game = id)
        val n = if (players.size <= 3) 7 else 5
        s = (Engine.apply(s, Action.Deal(players.first().id, GameState.DECK, players.map { GameState.handId(it.id) }, n), Freestyle) as Outcome.Applied).state
        s = s.copy(turn = players.first().id, scores = players.associate { it.id to 0 }, seq = 0)
        for (p in players) s = books(s, p.id)
        return s
    }

    private fun rankOf(v: String?): Rank? = Rank.entries.firstOrNull { it.label == v && it != Rank.JOKER }
    private fun ranksIn(s: GameState, p: String) = s.handOf(p)?.cards?.map { s.card(it.id).rank }.orEmpty()

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (action !is Action.Choose || action.choice != "ask") return Reason("ask_instead", "In Go Fish you ask for cards: pick one of yours and choose who to ask.")
        if (action.by != state.turn) return GameRules.notYourTurn
        val rank = rankOf(action.value) ?: return Reason("bad_rank", "Ask for a rank, such as 7s or Kings.")
        if (rank !in ranksIn(state, action.by)) return Reason("not_held", "You can only ask for a rank you already have.")
        val target = action.target
        if (target == null || target == action.by || state.players.none { it.id == target }) return Reason("bad_target", "Ask another player.")
        if (state.handOf(target)?.cards.isNullOrEmpty()) return Reason("empty_hand", "${name(state, target)} has no cards.")
        return null
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> {
        val rank = rankOf(action.value)!!
        val target = action.target!!
        val me = GameState.handId(action.by)
        val theirs = state.handOf(target)!!
        val matching = theirs.cards.filter { state.card(it.id).rank == rank }
        val who = name(state, action.by)
        val them = name(state, target)
        if (matching.isNotEmpty()) {
            val ids = matching.map { it.id }
            var s = state.withZone(theirs.copy(cards = theirs.cards - matching.toSet()))
            s = s.withZone(s.zone(me)!!.let { it.copy(cards = it.cards + matching.map { p -> p.copy(up = false) }) })
            val n = matching.size
            s = s.withVar(LAST, "$who asked $them for ${plural(rank)} and got ${if (n == 1) "one" else "$n"}.").withVar(AGAIN, "1")
            return s to Summary("move", action.by, theirs.id, me, ids)
        }
        val deck = state.zone(GameState.DECK)!!
        if (deck.cards.isEmpty()) {
            return state.withVar(LAST, "$who asked $them for ${plural(rank)}. Go fish, but the pond is empty.").withVar(AGAIN, null) to Summary("ask", action.by)
        }
        val top = deck.cards.last()
        val wish = state.card(top.id).rank == rank
        var s = state.withZone(deck.copy(cards = deck.cards.dropLast(1)))
        s = s.withZone(s.zone(me)!!.let { it.copy(cards = it.cards + top.copy(up = false)) })
        s = s.withVar(LAST, if (wish) "$who asked $them for ${plural(rank)}, went fishing and caught one!" else "$who asked $them for ${plural(rank)}. Go fish!")
            .withVar(AGAIN, if (wish) "1" else null)
        return s to Summary("draw", action.by, GameState.DECK, me, listOf(top.id))
    }

    /** Lays down any complete books in [p]'s hand. */
    private fun books(state: GameState, p: String): GameState {
        var s = state
        val hand = s.handOf(p) ?: return s
        val full = hand.cards.groupBy { s.card(it.id).rank }.filterValues { it.size == 4 }
        for ((_, four) in full) {
            val h = s.handOf(p)!!
            s = s.withZone(h.copy(cards = h.cards - four.toSet()))
            s = s.withZone(s.zone(GameState.TABLE)!!.let { it.copy(cards = it.cards + four.map { c -> c.copy(up = true) }) })
            s = s.copy(scores = s.scores + (p to (s.scores[p] ?: 0) + 1))
        }
        return s
    }

    /** Refills an empty hand with up to five cards from the deck. */
    private fun refill(state: GameState, p: String): GameState {
        val hand = state.handOf(p) ?: return state
        if (hand.cards.isNotEmpty()) return state
        val deck = state.zone(GameState.DECK)!!
        val n = minOf(5, deck.cards.size)
        if (n == 0) return state
        val taken = deck.cards.takeLast(n)
        return state.withZone(deck.copy(cards = deck.cards.dropLast(n))).withZone(hand.copy(cards = taken.map { it.copy(up = false) }))
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        // Whoever leaves on their turn passes it on.
        if (action is Action.Leave && state.turn != null && state.players.none { it.id == state.turn })
            return state.copy(turn = state.players.firstOrNull()?.id).withVar(AGAIN, null).let { if (it.players.size < 2 && !it.over) it.copy(over = true, turn = null, winners = it.players.map { p -> p.id }) else it }
        if (action !is Action.Choose) return state
        var s = books(state, action.by)
        for (p in s.players) { s = refill(s, p.id); s = books(s, p.id) }
        if (s.scores.values.sum() >= 13 || s.players.all { s.handOf(it.id)?.cards.isNullOrEmpty() } && s.zone(GameState.DECK)!!.cards.isEmpty()) {
            val best = s.scores.values.maxOrNull() ?: 0
            return s.copy(over = true, turn = null, winners = s.players.map { it.id }.filter { (s.scores[it] ?: 0) == best })
        }
        val keep = s.vars[AGAIN] == "1" && !s.handOf(action.by)?.cards.isNullOrEmpty()
        val hasCards = { p: String -> !s.handOf(p)?.cards.isNullOrEmpty() }
        val next = if (keep) action.by else s.nextPlayer(action.by) { !hasCards(it) }
        return s.copy(turn = next).withVar(AGAIN, null)
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.turn != player) return emptyList()
        val hand = state.handOf(player)!!.cards
        val byRank = hand.groupBy { state.card(it.id).rank }
        val others = state.players.filter { it.id != player }
        return byRank.flatMap { (rank, cards) ->
            others.map { o ->
                val empty = state.handOf(o.id)?.cards.isNullOrEmpty()
                Option("Ask ${o.name} for ${plural(rank)}", Action.Choose(player, "ask", rank.label, o.id), !empty,
                    if (empty) "${o.name} has no cards." else null, cards.map { it.id }, primary = !empty)
            }
        }
    }

    override val computers = true

    /** A computer player asks for the rank it holds most of, from whoever has the most cards. */
    override fun bot(state: GameState, player: String): Action? {
        if (state.over || state.turn != player) return null
        val opts = options(state, player).filter { it.enabled }
        if (opts.isEmpty()) return null
        val counts = state.handOf(player)!!.cards.groupingBy { state.card(it.id).rank.label }.eachCount()
        // With the pond empty a wrong guess changes nothing, so work through every ask in turn rather than repeat one.
        if (state.zone(GameState.DECK)!!.cards.isEmpty()) return opts[(state.seq / state.players.size).toInt().mod(opts.size)].action
        return opts.maxBy { o ->
            val a = o.action as Action.Choose
            (counts[a.value] ?: 0) * 100 + (state.handOf(a.target!!)?.cards?.size ?: 0)
        }.action
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.turn != player || state.over) return null
        val hand = state.handOf(player)!!.cards
        val best = hand.groupBy { state.card(it.id).rank }.maxByOrNull { it.value.size } ?: return null
        return Hint("Select a card, then ask someone for that rank. You have ${best.value.size} ${plural(best.key)}: try asking for those.", best.value.map { it.id })
    }

    override fun status(state: GameState, viewer: String?): String {
        val last = state.vars[LAST]?.let { "$it " }.orEmpty()
        if (state.over) {
            val w = state.winners
            return last + when {
                w.size > 1 -> "A tie between ${w.joinToString(" and ") { name(state, it) }}!"
                viewer in w -> "You win with ${state.scores[viewer]} books!"
                else -> "${name(state, w.firstOrNull())} wins with ${state.scores[w.firstOrNull()] ?: 0} books!"
            }
        }
        return last + if (state.turn == viewer) "Your turn: pick a card and ask someone for that rank." else "${name(state, state.turn)}'s turn."
    }
}
