// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.pack.DealCount
import io.github.amruthwo.justcards.core.pack.Melder
import io.github.amruthwo.justcards.core.pack.PackRummyGame
import io.github.amruthwo.justcards.core.pack.Rummy
import io.github.amruthwo.justcards.core.pack.RummyDeck
import io.github.amruthwo.justcards.core.pack.RummyHands
import io.github.amruthwo.justcards.core.pack.RummyMelds
import io.github.amruthwo.justcards.core.pack.RummyOut
import io.github.amruthwo.justcards.core.pack.RummyParts
import io.github.amruthwo.justcards.core.pack.RummyScore
import io.github.amruthwo.justcards.core.pack.RummyWild
import io.github.amruthwo.justcards.core.pack.Selector
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RummyTemplateTest {
    private val five = RummyParts(
        deck = RummyDeck(DealCount(2), 6, listOf(Selector(rank = listOf("A", "2")))),
        hands = RummyHands(from = 3, to = 13), wild = RummyWild(true, "hand-size"), melds = RummyMelds(3, 3, true, 1),
        out = RummyOut("whole-hand", true), score = RummyScore(mapOf("J" to 11, "Q" to 12, "K" to 13), wild = 20, joker = 50),
    )
    private val rummy = PackRummyGame("pack:t", "5-Star Rummy", five)
    private val people = listOf(Player("a", "Ann"), Player("b", "Ben"), Player("c", "Cy"))
    private var next = 1000
    private fun c(t: String): Card = if (t == "JK") Card(next++, Rank.JOKER, null)
        else Card(next++, Rank.standard.first { it.label == t.dropLast(1) }, Suit.entries.first { it.code == t.takeLast(1) })
    private fun cs(s: String) = s.split(" ").map(::c)
    private fun names(l: List<Card>?) = l?.joinToString(" ")

    private fun GameState.with(a: Action): Outcome = Engine.apply(this, a, rummy)
    private fun GameState.ok(a: Action): GameState = when (val o = with(a)) {
        is Outcome.Applied -> o.state
        is Outcome.Rejected -> error("rejected ${o.reason.code}: ${o.reason.message} for $a")
    }
    private fun GameState.no(a: Action): String = (with(a) as? Outcome.Rejected)?.reason?.code ?: error("allowed: $a")

    /** A game in round [round] whose hands are exactly [hands] (cards taken from the real deck), a's turn. */
    private fun table(round: Int, vararg hands: String, top: String? = null): GameState {
        var s = rummy.setup(1, people.take(hands.size)).withVar("round", "$round").withVar("wild", Rank.standard[round + 1].label).copy(turn = "a")
        val pool = s.cards.values.sortedBy { it.id }.toMutableList()
        fun take(t: String): Placed { val i = pool.indexOfFirst { it.toString() == (if (t == "JK") "BJ" else t) }.let { if (it < 0 && t == "JK") pool.indexOfFirst { c -> c.rank == Rank.JOKER } else it }; return Placed(pool.removeAt(i).id, false) }
        val dealt = hands.map { h -> h.split(" ").map(::take) }
        val up = top?.let(::take) ?: Placed(pool.removeAt(0).id, false)
        s.players.forEachIndexed { i, p -> s = s.withZone(s.handOf(p.id)!!.copy(cards = dealt[i])) }
        return s.withZone(s.zone("discard")!!.copy(cards = listOf(up.copy(up = true)))).withZone(s.zone("deck")!!.copy(cards = pool.map { Placed(it.id, false) }))
    }
    private fun GameState.ids(p: String, t: String): List<Int> { val h = rummy.hand(this, p).toMutableList(); return t.split(" ").map { n -> h.first { it.toString() == n }.also { h.remove(it) }.id } }
    private fun GameState.draw(p: String) = ok(Action.Draw(p, "deck", GameState.handId(p)))
    private fun GameState.meld(p: String, t: String) = ok(Action.Move(p, ids(p, t), GameState.handId(p)))
    private fun GameState.discard(p: String, id: Int) = ok(Action.Move(p, listOf(id), "discard"))
    private fun GameState.newest(p: String) = rummy.hand(this, p).last().id

    @Test fun theDeckHasFiveSuits() {
        assertEquals(65, Decks.fiveSuit().size)
        val d = Rummy.cards(five, 4, Rummy.FIVE_SUIT)
        assertEquals(116, d.size); assertEquals(116, d.map { it.id }.toSet().size)
        assertEquals(22, d.count { it.suit == Suit.STARS })
        assertEquals("[]", Rummy.problems(five, 2..7).toString())
        // Today's games still have four suits.
        assertEquals(52, Decks.standard().size); assertTrue(Decks.standard().none { it.suit == Suit.STARS })
    }

    @Test fun melds() {
        val m = Melder(five.melds, Rank.FIVE, 3, 13)
        assertNotNull(m.asSet(cs("7S 7H 7T")))
        assertNotNull(m.meld(cs("7S JK 5H")), "one real card is enough")
        assertNull(m.meld(cs("JK 5S 5H")), "a real card is needed")
        assertNull(m.meld(cs("7S 8H 9S")), "runs keep to one suit")
        assertEquals("7T 8T 9T", names(m.meld(cs("9T 7T 8T"))))
        assertEquals("7S 5H 9S", names(m.meld(cs("9S 7S 5H"))))
        assertEquals("4S 5S 6S", names(m.meld(cs("6S 5S 4S"))), "a wild card that fits as itself stays there")
        assertEquals("JS QS KS BJ".split(" ").toSet(), m.meld(cs("QS KS JK JS"))!!.map { it.toString() }.toSet(), "no card above the king: the wild goes below")
        assertEquals("BJ", m.meld(cs("QS KS JK JS"))!![0].toString())
        assertNull(m.asRun(cs("KS 3S 4S")))
        assertNull(m.asRun(cs("7S 7S 8S")))
        assertEquals("7 ×3", m.label(m.meld(cs("7S 7H JK"))!!))
        assertEquals("4–7", m.label(m.meld(cs("4S JK 6S 7S"))!!))
    }

    @Test fun thePlanIsRight() {
        // Against trying everything, on random small hands.
        val deck = Rummy.cards(five, 4, Rummy.FIVE_SUIT)
        val rng = SeededRandom(5)
        repeat(60) { t ->
            val w = Rank.standard[2 + t % 11]
            fun cost(c: Card) = if (c.rank == Rank.JOKER) 50 else if (c.rank == w) 20 else c.rank.value
            val m = Melder(five.melds, w, 3, 13, ::cost)
            val hand = deck.shuffledWith(rng).take(8)
            fun brute(l: List<Card>): Int {
                if (l.isEmpty()) return 0
                val rest = l.drop(1)
                var b = cost(l[0]) + brute(rest)
                for (mask in 1 until (1 shl rest.size)) {
                    val pick = rest.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
                    if (pick.size >= 2 && m.meld(pick + l[0]) != null) b = minOf(b, brute(rest - pick.toSet()))
                }
                return b
            }
            val plan = m.plan(hand)
            assertEquals(brute(hand), plan.left(), names(hand))
            val used = plan.melds().flatten()
            assertEquals(used.size, used.map { it.id }.toSet().size)
            assertEquals(plan.left(), (hand - used.toSet()).sumOf(::cost))
        }
    }

    @Test fun peopleMakeTheirOwnMelds() {
        var s = table(3, "7S 7H 7D 9C KT", "3S 6S 9S QH KD").draw("a")
        val drawn = s.newest("a")
        assertEquals("not_meld", s.no(Action.Move("a", s.ids("a", "7S 7H 9C"), "hand:a")))
        s = s.meld("a", "7S 7H 7D")
        assertEquals("7S 7H 7D", names(rummy.hand(s, "a").take(3)))
        // Only Ann knows, and nobody learns how many cards it was.
        val out = table(3, "7S 7H 7D 9C KT", "3S 6S 9S QH KD").draw("a").let { x -> x.with(Action.Move("a", x.ids("a", "7S 7H 7D"), "hand:a")) as Outcome.Applied }
        val ben = Views.of(out.state, "b", out.summary, rummy)
        assertTrue(ben.game!!.vars.keys.none { it.startsWith("mine") }); assertEquals(0, ben.last!!.count); assertTrue(ben.last.cards.isEmpty())
        assertTrue(Views.of(out.state, null, out.summary, rummy).game!!.vars.keys.none { it.startsWith("mine") })
        assertNotNull(Views.of(out.state, "a", out.summary, rummy).game!!.vars["mine"])
        // Sorting keeps the meld together; Split takes it apart.
        val sorted = s.ok(Action.Sort("a", "hand:a", SortMode.RANK))
        assertEquals(setOf("7S", "7H", "7D"), rummy.hand(sorted, "a").take(3).map { it.toString() }.toSet())
        val split = s.ok(Action.Choose("a", "split", s.ids("a", "7H").single().toString()))
        assertTrue(rummy.mine(split, "a").isEmpty())
        // Two cards over: discarding one isn't going out, and the turn passes.
        s = s.discard("a", drawn)
        assertEquals("b", s.turn); assertNull(s.vars["out"])
        // Ben may arrange his cards out of turn, but not play.
        assertEquals("not_your_turn", s.no(Action.Draw("a", "deck", "hand:a")))
        s.ok(Action.Choose("a", "split", s.ids("a", "7H").single().toString()))
    }

    @Test fun aLongerMeldAndTakingFromOne() {
        var s = table(4, "7S 7H 7D 7T 8S 9S QH", "3S 3H 3D 4S 4H 4D 6C").draw("a")
        s = s.meld("a", "7S 7H 7D")
        s = s.ok(Action.Move("a", s.ids("a", "7T"), "hand:a", index = 0))
        assertEquals(4, rummy.mine(s, "a").single().size)
        // The 7 of spades goes to the run; the three other sevens stay a set.
        s = s.meld("a", "7S 8S 9S")
        assertEquals(listOf(3, 3), rummy.mine(s, "a").map { it.size })
        assertEquals("no_fit", s.no(Action.Move("a", s.ids("a", "QH"), "hand:a", index = 0)))
    }

    @Test fun goingOutAndLastTurns() {
        var s = table(1, "7S 7H 7D", "9S 9H KD", "4C 6C QT").draw("a")
        val over = s.newest("a")
        assertTrue(rummy.options(s, "a").none { it.label == "Go out" && it.cards.isEmpty() }, "not before the meld is made")
        s = s.meld("a", "7S 7H 7D")
        assertEquals(listOf(over), (rummy.options(s, "a").first { it.label == "Go out" }.action as Action.Move).cards)
        s = s.discard("a", over)
        assertEquals("a", s.vars["out"]); assertEquals("b", s.turn); assertEquals("b,c", s.vars["lasts"])
        assertEquals("3", s.vars["groups"]); assertEquals("7 ×3", s.vars["labels"])
        assertTrue(rummy.hand(s, "a").isEmpty())
        // Ben draws a 9 (put there), melds nothing, and pays for the lot: nobody melds for him.
        val nine = s.cards.values.first { it.toString() == "9D" && s.zoneOf(it.id)?.id == "deck" }.id
        s = s.withZone(s.zone("deck")!!.let { z -> z.copy(cards = z.cards.filter { it.id != nine } + Placed(nine, false)) })
        s = s.draw("b")
        val melded = s.meld("b", "9S 9H 9D").let { x -> x.discard("b", x.ids("b", "KD").single()) }
        assertEquals("c", melded.turn); assertEquals("3,3", melded.vars["groups"])
        s = s.discard("b", s.ids("b", "KD").single()).draw("c").let { x -> x.discard("c", x.newest("c")) }
        assertEquals("scored", s.vars["phase"])
        assertEquals(0, s.scores["a"]); assertEquals(27, s.scores["b"]); assertEquals(22, s.scores["c"])
        assertEquals("27", s.vars["sheet:b"])
        s = s.ok(Action.Choose("b", "next"))
        assertEquals("4", s.vars["wild"]); assertEquals(4, s.handOf("c")!!.cards.size); assertNull(s.vars["groups"])
        assertEquals("b", s.turn.let { if (it == "c") "b" else it })
    }

    @Test fun aLongMeldCanSpareTheDiscard() {
        var s = table(1, "7S 7H 7D", "9S 9H KD")
        val seven = s.cards.values.first { it.toString() == "7T" && s.zoneOf(it.id)?.id == "deck" }.id
        s = s.withZone(s.zone("deck")!!.let { z -> z.copy(cards = z.cards.filter { it.id != seven } + Placed(seven, false)) }).draw("a").meld("a", "7S 7H 7D 7T")
        val out = rummy.options(s, "a").first { it.label == "Go out" && it.cards.isEmpty() }
        s = s.ok(out.action)
        assertEquals("a", s.vars["out"])
    }

    @Test fun theCardTakenCantGoStraightBack() {
        var s = table(3, "7S 7H 8D 9C KT", "3S 6S 9S QH KD", top = "4H")
        val top = s.top("discard")!!.id
        s = s.ok(Action.Move("a", listOf(top), "hand:a"))
        assertEquals("took", s.no(Action.Move("a", listOf(top), "discard")))
        assertEquals("no_add", s.no(Action.Move("a", s.ids("a", "7S"), "table", index = 0)))
        // Dropped on the open table, cards become a meld in the hand.
        s = table(3, "7S 7H 7D 9C KT", "3S 6S 9S QH KD").draw("a")
        assertEquals(1, rummy.mine(s.ok(Action.Move("a", s.ids("a", "7S 7H 7D"), "table")), "a").size)
    }

    @Test fun leaving() {
        var s = table(1, "7S 7H 7D", "9S 9H KD", "4C 6C QT").draw("a").meld("a", "7S 7H 7D")
        s = s.discard("a", s.newest("a").let { id -> rummy.hand(s, "a").last { it.id !in rummy.mine(s, "a").flatten().map { c -> c.id } }.id })
        val b = s.ok(Action.Leave("host", "b"))
        assertEquals("c", b.turn); assertEquals("draw", b.vars["phase"])
        val both = b.ok(Action.Leave("host", "c"))
        assertTrue(both.over)
        val c = s.ok(Action.Leave("host", "c")).draw("b").let { it.discard("b", it.newest("b")) }
        assertEquals("scored", c.vars["phase"])
    }

    private fun playOut(n: Int, seed: Long, g: PackRummyGame = rummy): Pair<GameState, Int> {
        var s = g.setup(seed, (1..n).map { Player("cpu-$it", "C$it") })
        val all = s.cards.size
        var moves = 0
        while (!s.over) {
            check(moves++ < 20000) { "never ends" }
            val p = s.turn
            val a = if (p == null) Action.Choose(s.players[0].id, "next") else assertNotNull(g.bot(s, p), "stuck: ${s.vars}")
            s = when (val o = Engine.apply(s, a, g)) { is Outcome.Applied -> o.state; is Outcome.Rejected -> error("${o.reason} for $a") }
            assertEquals(all, s.zones.sumOf { it.cards.size })
        }
        return s to moves
    }

    @Test fun computersPlayWholeGames() {
        for ((n, seed) in listOf(2 to 1L, 3 to 2L, 4 to 3L, 7 to 4L)) {
            val (s, moves) = playOut(n, seed)
            assertEquals("11", s.vars["round"])
            assertEquals(s.scores.values.min(), s.scores[s.winners.first()])
            for (p in s.players) assertEquals(s.scores[p.id], s.vars.getValue("sheet:${p.id}").split(",").sumOf { it.toInt() })
            println("rummy: $n players, $moves moves, scores ${s.scores.values}")
        }
    }

    /** The hints alone are enough to play well: a person who follows them makes the melds and goes out. */
    @Test fun followingTheHintsWorks() {
        var s = rummy.setup(9, listOf(Player("a", "Ann"), Player("cpu-1", "Chip")))
        var steps = 0; var melds = 0
        while (!s.over) {
            check(steps++ < 5000) { "stuck: ${rummy.hint(s, "a")}" }
            val a: Action = when (s.turn) {
                null -> Action.Choose("a", "next")
                "a" -> {
                    val h = assertNotNull(rummy.hint(s, "a"))
                    when {
                        "tap Meld" in h.text -> { melds++; Action.Move("a", h.cards, "hand:a") }
                        s.vars["phase"] == "draw" -> if (h.cards.isEmpty()) Action.Draw("a", "deck", "hand:a") else Action.Move("a", h.cards, "hand:a")
                        else -> Action.Move("a", h.cards, "discard")
                    }
                }
                else -> rummy.bot(s, s.turn!!)!!
            }
            s = s.ok(a)
        }
        assertTrue(melds >= 11, "$melds melds")
        assertTrue(s.vars["sheet:a"]!!.split(",").count { it == "0" } >= 2, "scores ${s.vars["sheet:a"]}")
    }

    @Test fun otherRummies() {
        val std = PackRummyGame("pack:u", "Rummy", RummyParts(hands = RummyHands(cards = 7), score = RummyScore(goal = 60)), "builtin:standard", 2..4)
        val (s, _) = playOut(3, 6, std)
        assertTrue(s.scores.values.max() >= 60)
        assertFalse("suits" in s.vars)
        assertTrue(Rummy.problems(RummyParts(hands = RummyHands(cards = 13)), 2..4, "builtin:standard").single().contains("with 4 players"))
        assertTrue(Rummy.problems(RummyParts(hands = RummyHands(from = 3)), 2..4).isNotEmpty())
        assertTrue(Rummy.problems(five.copy(wild = RummyWild(false, "Z")), 2..4).size >= 2)
    }
}
