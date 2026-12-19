// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FreePlayTest {
    private val handA = GameState.handId("a")
    private fun table(deck: String? = null) = FreePlay.table(3, listOf(alice, bob), deck)
    private fun dealt(n: Int = 5) = table().ok(Action.Deal("a", GameState.DECK, listOf(handA, GameState.handId("b")), n))

    @Test
    fun newTableHasDeckAndDiscardOnTheGridAndNoTableRow() {
        val s = table()
        assertEquals("freestyle", s.game)
        assertEquals("0,0", s.zone(GameState.DECK)!!.vars["cell"])
        assertEquals("1,0", s.zone(GameState.DISCARD)!!.vars["cell"])
        assertNull(s.zone(GameState.TABLE))
        assertEquals(52, s.ids(GameState.DECK).size)
        assertTrue(s.vars.isEmpty())
    }

    @Test
    fun decksHaveTheRightCards() {
        assertEquals(54, table("jokers").cards.size)
        val two = table("double")
        assertEquals(104, two.cards.size)
        assertEquals((0 until 104).toList(), two.ids(GameState.DECK).sorted())
        val short = table("piquet")
        assertEquals(32, short.cards.size)
        assertTrue(short.cards.values.all { it.rank == Rank.ACE || it.rank.value >= 7 })
        assertEquals((0 until 32).toList(), short.cards.keys.sorted())
        assertEquals(78, table("tarot").cards.size)
        assertEquals(104, table("switch").cards.size)
        assertEquals(106, table("tee").cards.size)
        assertEquals("tee", table("tee").vars["deck"])
        // A pack that isn't on this device: the standard deck.
        assertEquals(52, table("pack:nobody.nothing@1/deck").cards.size)
        assertEquals(FreePlay.decks.map { it.id }, FreePlay.choices().take(FreePlay.decks.size).map { it.id })
    }

    @Test
    fun droppingOnAnEmptyPlaceStartsAPileThatGoesWhenEmpty() {
        val s = dealt()
        val card = s.ids(handA).first()
        val a = s.ok(Action.Move("a", listOf(card), FreePlay.spotId(3, 1)))
        val spot = a.zone("spot:3,1")!!
        assertEquals(listOf(card), spot.cards.map { it.id })
        assertTrue(spot.cards.single().up)
        assertEquals("3,1", spot.vars["cell"])
        assertEquals(FreePlay.STACK, FreePlay.lookOf(spot))
        val back = a.ok(Action.Move("a", listOf(card), handA))
        assertNull(back.zone("spot:3,1"))
    }

    @Test
    fun severalCardsAtOnceMakeARow() {
        val s = dealt()
        val three = s.ids(handA).take(3)
        val a = s.ok(Action.Move("a", three, FreePlay.spotId(0, 2)))
        assertEquals(FreePlay.ROW, FreePlay.lookOf(a.zone("spot:0,2")!!))
    }

    @Test
    fun placesOffTheGridOrTakenAreRefused() {
        val s = dealt()
        val card = s.ids(handA).first()
        assertEquals("no_zone", s.no(Action.Move("a", listOf(card), "spot:10,0")).code)
        assertEquals("no_zone", s.no(Action.Move("a", listOf(card), "spot:x")).code)
        // The deck's place.
        assertEquals("no_zone", s.no(Action.Move("a", listOf(card), "spot:0,0")).code)
    }

    @Test
    fun playToTableStartsAPileAtTheFirstFreePlace() {
        val s = dealt()
        val (c1, c2) = s.ids(handA).take(2)
        val a = s.ok(Action.Move("a", listOf(c1), GameState.TABLE))
        assertEquals(listOf(c1), a.ids("spot:2,0"))
        val b = a.ok(Action.Move("a", listOf(c2), GameState.TABLE))
        assertEquals(listOf(c2), b.ids("spot:3,0"))
        // A draw to the table too.
        val c = b.ok(Action.Draw("a", GameState.DECK, GameState.TABLE))
        assertEquals(1, c.ids("spot:4,0").size)
    }

    @Test
    fun freeCellFillsTheSmallGridFirst() {
        var s = table()
        repeat(16) { s = s.ok(Action.Draw("a", GameState.DECK, GameState.TABLE)) }
        // 6 x 3 = 18 places, two of them the deck and the discard pile.
        assertEquals(6 * 3, s.zones.count { FreePlay.onGrid(it) })
        assertEquals(6 to 0, FreePlay.freeCell(s))
    }

    @Test
    fun landingFaceIsThePilesUnlessTheMoveSays() {
        val s = dealt()
        val (c1, c2, c3) = s.ids(handA).take(3)
        val a = s.ok(Action.Move("a", listOf(c1), "spot:2,1"))
        val down = a.ok(Action.Pile("a", "spot:2,1", up = false))
        assertEquals("down", down.zone("spot:2,1")!!.vars["land"])
        val b = down.ok(Action.Move("a", listOf(c2), "spot:2,1"))
        assertFalse(b.zone("spot:2,1")!!.cards.last().up)
        val c = b.ok(Action.Move("a", listOf(c3), "spot:2,1", up = true))
        assertTrue(c.zone("spot:2,1")!!.cards.last().up)
        // The discard pile can take cards face down too, and deals honor it.
        val d = s.ok(Action.Pile("a", GameState.DISCARD, up = false)).ok(Action.Draw("a", GameState.DECK, GameState.DISCARD))
        assertFalse(d.zone(GameState.DISCARD)!!.cards.single().up)
    }

    @Test
    fun turningAPileOverReversesAndFlipsIt() {
        val s = dealt()
        val three = s.ids(handA).take(3)
        val a = s.ok(Action.Move("a", three, "spot:1,1"))
        val t = a.ok(Action.Pile("a", "spot:1,1", turn = true))
        assertEquals(three.reversed(), t.ids("spot:1,1"))
        assertTrue(t.zone("spot:1,1")!!.cards.none { it.up })
        // The deck turned over is face up, bottom card on top.
        val deck = s.ids(GameState.DECK)
        val d = s.ok(Action.Pile("b", GameState.DECK, turn = true))
        assertEquals(deck.reversed(), d.ids(GameState.DECK))
        assertTrue(d.zone(GameState.DECK)!!.cards.all { it.up })
    }

    @Test
    fun looksChange() {
        val s = dealt().let { it.ok(Action.Move("a", it.ids(handA).take(2), "spot:4,2")) }
        val col = s.ok(Action.Pile("b", "spot:4,2", look = FreePlay.COLUMN))
        assertEquals(FreePlay.COLUMN, FreePlay.lookOf(col.zone("spot:4,2")!!))
        assertEquals("bad_look", s.no(Action.Pile("a", "spot:4,2", look = "heap")).code)
        assertEquals("nothing_to_do", s.no(Action.Pile("a", "spot:4,2")).code)
        assertEquals("nothing_to_do", s.no(Action.Pile("a", handA, look = FreePlay.ROW)).code)
    }

    @Test
    fun wholePilesMoveToFreePlacesOrOntoOtherPiles() {
        val s = dealt()
        val (c1, c2) = s.ids(handA).take(2)
        val a = s.ok(Action.Move("a", listOf(c1), "spot:2,1")).ok(Action.Pile("a", "spot:2,1", look = FreePlay.ROW))
        val moved = a.ok(Action.Pile("b", "spot:2,1", to = "spot:5,2"))
        assertNull(moved.zone("spot:2,1"))
        assertEquals(listOf(c1), moved.ids("spot:5,2"))
        assertEquals("5,2", moved.zone("spot:5,2")!!.vars["cell"])
        assertEquals(FreePlay.ROW, FreePlay.lookOf(moved.zone("spot:5,2")!!))
        // The deck moves too, and keeps its id.
        val deck = moved.ok(Action.Pile("a", GameState.DECK, to = "spot:3,0"))
        assertEquals("3,0", deck.zone(GameState.DECK)!!.vars["cell"])
        assertEquals("place_taken", deck.no(Action.Pile("a", GameState.DISCARD, to = "spot:3,0")).code)
        // The old place is free again.
        val drop = deck.ok(Action.Move("a", listOf(c2), "spot:0,0"))
        assertEquals(listOf(c2), drop.ids("spot:0,0"))
        // A pile onto another: on top, faces as they were.
        val merged = drop.ok(Action.Pile("a", "spot:0,0", to = "spot:5,2"))
        assertNull(merged.zone("spot:0,0"))
        assertEquals(listOf(c1, c2), merged.ids("spot:5,2"))
        // The discard pile onto the deck stays, empty.
        val d2 = merged.ok(Action.Pile("a", "spot:5,2", to = GameState.DISCARD)).ok(Action.Pile("a", GameState.DISCARD, to = GameState.DECK))
        assertNotNull(d2.zone(GameState.DISCARD))
        assertTrue(d2.zone(GameState.DISCARD)!!.cards.isEmpty())
        assertEquals(listOf(c1, c2), d2.ids(GameState.DECK).takeLast(2))
    }

    @Test
    fun areasBelongToTheirOwner() {
        val s = dealt()
        val (c1, c2) = s.ids(handA).take(2)
        val row0 = FreePlay.areaId("a", 0)
        val a = s.ok(Action.Move("a", listOf(c1, c2), row0))
        val z = a.zone(row0)!!
        assertEquals("a", z.owner)
        assertTrue(z.cards.all { it.up })
        // Bob can look, not take, change or move it.
        assertEquals("not_your_area", a.no(Action.Move("b", listOf(c1), GameState.handId("b"))).code)
        assertEquals("not_your_area", a.no(Action.Flip("b", listOf(c1))).code)
        assertEquals("not_your_area", a.no(Action.Pile("b", row0, look = FreePlay.STACK)).code)
        assertEquals("not_your_area", a.no(Action.Pile("b", row0, to = "spot:3,2")).code)
        // Alice can. A row put out in the middle becomes everyone's pile.
        val out = a.ok(Action.Pile("a", row0, to = "spot:3,2"))
        assertNull(out.zone(row0))
        assertNull(out.zone("spot:3,2")!!.owner)
        assertEquals(listOf(c1, c2), out.ids("spot:3,2"))
        assertEquals(FreePlay.ROW, FreePlay.lookOf(out.zone("spot:3,2")!!))
        // A pile from the middle onto a new area row.
        val back = out.ok(Action.Pile("a", "spot:3,2", to = FreePlay.areaId("a", 2)))
        assertEquals(listOf(c1, c2), back.ids("area:a:2"))
        // Rows only up to three, only for seated players.
        assertEquals("no_zone", s.no(Action.Move("a", listOf(c1), "area:a:3")).code)
        assertEquals("no_zone", s.no(Action.Move("a", listOf(c1), "area:zed:0")).code)
    }

    @Test
    fun ownersFaceDownAreaCardsAreTheirsToSee() {
        val s = dealt()
        val c1 = s.ids(handA).first()
        val a = s.ok(Action.Move("a", listOf(c1), FreePlay.areaId("a", 0), up = false))
        val mine = Views.of(a, "a").zones.first { it.id == "area:a:0" }
        val theirs = Views.of(a, "b").zones.first { it.id == "area:a:0" }
        assertEquals(c1, mine.cards.single().id)
        assertNull(theirs.cards.single().id)
        assertEquals("row", mine.vars["look"])
    }

    @Test
    fun leavingPutsTheAreaOnTheDiscardPile() {
        val s = dealt()
        val c1 = s.ids(handA).first()
        val a = s.ok(Action.Move("a", listOf(c1), FreePlay.areaId("a", 1))).ok(Action.Leave("a", "a"))
        assertNull(a.zone("area:a:1"))
        assertTrue(c1 in a.ids(GameState.DISCARD))
        assertEquals(52, a.zones.sumOf { it.cards.size })
    }

    @Test
    fun gatherClearsThePiles() {
        val s = dealt().let { it.ok(Action.Move("a", it.ids(handA).take(2), "spot:4,1")) }
        val g = s.ok(Action.Gather("a"))
        assertNull(g.zone("spot:4,1"))
        assertEquals(52, g.ids(GameState.DECK).size)
        assertEquals("0,0", g.zone(GameState.DECK)!!.vars["cell"])
    }

    @Test
    fun hiddenPilesMoveForGuestsByPosition() {
        // A guest sees a face-down pile only as backs; it names cards by position and the pile by id.
        val s = dealt()
        val v = Masker().apply(Views.of(s, "b"))
        val top = v.zone(GameState.DECK)!!.cards.last().id
        val move = Masker.unmask(v, Action.Move("b", listOf(top), "spot:4,0"))!!
        val after = s.ok(move)
        assertEquals(1, after.ids("spot:4,0").size)
        assertTrue(after.zone("spot:4,0")!!.cards.single().up)
    }

    @Test
    fun theGuestsStandInsFollowAMovedPile() {
        val s = dealt().ok(Action.Pile("a", GameState.DECK, to = "spot:5,0"))
        val m = Masker()
        val before = m.apply(Views.of(s, "b"))
        val ids = before.ids(GameState.DECK)
        val s2 = s.ok(Action.Pile("a", GameState.DECK, turn = true)).ok(Action.Pile("a", GameState.DECK, turn = true))
        assertEquals(s.ids(GameState.DECK), s2.ids(GameState.DECK))
        // A face-down spot moved to another place keeps the guest's stand-in ids.
        val spot = s.ok(Action.Draw("a", GameState.DECK, "spot:2,2", 3, up = false))
        val m2 = Masker()
        val v1 = m2.apply(Views.of(spot, "b")).ids("spot:2,2")
        val moved = spot.ok(Action.Pile("a", "spot:2,2", to = "spot:3,2"))
        val (st, sum) = (Engine.apply(spot, Action.Pile("a", "spot:2,2", to = "spot:3,2")) as Outcome.Applied).let { it.state to it.summary }
        assertEquals(moved, st)
        val v2 = m2.apply(Views.of(st, "b", sum)).ids("spot:3,2")
        assertEquals(v1, v2)
        assertEquals(ids.size, before.ids(GameState.DECK).size)
    }

    @Test
    fun otherGamesRefuseThePileAction() {
        for (g in Games.all) {
            if (g === Freestyle) continue
            val s = g.setup(1, Bots.fill(g, listOf(alice, bob).take(minOf(2, g.players.last)), g.fillTo))
            val r = Engine.apply(s, Action.Pile("a", GameState.DECK, look = FreePlay.ROW))
            assertTrue(r is Outcome.Rejected, "${g.id} allowed a pile change")
        }
    }

    @Test
    fun pileActionWireShape() {
        assertEquals(
            """{"t":"act","id":1,"action":{"type":"pile","by":"p","zone":"spot:2,1","look":"row"}}""",
            Wire.encode(ClientMessage.Act(1, Action.Pile("p", "spot:2,1", look = "row"))),
        )
        assertEquals(
            """{"type":"pile","by":"p","zone":"deck","turn":true,"to":"spot:0,1"}""",
            Wire.json.encodeToString(Action.serializer(), Action.Pile("p", "deck", turn = true, to = "spot:0,1")),
        )
        // Zones send their vars only when they have some.
        val z = ZoneView("deck", ZoneKind.DECK, ZoneLayout.STACK, Visibility.HIDDEN, cards = emptyList())
        assertTrue("vars" !in Wire.json.encodeToString(ZoneView.serializer(), z))
        assertTrue(""""vars":{"cell":"0,0"}""" in Wire.json.encodeToString(ZoneView.serializer(), z.copy(vars = mapOf("cell" to "0,0"))))
        assertEquals(4, PROTOCOL_VERSION)
    }

    @Test
    fun handoverRenamesAreas() {
        val s = dealt().let { it.ok(Action.Move("b", it.ids(GameState.handId("b")).take(1), FreePlay.areaId("b", 0))) }
        val r = Seating.renameIds(s, mapOf("b" to "host", "a" to "b"))
        assertNotNull(r.zone("area:host:0"))
        assertEquals("host", r.zone("area:host:0")!!.owner)
    }
}
