// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.amruthwo.justcards.ui.JustCardsTheme
import io.github.amruthwo.justcards.ui.PlaceholderScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { JustCardsTheme { PlaceholderScreen() } }
    }
}
