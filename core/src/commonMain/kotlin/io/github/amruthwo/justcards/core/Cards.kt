// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Suit(val red: Boolean, val code: String) {
    @SerialName("S") SPADES(false, "S"),
    @SerialName("H") HEARTS(true, "H"),
    @SerialName("C") CLUBS(false, "C"),
    @SerialName("D") DIAMONDS(true, "D"),
    /** The fifth suit of the five-suit deck (protocol 6), always purple. Not one of the [standard] suits. */
    @SerialName("T") STARS(false, "T");

    companion object {
        /** The four suits of a standard deck. */
        val standard: List<Suit> = entries.take(4)
    }
}

/** Ranks with their usual values; ace is 1 here and games decide whether it is high. */
@Serializable
enum class Rank(val value: Int, val label: String) {
    @SerialName("A") ACE(1, "A"),
    @SerialName("2") TWO(2, "2"),
    @SerialName("3") THREE(3, "3"),
    @SerialName("4") FOUR(4, "4"),
    @SerialName("5") FIVE(5, "5"),
    @SerialName("6") SIX(6, "6"),
    @SerialName("7") SEVEN(7, "7"),
    @SerialName("8") EIGHT(8, "8"),
    @SerialName("9") NINE(9, "9"),
    @SerialName("10") TEN(10, "10"),
    @SerialName("J") JACK(11, "J"),
    @SerialName("Q") QUEEN(12, "Q"),
    @SerialName("K") KING(13, "K"),
    @SerialName("JK") JOKER(0, "★"),
    /** A tarot knight (cavalier), between the jack and the queen. Games order it themselves. */
    @SerialName("C") KNIGHT(0, "C"),
    /** A card with no rank or suit of its own (a tarot trump, a Switcheroo card): its [Card.face] says what it is. */
    @SerialName("X") SPECIAL(0, "?");

    companion object {
        /** Ace to king: the ranks of a standard deck. */
        val standard: List<Rank> = entries.take(13)
    }
}

/**
 * One physical card. [id] is unique within a game and stable for its whole life.
 * A joker has no suit; [suit] is null and [red] tells the two jokers apart. [face], when set, names the card in a
 * deck file (design/decks/<deck>.json): "tarot/major-13", "tarot/cups-knight", "switch/teal-7". Clients draw such
 * cards from that file; a [Rank.SPECIAL] card has nothing else to go on.
 *
 * A text card (protocol 5, Say What?) is a [Rank.SPECIAL] card with face "text/prompt" or "text/answer" and its
 * words in [text]; clients draw it from the words. A prompt marks each blank with three or more underscores;
 * [pick] is how many answers it takes when that isn't its number of blanks (a prompt with no blank takes one).
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Card(
    val id: Int,
    val rank: Rank,
    val suit: Suit? = null,
    val red: Boolean = suit?.red ?: false,
    val face: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val text: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val pick: Int? = null,
) {
    /** "prompt" or "answer" for a text card, else null. */
    val kind: String? get() = face?.takeIf { it.startsWith(TextCards.PREFIX) }?.removePrefix(TextCards.PREFIX)

    init {
        require((rank == Rank.JOKER || rank == Rank.SPECIAL) == (suit == null)) { "only jokers and special cards have no suit" }
        require(rank != Rank.SPECIAL || face != null) { "a special card needs a face" }
    }

    override fun toString() = when (rank) {
        Rank.JOKER -> if (red) "RJ" else "BJ"
        Rank.SPECIAL -> face!!
        else -> "${rank.label}${suit!!.code}"
    }
}

object Decks {
    /** A standard 52-card deck plus [jokers] jokers (alternating black and red), ids starting at [firstId]. */
    fun standard(jokers: Int = 0, firstId: Int = 0): List<Card> {
        var id = firstId
        val cards = mutableListOf<Card>()
        for (suit in Suit.standard) for (rank in Rank.standard) cards += Card(id++, rank, suit)
        repeat(jokers) { i -> cards += Card(id++, Rank.JOKER, null, red = i % 2 == 1) }
        return cards
    }

