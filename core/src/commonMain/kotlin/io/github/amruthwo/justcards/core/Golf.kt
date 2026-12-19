// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.name

/**
 * Golf-style games: each player has a grid of cards face down ([cols] across, two rows) and tries to make it worth
 * as little as possible. At the start of a hole everyone turns two over. On your turn, take the top discard or draw
 * from the deck, then either swap it for one of your grid cards (that card goes onto the discard pile face up) or,
 * if you drew it, throw it away and turn one of your face-down cards over. Once someone's grid is all face up,
 * everyone else has one more turn; then every card turns up and the hole is scored. A pair in a column cancels out.
 * After [holes] holes the lowest total wins.
 *
 * Zones: "grid:<player>" (top row first, then the bottom row), each player's hand holds the card they took this turn.
 * vars: "layout" = "golf", "cols", "phase" (peek, play, flip, done), "hole", "holes", "dealer", "out" = who finished
 * the grid first, "took" = "discard" when this turn's card came from the discard pile (it can't go straight back),
 * "last" = what just happened, "sheet:<player>" = that player's hole scores, comma separated.
 */
abstract class GolfGame : Game {
    override val scoreLabel = "points"
    override val computers = true
    override val fillTo = 2
    override val group = Games.FAMILY

    /** Cards across each row of the grid, and rows. */
    abstract val cols: Int
    open val rows = 2
    /** How many cards everyone turns over at the start of a hole. */
    open val peek = 2
    /** The hint's reminder of what makes a good grid. */
    open val tip = "Low cards and pairs in a column are what you want."
    open val holes = 9
    /** The deck for [players] players (ids from 0). */
    abstract fun deck(players: Int): List<Card>
    /** What one card counts on its own. */
    abstract fun value(c: Card): Int
    /**
     * What a grid counts, row by row ([cols] across); null is a face-down card, counted as [unseen]. By default a pair
     * (same rank) in a column of two cancels to nothing.
     */
    open fun scoreOf(cards: List<Card?>, unseen: Double): Double {
        var total = 0.0
        for (c in 0 until cols) {
            val top = cards.getOrNull(c); val bottom = cards.getOrNull(c + cols)
            total += when {
                top != null && bottom != null -> if (top.rank == bottom.rank) 0.0 else (value(top) + value(bottom)).toDouble()
                else -> (top?.let { value(it).toDouble() } ?: unseen) + (bottom?.let { value(it).toDouble() } ?: unseen)
            }
        }
        return total
    }
    /** What a computer player expects an unseen card to be worth. */
    abstract val unknown: Double
    /** "the 7♥" */
    open fun cardName(c: Card) = GameRules.cardName(c)

    companion object {
        const val PHASE = "phase"
        const val PEEK = "peek"
        const val PLAY = "play"
        const val FLIP = "flip"
        const val DONE = "done"
        const val HOLE = "hole"
        const val HOLES = "holes"
        const val DEALER = "dealer"
        const val OUT = "out"
        const val TOOK = "took"
        const val LAST = "last"
        fun gridId(p: String) = "grid:$p"
        fun sheetKey(p: String) = "sheet:$p"
    }

    // ------------------------------------------------------------------ setting up a hole

    override fun setup(seed: Long, players: List<Player>): GameState {
        var s = GameState.freestyle(seed, players, cards = deck(players.size)).copy(game = id)
        s = s.copy(zones = s.zones + players.map { Zone(gridId(it.id), ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD, owner = it.id) })
        s = s.copy(vars = mapOf("layout" to "golf", "cols" to cols.toString(), "rows" to rows.toString(), HOLES to holes.toString(), HOLE to "0", DEALER to players.last().id) +
            players.associate { sheetKey(it.id) to "" }, scores = players.associate { it.id to 0 })
        return deal(s).copy(seq = 0)
    }

