// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import io.github.amruthwo.justcards.core.Golf
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.TeeTime
import io.github.amruthwo.justcards.ui.Design
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/** Golf fits phones and tablets, upright and sideways, seated or as the table: every grid on screen, no grid cards overlapping. */
class GolfLayoutTest {
    companion object {
        @BeforeClass @JvmStatic fun design() {
            val dir = listOf(File("assets/design"), File("src/main/assets/design"), File("../design")).first { File(it, "cards.json").exists() }
            Design.loadFrom(File(dir, "cards.json").readText(), File(dir, "themes.json").readText())
        }
    }

    private val screens = listOf(Triple(412f, 860f, 2.625f), Triple(915f, 412f, 2.625f), Triple(360f, 600f, 2f), Triple(1280f, 800f, 2f), Triple(1920f, 1080f, 1f))

    @Test fun gridsFit() {
        val aspect = Design.tokens.layout.cardAspect
        for (game in listOf(Golf, TeeTime)) for (n in 2..6) for ((wDp, hDp, d) in screens) for (seated in listOf(true, false)) {
            val ps = (1..n).map { Player("p$it", "P$it") }
            val s = game.setup(1, ps)
            val me = if (seated) "p1" else "screen"
            val (slots, areas) = TableLayout(wDp * d, hDp * d, d, me).layout(s, emptySet(), game.view(s, me))
            val what = "${game.id}, $n players, ${wDp}x$hDp, ${if (seated) "seated" else "table"}"
            for (p in ps) for (c in s.zone("grid:${p.id}")!!.cards) {
                val sl = slots[c.id]!!
                assertTrue("$what: card off screen at $sl", sl.x >= -1 && sl.y >= -1 && sl.x + sl.width <= wDp * d + 1 && sl.y + sl.width * aspect <= hDp * d + 1)
            }
            val grids = ps.mapNotNull { areas.extra["grid:${it.id}"] }
            for (a in grids) for (b in grids) if (a !== b) assertTrue("$what: grids overlap", !a.overlaps(b))
            if (seated) {
                val g = areas.extra["grid:p1"]!!
                assertTrue("$what: your grid overlaps the piles", !g.overlaps(areas.deck) && !g.overlaps(areas.discard) && !g.overlaps(areas.hand))
                assertTrue("$what: your cards are small (${g.width / 3 / d}dp)", g.width / 3 / d >= 44f)
            }
        }
    }
}
