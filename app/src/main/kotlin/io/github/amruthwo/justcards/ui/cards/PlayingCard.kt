// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.cards

import androidx.compose.foundation.Canvas
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import io.github.amruthwo.justcards.core.Rank
import io.github.amruthwo.justcards.core.Suit

/** One card, face or back, filling [modifier]'s size (which should be 5:7). */
@Composable
fun PlayingCard(face: Face, painter: CardPainter, modifier: Modifier = Modifier) {
    Canvas(modifier) { painter.draw(this, face) }
}

/** "Queen of hearts", "Red joker", "Face-down card": for screen readers. */
fun describe(f: Face): String {
    val rank = f.rank ?: return "Face-down card"
    f.face?.let { return if (it.startsWith("pack/")) PackArt.cardName(it) ?: "Card" else io.github.amruthwo.justcards.core.Decks.name(it) }
    if (rank == Rank.JOKER) return if (f.red) "Red joker" else "Black joker"
    val r = when (rank) {
        Rank.ACE -> "Ace"; Rank.JACK -> "Jack"; Rank.QUEEN -> "Queen"; Rank.KING -> "King"
        else -> rank.label
    }
    val s = when (f.suit) { Suit.SPADES -> "spades"; Suit.HEARTS -> "hearts"; Suit.CLUBS -> "clubs"; Suit.DIAMONDS -> "diamonds"; Suit.STARS -> "stars"; null -> "" }
    return "$r of $s"
}
