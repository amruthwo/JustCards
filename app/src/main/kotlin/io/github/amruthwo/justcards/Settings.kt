// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Small user preferences, kept in SharedPreferences and exposed as flows for Compose. */
object Settings {
    private lateinit var prefs: SharedPreferences
    private val _theme = MutableStateFlow("classic")
    private val _fourColor = MutableStateFlow(false)
    private val _name = MutableStateFlow("")
    private val _holdLocks = MutableStateFlow(true)
    val theme: StateFlow<String> = _theme.asStateFlow()
    val fourColor: StateFlow<Boolean> = _fourColor.asStateFlow()
    val name: StateFlow<String> = _name.asStateFlow()
    /** Keep the CPU and Wi-Fi awake while hosting, so guests stay connected with the screen off. */
    val holdLocks: StateFlow<Boolean> = _holdLocks.asStateFlow()
    private val _emoji = MutableStateFlow("🙂")
    private val _color = MutableStateFlow(0)
    private val _awayMinutes = MutableStateFlow(10)
    /** Profile picture: an emoji on a colored circle (index into design avatarColors, 0 = let the host pick). */
    val emoji: StateFlow<String> = _emoji.asStateFlow()
    val color: StateFlow<Int> = _color.asStateFlow()
    /** How long a disconnected guest keeps their seat before their cards go back (0 = forever). */
    val awayMinutes: StateFlow<Int> = _awayMinutes.asStateFlow()
    private val _hints = MutableStateFlow(true)
    /** Beginner hints in games: a suggestion line and highlighted cards. */
    val hints: StateFlow<Boolean> = _hints.asStateFlow()
    private val _sound = MutableStateFlow(true)
    private val _haptics = MutableStateFlow(true)
    private val _shake = MutableStateFlow(true)
    val sound: StateFlow<Boolean> = _sound.asStateFlow()
    val haptics: StateFlow<Boolean> = _haptics.asStateFlow()
    /** Shake the phone to shuffle the deck (free play), and the screen gives a little shake on your turn. */
    val shake: StateFlow<Boolean> = _shake.asStateFlow()
    private val _hostPlays = MutableStateFlow(true)
    /** Off = table mode: the host's phone shows the shared table and doesn't take a seat in the next game. */
    val hostPlays: StateFlow<Boolean> = _hostPlays.asStateFlow()
    private val _rotation = MutableStateFlow(io.github.amruthwo.justcards.core.Rotation.STAY)
    val rotation: StateFlow<io.github.amruthwo.justcards.core.Rotation> = _rotation.asStateFlow()
    private val _freeDeck = MutableStateFlow("standard")
    /** The deck free play starts with ([io.github.amruthwo.justcards.core.FreePlay.choices]). */
    val freeDeck: StateFlow<String> = _freeDeck.asStateFlow()
    private val _layouts = MutableStateFlow<List<io.github.amruthwo.justcards.core.SavedLayout>>(emptyList())
    /** Free-play layouts saved on this device, newest first ([io.github.amruthwo.justcards.core.Layouts]). */
    val layouts: StateFlow<List<io.github.amruthwo.justcards.core.SavedLayout>> = _layouts.asStateFlow()
    private val _freeLayout = MutableStateFlow<String?>(null)
    /** The layout free play starts from (its id), or null for an empty table with [freeDeck]. */
    val freeLayout: StateFlow<String?> = _freeLayout.asStateFlow()
    /** The chosen layout, if it still exists. */
    fun chosenLayout() = _freeLayout.value?.let { id -> _layouts.value.firstOrNull { it.id == id } }
    private val _added = MutableStateFlow<Set<String>>(emptySet())
    /** Games added from House of Cards (games after 0.5.0 are listed only once added; see core Store.listed). */
    val added: StateFlow<Set<String>> = _added.asStateFlow()
    fun setAdded(id: String, on: Boolean) {
        val next = if (on) _added.value + id else _added.value - id
        _added.value = next
        prefs.edit().putStringSet("added", next).apply()
    }
    /** Fill-in-the-blank games: points to win for [game] (0 = keep playing), and the text decks mixed in. */
    fun blanksGoal(game: io.github.amruthwo.justcards.core.BlanksGame): Int = prefs.getInt("goal:${game.id}", game.parts.goal)
    fun setBlanksGoal(game: io.github.amruthwo.justcards.core.BlanksGame, v: Int) { prefs.edit().putInt("goal:${game.id}", v).apply() }
    fun blanksMix(game: io.github.amruthwo.justcards.core.BlanksGame): Set<String> = prefs.getStringSet("mix:${game.id}", emptySet())?.toSet().orEmpty()
    fun setBlanksMix(game: io.github.amruthwo.justcards.core.BlanksGame, v: Set<String>) { prefs.edit().putStringSet("mix:${game.id}", v).apply() }
    private val _gameSort = MutableStateFlow("group")
    /** How the game list is ordered: "group", "name" or "players". */
    val gameSort: StateFlow<String> = _gameSort.asStateFlow()

