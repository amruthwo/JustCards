// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MaskedTest {
    private val a = Player("a", "Ann")
    private val b = Player("b", "Bob")
    private fun table() = GameState.freestyle(7, listOf(a, b))

    private fun step(s: GameState, action: Action): Pair<GameState, Summary> {
        val o = Engine.apply(s, action)
        assertIs<Outcome.Applied>(o)
        return o.state to o.summary
    }

    @Test
    fun hiddenCardsGetStandInsAndOwnCardsAreReal() {
        var s = table()
        s = step(s, Action.Deal(a.id, GameState.DECK, listOf(GameState.handId(a.id), GameState.handId(b.id)), 3)).first
        val m = Masker().apply(Views.of(s, a.id))
        assertEquals(s.zones.map { it.cards.size }, m.zones.map { it.cards.size })
        assertTrue(m.handOf(a.id)!!.cards.all { it.id >= 0 && m.cards[it.id] == s.cards[it.id] })
        assertTrue(m.handOf(b.id)!!.cards.all { it.id < 0 })
        assertTrue(m.zone(GameState.DECK)!!.cards.all { it.id < 0 })
        // Every card has exactly one entry, and ids are unique.
        val ids = m.zones.flatMap { z -> z.cards.map { it.id } }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(ids.toSet(), m.cards.keys)
    }

    @Test
    fun cardsKeepTheirFaces() {
        // Cards with faces (tarot, Switcheroo, packs) must reach an Android guest with them, or it draws them wrong.
        var s = table()
        s = s.copy(cards = s.cards.mapValues { (_, c) -> c.copy(face = "tarot/major-${c.id % 22}") })
        s = step(s, Action.Deal(a.id, GameState.DECK, listOf(GameState.handId(a.id), GameState.handId(b.id)), 3)).first
        val m = Masker().apply(Views.of(s, a.id))
        assertTrue(m.handOf(a.id)!!.cards.all { m.cards[it.id]!!.face == s.cards[it.id]!!.face })
        assertTrue(m.handOf(b.id)!!.cards.all { Masker.backOf(m.cards[it.id]!!) == null }) // not pack cards: the theme's back
    }

    @Test
    fun aHiddenDrawKeepsItsStandInSoItCanFly() {
        val masker = Masker()
        var s = table()
        val before = masker.apply(Views.of(s, a.id))
        val top = before.zone(GameState.DECK)!!.cards.last().id
        val (s2, sum) = step(s, Action.Draw(b.id, GameState.DECK, GameState.handId(b.id)))
        s = s2
        val after = masker.apply(Views.of(s, a.id, sum))
        assertEquals(listOf(top), after.handOf(b.id)!!.cards.map { it.id })
        // The rest of the deck kept its ids.
        assertEquals(before.zone(GameState.DECK)!!.cards.dropLast(1).map { it.id }, after.zone(GameState.DECK)!!.cards.map { it.id })
    }

    @Test
    fun ownDrawRevealsTheRealCard() {
        val masker = Masker()
        var s = table()
        masker.apply(Views.of(s, a.id))
        val (s2, sum) = step(s, Action.Draw(a.id, GameState.DECK, GameState.handId(a.id)))
        s = s2
        val after = masker.apply(Views.of(s, a.id, sum))
        val id = after.handOf(a.id)!!.cards.single().id
        assertTrue(id >= 0)
        assertEquals(s.handOf(a.id)!!.cards.single().id, id)
    }

    @Test
    fun standInsBecomePositionsForTheHost() {
        val m = Masker().apply(Views.of(table(), a.id))
        val top = m.zone(GameState.DECK)!!.cards.last().id
        val move = Masker.unmask(m, Action.Move(a.id, listOf(top), GameState.TABLE))
        assertIs<Action.Move>(move)
        assertEquals(GameState.DECK, move.from)
        assertEquals(listOf(51), move.at)
        assertTrue(move.cards.isEmpty())
        // And the host accepts it.
        val o = Engine.apply(table(), move)
        assertIs<Outcome.Applied>(o)
        assertEquals(1, o.state.zone(GameState.TABLE)!!.cards.size)
    }

    @Test
    fun realCardsPassThrough() {
        var s = table()
        s = step(s, Action.Draw(a.id, GameState.DECK, GameState.handId(a.id))).first
        val m = Masker().apply(Views.of(s, a.id))
        val id = m.handOf(a.id)!!.cards.single().id
        val act = Action.Move(a.id, listOf(id), GameState.TABLE)
        assertEquals(act, Masker.unmask(m, act))
        assertNotNull(m.cards[id])
    }
}