    /** Gathers every card, shuffles, deals a fresh grid to everyone and turns one card up on the discard pile. */
    private fun deal(state: GameState): GameState {
        var s = state
        val all = s.zones.flatMap { it.cards }.map { it.copy(up = false) }
        val rng = SeededRandom(s.rng)
        val deck = all.sortedBy { it.id }.shuffledWith(rng).toMutableList()
        s = s.copy(zones = s.zones.map { it.copy(cards = emptyList()) }, rng = rng.state)
        for (p in s.players) s = s.withZone(s.zone(gridId(p.id))!!.copy(cards = List(cols * rows) { deck.removeLast() }))
        val up = deck.removeLast().copy(up = true)
        s = s.withZone(s.zone(GameState.DECK)!!.copy(cards = deck)).withZone(s.zone(GameState.DISCARD)!!.copy(cards = listOf(up)))
        val hole = (s.vars[HOLE]?.toIntOrNull() ?: 0) + 1
        val dealer = if (hole == 1) s.vars[DEALER] else s.nextPlayer(s.vars[DEALER]) ?: s.players.first().id
        return s.withVar(HOLE, hole.toString()).withVar(DEALER, dealer).withVar(PHASE, PEEK).withVar(OUT, null).withVar(TOOK, null)
            .withVar(LAST, null).copy(turn = null)
    }

    // ------------------------------------------------------------------ reading the table

    fun grid(s: GameState, p: String): List<Placed> = s.zone(gridId(p))?.cards.orEmpty()
    private fun held(s: GameState, p: String): Placed? = s.handOf(p)?.cards?.lastOrNull()
    private fun upCount(s: GameState, p: String) = grid(s, p).count { it.up }
    private fun allUp(s: GameState, p: String) = grid(s, p).all { it.up }
    private fun phase(s: GameState) = s.vars[PHASE]

    /** The grid's score counting only face-up cards, a face-down card as [unseen]. */
    fun shown(s: GameState, p: String, unseen: Double = 0.0, grid: List<Placed> = grid(s, p)): Double =
        scoreOf(grid.map { if (it.up) s.card(it.id) else null }, unseen)

    /** The grid's final score, every card counted. */
    fun score(s: GameState, p: String): Int = shown(s, p, 0.0, grid(s, p).map { it.copy(up = true) }).toInt()

