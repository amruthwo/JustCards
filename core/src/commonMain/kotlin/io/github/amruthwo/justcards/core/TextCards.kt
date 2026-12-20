// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * Text cards (protocol 5, `.jcdx` 1.2 `cards:text@1`): cards that are only words, drawn by both clients from
 * [Card.text]. A prompt marks each blank with three or more underscores and takes that many answers (at most
 * [MAX_BLANKS]), or one when it has none, unless [Card.pick] says otherwise.
 */
object TextCards {
    const val PREFIX = "text/"
    const val PROMPT = "text/prompt"
    const val ANSWER = "text/answer"
    const val MAX_TEXT = 200
    const val MAX_BLANKS = 3

    private val BLANK = Regex("_{3,}")

    fun prompt(id: Int, text: String, pick: Int? = null) = Card(id, Rank.SPECIAL, face = PROMPT, text = text, pick = pick)
    fun answer(id: Int, text: String) = Card(id, Rank.SPECIAL, face = ANSWER, text = text)

    /** How many blanks [text] has. */
    fun blanks(text: String): Int = BLANK.findAll(text).count()

    /** How many answers a prompt takes. */
    fun picks(text: String, pick: Int? = null): Int = (pick ?: blanks(text)).coerceIn(1, MAX_BLANKS)
    fun picks(c: Card): Int = picks(c.text.orEmpty(), c.pick)

    /** Opening words that read naturally in lower case in the middle of a sentence. */
    private val lowerable = setOf(
        "a", "an", "the", "my", "your", "our", "his", "her", "their", "its", "some", "every", "one", "two", "three",
        "ten", "a", "too", "all", "being", "that", "this", "these", "those", "no", "not", "just", "only", "lots", "half",
        "someone", "something", "somebody", "nobody", "nothing", "everyone", "everything", "most", "more", "extra",
    )

    private fun clause(answer: String, start: Boolean): String {
        var a = answer.trim().trimEnd('.')
        if (a.isEmpty()) return a
        val first = a.substringBefore(' ').lowercase()
        a = when {
            start -> a.replaceFirstChar { it.uppercase() }
            first in lowerable || (first.endsWith("ing") && first.length > 4) -> a.replaceFirstChar { it.lowercase() }
            else -> a
        }
        return a
    }

    /**
     * The prompt with the answers written in, to read aloud: each blank takes the next answer (its last period
     * dropped, a capital letter only where a sentence starts). Answers for a prompt with no blank follow it.
     */
    fun fill(prompt: String, answers: List<String>): String {
        val matches = BLANK.findAll(prompt).toList()
        if (matches.isEmpty()) return "$prompt ${answers.joinToString(" / ") { clause(it, true) }}".trim().let { if (it.last() in ".!?") it else "$it." }
        val out = StringBuilder()
        var at = 0
        for ((i, m) in matches.withIndex()) {
            out.append(prompt, at, m.range.first)
            val before = out.trimEnd()
            val start = before.isEmpty() || before.last() in ".!?"
            out.append(answers.getOrNull(i)?.let { clause(it, start) } ?: "____")
            at = m.range.last + 1
        }
        out.append(prompt.substring(at))
        return out.toString()
    }

    /** A list of text cards read from plain text: [prompts] with an optional pick each, then [answers]. */
    data class TextList(val prompts: List<Pair<String, Int?>>, val answers: List<String>)

    /**
     * Reads a deck written as plain text (design/say-what.txt, and later the deck builder's paste box): lines under
     * "== Prompts ==" are prompts, under "== Answers ==" answers. Blank lines and lines starting with # are skipped.
     * A prompt may end with "(pick 2)" to take more answers than it has blanks.
     */
    fun parse(text: String): TextList {
        val prompts = mutableListOf<Pair<String, Int?>>()
        val answers = mutableListOf<String>()
        var section: String? = null
        val pickNote = Regex("\\s*\\(pick ([1-3])\\)\\s*$", RegexOption.IGNORE_CASE)
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            if (line.startsWith("==")) { section = line.trim('=', ' ').lowercase(); continue }
            when (section) {
                "prompts" -> {
                    val m = pickNote.find(line)
                    prompts += (if (m != null) line.substring(0, m.range.first) else line) to m?.groupValues?.get(1)?.toInt()
                }
                "answers" -> answers += line
            }
        }
        return TextList(prompts, answers)
    }
}
