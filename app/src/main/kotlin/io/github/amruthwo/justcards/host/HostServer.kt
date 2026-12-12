// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.host

import android.content.Context
import android.util.Log
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.CLOSE_REMOVED
import io.github.amruthwo.justcards.core.CLOSE_REPLACED
import io.github.amruthwo.justcards.core.ClientMessage
import io.github.amruthwo.justcards.core.HOST_PORT
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.PROTOCOL_VERSION
import io.github.amruthwo.justcards.core.Reason
import io.github.amruthwo.justcards.core.ServerMessage
import io.github.amruthwo.justcards.core.Views
import io.github.amruthwo.justcards.core.Wire
import io.github.amruthwo.justcards.sandbox.Sandbox
import io.github.amruthwo.justcards.sandbox.Table
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.defaultForFilePath
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/** A guest the host knows about. */
data class Guest(val player: String, val name: String, val connected: Boolean)

/**
 * Serves the web client (assets/web/) and the game protocol at /ws on [HOST_PORT]. Every guest gets their own
 * view after every change, and the full view again on every reconnect: never diffs.
 */
class HostServer(private val context: Context) {
    private var server: EmbeddedServer<*, *>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watcher: Job? = null

    private class Session(val client: String, val player: String, val ws: DefaultWebSocketServerSession) {
        val sendLock = Mutex()
        suspend fun send(m: ServerMessage) = sendLock.withLock { ws.send(Frame.Text(Wire.encode(m))) }
    }

    private val sessions = ConcurrentHashMap<String, Session>()
    /** Players the host removed. Their browsers are turned away until the person taps "rejoin". */
    private val removed = ConcurrentHashMap.newKeySet<String>()
    /** Changes with every install or update of the app (see [ServerMessage.Welcome.build]). */
    private val build = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString(36)
    }.getOrDefault("")
    private val _guests = MutableStateFlow<Map<String, Guest>>(emptyMap())
    val guests: StateFlow<Map<String, Guest>> = _guests.asStateFlow()

    fun start() {
        removed.clear()
        val s = embeddedServer(CIO, port = HOST_PORT, host = "0.0.0.0") { module() }
        s.start(wait = false)
        server = s
        watcher = scope.launch { Sandbox.table.collect { broadcast(it) } }
    }

    fun stop() {
        watcher?.cancel()
        sessions.clear()
        _guests.value = emptyMap()
        server?.stop(200, 800)
        server = null
    }

    /**
     * Takes [player] off the table: their cards go face down onto the discard pile, and their connection is closed
     * with [CLOSE_REMOVED] so the browser stops reconnecting (otherwise it would sit straight back down).
     */
    fun remove(player: String) {
        removed += player
        Sandbox.act(Action.Leave(Sandbox.HOST, player))
        _guests.update { it - player }
        for ((client, s) in sessions) if (s.player == player) {
            sessions.remove(client)
            scope.launch { runCatching { s.ws.close(CloseReason(CLOSE_REMOVED, "removed")) } }
        }
    }

    private suspend fun broadcast(t: Table) {
        for (s in sessions.values) {
            runCatching { s.send(ServerMessage.View(Views.of(t.state, s.player, t.last))) }
                .onFailure { Log.d(TAG, "send to ${s.player} failed: ${it.message}") }
        }
    }

    /** Player ids come from the browser's own id, so a guest keeps their seat across reconnects and host restarts. */
    private fun playerFor(client: String) = "w" + client.filter { it.isLetterOrDigit() }.take(10)

    private fun Application.module() {
        install(WebSockets) {
            pingPeriod = 5.seconds
            timeout = 15.seconds
            maxFrameSize = 64 * 1024
        }
        routing {
            webSocket("/ws") { session(this) }
            get("/{path...}") {
                var path = call.parameters.getAll("path")?.joinToString("/").orEmpty()
                if (path.isEmpty()) path = "index.html"
                if (path.contains("..")) return@get call.respondText("no", status = HttpStatusCode.BadRequest)
                val bytes = runCatching { context.assets.open("web/$path").use { it.readBytes() } }.getOrNull()
                    ?: return@get call.respondText("not found", status = HttpStatusCode.NotFound)
                call.response.header("Cache-Control", "no-cache")
                val type = if (path.endsWith(".webmanifest")) ContentType("application", "manifest+json") else ContentType.defaultForFilePath(path)
                call.respondBytes(bytes, type)
            }
        }
    }

    private suspend fun session(ws: DefaultWebSocketServerSession) {
        var me: Session? = null
        try {
            for (frame in ws.incoming) {
                val text = (frame as? Frame.Text)?.readText() ?: continue
                val msg = runCatching { Wire.decodeClient(text) }.getOrElse {
                    Log.d(TAG, "bad message: ${it.message}")
                    continue
                }
                when (msg) {
                    is ClientMessage.Hello -> {
                        if (msg.protocol != PROTOCOL_VERSION) {
                            ws.send(Frame.Text(Wire.encode(ServerMessage.Error("protocol", "This table runs a different version of Just Cards."))))
                            ws.close(CloseReason(CloseReason.Codes.NORMAL, "protocol"))
                            return
                        }
                        val name = msg.name.trim().take(24).ifBlank { "Guest" }
                        val id = playerFor(msg.client)
                        if (id in removed) {
                            if (!msg.rejoin) {
                                ws.send(Frame.Text(Wire.encode(ServerMessage.Error("removed", "The host removed you from the table."))))
                                ws.close(CloseReason(CLOSE_REMOVED, "removed"))
                                return
                            }
                            removed -= id
                        }
                        val player = Sandbox.seat(id, name, msg.emoji.take(8))
                        val s = Session(msg.client, player, ws)
                        me = s
                        // Same browser in another tab or window: the newer one takes the seat, the old one must not reconnect.
                        sessions.put(msg.client, s)?.let { old ->
                            if (old.ws !== ws) runCatching { old.ws.close(CloseReason(CLOSE_REPLACED, "replaced")) }
                        }
                        _guests.update { it + (player to Guest(player, name, true)) }
                        val t = Sandbox.table.value
                        s.send(ServerMessage.Welcome(PROTOCOL_VERSION, player, Views.of(t.state, player, null), build))
                    }
                    is ClientMessage.Act -> {
                        val s = me ?: continue
                        // A guest may only act as themselves.
                        if (msg.action.by != s.player) {
                            s.send(ServerMessage.Rejected(msg.id, Reason("not_you", "That isn't your seat.")))
                            continue
                        }
                        val o = Sandbox.act(msg.action)
                        if (o is Outcome.Rejected) s.send(ServerMessage.Rejected(msg.id, o.reason))
                    }
                    is ClientMessage.Ping -> {
                        val pong = ServerMessage.Pong(msg.ts)
                        me?.send(pong) ?: ws.send(Frame.Text(Wire.encode(pong)))
                    }
                }
            }
        } finally {
            val s = me
            if (s != null && sessions[s.client] === s) {
                sessions.remove(s.client)
                _guests.update { g -> g[s.player]?.let { g + (s.player to it.copy(connected = false)) } ?: g }
            }
        }
    }

    companion object { private const val TAG = "HostServer" }
}
