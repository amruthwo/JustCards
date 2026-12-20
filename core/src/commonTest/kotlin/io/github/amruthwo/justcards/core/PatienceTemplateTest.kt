// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.pack.Pack
import io.github.amruthwo.justcards.core.pack.PackPairsGame
import io.github.amruthwo.justcards.core.pack.PackPatienceGame
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackWriter
import io.github.amruthwo.justcards.core.pack.Packs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The solitaire templates: Klondike as patience@1 parts matches the built-in; Yukon, Russian, Golf and Pyramid play. */
class PatienceTemplateTest {
    @AfterTest fun reset() = Packs.clear()

    private val me = listOf(Player("p1", "P1"))

    /**
     * Many deals side by side with the same seed and the same moves (mostly the moves a tap would make, some turns,
     * some moves picked at random), comparing the table, every card's lift and tap target, every move's verdict,
     * the options, the hint and the status at every step.
     */
    @Test fun klondikeAsPartsPlaysLikeTheBuiltIn() {
        val g = patience(KLONDIKE)
        assertEquals(Klondike.topRow, g.topRow); assertEquals(Klondike.columns, g.columns); assertEquals(Klondike.foundations, g.foundations)
        assertEquals(Klondike.across, g.across)
        var steps = 0
        var wins = 0
        var losses = 0
        var finishes = 0
        for (seed in 1L..80L) {
            var a = Klondike.setup(seed, me)
            var b = g.setup(seed, me)
            val pick = SeededRandom(seed * 7919)
            var guard = 0
            while (true) {
                val at = "seed $seed, step $guard"
                for (z in a.zones) assertEquals(z.cards, b.zone(z.id)!!.cards, "${z.id} differs: $at")
                assertEquals(a.turn, b.turn, "turn: $at"); assertEquals(a.scores, b.scores, "scores: $at")
                assertEquals(a.over, b.over, "over: $at"); assertEquals(a.winners, b.winners, "winners: $at"); assertEquals(a.rng, b.rng, "rng: $at")
                assertEquals(options(Klondike, a), options(g, b), "options: $at")
                assertEquals(Klondike.hint(a, "p1"), g.hint(b, "p1"), "hint: $at")
                assertEquals(Klondike.status(a, "p1"), g.status(b, "p1"), "status: $at")
                assertEquals(Klondike.stockTap(a, "p1"), g.stockTap(b, "p1"), "stock: $at")
                val ids = a.cards.keys.sorted()
                for (id in ids) {
                    assertEquals(Klondike.canLift(a, id), g.canLift(b, id), "lift $id: $at")
                    assertEquals(Klondike.autoTarget(a, id), g.autoTarget(b, id), "tap $id: $at")
                }
                val moves = candidates(a, ids)
                for (m in moves) assertEquals(Klondike.check(a, m)?.code, g.check(b, m)?.code, "verdict on $m: $at")
                if (a.over || guard++ > 700) break
                val legal = moves.filter { Klondike.check(a, it) == null }
                val taps = ids.mapNotNull { Klondike.autoTarget(a, it) }
                val r = pick.nextInt(100)
                val move: Action = when {
                    legal.any { it is Action.Choose && it.choice == "finish" } -> Action.Choose("p1", "finish").also { finishes++ }
                    r < 60 && taps.isNotEmpty() -> taps[pick.nextInt(taps.size)]
                    r < 85 && Klondike.check(a, Action.Choose("p1", "turn")) == null -> Action.Choose("p1", "turn")
                    legal.isNotEmpty() -> legal[pick.nextInt(legal.size)]
                    else -> break
                }
                a = apply(Klondike, a, move)
                b = apply(g, b, move)
                steps++
            }
            if (a.over && a.winners.isNotEmpty()) wins++ else if (a.over) losses++
        }
        assertTrue(steps > 10000, "only $steps steps compared")
        assertTrue(wins > 0 && losses > 0 && finishes > 0, "wins $wins, losses $losses, finishes $finishes")
    }

