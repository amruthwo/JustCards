// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Engine
import io.github.amruthwo.justcards.core.FreeCell
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Klondike
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.Solitaire
import io.github.amruthwo.justcards.core.Spider
import io.github.amruthwo.justcards.ui.Design
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/** Every solitaire fits the screen on phones and tablets, upright and sideways, with no columns overlapping. */
class SolitaireLayoutTest {
    companion object {
        @BeforeClass @JvmStatic fun design() {
            val dir = listOf(File("assets/design"), File("src/main/assets/design"), File("../design")).first { File(it, "cards.json").exists() }
            Design.loadFrom(File(dir, "cards.json").readText(), File(dir, "themes.json").readText())
        }
    }

    // Width and height in dp, and density: phone upright and sideways, small phone, tablet.
    private val screens = listOf(Triple(412f, 860f, 2.625f), Triple(915f, 360f, 2.625f), Triple(360f, 600f, 2f), Triple(1200f, 1800f, 2f))

    /** A long game: lots of cards in the columns (the stock dealt out, for Spider). */
    private fun crowded(game: Solitaire): GameState {
        var s = game.setup(7, listOf(Player("a", "Ann")))
        if (game === Spider) repeat(5) { (Engine.apply(s, Action.Choose("a", "deal")) as? Outcome.Applied)?.let { s = it.state } }
        return s
    }

    @Test fun solitairesFitTheScreen() {
        for (game in listOf<Solitaire>(Klondike, FreeCell, Spider)) for ((wd, hd, d) in screens) {
            val w = wd * d; val h = hd * d
            val s = crowded(game)
            val (slots, areas) = TableLayout(w, h, d, "a").layout(s, emptySet())
            val where = "${game.name} at ${wd.toInt()}x${hd.toInt()}"
            val onTable = s.zones.filter { it.id in game.columns || it.id in game.topRow }.flatMap { it.cards }.map { it.id }
            assertEquals("$where: every card placed", onTable.toSet(), onTable.filter { it in slots }.toSet())
            val cardH = areas.cardWidth * Design.tokens.layout.cardAspect
            for (id in onTable) {
                val sl = slots.getValue(id)
                assertTrue("$where: card $id inside left/right (${sl.x}, w=$w)", sl.x >= -2f && sl.x + sl.width <= w + 2f)
                assertTrue("$where: card $id inside top/bottom (${sl.y}+$cardH, h=$h)", sl.y >= 0f && sl.y + cardH <= h + 2f)
            }
            // Columns side by side, never overlapping.
            val cols = game.columns.map { areas.piles.getValue(it) }
            cols.zipWithNext().forEach { (a, b) -> assertTrue("$where: columns apart", a.right <= b.left + 0.5f) }
            // Cards big enough to read: at least 30dp wide.
            assertTrue("$where: cards ${areas.cardWidth / d}dp wide", areas.cardWidth / d >= 30f)
        }
    }
}
