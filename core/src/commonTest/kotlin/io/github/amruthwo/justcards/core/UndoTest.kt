// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UndoTest {
    private val handA = GameState.handId("a")
    private fun table() = FreePlay.table(3, listOf(alice, bob))
    private fun Timeline.ok(a: Action): Outcome.Applied = apply(a) as? Outcome.Applied ?: error("refused: ${(apply(a) as Outcome.Rejected).reason}")
    private fun Timeline.no(a: Action): Reason = (apply(a) as? Outcome.Rejected)?.reason ?: error("was allowed: $a")

    @Test
    fun undoPutsBackTheStepBeforeAndSaysWhatItTookBack() {
        val t = Timeline(table())
        t.ok(Action.Deal("a", GameState.DECK, listOf(handA, GameState.handId("b")), 5))
        val dealt = t.state
        val card = dealt.ids(handA).first()
        t.ok(Action.Move("a", listOf(card), FreePlay.spotId(2, 1)))
        val o = t.ok(Action.Undo("b"))
        assertEquals("undo", o.summary.type)
        assertEquals("b", o.summary.by)
        assertEquals("move", o.summary.undid)
        assertEquals(dealt.zones, t.state.zones)
        assertNull(t.state.zone("spot:2,1"))
        // A new number, so clients take the older table.
        assertEquals(dealt.seq + 2, t.state.seq)
        t.ok(Action.Undo("a"))
        assertEquals(52, t.state.ids(GameState.DECK).size)
        assertEquals(Undo.nothing, t.no(Action.Undo("a")))
    }

    @Test
    fun keepsTwentyStepsAndSeatingStartsAgain() {
        val t = Timeline(table())
        repeat(25) { t.ok(Action.Counter("a", "a", 1)) }
        assertEquals(Undo.KEEP, t.steps)
        repeat(Undo.KEEP) { t.ok(Action.Undo("a")) }
        assertEquals("5", t.state.vars["count:a"])
        assertEquals(Undo.nothing, t.no(Action.Undo("a")))
        t.ok(Action.Counter("a", "a", 1))
        t.ok(Action.Join("a", Player("c", "Cy")))
        assertEquals(0, t.steps)
        assertEquals(Undo.nothing, t.no(Action.Undo("a")))
    }

    @Test
    fun onlyInFreePlayAndOnlyForPlayers() {
        val t = Timeline(table())
        t.ok(Action.Counter("a", "a", 1))
        assertEquals(Reasons.noPlayer, t.no(Action.Undo("zed")))
        val golf = Timeline(Games.byId("golf").setup(4, listOf(alice, bob)))
        assertEquals(Undo.notHere, golf.no(Action.Undo("a")))
        // The engine alone can't undo.
        assertTrue(Engine.apply(table(), Action.Undo("a")) is Outcome.Rejected)
    }

    @Test
    fun aSaveWithUndoReplays() {
        val start = table()
        val acts = listOf(
            Action.Deal("a", GameState.DECK, listOf(handA, GameState.handId("b")), 3),
            Action.Shuffle("a", GameState.DECK),
            Action.Undo("b"),
            Action.Score("a", "b", 0, 12),
        )
        val t = Timeline(start)
        acts.forEach { t.ok(it) }
        val save = SaveFile(savedAt = 1, start = start, actions = acts, snapshot = t.state)
        assertEquals(t.state, Saves.decode(Saves.encode(save)).snapshot)
    }

    @Test
    fun scorePadWritesClearsAndTotals() {
        var s = table()
        s = s.ok(Action.Score("a", "a", 0, 10))
        s = s.ok(Action.Score("b", "b", 0, -3))
        s = s.ok(Action.Score("b", "a", 1, 7))
        assertEquals("10,7", s.vars["sheet:a"])
        assertEquals(2, ScorePad.rounds(s))
        assertEquals(17, ScorePad.total(s.vars, "a"))
        // A blank box in the middle stays a blank.
        s = s.ok(Action.Score("a", "b", 2, 4))
        assertEquals("-3,,4", s.vars["sheet:b"])
        assertEquals(listOf("-3", "", "4"), ScorePad.boxes(s.vars, "b"))
        s = s.ok(Action.Score("a", "b", 2))
        assertEquals("-3", s.vars["sheet:b"])
        // Only the row after the last is new.
        assertEquals(ScorePad.badRound, s.no(Action.Score("a", "a", 5, 1)))
        assertEquals(ScorePad.tooBig, s.no(Action.Score("a", "a", 0, 10_000_000)))
        assertEquals(Reasons.noPlayer, s.no(Action.Score("a", "zed", 0, 1)))
        s = s.ok(Action.Score("a", clear = true))
        assertEquals(0, ScorePad.rounds(s))
    }

    @Test
    fun countersAddAndClear() {
        var s = table()
        s = s.ok(Action.Counter("b", "a", 5))
        s = s.ok(Action.Counter("a", "a", -2))
        assertEquals(3, ScorePad.counter(s.vars, "a"))
        assertNull(ScorePad.counter(s.vars, "b"))
        assertEquals(ScorePad.nothingToAdd, s.no(Action.Counter("a", "a", 0)))
        s = s.ok(Action.Counter("a", clear = true))
        assertNull(ScorePad.counter(s.vars, "a"))
    }

    @Test
    fun otherGamesRefuseThePad() {
        val golf = Games.byId("golf").setup(4, listOf(alice, bob))
        assertEquals(GameRules.notInThisGame, golf.no(Action.Score("a", "a", 0, 1)))
        assertEquals(GameRules.notInThisGame, golf.no(Action.Counter("a", "a", 1)))
    }

    @Test
    fun everyoneSeesThePadAndAndroidGuestsKeepIt() {
        val s = table().ok(Action.Score("a", "b", 0, 9)).ok(Action.Counter("a", "a", 2))
        val v = Views.of(s, "b")
        assertEquals(mapOf("sheet:b" to "9", "count:a" to "2"), v.vars)
        assertEquals(v.vars, Masker().apply(v).vars)
        // A game's own vars aren't sent this way.
        assertTrue(Views.of(Games.byId("golf").setup(4, listOf(alice, bob)), "a").vars.isEmpty())
    }

    @Test
    fun wireShape() {
        assertEquals("""{"type":"undo","by":"a"}""", Wire.json.encodeToString(Action.serializer(), Action.Undo("a")))
        assertEquals("""{"type":"score","by":"a","player":"b","round":1,"value":5}""", Wire.json.encodeToString(Action.serializer(), Action.Score("a", "b", 1, 5)))
        assertEquals("""{"type":"score","by":"a","clear":true}""", Wire.json.encodeToString(Action.serializer(), Action.Score("a", clear = true)))
        assertEquals("""{"type":"counter","by":"a","player":"b","add":-1}""", Wire.json.encodeToString(Action.serializer(), Action.Counter("a", "b", -1)))
    }
}
