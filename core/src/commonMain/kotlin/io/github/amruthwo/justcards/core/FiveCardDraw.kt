// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name

/**
 * Five-card draw, no limit, 2 to 6 players (computer players fill up to four). Five cards each, a round of
 * betting, then the draw: going round from the button's left, everyone still in throws away up to three cards (four
 * if they keep an ace) and is dealt as many new ones. Then a second round of betting and the showdown.
 *
 * Throwing away is a move from your hand to the discard pile, face down, one card at a time (so clients need
 * nothing new: select a card, then Discard); "undo" takes the last one back and "draw" deals the replacements.
 * vars, besides [Poker]'s: "toss:p" = the cards [p] has thrown away so far in this draw, "drew:p" = how many they
 * drew once done.
 */
object FiveCardDraw : Poker() {
    override val id = "draw"
    override val name = "Five-card draw"
    override val players = 2..6
    override val holeCards = 5
    override val blurb = "Five cards each, one chance to swap some, then bet on the best hand. Play money only."
    override val guide = listOf(
        GuideSection("Goal", "Win chips with the best five-card hand when the cards are shown, or by betting until everyone else folds. Chips are play money: if you run out, you get $START more."),
        GuideSection("Each hand", "Everyone gets five cards that only they can see. There's a round of betting, then the draw, then a second round of betting."),
        GuideSection("The draw", "When it's your turn to draw, tap each card you want to swap and then Discard, up to three cards (or four if the card you keep is an ace). Then Draw to get the same number of new cards. Keep all five with Stand pat."),
        GuideSection("Betting", "On your turn, check (bet nothing) if nobody has bet, or call to match the bet, raise to bet more, or fold to give up the hand."),
        GuideSection("Blinds", "The two players after the dealer button put in $SMALL and $BIG chips before the cards are dealt, so there's always something to play for. The button moves one seat each hand."),
        GuideSection("Hands", "From best to worst: straight flush, four of a kind, full house, flush, straight, three of a kind, two pair, a pair, high card. How many cards someone drew is a clue to what they hold."),
    )
    private const val DRAW = "draw"

    private fun tossed(s: GameState, p: String) = s.vars["toss:$p"]?.split(",")?.filter { it.isNotEmpty() }?.map { it.toInt() }.orEmpty()
    /** Why [p] can't throw [card] away now: three at most, or a fourth if the card they keep is an ace. */
    private fun canToss(s: GameState, p: String, card: Card): Reason? {
        val n = tossed(s, p).size
        val keep = cards(s, p).filter { it.id != card.id }
        return when {
            n < 3 -> null
            n == 3 && keep.size == 1 && keep.single().rank == Rank.ACE -> null
            n == 3 -> Reason("too_many", "You can swap three cards, or four if the one you keep is an ace.")
            else -> Reason("too_many", "That's all you can swap.")
        }
    }

    override fun special(s: GameState) = s.vars[PHASE] == DRAW
    override fun moreToCome(s: GameState) = s.vars[PHASE] == "pre"

    override fun nextRound(s: GameState): GameState = when (s.vars[PHASE]) {
        "pre" -> startDraw(s)
        else -> finish(s)
    }

    /** The draw: everyone still in, starting after the button. */
    private fun startDraw(state: GameState): GameState {
        val s = state.copy(vars = state.vars.filterKeys { !it.startsWith("bet:") && !it.startsWith("acted:") } + mapOf(PHASE to DRAW, "high" to "0"))
        return nextDrawer(s, s.vars["button"])
    }

    /** The next player after [from] still to draw, or the second round of betting once everyone has. */
    private fun nextDrawer(s: GameState, from: String?): GameState {
        val next = after(s, from).firstOrNull { inHand(s, it) && s.vars["drew:$it"] == null }
        if (next != null) return s.copy(turn = next)
        val betting = newRound(s, "post")
        return if (betting.turn == null) finish(betting) else betting
    }

    override fun continueSpecial(s: GameState, from: String) = nextDrawer(s, from)

    override fun checkSpecial(s: GameState, a: Action): Reason? {
        if (a.by != s.turn) return Reason("not_your_draw", "Wait for your turn to draw.")
        return when (a) {
            is Action.Move -> {
                val id = a.cards.singleOrNull() ?: return Reason("one_card", "Discard one card at a time.")
                when {
                    a.to != GameState.DISCARD -> Reason("discard", "Put cards you don't want on the discard pile.")
                    s.zoneOf(id)?.id != GameState.handId(a.by) -> Reason("not_yours", "Discard a card from your hand.")
                    else -> canToss(s, a.by, s.card(id))
                }
            }
            is Action.Choose -> when (a.choice) {
                "draw" -> null
                "undo" -> if (tossed(s, a.by).isEmpty()) Reason("nothing", "You haven't discarded anything.") else null
                else -> Reason("drawing", "It's the draw: discard the cards you don't want, then Draw.")
            }
            else -> Reason("drawing", "It's the draw: discard the cards you don't want, then Draw.")
        }
    }

    override fun afterSpecial(s: GameState, a: Action): GameState {
        // A thrown card lies face down, and is noted so it can be taken back.
        val d = s.zone(GameState.DISCARD)!!
        val id = (a as Action.Move).cards.single()
        return s.withZone(d.copy(cards = d.cards.map { if (it.id == id) it.copy(up = false) else it }))
            .withVar("toss:${a.by}", (tossed(s, a.by) + id).joinToString(","))
    }

