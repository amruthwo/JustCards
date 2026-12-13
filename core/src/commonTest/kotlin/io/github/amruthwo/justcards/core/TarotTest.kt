// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TarotTest {
    private val ann = Player("a", "Ann")

    private fun GameState.ok(a: Action): GameState = when (val o = Engine.apply(this, a)) {
        is Outcome.Applied -> o.state
        is Outcome.Rejected -> error("rejected ${o.reason.code}: ${o.reason.message} for $a")
    }

    @Test fun deckHas78NamedCards() {
        val cards = TarotDeck.cards()
        assertEquals(78, cards.size)
        assertEquals(78, cards.map { it.face }.toSet().size)
        assertEquals(22, cards.count { it.rank == Rank.SPECIAL })
        assertEquals(4, cards.count { it.rank == Rank.KNIGHT })
        assertEquals("The Tower", Decks.name("tarot/major-16"))
        assertEquals("Knight of Cups", Decks.name("tarot/cups-knight"))
        assertEquals("Seven of Pentacles", Decks.name("tarot/pentacles-7"))
        // Every card has a line both ways up.
        for (c in cards) for (r in listOf(true, false)) assertTrue(TarotMeanings.line(c.face!!, r).length > 20)
        assertEquals(Suit.HEARTS, cards.first { it.face == "tarot/cups-ace" }.suit)
    }

    @Test fun threeCardReading() {
        var s = TarotReading.setup(11, listOf(ann))
        assertIs<Outcome.Rejected>(Engine.apply(s, Action.Flip("a", from = GameState.TABLE, at = listOf(0))))
        s = s.ok(Action.Choose("a", "spread", "three"))
        assertEquals(3, s.zone(GameState.TABLE)!!.cards.size)
        assertEquals(75, s.zone(GameState.DECK)!!.cards.size)
        repeat(3) { i ->
            val next = TarotReading.options(s, "a").first { it.primary }.action
            s = s.ok(next)
            assertEquals(i + 1, s.vars["reading"]!!.lines().count { it.contains(": ") })
        }
        assertEquals("done", s.vars["phase"])
        assertTrue(s.vars["reading"]!!.lines().first().startsWith("Past: "))
        assertTrue(s.vars["reading"]!!.endsWith(TarotReading.NOTE))
        // Read again: everything goes back in and a new spread comes out.
        s = s.ok(Action.Choose("a", "spread", "cross")).ok(Action.Choose("a", "all"))
        assertEquals(5, s.zone(GameState.TABLE)!!.cards.count { it.up })
        assertEquals(78, s.zones.sumOf { it.cards.size })
    }

    @Test fun someCardsComeUpsideDown() {
        val turned = (1L..30L).sumOf { seed -> TarotReading.reversedAt(TarotReading.setup(seed, listOf(ann)).ok(Action.Choose("a", "spread", "cross"))).size }
        assertTrue(turned in 20..80, "turned $turned of 150")
    }
}
