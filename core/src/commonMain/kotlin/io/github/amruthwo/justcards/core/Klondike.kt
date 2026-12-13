// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName

/**
 * Klondike solitaire, one player, turning one card at a time with unlimited passes through the stock.
 * Zones: the stock is [GameState.DECK], the waste is [GameState.DISCARD], tableau columns "t0".."t6" and
 * foundations "f0".."f3" are table zones (so clients that don't know Klondike still show every card).
 * Moving cards between columns names the moved run bottom card first.
 */
object Klondike : Solitaire {
    override val id = "klondike"
    override val name = "Klondike"
    override val players = 1..1
    override val blurb = "The classic solitaire: build four suits up from the aces."
    override val scoreLabel = "home"
    override val guide = listOf(
        GuideSection("Goal", "Move all 52 cards onto the four foundations at the top right, one per suit, in order from ace to king."),
        GuideSection("The columns", "Seven columns are dealt with only the top card face up. Build them down in alternating colours: a red 6 goes on a black 7."),
        GuideSection("Moving runs", "You can move a face-up card together with everything on top of it. When a face-down card is uncovered, it turns over."),
        GuideSection("Empty columns", "Only a king, or a run starting with a king, can go into an empty column."),
        GuideSection("The stock", "Tap the stock at the top left to turn up one card. When it runs out, tap again to turn the waste back over. There is no limit."),
        GuideSection("Shortcuts", "Tap a card to send it home to a foundation, or to the best column it fits. When every card is face up, Finish plays the rest for you."),
    )

    override val columns = (0..6).map { "t$it" }
    override val foundations = (0..3).map { "f$it" }
    override val topRow = mapOf(GameState.DECK to 0, GameState.DISCARD to 1) + foundations.mapIndexed { i, f -> f to 3 + i }

    override fun stockTap(s: GameState, player: String): Action = Action.Choose(player, "turn")

    override fun canLift(s: GameState, card: Int): Boolean {
        val z = s.zoneOf(card) ?: return false
        val i = z.cards.indexOfFirst { it.id == card }
        return z.cards[i].up && z.id != GameState.DECK && (z.id in columns || i == z.cards.lastIndex)
    }

