// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import org.junit.Assert.assertEquals
import org.junit.Test

/** Moving seats round a table screen to match where people sit (Seats; the same rules as table.ts arrange). */
class SeatsTest {
    private val order = listOf("ann", "bob", "cat", "dan")

    @Test fun noPlacesKeepsTurnOrder() = assertEquals(order, Seats.arrange(order, emptyMap()))

    @Test fun swappingTwoLeavesTheOthersWhereTheyAre() {
        val p = Seats.swap(order, emptyMap(), "ann", "cat")
        assertEquals(listOf("cat", "bob", "ann", "dan"), Seats.arrange(order, p))
        // And again: dan and cat change round, ann and bob stay.
        assertEquals(listOf("dan", "bob", "ann", "cat"), Seats.arrange(order, Seats.swap(order, p, "dan", "cat")))
    }

    @Test fun someoneNewTakesAFreePlaceAndSomeoneGoneLeavesNoGap() {
        val p = Seats.swap(order, emptyMap(), "ann", "dan") // dan 0, bob 1, cat 2, ann 3
        assertEquals(listOf("dan", "bob", "cat", "ann", "eve"), Seats.arrange(order + "eve", p))
        assertEquals(listOf("dan", "cat", "ann"), Seats.arrange(listOf("ann", "cat", "dan"), p))
    }
}
