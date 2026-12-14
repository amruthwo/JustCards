// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.pack.DealCount
import io.github.amruthwo.justcards.core.pack.Pack
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackWriter
import io.github.amruthwo.justcards.core.pack.Packs
import io.github.amruthwo.justcards.core.pack.SheddingGame
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The shedding template (`shedding@1`), and that Crazy Eights and Switcheroo written as parts match the built-ins. */
class SheddingTest {
    @AfterTest fun reset() = Packs.clear()

    @Test fun crazyEightsAsPartsPlaysLikeTheBuiltIn() = parity(CrazyEights, CRAZY_EIGHTS, 2..5)

    @Test fun switcherooAsPartsPlaysLikeTheBuiltIn() = parity(Switcheroo, SWITCHEROO, 2..6)

    /**
     * Plays many games side by side with the same seed, the built-in game's computer choosing every move (choices
     * renamed where the two differ), and checks the tables, turns, scores and allowed moves after every step.
     */
    private fun parity(builtIn: Game, gameJson: String, seats: IntRange) {
        val g = game(gameJson)
        var steps = 0
        for (n in seats) for (seed in 1L..40L) {
            val players = (1..n).map { Player("p$it", "P$it") }
            var a = builtIn.setup(seed, players)
            var b = g.setup(seed, players)
            var guard = 0
            while (true) {
                same(a, b, seed, n, guard)
                for (p in players) assertEquals(allowed(builtIn, a, p.id), allowed(g, b, p.id), "options differ: seed $seed, $n players, step $guard, ${p.id}")
                if (a.over || guard++ > 600) break
                val move = builtIn.bot(a, a.turn!!) ?: break
                a = (Engine.apply(a, move, builtIn) as Outcome.Applied).state
                val r = Engine.apply(b, rename(move), g)
                assertIs<Outcome.Applied>(r, "template refused $move $r: seed $seed, $n players, step $guard")
                b = r.state
                steps++
            }
            assertTrue(a.over, "game didn't end: seed $seed")
        }
        assertTrue(steps > 1000, "only $steps steps compared")
    }

    private fun rename(a: Action): Action = if (a is Action.Choose && a.choice == "colour") a.copy(choice = "suit") else a

    private fun same(a: GameState, b: GameState, seed: Long, n: Int, step: Int) {
        val at = "seed $seed, $n players, step $step"
        for (z in listOf(GameState.DECK, GameState.DISCARD) + a.players.map { GameState.handId(it.id) })
            assertEquals(a.zone(z)!!.cards, b.zone(z)!!.cards, "$z differs: $at")
        assertEquals(a.turn, b.turn, "turn differs: $at")
        assertEquals(a.over, b.over, "over differs: $at")
        assertEquals(a.winners, b.winners, "winners differ: $at")
        assertEquals(a.scores, b.scores, "scores differ: $at")
        assertEquals(a.rng, b.rng, "rng differs: $at")
    }

    /** The moves a player may make, as comparable text. */
    private fun allowed(g: Game, s: GameState, p: String): List<String> = g.options(s, p).filter { it.enabled }.map {
        when (val x = rename(it.action)) {
            is Action.Move -> "play ${x.cards}"
            is Action.Draw -> "draw"
            is Action.Choose -> "${x.choice} ${x.value}"
            else -> x.toString()
        }
    }.sorted()

    @Test fun effectsRunInOrderAndChoicesPause() {
        val g = game(rules("""
            "cards":[{"cards":{"rank":"8"},"wild":true,"effects":[{"effect":"choose-suit"},{"effect":"draw","count":2},{"effect":"play-again"}]}]
        """))
        val players = listOf(Player("a", "A"), Player("b", "B"), Player("c", "C"))
        var s = g.setup(5, players)
        val eight = s.cards.values.first { it.rank == Rank.EIGHT }
        s = give(s, "a", eight.id)
        s = apply(g, s, Action.Move("a", listOf(eight.id), GameState.DISCARD))
        assertEquals("suit", s.vars["phase"])
        val bBefore = s.handOf("b")!!.cards.size
        s = apply(g, s, Action.Choose("a", "suit", "H"))
        assertEquals(bBefore + 2, s.handOf("b")!!.cards.size, "b draws two")
        assertEquals("a", s.turn, "play-again keeps the turn")
        assertTrue(g.canPlay(s, s.cards.values.first { it.suit == Suit.HEARTS && it.rank != Rank.EIGHT }))
    }

