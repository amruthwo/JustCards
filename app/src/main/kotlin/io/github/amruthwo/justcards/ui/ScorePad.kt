// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.ScorePad
import io.github.amruthwo.justcards.core.Summary

/** What the table is told after an undo: who took back what. Mirrors undoText() in web/src/main.ts. */
fun undoText(s: GameState, sum: Summary): String {
    val who = s.players.firstOrNull { it.id == sum.by }?.name ?: "Someone"
    val n = sum.count
    val cards = if (n == 1) "a card" else "$n cards"
    val what = when (sum.undid) {
        "move", "draw" -> if (n > 0) "moving $cards" else "the last move"
        "deal" -> "the deal"
        "flip" -> if (n > 0) "turning $cards" else "the flip"
        "shuffle" -> "the shuffle"
        "gather" -> "collecting the cards"
        "sort", "reorder" -> "sorting a hand"
        "pile", "turnover" -> "the change to a pile"
        "score" -> "a score"
        "counter" -> "a counter"
        else -> "the last move"
    }
    return "$who undid $what"
}

/** A player's counter (points, chips, lives) in their row of the players list: minus, the number, plus. */
@Composable
fun CounterControl(name: String, value: Int?, onAdd: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = { onAdd(-1) }, Modifier.size(36.dp).semantics { contentDescription = "Take one from $name" }) { Text("−", style = MaterialTheme.typography.titleMedium) }
        Text(value?.toString() ?: "0", Modifier.widthIn(min = 36.dp).padding(horizontal = 4.dp), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium, color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        FilledTonalIconButton(onClick = { onAdd(1) }, Modifier.size(36.dp).semantics { contentDescription = "Add one for $name" }) { Text("+", style = MaterialTheme.typography.titleMedium) }
    }
}

/**
 * Free play's score pad: a column per player, a row per round, and an empty row at the end for the next round. Tap a
 * box to write in it; anyone may write any box (Undo puts a mistake right). Mirrors scorePad() in web/src/main.ts.
 */
@Composable
fun ScorePadSheet(state: GameState, me: String?, onAct: (Action) -> Unit) {
    val by = me ?: return
    val players = state.players
    if (players.isEmpty()) return
    val rounds = ScorePad.rounds(state)
    var editing by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Score pad", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (rounds > 0) TextButton(onClick = { confirmClear = true }) { Text("Clear") }
    }
    val line = MaterialTheme.colorScheme.outlineVariant
    @Composable fun row(first: String, divider: Boolean = true, cells: @Composable (Int) -> Unit) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(first, Modifier.width(44.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (i in players.indices) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { cells(i) }
        }
        if (divider) HorizontalDivider(color = line)
    }
    Column {
        row("Round") { i -> Avatar(players[i].emoji, players[i].color, 24.dp, fallback = i) }
        for (r in 0..rounds) row(if (r == rounds) "New" else "${r + 1}") { i ->
            val p = players[i]
            val box = ScorePad.boxes(state.vars, p.id).getOrNull(r).orEmpty()
            Box(Modifier.fillMaxWidth().height(40.dp).clickable { editing = p.id to r }
                .semantics { contentDescription = "${p.name}, round ${r + 1}: ${box.ifEmpty { "blank" }}" }, contentAlignment = Alignment.Center) {
                Text(box.ifEmpty { if (r == rounds) "+" else "–" }, style = MaterialTheme.typography.bodyLarge,
                    color = if (box.isEmpty()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface)
            }
        }
        if (rounds > 0) row("Total", divider = false) { i ->
            Text("${ScorePad.total(state.vars, players[i].id)}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        }
    }
    editing?.let { (pid, r) ->
        val p = players.firstOrNull { it.id == pid }
        val old = ScorePad.boxes(state.vars, pid).getOrNull(r).orEmpty()
        var text by remember(pid, r) { mutableStateOf(old) }
        val value = text.trim().toIntOrNull()
        val ok = text.isBlank() || (value != null && value in -ScorePad.MAX..ScorePad.MAX)
        val save = { if (ok) { if (text.trim() != old) onAct(Action.Score(by, pid, r, value)); editing = null } }
        JcDialog(
            onDismissRequest = { editing = null },
            title = { Text("${p?.name ?: "Score"}, round ${r + 1}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(text, { t -> text = t.filter { it.isDigit() || it == '-' }.take(8) }, singleLine = true, label = { Text("Score") },
                        isError = !ok, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { save() }), modifier = Modifier.fillMaxWidth())
                    Text("Leave it empty to clear the box. Use a minus sign for points lost.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = ok, onClick = { save() }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
    if (confirmClear) JcDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear the score pad?") },
        text = { Text("Every round goes, for everyone. Undo brings it back.") },
        confirmButton = { TextButton(onClick = { onAct(Action.Score(by, clear = true)); confirmClear = false }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}
