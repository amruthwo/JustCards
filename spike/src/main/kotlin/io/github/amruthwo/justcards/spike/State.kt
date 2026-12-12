// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.spike

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One browser (or app) that has joined, keyed by the id it keeps in localStorage. */
data class Client(
    val id: String,
    val name: String,
    val userAgent: String,
    val remote: String,
    val connected: Boolean,
    val connects: Int,
    val lastGapMs: Long?,
    val longestGapMs: Long,
    val rttMs: Long?,
    val lastSeen: Long,
    val disconnectedAt: Long?,
)

/** Everything the spike screen shows. Plain singletons: this is throwaway code. */
object SpikeState {
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    val running = MutableStateFlow(false)
    val port = MutableStateFlow(0)
    val serverError = MutableStateFlow<String?>(null)
    val code = MutableStateFlow((100000..999999).random().toString())
    val holdLocks = MutableStateFlow(true)
    val mdnsName = "justcards.local"
    val mdnsQueries = MutableStateFlow(0)
    val mdnsAnswers = MutableStateFlow(0)

    private val _clients = MutableStateFlow<Map<String, Client>>(emptyMap())
    val clients: StateFlow<Map<String, Client>> = _clients
    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log
    val reports = MutableStateFlow(0)

    fun log(msg: String) {
        android.util.Log.i("JCSpike", msg)
        _log.update { (listOf("${fmt.format(Date())}  $msg") + it).take(300) }
    }

    fun updateClient(id: String, f: (Client?) -> Client) = _clients.update { it + (id to f(it[id])) }
}
