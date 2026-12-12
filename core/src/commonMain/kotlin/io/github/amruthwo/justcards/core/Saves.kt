// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlinx.serialization.Serializable

/**
 * A saved game: where it started, every action since, and the resulting state. Loading replays the actions and
 * checks they give [snapshot], so a damaged or hand-edited save is caught instead of producing a different game.
 */
@Serializable
data class SaveFile(
    val format: Int = SAVE_FORMAT_VERSION,
    val app: String = "justcards",
    val savedAt: Long,
    val rules: String = "freestyle",
    val start: GameState,
    val actions: List<Action>,
    val snapshot: GameState,
)

object Saves {
    fun encode(save: SaveFile): String = Wire.json.encodeToString(SaveFile.serializer(), save)

    /** Reads a save. Throws [IllegalArgumentException] if it isn't one, is from a newer version, or doesn't replay. */
    fun decode(text: String, rules: Rules = FreestyleRules): SaveFile {
        val save = runCatching { Wire.json.decodeFromString(SaveFile.serializer(), text) }
            .getOrElse { throw IllegalArgumentException("not a Just Cards save", it) }
        require(save.app == "justcards") { "not a Just Cards save" }
        require(save.format <= SAVE_FORMAT_VERSION) { "saved by a newer version of Just Cards" }
        val replayed = runCatching { Engine.replay(save.start, save.actions, rules) }
            .getOrElse { throw IllegalArgumentException("save is damaged", it) }
        require(replayed == save.snapshot) { "save is damaged" }
        return save
    }
}
