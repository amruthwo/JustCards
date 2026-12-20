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
import io.github.amruthwo.justcards.core.Nudges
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
import io.ktor.server.request.receive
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
import kotlinx.coroutines.launch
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
    private class Session(val client: String, val player: String, val ws: DefaultWebSocketServerSession, val screen: Boolean = false) {
        val lock = Mutex()
        suspend fun send(m: ServerMessage) = lock.withLock { ws.send(Frame.Text(Wire.encode(m))) }
    }

    private val sessions = ConcurrentHashMap<String, Session>()
    private val removed = ConcurrentHashMap.newKeySet<String>()
    @Volatile var state = io.github.amruthwo.justcards.core.FreePlay.table(System.nanoTime(), listOf(Player(HOST, "Desk", "🖥️", 6)))
    @Volatile var last: Summary? = null
    @Volatile var paused = false
    @Volatile var ccw = false
    /** Guests known to the table, seated or waiting, and the queue (as in HostTable). */
    val roster = java.util.LinkedHashMap<String, Player>()
    @Volatile var waiting: List<String> = emptyList()
    fun waitingPlayers() = waiting.mapNotNull { roster[it] }

    /** Starts [g] seating players by the shared rules (keep seats). */
    @Synchronized
    fun startGame(g: io.github.amruthwo.justcards.core.Game, seed: Long, size: Int = g.fillTo, deck: String? = null, everyone: Boolean = false) {
        // Tests: seat everyone in the state as it is (stand-ins included), as a game for people only.
        if (everyone) { state = g.setup(seed, state.players); last = null; return }
        val host = state.players.firstOrNull { it.id == HOST } ?: Player(HOST, "Desk", "🖥️", 6)
        // The desk never moves on its own, so it stays out of games with computer players (they fill the seats).
        val seated = (if (g.computers) emptyList() else listOf(host)) + state.players.filter { it.id != HOST && it.id in roster }
        val queue = (roster.keys.filter { id -> seated.none { it.id == id } && id !in waiting } + waiting).mapNotNull { roster[it] }
        val (players, rest) = io.github.amruthwo.justcards.core.Seating.next(seated, queue, g.players.last, io.github.amruthwo.justcards.core.Rotation.STAY, pinned = setOf(HOST))
        waiting = rest.map { it.id }
        val seats = io.github.amruthwo.justcards.core.Bots.fill(g, players, size)
        state = if (g === Freestyle) io.github.amruthwo.justcards.core.FreePlay.table(seed, seats, deck) else g.setup(seed, seats)
        last = null
    }

    /** Takes over a table (the test stand-in for an Android phone taking over hosting). */
    @Synchronized
    fun adopt(t: ServerMessage.TakeOver) {
        roster.clear(); t.roster.filter { it.id != HOST }.forEach { roster[it.id] = it }
        waiting = t.waiting; removed.clear(); removed += t.removed
        state = t.state.copy(seq = 0); last = null
    }

    fun takeOver() = ServerMessage.TakeOver(state, roster.values.toList(), waiting, removed.toList())

    suspend fun moved(host: String, port: Int) { for (x in sessions.values) runCatching { x.send(ServerMessage.Moved(host, port)) } }

    fun online() = listOf(HOST) + sessions.values.filter { !it.screen }.map { it.player }.distinct()

    private val timeline = io.github.amruthwo.justcards.core.Timeline(state)

    @Synchronized
    fun act(a: Action): Outcome {
        val admin = a is Action.Join || a is Action.Leave || a is Action.Rename
        if (paused && !admin) return Outcome.Rejected(Reason("paused", "The game is paused."))
        if (a is Action.Leave) { roster.remove(a.player); waiting = waiting - a.player }
        if (timeline.state !== state) timeline.reset(state)
        val o = timeline.apply(a)
        if (o is Outcome.Applied) { state = o.state; last = o.summary }
        return o
    }

    private val limiter = Nudges.Limiter()

    suspend fun broadcast() {
        val s = state; val l = last
        for (x in sessions.values) runCatching { x.send(ServerMessage.View(viewFor(x, s, l))) }
    }

    private fun viewFor(x: Session, s: GameState, l: Summary?) =
        Views.of(s, x.player.takeIf { !x.screen }, l).copy(online = online(), paused = paused, waiting = waitingPlayers().takeIf { it.isNotEmpty() }, ccw = ccw)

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
                        if (m.screen) {
                            // A guest who turned this device into the table: their seat is free now.
                            val was = "w" + m.client.filter { it.isLetterOrDigit() }.take(10)
                            if (state.players.any { it.id == was } || roster.containsKey(was)) {
                                synchronized(this) { roster.remove(was); waiting = waiting - was }
                                act(Action.Leave(HOST, was))
                            }
                            val s = Session(m.client, "screen:" + m.client, ws, screen = true)
                            me = s
                            sessions[m.client] = s
                            s.send(ServerMessage.Welcome(PROTOCOL_VERSION, s.player, viewFor(s, state, null), "dev"))
                            continue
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
                        val p = Player(id, name, m.emoji, if (m.color > 0) m.color else roster[id]?.color ?: existing?.color ?: (state.players.size % 9 + 1))
                        synchronized(this) {
                            if (existing == null && roster.containsKey(id)) roster[id] = p
                            else if (existing == null && state.game != "freestyle") { roster[id] = p; waiting = waiting - id + id }
                            else if (existing == null) { roster[id] = p; act(Action.Join(HOST, p)) }
                            else if (existing.name != name || existing.emoji != m.emoji || existing.color != p.color) { roster[id] = p; act(Action.Rename(HOST, id, name, m.emoji, p.color)) }
                        }
                        val s = Session(m.client, id, ws)
                        me = s
                        sessions.put(m.client, s)?.let { old -> if (old.ws !== ws) runCatching { old.ws.close(CloseReason(CLOSE_REPLACED, "replaced")) } }
                        s.send(ServerMessage.Welcome(PROTOCOL_VERSION, id, viewFor(s, state, null), "dev"))
                        broadcast()
                    }
                    is ClientMessage.Hosting -> {}
                    is ClientMessage.Act -> {
                        val s = me ?: continue
                        if (s.screen) continue
                        if (m.action.by != s.player) { s.send(ServerMessage.Rejected(m.id, Reason("not_you", "That isn't your seat."))); continue }
                        when (val o = act(m.action)) {
                            is Outcome.Rejected -> s.send(ServerMessage.Rejected(m.id, o.reason))
                            is Outcome.Applied -> broadcast()
                        }
                    }
                    is ClientMessage.Ping -> (me?.send(ServerMessage.Pong(m.ts)) ?: ws.send(Frame.Text(Wire.encode(ServerMessage.Pong(m.ts)))))
                    is ClientMessage.Nudge -> {
                        val from = me?.takeIf { !it.screen }?.player ?: continue
                        if (Nudges.check(state, from, m.to) == null && limiter.take(from, m.to, System.currentTimeMillis()))
                            for (x in sessions.values) if (x.player == m.to && !x.screen) runCatching { x.send(ServerMessage.Nudge(from)) }
                    }
                }
            }
        } finally {
            val s = me
            if (s != null && sessions[s.client] === s) { sessions.remove(s.client); broadcast() }
        }
    }
}

