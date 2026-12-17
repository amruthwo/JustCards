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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import io.github.amruthwo.justcards.play.HostTable
import io.github.amruthwo.justcards.host.Hotspot
import io.github.amruthwo.justcards.host.Mdns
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
    val table by HostTable.table.collectAsState()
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
                Text(if (running) "Invite players" else "Open on another device", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Done") }
            }
            if (!running) {
                Text("Other phones, tablets and computers on the same Wi-Fi (or on this phone's hotspot) can join this table: in their browser, or in Just Cards on Android. Nothing else to install.")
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
                val hotspot by Hotspot.state.collectAsState()
                val mdnsName by Mdns.name.collectAsState()
                val askNearby = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
                    if (ok) Hotspot.startWifiDirect(ctx)
                }
                val on = hotspot as? Hotspot.State.On
                // On our own hotspot, guests reach us at its address; otherwise at the first Wi-Fi or hotspot address.
                val primaryIp = on?.address ?: addresses.firstOrNull()?.ip
                // On this phone's own Wi-Fi, guests need two codes: one to join the network, one to open the game.
                // Both show at once (side by side when there's room), so a guest can scan one after the other.
                val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
                val wifiCode: @Composable (Modifier) -> Unit = { m ->
                    Column(m, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. Join this phone's Wi-Fi", style = MaterialTheme.typography.titleMedium)
                        Text("Scan with the other device's camera to join \"${on!!.creds.ssid}\". It has no internet; that's expected.", style = MaterialTheme.typography.bodySmall)
                        QrCode(on.creds.qr(), "Wi-Fi QR code for ${on.creds.ssid}", Modifier.align(Alignment.CenterHorizontally), size = 200.dp)
                        Text("Network: ${on.creds.ssid}\nPassword: ${on.creds.pass}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                val gameCode: @Composable (Modifier, String) -> Unit = { m, url ->
                    Column(m, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (on != null) Text("2. Open the game", style = MaterialTheme.typography.titleMedium)
                        Text(if (on != null) "Once on the Wi-Fi, scan this, or type the address into the browser." else
                            "Scan with the other device's camera, or type the address into its browser. Android phones with Just Cards find this game by themselves.",
                            style = MaterialTheme.typography.bodySmall)
                        QrCode(url, "QR code for $url", Modifier.align(Alignment.CenterHorizontally), size = 200.dp)
                        Text(url, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace, modifier = Modifier.align(Alignment.CenterHorizontally))
                    }
                }
                if (primaryIp == null) {
                    Text("This phone isn't on Wi-Fi or sharing a hotspot, so nobody can reach it yet.", color = MaterialTheme.colorScheme.error)
                } else {
                    val url = "http://$primaryIp:$HOST_PORT/"
                    if (on != null && wide) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        wifiCode(Modifier.weight(1f))
                        gameCode(Modifier.weight(1f), url)
                    } else {
                        if (on != null) { wifiCode(Modifier); HorizontalDivider() }
                        gameCode(Modifier, url)
                    }
                    JoinCode.encode(primaryIp)?.let {
                        Text("Join code: ${JoinCode.pretty(it)}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.CenterHorizontally))
                        Text("Type it into Just Cards on Android, or at amruthwo.github.io/JustCards on any phone or computer.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    mdnsName?.let {
                        Text("For an iPhone home screen icon that keeps working, add it from http://$it:$HOST_PORT/", style = MaterialTheme.typography.bodySmall)
                    }
                    for (a in addresses.filter { it.ip != primaryIp }) Text("Also on ${a.label}: http://${a.ip}:$HOST_PORT/", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                Text("No shared Wi-Fi?", style = MaterialTheme.typography.titleMedium)
                when (val h = hotspot) {
                    is Hotspot.State.Off -> {
                        Text("This phone can make its own Wi-Fi for the game. Your phone's regular hotspot works too: turn it on in system settings and guests can join through it.",
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = {
                            if (granted(Hotspot.permission())) Hotspot.startWifiDirect(ctx) else askNearby.launch(Hotspot.permission())
                        }) { Text("Make a Wi-Fi for the game") }
                    }
                    is Hotspot.State.Starting -> Text("Starting the Wi-Fi…")
                    is Hotspot.State.On -> OutlinedButton(onClick = { Hotspot.stop() }) { Text("Turn off the game Wi-Fi") }
                    is Hotspot.State.Error -> {
                        Text(h.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { Hotspot.startWifiDirect(ctx) }) { Text("Try again") }
                            OutlinedButton(onClick = { Hotspot.startLocalOnly(ctx) }) { Text("Try a basic hotspot") }
                        }
                    }
                }
                HorizontalDivider()
                Players(guests, table.state.players, onDismiss)
                HorizontalDivider()
                // Pausing and seat-keeping only matter with guests, so they live here, not in Settings.
                val paused by HostTable.paused.collectAsState()
                val away by Settings.awayMinutes.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Pause the game")
                        Text("Nobody can move cards until you resume", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(paused, { HostTable.setPaused(it) })
                }
                Text("Keep a dropped player's seat for", style = MaterialTheme.typography.labelLarge)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((m, label) in listOf(2 to "2 min", 5 to "5 min", 10 to "10 min", 30 to "30 min", 0 to "Always")) {
                        FilterChip(selected = away == m, onClick = { Settings.setAwayMinutes(m) }, label = { Text(label) })
                    }
                }
                Text("After that their cards go to the discard pile and the seat is freed.", style = MaterialTheme.typography.bodySmall)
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
                OutlinedButton(onClick = { Hotspot.stop(); stop() }) { Text("Stop hosting") }
            }
        }
    }
}

