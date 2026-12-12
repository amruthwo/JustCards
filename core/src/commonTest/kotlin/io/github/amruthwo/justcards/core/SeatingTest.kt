// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals

class SeatingTest {
    private fun p(id: String) = Player(id, id.uppercase())
    private val h = p("host"); private val a = p("a"); private val b = p("b"); private val c = p("c"); private val d = p("d")
    private val since = mapOf("host" to 0L, "a" to 1L, "b" to 2L, "c" to 3L)
    private fun ids(x: Pair<List<Player>, List<Player>>) = x.first.map { it.id } to x.second.map { it.id }

    @Test
    fun freeSeatsAreFilledFromTheQueue() {
        assertEquals(listOf("host", "a", "d") to emptyList<String>(), ids(Seating.next(listOf(h, a), listOf(d), 4, Rotation.STAY, since)))
    }

    @Test
    fun keepSeatsMakesNobodyLeave() {
        assertEquals(listOf("host", "a", "b") to listOf("d"), ids(Seating.next(listOf(h, a, b), listOf(d), 3, Rotation.STAY, since, pinned = setOf("host"))))
    }

    @Test
    fun losersMakeWayLongestSeatedFirst() {
        val r = Seating.next(listOf(h, a, b, c), listOf(d), 4, Rotation.LOSERS, since, winners = listOf("a"), pinned = setOf("host"))
        assertEquals(listOf("host", "a", "c", "d") to listOf("b"), ids(r))
    }

    @Test
    fun longestSeatedMakesWayButNotThePinnedHost() {
        val r = Seating.next(listOf(h, a, b, c), listOf(d), 4, Rotation.LONGEST, since, pinned = setOf("host"))
        assertEquals(listOf("host", "b", "c", "d") to listOf("a"), ids(r))
    }

    @Test
    fun fewerSeatsSendTheExtraToTheQueue() {
        val r = Seating.next(listOf(h, a, b, c), emptyList(), 2, Rotation.STAY, since, pinned = setOf("host"))
        assertEquals(listOf("host", "a") to listOf("b", "c"), ids(r))
    }

    @Test
    fun renamingIdsFollowsHandsTurnsScoresAndGameValues() {
        var s = Blackjack.setup(1, listOf(h, a))
        s = (Engine.apply(s, Action.Choose("a", "bet", "10")) as Outcome.Applied).state
        val r = Seating.renameIds(s, mapOf("host" to "wold", "a" to "host"))
        assertEquals(listOf("wold", "host"), r.players.map { it.id })
        assertEquals("host", r.zone(GameState.handId("host"))!!.owner)
        assertEquals(s.handOf("host")!!.cards, r.handOf("wold")!!.cards)
        assertEquals("10", r.vars["bet:host"])
        assertEquals(setOf("wold", "host"), r.scores.keys)
        // The renamed game keeps playing.
        val next = Engine.apply(r, Action.Choose("wold", "bet", "5"))
        assertEquals(true, next is Outcome.Applied)
    }
}