    /** The five-suit deck: ace to king in the four suits and stars, 65 cards, plus [jokers]. */
    fun fiveSuit(jokers: Int = 0, firstId: Int = 0): List<Card> {
        var id = firstId
        val cards = mutableListOf<Card>()
        for (suit in Suit.entries) for (rank in Rank.standard) cards += Card(id++, rank, suit)
        repeat(jokers) { i -> cards += Card(id++, Rank.JOKER, null, red = i % 2 == 1) }
        return cards
    }

    /** Where a special card goes when a hand is sorted: Switcheroo by color then value, tarot trumps by number. */
    fun order(c: Card): Int {
        val f = c.face ?: return c.id
        if (f.startsWith("switch/")) {
            val v = SwitchDeck.value(f)
            val col = SwitchDeck.colour(f)?.let { SwitchDeck.colours.indexOf(it) } ?: 4
            val vi = v.toIntOrNull() ?: (10 + listOf("skip", "reverse", "draw2", "wild", "wild4", "swap").indexOf(v))
            return col * 100 + vi
        }
        return TarotDeck.major(c) ?: c.id
    }

    /** A card's name from its [Card.face]: "The Tower", "Knight of Cups", "Teal Skip". */
    fun name(face: String?): String = when {
        face == null -> "card"
        face.startsWith("tarot/") -> TarotDeck.name(face)
        face.startsWith("switch/") -> SwitchDeck.name(face)
        face.startsWith("tee/") -> TeeDeck.name(face)
        face.startsWith(TextCards.PREFIX) -> "card"
        face.startsWith("pack/") -> io.github.amruthwo.justcards.core.pack.Packs.cardName(face) ?: "card"
        else -> face.substringAfterLast("/")
    }
}

/**
 * The 78-card tarot: 22 major arcana ([Rank.SPECIAL], faces "tarot/major-0" to "tarot/major-21") and four suits of
 * fourteen (ace to 10, page, knight, queen, king) on the usual pairing: wands are clubs, cups hearts, swords spades,
 * pentacles diamonds. Faces "tarot/<suit>-<rank>" name the Rider-Waite pictures clients draw.
 */
object TarotDeck {
    val majors = listOf(
        "The Fool", "The Magician", "The High Priestess", "The Empress", "The Emperor", "The Hierophant", "The Lovers",
        "The Chariot", "Strength", "The Hermit", "Wheel of Fortune", "Justice", "The Hanged Man", "Death", "Temperance",
        "The Devil", "The Tower", "The Star", "The Moon", "The Sun", "Judgement", "The World",
    )
    val suits = linkedMapOf(Suit.CLUBS to "wands", Suit.HEARTS to "cups", Suit.SPADES to "swords", Suit.DIAMONDS to "pentacles")
    val ranks = Rank.standard.take(10) + listOf(Rank.JACK, Rank.KNIGHT, Rank.QUEEN, Rank.KING)
    fun rankWord(r: Rank) = when (r) {
        Rank.ACE -> "ace"; Rank.JACK -> "page"; Rank.KNIGHT -> "knight"; Rank.QUEEN -> "queen"; Rank.KING -> "king"; else -> r.label
    }

    /** All 78, majors first, ids from [firstId]. */
    fun cards(firstId: Int = 0): List<Card> {
        var id = firstId
        val out = majors.indices.map { Card(id++, Rank.SPECIAL, null, face = "tarot/major-$it") }.toMutableList()
        for ((suit, word) in suits) for (r in ranks) out += Card(id++, r, suit, face = "tarot/$word-${rankWord(r)}")
        return out
    }

    /** The major arcana number of [c] (0 for the Fool), or null for a suit card. */
    fun major(c: Card): Int? = c.face?.takeIf { it.startsWith("tarot/major-") }?.removePrefix("tarot/major-")?.toIntOrNull()

    fun name(face: String): String {
        val key = face.removePrefix("tarot/")
        key.removePrefix("major-").toIntOrNull()?.takeIf { key.startsWith("major-") }?.let { return majors[it] }
        val (suit, rank) = key.split("-").let { it[0] to it.getOrElse(1) { "" } }
        val r = when (rank) { "ace" -> "Ace"; "page" -> "Page"; "knight" -> "Knight"; "queen" -> "Queen"; "king" -> "King"; else -> numberWord(rank) }
        return "$r of ${suit.replaceFirstChar { it.uppercase() }}"
    }

