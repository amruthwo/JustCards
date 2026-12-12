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

    fun init(c: Context) {
        prefs = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _theme.value = prefs.getString("theme", "classic")!!
        _fourColor.value = prefs.getBoolean("fourColor", false)
        _name.value = prefs.getString("name", "")!!
        _holdLocks.value = prefs.getBoolean("holdLocks", true)
    }

    fun setTheme(v: String) { _theme.value = v; prefs.edit().putString("theme", v).apply() }
    fun setFourColor(v: Boolean) { _fourColor.value = v; prefs.edit().putBoolean("fourColor", v).apply() }
    fun setName(v: String) { _name.value = v.trim().take(24); prefs.edit().putString("name", _name.value).apply() }
    fun setHoldLocks(v: Boolean) { _holdLocks.value = v; prefs.edit().putBoolean("holdLocks", v).apply() }
}
