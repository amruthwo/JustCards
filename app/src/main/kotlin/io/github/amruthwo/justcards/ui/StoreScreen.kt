// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.amruthwo.justcards.R
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.core.Game
import io.github.amruthwo.justcards.core.Games
import io.github.amruthwo.justcards.core.Rank
import io.github.amruthwo.justcards.core.Store
import io.github.amruthwo.justcards.core.Suit
import io.github.amruthwo.justcards.core.pack.Packs
import io.github.amruthwo.justcards.packs.Gallery
import io.github.amruthwo.justcards.packs.PackStore
import io.github.amruthwo.justcards.ui.cards.CardPainter
import io.github.amruthwo.justcards.ui.cards.Face
import io.github.amruthwo.justcards.ui.cards.PlayingCard
import kotlinx.coroutines.launch

/**
 * House of Cards: the free store. "Recently added" (the newest games, built in or from the gallery on the project's
 * website), "Game updates" (new versions of packs, yours first), then a shelf for each kind of game holding both, the gallery's freestyle games and decks, and games still
 * to come (docs/gallery/soon.json). Nothing is sold. Getting a
 * pack downloads it, checks it against the gallery's checksum, and then shows the same import dialog as a file
 * opened from another app. The website's store (docs/gallery/index.html) shows the same shelves.
 */
