// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.core.pack.Manifest
import io.github.amruthwo.justcards.core.pack.Pack
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.Packs
import io.github.amruthwo.justcards.packs.PackStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The packs on this phone: add one from a file, look at its details and credits, share it, or remove it. */
@Composable
fun PacksScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val ctx = LocalContext.current
    val packs by PackStore.packs.collectAsState()
    val adult by Settings.adultPacks.collectAsState()
    var details by remember { mutableStateOf<Pack?>(null) }
    var confirmDelete by remember { mutableStateOf<Pack?>(null) }
    var gallery by remember { mutableStateOf(false) }
    if (gallery) { GalleryScreen { gallery = false }; return }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) Nav.incoming.value = uri }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("‹ Back") }
                Text("Card packs", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            }
            Text(
                "Packs add games and decks made by other people. Open a .jcdx file from your downloads or a chat, " +
                    "or share one to Just Cards. Each pack is checked before it is added, and nothing in it can run.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { gallery = true }, Modifier.weight(1f)) { Text("Browse the gallery") }
                FilledTonalButton(onClick = { pick.launch(arrayOf("*/*")) }, Modifier.weight(1f)) { Text("Add a pack file") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Show packs for adults", style = MaterialTheme.typography.titleSmall)
                    Text("Packs rated for adults stay out of the game list unless this is on.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(adult, { Settings.setAdultPacks(it) })
            }
            if (packs.isEmpty()) Text("No packs yet.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 16.dp))
            for (p in packs) PackRow(p, onDetails = { details = p }, onShare = { share(ctx, p) }, onDelete = { confirmDelete = p })
            Spacer(Modifier.padding(8.dp))
        }
    }
    details?.let { PackDetails(it) { details = null } }
    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Remove ${p.name()}?") },
            text = { Text("You can add it again from its file.") },
            confirmButton = {
                TextButton(onClick = {
                    if (!PackStore.delete(p.key)) Toast.makeText(ctx, "The table is using this pack. Start another game first.", Toast.LENGTH_LONG).show()
                    confirmDelete = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

private fun share(ctx: android.content.Context, p: Pack) {
    val f = PackStore.file(p.key)
    // Share under a readable name: copy into the shared cache folder as "<name>.jcdx".
    val name = p.name().replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "pack" } + ".jcdx"
    val out = java.io.File(ctx.cacheDir, "shared-packs").apply { mkdirs() }.let { java.io.File(it, name) }
    f.copyTo(out, overwrite = true)
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", out)
    val send = Intent(Intent.ACTION_SEND).setType(PackReader.MIMETYPE).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, "Share ${p.name()}"))
}

private fun sizeText(bytes: Long) = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes bytes"
}

private fun Pack.size(): Long = files.values.sumOf { it.size.toLong() }

private fun Pack.kindText(): String = buildString {
    append(if (manifest.kind == Manifest.DECK) "Deck" else "Game")
    manifest.players?.let { append(" · ${if (it.min == it.max) "${it.min}" else "${it.min}–${it.max}"} players") }
    append(" · ${manifest.audience.replaceFirstChar { it.uppercase() }}")
}

@Composable
private fun Thumb(p: Pack) {
    val bmp = remember(p.key) { p.manifest.thumbnail?.let { p.files[it] }?.let { b -> runCatching { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }.getOrNull() } }
    Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize())
        else Text(if (p.manifest.kind == Manifest.DECK) "🂠" else "♣", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
private fun PackRow(p: Pack, onDetails: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh, onClick = onDetails) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Thumb(p)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.kindText()} · ${sizeText(p.size())}", style = MaterialTheme.typography.bodySmall)
                    Text("By ${p.manifest.author.name}${p.manifest.versionName?.let { " · version $it" } ?: ""}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val missing = Packs.missing(p)
            if (missing.isNotEmpty()) Text("Needs the deck ${missing.joinToString()}. Add that pack too.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDetails) { Text("Details") }
                TextButton(onClick = onShare) { Text("Share") }
                TextButton(onClick = onDelete) { Text("Remove") }
            }
        }
    }
}

