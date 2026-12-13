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

    @Test fun deckHas108() {
        val d = LadderRummy.deck()
        assertEquals(108, d.size); assertEquals(108, d.map { it.id }.toSet().size)
        val s = LadderRummy.setup(3, people)
        assertEquals(10, s.handOf("a")!!.cards.size)
        assertEquals(108, s.zones.sumOf { it.cards.size })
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
