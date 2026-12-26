// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Bots
import io.github.amruthwo.justcards.core.Card
import io.github.amruthwo.justcards.core.Decks
import io.github.amruthwo.justcards.core.Game
import io.github.amruthwo.justcards.core.GameRules
import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name
import io.github.amruthwo.justcards.core.GameRules.plural
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.GameView
import io.github.amruthwo.justcards.core.Games
import io.github.amruthwo.justcards.core.GuideSection
import io.github.amruthwo.justcards.core.Hint
import io.github.amruthwo.justcards.core.Option
import io.github.amruthwo.justcards.core.Placed
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.Rank
import io.github.amruthwo.justcards.core.Reason
import io.github.amruthwo.justcards.core.SeededRandom
import io.github.amruthwo.justcards.core.Suit
import io.github.amruthwo.justcards.core.Summary
import io.github.amruthwo.justcards.core.shuffledWith
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/*
 * The rummy template, `rummy@1` (docs/jcdx-format.md section 13.14): draw one, discard one, put your hand together as
 * sets and runs, and go out when only the discard is left over. 5-Star Rummy. People make their own melds: a meld
 * stays in its owner's hand, known only to them, until they lay down.
 */

/** `copies` by number of players or a number; `jokers` in all; `remove`: cards left out of every copy. */
@Serializable
data class RummyDeck(val copies: DealCount = DealCount(1), val jokers: Int = 0, val remove: List<Selector> = emptyList())

/** Cards dealt: [cards] every round, or [from] to [to], one more (or fewer) each round. */
@Serializable
data class RummyHands(val cards: Int? = null, val from: Int? = null, val to: Int? = null)

/** [rank]: a rank id that is always wild, or "hand-size": the rank with the number of cards dealt. */
@Serializable
data class RummyWild(val jokers: Boolean = true, val rank: String? = null)

/** The fewest cards in a set and in a run (0: not allowed), whether runs keep to one suit, and the fewest cards that aren't wild. */
@Serializable
data class RummyMelds(val set: Int = 3, val run: Int = 3, val suited: Boolean = true, val real: Int = 2)

@Serializable
data class RummyOut(val kind: String = "whole-hand", @SerialName("last-turns") val lastTurns: Boolean = false)

@Serializable
data class RummyScore(val values: Map<String, Int> = emptyMap(), val wild: Int? = null, val joker: Int = 25, val goal: Int? = null, val rounds: Int? = null)

@Serializable
data class RummyParts(
    val deck: RummyDeck = RummyDeck(),
    val hands: RummyHands = RummyHands(),
    val wild: RummyWild = RummyWild(),
    val melds: RummyMelds = RummyMelds(),
    val out: RummyOut = RummyOut(),
    val score: RummyScore = RummyScore(),
)

object Rummy {
    const val TEMPLATE = "rummy@1"
    const val FEATURE = "rules:rummy@1"
    const val FIVE_SUIT = "builtin:five-suit"
    const val HAND_SIZE = "hand-size"
    /** The most cards dealt: finding the best melds looks at every subset of the hand and one card more. */
    const val MAX_HAND = 13
    val decks = setOf(FIVE_SUIT, "builtin:standard")
    val suits = Suit.entries.map { it.code }

    fun parts(o: JsonObject?): RummyParts = PackReader.json.decodeFromJsonElement(RummyParts.serializer(), o ?: JsonObject(emptyMap()))

    /** How many cards each hand of the game deals, first to last. */
    fun sizes(h: RummyHands): List<Int> {
        val from = h.from; val to = h.to
        if (from == null || to == null) return listOf(h.cards ?: 10)
        return if (from <= to) (from..to).toList() else (from downTo to).toList()
    }

    /** The cards for [players] players, ids from 0. */
    fun cards(p: RummyParts, players: Int, deck: String): List<Card> {
        val one = (if (deck == FIVE_SUIT) Decks.fiveSuit() else Decks.standard()).filterNot { c -> p.deck.remove.any { matches(it, c) } }
        val jokers = (0 until p.deck.jokers).map { Card(0, Rank.JOKER, null, red = it % 2 == 1) }
        return (List(p.deck.copies.forPlayers(players) ?: 1) { one }.flatten() + jokers).mapIndexed { i, c -> c.copy(id = i) }
    }

    private fun matches(sel: Selector, c: Card) = (sel.suit == null || c.suit?.code in sel.suit) && (sel.rank == null || c.rank.label in sel.rank)

