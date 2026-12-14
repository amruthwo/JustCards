// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name

/**
 * Cheat (also called I Doubt It), 3 to 8 players. The whole deck is dealt. Players take turns putting 1 to 4 cards
 * face down on the pile, saying they're the rank whose turn it is: aces, then twos, threes and so on up to kings and
 * round again. They may be lying. Until the next player plays, anyone else may call "Cheat!": the cards are turned
 * over, and if they weren't all that rank the player who laid them takes the whole pile; if they were, the caller
 * takes it. The first player out of cards (and not caught) wins.
 *
 * vars: "rank" = the rank to play now (its label), "claim" = "<player>:<count>:<rank>" for the cards just laid
 * (they can be challenged until the next player lays theirs), "last" = what the last challenge showed, "out" = a
 * player whose last cards are waiting to be challenged.
 */
object Cheat : Game {
    override val id = "cheat"
    override val name = "Cheat"
    override val players = 3..8
    override val fillTo = 4
    override val blurb = "Lay cards face down and say what they are. Lie if you must, and call out the liars."
    override val scoreLabel = "cards"
    override val computers = true
    override val guide = listOf(
        GuideSection("Goal", "Be the first to get rid of all your cards. Also known as I Doubt It."),
        GuideSection("Your turn", "The ranks go in order: aces, then twos, threes and so on up to kings, then aces again. On your turn, put 1 to 4 cards face down on the pile and say they're the rank whose turn it is. They don't have to be."),
        GuideSection("Calling Cheat", "After someone lays their cards, anyone else may tap Cheat! before the next player lays theirs. The cards are turned over. If any of them isn't the rank that was said, the player who laid them picks up the whole pile. If they were all honest, the one who called picks it up."),
        GuideSection("Winning", "The first player to lay their last cards without being caught wins. If you go out on a lie and someone calls it, you pick up the pile instead."),
    )

    private const val RANK = "rank"
    private const val CLAIM = "claim"
    private const val LAST = "last"
    private const val PILE_COUNT = "pile"

    private val order = Rank.standard

    override fun setup(seed: Long, players: List<Player>): GameState {
        var s = GameState.freestyle(seed, players).copy(game = id)
        val deck = s.zone(GameState.DECK)!!.cards.reversed()
        // Deal it all out, one at a time from the first player.
        s = s.withZone(s.zone(GameState.DECK)!!.copy(cards = emptyList()))
        for (p in players.indices) {
            val h = s.handOf(players[p].id)!!
            val mine = deck.filterIndexed { i, _ -> i % players.size == p }.map { it.copy(up = false) }
            s = s.withZone(h.copy(cards = mine.sortedBy { order.indexOf(s.card(it.id).rank) }))
        }
        return counted(s.copy(turn = players.first().id, vars = mapOf(RANK to order.first().label), seq = 0))
    }

    private fun rankNow(s: GameState): Rank = order.first { it.label == s.vars[RANK] }
    private fun word(r: Rank, n: Int = 2) = if (n == 1) when (r) { Rank.ACE -> "ace"; Rank.JACK -> "jack"; Rank.QUEEN -> "queen"; Rank.KING -> "king"; else -> r.label }
        else GameRules.plural(r).lowercase()

    private data class Claim(val by: String, val count: Int, val rank: Rank)
    private fun claim(s: GameState): Claim? = s.vars[CLAIM]?.split(":")?.let { (p, n, r) -> Claim(p, n.toInt(), order.first { it.label == r }) }

