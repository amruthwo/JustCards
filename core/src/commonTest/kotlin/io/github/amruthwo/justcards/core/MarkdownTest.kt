// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.Markdown.Heading
import io.github.amruthwo.justcards.core.Markdown.ListBlock
import io.github.amruthwo.justcards.core.Markdown.Paragraph
import io.github.amruthwo.justcards.core.Markdown.Quote
import io.github.amruthwo.justcards.core.Markdown.Span
import kotlin.test.Test
import kotlin.test.assertEquals

class MarkdownTest {
    @Test
    fun blocks() {
        val b = Markdown.parse("# War\n\nEach player\nstarts with half.\n\n- Turn a card\n- Highest wins\n  both cards\n\n1. One\n2. Two\n\n> Tip: be quick\n#### Small")
        assertEquals(Heading(1, listOf(Span("War"))), b[0])
        assertEquals(Paragraph(listOf(Span("Each player starts with half."))), b[1])
        assertEquals(ListBlock(false, listOf(listOf(Span("Turn a card")), listOf(Span("Highest wins both cards")))), b[2])
        assertEquals(ListBlock(true, listOf(listOf(Span("One")), listOf(Span("Two")))), b[3])
        assertEquals(Quote(listOf(Span("Tip: be quick"))), b[4])
        assertEquals(Heading(3, listOf(Span("Small"))), b[5])
    }

    @Test
    fun inline() {
        assertEquals(listOf(Span("Play "), Span("high", bold = true), Span(" cards "), Span("first", italic = true)), Markdown.inline("Play **high** cards *first*"))
        assertEquals(listOf(Span("Say "), Span("uno_ish", code = true)), Markdown.inline("Say `uno_ish`"))
        assertEquals(listOf(Span("see the site, snake_case stays, 2 * 3 = 6")), Markdown.inline("see [the site](http://x), snake_case stays, 2 * 3 = 6"))
        assertEquals(listOf(Span("a picture: cat")), Markdown.inline("a picture: ![cat](img/cat.png)"))
        assertEquals(listOf(Span("<b>raw</b> stays text")), Markdown.inline("<b>raw</b> stays text"))
        assertEquals(listOf(Span("**not bold")), Markdown.inline("\\*\\*not bold"))
    }
}