    override fun setup(seed: Long, players: List<Player>): GameState {
        val rng = SeededRandom(seed)
        val deck = Decks.standard()
        val order = deck.shuffledWith(rng).map { it.id }.toMutableList()
        val zones = mutableListOf<Zone>()
        val cols = columns.mapIndexed { i, id ->
            val cards = (0..i).map { k -> Placed(order.removeAt(order.lastIndex), k == i) }
            Zone(id, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD, cards = cards)
        }
        zones += Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = order.map { Placed(it, false) })
        zones += Zone(GameState.DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK)
        zones += foundations.map { Zone(it, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.STACK) }
        zones += cols
        for (p in players) zones += Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id)
        return GameState(0, seed, rng.state, deck.associateBy { it.id }, zones, players, game = id, turn = players.firstOrNull()?.id,
            scores = players.associate { it.id to 0 })
    }

    private fun red(c: Card) = c.suit == Suit.HEARTS || c.suit == Suit.DIAMONDS

    /** Whether [cards] (bottom first) may go onto [to]. */
    fun fits(s: GameState, cards: List<Card>, to: String): Boolean {
        val z = s.zone(to) ?: return false
        val first = cards.first()
        val top = z.cards.lastOrNull()?.let { s.card(it.id) }
        return when (to) {
            in foundations -> cards.size == 1 && if (top == null) first.rank == Rank.ACE else top.suit == first.suit && first.rank.value == top.rank.value + 1
            in columns -> if (top == null) first.rank == Rank.KING else z.cards.last().up && red(top) != red(first) && first.rank.value == top.rank.value - 1
            else -> false
        }
    }

    private fun movable(s: GameState, ids: List<Int>): Reason? {
        val z = s.zoneOf(ids.first()) ?: return Reasons.cardMissing
        val i = z.cards.indexOfFirst { it.id == ids.first() }
        if (!z.cards[i].up) return Reason("face_down", "That card is face down.")
        if (z.id == GameState.DECK) return Reason("stock", "Tap the stock to turn a card over.")
        if (z.id !in columns && i != z.cards.lastIndex) return Reason("not_top", "Only the top card of that pile can move.")
        if (z.cards.drop(i).map { it.id } != ids) return Reason("run", "Move the card together with everything on top of it.")
        return null
    }

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (state.players.isNotEmpty() && action.by != state.turn) return Reason("solo", "This is ${GameRules.name(state, state.turn)}'s solitaire game.")
        return when (action) {
            is Action.Move -> movable(state, action.cards) ?: run {
                val cards = action.cards.map { state.card(it) }
                when {
                    action.to !in columns && action.to !in foundations -> Reason("where", "Cards go onto a column or a foundation.")
                    action.to in foundations && cards.size > 1 -> Reason("one_home", "Foundations take one card at a time.")
                    fits(state, cards, action.to) -> null
                    action.to in foundations -> Reason("home", if (state.zone(action.to)!!.cards.isEmpty()) "A foundation starts with an ace." else "Foundations build up by suit: the next card of the same suit.")
                    state.zone(action.to)!!.cards.isEmpty() -> Reason("king", "Only a king can go into an empty column.")
                    else -> Reason("column", "Columns build down in alternating colours: a ${cardName(cards.first())} needs a ${if (red(cards.first())) "black" else "red"} ${Rank.standard.firstOrNull { it.value == cards.first().rank.value + 1 }?.label ?: "card"}.")
                }
            }
            is Action.Draw, is Action.Flip -> Reason("stock", "Tap the stock to turn a card over.")
            is Action.Choose -> when (action.choice) {
                "turn" -> if (state.zone(GameState.DECK)!!.cards.isEmpty() && state.zone(GameState.DISCARD)!!.cards.isEmpty()) Reason("empty", "The stock and the waste are both empty.") else null
                "finish" -> if (!canFinish(state)) Reason("not_yet", "Turn every card face up first.") else null
                else -> GameRules.notInThisGame
            }
            else -> GameRules.notInThisGame
        }
    }

    private fun canFinish(s: GameState) = s.zone(GameState.DECK)!!.cards.isEmpty() && s.zone(GameState.DISCARD)!!.cards.isEmpty() &&
        columns.all { c -> s.zone(c)!!.cards.all { it.up } } && !s.over

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> = when (action.choice) {
        "turn" -> {
            val stock = state.zone(GameState.DECK)!!
            val waste = state.zone(GameState.DISCARD)!!
            if (stock.cards.isEmpty()) {
                val back = waste.cards.reversed().map { it.copy(up = false) }
                state.withZone(stock.copy(cards = back)).withZone(waste.copy(cards = emptyList())) to Summary("move", action.by, waste.id, stock.id, back.map { it.id })
            } else {
                val top = stock.cards.last()
                state.withZone(stock.copy(cards = stock.cards.dropLast(1))).withZone(waste.copy(cards = waste.cards + top.copy(up = true))) to
                    Summary("draw", action.by, stock.id, waste.id, listOf(top.id))
            }
        }
        else -> {
            // Finish: play every remaining card home, lowest first.
            var s = state
            val moved = mutableListOf<Int>()
            while (true) {
                val next = columns.mapNotNull { c -> s.zone(c)!!.cards.lastOrNull()?.id }
                    .mapNotNull { id -> foundations.firstOrNull { f -> fits(s, listOf(s.card(id)), f) }?.let { id to it } }
                    .minByOrNull { s.card(it.first).rank.value } ?: break
                s = (Engine.apply(s, Action.Move(action.by, listOf(next.first), next.second), Freestyle) as Outcome.Applied).state
                moved += next.first
            }
            s.copy(seq = state.seq) to Summary("move", action.by, null, foundations.first(), moved)
        }
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        var s = state
        // Uncovered face-down cards turn over.
        s = Solitaire.turnUp(s, columns)
        val home = foundations.sumOf { s.zone(it)!!.cards.size }
        val p = s.players.firstOrNull()?.id
        s = s.copy(scores = if (p != null) mapOf(p to home) else emptyMap(), turn = p)
        if (home == 52) s = s.copy(over = true, winners = listOfNotNull(p), turn = null)
        // Nothing left that could ever help: the game is lost (over, with no winner).
        else if (stuck(s)) s = s.copy(over = true, winners = emptyList(), turn = null)
        return s
    }

    /**
     * True when no move can make progress, ever: no card from the stock or waste (all of them come round again,
     * passes are unlimited) fits anywhere, nothing can go home, no move uncovers a face-down card, and no
     * shuffling of runs between columns changes any of that (checked one move ahead).
     */
    fun stuck(s: GameState): Boolean {
        val targets = foundations + columns
        val pool = s.zone(GameState.DECK)!!.cards + s.zone(GameState.DISCARD)!!.cards
        fun poolFits(st: GameState) = pool.any { c -> targets.any { fits(st, listOf(st.card(c.id)), it) } }
        if (poolFits(s)) return false
        for (c in columns) {
            val z = s.zone(c)!!
            for (i in z.cards.indices) {
                if (!z.cards[i].up) continue
                val run = z.cards.drop(i)
                val runCards = run.map { s.card(it.id) }
                if (run.size == 1 && foundations.any { fits(s, runCards, it) }) return false
                for (to in columns) {
                    if (to == c || !fits(s, runCards, to)) continue
                    if (i > 0 && !z.cards[i - 1].up) return false
                    if (i == 0) continue // a whole column (a king's run) onto an empty column changes nothing
                    val dest = s.zone(to)!!
                    val after = s.withZone(z.copy(cards = z.cards.take(i))).withZone(dest.copy(cards = dest.cards + run))
                    if (poolFits(after)) return false
                    if (foundations.any { fits(after, listOf(after.card(z.cards[i - 1].id)), it) }) return false
                }
            }
        }
        return true
    }

    /** Where a tap on [card] sends it: home if it can go, else the best column. */
    override fun autoTarget(s: GameState, card: Int): Action.Move? {
        val p = s.turn ?: return null
        val run = runFrom(s, card)
        if (run.isEmpty() || movable(s, run) != null) return null
        val cards = run.map { s.card(it) }
        val from = s.zoneOf(card)!!.id
        if (run.size == 1) foundations.firstOrNull { it != from && fits(s, cards, it) }?.let { return Action.Move(p, run, it) }
        // A column that uncovers something, or any that fits; never shuffle a king from one empty spot to another.
        val fromIndex = s.zone(from)!!.cards.indexOfFirst { it.id == card }
        val pointless = from in columns && fromIndex == 0 && cards.first().rank == Rank.KING
        // Already built on the card under it: moving it sideways would only invite a tap that moves it back.
        if (from in columns && Solitaire.settled(s, from, fromIndex) { u, c -> red(u) != red(c) }) return null
        return columns.filter { it != from && fits(s, cards, it) }
            .sortedBy { if (s.zone(it)!!.cards.isEmpty()) 1 else 0 }
            .firstOrNull { !(pointless && s.zone(it)!!.cards.isEmpty()) }?.let { Action.Move(p, run, it) }
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.turn != player) return emptyList()
        val stockEmpty = state.zone(GameState.DECK)!!.cards.isEmpty()
        return listOfNotNull(
            Option(if (stockEmpty) "Turn the waste over" else "Turn a card", Action.Choose(player, "turn"),
                !(stockEmpty && state.zone(GameState.DISCARD)!!.cards.isEmpty()), if (stockEmpty && state.zone(GameState.DISCARD)!!.cards.isEmpty()) "Nothing left to turn." else null),
            if (canFinish(state)) Option("Finish", Action.Choose(player, "finish"), primary = true) else null,
        )
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over) return null
        val candidates = buildList {
            state.zone(GameState.DISCARD)!!.cards.lastOrNull()?.let { add(it.id) }
            for (c in columns) {
                val z = state.zone(c)!!
                z.cards.indexOfFirst { it.up }.takeIf { it >= 0 }?.let { add(z.cards[it].id) }
                z.cards.lastOrNull()?.let { add(it.id) }
            }
        }.distinct()
        // Home moves first, then moves that uncover a face-down card, then anything else useful.
        for (id in candidates) {
            val m = autoTarget(state, id) ?: continue
            if (m.to in foundations) return Hint("${cardName(state.card(id))} can go home to a foundation.", listOf(id))
        }
        for (id in candidates) {
            val z = state.zoneOf(id)!!
            val i = z.cards.indexOfFirst { it.id == id }
            val m = autoTarget(state, id) ?: continue
            if (z.id in columns && i > 0 && !z.cards[i - 1].up) return Hint("Move ${cardName(state.card(id))} to uncover a face-down card.", listOf(id))
            if (z.id == GameState.DISCARD && m.to in columns) return Hint("${cardName(state.card(id))} from the waste fits on a column.", listOf(id))
        }
        val stockEmpty = state.zone(GameState.DECK)!!.cards.isEmpty()
        val wasteEmpty = state.zone(GameState.DISCARD)!!.cards.isEmpty()
        return when {
            !stockEmpty -> Hint("No good moves showing. Turn a card from the stock.")
            !wasteEmpty -> Hint("Turn the waste over and go through the stock again.")
            else -> candidates.firstOrNull { autoTarget(state, it) != null }?.let { Hint("Try moving ${cardName(state.card(it))}.", listOf(it)) }
                ?: Hint("No moves left. Start a new deal from the menu.")
        }
    }

    override fun status(state: GameState, viewer: String?): String {
        val home = foundations.sumOf { state.zone(it)!!.cards.size }
        return when {
            state.over && home == 52 -> "Solved! All 52 cards are home."
            state.over -> "No moves left. $home of 52 cards made it home."
            else -> "$home of 52 cards home."
        }
    }
}
