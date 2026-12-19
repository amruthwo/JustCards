// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amruthwo.justcards.core.Bots
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.GameView
import io.github.amruthwo.justcards.core.Nudges

/**
 * Everyone at the table, in a panel that slides in from the right: who's playing, whose turn it is, their score,
 * bid or other word from the game, how many cards they hold and whether they're connected. A Nudge button reminds
 * whoever's turn it is (not more than once every ten seconds). Opened by tapping a seat or from the menu.
 * Mirrors the web client's players panel (web/src/main.ts, openPlayers).
 */
@Composable
fun PlayersPanel(open: Boolean, state: GameState, game: GameView?, me: String, online: Set<String>, onNudge: (String) -> Unit, onAct: ((io.github.amruthwo.justcards.core.Action) -> Unit)? = null, onDismiss: () -> Unit) {
    // Scrim, then the panel.
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)).clickable(remember { MutableInteractionSource() }, null) { onDismiss() })
    }
    AnimatedVisibility(open, enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            Surface(
                Modifier.fillMaxHeight().widthIn(max = 360.dp).fillMaxWidth(0.86f),
                shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 1.dp,
            ) {
                Column(Modifier.safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Players", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = onDismiss) { Text("Close") }
                    }
                    game?.let { Text(it.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                    PlayersList(state, game, me, online, onNudge, open, onAct = onAct)
                }
            }
        }
    }
}

/**
 * Everyone at the table, one row each (turn, score, bid or other word, cards held, connected), with a Nudge button
 * for whoever's turn it is: in the drawer ([PlayersPanel]) and in the side panel that stays open on big screens.
 * [live] keeps the Nudge countdown ticking.
 */
@Composable
fun PlayersList(state: GameState, game: GameView?, me: String, online: Set<String>, onNudge: (String) -> Unit, live: Boolean = true, modifier: Modifier = Modifier, onAct: ((io.github.amruthwo.justcards.core.Action) -> Unit)? = null) {
    // Free play: a counter in each row and the score pad below, for anyone seated to change.
    val pad = onAct?.takeIf { game == null && state.players.any { it.id == me } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Ten seconds between nudges from here, the same as the host allows.
        val sent = remember { mutableStateMapOf<String, Long>() }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(live, sent.size) { while (live && sent.isNotEmpty()) { kotlinx.coroutines.delay(1000); now = System.currentTimeMillis() } }
        for ((i, p) in state.players.withIndex()) {
            val turn = game?.turn == p.id && game.over != true
            val bot = Bots.isBot(p.id)
            val here = bot || p.id in online || p.id == me
            val cards = state.handOf(p.id)?.cards?.size ?: 0
            val badge = game?.badges?.get(p.id)
            val score = game?.takeIf { it.scoreLabel != "cards" }?.scores?.get(p.id)?.let { s -> if (game.scoreLabel.isNotEmpty()) "$s ${game.scoreLabel}" else "$s" }
            val details = listOfNotNull(
                if (turn) "their turn".takeIf { p.id != me } ?: "your turn" else null,
                badge, score, if (game?.vars?.get("layout") == "golf") null else "$cards ${if (cards == 1) "card" else "cards"}",
                if (bot) "computer" else if (!here) "away" else null,
            ).joinToString(" · ")
            Surface(
                shape = MaterialTheme.shapes.large,
                color = if (turn) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        Avatar(p.emoji, p.color, 36.dp, fallback = i)
                        // Connected: a small dot on the avatar.
                        Box(Modifier.align(Alignment.BottomEnd).size(10.dp).background(if (here) Color(0xFF3DBA5A) else MaterialTheme.colorScheme.outline, CircleShape)
                            .semantics { contentDescription = if (here) "connected" else "away" })
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name + if (p.id == me) " (you)" else "", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    pad?.let { act -> CounterControl(p.name, io.github.amruthwo.justcards.core.ScorePad.counter(state.vars, p.id)) { n -> act(io.github.amruthwo.justcards.core.Action.Counter(me, p.id, n)) } }
                    if (p.id != me && Nudges.check(state, me, p.id) == null) {
                        val wait = ((Nudges.GAP_MS - (now - (sent[p.id] ?: 0L))) / 1000).coerceAtLeast(0)
                        FilledTonalButton(onClick = { sent[p.id] = System.currentTimeMillis(); now = sent[p.id]!!; onNudge(p.id) }, enabled = wait == 0L) {
                            Text(if (wait == 0L) "Nudge" else "${wait}s")
                        }
                    }
                }
            }
        }
        if (state.players.any { it.id != me && !Bots.isBot(it.id) }) Text("Nudge rings whoever's turn it is, to remind them.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Scoresheet(state, game)
        pad?.let { ScorePadSheet(state, me, it) }
    }
}

/** A game that keeps a scoresheet (vars "sheet:<player>", one score per round): a row per round, a column per player. Mirrors scoresheet() in main.ts. */
@Composable
private fun Scoresheet(state: GameState, game: GameView?) {
    game ?: return
    if (state.players.none { game.vars.containsKey("sheet:${it.id}") }) return
    val sheets = state.players.map { p -> game.vars["sheet:${p.id}"].orEmpty().split(",").filter { it.isNotEmpty() } }
    val rounds = sheets.maxOfOrNull { it.size } ?: 0
    if (rounds == 0) return
    Text("Scoresheet", style = MaterialTheme.typography.titleMedium)
    val line = MaterialTheme.colorScheme.outlineVariant
    @Composable fun row(first: String, bold: Boolean = false, cells: @Composable (Int) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(first, Modifier.width(48.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (i in state.players.indices) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { cells(i) }
        }
        if (!bold) androidx.compose.material3.HorizontalDivider(color = line)
    }
    Column {
        row(if (game.vars["layout"] == "golf") "Hole" else "Round") { i -> val p = state.players[i]; Avatar(p.emoji, p.color, 24.dp, fallback = i) }
        for (r in 0 until rounds) row("${r + 1}") { i -> Text(sheets[i].getOrNull(r).orEmpty(), style = MaterialTheme.typography.bodyMedium) }
        row("Total", bold = true) { i -> Text("${game.scores[state.players[i].id] ?: ""}", style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
    }
}
