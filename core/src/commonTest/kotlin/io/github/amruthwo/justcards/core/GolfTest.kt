// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Golf: rules, scoring, and whole games played by computers. */
class GolfTest {
    private fun GameState.ok(a: Action, g: Game = Golf): GameState = assertIs<Outcome.Applied>(Engine.apply(this, a, g), "refused $a").state
    private fun GameState.no(a: Action, g: Game = Golf) = assertIs<Outcome.Rejected>(Engine.apply(this, a, g), "allowed $a")

    /** Plays [game] to the end, computers in every seat, Next tapped between holes; no card lost, no hidden card shown. */
    private fun playOut(game: GolfGame, seats: IntRange, seeds: LongRange = 1L..10L): List<GameState> = buildList {
        for (n in seats) for (seed in seeds) {
            val players = (1..n).map { Player("${Bots.PREFIX}$it", "P$it") }
            var s = game.setup(seed, players)
            var guard = 0
            while (!s.over && guard++ < 5000) {
                val a = Bots.next(s) ?: game.options(s, players[0].id).firstOrNull { (it.action as? Action.Choose)?.choice == "next" }?.action
                assertNotNull(a, "${game.id}: stuck with $n players, seed $seed: ${game.status(s, null)}")
                s = s.ok(a, game)
                assertEquals(s.cards.size, s.zones.sumOf { it.cards.size }, "${game.id}: cards lost, seed $seed")
                val v = Views.of(s, players[0].id)
                for (zv in v.zones) zv.cards.forEachIndexed { i, c ->
                    val z = s.zone(zv.id)!!
                    if (c.id != null) assertTrue(Views.canSee(z, z.cards[i], players[0].id), "a face-down card shows in ${z.id}")
                }
            }
            assertTrue(s.over, "${game.id}: $n players, seed $seed didn't finish")
            add(s)
        }
    }

    @Test fun golfPlaysNineHoles() {
        for (s in playOut(Golf, 2..6)) {
            for (p in s.players) assertEquals(9, s.vars[GolfGame.sheetKey(p.id)]!!.split(",").size)
            for (p in s.players) assertEquals(s.vars[GolfGame.sheetKey(p.id)]!!.split(",").sumOf { it.toInt() }, s.scores[p.id])
            assertEquals(s.scores.values.min(), s.scores[s.winners.first()])
        }
    }

    @Test fun computersScoreWellBelowChance() {
        // Six random cards average about 30; computers should do far better.
        val games = playOut(Golf, 3..3, 1L..20L)
        val avg = games.flatMap { s -> s.players.map { s.scores[it.id]!! } }.average() / 9
        println("golf average per hole: $avg")
        assertTrue(avg < 16, "average per hole $avg")
    }

    @Test fun columnPairsCancel() {
        val ps = listOf(Player("a", "A"), Player("b", "B"))
        var s = Golf.setup(1, ps)
        // Put known cards in A's grid: 7 7 / 2 K / 5 Q (top row 7 2 5, bottom 7 K Q).
        fun c(r: Rank, suit: Suit) = s.cards.values.first { it.rank == r && it.suit == suit }.id
        val ids = listOf(c(Rank.SEVEN, Suit.SPADES), c(Rank.TWO, Suit.HEARTS), c(Rank.FIVE, Suit.CLUBS), c(Rank.SEVEN, Suit.HEARTS), c(Rank.KING, Suit.CLUBS), c(Rank.QUEEN, Suit.CLUBS))
        val placed = ids.map { Placed(it, true) }
        val others = s.zones.map { z -> z.copy(cards = z.cards.filterNot { it.id in ids }) }
        s = s.copy(zones = others).let { st -> st.withZone(st.zone("grid:a")!!.copy(cards = placed)) }
        // 7/7 pair = 0, 2 + K = -2, 5 + Q = 15
        assertEquals(13, Golf.score(s, "a"))
    }

