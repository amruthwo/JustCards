// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.update

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.repeatOnLifecycle
import io.github.amruthwo.justcards.BuildConfig
import io.github.amruthwo.justcards.core.Versions
import io.github.amruthwo.justcards.host.FoundGame
import kotlinx.coroutines.launch

private sealed interface Step {
    data object Idle : Step
    data object Checking : Step
    data object Latest : Step
    data class Found(val version: String, val url: String, val notes: String = "") : Step
    data class Downloading(val progress: Float) : Step
    data class Failed(val message: String) : Step
}

/**
 * The home screen's offer of a newer version, found when the app opened: Update downloads and installs it, Not now
 * puts it off for three days. A host found [nearby] with a version at least as new is offered instead: that needs no
 * internet, and a table on a newer version can't be joined without it. Nothing shows while this phone hosts (updating
 * stops the game).
 */
@Composable
fun UpdateCard(hosting: Boolean, nearby: List<FoundGame> = emptyList()) {
    androidx.lifecycle.compose.LocalLifecycleOwner.current.let { owner ->
        // Every time the app comes to the front, not only when it starts.
        androidx.compose.runtime.LaunchedEffect(owner) { owner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { Updater.autoCheck() } }
    }
    val ctx = LocalContext.current
    var peer by remember { mutableStateOf<Updater.Nearby?>(null) }
    var later by remember { mutableStateOf(emptySet<String>()) } // "Not now" for a phone nearby: until the app is opened again
    val hosts = nearby.map { it.key }.toSet()
    androidx.compose.runtime.LaunchedEffect(hosts) { peer = Updater.checkNearby(ctx, nearby) }
    val release = Updater.available.collectAsState().value
    if (hosting) return
    val near = peer?.takeIf { it.game.key in hosts && it.build.versionName !in later && (release == null || !Versions.isNewer(release.version, it.build.versionName)) }
    if (near != null) {
        Card(
            Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Update from a phone nearby", style = MaterialTheme.typography.titleMedium)
                androidx.compose.runtime.key(near.game.key, near.build.versionName) {
                    PeerUpdate(near.game.info.host, near.build.versionName, Updater.peerApkUrl(near.game.address, near.game.port)) { later = later + near.build.versionName }
                }
            }
        }
        return
    }
    if (release == null) return
    val scope = rememberCoroutineScope()
    val found = Step.Found(release.version, release.apkUrl)
    var step by remember(release.version) { mutableStateOf<Step>(found) }
    Card(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("A new Just Cards is here", style = MaterialTheme.typography.titleMedium)
            Text("Version ${release.version} is ready to install (you have ${BuildConfig.VERSION_NAME}).", style = MaterialTheme.typography.bodyMedium)
            InstallSteps(step, setStep = { step = if (it == Step.Idle) found else it }, scope = scope, onDismiss = { Updater.snooze(release.version) })
            if (step is Step.Found) TextButton(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.pageUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("What's new") }
        }
    }
}

/** Settings: this version, a button to look for a newer one on GitHub now, and whether the app looks when it opens. */
@Composable
fun GitHubUpdates() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Step>(Step.Idle) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Just Cards ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
        when (val s = step) {
            Step.Idle -> OutlinedButton(onClick = {
                step = Step.Checking
                scope.launch {
                    step = runCatching { Updater.checkGitHub() }.fold(
                        { r -> r?.let { Step.Found(it.version, it.apkUrl, it.notes) } ?: Step.Latest },
                        { Step.Failed("Couldn't reach GitHub. Updates need the internet; a nearby host's phone can update you without it.") },
                    )
                }
            }) { Text("Check for updates") }
            Step.Checking -> Text("Checking GitHub…", style = MaterialTheme.typography.bodySmall)
            Step.Latest -> Text("You have the latest version.", style = MaterialTheme.typography.bodySmall)
            else -> InstallSteps(s, setStep = { step = it }, scope = scope)
        }
        val auto by io.github.amruthwo.justcards.Settings.autoUpdate.collectAsState()
        Row(
            Modifier.fillMaxWidth().toggleable(auto, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = io.github.amruthwo.justcards.Settings::setAutoUpdate),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Look for updates when the app opens", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(auto, onCheckedChange = null)
        }
        TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.RELEASES_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
            Text("Release notes on GitHub")
        }
    }
}

/** Shown on a guest's table when the host's phone runs a newer Just Cards: update from it, no internet needed. */
@Composable
fun PeerUpdate(hostName: String, version: String, url: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Step>(Step.Found(version, url)) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$hostName's phone has Just Cards $version (you have ${BuildConfig.VERSION_NAME}).", style = MaterialTheme.typography.bodyMedium)
        InstallSteps(step, setStep = { step = if (it == Step.Idle) Step.Found(version, url) else it }, scope = scope, from = "$hostName's phone", onDismiss = onDismiss)
    }
}

@Composable
private fun InstallSteps(s: Step, setStep: (Step) -> Unit, scope: kotlinx.coroutines.CoroutineScope, from: String = "GitHub", onDismiss: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    when (s) {
        is Step.Found -> {
            if (s.notes.isNotBlank()) Text(s.notes.take(400), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (!Updater.canInstall(ctx)) { Updater.openInstallPermissionSettings(ctx); return@Button }
                    setStep(Step.Downloading(0f))
                    scope.launch {
                        runCatching { Updater.download(ctx, s.url) { p -> setStep(Step.Downloading(p)) } }
                            .onSuccess { f -> setStep(Step.Found(s.version, s.url)); Updater.install(ctx, f) }
                            .onFailure { setStep(Step.Failed("Download from $from failed: ${it.message}")) }
                    }
                }) { Text("Update to ${s.version}") }
                onDismiss?.let { TextButton(onClick = it) { Text("Not now") } }
            }
            if (!Updater.canInstall(ctx)) Text("Android will ask you once to allow Just Cards to install updates. Then tap Update again.", style = MaterialTheme.typography.bodySmall)
        }
        is Step.Downloading -> {
            Text("Downloading from $from…", style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
        }
        is Step.Failed -> {
            Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { setStep(Step.Idle) }) { Text("OK") }
        }
        else -> {}
    }
}
