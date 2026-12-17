// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.play

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.CLOSE_CLOSED
import io.github.amruthwo.justcards.core.CLOSE_REMOVED
import io.github.amruthwo.justcards.core.CLOSE_REPLACED
import io.github.amruthwo.justcards.core.ClientMessage
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Masker
import io.github.amruthwo.justcards.core.PROTOCOL_VERSION
import io.github.amruthwo.justcards.core.Reason
import io.github.amruthwo.justcards.core.ServerMessage
import io.github.amruthwo.justcards.core.Wire
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Who this device is when it sits at someone else's table. */
data class Profile(val client: String, val name: String, val emoji: String, val color: Int)

/**
 * A seat at another phone's table, over the same WebSocket protocol the browsers use. Reconnects by itself
 * (Android keeps running in the background, unlike a locked iPhone) until the host removes this seat, another
 * window takes it, or [leave] is called. Hidden cards arrive without faces; [Masker] gives them stand-in ids.
 */
class GuestTable(host: String, port: Int, private val profile: Profile) : TableSource {
    /** Where the host is: changes when hosting moves to another phone. */
    @Volatile var host: String = host
        private set
    @Volatile var port: Int = port
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private val client = HttpClient(CIO) {
        install(WebSockets) { pingIntervalMillis = 5_000 }
        install(HttpTimeout) { connectTimeoutMillis = 3_000 }
    }
    private val masker = Masker()
    private val _nudges = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    override val nudges: kotlinx.coroutines.flow.Flow<String> = _nudges
    override fun nudge(to: String) { outbox.trySend(ClientMessage.Nudge(to)) }

    /**
     * Who we are now: the profile as it stands in settings, so a name changed since joining isn't undone. Each hello
     * on reconnecting used to carry the name from when we joined, and the host took that as a rename back.
     */
    private fun current() = profile.copy(
        name = io.github.amruthwo.justcards.Settings.name.value.ifBlank { profile.name },
        emoji = io.github.amruthwo.justcards.Settings.emoji.value,
        color = io.github.amruthwo.justcards.Settings.color.value,
    )
    private val outbox = Channel<ClientMessage>(Channel.UNLIMITED)
    private val pending = ConcurrentHashMap<Int, (Reason) -> Unit>()
    private val nextId = AtomicInteger(1)
    private var job: Job? = null
    @Volatile private var you: String? = null
    @Volatile private var rejoinNext = false

    private val _table = MutableStateFlow(Table(GameState(0, 0, 0, emptyMap(), emptyList(), emptyList())))
    private val _online = MutableStateFlow<Set<String>>(emptySet())
    private val _paused = MutableStateFlow(false)
    private val _link = MutableStateFlow<Link>(Link.Connecting(SystemClock.elapsedRealtime()))
    /** True once the first view has arrived. */
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    override val me: String get() = you ?: ("w" + profile.client.filter { it.isLetterOrDigit() }.take(10))
    override val isHost = false
    override val table: StateFlow<Table> = _table.asStateFlow()
    override val online: StateFlow<Set<String>> = _online.asStateFlow()
    override val paused: StateFlow<Boolean> = _paused.asStateFlow()
    override val link: StateFlow<Link> = _link.asStateFlow()

    fun start() {
        if (job?.isActive == true) return
        // Pack cards at this table are drawn from the host's packs.
        io.github.amruthwo.justcards.ui.cards.PackArt.forgetRemote()
        io.github.amruthwo.justcards.ui.cards.PackArt.remote = { "http://${this.host}:${this.port}" }
        job = scope.launch { run() }
    }

    /** Sit down again after the host removed this seat, or take it back from another window. */
    fun rejoin() {
        rejoinNext = (_link.value as? Link.Closed)?.code == "removed"
        _link.value = Link.Connecting(SystemClock.elapsedRealtime())
        job?.cancel()
        job = scope.launch { run() }
    }

    /** Connects again, saying hello afresh: after this device became the table, or stopped being it. */
    fun reconnect() {
        _link.value = Link.Connecting(SystemClock.elapsedRealtime())
        job?.cancel()
        job = scope.launch { run() }
    }

    fun leave() {
        io.github.amruthwo.justcards.ui.cards.PackArt.forgetRemote()
        _link.value = Link.Closed("left", "You left the table.")
        job?.cancel()
        scope.launch { client.close(); scope.cancel() }
    }

