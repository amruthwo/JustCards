// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.devhost

import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.CLOSE_REMOVED
import io.github.amruthwo.justcards.core.CLOSE_REPLACED
import io.github.amruthwo.justcards.core.ClientMessage
import io.github.amruthwo.justcards.core.Engine
import io.github.amruthwo.justcards.core.Freestyle
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Games
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.PROTOCOL_VERSION
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.Reason
import io.github.amruthwo.justcards.core.ServerMessage
import io.github.amruthwo.justcards.core.Summary
import io.github.amruthwo.justcards.core.Views
import io.github.amruthwo.justcards.core.Wire
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.defaultForFilePath
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/**
 * Mirrors app/.../host/HostServer.kt closely enough to test clients: seats by client id, takeover (4000), removal
 * (4001 and the removed set), acting only as yourself, the online list and pause. Test hooks under /dev/.
 */
object Host {
    const val HOST = "host"
    private class Session(val client: String, val player: String, val ws: DefaultWebSocketServerSession) {
        val lock = Mutex()
        suspend fun send(m: ServerMessage) = lock.withLock { ws.send(Frame.Text(Wire.encode(m))) }
    }

    private val sessions = ConcurrentHashMap<String, Session>()
    private val removed = ConcurrentHashMap.newKeySet<String>()
    @Volatile var state = GameState.freestyle(System.nanoTime(), listOf(Player(HOST, "Desk", "🖥️", 6)))
    @Volatile var last: Summary? = null
    @Volatile var paused = false

    fun online() = listOf(HOST) + sessions.values.map { it.player }.distinct()

    @Synchronized
    fun act(a: Action): Outcome {
        val admin = a is Action.Join || a is Action.Leave || a is Action.Rename
        if (paused && !admin) return Outcome.Rejected(Reason("paused", "The game is paused."))
        val o = Engine.apply(state, a)
        if (o is Outcome.Applied) { state = o.state; last = o.summary }
        return o
    }

    suspend fun broadcast() {
        val s = state; val l = last
        for (x in sessions.values) runCatching { x.send(ServerMessage.View(Views.of(s, x.player, l).copy(online = online(), paused = paused))) }
    }

    suspend fun remove(player: String) {
        removed += player
        act(Action.Leave(HOST, player))
        for ((c, s) in sessions) if (s.player == player) { sessions.remove(c); runCatching { s.ws.close(CloseReason(CLOSE_REMOVED, "removed")) } }
        broadcast()
    }

    suspend fun session(ws: DefaultWebSocketServerSession) {
        var me: Session? = null
        try {
            for (frame in ws.incoming) {
                val text = (frame as? Frame.Text)?.readText() ?: continue
                when (val m = runCatching { Wire.decodeClient(text) }.getOrNull() ?: continue) {
                    is ClientMessage.Hello -> {
                        if (m.protocol != PROTOCOL_VERSION) {
                            ws.send(Frame.Text(Wire.encode(ServerMessage.Error("protocol", "Different version."))))
                            ws.close(); return
                        }
                        val id = "w" + m.client.filter { it.isLetterOrDigit() }.take(10)
                        if (id in removed) {
                            if (!m.rejoin) {
                                ws.send(Frame.Text(Wire.encode(ServerMessage.Error("removed", "The host removed you from the table."))))
                                ws.close(CloseReason(CLOSE_REMOVED, "removed")); return
                            }
                            removed -= id
                        }
                        val name = m.name.trim().take(24).ifBlank { "Guest" }
                        val existing = state.players.firstOrNull { it.id == id }
                        if (existing == null) act(Action.Join(HOST, Player(id, name, m.emoji, if (m.color > 0) m.color else state.players.size % 9 + 1)))
                        else if (existing.name != name || existing.emoji != m.emoji) act(Action.Rename(HOST, id, name, m.emoji))
                        val s = Session(m.client, id, ws)
                        me = s
                        sessions.put(m.client, s)?.let { old -> if (old.ws !== ws) runCatching { old.ws.close(CloseReason(CLOSE_REPLACED, "replaced")) } }
                        s.send(ServerMessage.Welcome(PROTOCOL_VERSION, id, Views.of(state, id).copy(online = online(), paused = paused), "dev"))
                        broadcast()
                    }
                    is ClientMessage.Act -> {
                        val s = me ?: continue
                        if (m.action.by != s.player) { s.send(ServerMessage.Rejected(m.id, Reason("not_you", "That isn't your seat."))); continue }
                        when (val o = act(m.action)) {
                            is Outcome.Rejected -> s.send(ServerMessage.Rejected(m.id, o.reason))
                            is Outcome.Applied -> broadcast()
                        }
                    }
                    is ClientMessage.Ping -> (me?.send(ServerMessage.Pong(m.ts)) ?: ws.send(Frame.Text(Wire.encode(ServerMessage.Pong(m.ts)))))
                }
            }
        } finally {
            val s = me
            if (s != null && sessions[s.client] === s) { sessions.remove(s.client); broadcast() }
        }
    }
}

