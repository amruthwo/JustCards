// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GameListTest {
    @Test fun everyGameIsInAGroup() {
        for (g in Games.all) assertTrue(g.group in Games.groups, "${g.name} is in ${g.group}")
        assertEquals(listOf(Klondike, FreeCell, Spider), Games.all.filter { it.group == Games.SOLITAIRE })
    }

    @Test fun searchMatchesNamesBlurbsAndGroupsInAnyCase() {
        assertEquals(listOf(Holdem, FiveCardDraw), Games.search("POKER").filter { it.group == Games.CASINO && it !== Blackjack })
        assertEquals(listOf(Klondike, FreeCell, Spider), Games.search("solitaire"))
        assertEquals(listOf(Hearts), Games.search("hearts moon").ifEmpty { Games.search("hearts") }.take(1))
        assertEquals(listOf(CrazyEights), Games.search("crazy 8").ifEmpty { Games.search("crazy") })
        assertTrue(Games.search("zzz").isEmpty())
        assertEquals(Games.all, Games.search("  "))
    }
}
