// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.spike

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF355624), secondary = Color(0xFFC92C25))) {
                Scaffold { pad -> SpikeScreen(Modifier.padding(pad)) }
            }
        }
    }
}

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

@Composable
private fun SpikeScreen(modifier: Modifier) {
    val ctx = LocalContext.current
    val running by SpikeState.running.collectAsState()
    val port by SpikeState.port.collectAsState()
    val error by SpikeState.serverError.collectAsState()
    val code by SpikeState.code.collectAsState()
    val clients by SpikeState.clients.collectAsState()
    val log by SpikeState.log.collectAsState()
    val reports by SpikeState.reports.collectAsState()
    val holdLocks by SpikeState.holdLocks.collectAsState()
    val mdnsQ by SpikeState.mdnsQueries.collectAsState()
    val mdnsA by SpikeState.mdnsAnswers.collectAsState()
    val hotspot by Hotspot.state.collectAsState()
    val discovery = remember { Spike.discovery(ctx) }
    val found by discovery.found.collectAsState()
    val discStatus by discovery.status.collectAsState()

    var addresses by remember { mutableStateOf(Net.addresses()) }
    var permTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { addresses = Net.addresses(); delay(2000) } }
    val askPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        SpikeState.log("Permissions: " + r.entries.joinToString { "${it.key.substringAfterLast('.')}=${if (it.value) "granted" else "denied"}" })
        permTick++
    }

    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    fun startHost() = ctx.startForegroundService(Intent(ctx, HostService::class.java))
    fun stopHost() = ctx.startService(Intent(ctx, HostService::class.java).setAction(HostService.ACTION_STOP))

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Just Cards: platform spike", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", style = MaterialTheme.typography.bodySmall)

        Section("1. Permissions") {
            permTick.let { }
            val list = buildList {
                if (Build.VERSION.SDK_INT >= 37) add("Local network (Android 17)" to LOCAL_NETWORK)
                add("Nearby devices / location (hotspot)" to Hotspot.permission())
                if (Build.VERSION.SDK_INT >= 33) add("Notifications" to Manifest.permission.POST_NOTIFICATIONS)
            }
            for ((label, p) in list) Text("${if (granted(p)) "✓" else "✗"}  $label")
            if (Build.VERSION.SDK_INT < 37) Text("Local network permission: not needed below Android 17.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { askPerms.launch(list.map { it.second }.toTypedArray()) }) { Text("Ask for permissions") }
            Text("To test denial: deny Local network, then try joining from another device and note what happens.", style = MaterialTheme.typography.bodySmall)
        }

        Section("2. Host") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!running) Button(onClick = { startHost() }) { Text("Start hosting") }
                else OutlinedButton(onClick = { stopHost() }) { Text("Stop hosting") }
                Spacer(Modifier.width(12.dp))
                Text(if (running) "Running on port $port" else "Stopped")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = holdLocks, onCheckedChange = {
                    SpikeState.holdLocks.value = it
                    if (running) ctx.startService(Intent(ctx, HostService::class.java))
                })
                Spacer(Modifier.width(8.dp))
                Text("Hold wake + Wi-Fi locks (turn off to test whether they are needed)", style = MaterialTheme.typography.bodySmall)
            }
            Text("mDNS ${SpikeState.mdnsName}: $mdnsQ queries, $mdnsA answers", style = MaterialTheme.typography.bodySmall)
        }

        if (running) Section("3. Join") {
            var chosen by remember { mutableStateOf<String?>(null) }
            val hostOn = hotspot as? Hotspot.State.On
            val options = (addresses.map { it.ip to it.label } + (SpikeState.mdnsName to "mDNS name (test)")).distinctBy { it.first }
            val pick = chosen?.takeIf { c -> options.any { it.first == c } } ?: hostOn?.address?.takeIf { a -> options.any { it.first == a } } ?: options.firstOrNull()?.first
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((ip, label) in options) FilterChip(selected = ip == pick, onClick = { chosen = ip }, label = { Text("$label: $ip") })
            }
            if (pick != null) {
                val url = "http://$pick:$port/?code=$code"
                QrCode(url)
                Text(url, fontFamily = FontFamily.Monospace)
                Text("Code  $code", fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), "Share link"))
                    }) { Text("Share link") }
                    OutlinedButton(onClick = {
                        val pages = "https://amruthwo.github.io/JustCards/pages-test/?host=$pick:$port"
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, pages), "Share HTTPS test link"))
                    }) { Text("Share HTTPS test") }
                }
            }
        }

        Section("4. Hotspot") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { Hotspot.startWifiDirect(ctx) }) { Text("Wi-Fi Direct") }
                Button(onClick = { Hotspot.startLocalOnly(ctx) }) { Text("Local-only") }
                OutlinedButton(onClick = { Hotspot.stop() }) { Text("Stop") }
            }
            Text("Or turn on the phone's own hotspot in Settings; its address appears under Join.", style = MaterialTheme.typography.bodySmall)
            when (val h = hotspot) {
                Hotspot.State.Off -> Text("Off")
                Hotspot.State.Starting -> Text("Starting…")
                is Hotspot.State.Error -> Text(h.message, color = MaterialTheme.colorScheme.error)
                is Hotspot.State.On -> {
                    var step by remember(h) { mutableIntStateOf(1) }
                    Text("${h.kind}: ${h.creds.ssid}  /  ${h.creds.pass}  (address ${h.address ?: "?"})", fontFamily = FontFamily.Monospace)
                    if (step == 1) {
                        Text("Step 1: scan to join the Wi-Fi")
                        QrCode(h.creds.qr())
                        Button(onClick = { step = 2 }) { Text("Next: game code") }
                    } else {
                        Text("Step 2: scan to open the game")
                        if (running && h.address != null) QrCode("http://${h.address}:$port/?code=$code") else Text("Start hosting first.")
                        OutlinedButton(onClick = { step = 1 }) { Text("Back to Wi-Fi code") }
                    }
                }
            }
        }

        if (running) Section("5. Players (${clients.values.count { it.connected }} connected)") {
            Button(onClick = { Spike.server(ctx).broadcast("""{"t":"buzz","ts":${System.currentTimeMillis()}}""") }) { Text("Buzz everyone (\"your turn\")") }
            for (c in clients.values.sortedBy { it.name }) {
                Text(
                    "${if (c.connected) "●" else "○"} ${c.name}  ·  connects ${c.connects}  ·  last gap ${c.lastGapMs?.let { "%.1fs".format(it / 1000.0) } ?: "-"}" +
                        "  ·  longest ${"%.1fs".format(c.longestGapMs / 1000.0)}  ·  rtt ${c.rttMs ?: "-"} ms",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Section("6. Find games (run on a second Android phone)") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { discovery.discover() }) { Text("Search") }
                OutlinedButton(onClick = { discovery.stopDiscovery() }) { Text("Stop") }
                Text(discStatus, style = MaterialTheme.typography.bodySmall)
            }
            for (f in found.values.sortedBy { it.afterMs }) {
                Text(
                    "${f.via}: ${f.name} at ${f.address}:${f.port} after ${f.afterMs} ms${if (f.self) " (this phone)" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.clickable { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://${f.address}:${f.port}/"))) },
                )
            }
        }

        Section("7. Results ($reports reports saved)") {
            Text("From a laptop on the same network: curl -O http://<address>:$port/results.json", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            OutlinedButton(onClick = {
                val f = Spike.server(ctx).resultsFile
                if (!f.exists()) return@OutlinedButton
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share results"))
            }) { Text("Share results file") }
        }

        Section("Log") {
            for (line in log.take(60)) Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}