    @Test fun stackedDrawsAddUpAndPassOn() {
        val g = game(rules(""""stack":{"effects":["draw"]},"cards":[{"cards":{"rank":"2"},"effects":[{"effect":"draw","count":2}]}]"""))
        val players = listOf(Player("a", "A"), Player("b", "B"), Player("c", "C"))
        var s = g.setup(9, players)
        val twos = s.cards.values.filter { it.rank == Rank.TWO }
        s = give(s, "a", twos[0].id); s = give(s, "b", twos[1].id)
        s = s.withZone(s.zone(GameState.DISCARD)!!.copy(cards = listOf(Placed(twos[2].id, true))))
        s = apply(g, s, Action.Move("a", listOf(twos[0].id), GameState.DISCARD))
        assertEquals("b", s.turn); assertEquals("2", s.vars["owe"])
        s = apply(g, s, Action.Move("b", listOf(twos[1].id), GameState.DISCARD))
        assertEquals("c", s.turn); assertEquals("4", s.vars["owe"])
        val before = s.handOf("c")!!.cards.size
        s = apply(g, s, Action.Draw("c", GameState.DECK, GameState.handId("c")))
        assertEquals(before + 4, s.handOf("c")!!.cards.size)
        assertEquals("a", s.turn, "c misses the turn after taking")
    }

    @Test fun passHandsAndDiscardMatching() {
        val g = game(rules(""""cards":[{"cards":{"rank":"K"},"effects":[{"effect":"pass-hands","direction":"left"}]},{"cards":{"rank":"Q"},"effects":[{"effect":"discard-matching"}]}]"""))
        val players = listOf(Player("a", "A"), Player("b", "B"), Player("c", "C"))
        var s = g.setup(3, players)
        val kh = s.cards.values.first { it.rank == Rank.KING && it.suit == Suit.HEARTS }
        s = give(s, "a", kh.id)
        s = s.withZone(s.zone(GameState.DISCARD)!!.copy(cards = listOf(Placed(s.cards.values.first { it.suit == Suit.HEARTS && it.rank == Rank.TWO }.id, true))))
        val aRest = s.handOf("a")!!.cards.filter { it.id != kh.id }
        val cHand = s.handOf("c")!!.cards
        s = apply(g, s, Action.Move("a", listOf(kh.id), GameState.DISCARD))
        assertEquals(aRest, s.handOf("b")!!.cards, "a's hand went left to b")
        assertEquals(cHand, s.handOf("a")!!.cards, "c's hand went to a")

        var t = g.setup(4, players)
        val qs = t.cards.values.first { it.rank == Rank.QUEEN && it.suit == Suit.SPADES }
        t = give(t, "a", qs.id)
        val spades = t.cards.values.filter { it.suit == Suit.SPADES && it.id != qs.id }.take(2)
        for (c in spades) t = give(t, "a", c.id)
        t = t.withZone(t.zone(GameState.DISCARD)!!.copy(cards = listOf(Placed(t.cards.values.first { it.suit == Suit.SPADES && it.rank == Rank.ACE }.id, true))))
        t = apply(g, t, Action.Move("a", listOf(qs.id), GameState.DISCARD))
        assertTrue(t.handOf("a")!!.cards.none { t.card(it.id).suit == Suit.SPADES }, "a's other spades went too")
        assertEquals(qs.id, t.top(GameState.DISCARD)!!.id, "the queen stays on top")
    }

