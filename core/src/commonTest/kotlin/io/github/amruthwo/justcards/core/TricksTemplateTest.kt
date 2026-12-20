// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.pack.Pack
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackTrickGame
import io.github.amruthwo.justcards.core.pack.PackWriter
import io.github.amruthwo.justcards.core.pack.Packs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The trick-taking template (`tricks@1`): Oh Hell! as parts matches the built-in, and the first three downloads play. */
class TricksTemplateTest {
    @AfterTest fun reset() = Packs.clear()

    /** Many games side by side with the same seed, the built-in's computer choosing every move. */
    @Test fun ohHellAsPartsPlaysLikeTheBuiltIn() {
        val g = game(OH_HELL, 3..7)
        var steps = 0
        for (n in 3..7) for (seed in 1L..12L) {
            val players = (1..n).map { Player("p$it", "P$it") }
            var a = OhHell.setup(seed, players)
            var b = g.setup(seed, players)
            var guard = 0
            while (true) {
                val at = "seed $seed, $n players, step $guard"
                for (z in listOf(GameState.DECK, GameState.TABLE) + players.map { GameState.handId(it.id) }) assertEquals(a.zone(z)!!.cards, b.zone(z)!!.cards, "$z differs: $at")
                assertEquals(a.turn, b.turn, "turn: $at"); assertEquals(a.scores, b.scores, "scores: $at")
                assertEquals(a.over, b.over, "over: $at"); assertEquals(a.winners, b.winners, "winners: $at"); assertEquals(a.rng, b.rng, "rng: $at")
                for (p in players) assertEquals(allowed(OhHell, a, p.id), allowed(g, b, p.id), "options: $at, ${p.id}")
                if (a.over || guard++ > 3000) break
                val move = a.turn?.let { OhHell.bot(a, it) } ?: Action.Choose("p1", "next")
                a = apply(OhHell, a, move)
                b = apply(g, b, move)
                steps++
            }
            assertTrue(a.over, "game didn't end: seed $seed")
        }
        assertTrue(steps > 5000, "only $steps steps compared")
    }

    @Test fun knockoutWhistKnocksPlayersOutUntilOneIsLeft() {
        val g = game(KNOCKOUT, 2..7)
        for (n in 2..7) for (seed in 1L..15L) {
            val s = play(g, n, seed)
            assertEquals(1, s.winners.size, "one winner: $n players, seed $seed")
            val outs = s.players.count { g.out(s, it.id) }
            assertTrue(outs <= n - 1, "outs $outs")
        }
        // The first hand turns up trump; after it, whoever took the most tricks chooses, and leads.
        val players = (1..4).map { Player("p$it", "P$it") }
        var s = g.setup(3, players)
        assertEquals(7, g.hand(s, "p1").size)
        assertTrue(s.vars[TrickGame.TRUMP] != null)
        while (s.vars[TrickGame.PHASE] != TrickGame.DONE) s = apply(g, s, g.bot(s, s.turn!!)!!)
        val chooser = s.vars[PackTrickGame.CHOOSER]!!
        s = apply(g, s, Action.Choose("p1", "next"))
        assertEquals(PackTrickGame.CHOOSE, s.vars[TrickGame.PHASE])
        assertEquals(chooser, s.turn)
        assertEquals(6, g.hand(s, chooser).size)
        s = apply(g, s, Action.Choose(chooser, "trump", "H"))
        assertEquals("H", s.vars[TrickGame.TRUMP])
        assertEquals(chooser, s.turn, "the trump chooser leads")
    }

    @Test fun whistScoresTricksOverSixForTheTeam() {
        val g = game(WHIST, 4..4)
        val players = (1..4).map { Player("p$it", "P$it") }
        var s = g.setup(5, players)
        assertEquals(13, g.hand(s, "p1").size)
        // Every card is dealt, so the dealer's last card sets trump.
        val shown = s.vars[PackTrickGame.TURNUP]!!.toInt()
        assertEquals(TrickGame.letter(s.card(shown).suit!!), s.vars[TrickGame.TRUMP])
        assertTrue(g.hand(s, "p4").any { it.id == shown })
        while (s.vars[TrickGame.PHASE] != TrickGame.DONE) s = apply(g, s, g.bot(s, s.turn!!)!!)
        val a = g.tricksTaken(s, "p1") + g.tricksTaken(s, "p3")
        assertEquals(maxOf(0, a - 6), s.scores["p1"]); assertEquals(s.scores["p1"], s.scores["p3"])
        assertEquals(maxOf(0, 13 - a - 6), s.scores["p2"])
        for (seed in 1L..10L) assertEquals(2, play(g, 4, seed).winners.size, "a team wins")
    }

