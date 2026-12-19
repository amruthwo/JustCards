// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StoreTest {
    /** Every card any deck can make, as Card.toString writes it, and by its face (a tarot knight has a suit too). */
    private val known: Set<String> =
        (Decks.standard(jokers = 2) + TarotDeck.cards() + SwitchDeck.cards() + TeeDeck.cards()).flatMap { listOfNotNull(it.toString(), it.face) }.toSet()

    @Test
    fun everyGameHasAVersionAndACoverOfRealCards() {
        for (g in Games.all) {
            assertTrue(g.id in Store.since, "${g.id} has no version in Store.since")
            val cover = Store.cover(g.id)
            assertEquals(3, cover.size, "${g.id}: three cover cards")
            for (c in cover) assertTrue(c in known, "${g.id}: no deck has the card $c")
        }
        assertTrue(Store.since.keys.all { id -> Games.all.any { it.id == id } }, "Store.since names a game that isn't built in")
    }

    @Test
    fun newestAreTheGamesOfTheLatestVersion() {
        assertEquals("0.5.0", Store.newestVersion)
        assertEquals(listOf("bridge", "golf", "tee-time"), Store.newest().map { it.id }.sorted())
    }

    @Test
    fun entriesMarkSoloGames() {
        val e = Store.entries(setOf("golf"))
        assertEquals(Games.all.size, e.size)
        assertTrue(e.first { it.id == "golf" }.solo)
        assertTrue(!e.first { it.id == "bridge" }.solo)
    }
}
