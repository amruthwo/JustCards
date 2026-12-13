// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.core.pack.Packs
import io.github.amruthwo.justcards.packs.Gallery
import io.github.amruthwo.justcards.packs.PackStore
import kotlinx.coroutines.launch

/**
 * Browse the pack gallery on the project's website. Getting a pack downloads it, checks it against the gallery's
 * checksum, and then shows the same import dialog as a file opened from another app.
 */
@Composable
fun GalleryScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val adult by Settings.adultPacks.collectAsState()
    val mine by PackStore.packs.collectAsState()
    var tries by remember { mutableStateOf(0) }
    var index by remember { mutableStateOf<Gallery.Index?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var both by remember { mutableStateOf<Pair<Gallery.Entry, List<Gallery.Entry>>?>(null) }
    LaunchedEffect(tries) {
        error = null
        index = try { Gallery.index() } catch (e: Exception) { error = "The gallery couldn't be reached. Check the internet connection."; null }
    }

    fun get(e: Gallery.Entry, extra: List<Gallery.Entry> = emptyList()) {
        busy = e.id
        scope.launch {
            try {
                for (d in extra) Gallery.addNow(d)?.let { throw IllegalStateException("${d.name}: $it") }
                Nav.incoming.value = Gallery.download(ctx, e)
            } catch (x: Exception) {
                android.widget.Toast.makeText(ctx, x.message ?: "The download failed.", android.widget.Toast.LENGTH_LONG).show()
            } finally {
                busy = null
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("‹ Back") }
                Text("Pack gallery", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            }
            val idx = index
            when {
                error != null -> {
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                    Button(onClick = { tries++ }) { Text("Try again") }
                }
                idx == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else -> {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((k, label) in listOf("" to "All", "game" to "Games", "deck" to "Decks"))
                            FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(label) })
                    }
                    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
                    val shown = idx.packs.filter { p ->
                        (adult || p.audience != "adults") && (kind.isEmpty() || p.kind == kind) &&
                            words.all { w -> listOfNotNull(p.name, p.summary, p.author, *p.tags.toTypedArray()).joinToString(" ").lowercase().contains(w) }
                    }
                    if (shown.isEmpty()) Text("No packs match.", style = MaterialTheme.typography.bodyLarge)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                        items(shown, key = { it.id }) { p ->
                            val have = mine.filter { it.id == p.id }.maxOfOrNull { it.manifest.version }
                            GalleryRow(p, have, busy == p.id, busy != null) {
                                val missing = p.needs().filter { id -> Packs.latest(id) == null }.mapNotNull { id -> idx.packs.firstOrNull { it.id == id } }
                                if (missing.isEmpty()) get(p) else both = p to missing
                            }
                        }
                        item { Text("Made a pack? Add it to the gallery from the deck builder at amruthwo.github.io/JustCards/builder.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp)) }
                    }
                }
            }
        }
    }
    both?.let { (p, deps) ->
        AlertDialog(
            onDismissRequest = { both = null },
            title = { Text("Get ${p.name}?") },
            text = { Text("It uses cards from ${deps.joinToString { it.name }}, which you don't have yet. Get both?") },
            confirmButton = { FilledTonalButton(onClick = { both = null; get(p, deps) }) { Text("Get both") } },
            dismissButton = { TextButton(onClick = { both = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun GalleryRow(p: Gallery.Entry, have: Int?, busy: Boolean, anyBusy: Boolean, onGet: () -> Unit) {
    val thumb by produceState<ImageBitmap?>(null, p.id, p.thumbnail) {
        value = Gallery.thumbnail(p)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
    }
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val facts = listOfNotNull(
                    if (p.kind == "game") "Game" else "Deck",
                    p.players?.let { if (it.min == it.max) "${it.min} players" else "${it.min}–${it.max} players" },
                    "by ${p.author}",
                    if (p.size >= 1_048_576) "%.1f MB".format(p.size / 1_048_576.0) else "${maxOf(1, p.size / 1024)} KB",
                    if (p.audience == "adults") "Adults" else null,
                )
                Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                p.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            }
            when {
                busy -> CircularProgressIndicator(Modifier.size(28.dp))
                have != null && have >= p.version -> Text("Added", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                else -> FilledTonalButton(onClick = onGet, enabled = !anyBusy) { Text(if (have != null) "Update" else "Get") }
            }
        }
    }
}
