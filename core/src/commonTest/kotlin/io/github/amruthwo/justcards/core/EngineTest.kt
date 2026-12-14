// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

internal val alice = Player("a", "Alice")
internal val bob = Player("b", "Bob")

internal fun fresh(seed: Long = 1) = GameState.freestyle(seed, listOf(alice, bob))

internal fun GameState.ok(a: Action): GameState = when (val o = Engine.apply(this, a)) {
    is Outcome.Applied -> o.state
    is Outcome.Rejected -> error("rejected: ${o.reason}")
}

internal fun GameState.no(a: Action): Reason = (Engine.apply(this, a) as? Outcome.Rejected)?.reason ?: error("was allowed: $a")

internal fun GameState.ids(zone: String) = zone(zone)!!.cards.map { it.id }

class EngineTest {
    private val handA = GameState.handId("a")
    private val handB = GameState.handId("b")

    @Test
    fun freshTableHasEveryCardOnceInTheDeck() {
        val s = fresh()
        assertEquals(52, s.ids(GameState.DECK).size)
        assertEquals((0 until 52).toList(), s.ids(GameState.DECK).sorted())
        assertTrue(s.zone(GameState.DECK)!!.cards.none { it.up })
    }

    @Test
    fun sameSeedSameGame() {
        assertEquals(fresh(7), fresh(7))
        assertNotEquals(fresh(7).ids(GameState.DECK), fresh(8).ids(GameState.DECK))
    }

    @Test
    fun dealGoesRoundTheTableFromTheTop() {
        val s = fresh()
        val deck = s.ids(GameState.DECK)
        val t = s.ok(Action.Deal("a", GameState.DECK, listOf(handA, handB), 3))
        assertEquals(listOf(deck[51], deck[49], deck[47]), t.ids(handA))
        assertEquals(listOf(deck[50], deck[48], deck[46]), t.ids(handB))
        assertEquals(46, t.ids(GameState.DECK).size)
        assertEquals(1, t.seq)
    }

    @Test
    fun drawToHandIsFaceDownPlayToTableIsFaceUp() {
        val s = fresh().ok(Action.Draw("a", GameState.DECK, handA, 2))
        assertTrue(s.zone(handA)!!.cards.none { it.up })
        val card = s.ids(handA).first()
        val t = s.ok(Action.Move("a", listOf(card), GameState.TABLE))
        assertEquals(listOf(Placed(card, true)), t.zone(GameState.TABLE)!!.cards)
        assertEquals(1, t.ids(handA).size)
    }

    @Test
    fun cannotTouchAnotherPlayersHand() {
        val s = fresh().ok(Action.Deal("a", GameState.DECK, listOf(handA, handB), 2))
        val bobs = s.ids(handB).first()
        assertEquals("not_your_hand", s.no(Action.Move("a", listOf(bobs), GameState.TABLE)).code)
        assertEquals("not_your_hand", s.no(Action.Draw("a", handB, handA)).code)
        assertEquals("not_your_hand", s.no(Action.Sort("a", handB, SortMode.SUIT)).code)
        assertEquals("not_your_hand", s.no(Action.Flip("a", listOf(bobs))).code)
    }

    @Test
    fun nonsenseIsRejected() {
        val s = fresh()
        assertEquals("no_zone", s.no(Action.Draw("a", "nowhere", handA)).code)
        assertEquals("not_enough_cards", s.no(Action.Draw("a", GameState.DISCARD, handA)).code)
        assertEquals("bad_count", s.no(Action.Draw("a", GameState.DECK, handA, 0)).code)
        assertEquals("card_missing", s.no(Action.Move("a", listOf(999), GameState.TABLE)).code)
        assertEquals("not_enough_cards", s.no(Action.Deal("a", GameState.DECK, listOf(handA, handB), 27)).code)
    }

    @Test
    fun sortBySuitAlternatesColoursThenRankAceHigh() {
        var s = fresh().ok(Action.Draw("a", GameState.DECK, handA, 13))
        s = s.ok(Action.Sort("a", handA, SortMode.SUIT))
        val cards = s.ids(handA).map { s.cards.getValue(it) }
        val suits = cards.map { it.suit!! }
        assertEquals(suits.sortedBy { listOf(Suit.SPADES, Suit.HEARTS, Suit.CLUBS, Suit.DIAMONDS).indexOf(it) }, suits)
        for (run in cards.groupBy { it.suit }.values) {
            val values = run.map { if (it.rank == Rank.ACE) 14 else it.rank.value }
            assertEquals(values.sorted(), values)
        }
    }

    @Test
    fun sortByRank() {
        var s = fresh().ok(Action.Draw("a", GameState.DECK, handA, 20))
        s = s.ok(Action.Sort("a", handA, SortMode.RANK, aceHigh = false))
        val values = s.ids(handA).map { s.cards.getValue(it).rank.value }
        assertEquals(values.sorted(), values)
    }

    @Test
    fun reorderMustBeTheSameCards() {
        val s = fresh().ok(Action.Draw("a", GameState.DECK, handA, 3))
        val ids = s.ids(handA)
        assertEquals(ids.reversed(), s.ok(Action.Reorder("a", handA, ids.reversed())).ids(handA))
        assertEquals("bad_order", s.no(Action.Reorder("a", handA, ids.drop(1))).code)
        assertEquals("bad_order", s.no(Action.Reorder("a", handA, ids.drop(1) + 999)).code)
    }

