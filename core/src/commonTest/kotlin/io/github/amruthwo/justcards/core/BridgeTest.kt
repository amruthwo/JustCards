// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Bridge: the auction, dummy, Chicago scoring, and whole Chicagos played by computers. */
class BridgeTest {
    private fun GameState.ok(a: Action): GameState = assertIs<Outcome.Applied>(Engine.apply(this, a, Bridge), "refused $a").state
    private fun GameState.no(a: Action) = assertIs<Outcome.Rejected>(Engine.apply(this, a, Bridge), "allowed $a")
    private val ps = listOf(Player("n", "North"), Player("e", "East"), Player("s", "South"), Player("w", "West"))

    @Test fun scoring() {
        assertEquals(420, Bridge.score("4S", 10, false))
        assertEquals(450, Bridge.score("4S", 11, false))
        assertEquals(400, Bridge.score("3N", 9, false))
        assertEquals(90, Bridge.score("1N", 7, false))
        assertEquals(110, Bridge.score("2H", 8, false))
        assertEquals(1430, Bridge.score("6S", 12, true))
        assertEquals(550, Bridge.score("3NX", 9, false))
        assertEquals(560, Bridge.score("1NXX", 7, false))
        assertEquals(-100, Bridge.score("4SX", 9, false))
        assertEquals(-500, Bridge.score("4SX", 7, false))
        assertEquals(-500, Bridge.score("4SX", 8, true))
        assertEquals(-150, Bridge.score("4S", 7, false))
        assertEquals(-200, Bridge.score("3N", 7, true))
    }

    @Test fun auctionAndDummy() {
        var s = Bridge.setup(3, ps)
        assertEquals("w", s.turn, "the dealer calls first")
        s.no(Action.Choose("w", "call", "X"))
        s = s.ok(Action.Choose("w", "call", "1S"))
        s.no(Action.Choose("n", "call", "1H"))
        s.no(Action.Choose("n", "call", "XX"))
        s = s.ok(Action.Choose("n", "call", "X"))
        s = s.ok(Action.Choose("e", "call", "2S"))
        s = s.ok(Action.Choose("s", "call", "P")).ok(Action.Choose("w", "call", "P")).ok(Action.Choose("n", "call", "P"))
        assertEquals("2S", s.vars[Bridge.CONTRACT])
        assertEquals("w", s.vars[Bridge.DECLARER], "West named spades first for the side")
        assertEquals("e", s.vars[Bridge.DUMMY])
        assertEquals("n", s.turn, "the declarer's left leads")
        assertTrue(s.handOf("e")!!.cards.none { it.up })
        s = s.ok(Action.Move("n", listOf(Bridge.legal(s, "n").first().id), GameState.TABLE))
        assertTrue(s.handOf("e")!!.cards.all { it.up }, "dummy goes face up after the opening lead")
        assertEquals("e", s.turn)
        val dummyCard = Bridge.legal(s, "e").first().id
        s.no(Action.Move("e", listOf(dummyCard), GameState.TABLE))
        s = s.ok(Action.Move("w", listOf(dummyCard), GameState.TABLE))
        assertEquals("s", s.turn)
        assertEquals(listOf("n", "e"), Bridge.order(s))
    }

    @Test fun passedOutIsDealtAgain() {
        var s = Bridge.setup(4, ps)
        val before = s.handOf("n")!!.cards.map { it.id }
        for (p in listOf("w", "n", "e", "s")) s = s.ok(Action.Choose(p, "call", "P"))
        assertEquals("w", s.turn)
        assertEquals("1", s.vars[TrickGame.ROUND])
        assertTrue(s.handOf("n")!!.cards.map { it.id } != before)
    }

    @Test fun computersPlayChicagos() {
        var contracts = 0
        var games = 0
        for (seed in 1L..30L) {
            val players = (1..4).map { Player("${Bots.PREFIX}$it", "P$it") }
            var s = Bridge.setup(seed, players)
            var guard = 0
            while (!s.over && guard++ < 3000) {
                val a = Bots.next(s) ?: Action.Choose(players[0].id, "next")
                val before = s.vars[Bridge.CONTRACT]
                s = s.ok(a)
                if (before == null && s.vars[Bridge.CONTRACT] != null) {
                    contracts++
                    val c = s.vars[Bridge.CONTRACT]!!
                    if (c.take(2) in listOf("3N", "4H", "4S", "5C", "5D") || c[0] >= '6') games++
                }
                assertEquals(52, s.zones.sumOf { it.cards.size })
            }
            assertTrue(s.over, "seed $seed didn't finish")
            for (p in players) assertEquals(4, s.vars["sheet:${p.id}"]!!.split(",").size)
        }
        println("bridge: $contracts contracts, $games games or slams")
        assertTrue(games > contracts / 5, "computers bid some games")
    }

    @Test fun hintsExplainCalls() {
        val s = Bridge.setup(7, ps)
        val h = assertNotNull(Bridge.hint(s, s.turn!!))
        assertTrue("high-card points" in h.text, h.text)
        assertTrue(Bridge.options(s, s.turn!!).any { it.primary })
    }
}