private fun Application.module(webRoot: File) {
    // Computer players: once the table has been still for a moment, the next one moves (as HostTable does).
    launch {
        var seen = -1L
        var since = 0L
        while (true) {
            kotlinx.coroutines.delay(100)
            val st = Host.state
            if (Host.paused) continue
            val a = io.github.amruthwo.justcards.core.Bots.next(st) ?: continue
            if (st.seq != seen) { seen = st.seq; since = System.currentTimeMillis(); continue }
            if (System.currentTimeMillis() - since < io.github.amruthwo.justcards.core.Bots.delay(st)) continue
            val moved = synchronized(Host) { if (Host.state.seq == st.seq) Host.act(a) is Outcome.Applied else false }
            if (moved) Host.broadcast()
        }
    }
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
        post("/dev/ccw") { Host.ccw = call.receiveText().trim() == "1"; Host.broadcast(); call.respondText("ok") }
        post("/dev/pause") { Host.paused = call.receiveText().trim() == "1"; Host.broadcast(); call.respondText("ok") }
        post("/dev/remove") { Host.remove(call.receiveText().trim()); call.respondText("ok") }
        // A new free-play table; body: a deck id (FreePlay.decks), or empty for the standard deck.
        post("/dev/new") { Host.state = io.github.amruthwo.justcards.core.FreePlay.table(System.nanoTime(), Host.state.players, call.receiveText().trim().ifEmpty { null }); Host.last = null; Host.broadcast(); call.respondText("ok") }
        // Starts a game by id ("crazy-eights", "go-fish", "blackjack", "klondike", "freestyle"), seating everyone; body "id" or "id seed".
        post("/dev/game") {
            val parts = call.receiveText().trim().split(" ")
            val g = Games.byId(parts[0])
            val seed = parts.getOrNull(1)?.toLongOrNull() ?: System.nanoTime()
            // "<game> <seed> <seats>": computer players fill the table to that many seats; "<game> <seed> all" seats
            // everyone in the state, stand-ins included.
            Host.startGame(g, seed, parts.getOrNull(2)?.toIntOrNull() ?: g.fillTo, everyone = parts.getOrNull(2) == "all")
            Host.broadcast(); call.respondText("ok")
        }
        // Replaces the table's state with the posted GameState JSON (as /dev/state gives it), game kept.
        post("/dev/load") {
            Host.state = Wire.json.decodeFromString(GameState.serializer(), call.receiveText()); Host.last = null
            Host.broadcast(); call.respondText("ok")
        }
        // Hands the table to another dev host at http://127.0.0.1:<port> and tells everyone to follow.
        post("/dev/handover") {
            val port = call.receiveText().trim().toInt()
            val body = Wire.encode(Host.takeOver())
            val c = java.net.URI("http://127.0.0.1:$port/dev/adopt").toURL().openConnection() as java.net.HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray()) }
            check(c.responseCode == 200)
            Host.moved("127.0.0.1", port)
            call.respondText("ok")
        }
        post("/dev/adopt") {
            val m = Wire.decodeServer(call.receiveText()) as ServerMessage.TakeOver
            Host.adopt(m); Host.broadcast(); call.respondText("ok")
        }
        // Adds a .jcdx pack (the posted file); answers its key (start it with /dev/game "pack:<key>") or why it was refused.
        post("/dev/pack") {
            when (val r = io.github.amruthwo.justcards.core.pack.PackZip.read(call.receive<ByteArray>())) {
                is io.github.amruthwo.justcards.core.pack.PackResult.Ok -> { io.github.amruthwo.justcards.core.pack.Packs.register(r.pack); call.respondText(r.pack.key) }
                is io.github.amruthwo.justcards.core.pack.PackResult.Bad -> call.respondText(r.reason, status = HttpStatusCode.BadRequest)
            }
        }
        get("/packs/{path...}") {
            val r = io.github.amruthwo.justcards.core.pack.PackServe.get(call.parameters.getAll("path")?.joinToString("/").orEmpty())
                ?: return@get call.respondText("not found", status = HttpStatusCode.NotFound)
            call.response.headers.append("Cache-Control", "public, max-age=31536000, immutable")
            call.respondBytes(r.bytes, ContentType.parse(r.type))
        }
        get("/dev/waiting") { call.respondText(Host.waiting.joinToString(",")) }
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
