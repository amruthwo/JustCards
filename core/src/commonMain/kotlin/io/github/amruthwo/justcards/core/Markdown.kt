// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * The small, safe Markdown subset used by pack rule sheets (jcdx-format.md section 7): headings (#, ##, ###),
 * paragraphs, bulleted (- or *) and numbered (1.) lists, block quotes (>), and inline **bold**, *italic* or _italic_,
 * and `code`. Links show their text only; images, HTML and tables are shown as plain text. Nothing is ever run or
 * fetched. Mirrored in web/src/markdown.ts; keep them in step.
 */
object Markdown {
    sealed interface Block
    data class Heading(val level: Int, val text: List<Span>) : Block
    data class Paragraph(val text: List<Span>) : Block
    data class ListBlock(val ordered: Boolean, val items: List<List<Span>>) : Block
    data class Quote(val text: List<Span>) : Block

    data class Span(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false)

    fun parse(src: String): List<Block> {
        val out = mutableListOf<Block>()
        val para = mutableListOf<String>()
        var list: Pair<Boolean, MutableList<String>>? = null
        val quote = mutableListOf<String>()
        fun flush() {
            if (para.isNotEmpty()) { out += Paragraph(inline(para.joinToString(" "))); para.clear() }
            list?.let { (o, items) -> out += ListBlock(o, items.map { inline(it) }) }; list = null
            if (quote.isNotEmpty()) { out += Quote(inline(quote.joinToString(" "))); quote.clear() }
        }
        for (raw in src.replace("\r\n", "\n").split('\n')) {
            val line = raw.trimEnd()
            val t = line.trimStart()
            val heading = Regex("^(#{1,6})\\s+(.*?)\\s*#*$").find(t)
            val bullet = Regex("^[-*+]\\s+(.*)$").find(t)
            val number = Regex("^\\d{1,3}[.)]\\s+(.*)$").find(t)
            when {
                t.isEmpty() -> flush()
                heading != null -> { flush(); out += Heading(minOf(3, heading.groupValues[1].length), inline(heading.groupValues[2])) }
                bullet != null || number != null -> {
                    val ordered = number != null && bullet == null
                    if (para.isNotEmpty() || quote.isNotEmpty() || list?.first != ordered) flush()
                    if (list == null) list = ordered to mutableListOf()
                    list!!.second += (bullet ?: number)!!.groupValues[1]
                }
                t.startsWith(">") -> { if (para.isNotEmpty() || list != null) flush(); quote += t.removePrefix(">").trim() }
                list != null && line.startsWith("  ") -> list!!.second[list!!.second.lastIndex] += " $t" // a list item going on
                else -> { if (list != null || quote.isNotEmpty()) flush(); para += t }
            }
        }
        flush()
        return out
    }

    /** Inline marks. An unmatched mark stays as it is. */
    fun inline(s: String): List<Span> {
        val out = mutableListOf<Span>()
        val buf = StringBuilder()
        var bold = false
        var italic = false
        fun emit() { if (buf.isNotEmpty()) { out += Span(buf.toString(), bold, italic); buf.clear() } }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < s.length && s[i + 1] in "\\`*_[]()#>-!" -> { buf.append(s[i + 1]); i += 2; continue }
                c == '`' -> {
                    val end = s.indexOf('`', i + 1)
                    if (end > i) { emit(); out += Span(s.substring(i + 1, end), bold, italic, code = true); i = end + 1; continue }
                }
                (c == '*' || c == '_') && i + 1 < s.length && s[i + 1] == c -> {
                    val close = s.indexOf("$c$c", i + 2)
                    if (bold || close > i + 2) { emit(); bold = !bold; i += 2; continue }
                }
                (c == '*' || c == '_') -> {
                    // An underscore inside a word (snake_case) isn't a mark.
                    val inWord = c == '_' && i > 0 && s[i - 1].isLetterOrDigit() && i + 1 < s.length && s[i + 1].isLetterOrDigit()
                    if (!inWord && (italic || s.indexOf(c, i + 1) > i + 1)) { emit(); italic = !italic; i++; continue }
                }
                c == '!' && i + 1 < s.length && s[i + 1] == '[' -> { i++; continue } // an image: keep only its text
                c == '[' -> {
                    val close = s.indexOf(']', i + 1)
                    if (close > i && close + 1 < s.length && s[close + 1] == '(') {
                        val end = s.indexOf(')', close + 2)
                        if (end > close) { buf.append(s, i + 1, close); i = end + 1; continue }
                    }
                }
            }
            buf.append(c)
            i++
        }
        emit()
        return out
    }
}