    private fun counted(s: GameState) = s.copy(scores = s.players.associate { it.id to (s.handOf(it.id)?.cards?.size ?: 0) })

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (state.players.none { it.id == action.by }) return GameRules.notInThisGame
        return when (action) {
            is Action.Choose -> when (action.choice) {
                "cheat" -> {
                    val c = claim(state) ?: return Reason("nothing", "Nobody has laid any cards to doubt.")
                    if (c.by == action.by) Reason("own", "You can't call your own cards.") else null
                }
                else -> GameRules.notInThisGame
            }
            is Action.Move -> when {
                action.by != state.turn -> GameRules.notYourTurn
                action.to != GameState.DISCARD -> Reason("pile", "Lay your cards on the pile.")
                action.cards.size !in 1..4 -> Reason("count", "Lay 1 to 4 cards.")
                action.cards.any { state.zoneOf(it)?.id != GameState.handId(action.by) } -> Reason("not_yours", "Lay cards from your hand.")
                else -> null
            }
            else -> GameRules.notInThisGame
        }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> {
        val c = claim(state)!!
        val pile = state.zone(GameState.DISCARD)!!
        val laid = pile.cards.takeLast(c.count).map { state.card(it.id) }
        val lied = laid.any { it.rank != c.rank }
        val loser = if (lied) c.by else action.by
        val shown = laid.joinToString(" ") { cardName(it) }
        val words = if (lied) "Caught! ${name(state, c.by)}'s cards were $shown. ${name(state, c.by)} picks up the pile."
            else "Honest! ${name(state, c.by)}'s cards were $shown. ${name(state, action.by)} picks up the pile."
        val hand = state.handOf(loser)!!
        var s = state.withZone(pile.copy(cards = emptyList()))
            .withZone(hand.copy(cards = (hand.cards + pile.cards.map { it.copy(up = false) }).sortedBy { order.indexOf(state.card(it.id).rank) }))
            .withVar(CLAIM, null).withVar(LAST, words)
        // Someone who went out honestly wins once the call fails.
        if (!lied && state.handOf(c.by)!!.cards.isEmpty()) s = s.copy(over = true, winners = listOf(c.by), turn = null)
        return counted(s) to Summary("cheat", action.by, GameState.DISCARD, GameState.handId(loser), pile.cards.map { it.id })
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        if (action is Action.Leave) {
            val s = if (state.turn == action.player || state.players.none { it.id == state.turn }) state.copy(turn = state.players.firstOrNull()?.id) else state
            return counted(if (s.players.size < 2) s.copy(over = true, winners = s.players.map { it.id }, turn = null) else s)
        }
        if (action !is Action.Move) return state
        var s = state
        // The previous claim can't be doubted any more; if it was someone's last cards, they've won.
        claim(s)?.let { prev -> if (s.handOf(prev.by)?.cards?.isEmpty() == true) return counted(s.copy(over = true, winners = listOf(prev.by), turn = null)) }
        val pile = s.zone(GameState.DISCARD)!!
        s = s.withZone(pile.copy(cards = pile.cards.map { it.copy(up = false) }))
        val r = rankNow(s)
        val next = order[(order.indexOf(r) + 1) % order.size]
        s = s.withVar(CLAIM, "${action.by}:${action.cards.size}:${r.label}").withVar(RANK, next.label).withVar(LAST, null)
            .copy(turn = s.nextPlayer(action.by))
        return counted(s)
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.players.none { it.id == player }) return emptyList()
        val out = mutableListOf<Option>()
        val c = claim(state)
        if (c != null && c.by != player) out += Option("Cheat!", Action.Choose(player, "cheat"), primary = doubt(state, player) > 0.5)
        if (state.turn == player) {
            val r = rankNow(state)
            val hand = state.handOf(player)!!.cards.map { it.id }
            val honest = hand.filter { state.card(it).rank == r }
            out += Option("Lay as ${word(r)}", Action.Move(player, emptyList(), GameState.DISCARD, up = false), cards = hand, primary = true, selection = true)
            if (honest.isNotEmpty()) out += Option("Lay my ${word(r, honest.size)}", Action.Move(player, honest, GameState.DISCARD, up = false), cards = honest)
        }
        return out
    }

    /** How sure [p] can be that the last claim is a lie, from their own hand and the claim's size. */
    private fun doubt(s: GameState, p: String): Double {
        val c = claim(s) ?: return 0.0
        val mine = s.handOf(p)!!.cards.count { s.card(it.id).rank == c.rank }
        return when {
            mine + c.count > 4 -> 1.0
            s.handOf(c.by)!!.cards.isEmpty() -> 0.8 // going out: worth a look
            else -> (mine + c.count - 1) * 0.22 + (c.count - 1) * 0.1
        }
    }

    /** Computer players: lay the true cards if they have them, else one or two of their least useful; doubt the impossible. */
    override fun bot(state: GameState, player: String): Action? {
        if (state.over) return null
        val c = claim(state)
        if (c != null && c.by != player) {
            val d = doubt(state, player)
            // A little randomness from the table, so computers don't all call at once.
            val roll = SeededRandom(state.seed + state.seq * 7919L + player.hashCode()).nextInt(1000) / 1000.0
            if (d >= 1.0 || (d > 0.45 && roll < d - 0.2)) return Action.Choose(player, "cheat")
        }
        if (state.turn != player) return null
        val r = rankNow(state)
        val hand = state.handOf(player)!!.cards.map { state.card(it.id) }
        val honest = hand.filter { it.rank == r }
        if (honest.isNotEmpty()) return Action.Move(player, honest.map { it.id }, GameState.DISCARD, up = false)
        // Bluff with the cards it needs least soon: ranks furthest from coming round again.
        val far = hand.sortedByDescending { (order.indexOf(it.rank) - order.indexOf(r)).mod(order.size) }
        val n = if (hand.size > 6 && (state.seq % 3 == 0L)) 2 else 1
        return Action.Move(player, far.take(n).map { it.id }, GameState.DISCARD, up = false)
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over) return null
        val c = claim(state)
        if (c != null && c.by != player && doubt(state, player) >= 1.0) {
            val mine = state.handOf(player)!!.cards.count { state.card(it.id).rank == c.rank }
            return Hint("You hold $mine ${word(c.rank, mine)} yourself, so ${name(state, c.by)} can't have ${c.count}. Call Cheat!")
        }
        if (state.turn != player) return null
        val r = rankNow(state)
        val honest = state.handOf(player)!!.cards.map { state.card(it.id) }.filter { it.rank == r }
        return if (honest.isNotEmpty()) Hint("You have ${honest.size} ${word(r, honest.size)}: lay them honestly.", honest.map { it.id })
        else Hint("You have no ${word(r)}. Bluff with a card you won't need soon, and keep a straight face.")
    }

    override fun badges(state: GameState): Map<String, String> =
        state.players.mapNotNull { p -> if (!state.over && state.handOf(p.id)?.cards?.size == 1) p.id to "1 card!" else null }.toMap()

    override fun status(state: GameState, viewer: String?): String {
        if (state.over) return (state.vars[LAST]?.let { "$it " } ?: "") + if (viewer in state.winners) "You win!" else "${name(state, state.winners.firstOrNull())} wins!"
        val last = state.vars[LAST]?.let { "$it " }.orEmpty()
        val c = claim(state)?.let { "${if (it.by == viewer) "You" else name(state, it.by)} laid ${it.count} ${word(it.rank, it.count)}. " }.orEmpty()
        val r = rankNow(state)
        val pile = state.zone(GameState.DISCARD)!!.cards.size
        return if (state.turn == viewer) "$last${c}Your turn: lay ${word(r)}. Pile: $pile." else "$last$c${name(state, state.turn)} lays ${word(r)} next. Pile: $pile."
    }
}