    // ------------------------------------------------------------------ rules

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        val p = action.by
        val mine = gridId(p)
        val hand = GameState.handId(p)
        return when (phase(state)) {
            PEEK -> when {
                action !is Action.Flip -> Reason("peek", "First turn two of your cards face up.")
                action.cards.size != 1 || state.zoneOf(action.cards[0])?.id != mine -> Reason("own", "Turn over one of your own cards.")
                state.zone(mine)!!.cards.first { it.id == action.cards[0] }.up -> Reason("up", "That one is already face up.")
                upCount(state, p) >= peek -> Reason("two", "You've turned your ${words(peek)}. Waiting for the others.")
                else -> null
            }
            DONE -> if (action is Action.Choose && action.choice == "next") null else Reason("hole_over", "This hole is over. Tap Next hole.")
            PLAY -> when {
                p != state.turn -> GameRules.notYourTurn
                held(state, p) == null -> when {
                    action is Action.Draw && action.from == GameState.DECK && action.to == hand && action.count == 1 -> null
                    action is Action.Move && action.to == hand && action.cards.size == 1 && state.zoneOf(action.cards[0])?.id == GameState.DISCARD ->
                        if (state.zone(GameState.DISCARD)!!.cards.last().id == action.cards[0]) null else Reason("top", "Take the top card of the discard pile.")
                    action is Action.Move && action.to == hand && action.cards.size == 1 && state.zoneOf(action.cards[0])?.id == GameState.DECK -> null
                    else -> Reason("take", "First draw from the deck or take the top discard.")
                }
                else -> {
                    val card = held(state, p)!!.id
                    when {
                        action is Action.Move && action.cards == listOf(card) && action.to == mine ->
                            if (action.index == null || action.index !in 0 until cols * rows) Reason("where", "Drop it on the card you want to swap.") else null
                        action is Action.Move && action.cards == listOf(card) && action.to == GameState.DISCARD ->
                            if (state.vars[TOOK] == "discard") Reason("swap", "You took that from the discard pile, so swap it for one of your cards.") else null
                        else -> Reason("place", "Swap it for one of your cards, or discard it.")
                    }
                }
            }
            FLIP -> when {
                p != state.turn -> GameRules.notYourTurn
                action !is Action.Flip || action.cards.size != 1 || state.zoneOf(action.cards[0])?.id != mine -> Reason("flip", "Turn over one of your face-down cards.")
                state.zone(mine)!!.cards.first { it.id == action.cards[0] }.up -> Reason("up", "That one is already face up.")
                else -> null
            }
            else -> GameRules.notInThisGame
        }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary>? {
        if (action.choice != "next" || phase(state) != DONE) return null
        return deal(state) to Summary("deal", action.by, GameState.DECK, null, count = state.players.size * cols * rows)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        if (action is Action.Leave) {
            if (state.players.size < 2) return state.copy(over = true, winners = state.players.map { it.id }, turn = null)
            var s = state.copy(zones = state.zones.filterNot { it.id == gridId(action.player) })
            if (s.vars[OUT] == action.player) s = s.withVar(OUT, null)
            if (phase(s) == PEEK && s.players.all { upCount(s, it.id) >= peek }) s = s.withVar(PHASE, PLAY).copy(turn = s.players.first().id)
            if (s.turn != null && s.players.none { it.id == s.turn }) s = s.withVar(PHASE, PLAY).withVar(TOOK, null).copy(turn = s.players.first().id)
            return s
        }
        val p = action.by
        var s = state
        when (phase(s)) {
            PEEK -> if (action is Action.Flip && s.players.all { upCount(s, it.id) >= peek })
                s = s.withVar(PHASE, PLAY).copy(turn = s.nextPlayer(s.vars[DEALER]))
            PLAY -> when {
                action is Action.Draw || (action is Action.Move && action.to == GameState.handId(p)) -> {
                    val h = s.handOf(p)!!
                    s = s.withZone(h.copy(cards = h.cards.map { it.copy(up = true) }))
                        .withVar(TOOK, if (summary.from == GameState.DISCARD) "discard" else "deck")
                }
                action is Action.Move && action.to == gridId(p) -> {
                    // The card now sits at the index; the one it replaced is next to it, and goes to the discard pile.
                    val g = s.zone(gridId(p))!!
                    val at = action.index!!
                    val old = g.cards[at + 1]
                    val placed = g.cards.toMutableList().apply { removeAt(at + 1); this[at] = this[at].copy(up = true) }
                    s = s.withZone(g.copy(cards = placed)).let { it.withZone(it.zone(GameState.DISCARD)!!.let { d -> d.copy(cards = d.cards + old.copy(up = true)) }) }
                    s = endTurn(s.withVar(LAST, "${name(s, p)} swapped in ${cardName(s.card(action.cards[0]))} for ${cardName(s.card(old.id))}."), p)
                }
                action is Action.Move && action.to == GameState.DISCARD ->
                    s = s.withVar(PHASE, FLIP).withVar(LAST, "${name(s, p)} threw away ${cardName(s.card(action.cards[0]))}.")
            }
            FLIP -> if (action is Action.Flip) s = endTurn(s.withVar(PHASE, PLAY), p)
        }
        return s
    }

    /** After [p]'s turn: are they out, is the hole over, else the next player. */
    private fun endTurn(state: GameState, p: String): GameState {
        var s = refill(state.withVar(TOOK, null))
        if (s.vars[OUT] == null && allUp(s, p)) s = s.withVar(OUT, p).withVar(LAST, "${s.vars[LAST].orEmpty()} ${name(s, p)} is out: one more turn each.".trim())
        val next = s.nextPlayer(p)
        return if (s.vars[OUT] != null && next == s.vars[OUT]) scoreHole(s) else s.copy(turn = next)
    }

    /** An empty deck: the discard pile, all but its top card, is shuffled to make a new one. */
    private fun refill(state: GameState): GameState {
        val d = state.zone(GameState.DECK)!!
        val pile = state.zone(GameState.DISCARD)!!
        if (d.cards.isNotEmpty() || pile.cards.size < 2) return state
        val rng = SeededRandom(state.rng)
        val fresh = pile.cards.dropLast(1).map { it.copy(up = false) }.shuffledWith(rng)
        return state.withZone(d.copy(cards = fresh)).withZone(pile.copy(cards = pile.cards.takeLast(1))).copy(rng = rng.state)
    }

    private fun words(n: Int) = listOf("no", "one", "two", "three", "four").getOrElse(n) { "$n" }

