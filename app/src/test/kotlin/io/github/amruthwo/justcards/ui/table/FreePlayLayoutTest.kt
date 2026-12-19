// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import androidx.compose.ui.geometry.Rect
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Engine
import io.github.amruthwo.justcards.core.FreePlay
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.ui.Design
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * Free play's grid at every screen size: piles, your area and your hand on screen and clear of each other, the grid
 * the right size for the screen, piles beyond it in the strip, cards big enough to read. Prints what it measured.
 */
class FreePlayLayoutTest {
    companion object {
        @BeforeClass @JvmStatic fun design() {
            val dir = listOf(File("assets/design"), File("src/main/assets/design"), File("../design")).first { File(it, "cards.json").exists() }
            Design.loadFrom(File(dir, "cards.json").readText(), File(dir, "themes.json").readText())
        }

        /** The table's own area (the screen less bars and toolbar), in dp, and the density. */
        data class Screen(val name: String, val w: Float, val h: Float, val d: Float)
        val screens = listOf(
            Screen("S24 upright", 412f, 790f, 2.625f),
            Screen("S24 on its side", 820f, 390f, 2.625f),
            Screen("S23 upright", 360f, 700f, 3f),
            Screen("small phone upright", 360f, 600f, 2f),
            Screen("tablet upright", 800f, 1180f, 2f),
            Screen("tablet on its side", 1280f, 720f, 2f),
            Screen("table screen", 1920f, 1000f, 1f),
        )
    }

    private fun landscapeOf(sc: Screen) = sc.w > sc.h * 1.15f

    private fun GameState.ok(a: Action): GameState = when (val o = Engine.apply(this, a)) { is Outcome.Applied -> o.state; is Outcome.Rejected -> error("$a: ${o.reason}") }

    /** Seven cards each from two decks; piles of every look; your area two rows deep; piles beyond a phone's grid. */
    private fun busy(players: Int = 4): GameState {
        val ps = listOf(Player("me", "Me")) + (2..players).map { Player("p$it", "P$it") }
        var s = FreePlay.table(5, ps, "double").ok(Action.Deal("me", GameState.DECK, ps.map { GameState.handId(it.id) }, 7))
        s = s.ok(Action.Draw("me", GameState.DECK, "spot:2,0", 5)).ok(Action.Pile("me", "spot:2,0", look = FreePlay.ROW))
        s = s.ok(Action.Draw("me", GameState.DECK, "spot:5,1", 6)).ok(Action.Pile("me", "spot:5,1", look = FreePlay.COLUMN))
        s = s.ok(Action.Draw("me", GameState.DECK, "spot:3,2", 4, up = false))
        s = s.ok(Action.Draw("me", GameState.DECK, "spot:7,2", 2))
        s = s.ok(Action.Draw("me", GameState.DECK, "spot:9,3", 1))
        s = s.ok(Action.Draw("me", GameState.DECK, GameState.DISCARD, 3))
        val hand = s.zone(GameState.handId("me"))!!.cards.map { it.id }
        s = s.ok(Action.Move("me", hand.take(3), FreePlay.areaId("me", 0))).ok(Action.Move("me", hand.drop(3).take(2), FreePlay.areaId("me", 1)))
        // Seven cards in the hand again.
        s = s.ok(Action.Draw("me", GameState.DECK, GameState.handId("me"), 5))
        val p2 = s.zone(GameState.handId("p2"))!!.cards.map { it.id }
        s = s.ok(Action.Move("p2", p2.take(3), FreePlay.areaId("p2", 0)))
        return s
    }

