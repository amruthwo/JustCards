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
import kotlinx.coroutines.launch
import androidx.compose.material3.toShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import io.github.amruthwo.justcards.core.Rank
import io.github.amruthwo.justcards.core.Suit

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
        // Wide screens (a phone on its side, a tablet): the hero on the left, everything you do on the right,
        // so nothing important is below the fold.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val wide = maxWidth > maxHeight && maxWidth >= 600.dp
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
        if (wide) Column(Modifier.weight(1f).widthIn(max = 520.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 20.dp, top = 20.dp, bottom = 20.dp)) {
            Hero(name, emoji, color, onProfile = { editProfile = true }, onTour = { Nav.welcome.value = true })
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (!wide) Hero(name, emoji, color, onProfile = { editProfile = true }, onTour = { Nav.welcome.value = true })

                // A newer version, found when the app opened.
                io.github.amruthwo.justcards.update.UpdateCard(hosting = running, nearby = found.values.toList())

                if (Settings.wasHosting && !running) Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Your game stopped unexpectedly", style = MaterialTheme.typography.titleMedium)
                        Text("The table was saved. Resume hosting and your guests will reconnect to it.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { HostService.start(ctx); play() }, shapes = androidx.compose.material3.ButtonDefaults.shapes()) { Text("Resume hosting") }
                            TextButton(onClick = { Settings.setWasHosting(false); permTick++ }) { Text("Not now") }
                        }
                    }
                }

                Button(
                    onClick = play, shapes = squish(), modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(MaterialTheme.colorScheme.primary),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (running) "Back to your table" else "Open your table", style = MaterialTheme.typography.titleLarge)
                        Text("Pick a game, then invite your friends", style = MaterialTheme.typography.labelMedium)
                    }
                }

                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Join a game nearby", style = MaterialTheme.typography.titleMedium)
                        if (!allowed) {
                            Text("Allow Local network access to find games on this Wi-Fi.", style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(onClick = { ask.launch(LOCAL_NETWORK) }) { Text("Allow") }
                        } else if (found.isEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.LoadingIndicator(Modifier.size(40.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Looking for games on this network…", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        for (g in found.values.sortedBy { it.info.host }) FoundRow(g) { join(g.address, g.port) }
                    }
                }

                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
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
                            FilledTonalButton(onClick = ::joinCode, shapes = androidx.compose.material3.ButtonDefaults.shapes(), enabled = code.count { it.isDigit() } == 6) { Text("Join") }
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
                            FilledTonalButton(onClick = ::joinAddress, shapes = androidx.compose.material3.ButtonDefaults.shapes(), enabled = address.isNotBlank()) { Text("Join") }
                        }
                    }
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
        Button(onClick = join, enabled = compatible, shapes = androidx.compose.material3.ButtonDefaults.shapes()) { Text("Join") }
    }
}

/**
 * The top of the home screen: a slab of felt with the name in big round type, three cards that fan out with a
 * spring (tap them to shuffle), and your avatar in a cookie-cutter shape.
 */
@Composable
private fun Hero(name: String, emoji: String, color: Int, onProfile: () -> Unit, onTour: () -> Unit) {
    val themeId by Settings.theme.collectAsState()
    val theme = Design.theme(themeId)
    val onFelt = hex(theme.ui.onTable)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val painter = remember(theme) { io.github.amruthwo.justcards.ui.cards.CardPainter(theme, false, measurer) }
    val fan = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var hand by remember { mutableIntStateOf(0) }
    val hands = remember {
        listOf(
            listOf(Rank.ACE to Suit.SPADES, Rank.KING to Suit.HEARTS, Rank.QUEEN to Suit.CLUBS),
            listOf(Rank.JACK to Suit.DIAMONDS, Rank.ACE to Suit.HEARTS, Rank.KING to Suit.SPADES),
            listOf(Rank.QUEEN to Suit.HEARTS, Rank.JACK to Suit.CLUBS, Rank.ACE to Suit.DIAMONDS),
        )
    }
    LaunchedEffect(Unit) { fan.animateTo(1f, androidx.compose.animation.core.spring(0.45f, 120f)) }
    androidx.compose.material3.Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(40.dp), color = hex(theme.table.base), contentColor = onFelt) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Scales with the width; grows with the text size instead of overlapping.
            val k = (maxWidth.value / 400f).coerceIn(0.72f, 1.15f)
            val w = maxWidth
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onProfile).background(onFelt.copy(alpha = 0.14f)).padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(36.dp).clip(androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape()).background(hex(Design.tokens.avatar(color, 0))), contentAlignment = Alignment.Center) {
                                Text(emoji, fontSize = 19.sp)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(name.ifBlank { "Set your name" }, style = MaterialTheme.typography.labelLarge, color = onFelt, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    androidx.compose.material3.FilledTonalIconButton(
                        onClick = onTour, shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
                        colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(containerColor = onFelt.copy(alpha = 0.16f), contentColor = onFelt),
                    ) { Text("?", style = MaterialTheme.typography.titleLarge) }
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    val big = MaterialTheme.typography.displayMedium.copy(fontSize = (45 * k).sp, lineHeight = (46 * k).sp)
                    Column(Modifier.weight(1f).padding(start = 8.dp, bottom = 6.dp)) {
                        Text("Just", style = big, color = onFelt, maxLines = 1)
                        Text("Cards", style = big, color = hex(theme.ui.tertiary), maxLines = 1)
                        Spacer(Modifier.height(4.dp))
                        Text("One deck, every phone at the table.", style = MaterialTheme.typography.bodyMedium, color = onFelt.copy(alpha = 0.85f))
                    }
                    // The fan. Tap it to shuffle.
                    Box(
                        Modifier.padding(end = (6 * k).dp, bottom = 4.dp).size((w.value * 0.36f).coerceAtMost(170f).dp, (w.value * 0.40f).coerceAtMost(190f).dp)
                            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {
                                scope.launch {
                                    fan.animateTo(0f, androidx.compose.animation.core.tween(140))
                                    hand = (hand + 1) % hands.size
                                    io.github.amruthwo.justcards.ui.Feel.play(io.github.amruthwo.justcards.ui.Feel.Sound.SHUFFLE, 0.6f)
                                    fan.animateTo(1f, androidx.compose.animation.core.spring(0.4f, 160f))
                                }
                            },
                    ) {
                        hands[hand].forEachIndexed { i, (r, su) ->
                            val angle = (i - 1) * 16f
                            io.github.amruthwo.justcards.ui.cards.PlayingCard(
                                io.github.amruthwo.justcards.ui.cards.Face(r, su, su == Suit.HEARTS || su == Suit.DIAMONDS),
                                painter,
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.56f).aspectRatio(1f / Design.tokens.layout.cardAspect).graphicsLayer {
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1.15f)
                                    rotationZ = angle * fan.value
                                    translationY = -(1 - kotlin.math.abs(i - 1)) * 10.dp.toPx() * fan.value
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