    fun problems(p: RummyParts, players: IntRange, deck: String = FIVE_SUIT): List<String> = buildList {
        if (players.first < 2 || players.last > 10) add("players: a $TEMPLATE game is for 2 to 10 players.")
        val d = p.deck
        val counts = if (d.copies.varies) d.copies.byPlayers.values.toList() else listOf(d.copies.n ?: 0)
        if (counts.any { it !in 1..4 }) add("parts.deck.copies must be 1 to 4.")
        if (d.copies.varies) for (n in players) if (d.copies.byPlayers.keys.none { n in DealCount.range(it)!! }) add("parts.deck.copies doesn't say how many for $n players.")
        if (d.jokers !in 0..12) add("parts.deck.jokers must be 0 to 12.")
        if (d.jokers > 0 && !p.wild.jokers) add("parts.deck.jokers: jokers have no use unless parts.wild.jokers is true.")
        for (s in d.remove) {
            if (s.empty || s.card != null || s.joker != null) add("parts.deck.remove picks cards by suit and rank.")
            s.suit?.forEach { if (it !in suits) add("parts.deck.remove: \"$it\" isn't a suit (S, H, D, C or T).") }
            s.rank?.forEach { if (it !in Tricks.ranks) add("parts.deck.remove: \"$it\" isn't a rank (A, 2 to 10, J, Q, K).") }
        }
        val h = p.hands
        if ((h.from == null) != (h.to == null)) add("parts.hands: give from and to together.")
        if (h.cards != null && h.from != null) add("parts.hands: give cards, or from and to, not both.")
        if (listOfNotNull(h.cards, h.from, h.to).any { it !in 3..MAX_HAND }) add("parts.hands: hands are 3 to $MAX_HAND cards.")
        p.wild.rank?.let { if (it != HAND_SIZE && it !in Tricks.ranks) add("parts.wild.rank must be a rank or \"$HAND_SIZE\".") }
        val m = p.melds
        if (m.set != 0 && m.set !in 3..5) add("parts.melds.set must be 3 to 5, or 0 for no sets.")
        if (m.run != 0 && m.run !in 3..5) add("parts.melds.run must be 3 to 5, or 0 for no runs.")
        if (m.set == 0 && m.run == 0) add("parts.melds must allow sets, runs or both.")
        if (m.real !in 1..3) add("parts.melds.real must be 1 to 3.")
        if (p.out.kind != "whole-hand") add("parts.out.kind must be \"whole-hand\".")
        val s = p.score
        for ((r, n) in s.values) {
            if (r !in Tricks.ranks) add("parts.score.values: \"$r\" isn't a rank (A, 2 to 10, J, Q, K).")
            if (n !in 0..1000) add("parts.score.values: $r must be 0 to 1000 points.")
        }
        if ((s.wild ?: 0) !in 0..1000 || s.joker !in 0..1000) add("parts.score: wild and joker must be 0 to 1000 points.")
        if (s.goal != null && s.rounds != null) add("parts.score: give goal or rounds, not both.")
        if (s.goal != null && s.goal !in 1..10000) add("parts.score.goal must be 1 to 10000.")
        if (s.rounds != null && s.rounds !in 1..50) add("parts.score.rounds must be 1 to 50.")
        if (isEmpty()) for (n in players) {
            val left = cards(p, n, deck).size - n * sizes(h).max()
            if (left < 10) { add("parts: with $n players the largest hand leaves ${maxOf(0, left)} cards in the deck, and there must be 10. Use more copies or smaller hands."); break }
        }
    }
}

/**
 * Sets and runs with this round's wild cards. [low]..[high] are the ranks the deck has (a wild card can't stand for a
 * rank that isn't there); an ace is low.
 */
class Melder(private val m: RummyMelds, private val wildRank: Rank?, private val low: Int = 1, private val high: Int = 13, private val cost: (Card) -> Int = { 0 }) {
    fun wild(c: Card) = c.rank == Rank.JOKER || c.rank == wildRank

    /** [cards] as a set, the cards that aren't wild first, or null. */
    fun asSet(cards: List<Card>): List<Card>? {
        val (wilds, real) = cards.partition(::wild)
        if (m.set == 0 || cards.size < m.set || real.size < m.real || real.map { it.rank }.distinct().size != 1) return null
        return real + wilds
    }

    /** [cards] as a run in order, wild cards where they stand (their own place when it's free), or null. */
    fun asRun(cards: List<Card>): List<Card>? {
        val (wilds, real) = cards.partition(::wild)
        if (m.run == 0 || cards.size < m.run || real.size < m.real || real.isEmpty()) return null
        if (m.suited && real.map { it.suit }.distinct().size != 1) return null
        val at = real.associateBy { it.rank.value }
        if (at.size != real.size) return null
        val lo = at.keys.min(); val hi = at.keys.max()
        val n = cards.size
        if (hi - lo + 1 > n || n > high - low + 1) return null
        fun home(c: Card, v: Int) = c.rank.value == v && (!m.suited || c.suit == real[0].suit)
        val start = (maxOf(low, hi - n + 1)..minOf(lo, high - n + 1)).maxWith(compareBy({ s -> (s until s + n).count { v -> v !in at && wilds.any { home(it, v) } } }, { it }))
        val out = arrayOfNulls<Card>(n)
        val left = wilds.toMutableList()
        for (i in 0 until n) out[i] = at[start + i] ?: left.firstOrNull { home(it, start + i) }?.also { left.remove(it) }
        for (i in 0 until n) if (out[i] == null) out[i] = left.removeAt(0)
        return out.map { it!! }
    }

    /** [cards] in order if they make a meld: a set if they can be one, else a run. */
    fun meld(cards: List<Card>): List<Card>? = asSet(cards) ?: asRun(cards)

    /** A meld in a few characters, as in Ladder Rummy: "7 ×4", or "4–9" for a run. */
    fun label(cards: List<Card>): String {
        val i = cards.indexOfFirst { !wild(it) }
        if (i < 0) return "${cards.size}"
        if (asSet(cards) != null) return "${cards[i].rank.label} ×${cards.size}"
        val first = cards[i].rank.value - i
        fun of(v: Int) = Rank.standard.firstOrNull { it.value == v }?.label ?: "?"
        return "${of(first)}–${of(first + cards.size - 1)}"
    }