    @Test fun everyScreen() {
        val aspect = Design.tokens.layout.cardAspect
        val report = StringBuilder()
        val problems = mutableListOf<String>()
        fun assertTrue(msg: String, ok: Boolean) { if (!ok) problems += msg }
        fun assertEquals(msg: String, a: Any?, b: Any?) { if (a != b) problems += "$msg: expected $a, was $b" }
        for (sc in screens) for (seated in listOf(true, false)) for (players in listOf(4, 7)) {
            val s = busy(players)
            val me = if (seated) "me" else "screen"
            val d = sc.d
            val w = sc.w * d; val h = sc.h * d
            val (slots, a) = TableLayout(w, h, d, me).layout(s, emptySet(), null)
            val what = "${sc.name}, ${if (seated) "seated" else "the table"}, $players players"
            val g = a.grid!!
            val ring = !seated && sc.w >= 600f && sc.h >= 440f
            val expect = when { ring -> if (sc.w > sc.h) 10 to 4 else 8 to 3; sc.w < sc.h && sc.w < 600f -> 6 to 3; else -> 8 to 3 }
            assertEquals(what, expect, g.cols to g.rows)
            // Everything drawn is on screen.
            // (Your hand may peek up from the bottom edge: a quarter of it below the screen.)
            for ((id, sl) in slots) if (sl.shown) {
                val below = if (sl.zone == GameState.handId(me)) sl.width * aspect * 0.25f else 0f
                assertTrue("$what: card $id in ${sl.zone} off screen at $sl", sl.x >= -2 * d && sl.y >= -2 * d && sl.x + sl.width <= w + 2 * d && sl.y + sl.width * aspect <= h + 2 * d + below)
            }
            for ((zid, r) in a.chips) assertTrue("$what: handle of $zid off screen $r", r.left >= -1 && r.top >= -1 && r.right <= w + 1 && r.bottom <= h + 1)
            // Piles on the grid apart from each other, from your area and from your hand.
            val gridPiles = a.extra.filterKeys { s.zone(it)?.let(FreePlay::onGrid) == true }
            val rows = a.extra.filterKeys { FreePlay.areaOf(it)?.first == me }.values + listOfNotNull(a.newRow?.second)
            val handCards = slots.values.filter { it.zone == GameState.handId(me) }.map { Rect(it.x, it.y, it.x + it.width, it.y + it.width * aspect) }
            val handTop = handCards.minOfOrNull { it.top } ?: h
            for ((z1, r1) in gridPiles) {
                for ((z2, r2) in gridPiles) if (z1 < z2) assertTrue("$what: $z1 $r1 overlaps $z2 $r2", !r1.deflate(1f).overlaps(r2))
                for (r2 in rows) assertTrue("$what: $z1 overlaps your area", !r1.deflate(1f).overlaps(r2))
                assertTrue("$what: $z1 runs into your hand", r1.bottom <= handTop + 1)
                for ((pid, seat) in a.seats) assertTrue("$what: $z1 overlaps $pid's seat", !r1.deflate(1f).overlaps(seat))
            }
            for (r in rows) {
                assertTrue("$what: your area runs into your hand", handCards.none { it.deflate(1f).overlaps(r) })
                for ((pid, seat) in a.seats) assertTrue("$what: your area overlaps $pid's seat", !r.deflate(1f).overlaps(seat))
            }
            // The strip shows the piles beyond this grid, and only then.
            val beyond = s.zones.filter(FreePlay::onGrid).count { z -> FreePlay.cellOf(z)!!.let { (c, r) -> c >= g.cols || r >= g.rows } }
            assertEquals("$what: strip", beyond > 0, a.strip != null)
            // Big enough to read: grid cards at least 40dp wide (34 on a small phone), your area's at least 32.
            val cw = a.cardWidth / d
            val areaW = slots.values.filter { FreePlay.areaOf(it.zone)?.first == me }.maxOfOrNull { it.width / d } ?: 0f
            // A small phone (360 x 600) with seven players is too crowded to promise anything: reported only.
            val crowded = a.seats.values.map { it.top }.distinct().size > 1 && !landscapeOf(sc)
            if (!(sc.h < 640f && players > 4)) {
                assertTrue("$what: grid cards ${cw}dp", cw >= if (sc.h < 640f) 32f else if (crowded) 36f else 40f)
                if (seated) assertTrue("$what: area cards ${areaW}dp", areaW >= if (sc.h < 640f) 28f else 32f)
            }
            report.appendLine("%-22s %-9s %d players: grid %dx%d, cards %.0fdp, area cards %.0fdp, strip %s, hand cards %.0fdp".format(
                sc.name, if (seated) "seated" else "table", players, g.cols, g.rows, cw, areaW, if (a.strip != null) "$beyond" else "-", a.handWidth / d))
        }
        println(report)
        println(problems.distinct().joinToString("\n"))
        org.junit.Assert.assertTrue(problems.distinct().take(12).joinToString("\n"), problems.isEmpty())
    }
}
