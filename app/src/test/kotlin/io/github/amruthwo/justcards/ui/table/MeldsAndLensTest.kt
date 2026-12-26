// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.ui.LensState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Where a card dropped near melds goes, and where the magnifying glass floats. Mirrors tools/webtest/melds.py. */
class MeldsAndLensTest {
    private fun slot(i: Int, x: Float) = Slot(x, 100f, 50f, 0f, 500f + i, GameState.TABLE, i)

    @Test fun aDropAnywhereOnAMeldFindsIt() {
        // Three queens from x = 0, then a run of four from x = 120; each card shows 15 px of the one before.
        val slots = (0..2).associateWith { slot(it, it * 15f) } + (3..6).associateWith { slot(it, 120f + (it - 3) * 15f) }
        val rects = TableLayout.meldRects((0..6).toList(), slots, listOf(3, 4), 1.4f)
        assertEquals(listOf(Rect(0f, 100f, 80f, 170f), Rect(120f, 100f, 215f, 170f)), rects)
        val none = { _: Int -> false }
        assertEquals(0, TableLayout.meldAt(rects, Offset(5f, 105f), 25f, none))
        assertEquals(1, TableLayout.meldAt(rects, Offset(210f, 165f), 25f, none))
        assertEquals(1, TableLayout.meldAt(rects, Offset(230f, 180f), 25f, none))
        // Between the two: the one the card fits, though the other is nearer.
        assertEquals(0, TableLayout.meldAt(rects, Offset(98f, 130f), 25f, none))
        assertEquals(1, TableLayout.meldAt(rects, Offset(98f, 130f), 25f) { it == 1 })
        assertNull(TableLayout.meldAt(rects, Offset(100f, 260f), 25f) { true })
        assertNull(TableLayout.meldAt(emptyList(), Offset(0f, 0f), 25f) { true })
    }

    private val screens = listOf(412 to 915, 915 to 412, 360 to 640, 640 to 360, 800 to 1280, 1280 to 800)

    @Test fun theLensStaysOnScreenAndClearOfTheFinger() {
        for ((w, h) in screens) for (dp in listOf(1f, 2f, 3.5f)) for (start in listOf(-1, 1)) {
            val screen = Size(w * dp, h * dp)
            for (i in 1..19) for (j in 0..40) {
                val at = Offset(screen.width * i / 20, screen.height * j / 40)
                val r = LensState.place(at, screen, dp, LensState.side(at, screen, dp, start))
                assertTrue("$w x $h at $at: $r", r.left >= -0.5f && r.top >= -0.5f && r.right <= screen.width + 0.5f && r.bottom <= screen.height + 0.5f)
                assertTrue("$w x $h: the finger at $at covers $r", !r.contains(at))
                assertTrue("$w x $h at $at: too small, $r", r.width >= 90 * dp && r.height >= 85 * dp)
                // Wherever it fits, it is above the finger.
                if (at.y > 240 * dp) assertTrue("$w x $h at $at: not above, $r", r.bottom < at.y)
            }
        }
    }

    @Test fun theLensNeverJumps() {
        // Straight up the screen, a dp at a time: the lens moves smoothly, at most a few times as fast as the finger.
        for ((w, h) in screens) for (i in 2..18) {
            val screen = Size(w.toFloat(), h.toFloat())
            val x = w * i / 20f
            val side = LensState.side(Offset(x, h.toFloat()), screen, 1f, if (x > w / 2f) -1 else 1)
            var last = LensState.place(Offset(x, h.toFloat()), screen, 1f, side)
            for (y in h downTo 0) {
                val r = LensState.place(Offset(x, y.toFloat()), screen, 1f, side)
                assertTrue("$w x $h at $x, $y: from $last to $r", (r.center - last.center).getDistance() < 9f)
                last = r
            }
        }
    }

    @Test fun crowdedMeldsFold() {
        val dir = listOf(File("assets/design"), File("src/main/assets/design"), File("../design")).first { File(it, "cards.json").exists() }
        io.github.amruthwo.justcards.ui.Design.loadFrom(File(dir, "cards.json").readText(), File(dir, "themes.json").readText())
        val dp = 2f
        fun card(id: Int, up: Boolean = true) = io.github.amruthwo.justcards.core.Placed(id, up)
        for ((w, h) in listOf(412 to 640, 360 to 460, 700 to 360)) for (people in listOf(2, 5, 10)) for (count in listOf(2, 6, 12, 20, 30)) {
            if (count == 30 && people < 7) continue // more cards than two decks have
            val players = (1..people).map { io.github.amruthwo.justcards.core.Player("p$it", "P$it", "") }
            var s = io.github.amruthwo.justcards.core.LadderRummy.setup(1, players)
            // Sets of three and runs of five, one after the other.
            val sizes = (0 until count).map { if (it % 2 == 0) 3 else 5 }
            val ids = s.cards.keys.sorted().take(sizes.sum())
            s = s.copy(zones = s.zones.map { z -> if (z.id == GameState.TABLE) z.copy(cards = ids.map { card(it) }) else z.copy(cards = z.cards.filter { it.id !in ids }) })
            val vars = mapOf("groups" to sizes.joinToString(","), "labels" to sizes.joinToString(";") { if (it == 3) "10 ×3" else "10–A" })
            val view = io.github.amruthwo.justcards.core.LadderRummy.view(s, "p1").let { it.copy(vars = it.vars + vars) }
            val (slots, areas) = TableLayout(w * dp, h * dp, dp, "p1").layout(s, emptySet(), view)
            val cardW = slots.getValue(ids[0]).width / dp
            // Up to a dozen melds stay readable, even ten people on a small phone.
            if (count <= 12) assertTrue("$w x $h, $people players, $count melds: $cardW dp", cardW >= 28)
            println("melds ${w}x$h, $people players, $count melds: ${cardW.toInt()} dp${if (areas.melds.isEmpty()) "" else ", folded"}")
            if (areas.melds.isNotEmpty()) {
                assertEquals(count, areas.melds.size)
                for (i in areas.melds.indices) for (k in 0 until i) assertTrue("melds $k and $i overlap", !areas.melds[i].deflate(1f).overlaps(areas.melds[k].deflate(1f)))
                // A set shows one card, a run two.
                assertEquals(sizes.sumOf { if (it == 3) 1L else 2L }, ids.count { slots.getValue(it).shown }.toLong())
            } else assertEquals(sizes.sum(), ids.count { slots.getValue(it).shown })
        }
    }
}
