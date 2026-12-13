// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.Solitaire.Companion.above
import io.github.amruthwo.justcards.core.Solitaire.Companion.red

/**
 * FreeCell, one player. Every card is dealt face up into eight columns. Four free cells ("c0".."c3") each hold any
 * one card; foundations "f0".."f3" build up by suit from the ace; columns "t0".."t7" build down in alternating
 * colours. A run can move between columns if there is room to do it one card at a time through the free cells and
 * empty columns: (free cells + 1) times 2 for each empty column not being moved onto.
 */
object FreeCell : Solitaire {
    override val id = "freecell"
    override val name = "FreeCell"
    override val players = 1..1
    override val blurb = "Solitaire with every card face up: plan ahead with four free cells."
    override val scoreLabel = "home"
    override val guide = listOf(
        GuideSection("Goal", "Move all 52 cards onto the four foundations at the top right, one per suit, from ace to king."),
        GuideSection("Everything shows", "All the cards are dealt face up into eight columns, so almost every deal can be solved with some planning."),
        GuideSection("The columns", "Build columns down in alternating colours: a red 6 goes on a black 7. Any card can go into an empty column."),
        GuideSection("Free cells", "The four cells at the top left each hold one card while you dig for another. They fill up fast, so use them sparingly."),
        GuideSection("Moving runs", "You can move a run of cards in order, as long as you could have moved it one card at a time through the empty cells and columns. More free space means longer runs."),
        GuideSection("Shortcuts", "Tap a card to send it home, onto a column, or into a free cell. When the rest can go home by itself, Finish does it for you."),
    )

    override val columns = (0..7).map { "t$it" }
    override val foundations = (0..3).map { "f$it" }
    val cells = (0..3).map { "c$it" }
    override val topRow = cells.mapIndexed { i, c -> c to i }.toMap() + foundations.mapIndexed { i, f -> f to 4 + i }

