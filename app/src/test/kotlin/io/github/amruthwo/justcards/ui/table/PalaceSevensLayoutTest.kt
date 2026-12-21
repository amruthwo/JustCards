// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import androidx.compose.ui.geometry.Rect
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Engine
import io.github.amruthwo.justcards.core.Game
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.Views
import io.github.amruthwo.justcards.core.pack.PackBeatingGame
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackSevensGame
import io.github.amruthwo.justcards.core.pack.PackWriter
import io.github.amruthwo.justcards.core.pack.Packs
import io.github.amruthwo.justcards.ui.Design
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * Palace (beating@1) and Fan Tan (sevens@1) at every screen size, seated and as a table screen, with few and many
 * players: every card placed and on screen, table cards face up over face down in front of each seat, the piles
 * clear of each other, the four suit rows in rank order showing every index, nothing over the hand. Prints what it
 * measured. Mirrors tools/webtest/palace.py.
 */
class PalaceSevensLayoutTest {
    companion object {
        lateinit var palace: PackBeatingGame
        lateinit var fanTan: PackSevensGame

        private fun load(id: String, template: String, players: IntRange, parts: String): Game {
            val manifest = JsonObject(PackWriter.manifest("tester.$id", id, players = players) + mapOf(
                "format" to JsonPrimitive("1.5"), "requires" to JsonArray(listOf(JsonPrimitive("rules:$template")))))
            val gameJson = """{"mode":"rules","template":"$template","decks":[{"deck":"builtin:standard"}],"parts":$parts}"""
            val pack = (PackReader.read(PackWriter.entries(manifest, mapOf("game.json" to gameJson.encodeToByteArray()))) as PackResult.Ok).pack
            Packs.register(pack)
            return Packs.game(pack.key)!!
        }

        @BeforeClass @JvmStatic fun design() {
            val dir = listOf(File("assets/design"), File("src/main/assets/design"), File("../design")).first { File(it, "cards.json").exists() }
            Design.loadFrom(File(dir, "cards.json").readText(), File(dir, "themes.json").readText())
            palace = load("palace", "beating@1", 2..5, "{}") as PackBeatingGame
            fanTan = load("fan-tan", "sevens@1", 3..8, "{}") as PackSevensGame
        }

        @AfterClass @JvmStatic fun done() = Packs.clear()
    }

    private fun GameState.ok(g: Game, a: Action): GameState = when (val o = Engine.apply(this, a, g)) { is Outcome.Applied -> o.state; is Outcome.Rejected -> error("$a: ${o.reason}") }

    private fun seats(n: Int) = listOf(Player("me", "Me")) + (2..n).map { Player("p$it", "Player $it") }

    /** Palace: "swap" (just dealt), "play" (a while in: a pile, burned cards), "table" (my hand gone: table cards next). */
    private fun palaceTable(n: Int, moment: String): GameState {
        var s = palace.setup(7, seats(n))
        if (moment == "swap") return s
        for (p in s.players) s = s.ok(palace, Action.Choose(p.id, "ready"))
        var guard = 0
        val stop: (GameState) -> Boolean = if (moment == "play") { t -> t.zone(PackBeatingGame.BURNED)!!.cards.isNotEmpty() && t.zone(GameState.DISCARD)!!.cards.size >= 2 }
            else { t -> palace.hand(t, "me").isEmpty() && t.zone(GameState.DECK)!!.cards.isEmpty() }
        while (!stop(s) && !s.over && guard++ < 2000) s = s.ok(palace, s.players.firstNotNullOf { palace.bot(s, it.id) })
        return s
    }

