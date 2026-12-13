// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName

/**
 * Spider, one suit (eight sets of spades, 104 cards), one player. Ten columns "t0".."t9" (54 cards, only the top of
 * each face up); the other 50 wait in the stock, which deals one card face up onto every column. Any card goes on
 * one rank higher; a run moves together only if it is all one suit and in order. A complete king-to-ace run of one
 * suit leaves for a foundation ("f0".."f7") by itself. Eight runs win.
 */
object Spider : Solitaire {
    override val id = "spider"
    override val name = "Spider"
    override val players = 1..1
    override val blurb = "Two decks, ten columns: build runs from king down to ace to clear them away."
    override val scoreLabel = "runs"
    override val guide = listOf(
        GuideSection("Goal", "Clear all 104 cards by building eight runs from king down to ace. This is the one-suit game: every card is a spade."),
        GuideSection("The columns", "Ten columns are dealt with only the top card face up. Put any card on one rank higher: a 6 goes on a 7."),
        GuideSection("Moving runs", "Cards in order, from one rank down to the next, move together. Any card, or run, can go into an empty column."),
        GuideSection("Clearing a run", "When a column ends in a full run from king down to ace, it leaves the table by itself."),
        GuideSection("The stock", "Tap the stock at the top left to deal one card onto every column. Every column must have a card first."),
        GuideSection("Shortcuts", "Tap a card to move it, with the cards on it, to the best place it fits."),
    )

    override val columns = (0..9).map { "t$it" }
    override val foundations = (0..7).map { "f$it" }
    override val topRow = mapOf(GameState.DECK to 0) + foundations.mapIndexed { i, f -> f to 2 + i }

