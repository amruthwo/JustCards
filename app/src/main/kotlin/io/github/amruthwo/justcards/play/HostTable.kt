// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.play

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Engine
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.Reason
import io.github.amruthwo.justcards.core.SaveFile
import io.github.amruthwo.justcards.core.Saves
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * The host's game: the one true table, shared by the host's own screen and every guest connected through the
 * server. All changes go through [act], one at a time; the game is saved after each change and restored on launch,
 * so a host that crashes or is killed comes back to the same table ("pause and save").
 */
object HostTable {
    const val HOST = "host"
    private const val TAG = "HostTable"
    val pausedReason = Reason("paused", "The game is paused.")

    private lateinit var file: File
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var start: GameState
    private val actions = mutableListOf<Action>()
    private val _table = MutableStateFlow(Table(GameState.freestyle(0, emptyList())))
    val table: StateFlow<Table> = _table.asStateFlow()
    private val _paused = MutableStateFlow(false)
    /** While paused, players' moves are refused; seating and renaming still work. */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    fun init(c: Context) {
        file = File(c.filesDir, "sandbox.json") // name kept from Phase 1 so saved tables survive the update
        val restored = runCatching { if (file.exists()) Saves.decode(file.readText()) else null }
            .onFailure { Log.w(TAG, "Saved table unreadable, starting fresh", it) }.getOrNull()
        if (restored != null) {
            start = restored.start
            actions += restored.actions
            _table.value = Table(restored.snapshot)
        } else newTable()
    }

    fun hostPlayer() = Player(HOST, Settings.name.value.ifBlank { "Host" }, Settings.emoji.value, Settings.color.value)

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

    fun setPaused(v: Boolean) { _paused.value = v }

    @Synchronized
    fun act(action: Action): Outcome {
        val admin = action is Action.Join || action is Action.Leave || action is Action.Rename
        if (_paused.value && !admin) return Outcome.Rejected(pausedReason)
        val o = Engine.apply(_table.value.state, action)
        if (o is Outcome.Applied) {
            actions += action
            _table.value = Table(o.state, o.summary)
            save()
        }
        return o
    }

    /** Seats a guest, or updates their name and emoji if they changed. Returns their player id. */
    @Synchronized
    fun seat(id: String, name: String, emoji: String, color: Int): String {
        val s = _table.value.state
        val existing = s.players.firstOrNull { it.id == id }
        if (existing == null) {
            // A guest who didn't pick a colour gets the next one round the table.
            val c = if (color > 0) color else (s.players.size % 9) + 1
            act(Action.Join(HOST, Player(id, name, emoji, c)))
        } else if (existing.name != name || existing.emoji != emoji) {
            act(Action.Rename(HOST, id, name, emoji))
        }
        return id
    }

    /** Brings the host's own seat in line with the profile after a change in settings. */
    fun updateHost() {
        val me = hostPlayer()
        val p = _table.value.state.players.firstOrNull { it.id == HOST }
        if (p != null && (p.name != me.name || p.emoji != me.emoji)) act(Action.Rename(HOST, HOST, me.name, me.emoji))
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

/** The host's own seat at [HostTable], as the table screen sees it. */
class LocalTable(override val online: StateFlow<Set<String>>) : TableSource {
    private val main = Handler(Looper.getMainLooper())
    override val me = HostTable.HOST
    override val isHost = true
    override val table = HostTable.table
    override val paused = HostTable.paused
    override val link: StateFlow<Link> = MutableStateFlow(Link.Live)
    override fun act(action: Action, rejected: (Reason) -> Unit) {
        val o = HostTable.act(action)
        if (o is Outcome.Rejected) main.post { rejected(o.reason) }
    }
}