    private val _adultPacks = MutableStateFlow(false)
    /** Packs rated for adults show in the game list (they are hidden until this is turned on). */
    val adultPacks: StateFlow<Boolean> = _adultPacks.asStateFlow()

    private val _seatLimit = MutableStateFlow(0)
    /** Most players seated in a game (0 = as many as the game allows). */
    val seatLimit: StateFlow<Int> = _seatLimit.asStateFlow()
    private val _playersSide = MutableStateFlow(true)
    /** On a big screen, the players panel stays open beside the table (the people button hides it). */
    val playersSide: StateFlow<Boolean> = _playersSide.asStateFlow()
    private val _tableMode = MutableStateFlow(false)
    /** Joining someone's table as the shared table screen (no seat, no hand). The host's own is [hostPlays] off. */
    val tableMode: StateFlow<Boolean> = _tableMode.asStateFlow()
    private val _seatPlaces = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** On this device as a table screen: where people moved seats round the edge (player id to place, Seats). */
    val seatPlaces: StateFlow<Map<String, Int>> = _seatPlaces.asStateFlow()
    private val _autoUpdate = MutableStateFlow(true)
    val autoUpdate: StateFlow<Boolean> = _autoUpdate.asStateFlow()
    private val _lens = MutableStateFlow(true)
    /** The magnifying glass on the table screen (ui/Lens.kt). */
    val lens: StateFlow<Boolean> = _lens.asStateFlow()
    private val _largePrint = MutableStateFlow(false)
    /** Large-print cards: big corner index, one big rank and suit in the middle (CardPainter LARGE). */
    val largePrint: StateFlow<Boolean> = _largePrint.asStateFlow()
    private val _turnAlert = MutableStateFlow("click")
    /** What happens when it becomes your turn: "click", "doorbell", "buzz" (vibrate only) or "none". */
    val turnAlert: StateFlow<String> = _turnAlert.asStateFlow()
    private val _rememberPlayers = MutableStateFlow(false)
    /** Keep the players when hosting stops, so they sit down again at the next table (off: stopping clears them). */
    val rememberPlayers: StateFlow<Boolean> = _rememberPlayers.asStateFlow()
    /** This device's id when it joins someone else's table: keeps its seat across reconnects. */
    lateinit var clientId: String
        private set

