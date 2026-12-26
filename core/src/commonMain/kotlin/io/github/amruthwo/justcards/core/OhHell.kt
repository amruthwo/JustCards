// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.name
import io.github.amruthwo.justcards.core.GameRules.suitSymbol

/**
 * Oh Hell!, 3 to 7 players, each for themselves. The hands shrink by a card each deal, down to one card, then grow
 * back ([schedule]). After the deal the next card is turned up for trump. Everyone bids the exact number of tricks
 * they'll take; the dealer bids last and may not make the bids add up to the number of cards (so someone must miss).
 * Making your bid exactly scores 10 plus the bid; missing scores nothing. Highest total after the last hand wins.
 *
 * vars: "bid:<player>" = their bid. The trump card lies face up on the deck.
 */
object OhHell : TrickGame() {
    override val id = "oh-hell"
    override val name = "Oh Hell!"
    override val players = 3..7
    override val fillTo = 4
    override val group = Games.TRICKS
    override val target = 0
    override val blurb = "Bid exactly how many tricks you'll take. Not one more, not one less."
    override val guide = listOf(
        GuideSection("Goal", "Take exactly the number of tricks you bid, hand after hand. Highest score after the last hand wins."),
        GuideSection("The hands", "The first hand has 7 cards each (fewer with 6 or 7 players). Each hand after that has one card fewer, down to a single card, then they grow back up to 7."),
        GuideSection("Trump", "After the deal, the next card of the deck is turned face up. Its suit is trump for this hand: any trump beats every card of the other suits."),
        GuideSection("Bidding", "Starting left of the dealer, everyone says how many tricks they'll take. The dealer bids last and can't make the bids add up to the number of cards in a hand, so somebody will always miss."),
        GuideSection("Tricks", "The player left of the dealer leads. Follow the suit led if you can; if you can't, play a trump or anything else. The highest trump, or else the highest card of the suit led, takes the trick. Aces are high."),
        GuideSection("Scoring", "Take exactly your bid and score 10 plus your bid (a bid of 0 made is worth 10). Miss it, over or under, and score nothing for the hand."),
    )

    private const val BID = "bid"
    fun bidKey(p: String) = "bid:$p"
    fun bidOf(s: GameState, p: String) = s.vars[bidKey(p)]?.toIntOrNull()

    /** Cards per hand, deal by deal: from the most down to 1 and back up again. */
    fun schedule(players: Int): List<Int> {
        val most = minOf(7, 51 / players)
        return (most downTo 1).toList() + (2..most).toList()
    }

    override fun cardsFor(s: GameState): Int {
        val list = schedule(s.players.size)
        return list[((s.vars[ROUND]?.toIntOrNull() ?: 1) - 1).coerceIn(0, list.size - 1)]
    }

    override fun startHand(s: GameState): GameState {
        // Turn up the next card for trump.
        val deck = s.zone(GameState.DECK)!!
        val top = deck.cards.last()
        val trump = s.card(top.id).suit!!
        return s.withZone(deck.copy(cards = deck.cards.dropLast(1) + top.copy(up = true)))
            .withVar(TRUMP, letter(trump)).withVar(PHASE, BID).copy(turn = s.nextPlayer(dealer(s)))
    }

    /** The bid the dealer may not make, or null for the others. */
    fun hook(s: GameState, p: String): Int? {
        if (p != dealer(s)) return null
        val others = s.players.filter { it.id != p }.sumOf { bidOf(s, it.id) ?: 0 }
        return (cardsFor(s) - others).takeIf { it >= 0 }
    }

    override fun checkPhase(s: GameState, a: Action): Reason? {
        if (s.vars[PHASE] != BID) return GameRules.notInThisGame
        if (a.by != s.turn) return GameRules.notYourTurn
        if (a !is Action.Choose || a.choice != "bid") return Reason("bid_first", "Bid first: how many tricks will you take?")
        val n = a.value?.toIntOrNull() ?: return Reason("bad_bid", "Bid a number of tricks.")
        if (n !in 0..cardsFor(s)) return Reason("bad_bid", "Bid from 0 to ${cardsFor(s)}.")
        if (n == hook(s, a.by)) return Reason("hook", "As dealer you can't bid $n: the bids would add up to ${cardsFor(s)}, and someone has to miss.")
        return null
    }

    override fun choosePhase(s: GameState, a: Action.Choose): Pair<GameState, Summary>? {
        if (a.choice != "bid") return null
        var next = s.withVar(bidKey(a.by), a.value)
        val all = next.players.all { bidOf(next, it.id) != null }
        next = if (all) next.withVar(PHASE, PLAY).copy(turn = next.nextPlayer(dealer(next))) else next.copy(turn = next.nextPlayer(a.by))
        return next to Summary("bid", a.by)
    }

