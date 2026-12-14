// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Oh Hell!, King, Cheat, President, Old Maid and Kings in the Corner: rules, and whole games played by computers. */
class NewGamesTest {
    /**
     * Plays [game] to the end with computer players in every seat, someone tapping Next whenever a hand is over, and
     * checks after every move that no card is lost or doubled and the move was one the game offered.
     */
    private fun playOut(game: Game, seats: IntRange, seeds: LongRange = 1L..12L, limit: Int = 20000): Int {
        var moves = 0
        for (n in seats) for (seed in seeds) {
            val players = (1..n).map { Player("${Bots.PREFIX}$it", "P$it") }
            var s = game.setup(seed, players)
            var guard = 0
            while (!s.over && guard++ < limit) {
                val a = Bots.next(s) ?: players.firstNotNullOfOrNull { p -> game.options(s, p.id).firstOrNull { it.enabled && it.action is Action.Choose && (it.action as Action.Choose).choice == "next" }?.action }
                assertNotNull(a, "${game.id}: stuck with $n players, seed $seed, move $guard: ${game.status(s, null)}")
                val r = Engine.apply(s, a, game)
                assertIs<Outcome.Applied>(r, "${game.id}: refused its own move $a ($r), $n players, seed $seed")
                s = r.state
                assertEquals(s.cards.size, s.zones.sumOf { it.cards.size }, "${game.id}: cards lost, seed $seed")
                moves++
            }
            assertTrue(s.over, "${game.id}: $n players, seed $seed didn't finish")
            assertTrue(s.winners.isNotEmpty() || game.id == "old-maid", "${game.id}: no winner")
        }
        return moves
    }

    @Test fun ohHellPlaysOut() { assertTrue(playOut(OhHell, 3..7, 1L..6L) > 1000) }

    @Test fun ohHellHandsShrinkAndGrowAndTheDealerIsHooked() {
        assertEquals(listOf(7, 6, 5, 4, 3, 2, 1, 2, 3, 4, 5, 6, 7), OhHell.schedule(4))
        assertEquals(7, OhHell.schedule(7).first())
        val ps = (1..4).map { Player("p$it", "P$it") }
        var s = OhHell.setup(3, ps)
        assertTrue(s.zone(GameState.DECK)!!.cards.last().up, "trump card turned up")
        assertEquals(7, s.handOf("p1")!!.cards.size)
        for (p in listOf("p1", "p2", "p3")) s = (Engine.apply(s, Action.Choose(p, "bid", "2"), OhHell) as Outcome.Applied).state
        assertEquals("p4", s.turn)
        val r = Engine.apply(s, Action.Choose("p4", "bid", "1"), OhHell)
        assertIs<Outcome.Rejected>(r, "the dealer can't make the bids add up to 7")
    }

    @Test fun kingPlaysOutAndAddsUpToZero() {
        assertTrue(playOut(King, 4..4, 1L..10L) > 1000)
        for (seed in 1L..10L) {
            val players = (1..4).map { Player("${Bots.PREFIX}$it", "P$it") }
            var s = King.setup(seed, players)
            while (!s.over) s = (Engine.apply(s, Bots.next(s) ?: Action.Choose(players[0].id, "next"), King) as Outcome.Applied).state
            assertEquals(0, s.scores.values.sum(), "King's points add up to zero over a whole game, seed $seed")
            for (p in players) {
                assertEquals("3", s.vars["pen:${p.id}"]); assertEquals("2", s.vars["koz:${p.id}"])
            }
            for (c in King.penalties) assertEquals("2", s.vars["used:$c"], c)
        }
    }

    @Test fun kingMakesYouThrowAQueenAndHeadTheTrick() {
        val ps = (1..4).map { Player("p$it", "P$it") }
        val s0 = King.setup(5, ps)
        fun card(r: Rank, su: Suit) = s0.cards.values.first { it.rank == r && it.suit == su }
        // p2 leads the K♠; p3 holds Q♠ and 4♠ and must play the queen, which loses to the king.
        fun hands(vararg h: List<Card>): GameState {
            var s = s0
            ps.forEachIndexed { i, p -> s = s.withZone(s.handOf(p.id)!!.copy(cards = h[i].map { Placed(it.id, false) })) }
            return s
        }
        val rest = s0.cards.values.filter { it.suit == Suit.CLUBS }
        var s = hands(rest.take(3), listOf(card(Rank.KING, Suit.SPADES), rest[3]), listOf(card(Rank.QUEEN, Suit.SPADES), card(Rank.FOUR, Suit.SPADES)), rest.drop(4).take(2))
        s = s.withVar("phase", "play").withVar("contract", "queens").copy(turn = "p2")
        s = (Engine.apply(s, Action.Move("p2", listOf(card(Rank.KING, Suit.SPADES).id), GameState.TABLE), King) as Outcome.Applied).state
        assertEquals(listOf(card(Rank.QUEEN, Suit.SPADES)), King.legal(s, "p3"))
        s = s.withVar("contract", King.TRUMPS).withVar("trump", "H")
        assertEquals(listOf(card(Rank.QUEEN, Suit.SPADES), card(Rank.FOUR, Suit.SPADES)), King.legal(s, "p3"), "can't beat the king, so either spade")
    }