    @Test fun yukonDealsAndMovesAnyGroup() {
        val g = patience(YUKON)
        val s = g.setup(4, me)
        assertEquals(listOf(1, 6, 7, 8, 9, 10, 11), g.columns.map { s.zone(it)!!.cards.size })
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), g.columns.map { c -> s.zone(c)!!.cards.count { !it.up } })
        assertEquals(0, s.zone(GameState.DECK)!!.cards.size)
        assertNull(g.stockTap(s, "p1"))
        assertFalse(GameState.DECK in g.topRow)
        // Any face-up card lifts, with everything on it, ordered or not.
        for (c in g.columns) {
            val z = s.zone(c)!!
            z.cards.forEach { assertEquals(it.up, g.canLift(s, it.id), "lift in $c") }
        }
        assertEquals("not_in_game", g.check(s, Action.Choose("p1", "turn"))?.code)
        val (wins, ended) = playMany(g, 60)
        println("Yukon: $wins wins, $ended ended of 60")
        assertTrue(ended > 5, "ended $ended")
        assertTrue(wins > 0, "a Yukon deal was solved")
    }

    @Test fun russianBuildsBySuit() {
        val g = patience(RUSSIAN)
        val s = g.setup(11, me)
        // Find a face-up card and a column top of the same color but another suit, a rank higher: it mustn't fit.
        val tops = g.columns.mapNotNull { s.zone(it)!!.cards.lastOrNull()?.let { p -> it to s.card(p.id) } }
        for ((col, top) in tops) for (c in g.columns) {
            if (c == col) continue
            for (p in s.zone(c)!!.cards.filter { it.up }) {
                val card = s.card(p.id)
                if (top.rank.value == card.rank.value + 1) assertEquals(top.suit == card.suit, g.fits(s, listOf(card), col), "$card on $top")
            }
        }
        playMany(g, 30)
    }

    @Test fun golfPlaysOntoOnePileAndKingsStop() {
        val g = patience(GOLF)
        val s = g.setup(2, me)
        assertEquals(List(7) { 5 }, g.columns.map { s.zone(it)!!.cards.size })
        assertTrue(g.columns.all { c -> s.zone(c)!!.cards.all { it.up } })
        assertEquals(1, s.zone("f0")!!.cards.size, "a card starts the pile")
        assertEquals(16, s.zone(GameState.DECK)!!.cards.size)
        assertEquals(35, s.scores["p1"])
        assertEquals(mapOf(GameState.DECK to 0, "f0" to 1), g.topRow)
        // Only top cards lift; nothing goes on a column.
        for (c in g.columns) s.zone(c)!!.cards.forEachIndexed { i, p -> assertEquals(i == 4, g.canLift(s, p.id)) }
        val top = s.zone("t0")!!.cards.last().id
        assertEquals("no_build", g.check(s, Action.Move("p1", listOf(top), "t1"))?.code)
        // A king on the pile takes nothing.
        val king = s.cards.values.first { it.rank == Rank.KING }
        val queen = s.cards.values.first { it.rank == Rank.QUEEN }
        val withKing = s.withZone(s.zone("f0")!!.copy(cards = listOf(Placed(king.id, true)))).withZone(s.zone("t0")!!.copy(cards = listOf(Placed(queen.id, true))))
        assertFalse(g.fits(withKing, listOf(queen), "f0"))
        assertEquals("king_stops", g.check(withKing.copy(zones = withKing.zones.map { z -> if (z.id != "f0" && z.id != "t0") z.copy(cards = z.cards.filter { it.id != king.id && it.id != queen.id }) else z }), Action.Move("p1", listOf(queen.id), "f0"))?.code)
        // The stock turns onto the pile.
        val t = apply(g, s, Action.Choose("p1", "turn"))
        assertEquals(2, t.zone("f0")!!.cards.size); assertEquals(15, t.zone(GameState.DECK)!!.cards.size)
        val (wins, ended) = playMany(g, 80)
        println("Golf: $wins wins, $ended ended of 80")
        assertEquals(80, ended, "every Golf deal ends")
        assertTrue(wins > 0, "a Golf deal was cleared")
    }

    @Test fun limitedPassesAndThreeAtATime() {
        val g = patience("""{"stock":{"kind":"waste","count":3,"passes":2}}""")
        var s = g.setup(5, me)
        assertEquals(24, s.zone(GameState.DECK)!!.cards.size)
        s = apply(g, s, Action.Choose("p1", "turn"))
        assertEquals(3, s.zone(GameState.DISCARD)!!.cards.size)
        repeat(7) { s = apply(g, s, Action.Choose("p1", "turn")) }
        assertEquals(0, s.zone(GameState.DECK)!!.cards.size)
        assertEquals("Turn the waste over (1 left)", g.options(s, "p1").first().label)
        s = apply(g, s, Action.Choose("p1", "turn"))
        repeat(8) { s = apply(g, s, Action.Choose("p1", "turn")) }
        assertEquals("passes", g.check(s, Action.Choose("p1", "turn"))?.code)
    }

    @Test fun pyramidPairsToThirteen() {
        val g = pairs(PYRAMID)
        val s = g.setup(3, me)
        assertEquals(28, s.zone(PackPairsGame.PYRAMID)!!.cards.size)
        assertEquals(24, s.zone(GameState.DECK)!!.cards.size)
        assertTrue(s.zone(GameState.DECK)!!.cards.last().up, "the stock's top card shows")
        val grid = g.grid(s)
        assertEquals(28, grid.size)
        val free = g.free(s)
        assertEquals(grid.takeLast(7) + s.zone(GameState.DECK)!!.cards.last().id, free, "the bottom row and the stock's top are free")
        // A covered card can't come off.
        val top = grid.first()
        val partner = s.cards.values.first { it.rank.value + s.card(top).rank.value == 13 && it.id != top }
        assertTrue(g.check(s, Action.Move("p1", listOf(top, partner.id), PackPairsGame.OUT))?.code in setOf("covered", "pair", "sum"))
        // Views carry the grid and the pairs.
        val v = Views.of(s, "p1").game!!.vars
        assertEquals("pyramid", v["layout"]); assertEquals(grid.joinToString(","), v["grid"])
        for (entry in v["pairs"]!!.split(",").filter { it.isNotEmpty() }) {
            val (id, ps) = entry.split(":")
            for (q in ps.split("|")) assertEquals(13, s.card(id.toInt()).rank.value + s.card(q.toInt()).rank.value)
        }
        var wins = 0
        var cleared = 0
        for (seed in 1L..120L) {
            var t = g.setup(seed, me)
            var guard = 0
            while (!t.over && guard++ < 400) {
                val m = g.hint(t, "p1")!!.cards
                t = apply(g, t, if (m.isNotEmpty()) Action.Move("p1", m, PackPairsGame.OUT) else Action.Choose("p1", "turn"))
            }
            assertTrue(t.over, "seed $seed didn't end")
            if (t.winners.isNotEmpty()) wins++
            cleared += t.scores["p1"]!!
            if (t.winners.isNotEmpty()) assertEquals(0, t.zone(PackPairsGame.PYRAMID)!!.cards.size)
        }
        assertTrue(wins > 0, "some pyramid was cleared")
        assertTrue(cleared > 120 * 10, "cleared $cleared")
    }

    @Test fun pyramidStockGoesRoundThreeTimes() {
        val g = pairs(PYRAMID)
        var s = g.setup(8, me)
        var turns = 0
        while (g.check(s, Action.Choose("p1", "turn")) == null && !s.over) { s = apply(g, s, Action.Choose("p1", "turn")); turns++ }
        assertTrue(s.over || turns == 24 * 3 + 2, "turns $turns")
        val u = pairs("""{"stock":{"passes":"unlimited"}}""")
        assertEquals(null, u.parts.stock.passLimit)
    }

    @Test fun badPartsAreRefused() {
        fun refused(template: String, parts: String, words: String, format: String = "1.4", players: IntRange = 1..1) {
            val r = PackReader.read(entries(rules(template, parts), template, format, players))
            assertIs<PackResult.Bad>(r, "accepted: $parts")
            assertTrue(words in r.reason, "\"${r.reason}\" should say \"$words\"")
        }
        refused("patience@1", """{"columns":{"count":11}}""", "1 to 10")
        refused("patience@1", """{"columns":{"count":3,"cards":[1,2]}}""", "lists 2 columns")
        refused("patience@1", """{"columns":{"count":7,"cards":10}}""", "70 cards")
        refused("patience@1", """{"columns":{"count":2,"cards":3,"down":4}}""", "more face-down")
        refused("patience@1", """{"stock":{"kind":"foundation"}}""", "single")
        refused("patience@1", """{"foundations":{"kind":"single"}}""", "\"none\"")
        refused("patience@1", """{"stock":{"kind":"none"}}""", "deal all 52")
        refused("patience@1", """{"build":{"by":"color"}}""", "alternate")
        refused("patience@1", """{"stock":{"passes":0}}""", "1 to 10")
        refused("patience@1", "{}", "1.4", format = "1.3")
        refused("patience@1", "{}", "one player", players = 1..2)
        refused("pairs@1", """{"layout":"tower"}""", "pyramid")
        refused("pairs@1", """{"sum":30}""", "2 to 26")
        refused("pairs@1", """{"win":"most"}""", "\"all\"")
    }

    // ------------------------------------------------------------------ helpers

    /** Every move worth asking about: each liftable card (and some that aren't) onto every pile, turn and finish. */
    private fun candidates(s: GameState, ids: List<Int>): List<Action> = buildList {
        val targets = Klondike.columns + Klondike.foundations + GameState.DISCARD
        for (id in ids) {
            val z = s.zoneOf(id)!!
            if (!z.cards.first { it.id == id }.up && z.cards.last().id != id) continue
            val run = Klondike.runFrom(s, id)
            for (t in targets) if (t != z.id) add(Action.Move("p1", run, t))
            if (run.size > 1) add(Action.Move("p1", listOf(id), Klondike.columns.first { it != z.id }))
        }
        add(Action.Choose("p1", "turn")); add(Action.Choose("p1", "finish")); add(Action.Draw("p1", GameState.DECK, GameState.DISCARD))
    }

    private fun options(g: Game, s: GameState) = g.options(s, "p1").map { "${it.label}|${it.enabled}|${it.reason}|${it.primary}|${it.action}" }

    /** Plays [n] deals with taps and turns (and a random legal move now and then); how many were won, and how many ended. */
    private fun playMany(g: PackPatienceGame, n: Int): Pair<Int, Int> {
        var wins = 0
        var ended = 0
        for (seed in 1L..n.toLong()) {
            var s = g.setup(seed, me)
            val pick = SeededRandom(seed)
            var guard = 0
            var idle = 0
            while (!s.over && guard++ < 1500 && idle < 60) {
                val ids = s.cards.keys.sorted()
                val finish = Action.Choose("p1", "finish")
                val taps = ids.mapNotNull { g.autoTarget(s, it) }
                val home = taps.filter { it.to in g.foundations }
                val turn = Action.Choose("p1", "turn")
                val hinted = g.hint(s, "p1")?.cards?.firstOrNull()?.let { g.autoTarget(s, it) }
                val move: Action = when {
                    g.check(s, finish) == null -> finish
                    hinted != null && g.foundations.size > 1 && pick.nextInt(100) < 80 -> hinted
                    home.isNotEmpty() -> if (g.foundations.size == 1) home.maxBy { chain(g, apply(g, s, it), 0) } else home.first()
                    taps.isNotEmpty() && pick.nextInt(100) < 70 -> taps[pick.nextInt(taps.size)]
                    g.check(s, turn) == null -> turn
                    taps.isNotEmpty() -> taps[pick.nextInt(taps.size)]
                    else -> break
                }
                val before = s.scores
                s = apply(g, s, move)
                // Every check the move passed must leave the table valid: each card exactly once.
                assertEquals(52, s.zones.sumOf { it.cards.size })
                if (s.scores == before) idle++ else idle = 0
            }
            if (s.over && s.winners.isEmpty() && g.foundations.size > 1) assertFalse(progressWithin(g, s.copy(over = false, turn = "p1"), 6, HashSet()), "seed $seed ended stuck, but a deeper search finds progress")
            if (s.over) ended++
            if (s.over && s.winners.isNotEmpty()) wins++
        }
        return wins to ended
    }

    /** Whether some sequence of up to [depth] column moves sends a card home or uncovers a face-down card. */
    private fun progressWithin(g: PackPatienceGame, s: GameState, depth: Int, seen: HashSet<List<List<Placed>>>): Boolean {
        if (depth == 0 || !seen.add(g.columns.map { s.zone(it)!!.cards })) return false
        val down = g.columns.sumOf { c -> s.zone(c)!!.cards.count { !it.up } }
        for (c in g.columns) for (p in s.zone(c)!!.cards) {
            if (!g.canLift(s, p.id)) continue
            val run = g.runFrom(s, p.id)
            for (t in g.columns + g.foundations) {
                val m = Action.Move("p1", run, t)
                if (g.check(s, m) != null) continue
                if (t in g.foundations) return true
                val r = Engine.apply(s, m, g) as Outcome.Applied
                val after = r.state.copy(over = false, turn = "p1")
                if (g.columns.sumOf { col -> after.zone(col)!!.cards.count { !it.up } } < down) return true
                if (progressWithin(g, after, depth - 1, seen)) return true
            }
        }
        return false
    }

    /** The longest run of further moves home from [s] (Golf's best play before turning the stock), up to a depth. */
    private fun chain(g: PackPatienceGame, s: GameState, depth: Int): Int {
        if (depth > 12 || s.over) return 0
        val next = s.cards.keys.mapNotNull { g.autoTarget(s, it) }.filter { it.to in g.foundations }
        return next.maxOfOrNull { 1 + chain(g, apply(g, s, it), depth + 1) } ?: 0
    }

    private fun apply(g: Game, s: GameState, a: Action): GameState = when (val r = Engine.apply(s, a, g)) {
        is Outcome.Applied -> r.state
        is Outcome.Rejected -> error("refused $a: $r")
    }

    private fun rules(template: String, parts: String) = """{"mode":"rules","template":"$template","decks":[{"deck":"builtin:standard"}],"parts":$parts}"""

    private fun entries(game: String, template: String, format: String = "1.4", players: IntRange = 1..1) =
        PackWriter.entries(JsonObject(PackWriter.manifest("tester.solitaire", "Solitaire", players = players) + mapOf(
            "format" to JsonPrimitive(format),
            "requires" to JsonArray(listOf(JsonPrimitive("rules:$template"))),
        )), mapOf("game.json" to game.encodeToByteArray()))

    private fun load(template: String, parts: String): Game {
        val p: Pack = when (val r = PackReader.read(entries(rules(template, parts), template))) { is PackResult.Ok -> r.pack; is PackResult.Bad -> error(r.reason) }
        Packs.register(p)
        return assertNotNull(Packs.game(p.key))
    }

    private fun patience(parts: String) = assertIs<PackPatienceGame>(load("patience@1", parts))
    private fun pairs(parts: String) = assertIs<PackPairsGame>(load("pairs@1", parts))

    companion object {
        val KLONDIKE = """{"columns":{"count":7,"cards":[1,2,3,4,5,6,7],"down":"klondike"},"build":{"by":"alternate"},"move":"run","empty":"king",
            "foundations":{"kind":"suits"},"stock":{"kind":"waste","count":1,"passes":"unlimited"}}"""
        val YUKON = """{"columns":{"count":7,"cards":[1,6,7,8,9,10,11],"down":[0,1,2,3,4,5,6]},"build":{"by":"alternate"},"move":"any-group","empty":"king",
            "foundations":{"kind":"suits"},"stock":{"kind":"none"}}"""
        val RUSSIAN = YUKON.replace("\"by\":\"alternate\"", "\"by\":\"suit\"")
        val GOLF = """{"columns":{"count":7,"cards":5,"down":0},"build":{"by":"none"},"move":"one","empty":"none",
            "foundations":{"kind":"single","kingStops":true},"stock":{"kind":"foundation"}}"""
        val PYRAMID = """{"layout":"pyramid","sum":13,"stock":{"passes":3},"win":"pyramid"}"""
    }
}
