// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Nudges (a reminder that it's your turn) and choosing how many computer players sit at the table. */
class NudgesTest {
    private val ann = Player("ann", "Ann"); private val bob = Player("bob", "Bob"); private val cpu = Player("${Bots.PREFIX}1", "Chip")

    @Test fun onlyWhoeverIsToPlayCanBeNudged() {
        // Two people, so it's always one of them.
        val s = CrazyEights.setup(3, listOf(ann, bob))
        val turn = s.turn!!
        val other = if (turn == "ann") "bob" else "ann"
        assertNull(Nudges.check(s, other, turn))
        assertEquals("yourself", Nudges.check(s, turn, turn)?.code)
        assertEquals("not_their_turn", Nudges.check(s, turn, other)?.code)
        assertNotNull(Nudges.check(s, "stranger", turn))
    }

    @Test fun computersAreNeverNudged() {
        // Find a deal where the computer starts.
        val s = (1L..50L).map { CrazyEights.setup(it, listOf(cpu, ann, bob)) }.first { it.turn == cpu.id }
        assertEquals("computer", Nudges.check(s, "ann", cpu.id)?.code)
    }

    @Test fun nudgesWaitTenSecondsBetweenTheSamePair() {
        val l = Nudges.Limiter()
        assertTrue(l.take("ann", "bob", 1_000))
        assertFalse(l.take("ann", "bob", 5_000))
        assertTrue(l.take("cat", "bob", 5_000)) // someone else may
        assertTrue(l.take("ann", "bob", 11_000))
    }

    @Test fun tableSizesRunFromThePeopleToTheMostSeats() {
        assertEquals(2..7, Bots.sizes(CrazyEights, 1))
        assertEquals(3..7, Bots.sizes(CrazyEights, 3))
        assertTrue(Bots.sizes(CrazyEights, 7).isEmpty())
        assertTrue(Bots.sizes(Klondike, 1).isEmpty()) // no computers in solitaire
        // Five seats asked for, one person: four computers.
        assertEquals(5, Bots.fill(CrazyEights, listOf(ann), 5).size)
        assertEquals(4, Bots.needed(CrazyEights, 1, 5))
        // Never fewer than the game's own fill, never more than it seats.
        assertEquals(CrazyEights.fillTo, Bots.fill(CrazyEights, listOf(ann), 0).size)
        assertEquals(7, Bots.fill(CrazyEights, listOf(ann), 99).size)
    }
}
