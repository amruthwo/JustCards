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
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.SortMode
import io.github.amruthwo.justcards.host.HostService
import io.github.amruthwo.justcards.host.Hosting
import io.github.amruthwo.justcards.sandbox.Sandbox
import io.github.amruthwo.justcards.ui.cards.CardPainter
import io.github.amruthwo.justcards.ui.table.TableActions
import io.github.amruthwo.justcards.ui.table.TableView
import kotlinx.coroutines.launch

/** Free play: one deck, no rules, for trying the table and for guests to join from a browser. */
@Composable
fun SandboxScreen() {
    val ctx = LocalContext.current
    val table by Sandbox.table.collectAsState()
    val themeId by Settings.theme.collectAsState()
    val fourColor by Settings.fourColor.collectAsState()
    val running by Hosting.running.collectAsState()
    val guests by Hosting.server(ctx).guests.collectAsState()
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
    val me = Sandbox.HOST
    val state = table.state

    // Forget selected cards that have left the hand or table.
    val live = selected.filter { id -> state.zoneOf(id)?.let { it.id == GameState.handId(me) || it.id == GameState.TABLE } == true }.toSet()
    if (live != selected) selected = live

    fun act(a: Action) {
        val o = Sandbox.act(a)
        if (o is Outcome.Rejected) scope.launch { snackbar.showSnackbar(o.reason.message) }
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
        val actionButtons: @Composable (Modifier) -> Unit = { m ->
            when {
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
        val hostLabel = if (running) "Hosting · ${guests.values.count { it.connected }}" else "Open on another device"
        val tableView: @Composable (Modifier) -> Unit = { m ->
            TableView(
                state = state, last = table.last, me = me, selected = selected, theme = theme, painter = painter,
                reducedMotion = reducedMotion, connected = guests.values.filter { it.connected }.map { it.player }.toSet(),
                actions = actions, modifier = m,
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
                        TextButton(onClick = { showHost = true }, Modifier.fillMaxWidth(), colors = onTableText) { Text(if (running) hostLabel else "Invite") }
                        TextButton(onClick = { showSettings = true }, Modifier.fillMaxWidth(), colors = onTableText) { Text("Settings") }
                        actionButtons(Modifier.fillMaxWidth())
                    }
                }
            } else Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Free play", style = MaterialTheme.typography.titleLarge, color = hex(theme.ui.onTable), fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { showHost = true }, colors = onTableText) { Text(hostLabel) }
                    TextButton(onClick = { showSettings = true }, colors = onTableText) { Text("Settings") }
                }
                tableView(Modifier.weight(1f).fillMaxWidth())
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) { actionButtons(Modifier) }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp))
            if (showHost) HostPage(onDismiss = { showHost = false }, stop = { HostService.stop(ctx) })
        }

        if (showDeal) DealDialog(state, onDismiss = { showDeal = false }) { n ->
            showDeal = false
            act(Action.Deal(me, GameState.DECK, state.players.map { GameState.handId(it.id) }, n))
        }
        if (showSettings) SettingsDialog(onDismiss = { showSettings = false }, onNewTable = { Sandbox.newTable(); showSettings = false })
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
private fun SettingsDialog(onDismiss: () -> Unit, onNewTable: () -> Unit) {
    val themeId by Settings.theme.collectAsState()
    val fourColor by Settings.fourColor.collectAsState()
    val name by Settings.name.collectAsState()
    var nameField by remember { mutableStateOf(name) }
    var confirmNew by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { Settings.setName(nameField); Sandbox.renameHost(Settings.name.value); onDismiss() },
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(nameField, { nameField = it.take(24) }, label = { Text("Your name") }, singleLine = true)
                Text("Theme", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (t in Design.tokens.themes) FilterChip(selected = t.id == themeId, onClick = { Settings.setTheme(t.id) }, label = { Text(t.name) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Four-colour suits")
                        Text("Clubs green, diamonds blue", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(fourColor, { Settings.setFourColor(it) })
                }
                HorizontalDivider()
                if (!confirmNew) TextButton(onClick = { confirmNew = true }) { Text("New table…") }
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Shuffle a fresh deck? Everyone's cards go back.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onNewTable) { Text("New table") }
                }
                HorizontalDivider()
                Text(
                    "Court card art: Vectorized Playing Cards 1.3 by Chris Aguilar, LGPL-3.0-or-later.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton(onClick = { Settings.setName(nameField); Sandbox.renameHost(Settings.name.value); onDismiss() }) { Text("Done") } },
    )
}