    private fun scoreHole(state: GameState): GameState {
        var s = state
        for (pl in s.players) s = s.withZone(s.zone(gridId(pl.id))!!.let { z -> z.copy(cards = z.cards.map { it.copy(up = true) }) })
        val counted = s.players.associate { it.id to score(s, it.id) }
        for ((pid, v) in counted) s = s.withVar(sheetKey(pid), (s.vars[sheetKey(pid)].orEmpty().split(",").filter { it.isNotEmpty() } + v.toString()).joinToString(","))
        val totals = s.players.associate { it.id to (s.scores[it.id] ?: 0) + counted.getValue(it.id) }
        val holeNo = s.vars[HOLE]?.toIntOrNull() ?: 1
        val line = "Hole $holeNo: " + s.players.joinToString(", ") { "${it.name} ${counted.getValue(it.id)}" } + "."
        s = s.copy(scores = totals, turn = null).withVar(PHASE, DONE).withVar(LAST, line)
        if (holeNo >= (s.vars[HOLES]?.toIntOrNull() ?: holes)) {
            val best = totals.values.min()
            s = s.copy(over = true, winners = totals.filterValues { it == best }.keys.toList())
        }
        return s
    }

    // ------------------------------------------------------------------ what players see and can do

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over) return emptyList()
        return when (phase(state)) {
            DONE -> listOf(Option("Next hole", Action.Choose(player, "next"), primary = true))
            PLAY -> if (state.turn != player) emptyList() else {
                val h = held(state, player)
                if (h == null) {
                    val top = state.zone(GameState.DISCARD)!!.cards.lastOrNull()
                    listOfNotNull(
                        Option("Draw", Action.Draw(player, GameState.DECK, GameState.handId(player)), enabled = state.zone(GameState.DECK)!!.cards.isNotEmpty(), primary = true),
                        top?.let { Option("Take ${cardName(state.card(it.id))}", Action.Move(player, listOf(it.id), GameState.handId(player))) },
                    )
                } else listOf(Option("Discard ${cardName(state.card(h.id))}", Action.Move(player, listOf(h.id), GameState.DISCARD),
                    enabled = state.vars[TOOK] != "discard", reason = "You took it from the discard pile, so swap it for one of your cards."))
            }
            else -> emptyList()
        }
    }

    override fun status(state: GameState, viewer: String?): String {
        val last = state.vars[LAST]?.let { "$it " }.orEmpty()
        val hole = "Hole ${state.vars[HOLE]} of ${state.vars[HOLES]}"
        if (state.over) return last + if (viewer in state.winners) "You win!" else "${state.winners.joinToString(" and ") { name(state, it) }} win${if (state.winners.size == 1) "s" else ""}!"
        return when (phase(state)) {
            PEEK -> if (viewer != null && grid(state, viewer).isNotEmpty() && upCount(state, viewer) < peek) "$hole. Tap ${words(peek)} of your cards to turn them over."
                else "$hole. Waiting for everyone to turn ${words(peek)} cards."
            DONE -> last + "Tap Next hole."
            FLIP -> if (state.turn == viewer) "${last}Now tap one of your face-down cards to turn it over." else "$last${name(state, state.turn)} turns a card over."
            else -> {
                val h = state.turn?.let { held(state, it) }
                when {
                    state.turn != viewer -> "$last${name(state, state.turn)}'s turn."
                    h == null -> "${last}Your turn: draw from the deck or take the top discard."
                    state.vars[TOOK] == "discard" -> "Tap one of your cards to swap ${cardName(state.card(h.id))} in."
                    else -> "Tap one of your cards to swap ${cardName(state.card(h.id))} in, or discard it."
                }
            }
        }
    }

    // ------------------------------------------------------------------ computer players and hints

    /** The index in [p]'s grid where [card] does the most good, and how much it lowers the score there. */
    private fun bestSpot(s: GameState, p: String, card: Int): Pair<Int, Double> {
        val g = grid(s, p)
        val now = shown(s, p, unknown)
        return g.indices.map { i ->
            val swapped = g.toMutableList().apply { this[i] = Placed(card, true) }
            i to now - shown(s, p, unknown, swapped)
        }.maxBy { it.second }
    }

    /** Whether [p] going out now would leave them likely to win the hole: their score against the others' guesses. */
    private fun safeToFinish(s: GameState, p: String, grid: List<Placed>): Boolean {
        val mine = shown(s, p, unknown, grid)
        return s.players.filter { it.id != p }.all { shown(s, it.id, unknown) >= mine }
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.over) return null
        val mine = gridId(player)
        return when (phase(state)) {
            PEEK -> if (upCount(state, player) >= peek) null else {
                // Down the first column first: a pair (or a line) there shows up at once.
                val g = grid(state, player)
                val i = (0 until rows).map { it * cols }.firstOrNull { !g[it].up } ?: g.indexOfFirst { !it.up }
                Action.Flip(player, listOf(g[i].id))
            }
            PLAY -> if (state.turn != player) null else {
                val h = held(state, player)
                if (h == null) {
                    val top = state.zone(GameState.DISCARD)!!.cards.lastOrNull()
                    if (top != null && bestSpot(state, player, top.id).second >= 2.5) Action.Move(player, listOf(top.id), GameState.handId(player))
                    else Action.Draw(player, GameState.DECK, GameState.handId(player))
                } else {
                    val g = grid(state, player)
                    val (i, gain) = bestSpot(state, player, h.id)
                    val finishes = !g[i].up && g.count { !it.up } == 1
                    val ok = !finishes || safeToFinish(state, player, g.toMutableList().apply { this[i] = Placed(h.id, true) })
                    val mustSwap = state.vars[TOOK] == "discard"
                    when {
                        gain > 0.5 && ok -> Action.Move(player, listOf(h.id), mine, i)
                        mustSwap -> {
                            // Took it from the discard pile but the best place would end the hole too soon: the best face-up place.
                            val j = g.indices.filter { g[it].up }.maxByOrNull { k -> shown(state, player, unknown) - shown(state, player, unknown, g.toMutableList().apply { this[k] = Placed(h.id, true) }) } ?: i
                            Action.Move(player, listOf(h.id), mine, j)
                        }
                        else -> Action.Move(player, listOf(h.id), GameState.DISCARD)
                    }
                }
            }
            FLIP -> if (state.turn != player) null else {
                val g = grid(state, player)
                val down = g.indices.filter { !g[it].up }
                // A card whose column is still all face down first: it tells the most.
                val pick = down.firstOrNull { i -> (0 until rows).all { r -> r * cols + i % cols == i || !g[r * cols + i % cols].up } } ?: down.first()
                Action.Flip(player, listOf(g[pick].id))
            }
            else -> null
        }
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over) return null
        return when (phase(state)) {
            PEEK -> if (upCount(state, player) < peek) Hint("Tap ${words(peek)} of your face-down cards to see them. $tip") else null
            PLAY -> if (state.turn != player) null else {
                val h = held(state, player)
                if (h == null) {
                    val top = state.zone(GameState.DISCARD)!!.cards.lastOrNull()
                    if (top != null && bestSpot(state, player, top.id).second >= 2.5) Hint("${cardName(state.card(top.id))} would lower your score: tap the discard pile to take it.", listOf(top.id))
                    else Hint("Nothing good on the discard pile. Tap the deck to draw.")
                } else {
                    val (i, gain) = bestSpot(state, player, h.id)
                    val g = grid(state, player)
                    when {
                        gain > 0.5 -> Hint(if (g[i].up) "Swap it for your ${cardName(state.card(g[i].id))}." else "Swap it for a face-down card. $tip",
                            listOfNotNull(g[i].id.takeIf { g[i].up }))
                        state.vars[TOOK] == "discard" -> Hint("Swap it in where it hurts least.")
                        else -> Hint("Not much use: discard it, then turn one of your cards over.")
                    }
                }
            }
            FLIP -> if (state.turn == player) Hint("Tap a face-down card to turn it over.") else null
            else -> null
        }
    }
}