    override fun scoreHand(s: GameState): GameState {
        val scores = s.scores.toMutableMap()
        val lines = s.players.map { p ->
            val bid = bidOf(s, p.id) ?: 0
            val took = tricksTaken(s, p.id)
            val got = if (bid == took) 10 + bid else 0
            scores[p.id] = (scores[p.id] ?: 0) + got
            "${p.name} ${if (bid == took) "made $bid, +$got" else "bid $bid, took $took"}"
        }
        var next = s.copy(scores = scores).withVar(RESULT, lines.joinToString("; ") + ".")
        if ((s.vars[ROUND]?.toIntOrNull() ?: 1) >= schedule(s.players.size).size) {
            val best = scores.values.max()
            next = next.copy(over = true, winners = scores.filterValues { it == best }.keys.toList())
        }
        return next
    }

    override fun optionsPhase(s: GameState, p: String): List<Option> {
        if (s.vars[PHASE] != BID || s.turn != p) return emptyList()
        val suggest = estimate(s, p)
        val banned = hook(s, p)
        return (0..cardsFor(s)).map { n ->
            Option("$n", Action.Choose(p, "bid", "$n"), n != banned, if (n == banned) "The bids can't add up to ${cardsFor(s)}." else null, primary = n == suggest)
        }
    }

    override fun hintPhase(s: GameState, p: String): Hint? {
        if (s.vars[PHASE] != BID || s.turn != p) return null
        val n = estimate(s, p)
        val banned = hook(s, p)?.let { " You can't bid $it." }.orEmpty()
        return Hint("Count aces, high trumps and kings you can protect. That's about $n.$banned")
    }

    override fun statusPhase(s: GameState, viewer: String?): String {
        if (s.vars[PHASE] != BID) return ""
        val t = trump(s)?.let { " Trump: ${suitSymbol(it)}." }.orEmpty()
        val bids = s.players.sumOf { bidOf(s, it.id) ?: 0 }
        val cards = cardsFor(s)
        return if (s.turn == viewer) "Your bid: $cards card${if (cards == 1) "" else "s"}, bids so far $bids.$t" else "${name(s, s.turn)} is bidding.$t"
    }

    override fun badgePhase(s: GameState, p: String): String? {
        val b = bidOf(s, p)
        return when {
            s.vars[PHASE] == BID -> b?.let { "bid $it" } ?: if (s.turn == p) "bidding" else null
            b == null -> null
            else -> "bid $b · took ${tricksTaken(s, p)}"
        }
    }

    // ------------------------------------------------------------------ computer players

    /** Likely tricks: aces, high trumps, protected kings, and trumps to ruff short suits; never the banned bid. */
    fun estimate(s: GameState, p: String): Int {
        val h = hand(s, p)
        val t = trump(s)
        var e = 0.0
        val bySuit = h.groupBy { it.suit!! }
        for ((suit, cards) in bySuit) {
            val ranks = cards.map { high(it.rank) }
            if (suit == t) {
                e += ranks.count { it >= 12 } * 0.9 + (cards.size - 2).coerceAtLeast(0) * 0.5
            } else {
                if (14 in ranks) e += 0.85
                if (13 in ranks && cards.size >= 2) e += 0.5
            }
        }
        val trumps = bySuit[t]?.size ?: 0
        if (trumps >= 2) e += Suit.standard.count { it != t && (bySuit[it]?.size ?: 0) == 0 } * 0.5
        // Few cards each: high cards are worth less when there are fewer tricks to win.
        val cards = cardsFor(s)
        var n = (e * (if (cards <= 3) 0.8 else 1.0)).let { kotlin.math.round(it).toInt() }.coerceIn(0, cards)
        if (n == hook(s, p)) n = if (n > 0 && e < n) n - 1 else if (n < cards) n + 1 else n - 1
        return n
    }

    override fun botPhase(s: GameState, p: String): Action? =
        if (s.vars[PHASE] == BID && s.turn == p) Action.Choose(p, "bid", estimate(s, p).toString()) else null

    override fun pick(s: GameState, p: String): Card {
        val bid = bidOf(s, p) ?: 0
        return playToWin(s, p, wantTricks = tricksTaken(s, p) < bid)
    }

    override fun why(s: GameState, p: String, c: Card): String {
        val bid = bidOf(s, p) ?: return super.why(s, p, c)
        val took = tricksTaken(s, p)
        return when {
            took >= bid -> "You have your $bid, so try not to take more."
            else -> "You need ${bid - took} more trick${if (bid - took == 1) "" else "s"}. " + super.why(s, p, c)
        }.trim()
    }

    override fun status(state: GameState, viewer: String?): String {
        val base = super.status(state, viewer)
        if (state.vars[PHASE] != PLAY) return base
        val cards = cardsFor(state)
        return "$base Hand ${state.vars[ROUND]} of ${schedule(state.players.size).size}, $cards card${if (cards == 1) "" else "s"}."
    }
}
