// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import android.provider.Settings as SystemSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import io.github.amruthwo.justcards.Settings
import androidx.compose.ui.graphics.graphicsLayer
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Freestyle
import io.github.amruthwo.justcards.core.Game
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.GameView
import io.github.amruthwo.justcards.core.Games
import io.github.amruthwo.justcards.core.Option
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import io.github.amruthwo.justcards.core.SortMode
import io.github.amruthwo.justcards.host.HostService
import io.github.amruthwo.justcards.host.Hosting
import io.github.amruthwo.justcards.play.GuestTable
import io.github.amruthwo.justcards.play.HostTable
import io.github.amruthwo.justcards.play.Link
import io.github.amruthwo.justcards.play.TableSource
import io.github.amruthwo.justcards.ui.cards.CardPainter
import io.github.amruthwo.justcards.ui.table.TableActions
import io.github.amruthwo.justcards.ui.table.TableView
import kotlinx.coroutines.launch

/**
 * A table seen from this device: the host's own game or a seat at someone else's ([TableSource] hides which).
 * [onLeave] goes back to the home screen.
 */
@Composable
fun TableScreen(source: TableSource, onLeave: () -> Unit) {
    val ctx = LocalContext.current
    val table by source.table.collectAsState()
    val online by source.online.collectAsState()
    val paused by source.paused.collectAsState()
    val link by source.link.collectAsState()
    val themeId by Settings.theme.collectAsState()
    val fourColor by Settings.fourColor.collectAsState()
    val running by Hosting.running.collectAsState()
    val guests by Hosting.server(ctx).guests.collectAsState()
    val hostName = table.state.players.firstOrNull { it.id == HostTable.HOST }?.name
    val theme = Design.theme(themeId)
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val painter = remember(theme, fourColor) { CardPainter(theme, fourColor, measurer) }
    val reducedMotion = remember {
        SystemSettings.Global.getFloat(ctx.contentResolver, SystemSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(emptySet<Int>()) }
    var showHost by remember { mutableStateOf(false) }
    var showDeal by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var showGames by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf<Game?>(null) }
    val hints by Settings.hints.collectAsState()
    val me = source.me
    val state = table.state
    val game: GameView? = table.game

    // Forget selected cards that have left the hand or table.
    val live = selected.filter { id -> state.zoneOf(id)?.let { it.id == GameState.handId(me) || it.id == GameState.TABLE } == true }.toSet()
    if (live != selected) selected = live

    androidx.activity.compose.BackHandler { if (source.isHost) onLeave() else confirmLeave = true }
    fun act(a: Action) = source.act(a) { reason ->
        Feel.play(Feel.Sound.NOPE, 0.5f); Feel.buzz(Feel.Buzz.NOPE)
        scope.launch { snackbar.showSnackbar(reason.message) }
    }

    // Sounds and buzzes for what just happened, and a little shake of the table when it becomes your turn.
    val shakeX = remember { androidx.compose.animation.core.Animatable(0f) }
    val shakeOn by Settings.shake.collectAsState()
    var prevTurn by remember { mutableStateOf<String?>(null) }
    var prevOver by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(table) {
        when (table.last?.type) {
            "move", "draw", "deal", "flip" -> Feel.play(Feel.Sound.CARD, 0.7f)
            "shuffle", "gather" -> Feel.play(Feel.Sound.SHUFFLE)
        }
        val g = table.game
        if (g?.turn == me && prevTurn != me && !g.over) {
            Feel.play(Feel.Sound.TURN, 0.6f); Feel.buzz(Feel.Buzz.TURN)
            if (shakeOn && !reducedMotion) for (x in listOf(10f, -8f, 6f, -4f, 2f, 0f)) shakeX.animateTo(x, androidx.compose.animation.core.tween(45))
        }
        if (g?.over == true && !prevOver && me in g.winners) Feel.play(Feel.Sound.WIN)
        prevTurn = g?.turn; prevOver = g?.over == true
    }
    // Shake the phone to shuffle the deck at a free-play table.
    androidx.compose.runtime.DisposableEffect(shakeOn, table.game == null) {
        val d = if (shakeOn && table.game == null) Feel.ShakeDetector(ctx) {
            source.act(Action.Shuffle(me, GameState.DECK))
            scope.launch { snackbar.showSnackbar("Shuffled the deck") }
        }.also { it.start() } else null
        onDispose { d?.stop() }
    }
    val actions = object : TableActions {
        override fun act(a: Action) = act(a)
        override fun toggle(id: Int) {
            val zone = state.zoneOf(id)?.id
            // Selection stays within one zone: picking a table card clears hand picks and the other way round.
            val same = selected.filter { state.zoneOf(it)?.id == zone }.toSet()
            selected = if (id in same) same - id else same + id
        }
    }
    val inHand = selected.filter { state.zoneOf(it)?.id == GameState.handId(me) }
    val onTable = selected.filter { state.zoneOf(it)?.id == GameState.TABLE }

    JustCardsTheme(theme) {
        val onTableText = ButtonDefaults.textButtonColors(contentColor = hex(theme.ui.onTable))
        // Buttons that change with what is selected. [m] is applied to each (full width in the side rail).
        // In a game: the moves the game offers right now, for what is selected. A move that isn't allowed is still
        // shown, greyed, and tapping it says why.
        val gameButtons: @Composable (Modifier) -> Unit = { m ->
            val g = game!!
            for (o in g.options.filter { it.matches(selected) }) GameButton(o, m) {
                if (o.enabled) { act(o.action); selected = emptySet() }
                else scope.launch { snackbar.showSnackbar(o.reason ?: "Not now.") }
            }
            if (selected.isNotEmpty()) TextButton(onClick = { selected = emptySet() }, m, colors = onTableText) { Text("Clear") }
            else if ((state.handOf(me)?.cards?.size ?: 0) > 1 && g.id != "blackjack") Box(m) {
                TextButton(onClick = { sortMenu = true }, m, colors = onTableText) { Text("Sort") }
                DropdownMenu(sortMenu, onDismissRequest = { sortMenu = false }) {
                    DropdownMenuItem(text = { Text("By suit") }, onClick = { sortMenu = false; act(Action.Sort(me, GameState.handId(me), SortMode.SUIT)) })
                    DropdownMenuItem(text = { Text("By rank") }, onClick = { sortMenu = false; act(Action.Sort(me, GameState.handId(me), SortMode.RANK)) })
                }
            }
            if (source.isHost && (g.over || g.id == "klondike")) {
                Button(onClick = { HostTable.newTable(); selected = emptySet() }, m) { Text(if (g.over) "Play again" else "New deal") }
            }
            if (source.isHost && g.over) FilledTonalButton(onClick = { showGames = true }, m) { Text("Other game") }
        }
        val actionButtons: @Composable (Modifier) -> Unit = { m ->
            if (game != null) gameButtons(m) else when {
                inHand.isNotEmpty() -> {
                    Button(onClick = { act(Action.Move(me, inHand, GameState.TABLE)); selected = emptySet() }, m) { Text("Play") }
                    FilledTonalButton(onClick = { act(Action.Move(me, inHand, GameState.TABLE, up = false)); selected = emptySet() }, m) { Text("Play face down") }
                    FilledTonalButton(onClick = { act(Action.Move(me, inHand, GameState.DISCARD)); selected = emptySet() }, m) { Text("Discard") }
                    TextButton(onClick = { selected = emptySet() }, m, colors = onTableText) { Text("Clear") }
                }
                onTable.isNotEmpty() -> {
                    Button(onClick = { act(Action.Move(me, onTable, GameState.handId(me))); selected = emptySet() }, m) { Text("Take") }
                    FilledTonalButton(onClick = { act(Action.Flip(me, onTable)); selected = emptySet() }, m) { Text("Flip") }
                    FilledTonalButton(onClick = { act(Action.Move(me, onTable, GameState.DISCARD)); selected = emptySet() }, m) { Text("Discard") }
                    TextButton(onClick = { selected = emptySet() }, m, colors = onTableText) { Text("Clear") }
                }
                else -> {
                    Button(onClick = { showDeal = true }, m) { Text("Deal") }
                    FilledTonalButton(onClick = { act(Action.Draw(me, GameState.DECK, GameState.handId(me))) }, m) { Text("Draw") }
                    Box(m) {
                        FilledTonalButton(onClick = { sortMenu = true }, m) { Text("Sort") }
                        DropdownMenu(sortMenu, onDismissRequest = { sortMenu = false }) {
                            DropdownMenuItem(text = { Text("By suit") }, onClick = { sortMenu = false; act(Action.Sort(me, GameState.handId(me), SortMode.SUIT)) })
                            DropdownMenuItem(text = { Text("By rank") }, onClick = { sortMenu = false; act(Action.Sort(me, GameState.handId(me), SortMode.RANK)) })
                        }
                    }
                    FilledTonalButton(onClick = { act(Action.Shuffle(me, GameState.DECK)) }, m) { Text("Shuffle") }
                    FilledTonalButton(onClick = { act(Action.Gather(me)); act(Action.Shuffle(me, GameState.DECK)) }, m) { Text("Collect all") }
                }
            }
        }
        val hostLabel = when {
            !source.isHost -> "Leave"
            running -> "Hosting · ${guests.values.count { it.connected }}"
            else -> "Invite"
        }
        val gameName = game?.name ?: "Free play"
        val title = if (source.isHost) gameName else "${hostName ?: "Host"}'s table · $gameName"
        // One line saying what's happening, a beginner hint, and the rules.
        val statusLine: @Composable (Modifier) -> Unit = { m ->
            if (game != null) Column(m.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(game.status, Modifier.weight(1f), color = hex(theme.ui.onTable), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    TextButton(onClick = { showGuide = Games.byId(game.id) }, colors = onTableText) { Text("How to play") }
                }
                if (hints) game.hint?.let { Text("Hint: ${it.text}", color = hex(theme.ui.onTable).copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall) }
            } else if (source.isHost && state.players.size >= 1 && table.last == null && state.seq == 0L) Row(m.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("No rules here. Want a real game?", Modifier.weight(1f), color = hex(theme.ui.onTable), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { showGames = true }, colors = onTableText) { Text("Choose a game") }
            }
        }
        val onHostButton = { if (source.isHost) showHost = true else confirmLeave = true }
        val tableView: @Composable (Modifier) -> Unit = { m ->
            TableView(
                state = state, last = table.last, me = me, selected = selected, theme = theme, painter = painter,
                reducedMotion = reducedMotion, connected = online,
                actions = actions, modifier = m.graphicsLayer { translationX = shakeX.value * density }, game = game, hinted = if (hints) game?.hint?.cards?.toSet().orEmpty() else emptySet(),
            )
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(hex(theme.table.base))) {
            // A phone on its side: every bar moves into a column on the right, so the cards get the full height.
            val compact = maxWidth > maxHeight && maxHeight < 480.dp
            if (compact) {
                Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    tableView(Modifier.weight(1f).fillMaxHeight())
                    Column(
                        Modifier.width(168.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TextButton(onClick = onLeave, Modifier.fillMaxWidth(), colors = onTableText) { Text("‹ Home") }
                        TextButton(onClick = onHostButton, Modifier.fillMaxWidth(), colors = onTableText) { Text(hostLabel) }
                        TextButton(onClick = { showSettings = true }, Modifier.fillMaxWidth(), colors = onTableText) { Text("Settings") }
                        if (source.isHost) TextButton(onClick = { showGames = true }, Modifier.fillMaxWidth(), colors = onTableText) { Text("Games") }
                        statusLine(Modifier)
                        actionButtons(Modifier.fillMaxWidth())
                    }
                }
            } else Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onLeave, colors = onTableText) { Text("‹ Home") }
                    Text(title, style = MaterialTheme.typography.titleLarge, color = hex(theme.ui.onTable), fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (source.isHost) TextButton(onClick = { showGames = true }, colors = onTableText) { Text("Games") }
                    TextButton(onClick = onHostButton, colors = onTableText) { Text(hostLabel) }
                    TextButton(onClick = { showSettings = true }, colors = onTableText) { Text("Settings") }
                }
                statusLine(Modifier.fillMaxWidth())
                tableView(Modifier.weight(1f).fillMaxWidth())
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) { actionButtons(Modifier) }
            }
            // What stops play right now, if anything: shown over the table.
            val handover by io.github.amruthwo.justcards.play.Handover.status.collectAsState()
            val seatedHere = state.players.any { it.id == me }
            val place = table.waiting.indexOfFirst { it.id == me }
            val banner = when {
                handover != null -> handover
                link is Link.Connecting -> "Reconnecting to ${hostName ?: "the host"}…"
                paused -> if (source.isHost) "Paused. Players can't move cards until you resume." else "Paused by ${hostName ?: "the host"}"
                else -> null
            }
            // At the bottom, clear of the seats: watching, and who is waiting for a seat.
            val watching = when {
                seatedHere -> null
                source.isHost -> "Table screen: you're not playing"
                place >= 0 -> "You're watching · ${place + 1}${when (place + 1) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }} in line for the next game"
                else -> "You're watching"
            }
            val queueLine = listOfNotNull(watching, table.waiting.takeIf { it.isNotEmpty() }?.let { w -> "Waiting: ${w.joinToString { it.name }}" }).joinToString("  ·  ")
            if (queueLine.isNotEmpty()) Text(
                queueLine, color = hex(theme.ui.onTable).copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = if (seatedHere) 64.dp else 12.dp),
            )
            if (banner != null) Surface(
                Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 52.dp),
                shape = RoundedCornerShape(50), color = Color(0xE6202020), contentColor = Color.White,
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(banner, style = MaterialTheme.typography.labelLarge)
                    if (paused && source.isHost) TextButton(onClick = { HostTable.setPaused(false) }) { Text("Resume") }
                }
            }
            if (source is GuestTable) {
                val hostAt by source.hostAddress.collectAsState()
                var newer by remember(hostAt) { mutableStateOf<io.github.amruthwo.justcards.core.AppBuild?>(null) }
                var dismissed by remember(hostAt) { mutableStateOf(false) }
                androidx.compose.runtime.LaunchedEffect(hostAt) { newer = io.github.amruthwo.justcards.update.Updater.checkPeer(ctx, hostAt, source.port) }
                newer?.takeIf { !dismissed }?.let { b ->
                    Surface(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 96.dp, start = 16.dp, end = 16.dp),
                        shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp, shadowElevation = 6.dp) {
                        Box(Modifier.padding(14.dp)) {
                            io.github.amruthwo.justcards.update.PeerUpdate(hostName ?: "The host", b.versionName,
                                io.github.amruthwo.justcards.update.Updater.peerApkUrl(hostAt, source.port)) { dismissed = true }
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp))
            if (showHost) HostPage(onDismiss = { showHost = false }, stop = { HostService.stop(ctx) })
        }

        if (showDeal) DealDialog(state, onDismiss = { showDeal = false }) { n ->
            showDeal = false
            act(Action.Deal(me, GameState.DECK, state.players.map { GameState.handId(it.id) }, n))
        }
        if (showSettings) SettingsDialog(source, onDismiss = { showSettings = false }, onNewTable = { HostTable.newTable(); showSettings = false })
        if (showGames) GamePicker(state.players.size, onDismiss = { showGames = false }, guide = { showGuide = it }) { g ->
            showGames = false
            selected = emptySet()
            HostTable.newTable(g)
        }
        showGuide?.let { g -> GuideDialog(g) { showGuide = null } }
        if (confirmLeave) AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave the table?") },
            text = { Text("Your cards stay at your seat for a while in case you come back.") },
            confirmButton = { Button(onClick = { confirmLeave = false; (source as? GuestTable)?.leave(); onLeave() }) { Text("Leave") } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Stay") } },
        )
        (link as? Link.Closed)?.takeIf { it.code != "left" }?.let { closed ->
            AlertDialog(
                onDismissRequest = {},
                title = { Text(if (closed.code == "replaced") "Open somewhere else" else if (closed.code == "removed") "Removed from the table" else "Can't join") },
                text = { Text(closed.message) },
                confirmButton = {
                    if (closed.code == "removed" || closed.code == "replaced") Button(onClick = { (source as? GuestTable)?.rejoin() }) {
                        Text(if (closed.code == "replaced") "Take it back" else "Ask to rejoin")
                    }
                },
                dismissButton = { TextButton(onClick = { (source as? GuestTable)?.leave(); onLeave() }) { Text("Leave") } },
            )
        }
    }
}

