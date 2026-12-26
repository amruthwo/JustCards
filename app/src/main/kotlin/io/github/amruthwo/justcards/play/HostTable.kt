// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.play

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.core.BlanksGame
import io.github.amruthwo.justcards.core.pack.Packs
import io.github.amruthwo.justcards.core.Nudges
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Bots
import io.github.amruthwo.justcards.core.Engine
import io.github.amruthwo.justcards.core.Freestyle
import io.github.amruthwo.justcards.core.FreePlay
import io.github.amruthwo.justcards.core.Timeline
import io.github.amruthwo.justcards.core.Layouts
import io.github.amruthwo.justcards.core.Game
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Games
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.Reason
import io.github.amruthwo.justcards.core.Rotation
import io.github.amruthwo.justcards.core.Seating
import io.github.amruthwo.justcards.core.SaveFile
import io.github.amruthwo.justcards.core.Saves
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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
    private val timeline = Timeline(GameState.freestyle(0, emptyList()))
    /** Every guest at this table, seated or waiting (not the host). */
    private val roster = LinkedHashMap<String, Player>()
    /** When each seated player sat down, for "longest seated out". */
    private val since = HashMap<String, Long>()
    /** Players who asked (or were asked by the host) to sit out the next game. */
    private val sitOut = HashSet<String>()
    private val _waiting = MutableStateFlow<List<String>>(emptyList())
    /** Guests watching until a seat frees up, in queue order. */
    val waiting: StateFlow<List<String>> = _waiting.asStateFlow()
    fun player(id: String): Player? = roster[id] ?: _table.value.state.players.firstOrNull { it.id == id }
    fun waitingPlayers(): List<Player> = _waiting.value.mapNotNull { roster[it] }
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
            restored.snapshot.players.filter { it.id != HOST && !Bots.isBot(it.id) }.forEach { roster[it.id] = it; since[it.id] = 0L }
            nudgeBots()
        } else newTable()
        _choosing.value = game === Freestyle && actions.all(::seating)
    }

    /** People coming, going and changing names: not a game being played. */
    private fun seating(a: Action) = a is Action.Join || a is Action.Leave || a is Action.Rename

    fun hostPlayer() = Player(HOST, Settings.name.value.ifBlank { "Host" }, Settings.emoji.value, Settings.color.value)

    private val _choosing = MutableStateFlow(false)
    /**
     * No game has been picked for this table yet: the screen opens the games list. Underneath lies an untouched
     * free-play table, so guests can already sit down; it becomes a free-play game once someone plays on it.
     */
    val choosing: StateFlow<Boolean> = _choosing.asStateFlow()

    /** Clears the table for the next game to be picked (End game, stopping hosting, a new table). */
    @Synchronized
    fun clearTable() { newTable(Freestyle); _choosing.value = true }

    /** The host picked [game] in the list. */
    @Synchronized
    fun pick(game: Game) { _choosing.value = false; newTable(game) }

    /** The game being played now. */
    val game: Game get() = Games.byId(_table.value.state.game)

    /**
     * Starts [game] (by default the current one again) with a fresh shuffle, seating everyone at the table in
     * their current order, host first. A game with fewer seats than players seats the first ones; the rest
     * watch. Their connections are untouched.
     */
    @Synchronized
    fun newTable(game: Game = this.game, seed: Long = System.nanoTime()) {
        val old = if (::start.isInitialized) _table.value.state else null
        val hostPlays = Settings.hostPlays.value
        val seated = (old?.players.orEmpty().filter { it.id != HOST && it.id in roster && it.id !in sitOut }.map { roster.getValue(it.id) })
            .let { if (hostPlays) listOf(hostPlayer()) + it else it }
        // Anyone in the roster but neither seated nor queued (a solo game was on, or they sat out) waits at the front.
        val queued = _waiting.value.filter { it in roster }
        val loose = roster.keys.filter { id -> seated.none { it.id == id } && id !in queued && id !in sitOut }
        val waitingNow = (loose + queued).mapNotNull { roster[it] }
        val (players, queue) = Seating.next(
            seated, waitingNow, seatsFor(game), Settings.rotation.value, since,
            old?.winners.orEmpty(), if (hostPlays) setOf(HOST) else emptySet(),
        )
        val now = System.currentTimeMillis()
        players.forEach { since.putIfAbsent(it.id, now) }
        // The host's seating plan: people in the order they sit round the table, so turns go round the same way.
        val ordered = players.sortedBy { p -> seatOrder.indexOf(p.id).let { if (it < 0) Int.MAX_VALUE else it } }
        since.keys.retainAll(players.map { it.id }.toSet())
        _waiting.value = queue.map { it.id } + sitOut.filter { it in roster && it !in queue.map { q -> q.id } }
        sitOut.clear()
        // Empty seats in games that need them all go to computer players.
        val seats = Bots.fill(game, ordered, Settings.tableSize(game))
        // Free play: a saved layout if one is chosen, else an empty table with the chosen deck.
        start = if (game === Freestyle) Settings.chosenLayout()?.let { Layouts.start(seed, seats, it.copy(deck = Settings.freeDeck.value)) }
            ?: FreePlay.table(seed, seats, Settings.freeDeck.value) else if (game is BlanksGame) {
                // Fill-in-the-blank games: the points to win and the decks mixed in, chosen in the game list.
                val mix = if (game.parts.mix) Packs.mix(Settings.blanksMix(game), game) else null
                game.withGoal(game.setup(seed, seats, mix), Settings.blanksGoal(game))
            } else game.setup(seed, seats)
        actions.clear()
        _table.value = Table(start)
        save()
        nudgeBots()
    }

    private val main = Handler(Looper.getMainLooper())
    private val thinking = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** Working out a move can take a while (melds in a big hand), so never on the main thread, which draws the cards. */
    private val botMove = Runnable {
        if (_paused.value) return@Runnable
        val s = _table.value.state
        thinking.launch { Bots.next(s)?.let { botAct(s, it) } }
    }

    /** Plays a computer player's move, unless the table changed while it was thinking (then a new move is on its way). */
    @Synchronized
    private fun botAct(from: GameState, action: Action) { if (!_paused.value && _table.value.state === from) act(action) }

    /** Computer players move a moment after each change, so people can follow what happened. */
    private fun nudgeBots() {
        main.removeCallbacks(botMove)
        val s = _table.value.state
        if (!_paused.value && !s.over && s.players.any { Bots.isBot(it.id) }) main.postDelayed(botMove, Bots.delay(s))
    }

    /**
     * Turn order the host arranged (player ids). Players not in it sit after, as they came. Built from where people
     * sit ([ring]) and which way play goes ([clockwise]).
     */
    private var seatOrder: List<String> = emptyList()
    private val _clockwise = MutableStateFlow(true)
    /** Play goes clockwise round the table (to each player's left); false goes the other way. */
    val clockwise: StateFlow<Boolean> = _clockwise.asStateFlow()

    /** People seated now, in turn order, computer players left out. */
    fun seatedPeople(): List<Player> = _table.value.state.players.filter { !Bots.isBot(it.id) }

    /** Seat order and turn order are the same list going opposite ways round: the first player stays, the rest reverse. */
    private fun flip(order: List<String>) = order.take(1) + order.drop(1).reversed()

    /** The turn order planned for the next game, for everyone seated now. */
    private fun planned(): List<String> {
        val ids = seatedPeople().map { it.id }
        return seatOrder.filter { it in ids } + ids.filter { it !in seatOrder }
    }

    /** Where people sit, going clockwise from the first player: what the seating circle shows. */
    fun ring(): List<Player> {
        val byId = seatedPeople().associateBy { it.id }
        return planned().let { if (_clockwise.value) it else flip(it) }.mapNotNull { byId[it] }
    }

    /**
     * Host control: people sit in [order] (ids, clockwise from the first). Turns follow from the next game; if
     * nobody has moved yet in this one, it starts again at once with the new order.
     */
    @Synchronized
    fun arrange(order: List<String>) {
        val turns = if (_clockwise.value) order else flip(order)
        if (turns == planned() && seatOrder.isNotEmpty()) return
        seatOrder = turns
        apply()
    }

    /** Host control: play goes the other way round the table, from the next game (or now, if nobody has moved). */
    @Synchronized
    fun setClockwise(cw: Boolean) {
        if (cw == _clockwise.value) return
        val seats = ring().map { it.id }
        _clockwise.value = cw
        seatOrder = if (cw) seats else flip(seats)
        apply()
    }

    private fun apply() { if (actions.isEmpty()) newTable() else publishRoster() }

    /** Whether the seating plan differs from how people sit in the game being played. */
    fun seatingPending(): Boolean = seatOrder.isNotEmpty() && seatedPeople().map { it.id } != planned()

    /** Seats in [game]: its own maximum, or fewer if the host set a limit. */
    fun seatsFor(game: Game): Int = Settings.seatLimit.value.takeIf { it > 0 }?.coerceAtMost(game.players.last) ?: game.players.last

    /** How many people would play if a game started now: the host (if playing) and every guest. */
    fun candidates(): Int = roster.size + if (Settings.hostPlays.value) 1 else 0

    /** People seated now (not computer players). */
    fun people(): Int = _table.value.state.players.count { !Bots.isBot(it.id) }

    /** Host control: [id] goes to the front of the queue (seated at the next game). */
    @Synchronized
    fun nextIn(id: String) { _waiting.value = listOf(id) + (_waiting.value - id) }

    /** Host control: [id] sits out the next game (or, at a free-play table, stands up now and waits). */
    @Synchronized
    fun standUp(id: String) {
        val p = player(id) ?: return
        if (game === Freestyle && _table.value.state.players.any { it.id == id }) {
            act(Action.Leave(HOST, id)) // their cards go to the discard pile; act() forgets them, so put them back
            roster[id] = p
            _waiting.value = _waiting.value - id + id
        } else sitOut += id
        publishRoster()
    }

    /** Host control: seat a waiting guest now at a free-play table (in a game they are first in line). */
    @Synchronized
    fun sitDown(id: String) {
        val p = roster[id] ?: return
        if (game === Freestyle) {
            _waiting.value = _waiting.value - id
            sitOut -= id
            since[id] = System.currentTimeMillis()
            act(Action.Join(HOST, p))
        } else nextIn(id)
    }

    fun sitsOut(id: String) = id in sitOut

    /** Bumps the table so views (which carry the queue) are sent again. */
    private fun publishRoster() { _table.value = _table.value.copy(last = null) }

    /**
     * Takes over a table handed on by another host ([io.github.amruthwo.justcards.core.ServerMessage.TakeOver]):
     * ids are already changed so that this phone's seat is [HOST].
     */
    @Synchronized
    fun adopt(state: GameState, guests: List<Player>, queue: List<String>) {
        roster.clear(); since.clear(); sitOut.clear()
        guests.filter { it.id != HOST }.forEach { roster[it.id] = it; since[it.id] = 0L }
        _waiting.value = queue.filter { it in roster }
        start = state.copy(seq = 0)
        actions.clear()
        _paused.value = false
        _table.value = Table(start)
        save()
        nudgeBots()
    }

    /** What to hand to the next host: everyone with ids changed so that [newHost] becomes [HOST] and this phone [meAsGuest]. */
    @Synchronized
    fun handover(newHost: String, meAsGuest: String): Triple<GameState, List<Player>, List<String>> {
        val ids = mapOf(HOST to meAsGuest, newHost to HOST)
        val s = Seating.renameIds(_table.value.state, ids)
        val me = hostPlayer().copy(id = meAsGuest)
        val guests = (roster.values.filter { it.id != newHost } + me).map { it.copy(id = ids[it.id] ?: it.id) }
        return Triple(s, guests, _waiting.value.map { ids[it] ?: it })
    }

    fun setPaused(v: Boolean) { _paused.value = v; nudgeBots() }

    @Synchronized
    fun act(action: Action): Outcome {
        val admin = action is Action.Join || action is Action.Leave || action is Action.Rename
        if (_paused.value && !admin) return Outcome.Rejected(pausedReason)
        if (action is Action.Leave) { roster.remove(action.player); _waiting.value = _waiting.value - action.player; since.remove(action.player) }
        // The timeline keeps the steps Undo can take back; a table set any other way (new game, save, handover) starts it again.
        if (timeline.state !== _table.value.state) timeline.reset(_table.value.state)
        val o = timeline.apply(action)
        if (o is Outcome.Applied) {
            when (action) {
                is Action.Join -> roster[action.player.id] = action.player
                is Action.Rename -> roster[action.player]?.let { roster[action.player] = it.copy(name = action.name, emoji = action.emoji) }
                else -> {}
            }
            actions += action
            if (!seating(action)) _choosing.value = false
            _table.value = Table(o.state, o.summary)
            save()
            nudgeBots()
        }
        return o
    }

    /** Seats a guest, or updates their name and emoji if they changed. Returns their player id. */
    @Synchronized
    fun seat(id: String, name: String, emoji: String, color: Int): String {
        val s = _table.value.state
        val existing = s.players.firstOrNull { it.id == id }
        // A guest who didn't pick a color gets the next one round the table; one who picks a new one gets it.
        val c = if (color > 0) color else roster[id]?.color ?: existing?.color ?: ((roster.size % 9) + 1)
        val known = roster[id]
        val seatedNow = s.players.count { it.id != HOST } + if (s.players.any { it.id == HOST }) 1 else 0
        if (existing == null && known != null) {
            // Waiting (or watching a solo game): keep their place, just update the profile.
            roster[id] = known.copy(name = name, emoji = emoji, color = c)
            publishRoster()
        } else if (existing == null && (game !== Freestyle || seatedNow >= seatsFor(game))) {
            // A game is on, or the table is full: watch, and wait in line for the next game.
            roster[id] = Player(id, name, emoji, c)
            _waiting.value = _waiting.value - id + id
            publishRoster()
        } else if (existing == null) {
            since[id] = System.currentTimeMillis()
            act(Action.Join(HOST, Player(id, name, emoji, c)))
        } else if (existing.name != name || existing.emoji != emoji || existing.color != c) {
            roster[id] = existing.copy(name = name, emoji = emoji, color = c)
            act(Action.Rename(HOST, id, name, emoji, c))
        }
        return id
    }

    /**
     * Forgets every guest (stopping hosting without "Remember players"): the next table starts with the host alone,
     * and nobody sits down until they join again.
     */
    @Synchronized
    fun forgetPlayers() {
        roster.clear(); since.clear(); sitOut.clear()
        _waiting.value = emptyList()
        seatOrder = emptyList()
        clearTable()
    }

    private val nudgeLimit = Nudges.Limiter()
    private val _nudges = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Nudges for the host's own seat: who is reminding the host it's their turn. */
    val nudges: kotlinx.coroutines.flow.SharedFlow<String> = _nudges
    /** Sends a nudge on to a guest; set by the running HostServer. */
    @Volatile var deliverNudge: ((from: String, to: String) -> Unit)? = null

    /** [from] reminds [to] that it's their turn, if [Nudges.check] allows it now. */
    fun nudge(from: String, to: String): Boolean {
        if (Nudges.check(_table.value.state, from, to) != null) return false
        if (!synchronized(nudgeLimit) { nudgeLimit.take(from, to, System.currentTimeMillis()) }) return false
        if (to == HOST) _nudges.tryEmit(from) else deliverNudge?.invoke(from, to)
        return true
    }

    /** Brings the host's own seat in line with the profile after a change in settings. */
    fun updateHost() {
        val me = hostPlayer()
        val p = _table.value.state.players.firstOrNull { it.id == HOST }
        if (p != null && (p.name != me.name || p.emoji != me.emoji || (me.color > 0 && p.color != me.color))) act(Action.Rename(HOST, HOST, me.name, me.emoji, me.color))
    }

    private fun save() {
        val save = SaveFile(savedAt = System.currentTimeMillis(), rules = start.game, start = start, actions = actions.toList(), snapshot = _table.value.state)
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** The host's table plus the game as the host's seat sees it. */
    override val table: StateFlow<Table> = HostTable.table
        .map { t -> t.copy(game = Games.byId(t.state.game).takeIf { it !== Freestyle }?.view(t.state, HostTable.HOST), waiting = HostTable.waitingPlayers(), ccw = !HostTable.clockwise.value) }
        .stateIn(scope, SharingStarted.Eagerly, HostTable.table.value.let { t -> t.copy(game = Games.byId(t.state.game).takeIf { it !== Freestyle }?.view(t.state, HostTable.HOST)) })
    override val paused = HostTable.paused
    override val link: StateFlow<Link> = MutableStateFlow(Link.Live)
    override fun act(action: Action, rejected: (Reason) -> Unit) {
        val o = HostTable.act(action)
        if (o is Outcome.Rejected) main.post { rejected(o.reason) }
    }
    override val nudges = HostTable.nudges
    override fun nudge(to: String) { HostTable.nudge(HostTable.HOST, to) }
}