    override fun chooseSpecial(s: GameState, a: Action.Choose): Pair<GameState, Summary>? {
        val p = a.by
        return when (a.choice) {
            "undo" -> {
                val id = tossed(s, p).last()
                val d = s.zone(GameState.DISCARD)!!
                val h = s.handOf(p)!!
                s.withZone(d.copy(cards = d.cards.filter { it.id != id })).withZone(h.copy(cards = h.cards + Placed(id, false)))
                    .withVar("toss:$p", tossed(s, p).dropLast(1).joinToString(",").ifEmpty { null }) to Summary("move", p, GameState.DISCARD, GameState.handId(p), listOf(id))
            }
            "draw" -> {
                val n = tossed(s, p).size
                var st = s
                repeat(n) { st = moveTop(st, GameState.handId(p), false) }
                st = st.withVar("drew:$p", n.toString()).withVar("toss:$p", null)
                nextDrawer(st, p) to if (n > 0) Summary("draw", p, GameState.DECK, GameState.handId(p), count = n) else Summary("stand", p)
            }
            else -> null
        }
    }

    /**
     * The cards [p] would still throw away: keep what makes a hand, or four to a flush or straight, or the two
     * highest. Planned from the five cards they started the draw with, less any already thrown.
     */
    fun discards(s: GameState, p: String): List<Card> {
        val gone = tossed(s, p)
        return plan(cards(s, p) + gone.map { s.card(it) }).filter { it.id !in gone }
    }

    private fun plan(h: List<Card>): List<Card> {
        if (h.size != 5) return emptyList()
        val cat = PokerHands.category(PokerHands.best(h))
        if (cat >= PokerHands.STRAIGHT) return emptyList()
        val byRank = h.groupBy { it.rank }
        if (cat >= PokerHands.PAIR) {
            // Keep the pairs or the three of a kind (two pair: keep both pairs), throw the rest.
            return h.filter { byRank.getValue(it.rank).size < 2 }
        }
        h.groupBy { it.suit }.values.firstOrNull { it.size == 4 }?.let { four -> return h - four.toSet() }
        val ranks = h.map { PokerHands.high(it.rank) }
        for (lo in 2..11) {
            val run = (lo..lo + 3).toSet()
            if (run.all { it in ranks }) return h.filter { PokerHands.high(it.rank) !in run }
        }
        val sorted = h.sortedByDescending { PokerHands.high(it.rank) }
        return sorted.drop(2)
    }

    override fun optionsSpecial(s: GameState, p: String): List<Option> {
        if (s.turn != p) return emptyList()
        val n = tossed(s, p).size
        val advice = discards(s, p)
        val out = cards(s, p).map { c ->
            val why = canToss(s, p, c)
            Option("Discard", Action.Move(p, listOf(c.id), GameState.DISCARD, up = false), why == null, why?.message, listOf(c.id), primary = c in advice)
        }.toMutableList()
        out += Option(if (n == 0) "Stand pat" else "Draw $n", Action.Choose(p, "draw"), primary = discards(s, p).isEmpty())
        if (n > 0) out += Option("Take back", Action.Choose(p, "undo"))
        return out
    }

    override fun botSpecial(s: GameState, p: String): Action? {
        if (s.turn != p) return null
        val toss = discards(s, p).firstOrNull { canToss(s, p, it) == null }
        return if (toss != null && tossed(s, p).size < 3) Action.Move(p, listOf(toss.id), GameState.DISCARD, up = false) else Action.Choose(p, "draw")
    }

    override fun hintSpecial(s: GameState, p: String): Hint? {
        if (s.turn != p) return null
        val d = discards(s, p).filter { canToss(s, p, it) == null }
        val have = holding(s, p)
        return when {
            d.isEmpty() && tossed(s, p).isEmpty() -> Hint("You have $have. Keep all five: Stand pat.")
            d.isEmpty() -> tossed(s, p).size.let { n -> Hint("Now Draw $n new ${if (n == 1) "card" else "cards"}.") }
            else -> Hint("You have $have. Swap ${d.joinToString { cardName(it) }}: tap ${if (d.size == 1) "it" else "each"}, then Discard.", d.map { it.id })
        }
    }

    override fun statusSpecial(s: GameState, viewer: String?): String = when (s.turn) {
        viewer -> tossed(s, viewer!!).size.let { n -> if (n == 0) "Your draw: pick cards to swap, or Stand pat." else "Your draw: $n to swap so far." }
        else -> "${name(s, s.turn)} is drawing."
    }

    override fun badgeSpecial(s: GameState, p: String): String? = s.vars["drew:$p"]?.let { if (it == "0") "stood pat" else "drew $it" }
        ?: if (s.turn == p) "drawing" else null

    override fun holding(s: GameState, p: String): String = PokerHands.describe(PokerHands.best(cards(s, p)))

    override fun strength(s: GameState, p: String): Double {
        val h = cards(s, p)
        if (h.size < 5) return 0.0
        val best = PokerHands.best(h)
        val cat = PokerHands.category(best)
        val top = ((best / 50625L) % 15) / 14.0
        val before = s.vars[PHASE] == "pre"
        var v = when (cat) {
            PokerHands.HIGH -> 0.08 + top * 0.15
            PokerHands.PAIR -> 0.32 + top * 0.25
            PokerHands.TWO_PAIR -> 0.62
            PokerHands.TRIPS -> 0.74
            PokerHands.STRAIGHT -> 0.82
            PokerHands.FLUSH -> 0.86
            PokerHands.FULL -> 0.92
            else -> 0.97
        }
        if (before) v = maxOf(v, PokerHands.drawing(h, cat) - 0.05)
        // Others drawing few cards likely hold something.
        if (!before) {
            val strong = s.players.count { it.id != p && inHand(s, it.id) && s.vars["drew:${it.id}"]?.toIntOrNull()?.let { n -> n <= 1 } == true }
            v -= 0.06 * strong
        }
        return v.coerceIn(0.0, 1.0)
    }
}
