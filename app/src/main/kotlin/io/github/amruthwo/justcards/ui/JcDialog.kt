// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/** How a dialog is laid out on this screen. */
enum class DialogFit {
    /** A phone held upright: nearly the full width. */
    UPRIGHT,
    /** A short screen (a phone on its side): the buttons go up beside the title, so the content keeps the height. */
    SHORT,
    /** Room all round (tablet, laptop, table screen): the usual M3 dialog. */
    ROOMY;

    companion object {
        @Composable
        fun current(): DialogFit {
            val c = LocalConfiguration.current
            return when {
                c.screenHeightDp < 480 -> SHORT
                c.screenWidthDp < 600 -> UPRIGHT
                else -> ROOMY
            }
        }
    }
}

/**
 * Every dialog in the app, in place of M3's AlertDialog (same parts and colors). Upright on a phone it is the width
 * of the screen less 12dp each side (AlertDialog's platform width left only 320 of 411dp). On a short screen the
 * buttons sit at the end of the title row and the padding is 16dp, which gives the content about 70dp more.
 * [wide]: content in two columns when there is the width (Settings, Choose a game), up to 840dp; others up to 560dp.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JcDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    wide: Boolean = false,
    text: (@Composable () -> Unit)? = null,
) {
    val fit = DialogFit.current()
    // Margins first, then the cap, then fill: the cap must come before the fill or it is ignored.
    val outer = when (fit) {
        DialogFit.UPRIGHT -> Modifier.padding(horizontal = 12.dp, vertical = 16.dp)
        DialogFit.SHORT -> Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        DialogFit.ROOMY -> Modifier.padding(24.dp)
    }.widthIn(min = 280.dp, max = if (wide) 840.dp else 560.dp).then(if (fit == DialogFit.ROOMY && !wide) Modifier else Modifier.fillMaxWidth())
    BasicAlertDialog(
        onDismissRequest = onDismissRequest,
        // The dialog window already sits below the status bar and clear of a cutout (measured on the S24), but it reaches
        // down under the gesture bar: only the bottom inset is added here.
        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).then(outer).then(modifier),
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = AlertDialogDefaults.shape,
            color = AlertDialogDefaults.containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
        ) {
            val pad = if (fit == DialogFit.SHORT) 16.dp else 24.dp
            Column(Modifier.padding(pad)) {
                val buttons: @Composable () -> Unit = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.primary) {
                            ProvideTextStyle(MaterialTheme.typography.labelLarge) {
                                dismissButton?.invoke()
                                confirmButton()
                            }
                        }
                    }
                }
                if (fit == DialogFit.SHORT) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { title?.let { Title(it) } }
                        buttons()
                    }
                } else title?.let { Box(Modifier.padding(bottom = 16.dp)) { Title(it) } }
                text?.let {
                    Box(Modifier.weight(1f, fill = false)) {
                        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides AlertDialogDefaults.textContentColor) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium) { it() }
                        }
                    }
                }
                if (fit != DialogFit.SHORT) Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.CenterEnd) { buttons() }
            }
        }
    }
}

@Composable
private fun Title(content: @Composable () -> Unit) {
    CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides AlertDialogDefaults.titleContentColor) {
        ProvideTextStyle(MaterialTheme.typography.headlineSmall, content)
    }
}

/**
 * Dark status bar text over a light screen (and light over dark) while this screen shows. edgeToEdge picks the
 * text color from the system's dark mode, which left white text on the cream store with the phone in dark mode.
 */
@Composable
fun StatusBarFor(background: androidx.compose.ui.graphics.Color) {
    val view = androidx.compose.ui.platform.LocalView.current
    val light = background.luminance() > 0.5f
    androidx.compose.runtime.DisposableEffect(light) {
        val window = (view.context as? android.app.Activity)?.window
        val c = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val old = c?.isAppearanceLightStatusBars
        c?.isAppearanceLightStatusBars = light
        onDispose { if (old != null) c.isAppearanceLightStatusBars = old }
    }
}