/**
 * Golf with six cards, the most common way: two rows of three. Ace 1, 2 counts minus 2, 3 to 10 their number,
 * jacks and queens 10, kings 0. A pair in a column counts nothing. Two decks for five or more players.
 */
object Golf : GolfGame() {
    override val id = "golf"
    override val name = "Golf"
    override val players = 2..6
    override val cols = 3
    override val unknown = 5.0
    override val blurb = "Six cards face down. Swap your way to the lowest score over nine holes."
    override val guide = listOf(
        GuideSection("Goal", "The lowest score after nine holes. Each hole, make the six cards in front of you add up to as little as possible."),
        GuideSection("Setup", "Everyone gets six cards face down in two rows of three. Tap two of yours to turn them over. One card starts the discard pile."),
        GuideSection("Your turn", "Tap the deck to draw, or tap the discard pile to take its top card. Then tap one of your six cards to swap: yours goes onto the discard pile face up. If you drew from the deck and don't want the card, discard it and turn one of your face-down cards over instead."),
        GuideSection("Card values", "Ace 1. Two counts minus 2. Three to ten count their number. Jack and queen 10. King 0."),
        GuideSection("Pairs", "Two cards of the same rank in a column (one above the other) count nothing at all. Kings are already worth nothing, so a pair of twos is the only pair that costs you."),
        GuideSection("Ending a hole", "When all six of someone's cards are face up, everyone else has one more turn. Then every card turns up and the hole is scored. Finish when you're ahead: the others still get their last turn."),
        GuideSection("The end", "After nine holes the lowest total wins. The players panel shows the scores."),
    )

