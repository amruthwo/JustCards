// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name
import io.github.amruthwo.justcards.core.GameRules.suitName
import io.github.amruthwo.justcards.core.GameRules.suitSymbol

/**
 * Euchre, 4 players in two partnerships, with the 24 cards from 9 to ace. Five cards each; the next card is turned
 * up. Going round from the dealer's left, each player may order it up (its suit becomes trump and the dealer takes
 * it, burying a card) or pass. If all pass, it is turned down and each may name another suit or pass; the dealer
 * must name one if it comes back to them ("stick the dealer"). The jack of trump is the highest card (right bower),
 * then the other jack of the same color (left bower), which counts as a trump. The side that chose trump scores 1
 * for 3 or 4 tricks and 2 for all 5; if it takes fewer than 3 it is euchred and the others score 2. First to 10.
 * Whoever chooses trump may go alone: their partner's cards go face down on the discard pile and the partner sits
 * the hand out (if that's the dealer, the turned card isn't picked up). All five tricks alone score 4.
 *
 * vars: "up" = the turned-up card's suit, "maker" = who chose trump, "passes" = passes so far in this round of
 * bidding, "alone" = the maker, when going alone.
 */
object Euchre : TrickGame() {
    override val id = "euchre"
    override val name = "Euchre"
    override val target = 10
    override val handSize = 5
    override val partners = true
    override val blurb = "Pick trump, take three of five tricks with your partner. The jacks are the bosses."
    override val guide = listOf(
        GuideSection("Goal", "Play with the partner sitting across from you. The side that chooses trump must take at least 3 of the 5 tricks. First partnership to 10 points wins."),
        GuideSection("The cards", "Only the 9s, 10s, jacks, queens, kings and aces are used. Everyone gets five cards, and the next card is turned up in the middle."),
        GuideSection("Choosing trump", "Starting left of the dealer, each player either orders up the turned card, which makes its suit trump (the dealer picks it up and buries another card), or passes. If everyone passes, the card is turned down, and each player may name a different suit as trump or pass. If it comes back to the dealer, the dealer has to name one."),
        GuideSection("The bowers", "The jack of the trump suit is the highest card in the game. The other jack of the same color is second highest and counts as a trump, not as its own suit. Then come the ace, king, queen, 10 and 9 of trump."),
        GuideSection("Tricks", "The player left of the dealer leads. Follow the suit led if you can; otherwise play anything, including a trump. The highest trump wins, or else the highest card of the suit led."),
        GuideSection("Going alone", "With a very strong hand, whoever chooses trump can go alone: their partner sits the hand out and plays no cards. Taking all five tricks alone scores 4 points instead of 2."),
        GuideSection("Scoring", "If the side that chose trump takes 3 or 4 tricks it scores 1 point, and 2 for all five (4 if going alone). If it takes fewer than 3 it is euchred, and the other side scores 2."),
    )

    private const val BID1 = "order"
    private const val BID2 = "call"
    private const val BURY = "bury"
    private const val UP = "up"
    private const val MAKER = "maker"
    private const val PASSES = "passes"
    private const val ALONE = "alone"

    override fun deck(): List<Card> = Decks.standard().filter { it.rank == Rank.ACE || it.rank.value >= 9 }

    private fun sameColour(a: Suit) = when (a) { Suit.SPADES -> Suit.CLUBS; Suit.CLUBS -> Suit.SPADES; Suit.HEARTS -> Suit.DIAMONDS; Suit.DIAMONDS -> Suit.HEARTS; Suit.STARS -> error("no stars in Euchre") }
    fun isRight(s: GameState, c: Card) = c.rank == Rank.JACK && c.suit == trump(s)
    fun isLeft(s: GameState, c: Card) = c.rank == Rank.JACK && trump(s)?.let { c.suit == sameColour(it) } == true

    override fun suitOf(s: GameState, c: Card): Suit = if (isLeft(s, c)) trump(s)!! else c.suit!!

    override fun power(s: GameState, c: Card, led: Suit): Int = when {
        isRight(s, c) -> 300
        isLeft(s, c) -> 299
        c.suit == trump(s) -> 100 + high(c.rank)
        suitOf(s, c) == led -> high(c.rank)
        else -> -1
    }

    private fun upcard(s: GameState): Card? = s.zone(GameState.DECK)!!.cards.lastOrNull()?.takeIf { it.up }?.let { s.card(it.id) }
    private fun upSuit(s: GameState) = suitOf(s.vars[UP])
    private fun maker(s: GameState) = s.vars[MAKER]
    private fun passes(s: GameState) = s.vars[PASSES]?.toIntOrNull() ?: 0
    override fun sitsOut(s: GameState, p: String) = s.vars[ALONE]?.let { partner(s, it) == p } == true

