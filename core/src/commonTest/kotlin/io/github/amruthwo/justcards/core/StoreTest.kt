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
            for (c in cover) assertTrue(c in known || Store.coverCard(c)?.text?.isNotBlank() == true, "${g.id}: no deck has the card $c")
        }
        assertTrue(Store.since.keys.all { id -> Games.all.any { it.id == id } }, "Store.since names a game that isn't built in")
    }

    @Test
    fun recentlyAddedIsNewestFirstWithPacksFirstOnADay() {
        // Every version a game came in has a release date.
        for (v in Store.since.values) assertTrue(v in Store.released, "no release date for $v")
        assertEquals("2026-12-19", Store.addedOn("bridge"))
        val built = Games.all.map { it.id to Store.addedOn(it.id) }
        val packs = listOf("yukon" to "2026-12-20", "whist" to "2026-12-20", "say-what" to "2026-12-19", "old" to "2026-12-01")
        val r = Store.recent(packs, built)
        assertEquals(Store.RECENT, r.size)
        assertEquals(listOf("yukon", "whist", "say-what"), r.take(3))
        assertEquals(setOf("golf", "tee-time", "bridge"), r.drop(3).take(3).toSet())
        assertTrue("old" !in r)
    }

    @Test
    fun packsGoOnTheShelfOfTheirTemplate() {
        assertEquals(Games.TRICKS, Store.packGroup("game", listOf("rules:tricks@1")))
        assertEquals(Games.SOLITAIRE, Store.packGroup("game", listOf("rules:pairs@1")))
        assertEquals(Games.PARTY, Store.packGroup("game", listOf("cards:text@1", "rules:blanks@1")))
        assertEquals(Games.FAMILY, Store.packGroup("game", listOf("rules:shedding@1")))
        assertEquals(null, Store.packGroup("game", emptyList()))
        assertEquals(null, Store.packGroup("deck", listOf("cards:text@1")))
    }

    @Test
    fun entriesMarkSoloGames() {
        val e = Store.entries(setOf("golf"))
        assertEquals(Games.all.size, e.size)
        assertTrue(e.first { it.id == "golf" }.solo)
        assertTrue(!e.first { it.id == "bridge" }.solo)
    }

    @Test
    fun gamesAfterTheLibraryStartAreAddOns() {
        // Every built-in game is from 0.5.0 or older (new games are packs); a later one would be an add-on.
        assertTrue(Games.all.none { Store.addOn(it.id) })
        assertEquals(Games.all.size, Store.listed(Games.all, emptySet()).size)
        assertEquals("text/prompt", Store.coverCard("text/prompt:Hello ____.")?.face)
    }
}
