// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LadderRummyTest {
    private val people = listOf(Player("a", "Ann"), Player("b", "Ben"))
    private var next = 1000
    private fun c(t: String): Card {
        if (t == "JK") return Card(next++, Rank.JOKER, null)
        val suit = Suit.entries.first { it.name.first() == t.last() }
        return Card(next++, Rank.standard.first { it.label == t.dropLast(1) }, suit)
    }
    private fun cs(s: String) = s.split(" ").map(::c)

    private fun GameState.ok(a: Action): GameState = when (val o = Engine.apply(this, a)) {
        is Outcome.Applied -> o.state
        is Outcome.Rejected -> error("rejected ${o.reason.code}: ${o.reason.message} for $a")
    }

    @Test fun setsAndRuns() {
        assertNotNull(LadderRummy.asSet(cs("7S 7H 7D"), 3))
        assertNotNull(LadderRummy.asSet(cs("7S 7H JK"), 3))
        assertNull(LadderRummy.asSet(cs("7S JK JK"), 3))
        assertNull(LadderRummy.asSet(cs("7S 8H 7D"), 3))
        assertEquals(listOf("4", "5", "6", "7"), LadderRummy.asRun(cs("6S 4H 7C 5D"), 4)!!.map { it.rank.label })
        assertEquals(listOf("4", "★", "6", "7"), LadderRummy.asRun(cs("6S 4H 7C JK"), 4)!!.map { it.rank.label })
        assertEquals(listOf("Q", "K", "A"), LadderRummy.asRun(cs("AS QH KC"), 3)!!.map { it.rank.label })
        assertNull(LadderRummy.asRun(cs("KS AH 2C"), 3))
        assertNull(LadderRummy.asRun(cs("4S 4H 5C 6D"), 4))
        assertNotNull(LadderRummy.find(cs("7S 7H 7D 9C 9D JK 2S 5H"), LadderRummy.ladder[0]))
        assertNotNull(LadderRummy.find(cs("3S 3H 3D 8C 9D JK JH KD"), LadderRummy.ladder[1]))
        assertNull(LadderRummy.find(cs("3S 3H 3D 8C 9D QH 2S KD"), LadderRummy.ladder[1]))
        assertEquals("two sets of 3", LadderRummy.goalText(1))
        assertEquals("a set of 3 and a run of 4", LadderRummy.goalText(2))
    }

    @Test fun fourOfARankAndTwoJokersMakeTwoSets() {
        // Reported: four kings, two jokers and three 6s weren't seen as three sets of three (the hint looked for
        // three kings first, leaving a king with two jokers).
        val d = LadderRummy.deck()
        val cards = d.filter { it.rank == Rank.KING }.take(4) + d.filter { it.rank == Rank.JOKER }.take(2) + d.filter { it.rank == Rank.SIX }.take(3)
        val parts = LadderRummy.ladder[4]
        assertNotNull(LadderRummy.find(cards, parts), "the hint finds the goal")
        assertNotNull(LadderRummy.split(cards, parts), "laying all nine is allowed")
    }

    @Test fun deckHas108() {
        val d = LadderRummy.deck()
        assertEquals(108, d.size); assertEquals(108, d.map { it.id }.toSet().size)
        val s = LadderRummy.setup(3, people)
        assertEquals(10, s.handOf("a")!!.cards.size)
        assertEquals(108, s.zones.sumOf { it.cards.size })
    }

    @Test fun bigGroupsGetAThirdDeck() {
        for (n in 2..10) {
            val s = LadderRummy.setup(4, (1..n).map { Player("p$it", "P$it", "") })
            val cards = if (n > 6) 162 else 108
            assertEquals(cards, s.cards.size); assertEquals(cards, s.zones.sumOf { it.cards.size })
            assertTrue(s.zone(GameState.DECK)!!.cards.size >= 47, "$n players: ${s.zone(GameState.DECK)!!.cards.size} left")
        }
    }

    @Test fun tenComputersPlayToTheEnd() {
        for (seed in 1L..3L) {
            var s = LadderRummy.setup(seed, Bots.fill(LadderRummy, listOf(Bots.make(emptyList())), 10))
            assertEquals(10, s.players.map { it.name }.distinct().size)
            var guard = 0
            while (!s.over && guard++ < 60000) {
                s = s.ok(if (s.vars["phase"] == "scored") Action.Choose(s.players.first().id, "next") else s.players.firstNotNullOf { LadderRummy.bot(s, it.id) })
                assertEquals(162, s.zones.sumOf { it.cards.size })
                // Every meld has a short name, and a run's says its real length.
                val melds = LadderRummy.melds(s)
                val labels = s.vars["labels"].orEmpty().split(";").filter { it.isNotEmpty() }
                assertEquals(melds.size, labels.size)
            }
            assertTrue(s.over, "unfinished: seed $seed")
        }
    }

    @Test fun shortNamesSayWhatFitsNext() {
        val s = LadderRummy.setup(1, people)
        fun label(run: Boolean, cards: String): String {
            val used = mutableSetOf<Int>()
            val ids = cards.split(" ").map { n -> s.cards.values.first { it.id !in used && (if (n == "JK") it.rank == Rank.JOKER else it.toString() == n) }.also { used += it.id } }
            val laid = if (run) LadderRummy.asRun(ids, 3)!! else LadderRummy.asSet(ids, 3)!!
            return LadderRummy.label(s, LadderRummy.Meld(run, laid.map { it.id }))
        }
        assertEquals("7 ×4", label(false, "7S 7H JK 7C"))
        assertEquals("10 ×3", label(false, "JK 10H 10C"))
        assertEquals("4–7", label(true, "5S 4H 6C 7D"))
        assertEquals("A–4", label(true, "AS 2H JK 4D"))
        assertEquals("J–A", label(true, "AS QH JK KD")) // the joker goes below the queen: nothing is above the ace
        assertEquals("5–8", label(true, "5S 6H 7D JK"))
        assertEquals("10–K", label(true, "QS KH JK JK"))
    }

    @Test fun layDownNeedsTheWholeGoal() {
        var s = LadderRummy.setup(5, people)
        val p = s.turn!!
        s = s.ok(Action.Draw(p, GameState.DECK, GameState.handId(p)))
        val one = s.handOf(p)!!.cards.take(3).map { it.id }
        assertIs<Outcome.Rejected>(Engine.apply(s, Action.Move(p, one, GameState.TABLE)))
        // The lay-down option is a selection option.
        val opt = LadderRummy.options(s, p).first { it.label == "Lay down" }
        assertTrue(opt.selection)
        assertEquals(one, (opt.actionFor(one) as Action.Move).cards)
    }

    /** [s] with [p]'s hand made of exactly these cards (taken from wherever they are), and [p] to play. */
    private fun withHand(s: GameState, p: String, cards: String): GameState {
        val used = mutableSetOf<Int>()
        val ids = cards.split(" ").map { t ->
            s.cards.values.first { c -> c.id !in used && (if (t == "JK") c.rank == Rank.JOKER else c.suit != null && c.rank.label == t.dropLast(1) && c.suit!!.name.first() == t.last()) }
                .id.also { used += it }
        }
        var out = s
        for (z in s.zones) out = out.withZone(z.copy(cards = z.cards.filter { it.id !in used }))
        val hand = out.zone(GameState.handId(p))!!
        // Swap: the hand's old cards go to the deck, so the count of cards stays 108.
        val deck = out.zone(GameState.DECK)!!
        out = out.withZone(deck.copy(cards = deck.cards + hand.cards))
        return out.withZone(out.zone(GameState.handId(p))!!.copy(cards = ids.map { Placed(it, true) })).copy(turn = p).withVar("phase", "play")
    }

    @Test fun layDownMayBeLongerThanTheGoal() {
        var s = withHand(LadderRummy.setup(5, people), "a", "9S 9H 9D 9C 4H 4D 4S KC")
        val hand = s.handOf("a")!!.cards.map { it.id }
        // Two sets of 3, laid as a set of 4 and a set of 3: seven cards, one kept to discard.
        s = s.ok(Action.Move("a", hand.take(7), GameState.TABLE))
        assertEquals("4,3", s.vars["groups"])
        assertTrue(LadderRummy.isDown(s, "a"))
        // Every selected card has to be used.
        var t = withHand(LadderRummy.setup(5, people), "a", "9S 9H 9D 4H 4D 4S KC 2D")
        val h2 = t.handOf("a")!!.cards.map { it.id }
        assertIs<Outcome.Rejected>(Engine.apply(t, Action.Move("a", h2.take(7), GameState.TABLE)))
        // A run of 6 for "a set of 3 and a run of 4" (rung 2).
        t = withHand(LadderRummy.setup(6, people), "a", "5S 5H 5D 6C 7H 8D 9S 10C JD QH").withVar("rung:a", "2")
        val h3 = t.handOf("a")!!.cards.map { it.id }
        t = t.ok(Action.Move("a", h3.take(9), GameState.TABLE))
        assertEquals(setOf(3, 6), t.vars["groups"]!!.split(",").map { it.toInt() }.toSet())
    }

    @Test fun severalCardsGoOnAMeldAtOnce() {
        var s = withHand(LadderRummy.setup(5, people), "a", "9S 9H 9D 4H 4D 4S 9C 5D 6D KC")
        val hand = s.handOf("a")!!.cards.map { it.id }
        s = s.ok(Action.Move("a", hand.take(6), GameState.TABLE))
        val melds = LadderRummy.melds(s)
        val fours = melds.indexOfFirst { m -> s.card(m.cards.first()).rank == Rank.FOUR || s.card(m.cards.last()).rank == Rank.FOUR }
        // One "Add to" button per meld, for a selection: 5D and 6D together extend nothing (a set of 4s), but the 9C fits the 9s.
        val nines = melds.indices.first { it != fours }
        val opt = LadderRummy.options(s, "a").first { it.selection && (it.action as Action.Move).index == nines }
        assertTrue(hand[6] in opt.cards)
        s = s.ok(opt.actionFor(listOf(hand[6])))
        assertEquals(4, LadderRummy.melds(s)[nines].cards.size)
        // Two cards that don't fit together are refused with a reason.
        assertIs<Outcome.Rejected>(Engine.apply(s, Action.Move("a", listOf(hand[7], hand[8]), GameState.TABLE, index = fours)))
        // A run takes two cards at once: lay a run, then add both ends.
        var r = withHand(LadderRummy.setup(6, people), "a", "5S 5H 5D 6C 7H 8D 9S 5C 10H KD").withVar("rung:a", "2")
        val h = r.handOf("a")!!.cards.map { it.id }
        r = r.ok(Action.Move("a", h.take(7), GameState.TABLE))
        val run = LadderRummy.melds(r).indexOfFirst { it.run }
        val add = LadderRummy.options(r, "a").first { it.selection && (it.action as Action.Move).index == run }
        assertEquals(setOf(h[7], h[8]), add.cards.toSet())
        r = r.ok(add.actionFor(listOf(h[7], h[8])))
        assertEquals(6, LadderRummy.melds(r)[run].cards.size)
    }

    @Test fun computersClimbTheLadder() {
        for (seed in 1L..6L) {
            val seats = people + listOf(Player("cpu-1", "Robo"), Player("cpu-2", "Bolt")).take((seed % 3).toInt())
            var s = LadderRummy.setup(seed, seats)
            var steps = 0
            while (!s.over && steps < 20000) {
                val a = if (s.vars["phase"] == "scored") Action.Choose("a", "next") else assertNotNull(LadderRummy.bot(s, s.turn!!), "no move")
                s = s.ok(a)
                assertEquals(108, s.zones.sumOf { it.cards.size }, "seed $seed")
                assertEquals(108, s.zones.flatMap { z -> z.cards.map { it.id } }.toSet().size)
                assertEquals(s.zone(GameState.TABLE)!!.cards.size, s.vars["groups"].orEmpty().split(",").filter { it.isNotBlank() }.sumOf { it.toInt() })
                steps++
            }
            assertTrue(s.over, "seed $seed did not finish in $steps steps, round ${s.vars["round"]}")
            assertTrue(s.winners.isNotEmpty())
        }
    }

    @Test fun everyOfferedOptionIsAccepted() {
        for (seed in 1L..10L) {
            var s = LadderRummy.setup(seed, people)
            val rng = SeededRandom(seed)
            repeat(600) {
                if (s.over) return@repeat
                val opts = people.flatMap { LadderRummy.options(s, it.id).filter { o -> o.enabled && !o.selection } }
                s = s.ok(opts[rng.nextInt(opts.size)].action)
            }
        }
    }
}