    /** [maker] goes alone: their partner's cards go face down on the discard pile. */
    private fun bench(s: GameState, maker: String): GameState {
        val mate = partner(s, maker)!!
        val h = s.handOf(mate)!!
        val d = s.zone(GameState.DISCARD)!!
        return s.withVar(ALONE, maker).withZone(d.copy(cards = d.cards + h.cards.map { it.copy(up = false) })).withZone(h.copy(cards = emptyList()))
    }

    /** What each player said while choosing trump this hand, for their seat label. */
    private fun said(p: String) = "said:$p"

    override fun startHand(s: GameState): GameState {
        val deck = s.zone(GameState.DECK)!!
        val top = deck.cards.last()
        return s.withZone(deck.copy(cards = deck.cards.dropLast(1) + top.copy(up = true)))
            .withVar(PHASE, BID1).withVar(UP, letter(s.card(top.id).suit!!)).copy(turn = s.nextPlayer(dealer(s)))
    }

    /** Trump is set: the kitty is put away and play starts left of the dealer. */
    private fun startPlay(s: GameState): GameState {
        val deck = s.zone(GameState.DECK)!!
        val discard = s.zone(GameState.DISCARD)!!
        return s.withZone(discard.copy(cards = discard.cards + deck.cards.map { it.copy(up = false) })).withZone(deck.copy(cards = emptyList()))
            .withVar(PHASE, PLAY).withVar(PASSES, null).let { it.copy(turn = nextActive(it, dealer(it))) }
    }

    override fun checkPhase(s: GameState, a: Action): Reason? {
        if (a.by != s.turn) return GameRules.notYourTurn
        return when (s.vars[PHASE]) {
            BID1 -> if (a is Action.Choose && (a.choice == "order" || a.choice == "alone" || a.choice == "pass")) null else Reason("bid", "Order up the turned card or pass.")
            BID2 -> when {
                a !is Action.Choose -> Reason("bid", "Name a trump suit or pass.")
                a.choice == "pass" -> if (a.by == dealer(s)) Reason("stuck", "The dealer has to name a suit.") else null
                a.choice == "call" || a.choice == "callalone" -> when (suitOf(a.value)) {
                    null -> Reason("bad_suit", "Choose spades, hearts, clubs or diamonds.")
                    upSuit(s) -> Reason("turned_down", "That suit was turned down. Name another.")
                    else -> null
                }
                else -> Reason("bid", "Name a trump suit or pass.")
            }
            BURY -> when {
                a !is Action.Move || a.cards.size != 1 || a.to != GameState.DISCARD -> Reason("bury", "Put one card face down on the discard pile.")
                s.zoneOf(a.cards.single())?.id != GameState.handId(a.by) -> Reason("not_yours", "Bury a card from your hand.")
                else -> null
            }
            else -> GameRules.notInThisGame
        }
    }

    override fun choosePhase(s: GameState, a: Action.Choose): Pair<GameState, Summary>? = when (a.choice) {
        // Going alone with the dealer as partner: the dealer sits out, so nobody picks up the turned card.
        "alone" -> if (partner(s, a.by) == dealer(s)) startPlay(bench(s, a.by).withVar(TRUMP, s.vars[UP]).withVar(MAKER, a.by)) to Summary("suit", a.by)
            else choosePhase(bench(s, a.by), a.copy(choice = "order"))
        "callalone" -> startPlay(bench(s, a.by).withVar(TRUMP, a.value).withVar(MAKER, a.by)) to Summary("suit", a.by)
        "order" -> {
            // The dealer picks up the turned card and buries one.
            val deck = s.zone(GameState.DECK)!!
            val d = dealer(s)
            val hand = s.handOf(d)!!
            val top = deck.cards.last()
            s.withVar(TRUMP, s.vars[UP]).withVar(MAKER, a.by)
                .withZone(deck.copy(cards = deck.cards.dropLast(1))).withZone(hand.copy(cards = hand.cards + top.copy(up = false)))
                .withVar(PHASE, BURY).copy(turn = d) to Summary("move", a.by, GameState.DECK, GameState.handId(d), listOf(top.id))
        }
        "call" -> startPlay(s.withVar(TRUMP, a.value).withVar(MAKER, a.by)) to Summary("suit", a.by)
        "pass" -> {
            val n = passes(s) + 1
            if (s.vars[PHASE] == BID1 && n >= 4) {
                // Everyone passed: turn the card down and bid again.
                val deck = s.zone(GameState.DECK)!!
                s.withZone(deck.copy(cards = deck.cards.dropLast(1) + deck.cards.last().copy(up = false)))
                    .copy(vars = s.vars.filterKeys { !it.startsWith("said:") }).withVar(PHASE, BID2).withVar(PASSES, "0").copy(turn = s.nextPlayer(dealer(s))) to Summary("flip", a.by, cards = listOf(deck.cards.last().id))
            } else s.withVar(PASSES, "$n").withVar(said(a.by), "passed").copy(turn = s.nextPlayer(a.by)) to Summary("pass", a.by)
        }
        else -> null
    }

