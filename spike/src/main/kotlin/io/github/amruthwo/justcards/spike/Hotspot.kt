// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.spike

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow

data class WifiCreds(val ssid: String, val pass: String) {
    /** The standard Wi-Fi QR payload that iPhone and Android cameras understand. */
    fun qr(): String {
        fun esc(s: String) = s.replace("""\""", """\\""").replace(";", """\;""").replace(",", """\,""").replace(":", """\:""").replace("\"", "\\\"")
        return "WIFI:T:WPA;S:${esc(ssid)};P:${esc(pass)};;"
    }
}

/**
 * Two ways for the host to make its own network (approach from Slackr / RTH):
 * - Wi-Fi Direct "autonomous group owner": a fixed name and password we choose, always at 192.168.49.1.
 * - LocalOnlyHotspot: Android picks a random name and password; address varies.
 * Apps cannot switch on the phone's regular hotspot; the user can, and the server listens on it too.
 */
object Hotspot {
    sealed interface State {
        data object Off : State
        data object Starting : State
        data class On(val kind: String, val creds: WifiCreds, val address: String?) : State
        data class Error(val message: String) : State
    }

    val state = MutableStateFlow<State>(State.Off)
    private val main = Handler(Looper.getMainLooper())
    private var p2p: WifiP2pManager? = null
    private var channel: WifiP2pManager.Channel? = null
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    fun permission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION

    private fun allowed(c: Context) = ContextCompat.checkSelfPermission(c, permission()) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun startWifiDirect(context: Context) {
        val app = context.applicationContext
        if (!allowed(app)) { state.value = State.Error("Allow Nearby devices first."); return }
        stop()
        state.value = State.Starting
        val creds = WifiCreds(
            "DIRECT-jc-JustCards-" + (1..4).map { "ABCDEFGHJKLMNPQRSTUVWXYZ".random() }.joinToString(""),
            (1..10).map { "abcdefghijkmnpqrstuvwxyz23456789".random() }.joinToString(""),
        )
        val mgr = p2p ?: (app.getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager).also { p2p = it }
        val ch = channel ?: mgr.initialize(app, Looper.getMainLooper()) { channel = null }.also { channel = it }
        val config = WifiP2pConfig.Builder()
            .setNetworkName(creds.ssid)
            .setPassphrase(creds.pass)
            .setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_AUTO)
            .enablePersistentMode(false)
            .build()
        mgr.removeGroup(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = create()
            override fun onFailure(reason: Int) = create()
            fun create() = mgr.createGroup(ch, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    main.postDelayed({
                        mgr.requestGroupInfo(ch) { g ->
                            state.value = if (g == null) State.Error("Group vanished")
                            else State.On("Wi-Fi Direct", WifiCreds(g.networkName ?: creds.ssid, g.passphrase ?: creds.pass), "192.168.49.1")
                            SpikeState.log("Wi-Fi Direct hotspot: ${(state.value as? State.On)?.creds?.ssid} (${g?.frequency} MHz)")
                        }
                    }, 1000)
                }
                override fun onFailure(reason: Int) { state.value = State.Error("Wi-Fi Direct failed (code $reason)") }
            })
        })
    }

    @SuppressLint("MissingPermission")
    fun startLocalOnly(context: Context) {
        val app = context.applicationContext
        if (!allowed(app)) { state.value = State.Error("Allow Nearby devices first."); return }
        stop()
        state.value = State.Starting
        val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        runCatching {
            wm.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(r: WifiManager.LocalOnlyHotspotReservation) {
                    reservation = r
                    val creds = if (Build.VERSION.SDK_INT >= 30) {
                        val cfg = r.softApConfiguration
                        val ssid = if (Build.VERSION.SDK_INT >= 33) cfg.wifiSsid?.toString()?.trim('"') else @Suppress("DEPRECATION") cfg.ssid
                        WifiCreds(ssid.orEmpty(), cfg.passphrase.orEmpty())
                    } else @Suppress("DEPRECATION") r.wifiConfiguration.let { WifiCreds(it?.SSID?.trim('"').orEmpty(), it?.preSharedKey?.trim('"').orEmpty()) }
                    fun publish(tries: Int) {
                        val addr = Net.addresses().firstOrNull { it.label == "hotspot" }?.ip
                        if (addr == null && tries > 0) { main.postDelayed({ publish(tries - 1) }, 500); return }
                        state.value = State.On("Local-only hotspot", creds, addr)
                        SpikeState.log("Local-only hotspot: ${creds.ssid} at $addr")
                    }
                    publish(10)
                }
                override fun onStopped() { reservation = null; state.value = State.Error("Hotspot stopped by the system") }
                override fun onFailed(reason: Int) {
                    reservation = null
                    state.value = State.Error(when (reason) {
                        ERROR_INCOMPATIBLE_MODE -> "Turn off the regular hotspot first."
                        ERROR_TETHERING_DISALLOWED -> "Hotspots not allowed on this phone."
                        else -> "Local-only hotspot failed (code $reason)"
                    })
                }
            }, main)
        }.onFailure { state.value = State.Error("Local-only hotspot: ${it.message}") }
    }

    fun stop() {
        reservation?.let { runCatching { it.close() } }
        reservation = null
        val mgr = p2p; val ch = channel
        if (mgr != null && ch != null) mgr.removeGroup(ch, null)
        state.value = State.Off
    }
}
