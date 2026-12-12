// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.spike

import android.content.Context
import android.os.Build
import io.github.amruthwo.justcards.core.PROTOCOL_VERSION
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.defaultForFilePath
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.request.userAgent
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.websocket.close
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.io.File
import java.net.BindException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/** The spike's HTTP + WebSocket server (Ktor CIO). Serves assets/, takes reports, echoes pings. */
class SpikeServer(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private var server: EmbeddedServer<*, *>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ticker: Job? = null
    private val sessions = ConcurrentHashMap<String, DefaultWebSocketServerSession>()
    private val latest = ConcurrentHashMap<String, JsonElement>()
    val resultsFile = File(context.filesDir, "results.jsonl")

    fun start(): Int {
        for (port in listOf(8080, 8081, 8888, 18080)) {
            try {
                val s = embeddedServer(CIO, port = port, host = "0.0.0.0") { module() }
                s.start(wait = false)
                server = s
                SpikeState.log("Server listening on port $port")
                startTicker()
                return port
            } catch (e: Exception) {
                if (e is BindException || e.cause is BindException) { SpikeState.log("Port $port busy"); continue }
                throw e
            }
        }
        error("No free port")
    }

    fun stop() {
        ticker?.cancel()
        sessions.clear()
        server?.stop(300, 1000)
        server = null
    }

    /** Sends [text] to every connected browser. */
    fun broadcast(text: String) = scope.launch {
        for ((id, s) in sessions) runCatching { s.send(Frame.Text(text)) }.onFailure { sessions.remove(id) }
    }

    private fun startTicker() {
        ticker = scope.launch {
            var seq = 0L
            while (isActive) {
                delay(2000)
                seq++
                broadcast("""{"t":"tick","seq":$seq,"ts":${System.currentTimeMillis()}}""")
            }
        }
    }

    private fun hostInfo() = buildJsonObject {
        put("app", "justcards-spike")
        put("protocol", PROTOCOL_VERSION)
        put("code", SpikeState.code.value)
        put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
        put("android", Build.VERSION.RELEASE)
        put("sdk", Build.VERSION.SDK_INT)
        put("players", sessions.size)
        put("time", System.currentTimeMillis())
    }

    private fun record(kind: String, remote: String, body: String) {
        val parsed = runCatching { json.parseToJsonElement(body) }.getOrElse { JsonPrimitive(body.take(4000)) }
        val line = buildJsonObject {
            put("kind", kind); put("received", System.currentTimeMillis()); put("remote", remote)
            put("report", parsed)
        }
        val client = (parsed as? JsonObject)?.get("client")?.jsonPrimitive?.content ?: remote
        latest["$kind:$client"] = line
        synchronized(this) { resultsFile.appendText(line.toString() + "\n") }
        SpikeState.reports.value++
    }

    private fun io.ktor.server.application.Application.module() {
        install(WebSockets) {
            pingPeriod = 5.seconds
            timeout = 15.seconds
            maxFrameSize = 64 * 1024
        }
        routing {
            get("/info") {
                call.response.header("Access-Control-Allow-Origin", "*")
                call.respondText(hostInfo().toString(), ContentType.Application.Json)
            }
            post("/report") {
                val body = call.receiveText()
                if (body.length > 256 * 1024) return@post call.respondText("too big", status = HttpStatusCode.PayloadTooLarge)
                record("browser", call.request.local.remoteAddress, body)
                call.respondText("ok")
            }
            // The HTTPS (GitHub Pages) test cannot fetch() this plain-HTTP host, so it navigates here with its results.
            get("/pages-report") {
                val d = call.request.queryParameters["d"].orEmpty()
                val body = runCatching { String(Base64.getUrlDecoder().decode(d)) }.getOrDefault(d)
                record("pages", call.request.local.remoteAddress, body)
                SpikeState.log("Got HTTPS-page results from ${call.request.local.remoteAddress}")
                call.respondText(
                    "<!DOCTYPE html><meta name=viewport content='width=device-width'><body style='font:18px system-ui;padding:24px'>" +
                        "<h2>Results received</h2><p>The phone saved the HTTPS test results. Thanks!</p><p><a href='/'>Back to the spike page</a></p>",
                    ContentType.Text.Html,
                )
            }
            get("/results.json") {
                val all = runCatching { resultsFile.readLines().map { json.parseToJsonElement(it) } }.getOrDefault(emptyList())
                val out = buildJsonObject {
                    put("host", hostInfo())
                    put("latest", JsonObject(latest.toMap()))
                    put("all", kotlinx.serialization.json.JsonArray(all))
                }
                call.response.header("Content-Disposition", "attachment; filename=\"spike-results-${Build.MODEL.replace(' ', '_')}.json\"")
                call.respondText(out.toString(), ContentType.Application.Json)
            }
            webSocket("/ws") {
                val id = call.request.queryParameters["client"]?.take(64) ?: "anon-${System.nanoTime()}"
                val name = call.request.queryParameters["name"]?.take(40) ?: "?"
                val ua = call.request.userAgent().orEmpty()
                val remote = call.request.local.remoteAddress
                val now = System.currentTimeMillis()
                // Same browser id from another tab or window: it takes the seat; the old one is told not to reconnect.
                sessions.put(id, this)?.let { old -> runCatching { old.close(io.ktor.websocket.CloseReason(4000, "replaced")) } }
                SpikeState.updateClient(id) { c ->
                    val gap = c?.disconnectedAt?.let { now - it }
                    Client(id, name, ua, remote, true, (c?.connects ?: 0) + 1, gap, maxOf(c?.longestGapMs ?: 0, gap ?: 0), c?.rttMs, now, null)
                }
                val c = SpikeState.clients.value[id]!!
                SpikeState.log("$name connected (#${c.connects}${c.lastGapMs?.let { ", gap ${it / 1000.0}s" } ?: ""})")
                send(Frame.Text("""{"t":"hello","connects":${c.connects},"gapMs":${c.lastGapMs ?: -1},"host":${hostInfo()}}"""))
                try {
                    for (frame in incoming) {
                        val text = (frame as? Frame.Text)?.readText() ?: continue
                        val msg = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: continue
                        when (msg["t"]?.jsonPrimitive?.content) {
                            "ping" -> send(Frame.Text("""{"t":"pong","id":${msg["id"]},"ts":${msg["ts"]},"server":${System.currentTimeMillis()}}"""))
                            "rtt" -> SpikeState.updateClient(id) { it!!.copy(rttMs = msg["ms"]?.jsonPrimitive?.long, lastSeen = System.currentTimeMillis()) }
                            "event" -> SpikeState.log("$name: ${msg["what"]?.jsonPrimitive?.content}")
                        }
                    }
                } finally {
                    if (sessions[id] === this) {
                        sessions.remove(id)
                        val t = System.currentTimeMillis()
                        SpikeState.updateClient(id) { it!!.copy(connected = false, disconnectedAt = t) }
                        SpikeState.log("$name disconnected")
                    }
                }
            }
            get("/{path...}") {
                var path = call.parameters.getAll("path")?.joinToString("/").orEmpty()
                if (path.isEmpty()) path = "index.html"
                if (path.contains("..")) return@get call.respondText("no", status = HttpStatusCode.BadRequest)
                val bytes = runCatching { context.assets.open(path).use { it.readBytes() } }.getOrNull()
                    ?: return@get call.respondText("not found", status = HttpStatusCode.NotFound)
                call.response.header("Cache-Control", "no-cache")
                val type = if (path.endsWith(".webmanifest")) ContentType("application", "manifest+json") else ContentType.defaultForFilePath(path)
                call.respondBytes(bytes, type)
            }
        }
    }
}