/**
 * Who is playing and who is waiting, and the host's controls for them: remove, sit out, next in line, table mode
 * (the host doesn't play), the number of seats, rotation between games, and handing hosting to another phone.
 */
@Composable
private fun Players(guests: Map<String, io.github.amruthwo.justcards.host.Guest>, seatedPlayers: List<io.github.amruthwo.justcards.core.Player>, close: () -> Unit) {
    val ctx = LocalContext.current
    val waiting by HostTable.waiting.collectAsState()
    val hostPlays by Settings.hostPlays.collectAsState()
    val rotation by Settings.rotation.collectAsState()
    val limit by Settings.seatLimit.collectAsState()
    val handover by io.github.amruthwo.justcards.play.Handover.status.collectAsState()
    var giveTo by remember { mutableStateOf<io.github.amruthwo.justcards.core.Player?>(null) }
    val seated = seatedPlayers.filter { it.id != HostTable.HOST && !io.github.amruthwo.justcards.core.Bots.isBot(it.id) }
    val bots = seatedPlayers.filter { io.github.amruthwo.justcards.core.Bots.isBot(it.id) }
    Text("Players", style = MaterialTheme.typography.titleMedium)
    if (seated.isEmpty() && waiting.isEmpty()) Text("No guests yet.", style = MaterialTheme.typography.bodyMedium)
    if (bots.isNotEmpty()) Text(
        "Computer players in the empty seats: ${bots.joinToString { it.name }}. People who arrive take their seats at the next game.",
        style = MaterialTheme.typography.bodySmall,
    )
    @Composable
    fun line(p: io.github.amruthwo.justcards.core.Player, note: String, actions: @Composable () -> Unit) {
        val on = guests[p.id]?.connected == true
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(p.emoji, p.color, 28.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(p.name, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
                Text(listOfNotNull(note.ifEmpty { null }, if (on) null else "away", if (guests[p.id]?.app == "android") "Android app" else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall)
            }
            actions()
        }
    }
    for (p in seated) line(p, if (HostTable.sitsOut(p.id)) "sits out next game" else "playing") {
        if (!HostTable.sitsOut(p.id)) TextButton(onClick = { HostTable.standUp(p.id) }) { Text("Sit out") }
        TextButton(onClick = { Hosting.server(ctx).remove(p.id) }) { Text("Remove") }
    }
    // Seating: arrange people the way they actually sit, so turns go round the table in the same order.
    val people = seatedPlayers.filter { !io.github.amruthwo.justcards.core.Bots.isBot(it.id) }
    if (people.size >= 2) {
        HorizontalDivider()
        Text("Seating", style = MaterialTheme.typography.titleMedium)
        val cw by HostTable.clockwise.collectAsState()
        Text("Drag everyone to where they really sit; you're at the bottom. Turns go ${if (cw) "clockwise, so the next player is on your left" else "counter-clockwise, so the next player is on your right"}.",
            style = MaterialTheme.typography.bodySmall)
        androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = cw, onClick = { HostTable.setClockwise(true) }, label = { Text("↻ Clockwise") })
            FilterChip(selected = !cw, onClick = { HostTable.setClockwise(false) }, label = { Text("↺ Counter-clockwise") })
        }
        SeatCircle(HostTable.ring().ifEmpty { people }, HostTable.HOST.takeIf { id -> people.any { it.id == id } }, cw,
            onReverse = { HostTable.setClockwise(!cw) }) { HostTable.arrange(it) }
        if (HostTable.seatingPending()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("The new order starts with the next game.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { HostTable.newTable(); close() }) { Text("Start over now") }
        }
        HorizontalDivider()
    }
    waiting.forEachIndexed { i, id ->
        val p = HostTable.player(id) ?: return@forEachIndexed
        line(p, "waiting, ${ordinal(i + 1)} in line") {
            TextButton(onClick = { HostTable.sitDown(id) }) { Text(if (HostTable.game === io.github.amruthwo.justcards.core.Freestyle) "Seat now" else "Next in") }
            TextButton(onClick = { Hosting.server(ctx).remove(id) }) { Text("Remove") }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("I'm playing too")
            Text("Off: this phone becomes the shared table screen, showing only face-up cards, scores and turns. Takes effect at the next game.",
                style = MaterialTheme.typography.bodySmall)
        }
        Switch(hostPlays, { Settings.setHostPlays(it) })
    }
    val remember by Settings.rememberPlayers.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Remember players")
            Text(if (remember) "When you stop hosting, everyone stays on the list and sits down again at your next table."
                else "Off: stopping hosting closes the table for everyone, and the next table starts empty.",
                style = MaterialTheme.typography.bodySmall)
        }
        Switch(remember, { Settings.setRememberPlayers(it) })
    }
    Text("Seats", style = MaterialTheme.typography.labelLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((n, label) in listOf(0 to "As the game allows", 2 to "2", 3 to "3", 4 to "4", 5 to "5", 6 to "6")) {
            FilterChip(selected = limit == n, onClick = { Settings.setSeatLimit(n) }, label = { Text(label) })
        }
    }
    Text("When people are waiting and the table is full", style = MaterialTheme.typography.labelLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (r in io.github.amruthwo.justcards.core.Rotation.entries) FilterChip(selected = rotation == r, onClick = { Settings.setRotation(r) }, label = { Text(r.label) })
    }
    Text(
        when (rotation) {
            io.github.amruthwo.justcards.core.Rotation.STAY -> "Waiting players get the next free seat."
            io.github.amruthwo.justcards.core.Rotation.LOSERS -> "After each game, players who didn't win make room for those waiting."
            io.github.amruthwo.justcards.core.Rotation.LONGEST -> "After each game, whoever has played longest makes room for those waiting."
        },
        style = MaterialTheme.typography.bodySmall,
    )
    val androids = (seated + waiting.mapNotNull { HostTable.player(it) }).filter { guests[it.id]?.connected == true && guests[it.id]?.app == "android" }
    HorizontalDivider()
    Text("Hand over hosting", style = MaterialTheme.typography.titleMedium)
    Text("Leaving, or low on battery? Another phone with the Just Cards app can take over. Everyone follows to it and keeps their seat; you join as a player.",
        style = MaterialTheme.typography.bodySmall)
    handover?.let { Text(it, fontWeight = FontWeight.Medium) }
    if (androids.isEmpty()) Text("Nobody here is using the Android app right now.", style = MaterialTheme.typography.bodyMedium)
    for (p in androids) OutlinedButton(onClick = { giveTo = p }, enabled = handover == null) { Text("Hand over to ${p.name}") }
    giveTo?.let { p ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { giveTo = null },
            title = { Text("Hand over to ${p.name}?") },
            text = { Text("${p.name}'s phone becomes the host. The game carries on from where it is; this phone joins as a player.") },
            confirmButton = {
                Button(onClick = {
                    giveTo = null
                    if (!io.github.amruthwo.justcards.play.Handover.give(ctx, p.id, p.name)) Unit else close()
                }) { Text("Hand over") }
            },
            dismissButton = { TextButton(onClick = { giveTo = null }) { Text("Cancel") } },
        )
    }
}

private fun ordinal(n: Int) = when (n) { 1 -> "1st"; 2 -> "2nd"; 3 -> "3rd"; else -> "${n}th" }