    override fun deck(players: Int) = if (players >= 5) Decks.standard(0) + Decks.standard(0, firstId = 52) else Decks.standard(0)
    override fun value(c: Card) = when (c.rank) {
        Rank.ACE -> 1; Rank.TWO -> -2; Rank.JACK, Rank.QUEEN -> 10; Rank.KING -> 0
        else -> c.rank.value
    }
}

/**
 * Tee Time, our own golf-style game on its own deck ([TeeDeck]). Nine cards each in a 3 x 3 grid, three turned over
 * to start. A line of three (a row or a column) of the same number counts nothing; Mulligans are wild in a line, and
 * worth nothing alone. Eagles count minus 3 but never make a line. Nine holes, lowest total wins.
 */
object TeeTime : GolfGame() {
    override val id = "tee-time"
    override val name = "Tee Time"
    override val players = 2..6
    override val cols = 3
    override val rows = 3
    override val peek = 3
    override val unknown = 5.8
    override val tip = "Low numbers, Eagles, and three of a kind in a row or column are what you want."
    override val blurb = "Nine cards, three in a row. Line up matching numbers to wipe them out."
    override val guide = listOf(
        GuideSection("Goal", "The lowest score after nine holes. Each hole, make the nine cards in front of you add up to as little as possible."),
        GuideSection("The deck", "Numbers from 1 to 12, colored by cost: green fairway (1 to 4), gold rough (5 to 8), red hazard (9 to 12). Eagles count minus 3. Mulligans are wild."),
        GuideSection("Setup", "Everyone gets nine cards face down in three rows of three. Tap three of yours to turn them over. One card starts the discard pile."),
        GuideSection("Your turn", "Tap the deck to draw, or tap the discard pile to take its top card. Then tap one of your nine cards to swap: yours goes onto the discard pile face up. If you drew from the deck and don't want the card, discard it and turn one of your face-down cards over instead."),
        GuideSection("Lines", "Three of the same number in a row or a column count nothing at all, so a line of 12s is as good as a line of nothing. A Mulligan stands in for any number in a line, and counts nothing on its own. Eagles never make a line: they're already good."),
        GuideSection("Ending a hole", "When all nine of someone's cards are face up, everyone else has one more turn. Then every card turns up and the hole is scored."),
        GuideSection("The end", "After nine holes the lowest total wins. The players panel keeps the scoresheet."),
    )

    override fun deck(players: Int) = TeeDeck.cards()
    override fun value(c: Card) = TeeDeck.value(c.face)
    override fun cardName(c: Card) = when (c.face) { TeeDeck.EAGLE -> "an Eagle"; TeeDeck.MULLIGAN -> "a Mulligan"; else -> "a ${TeeDeck.name(c.face!!)}" }

    /** Whether three cards make a line: one number among them (Mulligans fill in), no Eagles. */
    fun line(cs: List<Card>): Boolean {
        if (cs.any { it.face == TeeDeck.EAGLE }) return false
        return cs.mapNotNull { TeeDeck.number(it.face) }.distinct().size <= 1
    }

    override fun scoreOf(cards: List<Card?>, unseen: Double): Double {
        val cleared = BooleanArray(cards.size)
        val lines = (0 until rows).map { r -> (0 until cols).map { r * cols + it } } + (0 until cols).map { c -> (0 until rows).map { it * cols + c } }
        for (l in lines) {
            val cs = l.map { cards.getOrNull(it) }
            if (cs.all { it != null } && line(cs.filterNotNull())) l.forEach { cleared[it] = true }
        }
        return cards.indices.sumOf { i -> if (cleared[i]) 0.0 else cards[i]?.let { value(it).toDouble() } ?: unseen }
    }
}