    @Test fun palaceEveryScreen() {
        val report = StringBuilder()
        val aspect = Design.tokens.layout.cardAspect
        val failed = mutableListOf<String>()
        for (sc in BlanksLayoutTest.screens) for (seated in listOf(true, false)) for (n in listOf(2, 5)) for (moment in listOf("swap", "play", "table")) try {
            val s = palaceTable(n, moment)
            val me = if (seated) "me" else "screen"
            val d = sc.d; val w = sc.w * d; val h = sc.h * d
            val view = Views.of(s, me, game = palace).game!!
            val (slots, a) = TableLayout(w, h, d, me).layout(s, emptySet(), view)
            val what = "${sc.name}, ${if (seated) "seated" else "table screen"}, $n players, $moment"
            for (z in s.zones) for (c in z.cards) {
                val sl = slots[c.id] ?: error("$what: card ${c.id} in ${z.id} not placed")
                if (!sl.shown) continue
                assertTrue("$what: card in ${z.id} on screen", sl.x >= -2f && sl.x + sl.width <= w + 2f && sl.y >= -2f && sl.y + sl.width * aspect <= h + 2f)
            }
            // Each player's table cards: face up over face down, a little lower; others' inside their seat.
            for (p in s.players) {
                val down = s.zone(PackBeatingGame.downId(p.id))!!.cards.map { slots.getValue(it.id) }
                val up = s.zone(PackBeatingGame.upId(p.id))!!.cards.map { slots.getValue(it.id) }
                up.forEachIndexed { i, u -> down.getOrNull(i)?.let { dn ->
                    assertEquals("$what: up over down", dn.x, u.x, 0.5f)
                    assertEquals("$what: up lower", dn.width * aspect * PALACE_DROP, u.y - dn.y, 0.5f)
                    assertTrue("$what: up on top", u.z > dn.z)
                } }
                (down + up).zipWithNext().filter { (x, y) -> x.zone == y.zone }.forEach { (x, y) -> assertTrue("$what: table cards side by side", x.x + x.width < y.x) }
                if (p.id != me) a.seats[p.id]?.let { seat -> for (sl in down + up) assertTrue("$what: ${p.id}'s table cards in their seat", sl.x >= seat.left - 1 && sl.x + sl.width <= seat.right + 1 && sl.y + sl.width * aspect <= seat.bottom + 1) }
            }
            // The three piles apart; my table cards clear of the piles and above my hand.
            val burned = a.piles.getValue(PackBeatingGame.BURNED)
            val piles = listOf(a.deck, a.discard, burned)
            piles.forEachIndexed { k, p -> piles.drop(k + 1).forEach { q -> assertTrue("$what: piles apart", !p.overlaps(q)) } }
            val mine = a.extra["up:me"]
            if (seated && mine != null) {
                for (p in piles) assertTrue("$what: my table cards clear of the piles", !p.overlaps(mine))
                val handTop = s.handOf("me")!!.cards.minOfOrNull { slots.getValue(it.id).y } ?: a.hand.top
                assertTrue("$what: my table cards above my hand", mine.bottom <= handTop + 1)
                assertTrue("$what: my table cards ${mine.height / (1 + PALACE_DROP) / aspect / d} dp", mine.height / (1 + PALACE_DROP) / aspect / d >= 34f)
            }
            for (p in piles) for ((pid, seat) in a.seats) assertTrue("$what: pile $p clear of $pid's seat $seat (w $w h $h)", !p.overlaps(seat))
            val dp = a.cardWidth / d
            assertTrue("$what: pile cards $dp dp", dp >= 40f)
            val myDp = mine?.let { it.height / (1 + PALACE_DROP) / aspect / d }
            val small = s.players.firstOrNull { it.id != me }?.let { p -> s.zone(PackBeatingGame.downId(p.id))!!.cards.firstOrNull()?.let { slots.getValue(it.id).width / d } }
            report.append("$what: piles ${"%.0f".format(dp)} dp, my table cards ${myDp?.let { "%.0f".format(it) } ?: "-"} dp, others' ${small?.let { "%.0f".format(it) } ?: "-"} dp\n")
        } catch (e: AssertionError) { failed += e.message.orEmpty() }
        println(report)
        assertTrue(failed.joinToString("\n"), failed.isEmpty())
    }

    /** Fan Tan: "start" (the 7 of diamonds down), "mid" (a while in), "full" (every row from ace to king). */
    private fun fanTanTable(n: Int, moment: String): GameState {
        var s = fanTan.setup(3, seats(n))
        val moves = when (moment) { "start" -> 1; "mid" -> 18; else -> 1000 }
        var k = 0
        while (k < moves && !s.over && s.vars[PackSevensGame.PHASE] == "play") {
            val a = s.players.firstNotNullOf { fanTan.bot(s, it.id) }
            if (a is Action.Move) k++
            if (moment == "full" && s.handOf(a.by)!!.cards.size == 1 && a is Action.Move) {
                // Rather than end the round, lay the remaining cards straight onto the rows to see them full.
                var t = s
                for (z in t.zones.filter { it.id.startsWith("hand:") }) for (c in z.cards) {
                    val row = io.github.amruthwo.justcards.core.pack.Sevens.rowId(t.card(c.id).suit!!)
                    t = t.withZone(t.zone(z.id)!!.let { h -> h.copy(cards = h.cards.filter { it.id != c.id }) })
                    t = t.withZone(t.zone(row)!!.let { r -> r.copy(cards = (r.cards + c.copy(up = true)).sortedBy { p -> t.card(p.id).rank.value }) })
                }
                return t
            }
            s = s.ok(fanTan, a)
        }
        return s
    }

