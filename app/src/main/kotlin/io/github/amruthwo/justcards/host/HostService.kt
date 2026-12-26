// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.host

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import io.github.amruthwo.justcards.MainActivity
import io.github.amruthwo.justcards.R
import io.github.amruthwo.justcards.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.SupervisorJob
import io.github.amruthwo.justcards.play.LocalTable
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import io.github.amruthwo.justcards.core.JoinCode
import io.github.amruthwo.justcards.play.HostTable

/**
 * Keeps the game server running while the app is in the background or the screen is off: a connectedDevice
 * foreground service, plus wake and Wi-Fi locks unless the user turned them off (Phase 0 findings).
 */
class HostService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var lockWatcher: Job? = null
    private var advertiser: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Settings.setWasHosting(false)
            // Stopped on purpose: unless the host asked to remember players, close the table for everyone.
            if (!Settings.rememberPlayers.value) {
                if (Hosting.running.value) runCatching { Hosting.server(this).closeTable() }
                io.github.amruthwo.justcards.play.HostTable.forgetPlayers()
            }
            stopSelf(); return START_NOT_STICKY
        }
        if (Hosting.running.value) return START_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("host", getString(R.string.hosting_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, HostService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "host")
            .setSmallIcon(R.drawable.ic_stat_cards)
            .setContentTitle(getString(R.string.hosting_title))
            .setContentText(getString(R.string.hosting_body))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop_hosting), stop).build())
            .setOngoing(true)
            .build()
        try {
            ServiceCompat.startForeground(this, 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            Hosting.server(this).start()
            Hosting.setRunning(true, null)
        } catch (e: Exception) {
            Log.w("HostService", "could not start hosting", e)
            Hosting.setRunning(false, e.message ?: e.javaClass.simpleName)
            stopSelf()
            return START_NOT_STICKY
        }
        lockWatcher = scope.launch { Settings.holdLocks.collect { applyLocks(it) } }
        Settings.setWasHosting(true)
        Mdns.start()
        // Tell the network about the game; the join list on other phones shows who is playing.
        advertiser = scope.launch {
            combine(HostTable.table, HostTable.choosing) { t, choosing -> (if (choosing) "Picking a game" else HostTable.game.name) to t.state.players.map { it.name } }
                .distinctUntilChanged()
                .collect { (game, names) ->
                    val code = Net.addresses().firstNotNullOfOrNull { JoinCode.encode(it.ip) }.orEmpty()
                    Discovery.advertise(GameInfo(HostTable.hostPlayer().name, game, names, code))
                }
        }
        return START_STICKY
    }

    private fun applyLocks(want: Boolean) {
        if (want && wake == null) {
            wake = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "justcards:host").apply { acquire() }
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "justcards:host").apply { acquire() }
        } else if (!want) releaseLocks()
    }

    private fun releaseLocks() {
        runCatching { wake?.release() }; wake = null
        runCatching { wifi?.release() }; wifi = null
    }

    override fun onDestroy() {
        lockWatcher?.cancel()
        advertiser?.cancel()
        Discovery.stopAdvertising()
        Mdns.stop()
        Hosting.server(this).stop()
        releaseLocks()
        Hosting.setRunning(false, null)
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "stop"
        fun start(c: Context) = c.startForegroundService(Intent(c, HostService::class.java))
        /** Stops hosting on purpose (unlike being killed, after which the app offers to resume). */
        fun stop(c: Context) {
            Settings.setWasHosting(false)
            c.startService(Intent(c, HostService::class.java).setAction(ACTION_STOP))
        }
    }
}

/** App-wide hosting state. */
object Hosting {
    private var srv: HostServer? = null
    private val _running = MutableStateFlow(false)
    private val _error = MutableStateFlow<String?>(null)
    val running: StateFlow<Boolean> = _running.asStateFlow()
    val error: StateFlow<String?> = _error.asStateFlow()

    fun server(c: Context) = srv ?: HostServer(c.applicationContext).also { srv = it }
    private var localTable: LocalTable? = null
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The host's own seat, as a [io.github.amruthwo.justcards.play.TableSource] for the table screen. */
    fun local(c: Context): LocalTable = localTable ?: LocalTable(
        server(c).guests.map { g -> setOf(HostTable.HOST) + g.values.filter { it.connected }.map { it.player } }
            .stateIn(appScope, SharingStarted.Eagerly, setOf(HostTable.HOST)),
    ).also { localTable = it }
    fun setRunning(r: Boolean, e: String?) { _running.value = r; _error.value = e }
}