    override fun afterPhase(s: GameState, a: Action, summary: Summary): GameState =
        if (s.vars[PHASE] == BURY && a is Action.Move) s.zone(GameState.DISCARD)!!.let { d -> startPlay(s.withZone(d.copy(cards = d.cards.map { it.copy(up = false) }))) } else s

    override fun scoreHand(s: GameState): GameState {
        val m = maker(s)!!
        val t = team(s, m)
        val took = teamOf(s, t).sumOf { tricksTaken(s, it) }
        val alone = s.vars[ALONE] != null
        val (winTeam, pts, words) = when {
            took == 5 && alone -> Triple(t, 4, "${name(s, m)} took all five alone: 4 points.")
            took == 5 -> Triple(t, 2, "${teamName(s, t, null)} took all five: 2 points.")
            took >= 3 && alone -> Triple(t, 1, "${name(s, m)} made it alone with $took tricks: 1 point.")
            took >= 3 -> Triple(t, 1, "${teamName(s, t, null)} made it with $took tricks: 1 point.")
            alone -> Triple(1 - t, 2, "${name(s, m)} was euchred going alone, with $took: 2 points to ${teamName(s, 1 - t, null)}.")
            else -> Triple(1 - t, 2, "${teamName(s, t, null)} were euchred with $took: 2 points to ${teamName(s, 1 - t, null)}.")
        }
        val scores = s.scores.toMutableMap()
        teamOf(s, winTeam).forEach { scores[it] = (scores[it] ?: 0) + pts }
        var next = s.copy(scores = scores).withVar(RESULT, words)
        if (scores.getValue(teamOf(s, winTeam).first()) >= target) next = next.copy(over = true, winners = teamOf(s, winTeam))
        return next
    }

    override fun optionsPhase(s: GameState, p: String): List<Option> {
        if (s.turn != p) return emptyList()
        val (good, suit) = judge(s, p)
        return when (s.vars[PHASE]) {
            BID1 -> {
                val up = upcard(s)!!
                val dealerWord = if (p == dealer(s)) "Pick up" else "Order up"
                listOf(
                    Option("$dealerWord ${cardName(up)}", Action.Choose(p, "order"), primary = good && !lone(s, p, suit)),
                    Option("$dealerWord alone", Action.Choose(p, "alone"), primary = good && lone(s, p, suit)),
                    Option("Pass", Action.Choose(p, "pass"), primary = !good),
                )
            }
            // Going alone is offered in the strongest suit (any suit may be named alone).
            BID2 -> Suit.standard.filter { it != upSuit(s) }.map {
                Option("${suitSymbol(it)} ${suitName(it).replaceFirstChar { c -> c.uppercase() }}", Action.Choose(p, "call", letter(it)), primary = good && it == suit && !lone(s, p, suit))
            } + Option("${suitSymbol(suit)} alone", Action.Choose(p, "callalone", letter(suit)), primary = good && lone(s, p, suit)) +
                if (p == dealer(s)) emptyList() else listOf(Option("Pass", Action.Choose(p, "pass"), primary = !good))
            BURY -> {
                val bury = buryPick(s, p)
                hand(s, p).map { c -> Option("Bury", Action.Move(p, listOf(c.id), GameState.DISCARD, up = false), cards = listOf(c.id), primary = c == bury) }
            }
            else -> emptyList()
        }
    }

    override fun hintPhase(s: GameState, p: String): Hint? {
        if (s.turn != p) return null
        val (good, suit) = judge(s, p)
        return when (s.vars[PHASE]) {
            BID1 -> Hint(when {
                good && lone(s, p, suit) -> "Your ${suitName(suit)} are strong enough to take all five without your partner: go alone for 4 points."
                good -> "You hold enough ${suitName(upSuit(s)!!)} to make it: order it up."
                else -> "Not enough ${suitName(upSuit(s)!!)} for three tricks. Pass."
            })
            BID2 -> Hint(when {
                good && lone(s, p, suit) -> "Your ${suitName(suit)} are strong enough to go alone for 4 points."
                good || p == dealer(s) -> "Your strongest suit is ${suitName(suit)}. Name it."
                else -> "No suit is strong enough. Pass."
            })
            BURY -> buryPick(s, p).let { Hint("Bury your weakest card that isn't trump: ${cardName(it)}. Burying the only card of a suit is even better.", listOf(it.id)) }
            else -> null
        }
    }