    fun init(c: Context) {
        prefs = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _theme.value = prefs.getString("theme", "classic")!!
        _fourColor.value = prefs.getBoolean("fourColor", false)
        _name.value = prefs.getString("name", "")!!
        _holdLocks.value = prefs.getBoolean("holdLocks", true)
        _emoji.value = prefs.getString("emoji", "🙂")!!
        _color.value = prefs.getInt("color", 0)
        _awayMinutes.value = prefs.getInt("awayMinutes", 10)
        _hints.value = prefs.getBoolean("hints", true)
        _hostPlays.value = prefs.getBoolean("hostPlays", true)
        _sound.value = prefs.getBoolean("sound", true)
        _haptics.value = prefs.getBoolean("haptics", true)
        _shake.value = prefs.getBoolean("shake", true)
        _rotation.value = runCatching { io.github.amruthwo.justcards.core.Rotation.valueOf(prefs.getString("rotation", "STAY")!!) }.getOrDefault(io.github.amruthwo.justcards.core.Rotation.STAY)
        _seatLimit.value = prefs.getInt("seatLimit", 0)
        _gameSort.value = prefs.getString("gameSort", "group") ?: "group"
        _added.value = prefs.getStringSet("added", emptySet())?.toSet().orEmpty()
        _freeDeck.value = prefs.getString("freeDeck", "standard") ?: "standard"
        _layouts.value = io.github.amruthwo.justcards.core.Layouts.decode(prefs.getString("layouts", null))
        _freeLayout.value = prefs.getString("freeLayout", null)?.takeIf { id -> _layouts.value.any { it.id == id } }
        _adultPacks.value = prefs.getBoolean("adultPacks", false)
        _rememberPlayers.value = prefs.getBoolean("rememberPlayers", false)
        _turnAlert.value = prefs.getString("turnAlert", "click") ?: "click"
        _autoUpdate.value = prefs.getBoolean("autoUpdate", true)
        _lens.value = prefs.getBoolean("lens", true)
        _largePrint.value = prefs.getBoolean("largePrint", false)
        _tableMode.value = prefs.getBoolean("tableMode", false)
        _playersSide.value = prefs.getBoolean("playersSide", true)
        _seatPlaces.value = prefs.getString("seatPlaces", "").orEmpty().split(",").mapNotNull { kv ->
            kv.substringAfterLast("=", "").toIntOrNull()?.let { kv.substringBeforeLast("=") to it }
        }.toMap()
        clientId = prefs.getString("clientId", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(16)
            .also { prefs.edit().putString("clientId", it).apply() }
    }

    fun setTheme(v: String) { _theme.value = v; prefs.edit().putString("theme", v).apply() }
    fun setFourColor(v: Boolean) { _fourColor.value = v; prefs.edit().putBoolean("fourColor", v).apply() }
    fun setName(v: String) { _name.value = v.trim().take(24); prefs.edit().putString("name", _name.value).apply() }
    /** True from the moment hosting starts until it is stopped on purpose: if the app was killed, offer to resume. */
    val wasHosting: Boolean get() = prefs.getBoolean("wasHosting", false)
    /** The welcome tour has been seen (or skipped) once. */
    val seenWelcome: Boolean get() = prefs.getBoolean("seenWelcome", false)
    fun setSeenWelcome(v: Boolean) { prefs.edit().putBoolean("seenWelcome", v).apply() }
    fun setWasHosting(v: Boolean) { prefs.edit().putBoolean("wasHosting", v).apply() }
    fun setEmoji(v: String) { _emoji.value = v; prefs.edit().putString("emoji", v).apply() }
    fun setColor(v: Int) { _color.value = v; prefs.edit().putInt("color", v).apply() }
    fun setAwayMinutes(v: Int) { _awayMinutes.value = v; prefs.edit().putInt("awayMinutes", v).apply() }
    fun setSound(v: Boolean) { _sound.value = v; prefs.edit().putBoolean("sound", v).apply() }
    fun setHaptics(v: Boolean) { _haptics.value = v; prefs.edit().putBoolean("haptics", v).apply() }
    fun setShake(v: Boolean) { _shake.value = v; prefs.edit().putBoolean("shake", v).apply() }
    fun setHostPlays(v: Boolean) { _hostPlays.value = v; prefs.edit().putBoolean("hostPlays", v).apply() }
    fun setRotation(v: io.github.amruthwo.justcards.core.Rotation) { _rotation.value = v; prefs.edit().putString("rotation", v.name).apply() }
    fun setAdultPacks(v: Boolean) { _adultPacks.value = v; prefs.edit().putBoolean("adultPacks", v).apply() }
    fun setFreeDeck(v: String) { _freeDeck.value = v; prefs.edit().putString("freeDeck", v).apply() }
    fun setFreeLayout(id: String?) { _freeLayout.value = id; prefs.edit().putString("freeLayout", id).apply() }
    /** Keeps [l] (first in the list, replacing one with the same name), up to [io.github.amruthwo.justcards.core.Layouts.MAX]. */
    fun addLayout(l: io.github.amruthwo.justcards.core.SavedLayout) {
        val next = (listOf(l) + _layouts.value.filter { !it.name.equals(l.name, ignoreCase = true) }).take(io.github.amruthwo.justcards.core.Layouts.MAX)
        _layouts.value = next
        prefs.edit().putString("layouts", io.github.amruthwo.justcards.core.Layouts.encode(next)).apply()
        if (_freeLayout.value != null && next.none { it.id == _freeLayout.value }) setFreeLayout(null)
    }
    fun deleteLayout(id: String) {
        val next = _layouts.value.filter { it.id != id }
        _layouts.value = next
        prefs.edit().putString("layouts", io.github.amruthwo.justcards.core.Layouts.encode(next)).apply()
        if (_freeLayout.value == id) setFreeLayout(null)
    }
    fun setGameSort(v: String) { _gameSort.value = v; prefs.edit().putString("gameSort", v).apply() }
    fun setSeatLimit(v: Int) { _seatLimit.value = v; prefs.edit().putInt("seatLimit", v).apply() }
    /** How many seats the host chose for [game] with computer players (0 = the game's usual number). */
    fun tableSize(game: io.github.amruthwo.justcards.core.Game): Int = prefs.getInt("seats:${game.id}", 0).takeIf { it > 0 } ?: game.fillTo
    fun setTableSize(game: io.github.amruthwo.justcards.core.Game, n: Int) { prefs.edit().putInt("seats:${game.id}", n).apply() }
    fun setPlayersSide(v: Boolean) { _playersSide.value = v; prefs.edit().putBoolean("playersSide", v).apply() }
    fun setTableMode(v: Boolean) { _tableMode.value = v; prefs.edit().putBoolean("tableMode", v).apply() }
    fun setSeatPlaces(v: Map<String, Int>) {
        _seatPlaces.value = v
        prefs.edit().putString("seatPlaces", v.entries.joinToString(",") { "${it.key}=${it.value}" }).apply()
    }
    /** Look for a newer version on GitHub when the app opens (Updater.autoCheck). */
    fun setAutoUpdate(v: Boolean) { _autoUpdate.value = v; prefs.edit().putBoolean("autoUpdate", v).apply() }
    /** The last answer from GitHub: when, and the newer version it had (null = none). Kept so the home screen shows it at once. */
    val updateCheckedAt: Long get() = prefs.getLong("updateCheckedAt", 0)
    val updateFound: Triple<String, String, String>? get() = prefs.getString("updateVersion", null)?.let { Triple(it, prefs.getString("updateApk", "")!!, prefs.getString("updatePage", "")!!) }
    fun setUpdateAnswer(at: Long, version: String?, apk: String?, page: String?) {
        prefs.edit().putLong("updateCheckedAt", at).putString("updateVersion", version).putString("updateApk", apk).putString("updatePage", page).apply()
    }
    /** "Not now": which version was put off, and when. */
    val updateSnoozed: Pair<String?, Long> get() = prefs.getString("updateSnoozed", null) to prefs.getLong("updateSnoozedAt", 0)
    fun snoozeUpdate(version: String, at: Long) { prefs.edit().putString("updateSnoozed", version).putLong("updateSnoozedAt", at).apply() }
    fun setLens(v: Boolean) { _lens.value = v; prefs.edit().putBoolean("lens", v).apply() }
    fun setLargePrint(v: Boolean) { _largePrint.value = v; prefs.edit().putBoolean("largePrint", v).apply() }
    fun setTurnAlert(v: String) { _turnAlert.value = v; prefs.edit().putString("turnAlert", v).apply() }
    fun setRememberPlayers(v: Boolean) { _rememberPlayers.value = v; prefs.edit().putBoolean("rememberPlayers", v).apply() }
    fun setHints(v: Boolean) { _hints.value = v; prefs.edit().putBoolean("hints", v).apply() }
    fun setHoldLocks(v: Boolean) { _holdLocks.value = v; prefs.edit().putBoolean("holdLocks", v).apply() }
}