private fun Application.module(webRoot: File) {
    install(WebSockets) { pingPeriod = 5.seconds; timeout = 15.seconds; maxFrameSize = 64 * 1024 }
    routing {
        webSocket("/ws") { Host.session(this) }
        // Test hooks: act as the host, pause, remove, and read the full state.
        post("/dev/act") {
            val a = Wire.json.decodeFromString(Action.serializer(), call.receiveText())
            val o = Host.act(a)
            if (o is Outcome.Applied) Host.broadcast()
            call.respondText(if (o is Outcome.Rejected) o.reason.message else "ok")
        }
        post("/dev/pause") { Host.paused = call.receiveText().trim() == "1"; Host.broadcast(); call.respondText("ok") }
        post("/dev/remove") { Host.remove(call.receiveText().trim()); call.respondText("ok") }
        post("/dev/new") { Host.state = GameState.freestyle(System.nanoTime(), Host.state.players); Host.last = null; Host.broadcast(); call.respondText("ok") }
        // Starts a game by id ("crazy-eights", "go-fish", "blackjack", "klondike", "freestyle"), seating everyone; body "id" or "id seed".
        post("/dev/game") {
            val parts = call.receiveText().trim().split(" ")
            val g = Games.byId(parts[0])
            val seed = parts.getOrNull(1)?.toLongOrNull() ?: System.nanoTime()
            Host.state = if (g === Freestyle) GameState.freestyle(seed, Host.state.players) else g.setup(seed, Host.state.players.take(g.players.last))
            Host.last = null; Host.broadcast(); call.respondText("ok")
        }
        get("/games") { call.respondText(Games.guidesJson(), ContentType.Application.Json) }
        get("/dev/state") { call.respondText(Wire.json.encodeToString(GameState.serializer(), Host.state), ContentType.Application.Json) }
        get("/{path...}") {
            var path = call.parameters.getAll("path")?.joinToString("/").orEmpty()
            if (path.isEmpty()) path = "index.html"
            if (path.contains("..")) return@get call.respondText("no", status = HttpStatusCode.BadRequest)
            val f = File(webRoot, path)
            if (!f.isFile) return@get call.respondText("not found", status = HttpStatusCode.NotFound)
            val type = if (path.endsWith(".webmanifest")) ContentType("application", "manifest+json") else ContentType.defaultForFilePath(path)
            call.respondBytes(f.readBytes(), type)
        }
    }
}

fun main(args: Array<String>) {
    val port = args.firstOrNull()?.toIntOrNull() ?: 8080
    val root = File("web/build/dist")
    println("Just Cards dev host on http://0.0.0.0:$port/ serving ${root.absolutePath}")
    runBlocking { embeddedServer(CIO, port = port, host = "0.0.0.0") { module(root) }.start(wait = true) }
}