    @Test
    fun moveInsertsAtIndex() {
        val s = fresh().ok(Action.Draw("a", GameState.DECK, handA, 4))
        val (x, y, z, w) = s.ids(handA)
        assertEquals(listOf(y, z, x, w), s.ok(Action.Move("a", listOf(x), handA, index = 2)).ids(handA))
    }

    @Test
    fun shuffleIsDeterministicAndAdvancesTheGenerator() {
        val s = fresh()
        val a = s.ok(Action.Shuffle("a", GameState.DECK))
        val b = s.ok(Action.Shuffle("a", GameState.DECK))
        assertEquals(a, b)
        assertNotEquals(s.ids(GameState.DECK), a.ids(GameState.DECK))
        assertNotEquals(a.ids(GameState.DECK), a.ok(Action.Shuffle("a", GameState.DECK)).ids(GameState.DECK))
    }

    @Test
    fun gatherCollectsEverythingFaceDown() {
        var s = fresh().ok(Action.Deal("a", GameState.DECK, listOf(handA, handB), 5))
        s = s.ok(Action.Move("a", listOf(s.ids(handA).first()), GameState.TABLE))
        s = s.ok(Action.Gather("a"))
        assertEquals(52, s.ids(GameState.DECK).size)
        assertTrue(s.zones.filter { it.id != GameState.DECK }.all { it.cards.isEmpty() })
        assertTrue(s.zone(GameState.DECK)!!.cards.none { it.up })
    }

    @Test
    fun joinAndLeave() {
        val carol = Player("c", "Carol")
        var s = fresh().ok(Action.Join("a", carol))
        assertIs<Zone>(s.handOf("c"))
        assertEquals("player_exists", s.no(Action.Join("a", carol)).code)
        s = s.ok(Action.Draw("c", GameState.DECK, GameState.handId("c"), 3))
        s = s.ok(Action.Leave("a", "c"))
        assertEquals(null, s.handOf("c"))
        assertEquals(3, s.ids(GameState.DISCARD).size)
        assertEquals(52, s.zones.sumOf { it.cards.size })
    }

    @Test
    fun cardsAreNeverLostOrDuplicated() {
        var s = GameState.freestyle(3, listOf(alice, bob), jokers = 2)
        val rng = SeededRandom(99)
        val zones = listOf(GameState.DECK, GameState.DISCARD, GameState.TABLE, handA, handB)
        repeat(500) {
            val by = if (rng.nextInt(2) == 0) "a" else "b"
            val all = s.zones.flatMap { z -> z.cards.map { it.id } }
            val action = when (rng.nextInt(6)) {
                0 -> Action.Draw(by, zones[rng.nextInt(zones.size)], zones[rng.nextInt(zones.size)], 1 + rng.nextInt(3))
                1 -> Action.Move(by, listOf(all[rng.nextInt(all.size)]), zones[rng.nextInt(zones.size)])
                2 -> Action.Shuffle(by, zones[rng.nextInt(zones.size)])
                3 -> Action.Flip(by, listOf(all[rng.nextInt(all.size)]))
                4 -> Action.Sort(by, zones[rng.nextInt(zones.size)], SortMode.entries[rng.nextInt(2)])
                else -> Action.Gather(by)
            }
            s = (Engine.apply(s, action) as? Outcome.Applied)?.state ?: s
            val now = s.zones.flatMap { z -> z.cards.map { it.id } }
            assertEquals((0 until 54).toList(), now.sorted())
        }
    }
}

class PositionTest {
    @Test
    fun faceDownTableCardsCanBeNamedByPosition() {
        val hand = GameState.handId("a")
        var s = fresh().ok(Action.Draw("a", GameState.DECK, hand, 3))
        val ids = s.ids(hand)
        s = s.ok(Action.Move("a", ids, GameState.TABLE, up = false))
        s = s.ok(Action.Flip("b", from = GameState.TABLE, at = listOf(1)))
        assertTrue(s.zone(GameState.TABLE)!!.cards[1].up)
        s = s.ok(Action.Move("b", to = GameState.handId("b"), from = GameState.TABLE, at = listOf(0, 2)))
        assertEquals(listOf(ids[0], ids[2]), s.ids(GameState.handId("b")))
        assertEquals("card_missing", s.no(Action.Move("b", to = GameState.DISCARD, from = GameState.TABLE, at = listOf(5))).code)
        // Positions in someone else's hand are still their hand.
        assertEquals("not_your_hand", s.no(Action.Move("a", to = GameState.TABLE, from = GameState.handId("b"), at = listOf(0))).code)
    }
}

class RenameTest {
    @Test
    fun renameChangesOnlyNameAndEmoji() {
        val s = fresh().ok(Action.Rename("a", "b", "Robert", "🎩"))
        assertEquals(Player("b", "Robert", "🎩"), s.players.first { it.id == "b" })
        assertEquals("no_player", s.no(Action.Rename("a", "zz", "X", "🙂")).code)
    }

    @Test
    fun renameCanChangeTheColourAndZeroKeepsIt() {
        val s = fresh().ok(Action.Rename("a", "b", "Robert", "🎩", color = 4))
        assertEquals(4, s.players.first { it.id == "b" }.color)
        assertEquals(4, s.ok(Action.Rename("a", "b", "Bob", "🎩")).players.first { it.id == "b" }.color)
        // The colour is left out of the JSON when unchanged, so older hosts and the pinned protocol shape are unaffected.
        assertTrue("color" !in Wire.json.encodeToString(Action.serializer(), Action.Rename("a", "b", "Bob", "🎩")))
    }
}