@Composable
fun StoreScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val adult by Settings.adultPacks.collectAsState()
    val mine by PackStore.packs.collectAsState()
    val table by Nav.table.collectAsState()
    var tries by remember { mutableStateOf(0) }
    var index by remember { mutableStateOf<Gallery.Index?>(null) }
    var soon by remember { mutableStateOf<List<Gallery.Soon>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var both by remember { mutableStateOf<Pair<Gallery.Entry, List<Gallery.Entry>>?>(null) }
    var open by remember { mutableStateOf<Item?>(null) }
    var guide by remember { mutableStateOf<String?>(null) }
    var myPacks by rememberSaveable { mutableStateOf(false) }
    if (myPacks) { PacksScreen(fromStore = true) { myPacks = false }; return }
    LaunchedEffect(tries) {
        error = null
        index = try { Gallery.index() } catch (e: Exception) { error = "Card packs couldn't be loaded. Check the internet connection."; null }
        soon = Gallery.soon()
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
    fun getPack(p: Gallery.Entry) {
        val missing = p.needs().filter { id -> Packs.latest(id) == null }.mapNotNull { id -> index?.packs?.firstOrNull { it.id == id } }
        if (missing.isEmpty()) get(p) else both = p to missing
    }
    // A host at its table can start a built-in game from here.
    val canPlay = table?.isHost == true
    val theme = Design.theme(Settings.theme.collectAsState().value)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val painter = remember(theme) { CardPainter(theme, Settings.fourColor.value, measurer) }
    val felt = hex(theme.table.base)

    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
    fun matches(vararg text: String?) = words.all { w -> text.filterNotNull().joinToString(" ").lowercase().contains(w) }
    val packs = index?.packs.orEmpty().filter { adult || it.audience != "adults" }
    val have = { p: Gallery.Entry -> mine.filter { it.id == p.id }.maxOfOrNull { it.manifest.version } }
    val builtIn = Games.all.map { Item.BuiltIn(it) }
    val all: List<Item> = builtIn + packs.map { Item.Pack(it) } + soon.map { Item.Soon(it) }

    StatusBarFor(MaterialTheme.colorScheme.surface)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            val short = maxHeight < 480.dp
            // Tiles: two and a bit across a phone, so the shelf shows it scrolls; bigger on wide screens.
            // On a short screen, a size that fits a whole shelf (heading, cover, name) under the header.
            val tile = if (short) 160.dp else (maxWidth / (if (maxWidth < 600.dp) 2.35f else if (maxWidth < 1000.dp) 3.6f else 5.2f)).coerceIn(148.dp, 240.dp)
            val pad = if (maxWidth < 600.dp) 16.dp else 24.dp
            val searchBox: @Composable (Modifier) -> Unit = { m ->
                OutlinedTextField(query, { query = it }, m, singleLine = true, placeholder = { Text("Search games and decks") },
                    shape = MaterialTheme.shapes.extraLarge,
                    trailingIcon = if (query.isEmpty()) null else ({ androidx.compose.material3.IconButton(onClick = { query = "" }, Modifier.semantics { contentDescription = "Clear search" }) { Text("✕") } }))
            }
            val chips: @Composable () -> Unit = {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((k, label) in listOf("" to "All", "game" to "Games", "deck" to "Decks", "soon" to "Coming soon"))
                        FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(label) })
                }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(if (short) 12.dp else 18.dp)) {
                item("head") {
                    Column(Modifier.padding(horizontal = pad).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val title: @Composable () -> Unit = {
                            Icon(painterResource(R.drawable.ic_sym_storefront), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("House of Cards", style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                        }
                        if (short) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            // A phone on its side: one row.
                            TextButton(onClick = onClose) { Text("‹ Back") }
                            title()
                            searchBox(Modifier.weight(1f))
                            OutlinedButton(onClick = { myPacks = true }) { Text("My packs") }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = onClose) { Text("‹ Back") }
                                Spacer(Modifier.weight(1f))
                                OutlinedButton(onClick = { myPacks = true }) { Text("My packs") }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { title() }
                            Text("Every game and deck here is free.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (!short) searchBox(Modifier.fillMaxWidth())
                        chips()
                    }
                }
                if (words.isEmpty() && kind.isEmpty()) {
                    // The shop window: shelves.
                    val packGames = packs.filter { it.kind == "game" }
                    val packDecks = packs.filter { it.kind == "deck" }
                    // Recently added: the newest games, built in or from the gallery (Store.recent).
                    val recent = Store.recent(packGames.map { Item.Pack(it) as Item to (it.added ?: "") }, Games.all.map { Item.BuiltIn(it) as Item to Store.addedOn(it.id) })
                    shelf("new", "Recently added", "The newest games, built in or free to download.".takeUnless { short }, pad) {
                        items(recent, key = { "new:" + it.key }) { item -> Tile(item, if (short) tile else tile * 1.25f, painter, felt, have, busy, canPlay, { open = it }, ::getPack) }
                    }
                    // Game updates: packs you have with a newer version first, then the latest new versions of games and decks.
                    val outdated = packs.filter { p -> have(p).let { it != null && it < p.version } }
                    val updates = (outdated + packs.filter { it.updated != null }.sortedByDescending { it.updated }).distinctBy { it.id }.take(Store.RECENT)
                    if (updates.isNotEmpty()) shelf("upd", "Game updates", (if (outdated.isNotEmpty()) "New versions of games and decks. Tap Update on yours." else "New versions of games and decks.").takeUnless { short }, pad) {
                        items(updates, key = { it.id }) { p -> Tile(Item.Pack(p), tile, painter, felt, have, busy, canPlay, { open = it }, ::getPack) }
                    }
                    when {
                        error != null -> item("err") {
                            Row(Modifier.padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(error!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                                FilledTonalButton(onClick = { tries++ }) { Text("Try again") }
                            }
                        }
                        index == null -> item("wait") { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                    }
                    // A shelf for each kind of game: the built-in games, then the gallery's games of that kind.
                    for (group in Games.groups) {
                        val games: List<Item> = Games.all.filter { it.group == group }.map { Item.BuiltIn(it) } + packGames.filter { it.shelf == group }.map { Item.Pack(it) }
                        if (games.isNotEmpty()) shelf("g:$group", group, null, pad) {
                            items(games, key = { it.key }) { item -> Tile(item, tile, painter, felt, have, busy, canPlay, { open = it }, ::getPack) }
                        }
                    }
                    val freestyle = packGames.filter { it.shelf == null }
                    if (freestyle.isNotEmpty()) shelf("pg", "Games from players", "Card packs made with the deck builder.".takeUnless { short }, pad) {
                        items(freestyle, key = { it.id }) { p -> Tile(Item.Pack(p), tile, painter, felt, have, busy, canPlay, { open = it }, ::getPack) }
                    }
                    if (packDecks.isNotEmpty()) shelf("pd", "Decks", "Card faces to play any game with.".takeUnless { short }, pad) {
                        items(packDecks, key = { it.id }) { p -> Tile(Item.Pack(p), tile, painter, felt, have, busy, canPlay, { open = it }, ::getPack) }
                    }
                    if (soon.isNotEmpty()) shelf("soon", "Coming soon", "Games on the way, in a future update.".takeUnless { short }, pad) {
                        items(soon, key = { it.id }) { s -> Tile(Item.Soon(s), tile, painter, felt, have, busy, canPlay, { open = it }, ::getPack) }
                    }
                } else {
                    val shown = all.filter { item ->
                        when (item) {
                            is Item.BuiltIn -> (kind == "" || kind == "game") && matches(item.g.name, item.g.blurb, item.g.group)
                            is Item.Pack -> (kind == "" || kind == item.p.kind) && matches(item.p.name, item.p.summary, item.p.author, *item.p.tags.toTypedArray())
                            is Item.Soon -> (kind == "" || kind == "soon") && matches(item.s.name, item.s.summary, item.s.group)
                        }
                    }
                    item("results") {
                        if (shown.isEmpty()) Text(if (kind == "soon") "Nothing announced just now." else "Nothing matches.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = pad))
                        FlowRow(Modifier.padding(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            for (it in shown) Tile(it, tile, painter, felt, have, busy, canPlay, { open = it }, ::getPack)
                        }
                    }
                }
                item("foot") {
                    Text("Made a pack? Add it to House of Cards from the deck builder at amruthwo.github.io/JustCards/builder.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = pad))
                }
            }
        }
    }
    open?.let { item ->
        Details(item, painter, felt, have, busy, canPlay, onDismiss = { open = null },
            howToPlay = { guide = it }, play = { g -> open = null; Nav.startGame.value = g.id; onClose() }, getPack = { open = null; getPack(it) })
    }
    guide?.let { GuideDialog(it) { guide = null } }
    both?.let { (p, deps) ->
        JcDialog(
            onDismissRequest = { both = null },
            title = { Text("Get ${p.name}?") },
            text = { Text("It uses cards from ${deps.joinToString { it.name }}, which you don't have yet. Get both?") },
            confirmButton = { FilledTonalButton(onClick = { both = null; get(p, deps) }) { Text("Get both") } },
            dismissButton = { TextButton(onClick = { both = null }) { Text("Cancel") } },
        )
    }
}

/** One thing on the shelves. */
private sealed class Item {
    class BuiltIn(val g: Game) : Item()
    class Pack(val p: Gallery.Entry) : Item()
    class Soon(val s: Gallery.Soon) : Item()
    /** Unique on a shelf: a built-in game and a pack may share a name. */
    val key: String get() = when (this) { is BuiltIn -> "g:${g.id}"; is Pack -> "p:${p.id}"; is Soon -> "s:${s.id}" }
}

/** A shelf: a heading, an optional line under it, and a row of tiles that scrolls sideways. */
private fun androidx.compose.foundation.lazy.LazyListScope.shelf(
    key: String, title: String, sub: String?, pad: Dp, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) = item("shelf:$key") {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.padding(horizontal = pad)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

private fun players(min: Int, max: Int) = when {
    min == max && min == 1 -> "Solo"
    min == max -> "$min players"
    else -> "$min–$max players"
}

private fun facts(item: Item): String = when (item) {
    is Item.BuiltIn -> players(item.g.players.first, item.g.players.last)
    is Item.Pack -> listOfNotNull(if (item.p.kind == "game") "Game" else "Deck", item.p.players?.let { players(it.min, it.max) }).joinToString(" · ")
    is Item.Soon -> item.s.players?.let { players(it.min, it.max) } ?: item.s.group
}

/** The tile on a shelf: a cover, the name, a line of facts, and what you can do (Included, Get, Soon). */
@Composable
private fun Tile(
    item: Item, width: Dp, painter: CardPainter, felt: Color, have: (Gallery.Entry) -> Int?, busy: String?, canPlay: Boolean,
    onOpen: (Item) -> Unit, getPack: (Gallery.Entry) -> Unit,
) {
    val name = when (item) { is Item.BuiltIn -> item.g.name; is Item.Pack -> item.p.name; is Item.Soon -> item.s.name }
    Surface(onClick = { onOpen(item) }, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.width(width)) {
        Column {
            Cover(item, painter, felt, Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(20.dp)))
            Column(Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                // Up to two lines, and every tile on a shelf the same height.
                Text(name, style = MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(facts(item), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.heightIn(min = 40.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Action(item, have, busy, compact = true, getPack = getPack)
                }
            }
        }
    }
}

/** Included, Get, Update, Added, or Coming soon. */
@Composable
private fun Action(item: Item, have: (Gallery.Entry) -> Int?, busy: String?, compact: Boolean, getPack: (Gallery.Entry) -> Unit) {
    when (item) {
        is Item.BuiltIn -> if (Store.addOn(item.g.id)) {
            // Games after 0.5.0 come with the app but stay off the game list until added here.
            val added by Settings.added.collectAsState()
            if (item.g.id in added) OutlinedButton(onClick = { Settings.setAdded(item.g.id, false) }) { Text("Remove") }
            else FilledTonalButton(onClick = { Settings.setAdded(item.g.id, true) }) { Text("Add") }
        } else Text("Included · Free", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        is Item.Soon -> Text("Coming soon", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
        is Item.Pack -> {
            val h = have(item.p)
            when {
                busy == item.p.id -> CircularProgressIndicator(Modifier.size(24.dp))
                h != null && h >= item.p.version -> Text("Added", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                else -> FilledTonalButton(onClick = { getPack(item.p) }, enabled = busy == null,
                    contentPadding = if (compact) PaddingValues(horizontal = 16.dp) else androidx.compose.material3.ButtonDefaults.ContentPadding,
                    modifier = if (compact) Modifier.height(36.dp) else Modifier) { Text(if (h != null) "Update · Free" else "Get · Free") }
            }
        }
    }
}

/** A built-in game's three cards fanned on the felt, a pack's own picture, or three face-down cards for one to come. */
@Composable
private fun Cover(item: Item, painter: CardPainter, felt: Color, modifier: Modifier) {
    when (item) {
        is Item.BuiltIn -> Fan(Store.cover(item.g.id).map(::faceOf), painter, felt, modifier)
        is Item.Soon -> Box(modifier) {
            Fan(List(3) { Face(null, null, false) }, painter, felt, Modifier.fillMaxSize())
            Text("Soon", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 10.dp, vertical = 2.dp))
        }
        is Item.Pack -> {
            val thumb by produceState<ImageBitmap?>(null, item.p.id, item.p.thumbnail) {
                value = Gallery.thumbnail(item.p)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
            }
            Box(modifier.background(felt), contentAlignment = Alignment.Center) {
                thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
        }
    }
}

@Composable
private fun Fan(cards: List<Face>, painter: CardPainter, felt: Color, modifier: Modifier) {
    BoxWithConstraints(modifier.background(felt)) {
        val h = maxHeight * 0.68f
        val w = h / Design.tokens.layout.cardAspect
        cards.forEachIndexed { i, f ->
            PlayingCard(f, painter, Modifier.align(Alignment.Center).offset(y = -maxHeight * 0.03f).size(w, h).graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 1.6f)
                rotationZ = (i - (cards.size - 1) / 2f) * 16f
            })
        }
    }
}

/** "AS", "10H", "RJ", or a face ("tarot/major-0"): as [io.github.amruthwo.justcards.core.Card.toString] writes them. */
private fun faceOf(code: String): Face = when {
    code.startsWith(io.github.amruthwo.justcards.core.TextCards.PREFIX) -> io.github.amruthwo.justcards.core.Store.coverCard(code)!!.let { Face(Rank.SPECIAL, null, false, it.face, text = it.text, kind = it.kind) }
    '/' in code -> Face(Rank.SPECIAL, null, false, code)
    code == "RJ" || code == "BJ" -> Face(Rank.JOKER, null, code == "RJ")
    else -> {
        val rank = Rank.standard.first { it.label == code.dropLast(1) }
        val suit = Suit.entries.first { it.name.first() == code.last() }
        Face(rank, suit, suit.red)
    }
}

/** A closer look: a bigger cover, what it is, and what you can do with it. */
@Composable
private fun Details(
    item: Item, painter: CardPainter, felt: Color, have: (Gallery.Entry) -> Int?, busy: String?, canPlay: Boolean,
    onDismiss: () -> Unit, howToPlay: (String) -> Unit, play: (Game) -> Unit, getPack: (Gallery.Entry) -> Unit,
) {
    val fit = DialogFit.current()
    val title = when (item) { is Item.BuiltIn -> item.g.name; is Item.Pack -> item.p.name; is Item.Soon -> item.s.name }
    JcDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            val about: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val line = when (item) {
                        is Item.BuiltIn -> listOf(facts(item), item.g.group, "In the app since ${Store.since[item.g.id] ?: "0.1.0"}")
                        is Item.Pack -> listOfNotNull(facts(item), "by ${item.p.author}", item.p.minutes?.let { "$it min" },
                            if (item.p.size >= 1_048_576) "%.1f MB".format(item.p.size / 1_048_576.0) else "${maxOf(1, item.p.size / 1024)} KB",
                            if (item.p.audience == "adults") "Adults" else null)
                        is Item.Soon -> listOfNotNull(facts(item).takeIf { it != item.s.group }, item.s.group.ifBlank { null })
                    }
                    Text(line.joinToString(" · "), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(when (item) {
                        is Item.BuiltIn -> item.g.blurb
                        is Item.Pack -> item.p.summary ?: ""
                        is Item.Soon -> item.s.summary
                    }, style = MaterialTheme.typography.bodyMedium)
                    Text(when (item) {
                        is Item.BuiltIn -> if (Store.addOn(item.g.id)) "Free and in the app. Add puts it in Choose a game; Remove takes it off the list again."
                            else if (canPlay) "Free and already in the app. Play starts it at your table." else "Free and already in the app: open your table and pick it in Choose a game."
                        is Item.Pack -> "Free. The pack is checked before it is added, and nothing in it can run."
                        is Item.Soon -> "Free, like everything here. It comes in a future update of the app."
                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (fit == DialogFit.SHORT) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Cover(item, painter, felt, Modifier.width(200.dp).aspectRatio(1.5f).clip(RoundedCornerShape(20.dp)))
                Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { about() }
            } else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Cover(item, painter, felt, Modifier.fillMaxWidth().widthIn(max = 420.dp).aspectRatio(1.8f).clip(RoundedCornerShape(24.dp)))
                about()
            }
        },
        dismissButton = when (item) {
            is Item.BuiltIn -> ({ TextButton(onClick = { howToPlay(item.g.id) }) { Text("How to play") } })
            is Item.Pack -> ({ TextButton(onClick = onDismiss) { Text("Close") } })
            is Item.Soon -> null
        },
        confirmButton = {
            when {
                item is Item.BuiltIn && Store.addOn(item.g.id) && item.g.id !in Settings.added.collectAsState().value -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Play adds it too.
                    if (canPlay) OutlinedButton(onClick = { Settings.setAdded(item.g.id, true); play(item.g) }) { Text("Add and play") }
                    Button(onClick = { Settings.setAdded(item.g.id, true) }) { Text("Add") }
                }
                item is Item.BuiltIn && Store.addOn(item.g.id) -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { Settings.setAdded(item.g.id, false) }) { Text("Remove") }
                    if (canPlay) Button(onClick = { play(item.g) }) { Text("Play") }
                }
                item is Item.BuiltIn && canPlay -> Button(onClick = { play(item.g) }) { Text("Play") }
                item is Item.Pack && !(have(item.p).let { it != null && it >= item.p.version }) -> Action(item, have, busy, compact = false, getPack = getPack)
                else -> TextButton(onClick = onDismiss) { Text(if (item is Item.Soon) "Close" else "Done") }
            }
        },
    )
}