    @Test fun blackLadyCountsPenaltiesAndBreaksHearts() {
        val g = game(BLACK_LADY, 3..7)
        val players = (1..4).map { Player("p$it", "P$it") }
        var s = g.setup(9, players)
        val holder = players.first { p -> g.hand(s, p.id).any { it.suit == Suit.CLUBS && it.rank == Rank.TWO } }.id
        assertEquals(holder, s.turn, "the 2 of clubs leads")
        val other = g.hand(s, holder).first { !(it.suit == Suit.CLUBS && it.rank == Rank.TWO) }
        assertEquals("lead_card", g.check(s, Action.Move(holder, listOf(other.id), GameState.TABLE))?.code)
        var guard = 0
        while (s.vars[TrickGame.PHASE] != TrickGame.DONE && guard++ < 200) {
            val p = s.turn!!
            if (g.ledSuit(s) == null && s.vars[TrickGame.BROKEN] != "1") {
                val hand = g.hand(s, p)
                val heart = hand.firstOrNull { it.suit == Suit.HEARTS }
                if (heart != null && hand.any { it.suit != Suit.HEARTS } && !g.firstTrick(s)) assertEquals("not_broken", g.check(s, Action.Move(p, listOf(heart.id), GameState.TABLE))?.code)
            }
            s = apply(g, s, g.bot(s, p)!!)
        }
        assertEquals(26, s.scores.values.sum().let { if (it == 78) 26 else it }, "26 penalty points in a hand (or a moon: 3 x 26)")
        for (n in 3..7) for (seed in 1L..6L) {
            val end = play(g, n, seed)
            assertTrue(end.scores.values.any { it >= 100 })
            assertEquals(end.scores.values.min(), end.scores[end.winners.first()])
        }
    }

    @Test fun badPartsAreRefused() {
        fun refused(parts: String, words: String, players: IntRange = 2..7, format: String = "1.3") {
            val r = PackReader.read(entries(rules(parts), players, format))
            assertIs<PackResult.Bad>(r, "accepted: $parts")
            assertTrue(words in r.reason, "\"${r.reason}\" should say \"$words\"")
        }
        refused("""{"partners":true}""", "exactly 4 players")
        refused("""{"score":{"kind":"bid"}}""", "needs bidding")
        refused("""{"score":{"kind":"knockout"}}""", "one-less")
        refused("""{"lead":{"first":"trump-chooser"}}""", "chosen")
        refused("""{"hands":{"cards":9}}""", "can't each have 9")
        refused("""{"trump":{"kind":"suit","suit":"X"}}""", "S, H, D or C")
        refused("""{"remove":[{"rank":"1"}]}""", "isn't a rank")
        refused("""{"score":{"goal":5,"rounds":3}}""", "not both")
        refused("{}", "1.3", format = "1.2")
    }

    private fun play(g: PackTrickGame, n: Int, seed: Long): GameState {
        var s = g.setup(seed, (1..n).map { Player("p$it", "P$it") })
        var guard = 0
        while (!s.over && guard++ < 5000) s = apply(g, s, s.turn?.let { g.bot(s, it) } ?: Action.Choose("p1", "next"))
        assertTrue(s.over, "didn't end: $n players, seed $seed")
        return s
    }

    private fun allowed(g: Game, s: GameState, p: String): List<String> = g.options(s, p).filter { it.enabled }.map {
        when (val x = it.action) { is Action.Move -> "play ${x.cards}"; is Action.Choose -> "${x.choice} ${x.value}"; else -> x.toString() }
    }.sorted()

    private fun apply(g: Game, s: GameState, a: Action): GameState = when (val r = Engine.apply(s, a, g)) {
        is Outcome.Applied -> r.state
        is Outcome.Rejected -> error("refused $a: $r")
    }

    private fun rules(parts: String) = """{"mode":"rules","template":"tricks@1","decks":[{"deck":"builtin:standard"}],"parts":$parts}"""

    private fun entries(game: String, players: IntRange, format: String = "1.3") =
        PackWriter.entries(JsonObject(PackWriter.manifest("tester.tricks", "Tricks", players = players) + mapOf(
            "format" to JsonPrimitive(format),
            "requires" to JsonArray(listOf(JsonPrimitive("rules:tricks@1"))),
        )), mapOf("game.json" to game.encodeToByteArray()))

    private fun game(parts: String, players: IntRange): PackTrickGame {
        val p: Pack = when (val r = PackReader.read(entries(rules(parts), players))) { is PackResult.Ok -> r.pack; is PackResult.Bad -> error(r.reason) }
        Packs.register(p)
        return assertIs<PackTrickGame>(assertNotNull(Packs.game(p.key)))
    }

    companion object {
        val OH_HELL = """{"hands":{"cards":7,"then":"down-up"},"trump":{"kind":"turn-up"},"bid":{"kind":"exact","hook":true},"score":{"kind":"bid"}}"""
        val KNOCKOUT = """{"hands":{"cards":7,"then":"one-less"},"trump":{"kind":"chosen","by":"most-tricks","first":"turn-up"},"lead":{"first":"trump-chooser"},"score":{"kind":"knockout"}}"""
        val WHIST = """{"hands":{"cards":"all"},"trump":{"kind":"turn-up"},"partners":true,"score":{"kind":"tricks","over":6,"goal":5}}"""
        val BLACK_LADY = """{"trump":{"kind":"none"},"lead":{"first":{"suit":"C","rank":"2"},"breaks":"H"},
            "score":{"kind":"penalty","cards":[{"cards":{"suit":"H"},"points":1},{"cards":{"suit":"S","rank":"Q"},"points":13}],"moon":true,"goal":100}}"""
    }
}
