// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Solo play on the website: the in-browser table (LocalTable) plays a game against computers and keeps it. */
class LocalTableTest {
    private val me = """{"id":"me","name":"Ann","emoji":"🙂"}"""

    @Test
    fun playsAgainstComputersAndKeepsTheTable() {
        val t = LocalTable(me)
        assertTrue("\"klondike\"" !in t.games(), "solitaires wait for the web layout")
        t.start("crazy-eights", 7.0)
        assertEquals("crazy-eights", t.gameId)
        var steps = 0
        while (t.botDelay() >= 0 && steps < 20) { assertTrue(t.botStep()); steps++ }
        val v = Wire.json.decodeFromString(PlayerView.serializer(), t.view())
        assertEquals("me", v.game!!.turn)
        assertNotNull(t.act("""{"type":"draw","by":"someone-else","from":"deck","to":"hand:me"}"""))
        assertNull(t.act("""{"type":"draw","by":"me","from":"deck","to":"hand:me"}"""))
        val saved = t.save()
        val again = LocalTable(me)
        assertTrue(again.load(saved))
        assertEquals(Wire.json.decodeFromString(PlayerView.serializer(), t.view()).zones, Wire.json.decodeFromString(PlayerView.serializer(), again.view()).zones)
        assertFalse(LocalTable("""{"id":"other","name":"Bo"}""").load(saved), "someone else's table isn't loaded")
    }
}
