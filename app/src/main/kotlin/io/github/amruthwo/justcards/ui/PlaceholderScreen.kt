// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.amruthwo.justcards.BuildConfig
import io.github.amruthwo.justcards.R
import io.github.amruthwo.justcards.core.PROTOCOL_VERSION

@Composable
fun PlaceholderScreen() {
    Scaffold { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.placeholder_title), style = MaterialTheme.typography.displaySmall)
            Text(stringResource(R.string.placeholder_body), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.placeholder_version, BuildConfig.VERSION_NAME, PROTOCOL_VERSION),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}
