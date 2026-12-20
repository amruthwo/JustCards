// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import androidx.compose.ui.geometry.Rect
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Engine
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.Views
import io.github.amruthwo.justcards.core.pack.PackPairsGame
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackWriter
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import io.github.amruthwo.justcards.core.pack.Packs
import io.github.amruthwo.justcards.ui.Design
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * The pyramid (pairs@1) at every screen size: every card on screen, the rows overlapping by half a card and the cards
 * of a row side by side, the piles clear of the pyramid, and cards big enough to read. Prints what it measured.
 * Mirrors tools/webtest/pyramid.py.
 */
class PyramidLayoutTest {
    companion object {
        lateinit var pairs: PackPairsGame

        @BeforeClass @JvmStatic fun design() {
            val dir = listOf(File("assets/design"), File("src/main/assets/design"), File("../design")).first { File(it, "cards.json").exists() }
            Design.loadFrom(File(dir, "cards.json").readText(), File(dir, "themes.json").readText())
            // The pack as the gallery has it, so the layout finds its game by id as on a phone.
            val manifest = JsonObject(PackWriter.manifest("tester.pyramid", "Pyramid", players = 1..1) + mapOf(
                "format" to JsonPrimitive("1.4"), "requires" to JsonArray(listOf(JsonPrimitive("rules:pairs@1")))))
            val gameJson = """{"mode":"rules","template":"pairs@1","decks":[{"deck":"builtin:standard"}],"parts":{"sum":13,"stock":{"passes":3}}}"""
            val pack = (PackReader.read(PackWriter.entries(manifest, mapOf("game.json" to gameJson.encodeToByteArray()))) as PackResult.Ok).pack
            Packs.register(pack)
            pairs = Packs.game(pack.key) as PackPairsGame
        }

        @AfterClass @JvmStatic fun done() = Packs.clear()
    }

    private fun GameState.ok(a: Action): GameState = when (val o = Engine.apply(this, a, pairs)) { is Outcome.Applied -> o.state; is Outcome.Rejected -> error("$a: ${o.reason}") }

    /** A fresh deal, or one played on a while (cards taken off, the waste grown). */
    private fun table(moment: String): GameState {
        var s = pairs.setup(5, listOf(Player("me", "Me")))
        if (moment == "played") repeat(30) {
            val m = pairs.hint(s, "me")!!.cards
            if (!s.over) s = s.ok(if (m.isNotEmpty()) Action.Move("me", m, PackPairsGame.OUT) else Action.Choose("me", "turn"))
        }
        return s
    }

    @Test fun everyScreen() {
        val report = StringBuilder()
        val aspect = Design.tokens.layout.cardAspect
        for (sc in BlanksLayoutTest.screens) for (moment in listOf("fresh", "played")) {
            val s = table(moment)
            val d = sc.d; val w = sc.w * d; val h = sc.h * d
            val view = Views.of(s, "me", game = pairs).game!!
            val (slots, a) = TableLayout(w, h, d, "me").layout(s, emptySet(), view)
            val what = "${sc.name}, $moment"
            val cw = a.cardWidth
            val ch = cw * aspect
            // Every card of the pyramid, stock, waste and the cards taken off is placed, and on screen.
            val all = listOf(PackPairsGame.PYRAMID, GameState.DECK, GameState.DISCARD, PackPairsGame.OUT).flatMap { s.zone(it)!!.cards }.map { it.id }
            assertEquals("$what: every card placed", all.toSet(), all.filter { it in slots }.toSet())
            for (id in all) {
                val sl = slots.getValue(id)
                assertTrue("$what: card $id on screen", sl.x >= -2f && sl.x + sl.width <= w + 2f && sl.y >= -2f && sl.y + ch <= h + 2f)
            }
            // Rows: half a card apart; in a row, side by side with a gap.
            val grid = pairs.grid(s)
            val left = s.zone(PackPairsGame.PYRAMID)!!.cards.map { it.id }.toSet()
            var i = 0
            val rowY = mutableMapOf<Int, Float>()
            for (r in 0 until 7) {
                val row = (0..r).map { grid[i++] }
                val placed = row.filter { it in left }.map { slots.getValue(it) }
                placed.forEach { sl -> rowY[r]?.let { assertEquals("$what: row $r level", it, sl.y, 0.5f) } ?: run { rowY[r] = sl.y } }
                placed.zipWithNext().forEach { (p, q) -> assertTrue("$what: row $r cards apart", p.x + p.width < q.x) }
            }
            rowY.keys.sorted().zipWithNext().forEach { (r1, r2) -> assertEquals("$what: rows $r1 and $r2", (r2 - r1) * PYRAMID_STEP * ch, rowY[r2]!! - rowY[r1]!!, 0.5f) }
            // The piles stay clear of the pyramid and of each other.
            val piles = listOf(a.deck, a.discard, a.piles.getValue(PackPairsGame.OUT))
            for (p in piles) assertTrue("$what: pile clear of the pyramid", !p.overlaps(a.table))
            piles.forEachIndexed { k, p -> piles.drop(k + 1).forEach { q -> assertTrue("$what: piles apart", !p.overlaps(q)) } }
            // Readable: at least 40dp wide; and in landscape the side layout's cards fill the height.
            val dp = cw / d
            assertTrue("$what: cards $dp dp wide", dp >= 40f)
            val pyrH = a.table.height
            report.append("$what: cards ${"%.0f".format(dp)} dp, pyramid ${"%.0f".format(a.table.width / d)} x ${"%.0f".format(pyrH / d)} dp of ${sc.w.toInt()} x ${sc.h.toInt()}\n")
        }
        println(report)
    }

    private fun Rect.overlaps(o: Rect) = left < o.right - 0.5f && o.left < right - 0.5f && top < o.bottom - 0.5f && o.top < bottom - 0.5f
}
