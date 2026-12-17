// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.play

import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.GameView
import io.github.amruthwo.justcards.core.Reason
import io.github.amruthwo.justcards.core.Summary
import kotlinx.coroutines.flow.StateFlow

/**
 * A table as one device shows it, plus what changed last (drives animation) and, in a game, the game as this
 * seat sees it (status line, buttons, hint, scores). Null [game] at a free-play table.
 */
data class Table(val state: GameState, val last: Summary? = null, val game: GameView? = null, val waiting: List<io.github.amruthwo.justcards.core.Player> = emptyList(), val ccw: Boolean = false)

/** How this device is connected to the table. The host's own table is always [Live]. */
sealed interface Link {
    data object Live : Link
    /** Trying to (re)connect. [since] is when the connection was lost, in ms since boot. */
    data class Connecting(val since: Long) : Link
    /** Stopped for good until the person acts: [code] is "removed", "replaced", "protocol" or "left". */
    data class Closed(val code: String, val message: String) : Link
}

/**
 * Where the table screen gets its table from and sends actions to: the host's own game ([LocalTable]) or a
 * connection to someone else's ([GuestTable]). The screen doesn't care which.
 */
interface TableSource {
    /** The player id of this device's seat. */
    val me: String
    val isHost: Boolean
    val table: StateFlow<Table>
    /** Players connected right now. */
    val online: StateFlow<Set<String>>
    val paused: StateFlow<Boolean>
    val link: StateFlow<Link>
    /** Asks the table to do [action]. If it is refused, [rejected] is called on the main thread with the reason. */
    fun act(action: Action, rejected: (Reason) -> Unit = {})
    /** Players reminding this seat that it's its turn (their ids). */
    val nudges: kotlinx.coroutines.flow.Flow<String>
    /** Reminds [to] that it's their turn. */
    fun nudge(to: String)
}
