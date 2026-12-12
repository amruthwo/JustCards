// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.spike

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
import androidx.core.app.ServiceCompat

/** Keeps the server alive with the screen off: foreground service, plus optional wake and Wi-Fi locks. */
class HostService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var multicast: WifiManager.MulticastLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (SpikeState.running.value) { applyLocks(); return START_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("host", "Hosting", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "host")
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("JC Spike is hosting")
            .setContentText("Code ${SpikeState.code.value}")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            ServiceCompat.startForeground(this, 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            SpikeState.log("Foreground service refused: ${e.message}")
            SpikeState.serverError.value = "Foreground service refused: ${e.message}"
        }
        try {
            val port = Spike.server(this).start()
            SpikeState.port.value = port
            SpikeState.running.value = true
            SpikeState.serverError.value = null
            Spike.mdns.start()
            Spike.discovery(this).advertise(port)
        } catch (e: Exception) {
            SpikeState.serverError.value = "Server failed: ${e.message}"
            SpikeState.log("Server failed: $e")
            stopSelf()
            return START_NOT_STICKY
        }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicast = wm.createMulticastLock("jc:mdns").apply { setReferenceCounted(false); acquire() }
        applyLocks()
        return START_STICKY
    }

    private fun applyLocks() {
        val want = SpikeState.holdLocks.value
        if (want && wake == null) {
            wake = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jc:host").apply { acquire() }
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "jc:host").apply { acquire() }
            SpikeState.log("Wake and Wi-Fi locks held")
        } else if (!want && wake != null) {
            releaseLocks()
            SpikeState.log("Wake and Wi-Fi locks released")
        }
    }

    private fun releaseLocks() {
        runCatching { wake?.release() }; wake = null
        runCatching { wifi?.release() }; wifi = null
    }

    override fun onDestroy() {
        Spike.discovery(this).stopAdvertising()
        Spike.mdns.stop()
        Spike.server(this).stop()
        releaseLocks()
        runCatching { multicast?.release() }
        SpikeState.running.value = false
        SpikeState.log("Hosting stopped")
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "stop"
    }
}

/** App-wide singletons for the spike. */
object Spike {
    private var srv: SpikeServer? = null
    private var disc: Discovery? = null
    val mdns = MdnsResponder()
    fun server(c: Context) = srv ?: SpikeServer(c.applicationContext).also { srv = it }
    fun discovery(c: Context) = disc ?: Discovery(c.applicationContext).also { disc = it }
}
