// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.amruthwo.justcards.Settings
import io.github.amruthwo.justcards.host.Hosting
import io.github.amruthwo.justcards.play.GuestTable
import io.github.amruthwo.justcards.play.Profile
import io.github.amruthwo.justcards.play.TableSource
import kotlinx.coroutines.flow.MutableStateFlow

/** Which table is open, if any. Kept outside composition so it survives rotation. */
object Nav {
    val table = MutableStateFlow<TableSource?>(null)
    /** The welcome tour is showing (first launch, or replayed from Settings or Home). */
    val welcome = MutableStateFlow(false)
    /** A pack file opened or shared from another app, waiting to be looked at and added. */
    val incoming = MutableStateFlow<android.net.Uri?>(null)
    /** The pack manager is open. */
    val packs = MutableStateFlow(false)
    /** House of Cards, the store, is open. */
    val store = MutableStateFlow(false)
    /** A built-in game picked in the store with Play: the host's table starts it. */
    val startGame = MutableStateFlow<String?>(null)
}

@Composable
fun App() {
    val packsOpen by Nav.packs.collectAsState()
    val storeOpen by Nav.store.collectAsState()
    val incoming by Nav.incoming.collectAsState()
    val theme = Design.theme(Settings.theme.collectAsState().value)
    when {
        storeOpen -> JustCardsTheme(theme) { StoreScreen { Nav.store.value = false } }
        packsOpen -> JustCardsTheme(theme) { PacksScreen { Nav.packs.value = false } }
        else -> Screens()
    }
    // A pack opened from another app: look at it and decide, over whatever is showing.
    incoming?.let { uri -> JustCardsTheme(theme) { ImportDialog(uri) { Nav.incoming.value = null } } }
}

@Composable
private fun Screens() {
    val ctx = LocalContext.current
    val current by Nav.table.collectAsState()
    val running by Hosting.running.collectAsState()
    // A running host goes straight to its table (for example after tapping the hosting notification).
    if (current == null && running) Nav.table.value = Hosting.local(ctx)

    val welcome by Nav.welcome.collectAsState()
    if (welcome || !Settings.seenWelcome) {
        JustCardsTheme(Design.theme(Settings.theme.collectAsState().value)) { Welcome { Nav.welcome.value = false } }
        if (!welcome) Nav.welcome.value = true
        return
    }
    val source = current
    if (source == null) {
        HomeScreen(
            play = { Nav.table.value = Hosting.local(ctx) },
            join = { host, port ->
                val p = Profile(Settings.clientId, Settings.name.value.ifBlank { "Guest" }, Settings.emoji.value, Settings.color.value)
                Nav.table.value = GuestTable(host, port, p).also { it.start() }
            },
        )
        return
    }
    fun leave() {
        (source as? GuestTable)?.leave()
        Nav.table.value = null
    }
    if (source is GuestTable) {
        androidx.compose.runtime.DisposableEffect(source) {
            source.onTakeOver = { m -> io.github.amruthwo.justcards.play.Handover.receive(ctx, source, m) }
            onDispose { source.onTakeOver = null }
        }
        val ready by source.ready.collectAsState()
        if (!ready) {
            BackHandler(onBack = ::leave)
            JustCardsTheme(Design.theme(Settings.theme.collectAsState().value)) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        CircularProgressIndicator()
                        Text("Connecting to ${source.host}…")
                        TextButton(onClick = ::leave) { Text("Cancel") }
                    }
                }
            }
            return
        }
    }
    TableScreen(source, onLeave = { if (source is GuestTable) leave() else Nav.table.value = null })
}
