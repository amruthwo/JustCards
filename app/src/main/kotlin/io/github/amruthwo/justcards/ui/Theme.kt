// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Placeholder theme; the real design system (themes, shapes, motion tokens shared with web) comes in Phase 1. */
val FeltGreen = Color(0xFF355624)
private val CardCream = Color(0xFFF7F0E3)
private val SuitRed = Color(0xFFC92C25)

@Composable
fun JustCardsTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Color(0xFF9CCB7E), secondary = Color(0xFFFFB4A9), background = Color(0xFF1B1A15))
    } else {
        lightColorScheme(primary = FeltGreen, secondary = SuitRed, background = CardCream)
    }
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), content = content)
}