    /** The cheapest way to leave every subset of a hand: which melds to make, and what is left over. */
    inner class Plan(hand: List<Card>) {
        /** By id, so the same cards always give the same melds however the hand is arranged. */
        val cards = hand.sortedBy { it.id }
        private val n = cards.size
        private val best = IntArray(1 shl n)
        private val use = IntArray(1 shl n)

        init {
            require(n <= Rummy.MAX_HAND + 1) { "too many cards: $n" }
            val size = 1 shl n
            val real = IntArray(size); val ranks = IntArray(size); val suits = IntArray(size)
            val melds = BooleanArray(size)
            val isWild = BooleanArray(n) { wild(cards[it]) }
            for (mask in 1 until size) {
                val i = mask.countTrailingZeroBits(); val rest = mask and (mask - 1)
                real[mask] = real[rest] + if (isWild[i]) 0 else 1
                ranks[mask] = ranks[rest] or if (isWild[i]) 0 else 1 shl cards[i].rank.value
                suits[mask] = suits[rest] or if (isWild[i]) 0 else 1 shl cards[i].suit!!.ordinal
                val count = mask.countOneBits()
                if (count < 3 || real[mask] < maxOf(1, m.real)) continue
                val kinds = ranks[mask].countOneBits()
                val set = m.set != 0 && count >= m.set && kinds == 1
                val run = m.run != 0 && count >= m.run && kinds == real[mask] && (!m.suited || suits[mask].countOneBits() == 1) &&
                    32 - ranks[mask].countLeadingZeroBits() - ranks[mask].countTrailingZeroBits() <= count && count <= high - low + 1
                melds[mask] = set || run
            }
            val costs = IntArray(n) { cost(cards[it]) }
            for (mask in 1 until size) {
                val i = mask.countTrailingZeroBits(); val rest = mask and (mask - 1)
                var b = costs[i] + best[rest]; var u = 0
                var sub = rest
                while (sub != 0) {
                    val meld = sub or (1 shl i)
                    if (melds[meld] && best[mask xor meld] < b) { b = best[mask xor meld]; u = meld }
                    sub = (sub - 1) and rest
                }
                best[mask] = b; use[mask] = u
            }
        }

        private fun mask(without: Set<Int>): Int { var k = 0; cards.forEachIndexed { i, c -> if (c.id !in without) k = k or (1 shl i) }; return k }
        /** What is left over at best, with the cards [without] gone. */
        fun left(vararg without: Int): Int = best[mask(without.toSet())]
        /** The melds that leave it. */
        fun melds(vararg without: Int): List<List<Card>> = buildList {
            var k = mask(without.toSet())
            while (k != 0) {
                val u = use[k]
                if (u == 0) { k = k and (k - 1); continue }
                add(meld(cards.filterIndexed { i, _ -> u and (1 shl i) != 0 })!!)
                k = k xor u
            }
        }
    }

    private var last: Pair<Set<Int>, Plan>? = null
    /** The plan for [hand], kept for the next call: options, hints and computer players all ask about the same hand. */
    fun plan(hand: List<Card>): Plan {
        val ids = hand.map { it.id }.toSet()
        last?.let { (k, p) -> if (k == ids && p.cards == hand.sortedBy { it.id }) return p }
        return Plan(hand).also { last = ids to it }
    }
}

/**
 * A pack game on `rummy@1`.
 *
 * Zones as in free play: deck, discard, table (the melds laid down, one after another) and a hand each. vars:
 * "layout" = "melds", "phase" = "draw" | "play" | "scored", "round", "dealer" (a seat index), "wild" = this round's
 * wild rank ("5"), "suits" = "five" with the five-suit deck (clients show five colors), "groups" and "labels" (as in
 * Ladder Rummy), "out" = who went out, "lasts" = who still has a last turn, "took" = the card taken from the discard
 * pile this turn, "result", "sheet:<id>" = each round's points. "mine:<id>" = the melds in that player's hand
 * ("1,2,3;4,5,6"): only its owner is sent it, as "mine" ([view]).
 */
