// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.play

import android.content.Context
import android.util.Log
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.core.HOST_PORT
import io.github.amruthwo.justcards.core.ServerMessage
import io.github.amruthwo.justcards.host.HostService
import io.github.amruthwo.justcards.host.Hosting
import io.github.amruthwo.justcards.host.Net
import io.github.amruthwo.justcards.ui.Nav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress

/**
 * Moving hosting from this phone to another one, or taking it over. The old host sends the table to the chosen
 * Android guest; that phone starts hosting it and says where; then the old host tells everyone to follow, stops,
 * and joins the new host as an ordinary guest. Everyone keeps their seat: guests are known by their own client id.
 */
object Handover {
    private const val TAG = "Handover"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow<String?>(null)
    /** What's happening during a handover, for the screen; null when none is going on. */
    val status: StateFlow<String?> = _status.asStateFlow()

    fun profile() = Profile(Settings.clientId, Settings.name.value.ifBlank { "Guest" }, Settings.emoji.value, Settings.color.value)
    /** This phone's player id at someone else's table (the host server makes ids the same way). */
    fun myGuestId() = "w" + Settings.clientId.filter { it.isLetterOrDigit() }.take(10)

    /** Old host: hands the table to [player]. False if they aren't connected with the Android app. */
    fun give(c: Context, player: String, name: String): Boolean {
        val app = c.applicationContext
        val ok = Hosting.server(app).handover(player, myGuestId()) { host, port ->
            _status.value = "Joining $name's table…"
            scope.launch {
                delay(500) // let the "moved" messages go out before the server stops
                HostService.stop(app)
                delay(800)
                Nav.table.value = GuestTable(host, port, profile()).also { it.start() }
                _status.value = null
            }
        }
        if (ok) {
            _status.value = "Handing the table to $name…"
            // If the other phone never answers, give up and carry on hosting.
            scope.launch { delay(20_000); if (_status.value?.startsWith("Handing") == true) _status.value = null }
        }
        return ok
    }

    /** New host: takes over the table sent by the old host, starts hosting it, and reports where. */
    fun receive(c: Context, guest: GuestTable, m: ServerMessage.TakeOver) {
        val app = c.applicationContext
        Log.i(TAG, "taking over the table with ${m.roster.size} guests")
        _status.value = "You're the host now. Starting…"
        HostTable.adopt(m.state, m.roster, m.waiting)
        Hosting.server(app).preloadRemoved(m.removed)
        HostService.start(app)
        scope.launch {
            withTimeoutOrNull(10_000) { Hosting.running.first { it } }
            delay(400)
            val oldHost = runCatching { InetAddress.getByName(guest.host) }.getOrNull()
            val mine = oldHost?.let { Net.addressFacing(it) } ?: Net.addresses().firstOrNull()
            if (mine == null) { _status.value = null; Log.w(TAG, "no address to host on"); return@launch }
            guest.reportHosting(mine.ip, HOST_PORT)
            delay(1_500)
            guest.detach()
            Nav.table.value = Hosting.local(app)
            _status.value = null
        }
    }
}
