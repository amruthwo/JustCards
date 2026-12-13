// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ProtocolTest {
    @Test
    fun clientMessagesRoundTrip() {
        val msgs = listOf(
            ClientMessage.Hello(PROTOCOL_VERSION, "abc", "Sam"),
            ClientMessage.Act(3, Action.Move("p1", listOf(4, 5), GameState.TABLE)),
            ClientMessage.Act(4, Action.Sort("p1", "hand:p1", SortMode.RANK)),
            ClientMessage.Ping(12.5),
        )
        for (m in msgs) assertEquals(m, Wire.decodeClient(Wire.encode(m)))
    }

    @Test
    fun serverMessagesRoundTrip() {
        val view = Views.of(fresh(), "a")
        val msgs = listOf(
            ServerMessage.Welcome(PROTOCOL_VERSION, "a", view),
            ServerMessage.View(view),
            ServerMessage.Rejected(3, Reasons.notYourHand),
            ServerMessage.Pong(1.0),
            ServerMessage.Error("protocol", "Update needed"),
        )
        for (m in msgs) assertEquals(m, Wire.decodeServer(Wire.encode(m)))
    }

    /** The exact JSON the TypeScript client relies on (web/src/protocol.ts). Change both together. */
    @Test
    fun jsonShapeIsStable() {
        // Card faces: sent only for cards that have one.
        kotlin.test.assertEquals("""{"up":true,"id":3,"rank":"X","face":"tarot/major-16"}""",
            Wire.json.encodeToString(CardView.serializer(), CardView(true, 3, Rank.SPECIAL, null, null, "tarot/major-16")).replace(",\"red\":null", ""))
        kotlin.test.assertTrue("face" !in Wire.json.encodeToString(CardView.serializer(), CardView(true, 1, Rank.ACE, Suit.SPADES, false)))
        // Direction of play: absent unless counter-clockwise, so older pages see nothing new.
        val v = PlayerView(1, "p1", emptyList(), emptyList())
        kotlin.test.assertTrue("ccw" !in Wire.encode(ServerMessage.View(v)))
        kotlin.test.assertTrue(""""ccw":true""" in Wire.encode(ServerMessage.View(v.copy(ccw = true))))
        assertEquals(
            """{"t":"act","id":7,"action":{"type":"move","by":"p1","cards":[3],"to":"table"}}""",
            Wire.encode(ClientMessage.Act(7, Action.Move("p1", listOf(3), "table"))),
        )
        assertEquals(
            """{"t":"hello","protocol":1,"client":"c","name":"Sam","emoji":"🙂"}""",
            Wire.encode(ClientMessage.Hello(1, "c", "Sam")),
        )
        val card = Wire.json.encodeToString(CardView.serializer(), CardView(true, 4, Rank.TEN, Suit.HEARTS, true))
        assertEquals("""{"up":true,"id":4,"rank":"10","suit":"H","red":true}""", card)
        assertEquals("""{"up":false}""", Wire.json.encodeToString(CardView.serializer(), CardView(false)))
    }

    @Test
    fun unknownFieldsAreIgnored() {
        val m = Wire.decodeClient("""{"t":"ping","ts":1.0,"extra":"future"}""")
        assertIs<ClientMessage.Ping>(m)
        assertTrue(Wire.encode(ServerMessage.Pong(1.0)).startsWith("""{"t":"pong""""))
    }
}
