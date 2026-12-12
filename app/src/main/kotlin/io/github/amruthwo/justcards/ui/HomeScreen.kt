// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.core.HOST_PORT
import io.github.amruthwo.justcards.core.JoinCode
import io.github.amruthwo.justcards.core.PROTOCOL_VERSION
import io.github.amruthwo.justcards.host.Discovery
import io.github.amruthwo.justcards.host.FoundGame
import io.github.amruthwo.justcards.host.HostService
import io.github.amruthwo.justcards.host.Hosting
import kotlinx.coroutines.delay

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

/**
 * Where the app opens: your profile, your own table, and the games you can join (found on the network, or by
 * code or address). [play] opens the host's own table; [join] sits down at someone else's.
 */
@Composable
fun HomeScreen(play: () -> Unit, join: (host: String, port: Int) -> Unit) {
    val ctx = LocalContext.current
    val name by Settings.name.collectAsState()
    val emoji by Settings.emoji.collectAsState()
    val color by Settings.color.collectAsState()
    val found by Discovery.found.collectAsState()
    val running by Hosting.running.collectAsState()
    var editProfile by remember { mutableStateOf(name.isBlank()) }
    var code by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var showAddress by remember { mutableStateOf(false) }
    var codeError by remember { mutableStateOf<String?>(null) }
    var permTick by remember { mutableIntStateOf(0) }
    val needsPermission = Build.VERSION.SDK_INT >= 37
    fun granted() = !needsPermission || ContextCompat.checkSelfPermission(ctx, LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
    val allowed = permTick >= 0 && granted()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permTick++ }

    // Look for games while this screen is showing.
    DisposableEffect(allowed) {
        if (allowed) Discovery.browse()
        onDispose { Discovery.stopBrowsing() }
    }
    LaunchedEffect(Unit) { while (true) { delay(3000); Discovery.prune() } }

    fun joinCode() {
        val digits = code.filter { it.isDigit() }
        val ip = JoinCode.decode(digits)
        if (digits.length != 6 || ip == null) { codeError = "That code doesn't look right. Check the six digits on the host's screen."; return }
        codeError = null
        join(ip, HOST_PORT)
    }
    fun joinAddress() {
        // Accept "192.168.1.5", "192.168.1.5:8080", "justcards.local" or a pasted http:// link.
        val a = address.trim().removePrefix("http://").removePrefix("https://").substringBefore('/')
        if (a.isBlank()) return
        val host = a.substringBefore(':')
        val port = a.substringAfter(':', "").toIntOrNull() ?: HOST_PORT
        join(host, port)
    }

    JustCardsTheme(Design.theme(Settings.theme.collectAsState().value)) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Just Cards", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Row(
                        Modifier.clickable { editProfile = true }.padding(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name.ifBlank { "Set your name" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 160.dp))
                        Spacer(Modifier.width(8.dp))
                        Avatar(emoji, color, 40.dp)
                    }
                }
                TextButton(onClick = { Nav.welcome.value = true }, Modifier.padding(0.dp)) { Text("How Just Cards works") }

                if (Settings.wasHosting && !running) Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Your game stopped unexpectedly", style = MaterialTheme.typography.titleMedium)
                        Text("The table was saved. Resume hosting and your guests will reconnect to it.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { HostService.start(ctx); play() }) { Text("Resume hosting") }
                            TextButton(onClick = { Settings.setWasHosting(false); permTick++ }) { Text("Not now") }
                        }
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Your table", style = MaterialTheme.typography.titleMedium)
                        Text("Free play with one deck: deal, draw, play and pass, with no rules enforced. Invite others from the table.",
                            style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = play) { Text(if (running) "Back to your table" else "Open your table") }
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Join a game nearby", style = MaterialTheme.typography.titleMedium)
                        if (!allowed) {
                            Text("Allow Local network access to find games on this Wi-Fi.", style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(onClick = { ask.launch(LOCAL_NETWORK) }) { Text("Allow") }
                        } else if (found.isEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("Looking for games on this network…", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        for (g in found.values.sortedBy { it.info.host }) FoundRow(g) { join(g.address, g.port) }
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Join with a code", style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                code, { code = it.filter { c -> c.isDigit() || c == ' ' }.take(7); codeError = null },
                                label = { Text("6-digit code") }, singleLine = true, modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { joinCode() }),
                                isError = codeError != null,
                            )
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(onClick = ::joinCode, enabled = code.count { it.isDigit() } == 6) { Text("Join") }
                        }
                        codeError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        if (!showAddress) TextButton(onClick = { showAddress = true }) { Text("Use an address instead") }
                        else Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                address, { address = it.take(80) }, label = { Text("Address, such as 192.168.1.20") }, singleLine = true,
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { joinAddress() }),
                            )
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(onClick = ::joinAddress, enabled = address.isNotBlank()) { Text("Join") }
                        }
                    }
                }
            }
        }
        if (editProfile) ProfileDialog { editProfile = false }
    }
}

@Composable
private fun FoundRow(g: FoundGame, join: () -> Unit) {
    val compatible = g.protocol == PROTOCOL_VERSION
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${g.info.host}'s table", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val who = g.info.players.joinToString(", ")
            Text(
                "${g.info.game} · ${g.info.players.size} ${if (g.info.players.size == 1) "player" else "players"}" + if (who.isNotBlank()) ": $who" else "",
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (!compatible) Text(
                if (g.protocol > PROTOCOL_VERSION) "Needs a newer Just Cards" else "Runs an older Just Cards",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.width(8.dp))
        Button(onClick = join, enabled = compatible) { Text("Join") }
    }
}
