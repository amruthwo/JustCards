// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.name

/**
 * Spades, 4 players in two partnerships (partners sit across). Spades are always trump. Everyone bids how many
 * tricks they'll take; a partnership that takes at least its combined bid scores 10 a trick bid plus 1 for each
 * extra trick ("bag"), and loses 10 a trick bid if it falls short. Every 10 bags cost 100. A nil bid (zero) is
 * worth 100 if that player takes no tricks, and costs 100 if they take any. Spades can't be led until one has been
 * played on another suit. First partnership to [target] wins.
 *
 * vars: "bid:<player>" = their bid, "bags:<0|1>" = each partnership's bags so far (kept between hands).
 */
object Spades : TrickGame() {
    override val id = "spades"
    override val name = "Spades"
    override val target = 300
    override val partners = true
    override val blurb = "Partners bid their tricks and make them. Spades are always trump."
    override val guide = listOf(
        GuideSection("Goal", "Play with the partner sitting across from you. Together, take the number of tricks you bid. The first partnership to 300 points wins."),
        GuideSection("Bidding", "After the deal, everyone bids how many tricks they think they'll take. Your bid and your partner's are added together. A bid of Nil means you promise to take no tricks at all."),
        GuideSection("Tricks", "The player left of the dealer leads. Everyone follows the suit led if they can. If you can't, you may play a spade, which is trump and beats every other suit, or throw away any card. The highest spade, or the highest card of the suit led, takes the trick."),
        GuideSection("Spades are held back", "You can't lead a spade until one has been played on another suit, unless spades are all you have."),
        GuideSection("Scoring", "Make your bid and score 10 points for each trick bid, plus 1 for each extra trick. Miss it and lose 10 for each trick bid. Extra tricks pile up as bags: every 10 bags cost 100 points. A Nil scores 100 if you take no tricks and costs 100 if you take any."),
    )

    private const val BID = "bid"
    fun bidKey(p: String) = "bid:$p"
    private fun bags(t: Int) = "bags:$t"
    fun bidOf(s: GameState, p: String) = s.vars[bidKey(p)]?.toIntOrNull()

    override fun keeps(key: String) = key.startsWith("bags:")

    override fun startHand(s: GameState) = s.withVar(PHASE, BID).withVar(TRUMP, "S").copy(turn = s.nextPlayer(dealer(s)))

    override fun checkPhase(s: GameState, a: Action): Reason? {
        if (s.vars[PHASE] != BID) return GameRules.notInThisGame
        if (a.by != s.turn) return GameRules.notYourTurn
        if (a !is Action.Choose || a.choice != "bid") return Reason("bid_first", "Bid first: how many tricks will you take?")
        return if (a.value?.toIntOrNull() in 0..13) null else Reason("bad_bid", "Bid from Nil to 13.")
    }

    override fun choosePhase(s: GameState, a: Action.Choose): Pair<GameState, Summary>? {
        if (a.choice != "bid") return null
        var next = s.withVar(bidKey(a.by), a.value)
        val all = next.players.all { bidOf(next, it.id) != null }
        next = if (all) next.withVar(PHASE, PLAY).copy(turn = next.nextPlayer(dealer(next))) else next.copy(turn = next.nextPlayer(a.by))
        return next to Summary("bid", a.by)
    }

    override fun leadRule(s: GameState, p: String, c: Card, hand: List<Card>): Reason? =
        if (c.suit == Suit.SPADES && s.vars[BROKEN] == null && hand.any { it.suit != Suit.SPADES })
            Reason("not_broken", "Spades can't be led until one has been played on another suit.") else null

    override fun onPlayed(s: GameState, p: String, c: Card) = if (c.suit == Suit.SPADES) s.withVar(BROKEN, "1") else s

    override fun scoreHand(s: GameState): GameState {
        var next = s
        val scores = s.scores.toMutableMap()
        val lines = mutableListOf<String>()
        for (t in 0..1) {
            val members = teamOf(s, t)
            var delta = 0
            var newBags = 0
            val parts = mutableListOf<String>()
            for (m in members.filter { bidOf(s, it) == 0 }) {
                val took = tricksTaken(s, m)
                if (took == 0) { delta += 100; parts += "${name(s, m)}'s nil made" } else { delta -= 100; newBags += took; parts += "${name(s, m)}'s nil failed" }
            }
            val bidders = members.filter { (bidOf(s, it) ?: 0) > 0 }
            val bid = bidders.sumOf { bidOf(s, it)!! }
            val took = bidders.sumOf { tricksTaken(s, it) }
            if (bid > 0) {
                if (took >= bid) { delta += bid * 10 + (took - bid); newBags += took - bid; parts.add(0, "bid $bid, took $took") }
                else { delta -= bid * 10; parts.add(0, "bid $bid, took $took, set") }
            }
            var bagTotal = (s.vars[bags(t)]?.toIntOrNull() ?: 0) + newBags
            if (bagTotal >= 10) { delta -= 100; bagTotal -= 10; parts += "10 bags, −100" }
            next = next.withVar(bags(t), bagTotal.toString())
            val total = (s.scores[members.first()] ?: 0) + delta
            members.forEach { scores[it] = total }
            lines += "${members.joinToString(" and ") { name(s, it) }}: ${parts.joinToString(", ")}: ${if (delta >= 0) "+" else "−"}${kotlin.math.abs(delta)}."
        }
        next = next.copy(scores = scores).withVar(RESULT, lines.joinToString(" "))
        val a = scores[teamOf(s, 0).first()]!!
        val b = scores[teamOf(s, 1).first()]!!
        if (maxOf(a, b) >= target && a != b) next = next.copy(over = true, winners = teamOf(s, if (a > b) 0 else 1))
        return next
    }