    @Test fun roundsAddUpAndTheLowestTotalWins() {
        val g = game(rules(""""score":{"kind":"cards-left","rounds":2}"""))
        val players = listOf(Player("a", "A"), Player("b", "B"))
        var s = g.setup(11, players)
        s = outNow(g, s, "a")
        assertEquals("scored", s.vars["phase"])
        assertEquals(0, s.scores["a"]); assertTrue((s.scores["b"] ?: 0) > 0)
        s = apply(g, s, Action.Choose("b", "next"))
        assertEquals("2", s.vars["round"]); assertEquals("b", s.turn, "the next player starts round 2")
        assertEquals(7, s.handOf("a")!!.cards.size)
        s = outNow(g, s, "b")
        assertTrue(s.over)
    }

    @Test fun dealCountsByPlayers() {
        val c = DealCount(null, mapOf("2" to 7, "3-4" to 6, "5+" to 5))
        assertEquals(listOf(7, 6, 6, 5, 5), (2..6).map { c.forPlayers(it) })
        val g = game(rules("", deal = """{"to":"hands","count":{"2":7,"3+":5}}"""))
        assertEquals(5, g.setup(1, (1..3).map { Player("p$it", "P$it") }).handOf("p1")!!.cards.size)
    }

    @Test fun badPartsAreRefused() {
        fun refused(json: String, words: String, format: String = "1.1", requires: Boolean = true) {
            val r = PackReader.read(entries(json, format, requires))
            assertIs<PackResult.Bad>(r, "expected a refusal mentioning $words")
            assertTrue(r.reason.contains(words), "\"${r.reason}\" should mention \"$words\"")
        }
        refused(rules(""""cards":[{"cards":{"rank":"8"},"effects":[{"effect":"explode"}]}]"""), "explode")
        refused(rules(""""cards":[{"cards":{"rank":"Z"},"wild":true}]"""), "\"Z\"")
        refused(rules(""""score":{"goal":100,"rounds":3}"""), "not both")
        refused(rules(""), "1.1", format = "1.0")
        refused(rules(""), "requires", requires = false)
        refused(rules("", deal = """{"to":"hands","count":{"3+":5}}"""), "2 players")
        refused("""{"mode":"freestyle","decks":[{"deck":"builtin:standard"}],"deal":[{"to":"hands","count":{"2+":5}}]}""", "1.1", format = "1.0", requires = false)
        refused(rules("").replace("shedding@1", "shedding@9"), "newer")
    }

    @Test fun computersFinishGamesWithEveryEffect() {
        val g = game(rules("""
            "draw":{"count":"until-playable","mayDrawInstead":false},"stack":{"effects":["draw"]},
            "cards":[
              {"cards":{"rank":"8"},"wild":true,"effects":[{"effect":"choose-suit"},{"effect":"discard-matching"}]},
              {"cards":{"rank":"2"},"effects":[{"effect":"draw","count":2}]},
              {"cards":{"rank":"J"},"effects":[{"effect":"skip"}]},
              {"cards":{"rank":"Q"},"effects":[{"effect":"reverse"}]},
              {"cards":{"rank":"K"},"effects":[{"effect":"pass-hands"}]},
              {"cards":{"rank":"A"},"effects":[{"effect":"play-again"}]},
              {"cards":{"rank":"joker"},"wild":true,"effects":[{"effect":"choose-suit"},{"effect":"swap-hands"},{"effect":"everyone-draws","count":1}]}],
            "score":{"kind":"points","goal":150}
        """, deck = """{"deck":"builtin:standard","jokers":2}"""))
        for (n in 2..6) for (seed in 1L..15L) {
            val players = (1..n).map { Player("p$it", "P$it") }
            var s = g.setup(seed, players)
            var steps = 0
            while (!s.over && steps++ < 5000) {
                val a = if (s.vars["phase"] == "scored") Action.Choose("p1", "next") else g.bot(s, s.turn!!)!!
                s = apply(g, s, a)
                assertEquals(s.cards.size, s.zones.sumOf { it.cards.size }, "cards lost or doubled: seed $seed")
            }
            assertTrue(s.over, "game with $n players, seed $seed didn't end")
            assertTrue(s.winners.isNotEmpty())
        }
    }

    // ---- Helpers ----

