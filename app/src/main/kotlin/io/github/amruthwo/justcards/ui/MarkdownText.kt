// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.amruthwo.justcards.core.Markdown

/** A pack's rule sheet: the safe Markdown subset of core [Markdown], as plain Compose text. */
@Composable
fun MarkdownText(src: String, modifier: Modifier = Modifier) {
    val blocks = remember(src) { Markdown.parse(src) }
    val t = MaterialTheme.typography
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (b in blocks) when (b) {
            is Markdown.Heading -> Text(spans(b.text), style = when (b.level) { 1 -> t.titleMedium; 2 -> t.titleSmall; else -> t.labelLarge },
                modifier = Modifier.padding(top = 4.dp))
            is Markdown.Paragraph -> Text(spans(b.text), style = t.bodyMedium)
            is Markdown.Quote -> Row {
                Text("│", style = t.bodyMedium, color = MaterialTheme.colorScheme.outline, modifier = Modifier.width(14.dp))
                Text(spans(b.text), style = t.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is Markdown.ListBlock -> Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                b.items.forEachIndexed { i, item ->
                    Row {
                        Text(if (b.ordered) "${i + 1}." else "•", style = t.bodyMedium, modifier = Modifier.width(24.dp))
                        Text(spans(item), style = t.bodyMedium)
                    }
                }
            }
        }
    }
}

private fun spans(s: List<Markdown.Span>): AnnotatedString = buildAnnotatedString {
    for (p in s) withStyle(SpanStyle(
        fontWeight = if (p.bold) FontWeight.Bold else null,
        fontStyle = if (p.italic) FontStyle.Italic else null,
        fontFamily = if (p.code) FontFamily.Monospace else null,
    )) { append(p.text) }
}
