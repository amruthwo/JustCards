// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ViewsTest {
    private val handA = GameState.handId("a")
    private val handB = GameState.handId("b")

    @Test
    fun youSeeYourHandOthersSeeBacks() {
        val s = fresh().ok(Action.Deal("a", GameState.DECK, listOf(handA, handB), 5))
        val va = Views.of(s, "a")
        val vb = Views.of(s, "b")
        assertTrue(va.zones.first { it.id == handA }.cards.all { it.id != null && it.rank != null })
        assertTrue(va.zones.first { it.id == handB }.cards.all { it.id == null && it.rank == null && it.suit == null })
        assertEquals(5, va.zones.first { it.id == handB }.cards.size)
        assertTrue(vb.zones.first { it.id == handA }.cards.all { it.id == null })
        assertTrue(va.zones.first { it.id == GameState.DECK }.cards.all { it.id == null })
    }

    @Test
    fun faceUpCardsAreSeenByEveryoneIncludingSpectators() {
        var s = fresh().ok(Action.Draw("a", GameState.DECK, handA, 2))
        val played = s.ids(handA).first()
        s = s.ok(Action.Move("a", listOf(played), GameState.TABLE))
        for (viewer in listOf("a", "b", null)) {
            assertEquals(played, Views.of(s, viewer).zones.first { it.id == GameState.TABLE }.cards.single().id)
        }
    }

    @Test
    fun summaryOnlyNamesCardsTheViewerCanSee() {
        val o = Engine.apply(fresh(), Action.Draw("a", GameState.DECK, handA, 3)) as Outcome.Applied
        assertEquals(3, Views.of(o.state, "a", o.summary).last!!.cards.size)
        val forBob = Views.of(o.state, "b", o.summary).last!!
        assertTrue(forBob.cards.isEmpty())
        assertEquals(3, forBob.count)
    }

    /** No sequence of actions may let a view (or its JSON) carry a card the viewer shouldn't see. */
    @Test
    fun hiddenCardsNeverLeakIntoAnotherPlayersView() {
        var s = GameState.freestyle(5, listOf(alice, bob))
        val rng = SeededRandom(42)
        val zones = listOf(GameState.DECK, GameState.DISCARD, GameState.TABLE, handA, handB)
        repeat(300) {
            val by = if (rng.nextInt(2) == 0) "a" else "b"
            val all = s.zones.flatMap { z -> z.cards.map { it.id } }
            val action = when (rng.nextInt(4)) {
                0 -> Action.Draw(by, zones[rng.nextInt(zones.size)], zones[rng.nextInt(zones.size)])
                1 -> Action.Move(by, listOf(all[rng.nextInt(all.size)]), zones[rng.nextInt(zones.size)], up = rng.nextInt(2) == 0)
                2 -> Action.Flip(by, listOf(all[rng.nextInt(all.size)]))
                else -> Action.Shuffle(by, zones[rng.nextInt(zones.size)])
            }
            val o = Engine.apply(s, action)
            if (o is Outcome.Applied) s = o.state
            val summary = (o as? Outcome.Applied)?.summary
            for (viewer in listOf("a", "b", null)) {
                val v = Views.of(s, viewer, summary)
                val allowed = s.zones.flatMap { z -> z.cards.filter { Views.canSee(z, it, viewer) }.map { it.id } }.toSet()
                val shown = v.zones.flatMap { z -> z.cards.mapNotNull { it.id } }.toSet() + v.last?.cards.orEmpty()
                assertTrue(allowed.containsAll(shown), "viewer $viewer saw $shown, allowed $allowed")
                // The encoded view never contains a rank for a face it may not see.
                val hiddenRanks = v.zones.sumOf { z -> z.cards.count { it.id == null && it.rank != null } }
                assertEquals(0, hiddenRanks)
            }
        }
    }

    @Test
    fun spectatorSeesNoHand() {
        val s = fresh().ok(Action.Deal("a", GameState.DECK, listOf(handA, handB), 3))
        val v = Views.of(s, null)
        assertNull(v.you)
        assertTrue(v.zones.filter { it.kind == ZoneKind.HAND }.flatMap { it.cards }.all { it.id == null })
    }
}