    override fun setup(seed: Long, players: List<Player>): GameState {
        val rng = SeededRandom(seed)
        val deck = Decks.standard()
        val order = deck.shuffledWith(rng).map { it.id }
        val zones = mutableListOf<Zone>()
        zones += cells.map { Zone(it, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.STACK) }
        zones += foundations.map { Zone(it, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.STACK) }
        zones += columns.mapIndexed { i, c ->
            Zone(c, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD, cards = order.filterIndexed { k, _ -> k % 8 == i }.map { Placed(it, true) })
        }
        for (p in players) zones += Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id)
        return GameState(0, seed, rng.state, deck.associateBy { it.id }, zones, players, game = id, turn = players.firstOrNull()?.id,
            scores = players.associate { it.id to 0 })
    }

    private fun top(s: GameState, zone: String) = s.zone(zone)?.cards?.lastOrNull()?.let { s.card(it.id) }
    private fun empty(s: GameState, zone: String) = s.zone(zone)?.cards?.isEmpty() == true
    private fun home(s: GameState) = foundations.sumOf { s.zone(it)!!.cards.size }

    /** Whether [cards] (bottom first) are in order: each one lower than the last and the other colour. */
    fun inOrder(cards: List<Card>) = cards.zipWithNext().all { (a, b) -> b.rank.value == a.rank.value - 1 && red(a) != red(b) }

    /** The longest run that can move onto [to]. */
    fun capacity(s: GameState, to: String): Int {
        val cellsFree = cells.count { empty(s, it) }
        val colsFree = columns.count { it != to && empty(s, it) }
        return (cellsFree + 1) shl colsFree
    }

    /** Whether [cards] (bottom first) may go onto [to], counting room for a run. */
    fun fits(s: GameState, cards: List<Card>, to: String): Boolean {
        val first = cards.first()
        val t = top(s, to)
        return when (to) {
            in foundations -> cards.size == 1 && if (t == null) first.rank == Rank.ACE else t.suit == first.suit && first.rank.value == t.rank.value + 1
            in cells -> cards.size == 1 && t == null
            in columns -> inOrder(cards) && cards.size <= capacity(s, to) && (t == null || (red(t) != red(first) && first.rank.value == t.rank.value - 1))
            else -> false
        }
    }

    override fun canLift(s: GameState, card: Int): Boolean {
        val z = s.zoneOf(card) ?: return false
        if (z.id in foundations) return false
        return inOrder(runFrom(s, card).map { s.card(it) })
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
                    z.id in foundations -> Reason("home", "Cards on a foundation stay there.")
                    z.cards.drop(i).map { it.id } != action.cards -> Reason("run", "Move the card together with everything on top of it.")
                    !inOrder(cards) -> Reason("order", "Only a run in order (down, alternating colours) moves together.")
                    action.to !in columns && action.to !in foundations && action.to !in cells -> Reason("where", "Cards go onto a column, a free cell or a foundation.")
                    fits(state, cards, action.to) -> null
                    action.to in cells -> Reason("cell", if (cards.size > 1) "A free cell holds one card." else "That cell is taken.")
                    action.to in foundations -> Reason("home", if (cards.size > 1) "Foundations take one card at a time."
                        else if (empty(state, action.to)) "A foundation starts with an ace." else "Foundations build up by suit: the next card of the same suit.")
                    cards.size > capacity(state, action.to) -> Reason("room", "Not enough free space to move ${cards.size} cards: there's room for ${capacity(state, action.to)}. Empty a cell or a column first.")
                    else -> Reason("column", "Columns build down in alternating colours: ${cardName(cards.first())} needs a ${if (red(cards.first())) "black" else "red"} ${above(cards.first().rank)?.label ?: "card"}.")
                }
            }
            is Action.Choose -> if (action.choice != "finish") GameRules.notInThisGame else if (finished(state) == null) Reason("not_yet", "Not every card can go home by itself yet.") else null
            else -> GameRules.notInThisGame
        }
    }

    /** Plays every card it can home, lowest first; the result if that brings all 52 home, else null. */
    private fun finished(state: GameState): Pair<GameState, List<Int>>? {
        if (state.over || state.turn == null) return null
        var s = state
        val moved = mutableListOf<Int>()
        while (true) {
            val next = (columns + cells).mapNotNull { z -> s.zone(z)!!.cards.lastOrNull()?.id }
                .mapNotNull { id -> foundations.firstOrNull { f -> fits(s, listOf(s.card(id)), f) }?.let { id to it } }
                .minByOrNull { s.card(it.first).rank.value } ?: break
            s = (Engine.apply(s, Action.Move(state.turn, listOf(next.first), next.second), Freestyle) as Outcome.Applied).state
            moved += next.first
        }
        return if (home(s) == 52) s to moved else null
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary>? {
        val (s, moved) = finished(state) ?: return null
        return s.copy(seq = state.seq) to Summary("move", action.by, null, foundations.first(), moved)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        val p = state.players.firstOrNull()?.id
        val h = home(state)
        var s = state.copy(scores = if (p != null) mapOf(p to h) else emptyMap(), turn = p)
        if (h == 52) s = s.copy(over = true, winners = listOfNotNull(p), turn = null)
        else if (stuck(s)) s = s.copy(over = true, winners = emptyList(), turn = null)
        return s
    }

    /** No move at all: every cell is full and no card can go anywhere. */
    fun stuck(s: GameState): Boolean {
        if (cells.any { empty(s, it) } || columns.any { empty(s, it) }) return false
        return (columns + cells).none { z ->
            val id = s.zone(z)!!.cards.lastOrNull()?.id ?: return@none false
            (foundations + columns).any { it != z && fits(s, listOf(s.card(id)), it) }
        }
    }

    override fun autoTarget(s: GameState, card: Int): Action.Move? {
        val p = s.turn ?: return null
        if (!canLift(s, card)) return null
        val run = runFrom(s, card)
        val cards = run.map { s.card(it) }
        val from = s.zoneOf(card)!!.id
        val wholeColumn = from in columns && s.zone(from)!!.cards.size == run.size
        if (run.size == 1) foundations.firstOrNull { fits(s, cards, it) }?.let { return Action.Move(p, run, it) }
        // Already built on the card under it: moving it sideways would only invite a tap that moves it back.
        if (from in columns && Solitaire.settled(s, from, s.zone(from)!!.cards.indexOfFirst { it.id == card }) { u, c -> red(u) != red(c) }) return null
        columns.firstOrNull { it != from && !empty(s, it) && fits(s, cards, it) }?.let { return Action.Move(p, run, it) }
        if (!wholeColumn) columns.firstOrNull { it != from && empty(s, it) && fits(s, cards, it) }?.let { return Action.Move(p, run, it) }
        if (run.size == 1 && from !in cells) cells.firstOrNull { empty(s, it) }?.let { return Action.Move(p, run, it) }
        return null
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.turn != player || finished(state) == null) return emptyList()
        return listOf(Option("Finish", Action.Choose(player, "finish"), primary = true))
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over) return null
        val tops = (columns + cells).mapNotNull { state.zone(it)!!.cards.lastOrNull()?.id }
        for (id in tops) foundations.firstOrNull { fits(state, listOf(state.card(id)), it) }?.let {
            return Hint("${cardName(state.card(id))} can go home to a foundation.", listOf(id))
        }
        // A run (or card) that fits on another column, freeing up what's under it.
        for (c in columns) {
            val z = state.zone(c)!!
            for (i in z.cards.indices) {
                val run = z.cards.drop(i).map { it.id }
                if (!inOrder(run.map { state.card(it) })) continue
                val to = columns.firstOrNull { it != c && !empty(state, it) && fits(state, run.map { r -> state.card(r) }, it) } ?: continue
                return Hint("Move ${cardName(state.card(run.first()))}${if (run.size > 1) " and the cards on it" else ""} onto ${cardName(top(state, to)!!)}.", listOf(run.first()))
            }
        }
        cells.firstNotNullOfOrNull { cell -> top(state, cell)?.let { c -> columns.firstOrNull { fits(state, listOf(c), it) }?.let { c } } }?.let {
            return Hint("${cardName(it)} can come back down from its free cell.", listOf(it.id))
        }
        if (cells.any { empty(state, it) }) {
            // Dig toward the lowest card still buried in a column.
            val want = columns.flatMap { c -> state.zone(c)!!.cards.dropLast(1).map { it.id } }.minByOrNull { state.card(it).rank.value }
            val col = want?.let { state.zoneOf(it)!! }
            if (col != null) return Hint("Use a free cell to dig toward ${cardName(state.card(want))}.", listOf(col.cards.last().id))
        }
        return Hint("Look for a card that fits on another column, or empty a column to make room.")
    }

    override fun status(state: GameState, viewer: String?): String {
        val h = home(state)
        return when {
            state.over && h == 52 -> "Solved! All 52 cards are home."
            state.over -> "No moves left. $h of 52 cards made it home."
            else -> "$h of 52 cards home."
        }
    }
}