    @Test fun fanTanEveryScreen() {
        val report = StringBuilder()
        val aspect = Design.tokens.layout.cardAspect
        val failed = mutableListOf<String>()
        for (sc in BlanksLayoutTest.screens) for (seated in listOf(true, false)) for (n in listOf(3, 8)) for (moment in listOf("start", "mid", "full")) try {
            val s = fanTanTable(n, moment)
            val me = if (seated) "me" else "screen"
            val d = sc.d; val w = sc.w * d; val h = sc.h * d
            val view = Views.of(s, me, game = fanTan).game!!
            val (slots, a) = TableLayout(w, h, d, me).layout(s, emptySet(), view)
            val what = "${sc.name}, ${if (seated) "seated" else "table screen"}, $n players, $moment"
            for (z in s.zones) for (c in z.cards) {
                val sl = slots[c.id] ?: error("$what: card in ${z.id} not placed")
                assertTrue("$what: card in ${z.id} on screen", sl.x >= -2f && sl.x + sl.width <= w + 2f && sl.y >= -2f && sl.y + sl.width * aspect <= h + 2f)
            }
            val rows = s.zones.filter { it.id.startsWith("row:") }
            val rects = rows.map { a.extra.getValue(it.id) }
            var cw = 0f
            for ((z, r) in rows.zip(rects)) {
                val placed = z.cards.map { s.card(it.id).rank.value to slots.getValue(it.id) }.sortedBy { it.first }
                for ((_, sl) in placed) {
                    cw = sl.width
                    assertTrue("$what: ${z.id} card inside its row", sl.x >= r.left - 0.5f && sl.x + sl.width <= r.right + 0.5f && sl.y >= r.top - 0.5f && sl.y + sl.width * aspect <= r.bottom + 0.5f)
                }
                // In rank order, each a step to the right of the one before, every index showing.
                placed.zipWithNext().forEach { (p, q) ->
                    assertTrue("$what: ${z.id} rank order", q.second.x > p.second.x && q.second.z > p.second.z)
                    assertTrue("$what: ${z.id} each card shows ${SEVENS_STEP}", (q.second.x - p.second.x) / (q.first - p.first) >= SEVENS_STEP * p.second.width - 0.5f)
                }
            }
            // Rows apart, or (when the height is short) each lower row overlapping the one above it by at most 45%.
            rects.forEachIndexed { k, p -> rects.drop(k + 1).forEach { q -> assertTrue("$what: rows apart", !p.overlaps(q) || (q.top - p.top) >= p.height * 0.55f - 0.5f) } }
            for (r in rects) for ((pid, seat) in a.seats) assertTrue("$what: row clear of $pid's seat", !r.overlaps(seat))
            val pot = a.extra.getValue("pot")
            for (r in rects) assertTrue("$what: pot line clear of the rows", !pot.overlaps(r))
            if (seated) {
                val handTop = s.handOf("me")!!.cards.minOfOrNull { slots.getValue(it.id).y } ?: a.hand.top
                for (r in rects) assertTrue("$what: rows above my hand (${r.bottom} > $handTop)", r.bottom <= handTop + 1)
            }
            if (cw == 0f) cw = rects.first().height / aspect
            val dp = cw / d
            assertTrue("$what: row cards $dp dp", dp >= 30f)
            val layout = (if (rects[1].top == rects[0].top) "2 x 2" else "4 rows") + if (rects.zipWithNext().any { (p, q) -> q.top > p.top && q.top < p.bottom }) " overlapping" else ""
            report.append("$what: $layout, row cards ${"%.0f".format(dp)} dp, rows ${"%.0f".format((rects.maxOf { it.right } - rects.minOf { it.left }) / d)} x ${"%.0f".format((rects.maxOf { it.bottom } - rects.minOf { it.top }) / d)} dp\n")
        } catch (e: AssertionError) { failed += e.message.orEmpty() }
        println(report)
        assertTrue(failed.joinToString("\n"), failed.isEmpty())
    }

    private fun Rect.overlaps(o: Rect) = left < o.right - 0.5f && o.left < right - 0.5f && top < o.bottom - 0.5f && o.top < bottom - 0.5f
}