@Composable
private fun DealDialog(state: GameState, onDismiss: () -> Unit, deal: (Int) -> Unit) {
    val deck = state.zone(GameState.DECK)?.cards?.size ?: 0
    val players = state.players.size.coerceAtLeast(1)
    var n by remember { mutableIntStateOf(minOf(7, deck / players).coerceAtLeast(1)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Deal to everyone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$players ${if (players == 1) "player" else "players"}, $deck cards in the deck.")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (k in listOf(1, 2, 3, 5, 7, 8, 10, 13)) {
                        FilterChip(selected = n == k, onClick = { n = k }, enabled = k * players <= deck, label = { Text("$k") })
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { deal(n) }, enabled = n * players <= deck) { Text("Deal $n each") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SettingsDialog(source: TableSource, onDismiss: () -> Unit, onNewTable: () -> Unit) {
    val themeId by Settings.theme.collectAsState()
    val fourColor by Settings.fourColor.collectAsState()
    val name by Settings.name.collectAsState()
    val emoji by Settings.emoji.collectAsState()
    val color by Settings.color.collectAsState()
    val paused by HostTable.paused.collectAsState()
    val away by Settings.awayMinutes.collectAsState()
    var confirmNew by remember { mutableStateOf(false) }
    var editProfile by remember { mutableStateOf(false) }
    fun profileChanged() {
        if (source.isHost) HostTable.updateHost()
        else source.act(Action.Rename(source.me, source.me, Settings.name.value.ifBlank { "Guest" }, Settings.emoji.value))
    }
    if (editProfile) { ProfileDialog { editProfile = false; profileChanged() }; return }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(emoji, color, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(name.ifBlank { "No name yet" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { editProfile = true }) { Text("Edit") }
                }
                Text("Theme", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (t in Design.tokens.themes) FilterChip(selected = t.id == themeId, onClick = { Settings.setTheme(t.id) }, label = { Text(t.name) })
                }
                val hints by Settings.hints.collectAsState()
                val sound by Settings.sound.collectAsState()
                val haptics by Settings.haptics.collectAsState()
                val shake by Settings.shake.collectAsState()
                for ((label, sub, value, set) in listOf(
                    Quad("Sound", "Cards, shuffles, your turn", sound, Settings::setSound),
                    Quad("Vibration", "A buzz on your turn and for moves that aren't allowed", haptics, Settings::setHaptics),
                    Quad("Shake", "Shake the phone to shuffle in free play; the table wiggles on your turn", shake, Settings::setShake),
                )) Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(label)
                        Text(sub, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(value, { set(it) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Beginner hints")
                        Text("Suggest a move in games and highlight the cards", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(hints, { Settings.setHints(it) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Four-colour suits")
                        Text("Clubs green, diamonds blue", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(fourColor, { Settings.setFourColor(it) })
                }
                if (source.isHost) {
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Pause the game")
                            Text("Nobody can move cards until you resume", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(paused, { HostTable.setPaused(it) })
                    }
                    Text("Keep a seat for a player who drops out", style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((m, label) in listOf(2 to "2 min", 5 to "5 min", 10 to "10 min", 30 to "30 min", 0 to "Always")) {
                            FilterChip(selected = away == m, onClick = { Settings.setAwayMinutes(m) }, label = { Text(label) })
                        }
                    }
                    Text("After that their cards go to the discard pile and the seat is freed.", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    if (!confirmNew) TextButton(onClick = { confirmNew = true }) { Text("Start over…") }
                    else Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Shuffle a fresh deck and start ${HostTable.game.name} again? Everyone's cards go back.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = onNewTable) { Text("Start over") }
                    }
                }
                HorizontalDivider()
                TextButton(onClick = { Nav.welcome.value = true; onDismiss() }) { Text("Show the welcome tour") }
                io.github.amruthwo.justcards.update.GitHubUpdates()
                HorizontalDivider()
                Text(
                    "Court card art: Vectorized Playing Cards 1.3 by Chris Aguilar, LGPL-3.0-or-later.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/** A move the game offers: filled when it's the likely choice, outlined otherwise, greyed (but still tappable, to say why) when not allowed. */
@Composable
private fun GameButton(o: Option, m: Modifier, onClick: () -> Unit) {
    when {
        !o.enabled -> OutlinedButton(onClick = onClick, m, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White.copy(alpha = 0.45f))) { Text(o.label) }
        o.primary -> Button(onClick = onClick, m) { Text(o.label) }
        else -> FilledTonalButton(onClick = onClick, m) { Text(o.label) }
    }
}

/** The host picks what to play. Everyone seated takes part; a game with fewer seats seats the first players. */
@Composable
private fun GamePicker(seated: Int, onDismiss: () -> Unit, guide: (Game) -> Unit, start: (Game) -> Unit) {
    val current = HostTable.game
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose a game") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("$seated at the table.", style = MaterialTheme.typography.bodySmall)
                for (g in Games.all) {
                    val r = g.players
                    val count = if (r.first == r.last) (if (r.first == 1) "Solo" else "${r.first} players") else "${r.first}–${r.last} players"
                    val note = when {
                        seated < r.first -> "Needs ${r.first - seated} more ${if (r.first - seated == 1) "player" else "players"}."
                        seated > r.last && r.last == 1 -> "Only you play; the others watch."
                        seated > r.last -> "The first ${r.last} play; the others watch."
                        else -> null
                    }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(g.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                Text(count, style = MaterialTheme.typography.labelMedium)
                            }
                            Text(g.blurb, style = MaterialTheme.typography.bodySmall)
                            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                if (g !== Freestyle) TextButton(onClick = { guide(g) }) { Text("How to play") }
                                Button(onClick = { start(g) }, enabled = seated >= r.first) { Text(if (g === current) "Restart" else "Play") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** A game's rules, in short sections. */
@Composable
fun GuideDialog(g: Game, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How to play ${g.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (sec in g.guide) {
                    Text(sec.title, style = MaterialTheme.typography.titleSmall)
                    Text(sec.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } },
    )
}

private data class Quad(val a: String, val b: String, val c: Boolean, val d: (Boolean) -> Unit)
