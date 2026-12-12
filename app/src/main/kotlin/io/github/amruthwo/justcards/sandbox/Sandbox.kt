// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.sandbox

import android.content.Context
import android.util.Log
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Engine
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.SaveFile
import io.github.amruthwo.justcards.core.Saves
import io.github.amruthwo.justcards.core.Summary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** The table as the host holds it, plus what changed last (drives animation and guests' updates). */
data class Table(val state: GameState, val last: Summary? = null)

/**
 * The free-play table: the host's game, shared by the host's own screen and every guest connected through the
 * server. All changes go through [act], one at a time; the game is saved after each change and restored on launch.
 */
object Sandbox {
    const val HOST = "host"
    private const val TAG = "Sandbox"

    private lateinit var file: File
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var start: GameState
    private val actions = mutableListOf<Action>()
    private val _table = MutableStateFlow(Table(GameState.freestyle(0, emptyList())))
    val table: StateFlow<Table> = _table.asStateFlow()

    fun init(c: Context) {
        file = File(c.filesDir, "sandbox.json")
        val restored = runCatching { if (file.exists()) Saves.decode(file.readText()) else null }
            .onFailure { Log.w(TAG, "Saved table unreadable, starting fresh", it) }.getOrNull()
        if (restored != null) {
            start = restored.start
            actions += restored.actions
            _table.value = Table(restored.snapshot)
        } else newTable()
    }

    private fun hostPlayer() = Player(HOST, Settings.name.value.ifBlank { "Host" }, "🃏", 0)

    /** Starts over with a freshly shuffled deck, keeping everyone who is seated. */
    @Synchronized
    fun newTable(seed: Long = System.nanoTime()) {
        val seated = if (::start.isInitialized) _table.value.state.players else emptyList()
        val players = listOf(hostPlayer()) + seated.filter { it.id != HOST }
        start = GameState.freestyle(seed, players)
        actions.clear()
        _table.value = Table(start)
        save()
    }

    @Synchronized
    fun act(action: Action): Outcome {
        val o = Engine.apply(_table.value.state, action)
        if (o is Outcome.Applied) {
            actions += action
            _table.value = Table(o.state, o.summary)
            save()
        }
        return o
    }

    /** Seats a guest, or renames them if they already have a seat under another name. Returns their player id. */
    @Synchronized
    fun seat(id: String, name: String, emoji: String): String {
        val s = _table.value.state
        val existing = s.players.firstOrNull { it.id == id }
        if (existing == null) {
            val color = (s.players.maxOfOrNull { it.color } ?: 0) + 1
            act(Action.Join(HOST, Player(id, name, emoji, color)))
        } else if (existing.name != name || existing.emoji != emoji) {
            act(Action.Rename(HOST, id, name, emoji))
        }
        return id
    }

    /** Renames the host's own seat after a name change in settings. */
    fun renameHost(name: String) {
        val n = name.ifBlank { "Host" }
        if (_table.value.state.players.firstOrNull { it.id == HOST }?.name != n) act(Action.Rename(HOST, HOST, n, "🃏"))
    }

    private fun save() {
        val save = SaveFile(savedAt = System.currentTimeMillis(), start = start, actions = actions.toList(), snapshot = _table.value.state)
        io.launch {
            synchronized(file) {
                val tmp = File(file.path + ".tmp")
                tmp.writeText(Saves.encode(save))
                tmp.renameTo(file)
            }
        }
    }
}
