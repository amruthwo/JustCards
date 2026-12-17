// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.host

import android.content.Context
import android.os.SystemClock
import android.util.Log
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.CLOSE_CLOSED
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
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.play.HostTable
import io.github.amruthwo.justcards.play.Table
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
import io.ktor.server.response.respondFile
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/** A guest the host knows about. [awaySince] is when they disconnected (ms since boot), or 0 while connected. */
data class Guest(val player: String, val name: String, val connected: Boolean, val awaySince: Long = 0, val app: String = "")

/**
 * Serves the web client (assets/web/) and the game protocol at /ws on [HOST_PORT]. Every guest gets their own
 * view after every change, and the full view again on every reconnect: never diffs.
 */
class HostServer(private val context: Context) {
    private var server: EmbeddedServer<*, *>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watcher: Job? = null
    private var reaper: Job? = null

    private class Session(val client: String, val player: String, val ws: DefaultWebSocketServerSession, val screen: Boolean = false) {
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

    private var preload: List<String> = emptyList()
    /** Players kept out at the old host stay out here too (set before [start] when taking over a table). */
    fun preloadRemoved(ids: List<String>) { preload = ids }

    fun start() {
        removed.clear()
        removed += preload
        preload = emptyList()
        val s = embeddedServer(CIO, port = HOST_PORT, host = "0.0.0.0") { module() }
        s.start(wait = false)
        server = s
        HostTable.deliverNudge = ::deliverNudge
        watcher = scope.launch {
            combine(HostTable.table, _guests, HostTable.paused, HostTable.waiting) { t, _, _, _ -> t }.collect { broadcast(it) }
        }
        // Seats of guests who have been away too long go back, so a game isn't held up by someone who left.
        reaper = scope.launch {
            while (true) {
                delay(15.seconds)
                val limit = Settings.awayMinutes.value
                if (limit <= 0) continue
                val now = SystemClock.elapsedRealtime()
                for (g in _guests.value.values) if (!g.connected && g.awaySince > 0 && now - g.awaySince > limit * 60_000L) {
                    Log.i(TAG, "${g.name} was away for over $limit minutes; seat freed")
                    HostTable.act(Action.Leave(HostTable.HOST, g.player))
                    _guests.update { it - g.player }
                }
            }
        }
    }

    /**
     * Stopping on purpose, without remembering players: tells every guest the table is closed ([CLOSE_CLOSED]), so
     * their pages stop retrying instead of sitting down again at the next table. Waits briefly for the frames to go.
     */
    fun closeTable() {
        val all = sessions.values.toList()
        sessions.clear()
        kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeoutOrNull(600) {
                all.map { s -> scope.launch { runCatching { s.ws.close(CloseReason(CLOSE_CLOSED, "closed")) } } }.forEach { it.join() }
            }
        }
        _guests.value = emptyMap()
    }

    /** Rings [to]'s phone or browser for [from] (HostTable has checked it's allowed). */
    fun deliverNudge(from: String, to: String) {
        for (s in sessions.values) if (s.player == to && !s.screen) scope.launch { runCatching { s.send(ServerMessage.Nudge(from)) } }
    }

    fun stop() {
        HostTable.deliverNudge = null
        watcher?.cancel()
        reaper?.cancel()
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
        HostTable.act(Action.Leave(HostTable.HOST, player))
        _guests.update { it - player }
        for ((client, s) in sessions) if (s.player == player) {
            sessions.remove(client)
            scope.launch { runCatching { s.ws.close(CloseReason(CLOSE_REMOVED, "removed")) } }
        }
    }

    /** Who is connected right now: the host and every guest with a live connection. */
    fun online(): List<String> = listOf(HostTable.HOST) + _guests.value.values.filter { it.connected }.map { it.player }

    // Built each time: packs added since start bring their own games.
    private val guides get() = io.github.amruthwo.justcards.core.Games.guidesJson()

    private fun viewFor(t: Table, player: String?, last: Boolean = true) =
        Views.of(t.state, player, if (last) t.last else null).copy(
            online = online(), paused = HostTable.paused.value, waiting = HostTable.waitingPlayers().takeIf { it.isNotEmpty() }, ccw = !HostTable.clockwise.value,
        )

    /** Table screens watching right now. */
    fun screens(): Int = sessions.values.count { it.screen }

    private var handingTo: String? = null
    private var handedOff: ((String, Int) -> Unit)? = null

    /**
     * Hands the table to the Android guest [player]: sends it everything, and once it reports that it is
     * listening, tells every other guest to follow and calls [done] with its address (this phone then joins it).
     * Returns false if that guest isn't connected with the app.
     */
    fun handover(player: String, meAsGuest: String, done: (String, Int) -> Unit): Boolean {
        val s = sessions.values.firstOrNull { it.player == player && !it.screen } ?: return false
        if (_guests.value[player]?.app != "android") return false
        val (state, guests, queue) = HostTable.handover(player, meAsGuest)
        handingTo = player
        handedOff = done
        scope.launch { runCatching { s.send(ServerMessage.TakeOver(state, guests, queue, removed.toList())) } }
        return true
    }