    @Test fun cheatPlaysOut() { assertTrue(playOut(Cheat, 3..8, 1L..8L) > 500) }
    @Test fun presidentPlaysOut() { assertTrue(playOut(President, 3..7, 1L..8L) > 500) }
    @Test fun oldMaidPlaysOut() {
        playOut(OldMaid, 2..8, 1L..10L)
        for (seed in 1L..10L) {
            val players = (1..4).map { Player("${Bots.PREFIX}$it", "P$it") }
            var s = OldMaid.setup(seed, players)
            while (!s.over) s = (Engine.apply(s, Bots.next(s)!!, OldMaid) as Outcome.Applied).state
            val loser = players.single { it.id !in s.winners }
            val left = s.handOf(loser.id)!!.cards.map { s.card(it.id) }
            assertEquals(1, left.size); assertEquals(Rank.QUEEN, left[0].rank)
        }
    }
    @Test fun kingsCornerPlaysOut() { assertTrue(playOut(KingsCorner, 2..4, 1L..15L) > 300) }

    @Test fun cheatCatchesALiar() {
        val ps = (1..3).map { Player("p$it", "P$it") }
        var s = Cheat.setup(4, ps)
        val lie = s.handOf("p1")!!.cards.map { s.card(it.id) }.first { it.rank != Rank.ACE }
        s = (Engine.apply(s, Action.Move("p1", listOf(lie.id), GameState.DISCARD, up = false), Cheat) as Outcome.Applied).state
        val before = s.handOf("p1")!!.cards.size
        s = (Engine.apply(s, Action.Choose("p3", "cheat"), Cheat) as Outcome.Applied).state
        assertEquals(before + 1, s.handOf("p1")!!.cards.size, "the liar takes the pile")
        assertTrue(s.zone(GameState.DISCARD)!!.cards.isEmpty())
        assertIs<Outcome.Rejected>(Engine.apply(s, Action.Choose("p3", "cheat"), Cheat), "nothing left to doubt")
    }

    @Test fun presidentNeedsHigherSets() {
        val ps = (1..4).map { Player("p$it", "P$it") }
        var s = President.setup(2, ps)
        val p = s.turn!!
        val low = s.handOf(p)!!.cards.map { s.card(it.id) }.minBy { President.power(it.rank) }
        s = (Engine.apply(s, Action.Move(p, listOf(low.id), GameState.TABLE), President) as Outcome.Applied).state
        val q = s.turn!!
        val same = s.handOf(q)!!.cards.map { s.card(it.id) }.filter { President.power(it.rank) <= President.power(low.rank) }
        same.firstOrNull()?.let { assertIs<Outcome.Rejected>(Engine.apply(s, Action.Move(q, listOf(it.id), GameState.TABLE), President)) }
        assertIs<Outcome.Applied>(Engine.apply(s, Action.Choose(q, "pass"), President))
    }

    @Test fun kingsCornerBuildsDownInAlternatingColors() {
        val ps = (1..2).map { Player("p$it", "P$it") }
        val s = KingsCorner.setup(9, ps)
        fun c(r: Rank, su: Suit) = s.cards.values.first { it.rank == r && it.suit == su }
        val t = s.withZone(s.zone("north")!!.copy(cards = listOf(Placed(c(Rank.SEVEN, Suit.SPADES).id, true))))
        assertTrue(KingsCorner.fits(t, c(Rank.SIX, Suit.HEARTS), "north", true))
        assertTrue(!KingsCorner.fits(t, c(Rank.SIX, Suit.CLUBS), "north", true))
        assertTrue(!KingsCorner.fits(t, c(Rank.FIVE, Suit.HEARTS), "north", true))
        assertTrue(KingsCorner.fits(t, c(Rank.KING, Suit.CLUBS), "corner-nw", true))
        assertTrue(!KingsCorner.fits(t, c(Rank.QUEEN, Suit.CLUBS), "corner-nw", true))
        assertEquals(8, s.handOf("p1")!!.cards.size, "the first player drew at the start of their turn")
    }
}
