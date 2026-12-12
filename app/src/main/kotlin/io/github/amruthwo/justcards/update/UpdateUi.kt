// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.update

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.amruthwo.justcards.BuildConfig
import kotlinx.coroutines.launch

private sealed interface Step {
    data object Idle : Step
    data object Checking : Step
    data object Latest : Step
    data class Found(val version: String, val url: String, val notes: String = "") : Step
    data class Downloading(val progress: Float) : Step
    data class Failed(val message: String) : Step
}

/** Settings: this version, and a button to look for a newer one on GitHub (only when tapped). */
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
        InstallSteps(step, setStep = { step = it }, scope = scope, from = "$hostName's phone", onDismiss = onDismiss)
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