    override fun setup(seed: Long, players: List<Player>): GameState {
        val rng = SeededRandom(seed)
        val deck = (0 until 104).map { Card(it, Rank.entries[it % 13], Suit.SPADES) }
        val order = deck.shuffledWith(rng).map { it.id }.toMutableList()
        val zones = mutableListOf<Zone>()
        val cols = columns.mapIndexed { i, c ->
            val n = if (i < 4) 6 else 5
            Zone(c, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD, cards = (0 until n).map { k -> Placed(order.removeAt(order.lastIndex), k == n - 1) })
        }
        zones += Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = order.map { Placed(it, false) })
        zones += foundations.map { Zone(it, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.STACK) }
        zones += cols
        for (p in players) zones += Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id)
        return GameState(0, seed, rng.state, deck.associateBy { it.id }, zones, players, game = id, turn = players.firstOrNull()?.id,
            scores = players.associate { it.id to 0 })
    }

    private fun empty(s: GameState, zone: String) = s.zone(zone)?.cards?.isEmpty() == true
    private fun runs(s: GameState) = foundations.count { !empty(s, it) }

    /** Whether [cards] (bottom first) are one suit and in order, each one rank lower. */
    fun inOrder(cards: List<Card>) = cards.zipWithNext().all { (a, b) -> b.suit == a.suit && b.rank.value == a.rank.value - 1 }

    fun fits(s: GameState, cards: List<Card>, to: String): Boolean {
        if (to !in columns || !inOrder(cards)) return false
        val z = s.zone(to) ?: return false
        val top = z.cards.lastOrNull() ?: return true
        return top.up && s.card(top.id).rank.value == cards.first().rank.value + 1
    }

    override fun canLift(s: GameState, card: Int): Boolean {
        val z = s.zoneOf(card) ?: return false
        if (z.id !in columns) return false
        val i = z.cards.indexOfFirst { it.id == card }
        return z.cards[i].up && inOrder(runFrom(s, card).map { s.card(it) })
    }

    override fun stockTap(s: GameState, player: String): Action = Action.Choose(player, "deal")

    private fun cantDeal(s: GameState): Reason? = when {
        empty(s, GameState.DECK) -> Reason("empty", "The stock is empty.")
        columns.any { empty(s, it) } -> Reason("gap", "Put a card in every empty column before dealing.")
        else -> null
    }

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (state.players.isNotEmpty() && action.by != state.turn) return Reason("solo", "This is ${GameRules.name(state, state.turn)}'s solitaire game.")
        return when (action) {
            is Action.Move -> {
                val z = state.zoneOf(action.cards.first()) ?: return Reasons.cardMissing
                val i = z.cards.indexOfFirst { it.id == action.cards.first() }
                val cards = action.cards.map { state.card(it) }
                when {
                    z.id !in columns -> Reason("stays", "Those cards stay where they are.")
                    !z.cards[i].up -> Reason("face_down", "That card is face down.")
                    z.cards.drop(i).map { it.id } != action.cards -> Reason("run", "Move the card together with everything on top of it.")
                    !inOrder(cards) -> Reason("order", "Only cards in order, one rank apart, move together.")
                    action.to !in columns -> Reason("where", "Cards go onto a column. Full runs clear away by themselves.")
                    fits(state, cards, action.to) -> null
                    else -> Reason("column", "${cardName(cards.first())} goes on a ${Solitaire.above(cards.first().rank)?.label ?: "higher card"}, or into an empty column.")
                }
            }
            is Action.Choose -> if (action.choice == "deal") cantDeal(state) else GameRules.notInThisGame
            else -> GameRules.notInThisGame
        }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary>? {
        if (action.choice != "deal") return null
        var s = state
        val stock = s.zone(GameState.DECK)!!
        val dealt = stock.cards.takeLast(columns.size).reversed()
        s = s.withZone(stock.copy(cards = stock.cards.dropLast(dealt.size)))
        columns.zip(dealt).forEach { (c, p) -> val z = s.zone(c)!!; s = s.withZone(z.copy(cards = z.cards + p.copy(up = true))) }
        return s to Summary("deal", action.by, GameState.DECK, columns.first(), dealt.map { it.id })
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        var s = state
        // Full runs clear away (one at a time, then whatever that uncovers is turned over).
        while (true) {
            s = Solitaire.turnUp(s, columns)
            val c = columns.firstOrNull { c ->
                val z = s.zone(c)!!.cards
                z.size >= 13 && z.takeLast(13).all { it.up } && s.card(z.last().id).rank == Rank.ACE && inOrder(z.takeLast(13).map { s.card(it.id) })
            } ?: break
            val z = s.zone(c)!!
            val f = s.zone(foundations.first { empty(s, it) })!!
            s = s.withZone(z.copy(cards = z.cards.dropLast(13))).withZone(f.copy(cards = z.cards.takeLast(13).reversed()))
        }
        val p = s.players.firstOrNull()?.id
        val r = runs(s)
        s = s.copy(scores = if (p != null) mapOf(p to r) else emptyMap(), turn = p)
        if (r == 8) s = s.copy(over = true, winners = listOfNotNull(p), turn = null)
        else if (stuck(s)) s = s.copy(over = true, winners = emptyList(), turn = null)
        return s
    }

    /** Moves worth making: not a whole column into an empty one, and not breaking a run that's already joined. */
    private fun useful(s: GameState): List<Action.Move> {
        val p = s.turn ?: s.players.firstOrNull()?.id ?: return emptyList()
        return buildList {
            for (c in columns) {
                val z = s.zone(c)!!
                for (i in z.cards.indices) {
                    if (!z.cards[i].up) continue
                    val run = z.cards.drop(i).map { it.id }
                    val cards = run.map { s.card(it) }
                    if (!inOrder(cards)) continue
                    val below = z.cards.getOrNull(i - 1)?.takeIf { it.up }?.let { s.card(it.id) }
                    val joined = below != null && below.suit == cards.first().suit && below.rank.value == cards.first().rank.value + 1
                    for (to in columns) {
                        if (to == c || !fits(s, cards, to)) continue
                        if (empty(s, to) && i == 0) continue
                        if (joined) continue
                        add(Action.Move(p, run, to))
                    }
                }
            }
        }
    }

    /** Nothing left in the stock and no useful move. */
    fun stuck(s: GameState) = empty(s, GameState.DECK) && useful(s).isEmpty()

    override fun autoTarget(s: GameState, card: Int): Action.Move? {
        val p = s.turn ?: return null
        if (!canLift(s, card)) return null
        val run = runFrom(s, card)
        val cards = run.map { s.card(it) }
        val from = s.zoneOf(card)!!
        val wholeColumn = from.cards.size == run.size
        fun rank(t: String): Int {
            val top = s.zone(t)!!.cards.lastOrNull()?.let { s.card(it.id) }
            return when { top == null -> 2; top.suit == cards.first().suit -> 0; else -> 1 }
        }
        // Where the run sits now: built on a card of its suit (0) or another suit (1); a tap only moves it somewhere
        // better, so two taps never send it back and forth between two columns.
        val i = from.cards.indexOfFirst { it.id == card }
        val now = when {
            !Solitaire.settled(s, from.id, i) { _, _ -> true } -> 3
            s.card(from.cards[i - 1].id).suit == cards.first().suit -> 0
            else -> 1
        }
        val targets = columns.filter { it != from.id && fits(s, cards, it) && !(wholeColumn && empty(s, it)) && rank(it) < now }
        return targets.sortedBy { rank(it) }.firstOrNull()?.let { Action.Move(p, run, it) }
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.turn != player) return emptyList()
        val why = cantDeal(state)
        val left = state.zone(GameState.DECK)!!.cards.size / columns.size
        return listOf(Option(if (left > 0) "Deal a row ($left left)" else "Deal a row", Action.Choose(player, "deal"), why == null, why?.message, primary = why == null && useful(state).isEmpty()))
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over) return null
        val moves = useful(state)
        fun score(m: Action.Move): Int {
            val from = state.zoneOf(m.cards.first())!!
            val i = from.cards.indexOfFirst { it.id == m.cards.first() }
            val top = state.zone(m.to)!!.cards.lastOrNull()?.let { state.card(it.id) }
            var k = 0
            if (top != null && top.suit == state.card(m.cards.first()).suit) k += 4
            if (i > 0 && !from.cards[i - 1].up) k += 3
            if (i == 0) k += 2
            if (top == null) k -= 3
            return k
        }
        val best = moves.maxByOrNull { score(it) }
        if (best != null && score(best) >= 0) {
            val c = state.card(best.cards.first())
            val top = state.zone(best.to)!!.cards.lastOrNull()?.let { state.card(it.id) }
            return Hint("Move ${cardName(c)}${if (best.cards.size > 1) " and the cards on it" else ""} ${if (top == null) "into the empty column" else "onto ${cardName(top)}"}.", listOf(best.cards.first()))
        }
        if (cantDeal(state) == null) return Hint("No good moves showing. Tap the stock to deal a new row.")
        if (columns.any { empty(state, it) }) return Hint("Fill the empty column, then deal from the stock.")
        return best?.let { Hint("Try moving ${cardName(state.card(it.cards.first()))}.", listOf(it.cards.first())) }
    }

    override fun status(state: GameState, viewer: String?): String {
        val r = runs(state)
        return when {
            state.over && r == 8 -> "Solved! All eight runs are complete."
            state.over -> "No moves left. $r of 8 runs complete."
            else -> "$r of 8 runs complete."
        }
    }
}
