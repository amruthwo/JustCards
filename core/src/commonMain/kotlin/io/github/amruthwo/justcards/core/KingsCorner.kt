// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name

/**
 * Kings in the Corner, 2 to 4 players. Seven cards each; four cards are turned up beside the deck (north, east, south
 * and west of it), and the four corners wait for kings. At the start of your turn you draw a card. Then play as much
 * as you like: a card on a pile one rank lower and the other color (red on black, black on red; aces are low); a king
 * into an empty corner; a whole pile onto another pile when its bottom card fits there; any card into an empty side
 * place. Tap Done to end your turn. The first to play their last card wins. If the deck is empty and everyone passes
 * in turn, the fewest cards wins.
 *
 * Zones: [sides] and [corners], face up (clients draw them as short cascades). vars: "layout" = "corners", "idle" = turns in a row with no play
 * while the deck was empty, "played" = "1" once the player on turn has played, "last" = what just happened.
 */
object KingsCorner : Game {
    override val id = "kings-corner"
    override val name = "Kings in the Corner"
    override val players = 2..4
    override val fillTo = 2
    override val blurb = "Build down in alternating colors around the deck. Kings go in the corners."
    override val scoreLabel = "cards"
    override val computers = true
    override val guide = listOf(
        GuideSection("Goal", "Be the first to play every card in your hand."),
        GuideSection("The table", "Four cards lie face up beside the deck, one on each side. The four corners are empty: only kings can start a corner pile."),
        GuideSection("Your turn", "You draw a card first, automatically. Then play as many cards as you like, and tap Done."),
        GuideSection("Building", "Put a card on a pile if it's one rank lower and the other color: a red 6 on a black 7, a black jack on a red queen. Aces are low, so nothing goes on an ace."),
        GuideSection("Kings", "A king can go into any empty corner, then build down on it like the other piles."),
        GuideSection("Moving piles", "Drag the bottom card of a side pile to move the whole pile onto another pile where that bottom card fits. A side pile with a king at the bottom can move into a corner."),
        GuideSection("Empty places", "When a side place is empty, you can put any card from your hand there."),
        GuideSection("The end", "First to play their last card wins. If the deck runs out and nobody can play for a whole round, the fewest cards wins."),
    )

    val sides = listOf("north", "east", "south", "west")
    val corners = listOf("corner-nw", "corner-ne", "corner-se", "corner-sw")
    private val piles = sides + corners
    private const val IDLE = "idle"
    private const val PLAYED = "played"
    private const val LAST = "last"

    override fun setup(seed: Long, players: List<Player>): GameState {
        var s = GameState.freestyle(seed, players).copy(game = id)
        s = s.copy(zones = s.zones + piles.map { Zone(it, ZoneKind.TABLE, Visibility.PUBLIC, ZoneLayout.STACK) })
        s = (Engine.apply(s, Action.Deal(players.first().id, GameState.DECK, players.map { GameState.handId(it.id) }, 7), Freestyle) as Outcome.Applied).state
        for (z in sides) {
            val d = s.zone(GameState.DECK)!!
            s = s.withZone(d.copy(cards = d.cards.dropLast(1))).withZone(s.zone(z)!!.copy(cards = listOf(d.cards.last().copy(up = true))))
        }
        s = s.copy(vars = mapOf("layout" to "corners"), turn = players.first().id, scores = emptyMap(), seq = 0)
        return counted(startTurn(s))
    }

    private fun hand(s: GameState, p: String) = s.handOf(p)?.cards.orEmpty()
    private fun counted(s: GameState) = s.copy(scores = s.players.associate { it.id to hand(s, it.id).size })

    /** The player on turn draws a card, if there are any. */
    private fun startTurn(s: GameState): GameState {
        val p = s.turn ?: return s
        val d = s.zone(GameState.DECK)!!
        if (d.cards.isEmpty()) return s.withVar(PLAYED, null)
        val h = s.handOf(p)!!
        return s.withZone(d.copy(cards = d.cards.dropLast(1))).withZone(h.copy(cards = h.cards + d.cards.last().copy(up = false))).withVar(PLAYED, null)
    }