    override fun statusPhase(s: GameState, viewer: String?): String {
        val turn = s.turn
        val you = turn == viewer
        return when (s.vars[PHASE]) {
            BID1 -> upcard(s)!!.let { up ->
                if (you) "Order up the ${cardName(up)} to make ${suitName(up.suit!!)} trump, or pass." else "${name(s, turn)} is deciding on the ${cardName(up)}."
            }
            BID2 -> if (you) (if (turn == dealer(s)) "Everyone passed: you have to name trump." else "Name trump (not ${suitName(upSuit(s)!!)}) or pass.") else "${name(s, turn)} is choosing trump."
            BURY -> if (you) "Trump is ${suitName(trump(s)!!)}. Bury one card face down." else "${name(s, turn)} is burying a card."
            else -> ""
        }
    }

    override fun badgePhase(s: GameState, p: String): String? {
        val mk = if (maker(s) == p) "made ${trump(s)?.let(::suitSymbol)}" else null
        val dl = if (dealer(s) == p) "dealer" else null
        return when (s.vars[PHASE]) {
            BID1, BID2, BURY -> listOfNotNull(mk ?: s.vars[said(p)] ?: if (s.turn == p) "thinking" else null, dl).joinToString(" · ").ifEmpty { null }
            else -> if (sitsOut(s, p)) "sitting out" else listOfNotNull("took ${tricksTaken(s, p)}", mk, if (s.vars[ALONE] == p) "alone" else null).joinToString(" · ")
        }
    }

    // ------------------------------------------------------------------ computer players

    /** How strong [h] is with [t] as trump: bowers and high trumps count most, off-suit aces a little. */
    private fun strength(h: List<Card>, t: Suit): Double = h.sumOf { c ->
        when {
            c.rank == Rank.JACK && c.suit == t -> 3.0
            c.rank == Rank.JACK && c.suit == sameColour(t) -> 2.5
            c.suit == t -> when (c.rank) { Rank.ACE -> 2.0; Rank.KING -> 1.5; Rank.QUEEN -> 1.2; else -> 1.0 }
            c.rank == Rank.ACE -> 1.0
            else -> 0.0
        }
    }

    /** Whether [p] should take trump now, and the best suit to name. */
    fun judge(s: GameState, p: String): Pair<Boolean, Suit> {
        val h = hand(s, p)
        val up = upcard(s)
        return when (s.vars[PHASE]) {
            BID1 -> {
                val t = up!!.suit!!
                // The dealer's side gets the turned card: count it for the dealer, a little for the partner.
                val bonus = when (p) { dealer(s) -> strength(listOf(up), t); partner(s, dealer(s)) -> 0.8; else -> if (team(s, p) != team(s, dealer(s))) -0.5 else 0.0 }
                (strength(h, t) + bonus >= 6.5) to t
            }
            else -> {
                val best = Suit.standard.filter { it != upSuit(s) }.maxBy { strength(h, it) }
                (strength(h, best) >= 6.0) to best
            }
        }
    }

    /** Whether [p]'s hand, with [t] as trump, is strong enough to try for all five tricks alone. */
    fun lone(s: GameState, p: String, t: Suit): Boolean {
        val h = hand(s, p) + if (s.vars[PHASE] == BID1 && p == dealer(s)) listOfNotNull(upcard(s)) else emptyList()
        val trumps = h.count { it.suit == t || (it.rank == Rank.JACK && it.suit == sameColour(t)) }
        return strength(h, t) >= 9.5 && trumps >= 4
    }

    fun buryPick(s: GameState, p: String): Card {
        val h = hand(s, p)
        val off = h.filter { suitOf(s, it) != trump(s) && it.rank != Rank.ACE }
        if (off.isEmpty()) return h.minBy { strength(s, it) }
        // Prefer making a suit void: a lone low card goes first.
        val counts = off.groupingBy { it.suit }.eachCount()
        return off.minBy { (counts.getValue(it.suit) * 20) + high(it.rank) }
    }

    override fun botPhase(s: GameState, p: String): Action? {
        if (s.turn != p) return null
        val (good, suit) = judge(s, p)
        return when (s.vars[PHASE]) {
            BID1 -> Action.Choose(p, if (good && lone(s, p, suit)) "alone" else if (good) "order" else "pass")
            BID2 -> if (good || p == dealer(s)) Action.Choose(p, if (lone(s, p, suit)) "callalone" else "call", letter(suit)) else Action.Choose(p, "pass")
            BURY -> Action.Move(p, listOf(buryPick(s, p).id), GameState.DISCARD, up = false)
            else -> null
        }
    }

    override fun pick(s: GameState, p: String): Card {
        // The side that chose trump leads trump to draw the others' out; everyone wants tricks.
        if (ledSuit(s) == null && maker(s) == p) legal(s, p).filter { suitOf(s, it) == trump(s) }.maxByOrNull { power(s, it, trump(s)!!) }
            ?.takeIf { isRight(s, it) || isBoss(s, it) }?.let { return it }
        return playToWin(s, p)
    }
}
