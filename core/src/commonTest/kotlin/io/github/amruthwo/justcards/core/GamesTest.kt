// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GamesTest {
    private val ann = Player("a", "Ann")
    private val ben = Player("b", "Ben")
    private val cat = Player("c", "Cat")

    private fun GameState.ok(a: Action): GameState = when (val o = Engine.apply(this, a)) {
        is Outcome.Applied -> o.state
        is Outcome.Rejected -> error("rejected ${o.reason.code}: ${o.reason.message} for $a")
    }

    private fun GameState.rejected(a: Action): Reason = assertIs<Outcome.Rejected>(Engine.apply(this, a)).reason

    private fun GameState.allCards() = zones.flatMap { z -> z.cards.map { it.id } }

    /**
     * Plays [game] to the end with every seat choosing at random among its enabled options (for Klondike, also the
     * tap-to-move targets). Checks every step: no card lost or doubled, options always accepted, views leak nothing.
     */
    private fun playOut(game: Game, players: List<Player>, seed: Long, maxSteps: Int = 3000): Pair<GameState, List<Action>> {
        val start = game.setup(seed, players)
        var s = start
        val actions = mutableListOf<Action>()
        val rng = SeededRandom(seed * 31 + 7)
        repeat(maxSteps) {
            if (s.over) return s to actions
            assertEquals(52, s.allCards().size, "${game.id}: card count")
            assertEquals(52, s.allCards().toSet().size, "${game.id}: duplicate card")
            val choices = players.flatMap { p -> game.options(s, p.id).filter { it.enabled }.map { it.action } }.toMutableList()
            if (game === Klondike) {
                val ids = s.zones.filter { it.id != GameState.DECK }.flatMap { z -> z.cards.filter { it.up }.map { it.id } }
                choices += ids.mapNotNull { Klondike.autoTarget(s, it) }
                // Prefer real moves to turning cards, or a random bot cycles through the stock forever.
                val moves = choices.filterIsInstance<Action.Move>()
                if (moves.isNotEmpty() && rng.nextInt(4) != 0) { choices.clear(); choices += moves }
            }
            assertTrue(choices.isNotEmpty(), "${game.id}: stuck at seq ${s.seq} with ${s.vars}")
            val a = choices[rng.nextInt(choices.size)]
            s = s.ok(a)
            actions += a
            for (p in players) noLeak(s, p.id)
        }
        return s to actions
    }

    private fun noLeak(s: GameState, viewer: String) {
        val v = Views.of(s, viewer)
        for (zv in v.zones) {
            val z = s.zone(zv.id)!!
            zv.cards.forEachIndexed { i, c ->
                if (c.id != null) assertTrue(Views.canSee(z, z.cards[i], viewer), "${s.game}: $viewer sees a hidden card in ${z.id}")
            }
        }
        // Options name only cards the viewer may see.
        val seen = v.zones.flatMap { it.cards.mapNotNull { c -> c.id } }.toSet()
        v.game?.options?.forEach { o -> assertTrue(o.cards.all { it in seen }, "${s.game}: option names a hidden card") }
    }

    @Test
    fun crazyEightsPlaysToAWinner() {
        repeat(20) { seed ->
            val (end, actions) = playOut(CrazyEights, listOf(ann, ben, cat), seed.toLong())
            assertTrue(end.over, "seed $seed did not finish")
            assertEquals(1, end.winners.size)
            assertTrue(end.handOf(end.winners.single())!!.cards.isEmpty())
            assertEquals(end, Engine.replay(CrazyEights.setup(seed.toLong(), listOf(ann, ben, cat)), actions))
        }
    }

    @Test
    fun crazyEightsRules() {
        val s = CrazyEights.setup(3, listOf(ann, ben))
        assertEquals(7, s.handOf("a")!!.cards.size)
        assertEquals("a", s.turn)
        val top = s.top(GameState.DISCARD)!!
        val hand = s.handOf("a")!!.cards.map { s.card(it.id) }
        hand.firstOrNull { !CrazyEights.canPlay(s, it) }?.let { bad ->
            assertEquals("no_match", s.rejected(Action.Move("a", listOf(bad.id), GameState.DISCARD)).code)
        }
        assertEquals("not_your_turn", s.rejected(Action.Draw("b", GameState.DECK, GameState.handId("b"))).code)
        assertEquals("draw_first", s.rejected(Action.Choose("a", "pass")).code)
        val drawn = s.ok(Action.Draw("a", GameState.DECK, GameState.handId("a")))
        assertEquals("drew", drawn.rejected(Action.Draw("a", GameState.DECK, GameState.handId("a"))).code)
        val passed = drawn.ok(Action.Choose("a", "pass"))
        assertEquals("b", passed.turn)
        assertTrue(top.rank != Rank.EIGHT)
    }

    @Test
    fun anEightCallsASuit() {
        // Find a seed where Ann holds an eight.
        val (seed, s) = (1L..200L).asSequence().map { it to CrazyEights.setup(it, listOf(ann, ben)) }
            .first { (_, s) -> s.handOf("a")!!.cards.any { s.card(it.id).rank == Rank.EIGHT } }
        val eight = s.handOf("a")!!.cards.first { s.card(it.id).rank == Rank.EIGHT }.id
        val after = s.ok(Action.Move("a", listOf(eight), GameState.DISCARD))
        assertEquals("a", after.turn, "seed $seed")
        assertEquals("suit", after.vars["phase"])
        assertEquals("choose_suit", after.rejected(Action.Draw("a", GameState.DECK, GameState.handId("a"))).code)
        val called = after.ok(Action.Choose("a", "suit", "H"))
        assertEquals("b", called.turn)
        assertEquals("H", called.vars["suit"])
        assertTrue(CrazyEights.options(called, "b").any { it.label == "Draw" })
    }

    @Test
    fun goFishPlaysToTheEnd() {
        repeat(20) { seed ->
            val players = listOf(ann, ben, cat).take(2 + seed % 2)
            val (end, actions) = playOut(GoFish, players, seed.toLong())
            assertTrue(end.over, "seed $seed did not finish")
            assertEquals(13, end.scores.values.sum())
            assertEquals(52, end.zone(GameState.TABLE)!!.cards.size)
            assertEquals(end, Engine.replay(GoFish.setup(seed.toLong(), players), actions))
        }
    }

    @Test
    fun goFishAsking() {
        val s = GoFish.setup(9, listOf(ann, ben))
        val mine = s.handOf("a")!!.cards.map { s.card(it.id).rank }.toSet()
        val notMine = Rank.entries.first { it != Rank.JOKER && it !in mine }
        assertEquals("not_held", s.rejected(Action.Choose("a", "ask", notMine.label, "b")).code)
        assertEquals("bad_target", s.rejected(Action.Choose("a", "ask", mine.first().label, "a")).code)
        assertEquals("ask_instead", s.rejected(Action.Draw("a", GameState.DECK, GameState.handId("a"))).code)
        val theirs = s.handOf("b")!!.cards.map { s.card(it.id).rank }
        val rank = mine.first()
        val after = s.ok(Action.Choose("a", "ask", rank.label, "b"))
        if (rank in theirs) {
            assertEquals("a", after.turn)
            assertTrue(after.handOf("b")!!.cards.none { after.card(it.id).rank == rank })
        }
        assertNotNull(GoFish.status(after, "b"))
    }

    @Test
    fun blackjackRoundsSettleChips() {
        repeat(10) { seed ->
            val players = listOf(ann, ben)
            var s = Blackjack.setup(seed.toLong(), players)
            val rng = SeededRandom(seed.toLong())
            var rounds = 0
            var steps = 0
            while (rounds < 8 && steps < 400) {
                steps++
                if (s.vars["phase"] == "done") rounds++
                val choices = players.flatMap { p -> Blackjack.options(s, p.id).filter { it.enabled }.map { it.action } }
                assertTrue(choices.isNotEmpty(), "stuck: ${s.vars}")
                s = s.ok(choices[rng.nextInt(choices.size)])
                assertEquals(52, s.allCards().toSet().size)
                // The dealer's hole card stays hidden from everyone while players act.
                if (s.vars["phase"] == "play") {
                    val dealer = Views.of(s, "a").zones.first { it.id == GameState.TABLE }
                    assertEquals(1, dealer.cards.count { it.id == null })
                }
            }
            assertEquals(8, rounds, "seed $seed")
            assertTrue(s.scores.values.all { it > 0 })
        }
    }

    /** Every settled round pays exactly what the cards say, for every player, worked out independently here. */
    @Test
    fun blackjackSettlesEveryHandCorrectly() {
        fun best(cards: List<Card>): Int {
            var t = cards.sumOf { if (it.rank.value >= 10) 10 else it.rank.value }
            if (cards.any { it.rank == Rank.ACE } && t + 10 <= 21) t += 10
            return t
        }
        val players = listOf(ann, ben, cat)
        var checked = 0
        repeat(40) { seed ->
            var s = Blackjack.setup(seed.toLong(), players)
            val rng = SeededRandom(seed.toLong() + 99)
            var before = s.scores
            repeat(300) {
                if (s.vars["phase"] == "bet") before = s.scores
                val choices = players.flatMap { p -> Blackjack.options(s, p.id).filter { it.enabled }.map { it.action } }
                val prev = s
                s = s.ok(choices[rng.nextInt(choices.size)])
                if (prev.vars["phase"] != "done" && s.vars["phase"] == "done") {
                    val dealer = s.zone(GameState.TABLE)!!.cards.map { s.card(it.id) }
                    val d = best(dealer)
                    assertEquals(d.toString(), s.vars["dealer"])
                    assertTrue(s.zone(GameState.TABLE)!!.cards.all { it.up }, "dealer cards shown at the end")
                    val dealerBj = dealer.size == 2 && d == 21
                    // The dealer stops at 17 or more, and never draws past it (unless everyone was already out).
                    if (!dealerBj && dealer.size > 2) assertTrue(best(dealer.dropLast(1)) < 17, "dealer drew on 17+")
                    for (p in players) {
                        val bet = s.vars["bet:${p.id}"]?.toInt() ?: continue
                        val hand = s.handOf(p.id)!!.cards.map { s.card(it.id) }
                        val t = best(hand)
                        val bj = hand.size == 2 && t == 21
                        val expected = when {
                            t > 21 -> -bet
                            bj && !dealerBj -> bet * 3 / 2
                            dealerBj && !bj -> -bet
                            d > 21 -> bet
                            t > d -> bet
                            t == d -> 0
                            else -> -bet
                        }
                        val got = s.scores.getValue(p.id) - before.getValue(p.id)
                        assertEquals(expected, got, "seed $seed: ${p.name} had $t, dealer $d, bet $bet: ${s.vars["res:${p.id}"]}")
                        checked++
                    }
                }
            }
        }
        println("blackjack hands checked: $checked")
        assertTrue(checked > 500)
    }

    @Test
    fun blackjackTotals() {
        fun c(vararg r: Rank) = r.mapIndexed { i, x -> Card(i, x, Suit.SPADES) }
        assertEquals(21 to true, Blackjack.total(c(Rank.ACE, Rank.KING)))
        assertEquals(12 to false, Blackjack.total(c(Rank.ACE, Rank.ACE, Rank.KING)))
        assertEquals(13 to true, Blackjack.total(c(Rank.ACE, Rank.TWO)))
        assertEquals(22 to false, Blackjack.total(c(Rank.KING, Rank.QUEEN, Rank.TWO)))
    }

    @Test
    fun klondikeDealsAndJudges() {
        val s = Klondike.setup(4, listOf(ann))
        Klondike.columns.forEachIndexed { i, c ->
            val z = s.zone(c)!!
            assertEquals(i + 1, z.cards.size)
            assertTrue(z.cards.last().up && z.cards.dropLast(1).none { it.up })
        }
        assertEquals(24, s.zone(GameState.DECK)!!.cards.size)
        val turned = s.ok(Action.Choose("a", "turn"))
        assertEquals(1, turned.zone(GameState.DISCARD)!!.cards.size)
        // A face-down card can't move.
        val hidden = s.zone("t6")!!.cards.first().id
        assertEquals("face_down", s.rejected(Action.Move("a", listOf(hidden), "t0")).code)
        // Cycling the whole stock brings it back.
        var t = s
        repeat(25) { t = t.ok(Action.Choose("a", "turn")) }
        assertEquals(24, t.zone(GameState.DECK)!!.cards.size)
        assertEquals(0, t.zone(GameState.DISCARD)!!.cards.size)
    }

    @Test
    fun klondikeRandomPlayKeepsEveryCard() {
        var solved = 0
        repeat(30) { seed ->
            val (end, actions) = playOut(Klondike, listOf(ann), seed.toLong(), maxSteps = 600)
            assertEquals(end, Engine.replay(Klondike.setup(seed.toLong(), listOf(ann)), actions))
            if (end.over && end.winners.isNotEmpty()) solved++
            if (end.over && end.winners.isEmpty()) assertTrue(Klondike.stuck(end), "lost only when stuck")
        }
        println("klondike random bot solved $solved of 30")
    }

    /** A bot that follows the game's own hints solves some deals: the rules and hints don't block winning. */
    @Test
    fun klondikeHintsCanWin() {
        var solved = 0
        var lost = 0
        repeat(40) { seed ->
            var s = Klondike.setup(seed.toLong(), listOf(ann))
            var turnsSinceMove = 0
            for (step in 0 until 1500) {
                if (s.over) break
                if (Klondike.options(s, "a").any { it.label == "Finish" }) { s = s.ok(Action.Choose("a", "finish")); break }
                val hint = Klondike.hint(s, "a")!!
                val move = hint.cards.firstOrNull()?.let { Klondike.autoTarget(s, it) }
                if (move != null) { s = s.ok(move); turnsSinceMove = 0 }
                else {
                    if (++turnsSinceMove > 60 || Klondike.options(s, "a").none { it.enabled }) break
                    s = s.ok(Action.Choose("a", "turn"))
                }
            }
            if (s.over && s.winners.isNotEmpty()) solved++
            if (s.over && s.winners.isEmpty()) lost++
        }
        println("klondike hint bot solved $solved of 40, stuck in $lost")
        assertTrue(solved > 0)
        assertTrue(lost > 0, "some deals end stuck, and are called lost")
    }

    /** A deal is never called lost while a useful move exists: a card that can go home or uncover one. */
    @Test
    fun klondikeNeverLosesWithAUsefulMove() {
        repeat(60) { seed ->
            val (end, _) = playOut(Klondike, listOf(ann), seed.toLong(), maxSteps = 800)
            if (!(end.over && end.winners.isEmpty())) return@repeat
            val open = end.copy(over = false)
            for (z in Klondike.columns.map { open.zone(it)!! }) z.cards.forEachIndexed { i, c ->
                if (!c.up) return@forEachIndexed
                val run = z.cards.drop(i).map { open.card(it.id) }
                if (run.size == 1) assertTrue(Klondike.foundations.none { Klondike.fits(open, run, it) }, "seed $seed: a card could go home")
                if (i > 0 && !z.cards[i - 1].up) assertTrue(Klondike.columns.none { it != z.id && Klondike.fits(open, run, it) }, "seed $seed: a move uncovers a card")
            }
        }
    }

    @Test
    fun klondikeFinishPlaysEverythingHome() {
        // Build a nearly-won position: all cards face up in columns, in descending runs by suit-alternation is
        // hard to set up by hand, so put each suit's cards on its foundation except the kings, one per column.
        val s0 = Klondike.setup(1, listOf(ann))
        val bySuit = s0.cards.values.groupBy { it.suit!! }
        var s = s0.copy(zones = s0.zones.map { z ->
            when (z.id) {
                in Klondike.foundations -> {
                    val suit = Suit.entries[Klondike.foundations.indexOf(z.id)]
                    z.copy(cards = bySuit.getValue(suit).filter { it.rank != Rank.KING }.sortedBy { it.rank.value }.map { Placed(it.id, true) })
                }
                in Klondike.columns -> {
                    val i = Klondike.columns.indexOf(z.id)
                    z.copy(cards = if (i < 4) listOf(Placed(bySuit.getValue(Suit.entries[i]).first { it.rank == Rank.KING }.id, true)) else emptyList())
                }
                else -> z.copy(cards = emptyList())
            }
        })
        assertTrue(Klondike.options(s, "a").any { it.label == "Finish" })
        s = s.ok(Action.Choose("a", "finish"))
        assertTrue(s.over)
        assertEquals(listOf("a"), s.winners)
        assertEquals(52, s.scores["a"])
    }

    @Test
    fun gameViewsAreSentButFreestyleHasNone() {
        assertNull(Views.of(GameState.freestyle(1, listOf(ann)), "a").game)
        val v = Views.of(CrazyEights.setup(1, listOf(ann, ben)), "a").game!!
        assertEquals("crazy-eights", v.id)
        assertTrue(v.options.isNotEmpty())
        assertTrue(Views.of(CrazyEights.setup(1, listOf(ann, ben)), "b").game!!.options.isEmpty())
        // The view round-trips through the wire format.
        val msg = ServerMessage.View(Views.of(GoFish.setup(2, listOf(ann, ben)), "a"))
        assertEquals(msg, Wire.decodeServer(Wire.encode(msg)))
    }

    @Test
    fun savesOfGamesReplay() {
        val (end, actions) = playOut(GoFish, listOf(ann, ben), 5)
        val save = SaveFile(savedAt = 0, rules = GoFish.id, start = GoFish.setup(5, listOf(ann, ben)), actions = actions, snapshot = end)
        assertEquals(save, Saves.decode(Saves.encode(save)))
    }
}