    private fun outNow(g: SheddingGame, s0: GameState, p: String): GameState {
        var s = s0
        // Leave p one card that fits, then play it.
        val top = s.top(GameState.DISCARD)!!
        val fit = s.cards.values.first { it.id != top.id && it.suit == top.suit && s.zoneOf(it.id)?.id != GameState.DISCARD }
        val hand = s.handOf(p)!!
        s = s.withZone(hand.copy(cards = emptyList()))
        s = give(s, p, fit.id)
        s = s.copy(turn = p)
        return apply(g, s, Action.Move(p, listOf(fit.id), GameState.DISCARD))
    }

    /** Moves card [id] into [p]'s hand from wherever it is. */
    private fun give(s0: GameState, p: String, id: Int): GameState {
        var s = s0
        val z = s.zoneOf(id)!!
        s = s.withZone(z.copy(cards = z.cards.filter { it.id != id }))
        val h = s.handOf(p)!!
        return s.withZone(h.copy(cards = h.cards + Placed(id, false)))
    }

    private fun apply(g: Game, s: GameState, a: Action): GameState = when (val r = Engine.apply(s, a, g)) {
        is Outcome.Applied -> r.state
        is Outcome.Rejected -> error("refused $a: $r")
    }

    private fun rules(parts: String, deal: String = """{"to":"hands","count":7}""", deck: String = """{"deck":"builtin:standard"}""") =
        """{"mode":"rules","template":"shedding@1","decks":[$deck],"deal":[$deal],"parts":{$parts}}"""

    private fun entries(game: String, format: String = "1.1", requires: Boolean = true) =
        PackWriter.entries(JsonObject(PackWriter.manifest("tester.shed", "Shed", players = 2..8) + mapOf(
            "format" to JsonPrimitive(format),
            "requires" to JsonArray(if (requires) listOf(JsonPrimitive("rules:shedding@1")) else emptyList()),
        )), mapOf("game.json" to game.encodeToByteArray()))

    private fun game(json: String): SheddingGame {
        val p: Pack = when (val r = PackReader.read(entries(json))) { is PackResult.Ok -> r.pack; is PackResult.Bad -> error(r.reason) }
        Packs.register(p)
        return assertIs<SheddingGame>(assertNotNull(Packs.game(p.key)))
    }

    companion object {
        /** docs/jcdx-format.md section 13.5. */
        val CRAZY_EIGHTS = """
            {"mode":"rules","template":"shedding@1","decks":[{"deck":"builtin:standard"}],
             "deal":[{"to":"hands","count":{"2":7,"3+":5}}],
             "parts":{"start":{"turnUp":1,"notWith":[{"rank":"8"}]},"match":{"by":["suit","rank"]},
               "draw":{"count":1,"thenMayPlay":true,"mayDrawInstead":true},
               "cards":[{"cards":{"rank":"8"},"wild":true,"effects":[{"effect":"choose-suit"}]}],
               "score":{"kind":"cards-left"},"announce":{"at":1,"text":"1 card!"}}}
        """.trimIndent()

        val SWITCHEROO = """
            {"mode":"rules","template":"shedding@1","decks":[{"deck":"builtin:switcheroo"}],
             "deal":[{"to":"hands","count":7}],
             "parts":{"start":{"turnUp":1,"notWith":[{"rank":["skip","reverse","draw2","wild","wild4","swap"]}]},
               "match":{"by":["suit","rank"]},
               "cards":[
                 {"cards":{"rank":"skip"},"effects":[{"effect":"skip"}]},
                 {"cards":{"rank":"reverse"},"effects":[{"effect":"reverse","twoPlayers":"skip"}]},
                 {"cards":{"rank":"draw2"},"effects":[{"effect":"draw","count":2}]},
                 {"cards":{"rank":"wild"},"wild":true,"effects":[{"effect":"choose-suit"}]},
                 {"cards":{"rank":"wild4"},"wild":true,"effects":[{"effect":"choose-suit"},{"effect":"draw","count":4}]},
                 {"cards":{"rank":"swap"},"wild":true,"effects":[{"effect":"choose-suit"},{"effect":"swap-hands"}]}],
               "score":{"kind":"cards-left"}}}
        """.trimIndent()
    }
}