class PackRummyGame(
    override val id: String,
    override val name: String,
    val parts: RummyParts,
    private val deck: String = Rummy.FIVE_SUIT,
    override val players: IntRange = 2..7,
    override val blurb: String = "Put your whole hand together as sets and runs.",
    extraGuide: List<GuideSection> = emptyList(),
    madeBy: GuideSection? = null,
) : Game {
    constructor(pack: Pack) : this(
        pack.gameId, pack.name(), Rummy.parts(pack.game!!.parts), pack.game.decks.single().deck,
        pack.manifest.players?.let { it.min..it.max } ?: 2..7,
        pack.manifest.summary?.get(pack.lang, pack.lang) ?: "Put your whole hand together as sets and runs.",
        listOfNotNull((pack.rules[pack.lang] ?: pack.rules.values.firstOrNull())?.let { GuideSection("Rules", it, markdown = true) }),
        pack.manifest.let { m -> GuideSection("Made by", "${m.author.name}. ${m.license}." + (m.versionName?.let { " Version $it." } ?: "")) },
    )

    override val group = Games.FAMILY
    override val computers = true
    override val fillTo = 3.coerceIn(players.first, players.last)
    override val scoreLabel = "points"

    private val sizes = Rummy.sizes(parts.hands)
    private val rounds: Int? = parts.score.rounds ?: if (parts.score.goal == null) sizes.size else null
    private val low: Int
    private val high: Int
    init {
        val ranks = Rummy.cards(parts, players.first, deck).filter { it.rank != Rank.JOKER }.map { it.rank.value }
        low = ranks.min(); high = ranks.max()
    }
    private val melders = mutableMapOf<Rank?, Melder>()

    override val guide: List<GuideSection> = extraGuide + sections() + listOfNotNull(madeBy)

    companion object {
        const val PHASE = "phase"
        const val ROUND = "round"
        const val DEALER = "dealer"
        const val WILD = "wild"
        const val OUT = "out"
        const val LASTS = "lasts"
        const val TOOK = "took"
        const val RESULT = "result"
        fun mineKey(p: String) = "mine:$p"
        fun sheetKey(p: String) = "sheet:$p"
    }

    private fun sections(): List<GuideSection> = buildList {
        val m = parts.melds; val s = parts.score; val w = parts.wild
        add(GuideSection("Goal", "Put your whole hand together as sets and runs, with one card over to discard. The lowest score wins."))
        add(GuideSection("The deal", (if (sizes.size == 1) "Everyone gets ${sizes[0]} cards." else "Everyone gets ${sizes.first()} cards in the first round, one ${if (sizes.first() < sizes.last()) "more" else "fewer"} each round, and ${sizes.last()} in the last.")))
        val real = if (m.real == 1) "at least one card that isn't wild" else "at least ${m.real} cards that aren't wild"
        val wilds = listOfNotNull(if (w.jokers && parts.deck.jokers > 0) "Jokers are wild" else null, when (w.rank) {
            null -> null
            Rummy.HAND_SIZE -> "the rank that matches the number of cards dealt is wild that round (jack for 11, queen for 12, king for 13)"
            else -> "every ${w.rank} is wild"
        }).joinToString(", and ")
        if (wilds.isNotEmpty()) add(GuideSection("Wild cards", wilds.replaceFirstChar { it.uppercase() } + ". A wild card stands in for any card, but each set or run needs $real."))
        add(GuideSection("Sets and runs", listOfNotNull(
            if (m.set > 0) "A set is ${m.set} or more cards of the same rank." else null,
            if (m.run > 0) "A run is ${m.run} or more cards in a row${if (m.suited) " in one suit" else ", in any suits"}." else null,
        ).joinToString(" ")))
        add(GuideSection("Your turn", "Draw the top card of the deck or take the top of the discard pile, then discard one card."))
        add(GuideSection("Making melds", "Select the cards of a set or run in your hand and tap Meld. They stay together in your hand and only you know. To take one apart, select one of its cards and tap Split. You can do this at any time, also while others play."))
        add(GuideSection("Going out", "When every card but one is in a set or run, tap Go out: that card is discarded and your melds go on the table. " +
            if (parts.out.lastTurns) "Everyone else then gets one more turn." else "The round ends at once."))
        add(GuideSection("Scoring", "Cards that aren't in a set or run you made count against you, also if they could have been: ${costs()}. " + when {
            s.goal != null -> "When someone reaches ${s.goal}, the lowest total wins."
            rounds == 1 -> "One round; the lowest score wins."
            else -> "After $rounds rounds, the lowest total wins."
        }))
    }

    private fun costs(): String {
        val v = parts.score.values
        fun of(r: Rank) = v[r.label] ?: if (r.value > 10) 10 else r.value
        val odd = (2..10).mapNotNull { n -> Rank.standard[n - 1].takeIf { of(it) != n } }.filter { it.value in low..high }
        return listOfNotNull(
            if (low == 1) "an ace ${of(Rank.ACE)}" else null,
            "number cards their number" + if (odd.isEmpty()) "" else " (${odd.joinToString { "${it.label} is ${of(it)}" }})",
            "a jack ${of(Rank.JACK)}, a queen ${of(Rank.QUEEN)}, a king ${of(Rank.KING)}",
            if (parts.wild.rank != null && parts.score.wild != null) "a wild card ${parts.score.wild}" else null,
            if (parts.deck.jokers > 0) "a joker ${parts.score.joker}" else null,
        ).joinToString(", ")
    }

    // ------------------------------------------------------------------ reading the table

    private fun round(s: GameState) = s.vars[ROUND]?.toIntOrNull() ?: 1
    fun size(s: GameState) = sizes[(round(s) - 1).coerceAtMost(sizes.lastIndex)]
    private fun wildRank(s: GameState): Rank? = s.vars[WILD]?.let { w -> Rank.standard.firstOrNull { it.label == w } }
    fun melder(s: GameState): Melder = wildRank(s).let { w -> melders.getOrPut(w) { Melder(parts.melds, w, low, high) { points(it, w) } } }
    private fun points(c: Card, wild: Rank?): Int = when {
        c.rank == Rank.JOKER -> parts.score.joker
        c.rank == wild && parts.score.wild != null -> parts.score.wild
        else -> parts.score.values[c.rank.label] ?: if (c.rank.value > 10) 10 else c.rank.value
    }
    fun hand(s: GameState, p: String) = s.handOf(p)?.cards.orEmpty().map { s.card(it.id) }
    private fun lasts(s: GameState) = s.vars[LASTS].orEmpty().split(",").filter { it.isNotBlank() }
    /** Whether [p] has laid down this round: they went out, or had their last turn. */
    private fun done(s: GameState, p: String) = s.vars[OUT] != null && p !in lasts(s)

    /** The melds [p] has made in their hand. */
    fun mine(s: GameState, p: String): List<List<Card>> = s.vars[mineKey(p)].orEmpty().split(";").filter { it.isNotBlank() }
        .map { m -> m.split(",").mapNotNull { it.toIntOrNull()?.let(s.cards::get) } }
    private fun withMine(s: GameState, p: String, melds: List<List<Card>>) =
        s.withVar(mineKey(p), melds.joinToString(";") { m -> m.joinToString(",") { it.id.toString() } }.ifEmpty { null })
    private fun loose(s: GameState, p: String): List<Card> = mine(s, p).flatten().map { it.id }.toSet().let { on -> hand(s, p).filter { it.id !in on } }
    /** [melds] with the cards [ids] taken out: a meld that no longer is one comes apart. */
    private fun without(s: GameState, melds: List<List<Card>>, ids: Collection<Int>) =
        melds.mapNotNull { m -> if (m.none { it.id in ids }) m else melder(s).meld(m.filter { it.id !in ids }) }

    /** [p]'s hand with their melds together: each meld and loose card by its (average) place, or the melds first. */
    private fun arrange(s: GameState, p: String, first: Boolean = false): GameState {
        val z = s.handOf(p) ?: return s
        val at = z.cards.withIndex().associate { (i, c) -> c.id to i }
        val melds = mine(s, p)
        val units = melds.map { m -> m.map { it.id } to if (first) -1.0 else m.map { at[it.id] ?: 0 }.average() } +
            loose(s, p).map { listOf(it.id) to at.getValue(it.id).toDouble() }
        val by = z.cards.associateBy { it.id }
        return s.withZone(z.copy(cards = units.sortedBy { it.second }.flatMap { it.first }.map { by.getValue(it) }))
    }

    // ------------------------------------------------------------------ setting up

    override fun setup(seed: Long, players: List<Player>): GameState {
        var s = GameState.freestyle(seed, players, cards = Rummy.cards(parts, players.size, deck)).copy(game = id)
        val fixed = mapOf("layout" to "melds", ROUND to "1", DEALER to "0") + if (deck == Rummy.FIVE_SUIT) mapOf("suits" to "five") else emptyMap()
        s = s.copy(vars = fixed, scores = players.associate { it.id to 0 })
        return deal(s).copy(seq = 0)
    }

    private fun deal(state: GameState): GameState {
        val rng = SeededRandom(state.rng)
        var rest = state.zones.flatMap { it.cards }.map { it.copy(up = false) }.shuffledWith(rng)
        val n = size(state)
        var s = state
        for (p in state.players) {
            s = s.withZone(s.handOf(p.id)!!.copy(cards = rest.take(n))).withVar(mineKey(p.id), null)
            rest = rest.drop(n)
        }
        s = s.withZone(s.zone(GameState.DISCARD)!!.copy(cards = listOf(rest.first().copy(up = true))))
        s = s.withZone(s.zone(GameState.DECK)!!.copy(cards = rest.drop(1)))
        s = s.withZone(s.zone(GameState.TABLE)!!.copy(cards = emptyList()))
        val wild = when (val w = parts.wild.rank) { null -> null; Rummy.HAND_SIZE -> Rank.standard[n - 1].label; else -> w }
        val dealer = (s.vars[DEALER]?.toIntOrNull() ?: 0).mod(s.players.size)
        return s.copy(rng = rng.state, turn = s.players[(dealer + 1) % s.players.size].id, over = false).withVar(PHASE, "draw").withVar(WILD, wild)
            .withVar("groups", null).withVar("labels", null).withVar(OUT, null).withVar(LASTS, null).withVar(TOOK, null).withVar(RESULT, null)
    }

    // ------------------------------------------------------------------ rules

    /** Cards of your own dropped on the open table are put together as a meld, which stays in your hand. */
    override fun prepare(state: GameState, action: Action): Pair<GameState, Action> {
        if (action is Action.Move && action.to == GameState.TABLE && action.index == null && action.cards.size > 1 &&
            action.cards.all { state.zoneOf(it)?.id == GameState.handId(action.by) }) return state to action.copy(to = GameState.handId(action.by))
        return state to action
    }

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        val p = action.by
        if (state.players.none { it.id == p }) return GameRules.notInThisGame
        val phase = state.vars[PHASE]
        if (action is Action.Choose && action.choice == "next") return if (phase == "scored") null else Reason("not_yet", "The round isn't over.")
        if (phase == "scored") return Reason("round_over", "The round is over. Tap Next round.")
        val handId = GameState.handId(p)
        // Your own melds: at any time, also while others play.
        if (action is Action.Choose && action.choice == "split") return if (mine(state, p).any { m -> m.any { it.id.toString() == action.value } }) null else Reason("no_meld", "That card isn't in a set or run.")
        if (action is Action.Move && action.to == handId && action.cards.isNotEmpty() && action.cards.all { state.zoneOf(it)?.id == handId }) return meldReason(state, p, action)
        if (p != state.turn) return GameRules.notYourTurn
        return when (action) {
            is Action.Draw -> when {
                phase != "draw" -> Reason("drew", "You've drawn already.")
                action.from != GameState.DECK || action.to != handId || action.count != 1 -> Reason("draw_one", "Draw one card from the deck.")
                else -> null
            }
            is Action.Move -> {
                val id = action.cards.singleOrNull()
                when {
                    action.to == handId && id != null && state.top(GameState.DISCARD)?.id == id -> if (phase == "draw") null else Reason("drew", "You've drawn already.")
                    phase == "draw" -> Reason("draw_first", "Draw a card first, from the deck or the discard pile.")
                    action.cards.isEmpty() || action.cards.any { state.zoneOf(it)?.id != handId } -> Reason("not_yours", "Use cards from your hand.")
                    action.to == GameState.DISCARD -> when {
                        id == null -> Reason("one_card", "Discard one card.")
                        id.toString() == state.vars[TOOK] && !goesOut(state, p, id) -> Reason("took", "You just took that card. Discard a different one.")
                        else -> null
                    }
                    action.to == GameState.TABLE -> Reason("no_add", "Your sets and runs stay in your hand until you go out. Select their cards and tap Meld.")
                    else -> GameRules.notInThisGame
                }
            }
            else -> GameRules.notInThisGame
        }
    }

    /** Whether discarding [id] leaves nothing but the melds [p] has made. */
    private fun goesOut(s: GameState, p: String, id: Int): Boolean {
        if (Bots.isBot(p)) return melder(s).plan(hand(s, p)).left(id) == 0 // they make theirs as they discard
        val left = without(s, mine(s, p), listOf(id))
        return left.isNotEmpty() && left.sumOf { it.size } == hand(s, p).size - 1
    }

    private fun meldReason(s: GameState, p: String, a: Action.Move): Reason? {
        val cards = a.cards.map { s.card(it) }
        val m = melder(s)
        a.index?.let { i ->
            val on = mine(s, p).getOrNull(i) ?: return Reason("no_meld", "That set or run isn't there anymore.")
            return if (m.meld((on + cards).distinct()) != null) null else Reason("no_fit", if (cards.size == 1) "That card doesn't fit there." else "Those cards don't fit there together.")
        }
        return if (m.meld(cards) != null) null else Reason("not_meld", notMeld(cards, m))
    }

    private fun notMeld(cards: List<Card>, m: Melder): String {
        val r = parts.melds
        val least = listOf(r.set, r.run).filter { it > 0 }.min()
        val real = cards.count { !m.wild(it) }
        val what = listOfNotNull(if (r.set > 0) "${r.set} or more of one rank" else null, if (r.run > 0) "${r.run} or more in a row${if (r.suited) " in one suit" else ""}" else null).joinToString(", or ")
        return when {
            cards.size < least -> "Select at least $least cards: $what."
            real < r.real -> if (r.real == 1) "A set or run needs at least one card that isn't wild." else "A set or run needs at least ${r.real} cards that aren't wild."
            else -> "Those cards don't make a set or run: $what."
        }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> {
        val p = action.by
        if (action.choice == "split") return withMine(state, p, mine(state, p).filter { m -> m.none { it.id.toString() == action.value } }) to Summary("split", p)
        val s = deal(state.withVar(ROUND, (round(state) + 1).toString()).withVar(DEALER, ((state.vars[DEALER]?.toIntOrNull() ?: 0) + 1).toString()))
        return s to Summary("deal", p, GameState.DECK, count = s.players.size * size(s))
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        val p = action.by
        val handId = GameState.handId(p)
        return when (action) {
            is Action.Leave -> left(state, action.player)
            is Action.Sort -> if (action.zone == handId) arrange(state, p, first = true) else state
            is Action.Reorder -> if (action.zone == handId) arrange(state, p) else state
            is Action.Draw -> state.withVar(PHASE, "play")
            is Action.Move -> when {
                action.to == handId && summary.from == handId -> {
                    val all = mine(state, p)
                    val on = action.index?.let(all::getOrNull).orEmpty()
                    val made = melder(state).meld((on + action.cards.map { state.card(it) }).distinct()) ?: return state
                    // Cards taken out of another meld leave it as it is, if it still is one.
                    val ids = made.map { it.id }
                    arrange(withMine(state, p, without(state, all, ids).let { rest -> rest + listOf(made) }), p, first = true)
                }
                action.to == handId -> state.withVar(PHASE, "play").withVar(TOOK, action.cards.single().toString())
                action.to == GameState.DISCARD -> discarded(state, p, action.cards.single())
                else -> state
            }
            else -> state
        }
    }

    private fun discarded(state: GameState, p: String, id: Int): GameState {
        var s = state.withVar(TOOK, null)
        val lastTurn = s.vars[OUT] != null
        // Computer players find their melds when it counts, without showing how many they hold.
        val melds = if (Bots.isBot(p)) melder(s).plan(hand(s, p)).melds() else without(s, mine(s, p), listOf(id))
        s = withMine(s, p, melds)
        val out = !lastTurn && melds.isNotEmpty() && loose(s, p).isEmpty()
        if (!out && !lastTurn) return refill(s.copy(turn = s.nextPlayer(p)).withVar(PHASE, "draw"))
        s = layDown(s, p)
        val waiting = if (out) {
            // Everyone after the one who went out, in turn order.
            val i = s.players.indexOfFirst { it.id == p }
            s = s.withVar(OUT, p)
            if (parts.out.lastTurns) (1 until s.players.size).map { s.players[(i + it) % s.players.size].id } else emptyList()
        } else lasts(s) - p
        return next(s, waiting)
    }

    /** The next last turn, or the end of the round when nobody has one left. */
    private fun next(s: GameState, waiting: List<String>): GameState =
        if (waiting.isEmpty()) endRound(s.withVar(LASTS, null))
        else refill(s.copy(turn = waiting.first()).withVar(LASTS, waiting.joinToString(",")).withVar(PHASE, "draw"))

    /** [p]'s melds go from their hand onto the table. */
    private fun layDown(s0: GameState, p: String): GameState {
        val melds = mine(s0, p)
        if (melds.isEmpty()) return s0
        val m = melder(s0)
        val ids = melds.flatten().map { it.id }.toSet()
        val hand = s0.handOf(p)!!; val table = s0.zone(GameState.TABLE)!!
        fun more(key: String, sep: String, add: List<String>) = (s0.vars[key].orEmpty().split(sep).filter { it.isNotBlank() } + add).joinToString(sep)
        return s0.withZone(hand.copy(cards = hand.cards.filter { it.id !in ids }))
            .withZone(table.copy(cards = table.cards + melds.flatten().map { Placed(it.id, true) }))
            .withVar("groups", more("groups", ",", melds.map { it.size.toString() }))
            .withVar("labels", more("labels", ";", melds.map(m::label))).withVar(mineKey(p), null)
    }

    private fun endRound(state: GameState): GameState {
        var s = state
        for (p in s.players) s = layDown(s, p.id)
        val w = wildRank(s)
        val cost = s.players.associate { it.id to hand(s, it.id).sumOf { c -> points(c, w) } }
        val totals = s.players.associate { it.id to (s.scores[it.id] ?: 0) + cost.getValue(it.id) }
        for (p in s.players) s = s.withVar(sheetKey(p.id), (s.vars[sheetKey(p.id)].orEmpty().split(",").filter { it.isNotEmpty() } + cost.getValue(p.id).toString()).joinToString(","))
        val others = s.players.filter { it.id != s.vars[OUT] }.joinToString { "${it.name} +${cost.getValue(it.id)}" }
        s = s.copy(scores = totals, turn = null).withVar(RESULT, "${name(s, s.vars[OUT])} went out. $others.").withVar(PHASE, "scored")
        val end = parts.score.goal?.let { g -> totals.values.any { it >= g } } ?: (round(s) >= rounds!!)
        if (!end) return s
        val best = totals.values.min()
        return s.copy(over = true, winners = totals.filterValues { it == best }.keys.toList())
    }

    /** [gone] left the table: their turns go to the next, and a round waiting only for them ends. */
    private fun left(state: GameState, gone: String): GameState {
        val s = state.withVar(mineKey(gone), null).withVar(sheetKey(gone), null)
        if (s.over) return s
        if (s.players.size < 2) return s.copy(over = true, turn = null, winners = s.players.map { it.id })
        if (s.vars[PHASE] == "scored") return s
        val waiting = lasts(s)
        if (gone in waiting) {
            val rest = waiting - gone
            return if (rest.isEmpty() || state.turn == null || s.players.none { it.id == state.turn }) next(s.withVar(TOOK, null), rest) else s.withVar(LASTS, rest.joinToString(","))
        }
        if (s.players.none { it.id == s.turn }) return refill(s.copy(turn = (waiting.firstOrNull() ?: s.players.first().id)).withVar(PHASE, "draw").withVar(TOOK, null))
        return s
    }

    private fun refill(state: GameState): GameState {
        val deck = state.zone(GameState.DECK)!!
        val discard = state.zone(GameState.DISCARD)!!
        if (deck.cards.isNotEmpty() || discard.cards.size < 2) return state
        val rng = SeededRandom(state.rng)
        val fresh = discard.cards.dropLast(1).map { it.copy(up = false) }.shuffledWith(rng)
        return state.withZone(deck.copy(cards = fresh)).withZone(discard.copy(cards = listOf(discard.cards.last()))).copy(rng = rng.state)
    }

    // ------------------------------------------------------------------ what players see

    /** Melds in a hand are their owner's business: nobody else is sent them. */
    override fun view(state: GameState, viewer: String?): GameView {
        val v = super.view(state, viewer)
        val own = viewer?.let { state.vars[mineKey(it)] }
        return v.copy(vars = state.vars.filterKeys { !it.startsWith("mine:") } + if (own == null) emptyMap() else mapOf("mine" to own))
    }

    private fun meldName(s: GameState, meld: List<Card>): String {
        val m = melder(s)
        return if (m.asSet(meld) != null) "the ${plural(meld.first { !m.wild(it) }.rank)}" else "the run ${m.label(meld)}"
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.players.none { it.id == player } || state.over) return emptyList()
        if (state.vars[PHASE] == "scored") return listOf(Option("Next round", Action.Choose(player, "next"), primary = true))
        if (done(state, player)) return emptyList()
        val handId = GameState.handId(player)
        val cards = hand(state, player)
        val out = mutableListOf<Option>()
        val myTurn = state.turn == player
        if (myTurn && state.vars[PHASE] == "draw") {
            val top = state.top(GameState.DISCARD)
            val take = top != null && wants(state, player, top)
            if (state.zone(GameState.DECK)!!.cards.isNotEmpty()) out += Option("Draw", Action.Draw(player, GameState.DECK, handId), primary = !take)
            if (top != null) out += Option("Take ${cardName(top)}", Action.Move(player, listOf(top.id), handId), primary = take)
        }
        val melds = mine(state, player)
        val loose = loose(state, player)
        if (myTurn && state.vars[PHASE] == "play") {
            val final = state.vars[OUT] != null
            outCard(state, player)?.let { out += Option(if (final) "Lay down, discard ${cardName(it)}" else "Go out", Action.Move(player, listOf(it.id), GameState.DISCARD), primary = true) }
            for (c in cards) {
                val goes = goesOut(state, player, c.id)
                val took = c.id.toString() == state.vars[TOOK] && !goes
                out += Option(if (goes && !final) "Go out" else "Discard", Action.Move(player, listOf(c.id), GameState.DISCARD), !took,
                    if (took) "You just took that card. Discard a different one." else null, listOf(c.id), primary = !took)
            }
        }
        out += Option("Meld", Action.Move(player, emptyList(), handId), cards = cards.map { it.id }, selection = true)
        val m = melder(state)
        melds.forEachIndexed { i, meld ->
            val fit = loose.filter { m.meld(meld + it) != null }
            if (fit.isNotEmpty()) out += Option("Add to ${meldName(state, meld)}", Action.Move(player, emptyList(), handId, index = i), cards = fit.map { it.id }, selection = true)
            out += Option("Split", Action.Choose(player, "split", meld[0].id.toString()), cards = meld.map { it.id })
        }
        return out
    }

    /** The card to discard to go out with the melds made: the one left over, or one a longer meld can spare. */
    private fun outCard(s: GameState, p: String): Card? {
        val loose = loose(s, p)
        if (loose.size > 1) return null
        val w = melder(s)
        return (loose.ifEmpty { hand(s, p).filter { !w.wild(it) } + hand(s, p).filter { w.wild(it) } }).firstOrNull { goesOut(s, p, it.id) }
    }

    /** Whether taking [c] puts it in a meld that leaves less over than the hand does now. */
    private fun wants(s: GameState, p: String, c: Card): Boolean {
        val m = melder(s)
        if (m.wild(c)) return true
        val cards = hand(s, p)
        val with = m.plan(cards + c)
        val melded = cards.minOf { with.left(it.id) }
        val loose = cards.minOf { with.left(it.id, c.id) } + m.plan(listOf(c)).left()
        return melded < loose && melded < with.left(c.id)
    }

    /** The card a sensible player throws away. */
    fun discardPick(s: GameState, p: String): Card? {
        val cards = hand(s, p)
        val m = melder(s); val w = wildRank(s)
        val plan = m.plan(cards)
        val final = s.vars[OUT] != null
        fun keep(c: Card): Int {
            if (final) return 0
            if (m.wild(c)) return 200
            return cards.filter { it.id != c.id && !m.wild(it) }.sumOf { o ->
                (if (parts.melds.set > 0 && o.rank == c.rank) 9 else 0) + if (parts.melds.run > 0 && (!parts.melds.suited || o.suit == c.suit) && kotlin.math.abs(o.rank.value - c.rank.value) in 1..2) 7 else 0
            }
        }
        val may = cards.filter { it.id.toString() != s.vars[TOOK] || plan.left(it.id) == 0 }.ifEmpty { cards }
        return may.minWithOrNull(compareBy({ if (plan.left(it.id) == 0) 0 else 1 }, { plan.left(it.id) + keep(it) }, { -points(it, w) }))
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.over || state.vars[PHASE] == "scored" || state.turn != player) return null
        val handId = GameState.handId(player)
        if (state.vars[PHASE] == "draw") {
            val top = state.top(GameState.DISCARD)
            val empty = state.zone(GameState.DECK)!!.cards.isEmpty()
            return if (top != null && (empty || wants(state, player, top))) Action.Move(player, listOf(top.id), handId) else Action.Draw(player, GameState.DECK, handId)
        }
        val c = discardPick(state, player) ?: return null
        return Action.Move(player, listOf(c.id), GameState.DISCARD)
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over || state.turn != player || state.vars[PHASE] == "scored") return null
        if (state.vars[PHASE] == "draw") {
            val top = state.top(GameState.DISCARD)
            return if (top != null && wants(state, player, top)) Hint("The ${cardName(top)} on the discard pile helps you. Take it.", listOf(top.id))
            else Hint("Nothing useful on the discard pile. Draw from the deck.")
        }
        if (state.vars[OUT] == null) outCard(state, player)?.let { return Hint("Only ${cardName(it)} is left over. Go out!", listOf(it.id)) }
        val c = discardPick(state, player) ?: return null
        val plan = melder(state).plan(hand(state, player))
        val w = wildRank(state)
        val made = mine(state, player)
        val have = without(state, made, listOf(c.id)).flatten().map { it.id }.toSet()
        // Only when there is something to gain: melds made another way that leave as little over are as good.
        if (hand(state, player).filter { it.id != c.id && it.id !in have }.sumOf { points(it, w) } > plan.left(c.id)) {
            val new = plan.melds(c.id).firstOrNull { m -> made.none { x -> x.map { it.id }.toSet() == m.map { it.id }.toSet() } }
            if (new != null) return Hint("You hold a ${if (melder(state).asSet(new) != null) "set" else "run"}: ${new.joinToString(" ") { cardName(it) }}. Select these cards and tap Meld.", new.map { it.id })
        }
        return Hint("Discard the card that helps least: ${cardName(c)}.", listOf(c.id))
    }

    override fun badges(state: GameState): Map<String, String> {
        if (state.vars[PHASE] == "scored" || state.over) return emptyMap()
        val out = state.vars[OUT] ?: return emptyMap()
        return state.players.associate { p -> p.id to when { p.id == out -> "Out!"; p.id in lasts(state) -> "last turn"; else -> "${hand(state, p.id).size} left" } }
    }

    override fun status(state: GameState, viewer: String?): String {
        val result = state.vars[RESULT]?.let { "$it " }.orEmpty()
        if (state.over) {
            val w = state.winners
            return result + if (viewer in w) "You win!" else "${w.joinToString(" and ") { name(state, it) }} ${if (w.size > 1) "win" else "wins"}!"
        }
        val r = round(state)
        if (state.vars[PHASE] == "scored") return "${result}Tap Next round."
        val wild = wildRank(state)?.let { " ${plural(it)} are wild." }.orEmpty()
        val head = (if (rounds == 1) "" else if (rounds != null) "Round $r of $rounds." else "Round $r.") + wild
        val out = state.vars[OUT]?.let { " ${if (it == viewer) "You" else name(state, it)} went out." }.orEmpty()
        val turn = state.turn
        return (head + out + when {
            turn != viewer -> " ${name(state, turn)}'s turn."
            state.vars[PHASE] == "draw" -> if (out.isEmpty()) " Your turn: draw a card." else " Your last turn: draw a card."
            out.isNotEmpty() -> " Meld what you can, then discard."
            else -> " Make sets and runs, then discard."
        }).trim()
    }
}