    override fun act(action: Action, rejected: (Reason) -> Unit) {
        val a = Masker.unmask(_table.value.state, action)
        if (a == null) { main.post { rejected(Reason("unsupported", "That can't be done from here.")) }; return }
        val id = nextId.getAndIncrement()
        pending[id] = rejected
        outbox.trySend(ClientMessage.Act(id, a))
    }

    private suspend fun run() {
        var failures = 0
        var lostAt = SystemClock.elapsedRealtime()
        while (true) {
            var closed: Link.Closed? = null
            var movedNow = false
            try {
                client.webSocket(host = host, port = port, path = "/ws") {
                    send(Frame.Text(Wire.encode(current().let { me -> ClientMessage.Hello(PROTOCOL_VERSION, me.client, me.name, me.emoji, rejoinNext, me.color,
                        screen = io.github.amruthwo.justcards.Settings.tableMode.value, app = "android") })))
                    rejoinNext = false
                    val sender = launch { for (m in outbox) send(Frame.Text(Wire.encode(m))) }
                    try {
                        for (frame in incoming) {
                            val text = (frame as? Frame.Text)?.readText() ?: continue
                            val m = runCatching { Wire.decodeServer(text) }.getOrElse { Log.d(TAG, "bad message: ${it.message}"); continue }
                            when (m) {
                                is ServerMessage.Welcome -> { you = m.you; masker.reset(); show(m.view); failures = 0; _link.value = Link.Live }
                                is ServerMessage.View -> show(m.view)
                                is ServerMessage.Rejected -> pending.remove(m.id)?.let { cb -> main.post { cb(m.reason) } }
                                is ServerMessage.Pong -> {}
                                is ServerMessage.Nudge -> _nudges.tryEmit(m.from)
                                is ServerMessage.Error -> closed = Link.Closed(m.code, m.message)
                                is ServerMessage.Moved -> {
                                    // Hosting moved: reconnect to the new host straight away, same seat.
                                    Log.i(TAG, "host moved to ${m.host}:${m.port}")
                                    host = m.host; port = m.port; failures = 0
                                    _hostAddress.value = m.host
                                    movedNow = true
                                    break
                                }
                                is ServerMessage.TakeOver -> main.post { onTakeOver?.invoke(m) }
                            }
                        }
                    } finally { sender.cancel() }
                    val reason = if (movedNow) null else closeReason.await()
                    when (reason?.code) {
                        CLOSE_REMOVED -> closed = Link.Closed("removed", "The host removed you from the table.")
                        CLOSE_REPLACED -> closed = Link.Closed("replaced", "This seat is open somewhere else.")
                        CLOSE_CLOSED -> closed = Link.Closed("closed", "The host stopped hosting and closed the table.")
                    }
                    runCatching { close(CloseReason(CloseReason.Codes.NORMAL, "")) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "connection to $host failed: ${e.message}")
            }
            closed?.let { _link.value = it; return }
            if (movedNow) continue
            if (_link.value is Link.Live) lostAt = SystemClock.elapsedRealtime()
            _link.value = Link.Connecting(lostAt)
            failures++
            delay(minOf(500L * failures, 3_000L))
        }
    }

    /** Called (on the main thread) when the host hands this phone the table. */
    var onTakeOver: ((ServerMessage.TakeOver) -> Unit)? = null
    private val _hostAddress = MutableStateFlow(host)
    /** Where the host is now (changes when hosting moves). */
    val hostAddress: StateFlow<String> = _hostAddress.asStateFlow()

    /** Tells the old host this phone is now hosting at [address]:[hostPort], so everyone can follow. */
    fun reportHosting(address: String, hostPort: Int) { outbox.trySend(ClientMessage.Hosting(address, hostPort)) }

    /** Stops this connection without leaving the seat (this phone has become the host). */
    fun detach() {
        job?.cancel()
        scope.launch { client.close(); scope.cancel() }
    }

    private fun show(v: io.github.amruthwo.justcards.core.PlayerView) {
        val state = masker.apply(v)
        _table.value = Table(state, v.last, v.game, v.waiting.orEmpty(), v.ccw)
        _online.value = v.online?.toSet() ?: v.players.map { it.id }.toSet()
        _paused.value = v.paused
        _ready.value = true
    }

    companion object { private const val TAG = "GuestTable" }
}
