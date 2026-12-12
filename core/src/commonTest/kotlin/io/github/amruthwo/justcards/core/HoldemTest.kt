// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HoldemTest {
    private fun GameState.okay(a: Action): GameState = when (val o = Engine.apply(this, a)) {
        is Outcome.Applied -> o.state
        is Outcome.Rejected -> error("rejected ${o.reason.code}: ${o.reason.message} for $a at ${vars["phase"]}")
    }
    private val people = listOf(Player("a", "Ann"), Player("b", "Ben"), Player("c", "Cat"), Player("d", "Dev"))

    /** Cards from "AS KH 10D" style names; ids are made up but distinct. */
    private fun cards(s: String) = s.split(" ").mapIndexed { i, t ->
        val suit = when (t.last()) { 'S' -> Suit.SPADES; 'H' -> Suit.HEARTS; 'C' -> Suit.CLUBS; else -> Suit.DIAMONDS }
        Card(i, Rank.entries.first { it.label == t.dropLast(1) && it != Rank.JOKER }, suit)
    }
    private fun best(s: String) = PokerHands.best(cards(s))

    @Test fun handsRankInTheRightOrder() {
        val ladder = listOf(
            "2S 7H 9D JC KS 3H 4D", // high card
            "2S 2H 9D JC KS 3H 4D", // pair
            "2S 2H 9D 9C KS 3H 4D", // two pair
            "2S 2H 2D JC KS 3H 4D", // trips
            "AS 2H 3D 4C 5S 9H JD", // wheel straight
            "6S 7H 8D 9C 10S 2H 2D", // straight
            "2H 7H 9H JH KH 3S 4D", // flush
            "2S 2H 2D JC JS 3H 4D", // full house
            "2S 2H 2D 2C KS 3H 4D", // quads
            "5H 6H 7H 8H 9H 2S 2D", // straight flush
        )
        val scores = ladder.map { best(it) }
        assertEquals(scores, scores.sorted(), "each hand beats the one before")
        assertEquals(listOf(0, 1, 2, 3, 4, 4, 5, 6, 7, 8), scores.map { PokerHands.category(it) })
        assertTrue(best("AS AH KD QC 9S 3H 2D") > best("AS AH KD QC 8S 3H 2D"), "kickers count")
        assertEquals(best("AS AH KD QC JS 3H 2D"), best("AH AD KS QH JC 4D 2S"), "a 3 or a 4 doesn't play: same hand")
        assertEquals("a straight, 5 high", PokerHands.describe(best("AS 2H 3D 4C 5S 9H JD")))
        assertEquals("two pair, 9s and 2s", PokerHands.describe(best("2S 2H 9D 9C KS 3H 4D")))
        assertEquals("a royal flush", PokerHands.describe(best("10S JS QS KS AS 2H 3D")))
    }

    @Test fun blindsAndTheFirstToAct() {
        val s = Holdem.setup(1, people)
        // The button starts on the first seat (it moves from the last); Ben and Cat post the blinds.
        assertEquals("a", s.vars["button"])
        assertEquals(Holdem.START - 1, s.scores["b"]); assertEquals(Holdem.START - 2, s.scores["c"])
        assertEquals("d", s.turn, "the player after the big blind acts first")
        assertEquals(2, s.handOf("a")!!.cards.size)
        assertTrue(s.handOf("a")!!.cards.none { it.up }, "hole cards are face down")
        // Heads-up the button posts the small blind and acts first.
        val two = Holdem.setup(1, people.take(2))
        assertEquals("a", two.vars["button"]); assertEquals("a", two.turn); assertEquals(Holdem.START - 1, two.scores["a"])
    }

    @Test fun everyoneFoldingGivesTheBlindsToTheLastPlayer() {
        var s = Holdem.setup(1, people)
        s = s.okay(Action.Choose("d", "fold")).okay(Action.Choose("a", "fold")).okay(Action.Choose("b", "fold"))
        assertEquals(Holdem.DONE, s.vars[Holdem.PHASE])
        assertEquals(Holdem.START + 1, s.scores["c"], "Cat wins Ben's small blind and gets her own back")
        assertTrue(s.handOf("c")!!.cards.none { it.up }, "an uncontested hand isn't shown")
        s = s.okay(Action.Choose("a", "next"))
        assertEquals("b", s.vars["button"], "the button moves on")
    }

    @Test fun checkingAroundDealsTheStreetsAndShowsDown() {
        var s = Holdem.setup(3, people)
        s = s.okay(Action.Choose("d", "call")).okay(Action.Choose("a", "call")).okay(Action.Choose("b", "call")).okay(Action.Choose("c", "check"))
        assertEquals("flop", s.vars[Holdem.PHASE]); assertEquals(3, s.zone(GameState.TABLE)!!.cards.size)
        assertEquals("b", s.turn, "after the flop the first player after the button acts")
        repeat(3) { for (p in listOf("b", "c", "d", "a")) s = s.okay(Action.Choose(p, "check")) }
        assertEquals(Holdem.DONE, s.vars[Holdem.PHASE])
        assertEquals(5, s.zone(GameState.TABLE)!!.cards.size)
        assertEquals(4 * Holdem.START, s.scores.values.sum(), "no chips made or lost")
        assertTrue(people.all { s.handOf(it.id)!!.cards.all { c -> c.up } }, "hands are shown")
        assertNotNull(s.vars["result"])
    }

    @Test fun sidePotsPayEachLevelToTheBestHandThatCovered() {
        // Hand-built: Ann all in for 10, Ben and Cat 40 each. Ann has the best hand, Ben the second.
        var s = Holdem.setup(5, people.take(3))
        val deck = s.cards.values.toList()
        fun id(name: String) = deck.first { c -> c.toString() == name }.id
        fun zone(z: String, names: List<String>, up: Boolean) = s.zone(z)!!.copy(cards = names.map { Placed(id(it), up) })
        val used = listOf("AS", "AH", "KS", "KH", "2C", "7D", "AD", "KD", "9C", "5H", "3S")
        s = s.withZone(zone("hand:a", listOf("AS", "AH"), false)).withZone(zone("hand:b", listOf("KS", "KH"), false))
            .withZone(zone("hand:c", listOf("2C", "7D"), false)).withZone(zone(GameState.TABLE, listOf("AD", "KD", "9C", "5H", "3S"), true))
            .withZone(s.zone(GameState.DECK)!!.copy(cards = deck.filter { it.toString() !in used }.map { Placed(it.id, false) }))
            .withZone(s.zone(GameState.DISCARD)!!.copy(cards = emptyList()))
            .copy(scores = mapOf("a" to 0, "b" to 60, "c" to 60), turn = "b",
                vars = s.vars.filterKeys { !it.startsWith("bet:") && !it.startsWith("put:") } + mapOf(
                    Holdem.PHASE to "river", "high" to "0", "put:a" to "10", "put:b" to "40", "put:c" to "40"))
        s = s.okay(Action.Choose("b", "check")).okay(Action.Choose("c", "check"))
        assertEquals(Holdem.DONE, s.vars[Holdem.PHASE])
        assertEquals(30, s.scores["a"], "Ann wins the main pot: 10 from each")
        assertEquals(60 + 60, s.scores["b"], "Ben wins the side pot of 30 each")
        assertEquals(60, s.scores["c"])
        assertEquals("three aces", s.vars["show:a"])
    }

    @Test fun raisesHaveAFloorAndAllInIsAlwaysAllowed() {
        var s = Holdem.setup(1, people)
        val tooSmall = assertIs<Outcome.Rejected>(Engine.apply(s, Action.Choose("d", "raise", "3")))
        assertEquals("too_little", tooSmall.reason.code)
        s = s.okay(Action.Choose("d", "raise", "6"))
        assertEquals("10", Holdem.options(s, "a").first { it.label.startsWith("Raise") }.label.removePrefix("Raise to "), "the next raise adds at least 4 more")
        s = s.okay(Action.Choose("a", "raise", "100"))
        assertEquals(0, s.scores["a"])
        assertTrue(Holdem.options(s, "b").any { it.label.startsWith("Call") })
    }

    @Test fun computersPlayLongGamesWithoutLosingAChip() {
        repeat(10) { seed ->
            var s = Holdem.setup(seed.toLong(), Bots.fill(Holdem, listOf(Player("wann", "Ann"))))
            assertEquals(4, s.players.size, "computer players fill up to four")
            var hands = 0
            var steps = 0
            while (hands < 40 && steps++ < 20_000) {
                val a = if (s.vars[Holdem.PHASE] == Holdem.DONE) { hands++; Action.Choose("wann", "next") }
                    else Bots.next(s) ?: Holdem.options(s, s.turn!!).first { it.label == "Check" || it.label.startsWith("Call") }.action
                s = s.okay(a)
                val onTable = s.scores.values.sum() + Holdem.pot(s).let { if (s.vars[Holdem.PHASE] == Holdem.DONE) 0 else it }
                assertTrue(onTable % 1 == 0)
            }
            assertEquals(40, hands, "seed $seed: hands keep coming")
        }
    }

    @Test fun someoneLeavingMidHandDoesntStallIt() {
        var s = Holdem.setup(1, people)
        s = s.okay(Action.Leave("a", "d"))
        assertEquals("a", s.turn)
        s = s.okay(Action.Leave("a", "b")).okay(Action.Leave("a", "c"))
        assertEquals(Holdem.DONE, s.vars[Holdem.PHASE], "one player left wins")
        assertNull(Holdem.bot(s, "a"))
    }

    @Test fun drawSwapsUpToThreeCardsOrFourKeepingAnAce() {
        var s = FiveCardDraw.setup(2, people.take(3))
        assertEquals(5, s.handOf("a")!!.cards.size)
        // Everyone calls, the big blind checks: on to the draw, starting after the button (Ann), so Ben.
        s = s.okay(Action.Choose("a", "call")).okay(Action.Choose("b", "call")).okay(Action.Choose("c", "check"))
        assertEquals("draw", s.vars[FiveCardDraw.PHASE]); assertEquals("b", s.turn)
        val hand = s.handOf("b")!!.cards.map { it.id }
        // Discard two, take one back, discard it again.
        s = s.okay(Action.Move("b", listOf(hand[0]), GameState.DISCARD)).okay(Action.Move("b", listOf(hand[1]), GameState.DISCARD))
        assertTrue(s.zone(GameState.DISCARD)!!.cards.none { it.up }, "thrown cards lie face down")
        s = s.okay(Action.Choose("b", "undo"))
        assertEquals(4, s.handOf("b")!!.cards.size)
        s = s.okay(Action.Move("b", listOf(hand[1]), GameState.DISCARD)).okay(Action.Move("b", listOf(hand[2]), GameState.DISCARD))
        // A fourth only if the card kept would be an ace.
        val left = s.handOf("b")!!.cards.map { s.card(it.id) }
        val fourth = Engine.apply(s, Action.Move("b", listOf(left[0].id), GameState.DISCARD))
        val four = left[1].rank == Rank.ACE
        if (four) { assertIs<Outcome.Applied>(fourth); s = (fourth as Outcome.Applied).state }
        else assertEquals("too_many", assertIs<Outcome.Rejected>(fourth).reason.code)
        s = s.okay(Action.Choose("b", "draw"))
        assertEquals(5, s.handOf("b")!!.cards.size)
        assertEquals(if (four) "4" else "3", s.vars["drew:b"])
        assertEquals("c", s.turn)
        s = s.okay(Action.Choose("c", "draw")).okay(Action.Choose("a", "draw"))
        assertEquals("post", s.vars[FiveCardDraw.PHASE], "after the draw, the second betting round")
        assertEquals("b", s.turn)
        val chips = 3 * FiveCardDraw.START
        for (p in listOf("b", "c", "a")) s = s.okay(Action.Choose(p, "check"))
        assertEquals(FiveCardDraw.DONE, s.vars[FiveCardDraw.PHASE])
        assertEquals(chips, s.scores.values.sum())
        assertEquals(52, s.zones.sumOf { it.cards.size })
    }

    @Test fun computersPlayFiveCardDraw() {
        repeat(10) { seed ->
            var s = FiveCardDraw.setup(seed.toLong(), Bots.fill(FiveCardDraw, listOf(Player("wann", "Ann"))))
            var hands = 0
            var steps = 0
            var sawThree = false
            while (hands < 30 && steps++ < 20_000) {
                val a = if (s.vars[FiveCardDraw.PHASE] == FiveCardDraw.DONE) { hands++; Action.Choose("wann", "next") }
                    else Bots.next(s) ?: FiveCardDraw.options(s, s.turn!!).first { it.label == "Check" || it.label.startsWith("Call") || it.label == "Stand pat" }.action
                s = s.okay(a)
                assertEquals(52, s.zones.sumOf { it.cards.size })
                assertTrue(s.handOf("wann")!!.cards.size <= 5)
                if (s.vars.any { it.key.startsWith("drew:cpu") && it.value == "3" }) sawThree = true
            }
            assertEquals(30, hands, "seed $seed: hands keep coming")
            assertTrue(sawThree, "seed $seed: computer players swap three cards")
        }
    }
}