    override fun optionsPhase(s: GameState, p: String): List<Option> {
        if (s.vars[PHASE] != BID || s.turn != p) return emptyList()
        val suggest = estimate(s, p)
        return (0..13).map { n -> Option(if (n == 0) "Nil" else "$n", Action.Choose(p, "bid", "$n"), primary = n == suggest) }
    }

    override fun hintPhase(s: GameState, p: String): Hint? {
        if (s.vars[PHASE] != BID || s.turn != p) return null
        val n = estimate(s, p)
        val partnerBid = partner(s, p)?.let { bidOf(s, it) }?.let { " Your partner bid ${if (it == 0) "nil" else "$it"}." }.orEmpty()
        return Hint("Count your sure tricks: aces, kings with a guard, and high or extra spades. That's about $n.$partnerBid")
    }

    override fun statusPhase(s: GameState, viewer: String?): String {
        if (s.vars[PHASE] != BID) return ""
        return if (s.turn == viewer) "Your bid: how many tricks will you take?" else "${name(s, s.turn)} is bidding."
    }

    override fun badgePhase(s: GameState, p: String): String? {
        val b = bidOf(s, p)
        return when {
            s.vars[PHASE] == BID -> b?.let { if (it == 0) "nil" else "bid $it" } ?: if (s.turn == p) "bidding" else null
            b == null -> null
            else -> "${if (b == 0) "nil" else "bid $b"} · took ${tricksTaken(s, p)}"
        }
    }

    // ------------------------------------------------------------------ computer players

    /** A plain count of likely tricks; 0 (nil) only for a hand with nothing in it. */
    fun estimate(s: GameState, p: String): Int {
        val h = hand(s, p)
        val bySuit = h.groupBy { it.suit!! }
        var t = 0.0
        for ((suit, cards) in bySuit) {
            val ranks = cards.map { high(it.rank) }.toSet()
            if (suit == Suit.SPADES) {
                if (14 in ranks) t += 1
                if (13 in ranks) t += if (cards.size >= 2) 1.0 else 0.5
                if (12 in ranks && cards.size >= 3) t += 1
                t += (cards.size - 3).coerceAtLeast(0) * 0.8
            } else {
                if (14 in ranks) t += 1
                if (13 in ranks && cards.size >= 2) t += 0.8
                if (12 in ranks && cards.size >= 3) t += 0.4
            }
        }
        val spades = bySuit[Suit.SPADES]?.size ?: 0
        // Short suits let spades take tricks.
        for (suit in listOf(Suit.HEARTS, Suit.CLUBS, Suit.DIAMONDS)) {
            val n = bySuit[suit]?.size ?: 0
            if (spades >= 2 && n == 0) t += 1.0 else if (spades >= 2 && n == 1) t += 0.5
        }
        val highCards = h.count { high(it.rank) >= 12 }
        if (t < 0.6 && highCards == 0 && spades <= 2 && h.filter { it.suit == Suit.SPADES }.all { high(it.rank) < 10 }) return 0
        return t.toInt().coerceIn(1, 13)
    }

    override fun botPhase(s: GameState, p: String): Action? =
        if (s.vars[PHASE] == BID && s.turn == p) Action.Choose(p, "bid", estimate(s, p).toString()) else null

    override fun pick(s: GameState, p: String): Card {
        val nil = bidOf(s, p) == 0
        val t = team(s, p)
        val members = teamOf(s, t).filter { bidOf(s, it) != 0 }
        val need = members.sumOf { bidOf(s, it) ?: 0 } - members.sumOf { tricksTaken(s, it) }
        // A nil bidder plays to lose; their partner covers for them; enough tricks already means duck to avoid bags.
        val partnerNil = partner(s, p)?.let { bidOf(s, it) == 0 } == true
        return playToWin(s, p, wantTricks = !nil && (need > 0 || partnerNil))
    }
}