/** Everything about a pack: summary, who made it, its licence, credits for its pictures, and its rule sheet. */
@Composable
fun PackDetails(p: Pack, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(p.name()) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PackFacts(p)
                (p.rules[p.lang] ?: p.rules.values.firstOrNull())?.let {
                    Text("Rules", style = MaterialTheme.typography.titleSmall)
                    Text(it.take(4000), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun PackFacts(p: Pack) {
    val m = p.manifest
    m.summary?.let { Text(it.get(p.lang, p.lang), style = MaterialTheme.typography.bodyMedium) }
    Text("${p.kindText()} · ${sizeText(p.size())}", style = MaterialTheme.typography.bodySmall)
    Text("By ${m.author.name}${m.author.url?.let { " ($it)" } ?: ""}. Licence: ${m.license}." + (m.versionName?.let { " Version $it." } ?: ""), style = MaterialTheme.typography.bodySmall)
    m.basedOn?.let { Text("Based on ${it.id} version ${it.version}${it.author?.let { a -> " by $a" } ?: ""}.", style = MaterialTheme.typography.bodySmall) }
    val pictures = p.files.keys.filter { it.startsWith("img/") || it == m.thumbnail }
    if (pictures.isNotEmpty()) {
        Text("Pictures", style = MaterialTheme.typography.titleSmall)
        for (c in m.credits) Text(
            listOfNotNull(c.title, c.author?.let { "by $it" }, c.license, c.source, c.changes).joinToString(" · ") + " (${c.files.size} ${if (c.files.size == 1) "picture" else "pictures"})",
            style = MaterialTheme.typography.bodySmall,
        )
        val uncredited = pictures.count { f -> m.credits.none { f in it.files } }
        if (uncredited > 0) Text("$uncredited ${if (uncredited == 1) "picture has" else "pictures have"} no credit given.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A pack file opened or shared from another app: checked, then shown so the person can decide to add it. */
@Composable
fun ImportDialog(uri: Uri, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var result by remember(uri) { mutableStateOf<PackStore.Incoming?>(null) }
    LaunchedEffect(uri) { result = withContext(Dispatchers.IO) { PackStore.read(ctx, uri) } }
    val r = result
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(when (r) { null -> "Checking the pack…"; is PackStore.Incoming.Refused -> "This pack can't be added"; is PackStore.Incoming.Ready -> r.pack.name() }) },
        text = {
            when (r) {
                null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                is PackStore.Incoming.Refused -> Text(r.reason)
                is PackStore.Incoming.Ready -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PackFacts(r.pack)
                    val e = r.existing
                    when {
                        e == null -> {}
                        e.key == r.pack.key -> Text("You already have this pack.", style = MaterialTheme.typography.bodyMedium)
                        e.manifest.version < r.pack.manifest.version -> Text("This updates version ${e.manifest.versionName ?: e.manifest.version} you have.", style = MaterialTheme.typography.bodyMedium)
                        else -> Text("You have a newer version (${e.manifest.versionName ?: e.manifest.version}). Both will be kept.", style = MaterialTheme.typography.bodyMedium)
                    }
                    val missing = Packs.missing(r.pack)
                    if (missing.isNotEmpty()) Text("It uses the deck ${missing.joinToString()}, which you don't have yet. Add that pack too.", color = MaterialTheme.colorScheme.error)
                    if (r.pack.manifest.audience == "adults" && !Settings.adultPacks.value) Text("Rated for adults: it stays out of the game list until you turn on adult packs in Card packs.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            if (r is PackStore.Incoming.Ready && r.existing?.key != r.pack.key) FilledTonalButton(onClick = {
                PackStore.add(r)
                Toast.makeText(ctx, "Added ${r.pack.name()}", Toast.LENGTH_SHORT).show()
                onDone()
            }) { Text(if (r.existing != null && r.existing.manifest.version < r.pack.manifest.version) "Update" else "Add") }
            else TextButton(onClick = onDone) { Text("Close") }
        },
        dismissButton = { if (r is PackStore.Incoming.Ready && r.existing?.key != r.pack.key) TextButton(onClick = onDone) { Text("Cancel") } },
    )
}
