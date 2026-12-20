// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/** Say What?'s family deck from design/say-what.txt (genSayWhat in core/build.gradle.kts), for the tests. */
object SayWhatDeck {
    val list: TextCards.TextList by lazy { TextCards.parse(SAY_WHAT_TXT) }
    val prompts get() = list.prompts
    val answers get() = list.answers
}
