// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FrenchTarotTest {
    private val seats = listOf(Player("a", "Ann"), Player("cpu-1", "Robo"), Player("cpu-2", "Bolt"), Player("cpu-3", "Zip"))
    private val deck = TarotDeck.cards().associateBy { it.face }

    private fun GameState.ok(a: Action): GameState = when (val o = Engine.apply(this, a)) {
        is Outcome.Applied -> o.state
        is Outcome.Rejected -> error("rejected ${o.reason.code}: ${o.reason.message} for $a")
    }

    @Test fun pointsAddUpTo91() {
        assertEquals(182, TarotDeck.cards().sumOf(FrenchTarot::points2))
        assertEquals(3, TarotDeck.cards().count(FrenchTarot::oudler))
        assertEquals(listOf(56, 51, 41, 36), (0..3).map(FrenchTarot::target))
    }

    @Test fun dealsEighteenAndADogOfSix() {
        val s = FrenchTarot.setup(2, seats)
        seats.forEach { assertEquals(18, s.handOf(it.id)!!.cards.size) }
        assertEquals(6, s.zone(GameState.DECK)!!.cards.size)
        assertEquals("bid", s.vars["phase"])
        assertEquals("a", s.turn) // left of the dealer (the last seat)
    }

    @Test fun mustOvertrumpWhenTrumpsAreLed() {
        // Put a trick on the table by hand: Ann leads trump 10; Robo holds trumps 5 and 12 and a heart.
        var s = FrenchTarot.setup(2, seats)
        s = s.copy(vars = s.vars + mapOf("phase" to "play", "taker" to "a", "contract" to "2"))
        val t10 = deck.getValue("tarot/major-10").id
        val t5 = deck.getValue("tarot/major-5").id
        val t12 = deck.getValue("tarot/major-12").id
        val h = deck.getValue("tarot/cups-3").id
        val fool = deck.getValue("tarot/major-0").id
        val zones = s.zones.map { z ->
            val strip = z.cards.filter { it.id !in setOf(t10, t5, t12, h, fool) }
            when (z.id) {
                GameState.handId("a") -> z.copy(cards = strip + Placed(t10, false))
                GameState.handId("cpu-1") -> z.copy(cards = listOf(Placed(t5, false), Placed(t12, false), Placed(h, false), Placed(fool, false)))
                GameState.DECK -> z.copy(cards = strip + s.handOf("cpu-1")!!.cards.filter { it.id !in setOf(t10, t5, t12, h, fool) })
                else -> z.copy(cards = strip)
            }
        }
        s = s.copy(zones = zones, turn = "a").ok(Action.Move("a", listOf(t10), GameState.TABLE))
        val legal = FrenchTarot.legal(s, "cpu-1").map { it.id }.toSet()
        assertEquals(setOf(t12, fool), legal)
        assertIs<Outcome.Rejected>(Engine.apply(s, Action.Move("cpu-1", listOf(t5), GameState.TABLE)))
    }

    @Test fun computersPlayWholeGames() {
        var finished = 0
        for (seed in 1L..12L) {
            val all = listOf(Player("cpu-0", "A")) + seats.drop(1)
            var s = FrenchTarot.setup(seed, all)
            var steps = 0
            while (!s.over && steps < 3000) {
                val a = if (s.vars["phase"] == "done") Action.Choose("cpu-0", "next")
                    else assertNotNull(FrenchTarot.bot(s, s.turn!!), "no move in ${s.vars["phase"]}")
                s = s.ok(a)
                assertEquals(78, s.zones.sumOf { it.cards.size }, "seed $seed")
                if (s.vars["phase"] == "done" || s.over) {
                    assertEquals(0, s.scores.values.sum(), "zero-sum")
                    assertEquals(0, s.zone(GameState.TABLE)!!.cards.size)
                }
                steps++
            }
            assertTrue(s.over, "seed $seed")
            finished++
        }
        assertEquals(12, finished)
    }

    @Test fun takerSetsAsideSix() {
        // Find a deal where someone takes a Petite or Garde.
        for (seed in 1L..80L) {
            val all = listOf(Player("cpu-0", "A")) + seats.drop(1)
            var s = FrenchTarot.setup(seed, all)
            while (s.vars["phase"] == "bid") s = s.ok(FrenchTarot.bot(s, s.turn!!)!!)
            if (s.vars["phase"] != "dog") continue
            val t = s.turn!!
            assertEquals(24, s.handOf(t)!!.cards.size)
            val king = s.handOf(t)!!.cards.map { s.card(it.id) }.firstOrNull { it.rank == Rank.KING }
            val opt = FrenchTarot.options(s, t).single()
            assertTrue(opt.selection)
            if (king != null) assertTrue(king.id !in opt.cards)
            s = s.ok(FrenchTarot.bot(s, t)!!)
            assertEquals(18, s.handOf(t)!!.cards.size)
            assertEquals(6, s.zone("won:$t")!!.cards.size)
            assertEquals("play", s.vars["phase"])
            return
        }
        error("no taker in 80 deals")
    }
}
