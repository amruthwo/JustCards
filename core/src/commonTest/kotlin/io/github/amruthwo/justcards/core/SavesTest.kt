// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SavesTest {
    private fun sample(): SaveFile {
        val start = fresh(11)
        val actions = listOf(
            Action.Deal("a", GameState.DECK, listOf(GameState.handId("a"), GameState.handId("b")), 7),
            Action.Draw("b", GameState.DECK, GameState.DISCARD),
            Action.Sort("a", GameState.handId("a"), SortMode.SUIT),
            Action.Shuffle("a", GameState.DECK),
        )
        return SaveFile(savedAt = 1_797_000_000_000, start = start, actions = actions, snapshot = Engine.replay(start, actions))
    }

    @Test
    fun roundTrip() {
        val save = sample()
        assertEquals(save, Saves.decode(Saves.encode(save)))
    }

    @Test
    fun damagedSaveIsRefused() {
        val save = sample()
        val tampered = save.copy(snapshot = save.snapshot.copy(seq = 99))
        assertFailsWith<IllegalArgumentException> { Saves.decode(Saves.encode(tampered)) }
        assertFailsWith<IllegalArgumentException> { Saves.decode("{\"hello\":1}") }
        assertFailsWith<IllegalArgumentException> { Saves.decode("not json") }
    }

    @Test
    fun newerFormatIsRefused() {
        val text = Saves.encode(sample().copy(format = SAVE_FORMAT_VERSION + 1))
        assertFailsWith<IllegalArgumentException> { Saves.decode(text) }
    }
}
