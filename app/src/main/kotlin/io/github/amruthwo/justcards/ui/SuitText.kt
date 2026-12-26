// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle

/** The table shows its suits in four or five colors, so the suit symbols in its texts are colored too. */
val LocalSuitColors = compositionLocalOf { false }

/** A suit symbol; a star only right after a rank ("7★"), as it is also a joker's and a hint's mark. As in web/src/suits.ts. */
private val SUITS = Regex("[♠♥♦♣]|(?<=[0-9JQKA])★")
private val CODES = mapOf("♠" to "S", "♥" to "H", "♦" to "D", "♣" to "C", "★" to "T")

private fun contrast(a: Color, b: Color): Float {
    val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
    return (hi + 0.05f) / (lo + 0.05f)
}

/** The suit's color on [back]: the light or the dark set, whichever reads better, moved toward [text] until it is clear. */
internal fun suitOn(code: String, text: Color, back: Color): Color {
    if (code == "S") return text
    val best = listOf(Design.tokens.fourColor, Design.tokens.fourColorDark).map { hex(it.getValue(code)) }.maxBy { contrast(it, back) }
    return (0..10).map { lerp(best, text, it / 10f) }.firstOrNull { contrast(it, back) >= 3f } ?: text
}

/** [s] with its suit symbols in the table's colors, for text in [text] on [back]; as it is when they are red and black. */
@Composable
fun suited(s: String, text: Color, back: Color): AnnotatedString {
    val on = LocalSuitColors.current
    return remember(s, text, back, on) {
        if (!on || !SUITS.containsMatchIn(s)) return@remember AnnotatedString(s)
        // A see-through button (or one that can't be used now) lies on something unlike its text.
        val under = if (back.alpha > 0.9f) back else if (text.luminance() > 0.4f) Color(0xFF303030) else Color(0xFFE8E8E8)
        buildAnnotatedString {
            var from = 0
            for (m in SUITS.findAll(s)) {
                append(s.substring(from, m.range.first))
                // The mark after the symbol keeps it a letter that takes a color, not an emoji.
                withStyle(SpanStyle(color = suitOn(CODES.getValue(m.value), text.copy(alpha = 1f), under).copy(alpha = text.alpha))) { append(m.value + "\uFE0E") }
                from = m.range.last + 1
            }
            append(s.substring(from))
        }
    }
}