    private fun numberWord(n: String) = when (n) {
        "2" -> "Two"; "3" -> "Three"; "4" -> "Four"; "5" -> "Five"; "6" -> "Six"; "7" -> "Seven"; "8" -> "Eight"; "9" -> "Nine"; "10" -> "Ten"; else -> n
    }
}

/**
 * Switcheroo's own deck, 104 cards: four colors (coral sun, gold star, teal wave, plum moon), each with two of
 * every number from 1 to 9 and two each of Skip, Reverse and Draw 2; plus four Wilds, two Wild Draw 4 and two Swaps.
 * Faces: "switch/<color>-<n|skip|reverse|draw2>", "switch/wild", "switch/wild4", "switch/swap".
 */
object SwitchDeck {
    val colours = listOf("coral", "gold", "teal", "plum")
    val actions = listOf("skip", "reverse", "draw2")

    fun cards(firstId: Int = 0): List<Card> {
        var id = firstId
        val out = mutableListOf<Card>()
        for (c in colours) repeat(2) {
            for (n in 1..9) out += Card(id++, Rank.SPECIAL, null, face = "switch/$c-$n")
            for (a in actions) out += Card(id++, Rank.SPECIAL, null, face = "switch/$c-$a")
        }
        repeat(4) { out += Card(id++, Rank.SPECIAL, null, face = "switch/wild") }
        repeat(2) { out += Card(id++, Rank.SPECIAL, null, face = "switch/wild4") }
        repeat(2) { out += Card(id++, Rank.SPECIAL, null, face = "switch/swap") }
        return out
    }

    /** The card's color, or null for a wild card. */
    fun colour(face: String?): String? = face?.removePrefix("switch/")?.substringBefore("-", "")?.takeIf { it in colours }
    /** "7", "skip", "reverse", "draw2", "wild", "wild4" or "swap". */
    fun value(face: String?): String = face?.removePrefix("switch/")?.let { if ("-" in it) it.substringAfter("-") else it }.orEmpty()

    fun name(face: String): String {
        val v = when (val x = value(face)) { "skip" -> "Skip"; "reverse" -> "Reverse"; "draw2" -> "Draw 2"; "wild" -> "Wild"; "wild4" -> "Wild Draw 4"; "swap" -> "Swap"; else -> x }
        return colour(face)?.let { "${it.replaceFirstChar { c -> c.uppercase() }} $v" } ?: v
    }
}

/**
 * Tee Time's own deck, 106 cards: eight of every number from 1 to 12, four Eagles (minus 3) and six Mulligans (wild:
 * worth nothing alone, and any number a line of three needs). Faces: "tee/<n>", "tee/eagle", "tee/mulligan".
 * Numbers come in three colors by how much they cost: fairway (1 to 4), rough (5 to 8), hazard (9 to 12).
 */
object TeeDeck {
    const val EAGLE = "tee/eagle"
    const val MULLIGAN = "tee/mulligan"

    fun cards(firstId: Int = 0): List<Card> {
        var id = firstId
        val out = mutableListOf<Card>()
        for (n in 1..12) repeat(8) { out += Card(id++, Rank.SPECIAL, null, face = "tee/$n") }
        repeat(4) { out += Card(id++, Rank.SPECIAL, null, face = EAGLE) }
        repeat(6) { out += Card(id++, Rank.SPECIAL, null, face = MULLIGAN) }
        return out
    }

    /** What the card counts on its own. */
    fun value(face: String?): Int = when (face) { EAGLE -> -3; MULLIGAN -> 0; else -> face?.removePrefix("tee/")?.toIntOrNull() ?: 0 }
    /** The card's number, or null for an Eagle or a Mulligan. */
    fun number(face: String?): Int? = face?.removePrefix("tee/")?.toIntOrNull()

    fun name(face: String): String = when (face) { EAGLE -> "Eagle"; MULLIGAN -> "Mulligan"; else -> face.removePrefix("tee/") }
}
