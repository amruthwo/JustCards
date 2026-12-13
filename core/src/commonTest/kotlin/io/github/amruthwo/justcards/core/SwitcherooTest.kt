// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SwitcherooTest {
    private val people = listOf(Player("a", "Ann"), Player("b", "Ben"), Player("c", "Cat"))

    private fun GameState.ok(a: Action): GameState = when (val o = Engine.apply(this, a)) {
        is Outcome.Applied -> o.state
        is Outcome.Rejected -> error("rejected ${o.reason.code}: ${o.reason.message} for $a")
    }

    private fun GameState.count() = zones.sumOf { it.cards.size }

    /** Puts the card with [face] (first copy found anywhere) in [player]'s hand and makes it their turn. */
    private fun GameState.give(player: String, face: String): Pair<GameState, Int> {
        val id = cards.values.first { it.face == face && zoneOf(it.id)?.id != GameState.DISCARD }.id
        val from = zoneOf(id)!!
        var s = withZone(from.copy(cards = from.cards.filter { it.id != id }))
        s = s.withZone(s.handOf(player)!!.let { it.copy(cards = it.cards + Placed(id, false)) })
        return s.copy(turn = player) to id
    }

    /** Makes the pile's top card [face] (moved from wherever it is). */
    private fun GameState.onPile(face: String): GameState {
        val id = cards.values.first { it.face == face && zoneOf(it.id)?.kind != ZoneKind.HAND }.id
        val from = zoneOf(id)!!
        var s = withZone(from.copy(cards = from.cards.filter { it.id != id }))
        s = s.withZone(s.zone(GameState.DISCARD)!!.let { it.copy(cards = it.cards + Placed(id, true)) })
        return s.withVar("colour", null)
    }

    @Test fun deckHas104OwnCards() {
        val cards = SwitchDeck.cards()
        assertEquals(104, cards.size)
        assertEquals(4, cards.count { it.face == "switch/wild" })
        assertEquals(2, cards.count { it.face == "switch/teal-skip" })
        assertTrue(cards.all { it.rank == Rank.SPECIAL && it.suit == null })
        assertEquals("Plum Draw 2", Decks.name("switch/plum-draw2"))
    }

    @Test fun setupDealsSevenAndStartsOnANumber() {
        val s = Switcheroo.setup(5, people)
        people.forEach { assertEquals(7, s.handOf(it.id)!!.cards.size) }
        assertNotNull(Switcheroo.value(s.top(GameState.DISCARD)!!).toIntOrNull())
        assertEquals(104, s.count())
    }

    @Test fun skipReverseAndDrawTwo() {
        var s = Switcheroo.setup(9, people).onPile("switch/teal-3")
        // Skip: Ben misses, Cat is next.
        var (t, id) = s.give("a", "switch/teal-skip")
        t = t.ok(Action.Move("a", listOf(id), GameState.DISCARD))
        assertEquals("c", t.turn)
        // Reverse from Ann: play goes to Cat (the seat before), then on to Ben.
        s = Switcheroo.setup(9, people).onPile("switch/teal-3")
        s.give("a", "switch/teal-reverse").let { (g, i) -> t = g.ok(Action.Move("a", listOf(i), GameState.DISCARD)) }
        assertEquals("c", t.turn)
        assertEquals("-1", t.vars["dir"])
        // Draw 2 from Ann: Ben takes two and misses his turn.
        s = Switcheroo.setup(9, people).onPile("switch/teal-3")
        s.give("a", "switch/teal-draw2").let { (g, i) -> t = g.ok(Action.Move("a", listOf(i), GameState.DISCARD)) }
        assertEquals(9, t.handOf("b")!!.cards.size)
        assertEquals("c", t.turn)
        assertEquals(104, t.count())
    }

    @Test fun reverseWithTwoPlayersActsAsSkip() {
        val two = people.take(2)
        val (g, id) = Switcheroo.setup(3, two).onPile("switch/gold-5").give("a", "switch/gold-reverse")
        assertEquals("a", g.ok(Action.Move("a", listOf(id), GameState.DISCARD)).turn)
    }

    @Test fun wildDrawFourCallsAColourAndPenalises() {
        val (g, id) = Switcheroo.setup(4, people).onPile("switch/coral-2").give("a", "switch/wild4")
        var s = g.ok(Action.Move("a", listOf(id), GameState.DISCARD))
        assertEquals("colour", s.vars["phase"])
        assertIs<Outcome.Rejected>(Engine.apply(s, Action.Draw("a", GameState.DECK, GameState.handId("a"))))
        s = s.ok(Action.Choose("a", "colour", "plum"))
        assertEquals(11, s.handOf("b")!!.cards.size)
        assertEquals("c", s.turn)
        assertEquals("plum", Switcheroo.current(s))
        // Cat must now follow plum (or play a wild).
        val coral = s.give("c", "switch/coral-7")
        assertIs<Outcome.Rejected>(Engine.apply(coral.first, Action.Move("c", listOf(coral.second), GameState.DISCARD)))
    }

    @Test fun swapTradesHands() {
        val (g, id) = Switcheroo.setup(6, people).onPile("switch/teal-1").give("a", "switch/swap")
        var s = g.ok(Action.Move("a", listOf(id), GameState.DISCARD)).ok(Action.Choose("a", "colour", "gold"))
        assertEquals("swap", s.vars["phase"])
        val cats = s.handOf("c")!!.cards.map { it.id }.toSet()
        val anns = s.handOf("a")!!.cards.map { it.id }.toSet()
        s = s.ok(Action.Choose("a", "swap", "c"))
        assertEquals(cats, s.handOf("a")!!.cards.map { it.id }.toSet())
        assertEquals(anns, s.handOf("c")!!.cards.map { it.id }.toSet())
        assertEquals("b", s.turn)
        assertEquals(7, s.scores["a"])
    }

    @Test fun computersFinishGamesWithEveryCardAccountedFor() {
        for (seed in 1L..40L) {
            val seats = people.take(2 + (seed % 3).toInt()) + listOf(Player("cpu-1", "Robo"), Player("cpu-2", "Bolt")).take((seed % 2).toInt())
            var s = Switcheroo.setup(seed, seats)
            var steps = 0
            while (!s.over && steps < 4000) {
                val p = s.turn!!
                val a = assertNotNull(Switcheroo.bot(s, p), "no move for $p")
                s = s.ok(a)
                assertEquals(104, s.count(), "seed $seed")
                assertEquals(104, s.zones.flatMap { z -> z.cards.map { it.id } }.toSet().size)
                steps++
            }
            assertTrue(s.over, "seed $seed did not finish")
            assertEquals(0, s.handOf(s.winners.single())!!.cards.size)
        }
    }

    @Test fun everyOfferedOptionIsAccepted() {
        for (seed in 1L..15L) {
            var s = Switcheroo.setup(seed, people)
            val rng = SeededRandom(seed)
            var steps = 0
            while (!s.over && steps < 3000) {
                val opts = people.flatMap { Switcheroo.options(s, it.id).filter { o -> o.enabled } }
                s = s.ok(opts[rng.nextInt(opts.size)].action)
                steps++
            }
        }
    }
}
