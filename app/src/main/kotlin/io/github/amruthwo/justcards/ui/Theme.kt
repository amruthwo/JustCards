// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp

/**
 * Material 3 Expressive, coloured by one of the shared themes (design/themes.json): every colour role,
 * springy expressive motion, JC Flex type and extra-round shapes.
 */
@Composable
fun JustCardsTheme(spec: ThemeSpec, content: @Composable () -> Unit) {
    val colors = remember(spec.id) {
        val u = spec.ui
        val c = { s: String -> hex(s) }
        if (spec.dark) darkColorScheme(
            primary = c(u.primary), onPrimary = c(u.onPrimary), primaryContainer = c(u.primaryContainer), onPrimaryContainer = c(u.onPrimaryContainer),
            secondary = c(u.secondary), secondaryContainer = c(u.secondaryContainer), onSecondaryContainer = c(u.onSecondaryContainer),
            tertiary = c(u.tertiary), tertiaryContainer = c(u.tertiaryContainer), onTertiaryContainer = c(u.onTertiaryContainer),
            surface = c(u.surface), onSurface = c(u.onSurface), background = c(spec.table.base), onBackground = c(u.onTable),
            surfaceContainer = c(spec.table.center), surfaceContainerLow = c(u.surface), surfaceContainerHigh = c(u.surfaceContainerHigh),
            surfaceContainerHighest = c(spec.table.line),
        ) else lightColorScheme(
            primary = c(u.primary), onPrimary = c(u.onPrimary), primaryContainer = c(u.primaryContainer), onPrimaryContainer = c(u.onPrimaryContainer),
            secondary = c(u.secondary), secondaryContainer = c(u.secondaryContainer), onSecondaryContainer = c(u.onSecondaryContainer),
            tertiary = c(u.tertiary), tertiaryContainer = c(u.tertiaryContainer), onTertiaryContainer = c(u.onTertiaryContainer),
            surface = c(u.surface), onSurface = c(u.onSurface), background = c(spec.table.base), onBackground = c(u.onTable),
            surfaceContainerHigh = c(u.surfaceContainerHigh),
        )
    }
    val type = remember { JcType.typography() }
    val shapes = remember {
        Shapes(
            extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(36.dp),
        )
    }
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), shapes = shapes, typography = type, content = content)
}
