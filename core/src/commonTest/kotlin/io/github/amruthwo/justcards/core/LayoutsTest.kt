// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LayoutsTest {
    private val handA = GameState.handId("a")
    private val handB = GameState.handId("b")

    /** Seven each from two decks, a face-down column of four, a face-up row of three landing face down, two on the discard pile. */
    private fun busy(): GameState {
        var s = FreePlay.table(5, listOf(alice, bob), "double")
        s = s.ok(Action.Deal("a", GameState.DECK, listOf(handA, handB), 7))
        s = s.ok(Action.Draw("a", GameState.DECK, "spot:3,1", 4, up = false))
        s = s.ok(Action.Pile("a", "spot:3,1", look = FreePlay.COLUMN))
        s = s.ok(Action.Draw("a", GameState.DECK, "spot:5,0", 3, up = true))
        s = s.ok(Action.Pile("a", "spot:5,0", look = FreePlay.ROW, up = false))
        s = s.ok(Action.Draw("a", GameState.DECK, GameState.DISCARD, 2))
        s = s.ok(Action.Pile("a", GameState.DECK, to = "spot:0,2"))
        // Bob played one card away: most hands still hold seven.
        s = s.ok(Action.Move("b", listOf(s.ids(handB).first()), GameState.handId("a")))
        s = s.ok(Action.Move("a", listOf(s.ids(handA).first()), FreePlay.areaId("a", 0)))
        return s
    }

    @Test
    fun captureRecordsDeckDealPilesAndDiscard() {
        val l = Layouts.capture(busy(), "id1", "  Patience for two  ")
        assertEquals("Patience for two", l.name)
        assertEquals("double", l.deck)
        assertEquals("0,2", l.deckCell)
        assertEquals("1,0", l.discardCell)
        assertEquals(2, l.discard)
        assertEquals(listOf(LayoutPile("5,0", FreePlay.ROW, 3, true, "down"), LayoutPile("3,1", FreePlay.COLUMN, 4, false)), l.piles)
        assertEquals("2 piles, 7 cards each, Two decks", Layouts.describe(l))
    }

    @Test
    fun startingALayoutSetsTheTableUpAgain() {
        val l = Layouts.capture(busy(), "id1", "Two")
        val players = listOf(alice, bob, Player("c", "Cy"))
        val s = Layouts.start(11, players, l)
        assertEquals("double", s.vars["deck"])
        assertEquals("0,2", s.zone(GameState.DECK)!!.vars["cell"])
        players.forEach { assertEquals(7, s.ids(GameState.handId(it.id)).size) }
        val row = s.zone("spot:5,0")!!
        assertEquals(3, row.cards.size); assertTrue(row.cards.all { it.up })
        assertEquals(FreePlay.ROW, FreePlay.lookOf(row)); assertEquals("down", row.vars["land"])
        val col = s.zone("spot:3,1")!!
        assertEquals(4, col.cards.size); assertTrue(col.cards.none { it.up })
        assertEquals(FreePlay.COLUMN, FreePlay.lookOf(col))
        assertEquals(2, s.ids(GameState.DISCARD).size)
        assertEquals(104 - 21 - 7 - 2, s.ids(GameState.DECK).size)
        assertEquals(0L, s.seq)
        // Every card still there exactly once.
        assertEquals((0 until 104).toList(), s.zones.flatMap { z -> z.cards.map { it.id } }.sorted())
        // A different shuffle each time, the same layout.
        val t = Layouts.start(12, players, l)
        assertFalse(s.ids(GameState.handId("a")) == t.ids(GameState.handId("a")))
    }

    @Test
    fun aShortDeckDealsWhatItHas() {
        val l = SavedLayout("x", "Big", deal = 20, piles = listOf(LayoutPile("2,0", count = 10), LayoutPile("3,0", count = 10)))
        val s = Layouts.start(1, listOf(alice, bob), l)
        assertEquals(20, s.ids(handA).size)
        assertEquals(10, s.ids("spot:2,0").size)
        assertEquals(2, s.ids("spot:3,0").size)
        assertEquals(0, s.ids(GameState.DECK).size)
    }

    @Test
    fun aBadLayoutDoesNoHarm() {
        val l = SavedLayout("x", "Odd", deck = "nothing", deckCell = "zz", piles = listOf(LayoutPile("0,0", count = 3), LayoutPile("9,9", count = 2), LayoutPile("4,1", look = "spiral", count = 2)))
        val s = Layouts.start(1, listOf(alice), l)
        assertEquals("0,0", s.zone(GameState.DECK)!!.vars["cell"])
        // The deck's own place and a cell off the grid are skipped; a strange look keeps the usual one (two cards: a row).
        assertEquals(null, s.zone("spot:0,0"))
        assertEquals(null, s.zone("spot:9,9"))
        assertEquals(FreePlay.ROW, FreePlay.lookOf(s.zone("spot:4,1")!!))
        // A stack of several is put back as a stack.
        val t = Layouts.start(1, listOf(alice), SavedLayout("y", "Stack", piles = listOf(LayoutPile("2,1", FreePlay.STACK, 5))))
        assertEquals(FreePlay.STACK, FreePlay.lookOf(t.zone("spot:2,1")!!))
    }

    @Test
    fun layoutsRoundTripAndBadTextIsEmpty() {
        val all = listOf(Layouts.capture(busy(), "a", "One"), SavedLayout("b", "Two"))
        assertEquals(all, Layouts.decode(Layouts.encode(all)))
        assertEquals(emptyList(), Layouts.decode("not json"))
        assertEquals(emptyList(), Layouts.decode(null))
    }
}