    private suspend fun moved(from: Session, host: String, port: Int) {
        if (handingTo != from.player) return
        handingTo = null
        Log.i(TAG, "hosting moved to $host:$port")
        for (s in sessions.values) if (s !== from) runCatching { s.send(ServerMessage.Moved(host, port)) }
        handedOff?.invoke(host, port)
        handedOff = null
    }

    private suspend fun broadcast(t: Table) {
        for (s in sessions.values) {
            runCatching { s.send(ServerMessage.View(viewFor(t, s.player.takeIf { !s.screen }))) }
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
            // Offline updates and installs: what this phone runs, and its own APK (also lets a friend's Android
            // phone install Just Cards from here, with no internet).
            get("/version") { call.respondText(Wire.json.encodeToString(io.github.amruthwo.justcards.core.AppBuild.serializer(), io.github.amruthwo.justcards.update.Updater.thisBuild(context)), ContentType.Application.Json) }
            get("/apk") {
                val f = io.github.amruthwo.justcards.update.Updater.ownApk(context)
                call.response.header("Content-Disposition", "attachment; filename=\"JustCards.apk\"")
                call.respondFile(f)
            }
            get("/games") { call.respondText(guides, io.ktor.http.ContentType.Application.Json) }
            // Pack decks and pictures for guests' cards (core PackServe). A pack's key names its content, so they never change.
            get("/packs/{path...}") {
                val r = io.github.amruthwo.justcards.core.pack.PackServe.get(call.parameters.getAll("path")?.joinToString("/").orEmpty())
                    ?: return@get call.respondText("not found", status = HttpStatusCode.NotFound)
                call.response.headers.append("Cache-Control", "public, max-age=31536000, immutable")
                call.respondBytes(r.bytes, ContentType.parse(r.type))
            }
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
                        if (msg.screen) {
                            // A shared table screen: it watches and never takes a seat. A guest who turned their
                            // device into the table gives up their seat.
                            playerFor(msg.client).let { was ->
                                if (HostTable.player(was) != null) { HostTable.act(Action.Leave(HostTable.HOST, was)); _guests.update { it - was } }
                            }
                            val s = Session(msg.client, "screen:" + playerFor(msg.client), ws, screen = true)
                            me = s
                            sessions.put(msg.client, s)?.let { old -> if (old.ws !== ws) runCatching { old.ws.close(CloseReason(CLOSE_REPLACED, "replaced")) } }
                            s.send(ServerMessage.Welcome(PROTOCOL_VERSION, s.player, viewFor(HostTable.table.value, null, last = false), build))
                            continue
                        }
                        val id = playerFor(msg.client)
                        if (id in removed) {
                            if (!msg.rejoin) {
                                ws.send(Frame.Text(Wire.encode(ServerMessage.Error("removed", "The host removed you from the table."))))
                                ws.close(CloseReason(CLOSE_REMOVED, "removed"))
                                return
                            }
                            removed -= id
                        }
                        val player = HostTable.seat(id, name, msg.emoji.take(8), msg.color.coerceIn(0, 9))
                        val s = Session(msg.client, player, ws)
                        me = s
                        // Same browser in another tab or window: the newer one takes the seat, the old one must not reconnect.
                        sessions.put(msg.client, s)?.let { old ->
                            if (old.ws !== ws) runCatching { old.ws.close(CloseReason(CLOSE_REPLACED, "replaced")) }
                        }
                        _guests.update { it + (player to Guest(player, name, true, app = msg.app.take(16))) }
                        val t = HostTable.table.value
                        s.send(ServerMessage.Welcome(PROTOCOL_VERSION, player, viewFor(t, player, last = false), build))
                    }
                    is ClientMessage.Hosting -> me?.let { moved(it, msg.host, msg.port) }
                    is ClientMessage.Act -> {
                        val s = me ?: continue
                        if (s.screen) continue
                        // A guest may only act as themselves.
                        if (msg.action.by != s.player) {
                            s.send(ServerMessage.Rejected(msg.id, Reason("not_you", "That isn't your seat.")))
                            continue
                        }
                        val o = HostTable.act(msg.action)
                        if (o is Outcome.Rejected) s.send(ServerMessage.Rejected(msg.id, o.reason))
                    }
                    is ClientMessage.Nudge -> me?.takeIf { !it.screen }?.let { HostTable.nudge(it.player, msg.to) }
                    is ClientMessage.Ping -> {
                        val pong = ServerMessage.Pong(msg.ts)
                        me?.send(pong) ?: ws.send(Frame.Text(Wire.encode(pong)))
                    }
                }
            }
        } finally {
            val s = me
            if (s != null && sessions[s.client] === s && s.screen) sessions.remove(s.client)
            else if (s != null && sessions[s.client] === s) {
                sessions.remove(s.client)
                _guests.update { g -> g[s.player]?.let { g + (s.player to it.copy(connected = false, awaySince = SystemClock.elapsedRealtime())) } ?: g }
            }
        }
    }

    companion object { private const val TAG = "HostServer" }
}