    @Test fun aTurn() {
        val ps = listOf(Player("a", "A"), Player("b", "B"))
        var s = Golf.setup(5, ps)
        val ga = s.zone("grid:a")!!.cards
        s.no(Action.Draw("a", GameState.DECK, "hand:a"))
        s = s.ok(Action.Flip("a", listOf(ga[0].id))).ok(Action.Flip("a", listOf(ga[3].id)))
        s.no(Action.Flip("a", listOf(ga[1].id)))
        val gb = s.zone("grid:b")!!.cards
        s.no(Action.Flip("a", listOf(gb[0].id)))
        s = s.ok(Action.Flip("b", listOf(gb[0].id))).ok(Action.Flip("b", listOf(gb[1].id)))
        assertEquals("a", s.turn, "the player after the dealer starts")
        // Take the discard: it can't go straight back.
        val top = s.zone(GameState.DISCARD)!!.cards.last().id
        s = s.ok(Action.Move("a", listOf(top), "hand:a"))
        s.no(Action.Move("a", listOf(top), GameState.DISCARD))
        s.no(Action.Move("a", listOf(top), "grid:a"))
        val old = s.zone("grid:a")!!.cards[4].id
        s = s.ok(Action.Move("a", listOf(top), "grid:a", 4))
        assertEquals(top, s.zone("grid:a")!!.cards[4].id)
        assertTrue(s.zone("grid:a")!!.cards[4].up)
        assertEquals(6, s.zone("grid:a")!!.cards.size)
        assertEquals(old, s.zone(GameState.DISCARD)!!.cards.last().id)
        assertEquals("b", s.turn)
        // Draw, discard, then turn one over.
        s = s.ok(Action.Draw("b", GameState.DECK, "hand:b"))
        val drawn = s.handOf("b")!!.cards.single()
        assertTrue(drawn.up)
        s = s.ok(Action.Move("b", listOf(drawn.id), GameState.DISCARD))
        assertEquals("b", s.turn)
        s.no(Action.Flip("b", listOf(gb[0].id)))
        s = s.ok(Action.Flip("b", listOf(gb[5].id)))
        assertEquals("a", s.turn)
        assertNull(s.vars[GolfGame.OUT])
    }

    @Test fun inTheGameList() { assertEquals(Golf, Games.byId("golf")); assertEquals(TeeTime, Games.byId("tee-time")) }

    @Test fun teeTimePlaysNineHoles() {
        val games = playOut(TeeTime, 2..6, 1L..6L)
        for (s in games) for (p in s.players) assertEquals(9, s.vars[GolfGame.sheetKey(p.id)]!!.split(",").size)
        val avg = playOut(TeeTime, 3..3, 1L..20L).flatMap { s -> s.players.map { s.scores[it.id]!! } }.average() / 9
        println("tee time average per hole: $avg")
        assertTrue(avg < 35, "average per hole $avg")
    }

    @Test fun teeTimeLines() {
        val d = TeeDeck.cards().associateBy { it.id }
        fun c(face: String) = d.values.first { it.face == face }
        val seven = c("tee/7"); val m = c(TeeDeck.MULLIGAN); val e = c(TeeDeck.EAGLE); val twelve = c("tee/12"); val one = c("tee/1")
        // Top row 7 7 Mulligan: a line. Middle row 12 12 12: a line. Bottom row Eagle 1 7.
        val grid = listOf(seven, seven, m, twelve, twelve, twelve, e, one, seven)
        assertEquals(-3.0 + 1 + 7, TeeTime.scoreOf(grid, 0.0))
        assertTrue(!TeeTime.line(listOf(e, e, e)), "Eagles never make a line")
        assertTrue(TeeTime.line(listOf(m, m, m)))
        // A face-down card breaks a line.
        assertEquals(7.0 + 7 + 5 + 36 - 36 + 1 + 7 - 3 + 0, TeeTime.scoreOf(listOf(seven, seven, null, twelve, twelve, twelve, e, one, seven), 5.0))
    }
}
