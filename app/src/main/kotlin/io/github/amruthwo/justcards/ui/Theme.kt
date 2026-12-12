// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** Material colours from one of the shared themes (design/themes.json). */
@Composable
fun JustCardsTheme(spec: ThemeSpec, content: @Composable () -> Unit) {
    val colors = remember(spec.id) {
        val u = spec.ui
        if (spec.dark) darkColorScheme(
            primary = hex(u.primary), onPrimary = hex(u.onPrimary), secondary = hex(u.secondary), tertiary = hex(u.tertiary),
            surface = hex(u.surface), onSurface = hex(u.onSurface), background = hex(spec.table.base), onBackground = hex(u.onTable),
            surfaceContainer = hex(spec.table.center), surfaceContainerLow = hex(u.surface), surfaceContainerHigh = hex(spec.table.line),
        ) else lightColorScheme(
            primary = hex(u.primary), onPrimary = hex(u.onPrimary), secondary = hex(u.secondary), tertiary = hex(u.tertiary),
            surface = hex(u.surface), onSurface = hex(u.onSurface), background = hex(spec.table.base), onBackground = hex(u.onTable),
        )
    }
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), content = content)
}
