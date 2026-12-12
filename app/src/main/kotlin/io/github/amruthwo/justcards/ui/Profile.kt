// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.justcards.Settings

/** A player's picture: their emoji on their coloured circle. [fallback] picks a colour when they chose none. */
@Composable
fun Avatar(emoji: String, color: Int, size: Dp, modifier: Modifier = Modifier, fallback: Int = 0) {
    Box(
        modifier.size(size).clip(CircleShape).background(hex(Design.tokens.avatar(color, fallback))),
        contentAlignment = Alignment.Center,
    ) { Text(emoji, fontSize = (size.value * 0.55f).sp) }
}

/** Name, emoji and colour, remembered on this device and used at every table. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileDialog(onDone: () -> Unit) {
    val name by Settings.name.collectAsState()
    val emoji by Settings.emoji.collectAsState()
    val color by Settings.color.collectAsState()
    var nameField by remember { mutableStateOf(name) }
    var pickEmoji by remember { mutableStateOf(emoji) }
    var pickColor by remember { mutableIntStateOf(if (color > 0) color else 1) }
    fun save() {
        Settings.setName(nameField)
        Settings.setEmoji(pickEmoji)
        Settings.setColor(pickColor)
        onDone()
    }
    AlertDialog(
        onDismissRequest = ::save,
        title = { Text("Your profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(pickEmoji, pickColor, 56.dp, Modifier.align(Alignment.CenterHorizontally))
                OutlinedTextField(nameField, { nameField = it.take(24) }, label = { Text("Your name") }, singleLine = true)
                Text("Colour", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in 1 until Design.tokens.avatarColors.size) {
                        val c = hex(Design.tokens.avatarColors[i])
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(c)
                                .border(if (i == pickColor) 3.dp else 0.dp, if (i == pickColor) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                                .clickable { pickColor = i }
                                .semantics { contentDescription = "Colour $i"; selected = i == pickColor },
                        )
                    }
                }
                Text("Emoji", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (e in Design.tokens.avatarEmoji) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape)
                                .background(if (e == pickEmoji) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .clickable { pickEmoji = e }
                                .semantics { selected = e == pickEmoji },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 22.sp) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = ::save) { Text("Done") } },
    )
}
