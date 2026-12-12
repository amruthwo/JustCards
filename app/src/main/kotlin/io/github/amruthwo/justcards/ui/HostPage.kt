// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.core.HOST_PORT
import io.github.amruthwo.justcards.core.JoinCode
import io.github.amruthwo.justcards.host.HostService
import io.github.amruthwo.justcards.host.Hosting
import io.github.amruthwo.justcards.host.LocalAddress
import io.github.amruthwo.justcards.host.Net
import io.github.amruthwo.justcards.sandbox.Sandbox
import kotlinx.coroutines.delay

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

/** Start or stop hosting, show where guests should go, and who is connected. A full-screen page over the table. */
@Composable
fun HostPage(onDismiss: () -> Unit, stop: () -> Unit) {
    val ctx = LocalContext.current
    val running by Hosting.running.collectAsState()
    val error by Hosting.error.collectAsState()
    val guests by Hosting.server(ctx).guests.collectAsState()
    val holdLocks by Settings.holdLocks.collectAsState()
    val table by Sandbox.table.collectAsState()
    var addresses by remember { mutableStateOf(Net.addresses()) }
    var permTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { addresses = Net.addresses(); delay(2000) } }

    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    val needed = buildList {
        if (Build.VERSION.SDK_INT >= 37) add(LOCAL_NETWORK)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        permTick++
        // Notifications are optional; the local network permission is not.
        if (r[LOCAL_NETWORK] != false) HostService.start(ctx)
    }
    val localDenied = permTick >= 0 && Build.VERSION.SDK_INT >= 37 && !granted(LOCAL_NETWORK)
    val pm = ctx.getSystemService(PowerManager::class.java)
    val batteryExempt = permTick >= 0 && pm.isIgnoringBatteryOptimizations(ctx.packageName)

    // A plain full-screen page rather than a bottom sheet: the sheet's drag handling sometimes swallowed taps on
    // the buttons inside it (Remove, the switch), and a page has room for everything without scrolling a sheet.
    BackHandler(onBack = onDismiss)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Open on another device", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Done") }
            }
            if (!running) {
                Text("Other phones, tablets and computers on the same Wi-Fi (or on this phone's hotspot) can join this table in their browser. Nothing to install.")
                if (localDenied && permTick > 0) {
                    Text("Just Cards needs the Local network permission so other devices can connect.", color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = {
                        ctx.startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
                    }) { Text("Open app settings") }
                }
                error?.let { Text("Couldn't start: $it", color = MaterialTheme.colorScheme.error) }
                Button(onClick = {
                    val missing = needed.filterNot { granted(it) }
                    if (missing.isEmpty()) HostService.start(ctx) else ask.launch(missing.toTypedArray())
                }) { Text("Start hosting") }
            } else {
                val primary: LocalAddress? = addresses.firstOrNull()
                if (primary == null) {
                    Text("This device isn't on Wi-Fi or sharing a hotspot, so nobody can reach it yet.", color = MaterialTheme.colorScheme.error)
                } else {
                    val url = "http://${primary.ip}:$HOST_PORT/"
                    Text("Scan with the other device's camera, or type the address into its browser.")
                    QrCode(url, "QR code for $url", Modifier.align(Alignment.CenterHorizontally))
                    Text(url, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace, modifier = Modifier.align(Alignment.CenterHorizontally))
                    JoinCode.encode(primary.ip)?.let {
                        Text("Join code ${JoinCode.pretty(it)} (the join page that takes codes arrives in a later version)", style = MaterialTheme.typography.bodySmall)
                    }
                    for (a in addresses.drop(1)) Text("Also on ${a.label}: http://${a.ip}:$HOST_PORT/", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                Text("Guests", style = MaterialTheme.typography.titleMedium)
                val seated = table.state.players.filter { it.id != Sandbox.HOST }
                if (seated.isEmpty()) Text("Nobody yet.", style = MaterialTheme.typography.bodyMedium)
                for (p in seated) {
                    val on = guests[p.id]?.connected == true
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${if (on) "●" else "○"}  ${p.name}${if (on) "" else " (away)"}", Modifier.weight(1f),
                            fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                        )
                        // Their cards go face down onto the discard pile.
                        TextButton(onClick = { Hosting.server(ctx).remove(p.id) }) { Text("Remove") }
                    }
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Stay awake while hosting")
                        Text("Keeps guests connected with this screen off. Uses more battery.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(holdLocks, { Settings.setHoldLocks(it) })
                }
                if (!batteryExempt) {
                    TextButton(onClick = {
                        runCatching {
                            ctx.startActivity(Intent(SystemSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
                        }
                        permTick++
                    }) { Text("Let Just Cards run in the background without limits") }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = stop) { Text("Stop hosting") }
            }
        }
    }
}