    /** Whether [c] may go on top of [z]: a king on an empty corner, anything on an empty side, or one lower in the other color. */
    fun fits(s: GameState, c: Card, z: String, fromHand: Boolean): Boolean {
        val top = s.zone(z)?.cards?.lastOrNull()?.let { s.card(it.id) }
        if (top == null) return if (z in corners) c.rank == Rank.KING else fromHand
        return top.rank.value == c.rank.value + 1 && top.red != c.red
    }

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (action.by != state.turn) return GameRules.notYourTurn
        return when (action) {
            is Action.Choose -> if (action.choice == "done") null else GameRules.notInThisGame
            is Action.Move -> {
                if (action.to !in piles) return Reason("piles", "Play onto a pile around the deck.")
                if (action.index != null && action.index != state.zone(action.to)!!.cards.size) return Reason("top", "Cards go on top of a pile.")
                val from = action.cards.map { state.zoneOf(it)?.id }.distinct().singleOrNull() ?: return Reason("one", "Move one card, or one pile.")
                val bottom = state.card(action.cards.first())
                when {
                    from == GameState.handId(action.by) -> when {
                        action.cards.size != 1 -> Reason("one", "Play one card at a time.")
                        fits(state, bottom, action.to, true) -> null
                        else -> Reason("no_fit", whyNot(state, bottom, action.to))
                    }
                    from in sides -> {
                        val pile = state.zone(from)!!.cards.map { it.id }
                        when {
                            from == action.to -> Reason("same", "That's where it is.")
                            pile.first() != bottom.id -> Reason("whole_pile", "Move a whole pile by its bottom card.")
                            state.zone(action.to)!!.cards.isEmpty() && action.to in sides -> Reason("empty", "Moving a pile into an empty side place doesn't help: fill it from your hand.")
                            fits(state, bottom, action.to, false) -> null
                            else -> Reason("no_fit", whyNot(state, bottom, action.to))
                        }
                    }
                    else -> Reason("piles", "Play cards from your hand, or move a side pile.")
                }
            }
            else -> GameRules.notInThisGame
        }
    }

    private fun whyNot(s: GameState, c: Card, z: String): String {
        val top = s.zone(z)?.cards?.lastOrNull()?.let { s.card(it.id) } ?: return "Only a king can start a corner."
        return if (top.rank == Rank.ACE) "Nothing goes on an ace."
        else "Only a ${if (top.red) "black" else "red"} ${rankWord(top.rank.value - 1)} can go on ${cardName(top)}."
    }

    private fun rankWord(v: Int) = when (v) { 1 -> "ace"; 11 -> "jack"; 12 -> "queen"; 13 -> "king"; else -> "$v" }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> {
        val deckEmpty = state.zone(GameState.DECK)!!.cards.isEmpty()
        val idle = if (state.vars[PLAYED] == null && deckEmpty) (state.vars[IDLE]?.toIntOrNull() ?: 0) + 1 else 0
        var s = state.withVar(IDLE, idle.toString()).withVar(LAST, null)
        if (idle >= s.players.size) {
            val least = s.players.minOf { hand(s, it.id).size }
            return counted(s).copy(over = true, turn = null, winners = s.players.filter { hand(s, it.id).size == least }.map { it.id })
                .withVar(LAST, "Nobody can play.") to Summary("done", action.by)
        }
        s = startTurn(s.copy(turn = s.nextPlayer(action.by)))
        return counted(s) to Summary("draw", action.by, GameState.DECK, s.turn?.let { GameState.handId(it) }, count = if (deckEmpty) 0 else 1)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        if (action is Action.Leave) {
            var s = state
            if (s.players.size < 2) return counted(s.copy(over = true, winners = s.players.map { it.id }, turn = null))
            if (s.players.none { it.id == s.turn }) s = startTurn(s.copy(turn = s.players.first().id))
            return counted(s)
        }
        if (action !is Action.Move || action.to !in piles) return state
        var s = state
        // The rest of a moved pile follows its bottom card.
        val from = summary.from
        if (from != null && from in sides) {
            val rest = s.zone(from)!!.cards
            val to = s.zone(action.to)!!
            s = s.withZone(s.zone(from)!!.copy(cards = emptyList())).withZone(to.copy(cards = to.cards + rest))
        }
        s = s.withZone(s.zone(action.to)!!.let { z -> z.copy(cards = z.cards.map { it.copy(up = true) }) }).withVar(PLAYED, "1").withVar(IDLE, "0")
        if (hand(s, action.by).isEmpty()) return counted(s).copy(over = true, winners = listOf(action.by), turn = null)
        return counted(s)
    }

    // ------------------------------------------------------------------ options, computers, hints

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.turn != player) return emptyList()
        return listOf(Option("Done", Action.Choose(player, "done"), primary = bestMove(state, player) == null))
    }

    /** Every move [p] could make now. */
    private fun moves(s: GameState, p: String): List<Action.Move> = buildList {
        for (from in sides) {
            val pile = s.zone(from)!!.cards
            if (pile.isEmpty()) continue
            for (to in piles) if (to != from && !(to in sides && s.zone(to)!!.cards.isEmpty()) && fits(s, s.card(pile.first().id), to, false))
                add(Action.Move(p, listOf(pile.first().id), to))
        }
        for (c in hand(s, p)) for (to in piles) if (fits(s, s.card(c.id), to, true)) add(Action.Move(p, listOf(c.id), to))
    }

    /** A computer's move: kings to corners and pile moves first, then cards onto piles, highest first; empty places last. */
    private fun bestMove(s: GameState, p: String): Action.Move? {
        val all = moves(s, p)
        fun fromHand(m: Action.Move) = s.zoneOf(m.cards.first())?.id == GameState.handId(p)
        fun empty(m: Action.Move) = s.zone(m.to)!!.cards.isEmpty()
        return all.firstOrNull { !fromHand(it) }
            ?: all.filter { !(empty(it) && it.to in sides) }.maxByOrNull { s.card(it.cards.first()).rank.value }
            ?: all.filter { it.to in sides }.maxByOrNull { s.card(it.cards.first()).rank.value }
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.over || state.turn != player) return null
        return bestMove(state, player) ?: Action.Choose(player, "done")
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over || state.turn != player) return null
        val m = bestMove(state, player) ?: return Hint("Nothing fits. Tap Done.")
        val c = state.card(m.cards.first())
        val fromHand = state.zoneOf(c.id)?.id == GameState.handId(player)
        val where = state.zone(m.to)!!.cards.lastOrNull()?.let { "on ${cardName(state.card(it.id))}" } ?: if (m.to in corners) "in a corner" else "in the empty place"
        return Hint(if (fromHand) "Play ${cardName(c)} $where." else "Move the pile starting with ${cardName(c)} $where.", listOf(c.id))
    }

    override fun badges(state: GameState): Map<String, String> =
        state.players.mapNotNull { p -> if (!state.over && hand(state, p.id).size == 1) p.id to "1 card!" else null }.toMap()

    override fun status(state: GameState, viewer: String?): String {
        val last = state.vars[LAST]?.let { "$it " }.orEmpty()
        if (state.over) return last + if (viewer in state.winners) "You win!" else "${state.winners.joinToString(" and ") { name(state, it) }} win${if (state.winners.size == 1) "s" else ""}!"
        val deck = state.zone(GameState.DECK)!!.cards.size
        return if (state.turn == viewer) "${last}Your turn: play what fits, then tap Done. Deck: $deck." else "$last${name(state, state.turn)}'s turn. Deck: $deck."
    }
}
