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
    /** Profile picture: an emoji on a coloured circle (index into design avatarColors, 0 = let the host pick). */
    val emoji: StateFlow<String> = _emoji.asStateFlow()
    val color: StateFlow<Int> = _color.asStateFlow()
    /** How long a disconnected guest keeps their seat before their cards go back (0 = forever). */
    val awayMinutes: StateFlow<Int> = _awayMinutes.asStateFlow()
    private val _hints = MutableStateFlow(true)
    /** Beginner hints in games: a suggestion line and highlighted cards. */
    val hints: StateFlow<Boolean> = _hints.asStateFlow()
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
        clientId = prefs.getString("clientId", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(16)
            .also { prefs.edit().putString("clientId", it).apply() }
    }

    fun setTheme(v: String) { _theme.value = v; prefs.edit().putString("theme", v).apply() }
    fun setFourColor(v: Boolean) { _fourColor.value = v; prefs.edit().putBoolean("fourColor", v).apply() }
    fun setName(v: String) { _name.value = v.trim().take(24); prefs.edit().putString("name", _name.value).apply() }
    /** True from the moment hosting starts until it is stopped on purpose: if the app was killed, offer to resume. */
    val wasHosting: Boolean get() = prefs.getBoolean("wasHosting", false)
    fun setWasHosting(v: Boolean) { prefs.edit().putBoolean("wasHosting", v).apply() }
    fun setEmoji(v: String) { _emoji.value = v; prefs.edit().putString("emoji", v).apply() }
    fun setColor(v: Int) { _color.value = v; prefs.edit().putInt("color", v).apply() }
    fun setAwayMinutes(v: Int) { _awayMinutes.value = v; prefs.edit().putInt("awayMinutes", v).apply() }
    fun setHints(v: Boolean) { _hints.value = v; prefs.edit().putBoolean("hints", v).apply() }
    fun setHoldLocks(v: Boolean) { _holdLocks.value = v; prefs.edit().putBoolean("holdLocks", v).apply() }
}
