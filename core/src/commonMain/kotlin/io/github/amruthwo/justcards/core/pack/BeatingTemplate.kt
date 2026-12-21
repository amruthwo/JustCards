// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Card
import io.github.amruthwo.justcards.core.Decks
import io.github.amruthwo.justcards.core.Game
import io.github.amruthwo.justcards.core.GameRules
import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name
import io.github.amruthwo.justcards.core.GameState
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
import io.github.amruthwo.justcards.core.Visibility
import io.github.amruthwo.justcards.core.Zone
import io.github.amruthwo.justcards.core.ZoneKind
import io.github.amruthwo.justcards.core.ZoneLayout
import io.github.amruthwo.justcards.core.shuffledWith
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/*
 * The beating template, `beating@1` (docs/jcdx-format.md section 13.12): play a card equal to or higher than the top
 * of the pile, or pick the whole pile up. Palace and its relatives. Each player has cards face down on the table with
 * cards face up on top of them, played once their hand and the deck are gone; the face-down ones are played blind.
 */

@Serializable
data class BeatTable(val down: Int = 3, val up: Int = 3, val swap: Boolean = true)

@Serializable
data class BeatHand(val cards: Int = 3, val refill: Boolean = true)

@Serializable
data class BeatRule(val by: String = "equal-or-higher", val aces: String = "high")

@Serializable
data class BeatCard(val cards: Selector, val effect: String)

@Serializable
data class BeatingParts(
    val table: BeatTable = BeatTable(),
    val hand: BeatHand = BeatHand(),
    val beat: BeatRule = BeatRule(),
    val same: Boolean = true,
    val cards: List<BeatCard> = listOf(BeatCard(Selector(rank = listOf("2")), "reset"), BeatCard(Selector(rank = listOf("10")), "burn")),
    val burnFour: Boolean = true,
    val end: String = "last-loses",
)

object Beating {
    const val TEMPLATE = "beating@1"
    const val FEATURE = "rules:beating@1"
    val effects = listOf("reset", "burn", "lower", "invisible")

    fun parts(o: JsonObject?): BeatingParts = PackReader.json.decodeFromJsonElement(BeatingParts.serializer(), o ?: JsonObject(emptyMap()))

    /** The problems with [p] for a game of [players], as sentences, or none. */
    fun problems(p: BeatingParts, players: IntRange): List<String> = buildList {
        if (players.first < 2 || players.last > 8) add("players: a $TEMPLATE game is for 2 to 8 players.")
        if (p.table.down !in 0..5) add("parts.table.down must be 0 to 5.")
        if (p.table.up !in 0..5) add("parts.table.up must be 0 to 5.")
        if (p.hand.cards !in 1..10) add("parts.hand.cards must be 1 to 10.")
        val each = p.table.down + p.table.up + p.hand.cards
        if (each * players.last > 52) add("parts: ${players.last} players can't each have $each cards from 52 (table.down + table.up + hand.cards).")
        if (p.beat.by !in listOf("equal-or-higher", "higher")) add("parts.beat.by must be \"equal-or-higher\" or \"higher\".")
        if (p.beat.aces !in listOf("high", "low")) add("parts.beat.aces must be \"high\" or \"low\".")
        if (p.cards.size > 13) add("parts.cards: at most 13 special cards.")
        p.cards.forEachIndexed { i, c ->
            val w = "parts.cards[$i]"
            val s = c.cards
            if (s.empty || s.card != null || s.joker != null) add("$w: in $TEMPLATE a card choice names a suit (S H D C) and/or a rank (A 2 ... K).")
            s.suit?.forEach { if (it !in Tricks.suits) add("$w: \"$it\" isn't a suit (S, H, D or C).") }
            s.rank?.forEach { if (it !in Tricks.ranks) add("$w: \"$it\" isn't a rank (A, 2 to 10, J, Q, K).") }
            if (c.effect !in effects) add("$w: effect must be \"reset\", \"burn\", \"lower\" or \"invisible\".")
        }
        if (p.end !in listOf("last-loses", "first-wins")) add("parts.end must be \"last-loses\" or \"first-wins\".")
    }

    private fun rankWord(id: String) = when (id) { "A" -> "aces"; "J" -> "jacks"; "Q" -> "queens"; "K" -> "kings"; else -> "${id}s" }

    /** "10s", "the 7 of hearts", "hearts". */
    fun selName(s: Selector): String {
        val suit = s.suit?.joinToString(" or ") { GameRules.suitName(Tricks.suitOf(it)!!) }
        return when {
            s.rank != null && suit != null -> s.rank.joinToString(" or ") { "the ${rankWord(it).dropLast(1)} of $suit" }
            s.rank != null -> s.rank.joinToString(" or ") { rankWord(it) }
            else -> suit ?: "cards"
        }
    }

    fun guide(p: BeatingParts): List<GuideSection> = buildList {
        val t = p.table
        add(GuideSection("Goal", if (p.end == "last-loses") "Get rid of all your cards. Players drop out as they finish; the last one still holding cards loses."
            else "Be the first to get rid of all your cards."))
        add(GuideSection("The deal", buildString {
            if (t.down > 0) append("Everyone gets ${t.down} card${if (t.down == 1) "" else "s"} face down on the table")
            if (t.up > 0) append(if (t.down > 0) ", ${t.up} face up on top of them" else "Everyone gets ${t.up} card${if (t.up == 1) "" else "s"} face up on the table")
            append(if (t.down + t.up > 0) ", and " else "Everyone gets ")
            append("${p.hand.cards} in their hand.")
            if (!p.hand.refill) append(" The rest of the deck is dealt out into the hands too.")
            if (t.swap && t.up > 0) append(" Before play starts, you may swap cards between your hand and your face-up cards: put good ones face up for later. Tap Ready when you're done.")
        }))
        val ace = if (p.beat.aces == "high") "Aces are high." else "Aces are low."
        add(GuideSection("Your turn", "Play a card ${if (p.beat.by == "higher") "higher than" else "equal to or higher than"} the top card of the pile. $ace" +
            (if (p.same) " You may play several cards of the same rank together." else "") +
            (if (p.hand.refill) " While the deck lasts, draw back up to ${p.hand.cards} cards after you play." else "") +
            " Can't play, or don't want to? Pick up the whole pile; then it's the next player's turn."))
        if (p.cards.isNotEmpty() || p.burnFour) add(GuideSection("Special cards", buildList {
            for (c in p.cards) add("- " + selName(c.cards).replaceFirstChar { it.uppercase() } + ": " + when (c.effect) {
                "reset" -> "go on anything, and anything may go on them."
                "burn" -> "go on anything and burn the pile: it's out of the game, and you play again."
                "lower" -> "go on anything; the next card must be the same rank or lower."
                else -> "go on anything and are invisible: the next card goes by the card underneath."
            })
            if (p.burnFour) add("- Four cards of the same rank in a row on the pile burn it too, and whoever played the fourth plays again.")
        }.joinToString("\n"), markdown = true))
        if (t.down + t.up > 0) add(GuideSection("Your table cards", "Once your hand is empty and the deck is gone, play your face-up cards, then your face-down ones." +
            (if (t.down > 0) " Face-down cards are played blind: tap one to turn it onto the pile. If it doesn't go, you pick up the pile with it." else "")))
        add(GuideSection("Who starts", "The player with the lowest card in their hand."))
    }
}

/**
 * A pack game on `beating@1`.
 *
 * Zones: deck, discard (the pile), "burned" (cards out of the game, face down), a hand each, and "down:<id>" and
 * "up:<id>" (the table cards in front of each seat). vars: "layout" = "palace", "phase" = "swap" | "play",
 * "ready:<id>", "out" = ids in the order they finished, "last" = what just happened, "blind" = the turn player's
 * face-down zone while they must play from it, "zones" = labels for the clients.
 */
class PackBeatingGame(
    override val id: String,
    override val name: String,
    val parts: BeatingParts,
    override val players: IntRange = 2..5,
    override val blurb: String = "Play higher or pick up the pile.",
    extraGuide: List<GuideSection> = emptyList(),
    madeBy: GuideSection? = null,
) : Game {
    constructor(pack: Pack) : this(
        pack.gameId, pack.name(), Beating.parts(pack.game!!.parts),
        pack.manifest.players?.let { it.min..it.max } ?: 2..5,
        pack.manifest.summary?.get(pack.lang, pack.lang) ?: "Play higher or pick up the pile.",
        listOfNotNull((pack.rules[pack.lang] ?: pack.rules.values.firstOrNull())?.let { GuideSection("Rules", it, markdown = true) }),
        pack.manifest.let { m -> GuideSection("Made by", "${m.author.name}. ${m.license}." + (m.versionName?.let { " Version $it." } ?: "")) },
    )

    override val group = Games.FAMILY
    override val computers = true
    override val fillTo = 3.coerceIn(players.first, players.last)
    override val guide: List<GuideSection> = extraGuide + Beating.guide(parts) + listOfNotNull(madeBy)

    companion object {
        const val PHASE = "phase"
        const val SWAP = "swap"
        const val PLAY = "play"
        const val OUT = "out"
        const val LAST = "last"
        const val BLIND = "blind"
        const val BURNED = "burned"
        fun downId(p: String) = "down:$p"
        fun upId(p: String) = "up:$p"
        fun readyKey(p: String) = "ready:$p"
    }

    // ------------------------------------------------------------------ cards

    fun value(c: Card) = if (c.rank == Rank.ACE && parts.beat.aces == "high") 14 else c.rank.value
    fun special(c: Card): String? = parts.cards.firstOrNull { Tricks.matches(it.cards, c) }?.effect
    private fun ranksWord(c: Card) = GameRules.plural(c.rank)

    /** The card that counts on [pile] (bottom first): the top one, looking through invisible cards. */
    private fun counting(s: GameState, pile: List<Placed>): Card? =
        pile.asReversed().map { s.card(it.id) }.firstOrNull { special(it) != "invisible" }

    fun beats(s: GameState, c: Card, pile: List<Placed> = s.zone(GameState.DISCARD)!!.cards): Boolean {
        if (special(c) != null) return true
        val t = counting(s, pile) ?: return true
        return when (special(t)) {
            "reset", "burn" -> true
            "lower" -> value(c) <= value(t)
            else -> if (parts.beat.by == "higher") value(c) > value(t) else value(c) >= value(t)
        }
    }

    /** What may go on the pile now, in words. */
    private fun need(s: GameState): String {
        val t = counting(s, s.zone(GameState.DISCARD)!!.cards) ?: return "any card"
        return when (special(t)) {
            "reset", "burn" -> "any card"
            "lower" -> "a ${t.rank.label} or lower"
            else -> if (parts.beat.by == "higher") "higher than ${cardName(t)}" else "a ${t.rank.label} or higher"
        }
    }

    // ------------------------------------------------------------------ reading the table

    fun hand(s: GameState, p: String) = s.handOf(p)?.cards.orEmpty()
    fun ups(s: GameState, p: String) = s.zone(upId(p))?.cards.orEmpty()
    fun downs(s: GameState, p: String) = s.zone(downId(p))?.cards.orEmpty()
    fun outs(s: GameState) = s.vars[OUT]?.split(",")?.filter { it.isNotEmpty() }.orEmpty()
    private fun isOut(s: GameState, p: String) = p in outs(s)
    private fun pile(s: GameState) = s.zone(GameState.DISCARD)!!.cards
    private fun deckEmpty(s: GameState) = s.zone(GameState.DECK)!!.cards.isEmpty()

    /** Where [p] plays from now: their hand, then their face-up cards, then their face-down ones. */
    fun source(s: GameState, p: String): String? = when {
        hand(s, p).isNotEmpty() || !deckEmpty(s) -> GameState.handId(p)
        ups(s, p).isNotEmpty() -> upId(p)
        downs(s, p).isNotEmpty() -> downId(p)
        else -> null
    }

    private fun active(s: GameState) = s.players.map { it.id }.filter { !isOut(s, it) }
    private fun nextActive(s: GameState, p: String?): String? = s.nextPlayer(p) { isOut(s, it) }

    // ------------------------------------------------------------------ setting up

    override fun setup(seed: Long, players: List<Player>): GameState {
        val rng = SeededRandom(seed)
        val deck = Decks.standard().shuffledWith(rng).toMutableList()
        val t = parts.table
        val hands = players.associate { it.id to mutableListOf<Placed>() }
        val downs = players.associate { it.id to List(t.down) { Placed(deck.removeLast().id, false) } }
        val ups = players.associate { it.id to List(t.up) { Placed(deck.removeLast().id, true) } }
        repeat(parts.hand.cards) { for (p in players) deck.removeLastOrNull()?.let { hands.getValue(p.id) += Placed(it.id, false) } }
        if (!parts.hand.refill) { var i = 0; while (deck.isNotEmpty() && players.isNotEmpty()) hands.getValue(players[i++ % players.size].id) += Placed(deck.removeLast().id, false) }
        val zones = buildList {
            add(Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = deck.map { Placed(it.id, false) }))
            add(Zone(GameState.DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK))
            add(Zone(BURNED, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK))
            for (p in players) {
                add(Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id, cards = hands.getValue(p.id)))
                add(Zone(downId(p.id), ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD, owner = p.id, cards = downs.getValue(p.id)))
                add(Zone(upId(p.id), ZoneKind.TABLE, Visibility.PUBLIC, ZoneLayout.SPREAD, owner = p.id, cards = ups.getValue(p.id)))
            }
        }
        val s = GameState(0, seed, rng.state, Decks.standard().associateBy { it.id }, zones, players, game = id,
            vars = mapOf("layout" to "palace", "zones" to "$BURNED=Burned;up=Table cards"))
        return if (parts.table.swap && parts.table.up > 0) s.withVar(PHASE, SWAP) else begin(s)
    }

    /** Play starts: the player with the lowest plain card in hand (clubs, then diamonds, hearts, spades on a tie). */
    private fun begin(s: GameState): GameState {
        val suitOrder = listOf(Suit.CLUBS, Suit.DIAMONDS, Suit.HEARTS, Suit.SPADES)
        val first = s.players.flatMap { p -> hand(s, p.id).map { p.id to s.card(it.id) } }.filter { special(it.second) == null }
            .minWithOrNull(compareBy({ value(it.second) }, { suitOrder.indexOf(it.second.suit) }))
        val starter = first?.first ?: s.players.firstOrNull()?.id
        val clean = s.copy(vars = s.vars.filterKeys { !it.startsWith("ready:") })
        return clean.withVar(PHASE, PLAY).copy(turn = starter)
            .withVar(LAST, first?.let { "${name(s, it.first)} has the lowest card, ${cardName(it.second)}, and starts." })
    }

    // ------------------------------------------------------------------ rules

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        val p = action.by
        if (state.players.none { it.id == p }) return GameRules.notInThisGame
        if (state.vars[PHASE] == SWAP) return checkSwap(state, action)
        if (p != state.turn) return GameRules.notYourTurn
        return when (action) {
            is Action.Choose -> when {
                action.choice != "take" -> GameRules.notInThisGame
                pile(state).isEmpty() -> Reason("empty", "The pile is empty: play a card.")
                else -> null
            }
            is Action.Move -> checkPlay(state, p, action)
            else -> GameRules.notInThisGame
        }
    }

    private fun checkSwap(s: GameState, a: Action): Reason? {
        val p = a.by
        if (s.vars[readyKey(p)] == "1") return Reason("ready", "You're ready. Waiting for the others.")
        return when {
            a is Action.Choose && a.choice == "ready" -> null
            a is Action.Move && a.to == upId(p) -> when {
                a.cards.size != 1 || s.zoneOf(a.cards[0])?.id != GameState.handId(p) -> Reason("swap", "Drag a card from your hand onto one of your face-up cards to swap them.")
                a.index == null || a.index !in ups(s, p).indices -> Reason("swap_onto", "Drop it on the face-up card to swap it with.")
                else -> null
            }
            else -> Reason("swap_first", "First swap cards between your hand and your face-up cards if you like, then tap Ready.")
        }
    }

    private fun checkPlay(s: GameState, p: String, a: Action.Move): Reason? {
        if (a.to != GameState.DISCARD) return Reason("pile", "Play onto the pile.")
        val src = source(s, p) ?: return Reason("none", "You have no cards left.")
        val from = a.cards.map { s.zoneOf(it)?.id }.distinct()
        if (from.size != 1 || from[0] != src) return Reason("source", when (src) {
            GameState.handId(p) -> "Play from your hand."
            upId(p) -> "Your hand is empty: play one of your face-up cards."
            else -> "Turn over one of your face-down cards."
        })
        if (src == downId(p)) return if (a.cards.size == 1) null else Reason("one", "Turn over one face-down card at a time.")
        val cards = a.cards.map { s.card(it) }
        if (cards.size > 1 && (!parts.same || cards.any { it.rank != cards[0].rank })) return Reason("same",
            if (parts.same) "Cards played together must be the same rank." else "Play one card at a time.")
        if (!beats(s, cards[0])) return Reason("low", "That doesn't beat the pile. Play ${need(s)}, or pick up the pile.")
        return null
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> = when (action.choice) {
        "ready" -> {
            val s = state.withVar(readyKey(action.by), "1")
            (if (s.players.all { s.vars[readyKey(it.id)] == "1" }) begin(s) else s) to Summary("ready", action.by)
        }
        else -> {
            val p = action.by
            val n = pile(state).size
            val s = takePile(state, p).withVar(LAST, "${name(state, p)} picked up the pile ($n).")
            next(s, p, again = false) to Summary("take", action.by, GameState.DISCARD, GameState.handId(p), count = n)
        }
    }

    private fun takePile(s: GameState, p: String): GameState {
        val h = s.handOf(p)!!
        val d = s.zone(GameState.DISCARD)!!
        return s.withZone(h.copy(cards = h.cards + d.cards.map { it.copy(up = false) })).withZone(d.copy(cards = emptyList()))
    }

    private fun refill(s0: GameState, p: String): GameState {
        if (!parts.hand.refill) return s0
        var s = s0
        while (hand(s, p).size < parts.hand.cards && !deckEmpty(s)) {
            val d = s.zone(GameState.DECK)!!
            val h = s.handOf(p)!!
            s = s.withZone(d.copy(cards = d.cards.dropLast(1))).withZone(h.copy(cards = h.cards + d.cards.last().copy(up = false)))
        }
        return s
    }

    private fun burn(s: GameState): GameState {
        val d = s.zone(GameState.DISCARD)!!
        val b = s.zone(BURNED)!!
        return s.withZone(b.copy(cards = b.cards + d.cards.map { it.copy(up = false) })).withZone(d.copy(cards = emptyList()))
    }

    /** Whether the pile ends in four of one rank. */
    private fun fourOnTop(s: GameState): Boolean {
        val top = pile(s).takeLast(4).map { s.card(it.id).rank }
        return top.size == 4 && top.distinct().size == 1
    }

    /** The turn moves on (or stays with [p] when [again]); players with no cards left drop out; the game may end. */
    private fun next(s0: GameState, p: String, again: Boolean): GameState {
        var s = s0
        if (source(s, p) == null && !isOut(s, p)) {
            s = s.withVar(OUT, (outs(s) + p).joinToString(","))
            val place = outs(s).size
            s = s.withVar(LAST, listOfNotNull(s.vars[LAST], "${name(s, p)} is out${if (parts.end == "last-loses") " (${ordinal(place)})" else ""}!").joinToString(" "))
            if (parts.end == "first-wins") return s.copy(over = true, turn = null, winners = listOf(p)).withVar(BLIND, null)
            val left = active(s)
            if (left.size <= 1) {
                val loser = left.firstOrNull()
                return s.copy(over = true, turn = null, winners = s.players.map { it.id }.filter { it != loser }).withVar(BLIND, null)
            }
        }
        val to = if (again && !isOut(s, p)) p else nextActive(s, p)
        s = s.copy(turn = to)
        return s.withVar(BLIND, to?.takeIf { source(s, it) == downId(it) }?.let { downId(it) })
    }

    private fun ordinal(n: Int) = "$n" + when { n % 100 in 11..13 -> "th"; n % 10 == 1 -> "st"; n % 10 == 2 -> "nd"; n % 10 == 3 -> "rd"; else -> "th" }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        if (action is Action.Leave) return afterLeave(state, action.player, summary.count)
        if (action !is Action.Move || state.over) return state
        val p = action.by
        if (state.vars[PHASE] == SWAP) {
            // The hand card went into the face-up row at the index; the card that was there goes to the hand.
            val up = state.zone(upId(p))!!
            val i = action.index!!
            val old = up.cards[i + 1]
            val h = state.handOf(p)!!
            return state.withZone(up.copy(cards = up.cards.filterIndexed { k, _ -> k != i + 1 }.map { it.copy(up = true) }))
                .withZone(h.copy(cards = h.cards + old.copy(up = false)))
        }
        var s = state
        val played = action.cards.map { s.card(it) }
        val before = pile(s).dropLast(played.size)
        val words = played.joinToString(", ") { cardName(it) }
        val blind = summary.from == downId(p)
        // Cards on the pile lie face up.
        s = s.withZone(s.zone(GameState.DISCARD)!!.let { d -> d.copy(cards = d.cards.map { it.copy(up = true) }) })
        if (blind && !beats(s, played[0], before)) {
            s = takePile(s, p).withVar(LAST, "${name(s, p)} turned up ${words}, which doesn't go, and picks up the pile.")
            return next(s, p, again = false)
        }
        s = refill(s, p)
        val fx = special(played[0])
        val last = (if (blind) "${name(s, p)} turned up $words." else "${name(s, p)} played $words.")
        return when {
            fx == "burn" || (parts.burnFour && fourOnTop(s)) -> {
                val why = if (fx == "burn") "burns the pile" else "four in a row burn the pile"
                next(burn(s).withVar(LAST, "$last That $why: ${name(s, p)} plays again."), p, again = true)
            }
            else -> next(s.withVar(LAST, last + when (fx) { "reset" -> " Anything goes on it."; "lower" -> " Next: ${played[0].rank.label} or lower."; else -> "" }), p, again = false)
        }
    }

    /** Someone left mid-game: their hand (which the engine put on the pile) and table cards leave the game. */
    private fun afterLeave(state: GameState, gone: String, count: Int): GameState {
        var s = state
        val d = s.zone(GameState.DISCARD)!!
        val dumped = d.cards.takeLast(count)
        val table = downs(s, gone) + ups(s, gone)
        val b = s.zone(BURNED)!!
        s = s.withZone(d.copy(cards = d.cards.dropLast(count))).withZone(b.copy(cards = b.cards + (dumped + table).map { it.copy(up = false) }))
        s = s.copy(zones = s.zones.filter { it.id != downId(gone) && it.id != upId(gone) }, vars = s.vars - readyKey(gone))
        if (s.over) return s
        if (active(s).size < 2) return s.copy(over = true, turn = null, winners = active(s)).withVar(BLIND, null)
        if (s.vars[PHASE] == SWAP) return if (s.players.all { s.vars[readyKey(it.id)] == "1" }) begin(s) else s
        if (s.turn == gone || s.players.none { it.id == s.turn }) {
            val to = active(s).firstOrNull()
            s = s.copy(turn = to).withVar(BLIND, to?.takeIf { source(s, it) == downId(it) }?.let { downId(it) })
        }
        return s
    }

    // ------------------------------------------------------------------ options

    /** Groups of cards [p] could play together now (one card each when [BeatingParts.same] is off). */
    private fun groups(s: GameState, p: String): List<List<Card>> {
        val src = source(s, p) ?: return emptyList()
        if (src == downId(p)) return emptyList()
        val cards = s.zone(src)!!.cards.map { s.card(it.id) }
        return if (parts.same) cards.groupBy { it.rank }.values.toList() else cards.map { listOf(it) }
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.players.none { it.id == player }) return emptyList()
        if (state.vars[PHASE] == SWAP) {
            if (state.vars[readyKey(player)] == "1") return emptyList()
            val up = ups(state, player).map { state.card(it.id) }
            return hand(state, player).flatMap { h ->
                up.mapIndexed { i, u -> Option("Swap for ${cardName(u)}", Action.Move(player, listOf(h.id), upId(player), i), cards = listOf(h.id)) }
            } + Option("Ready", Action.Choose(player, "ready"), primary = true)
        }
        if (state.turn != player) return emptyList()
        // An empty pile can't be picked up: no button for it then.
        val take = if (pile(state).isEmpty()) emptyList() else listOf(Option("Pick up the pile (${pile(state).size})", Action.Choose(player, "take")))
        if (source(state, player) == downId(player)) {
            val n = downs(state, player).size
            return List(n) { i -> Option(if (n == 1) "Turn it over" else "Turn card ${i + 1}", Action.Move(player, to = GameState.DISCARD, from = downId(player), at = listOf(i)), primary = i == 0) } + take
        }
        val gs = groups(state, player)
        val best = pick(state, player)
        val plays = gs.map { g ->
            val ok = beats(state, g[0])
            Option("Play", Action.Move(player, emptyList(), GameState.DISCARD), ok, if (ok) null else "Doesn't beat the pile: play ${need(state)}.",
                g.map { it.id }, primary = ok, selection = true)
        }
        return plays + take.map { it.copy(primary = best == null) }
    }

    // ------------------------------------------------------------------ computer players and hints

    /** How much a card is worth keeping for later (the face-up row wants the best). */
    private fun keep(c: Card) = when (special(c)) { "burn" -> 100; "reset" -> 90; "invisible" -> 80; "lower" -> 40; else -> value(c) }

    /** The group a sensible player plays now, or null to pick up the pile: the lowest plain cards that beat it; a
     * special card only when nothing plain goes (a burn first when the pile is big). */
    fun pick(s: GameState, p: String): List<Card>? {
        val ok = groups(s, p).filter { beats(s, it[0]) }
        ok.filter { special(it[0]) == null }.minByOrNull { value(it[0]) }?.let { return it }
        val specials = ok.filter { special(it[0]) != null }
        if (specials.isEmpty()) return null
        val big = pile(s).size >= 5
        return specials.minByOrNull { g -> when (special(g[0])) { "burn" -> if (big) 0 else 3; "reset" -> 1; "invisible" -> 2; else -> 4 } }!!.take(1)
    }

    /** The swap that improves [p]'s face-up row most, as hand card to up index, or null when it's as good as it gets. */
    private fun bestSwap(s: GameState, p: String): Pair<Int, Int>? {
        val up = ups(s, p).map { s.card(it.id) }
        val h = hand(s, p).map { s.card(it.id) }
        val worst = up.indices.minByOrNull { keep(up[it]) } ?: return null
        val best = h.maxByOrNull { keep(it) } ?: return null
        return if (keep(best) > keep(up[worst])) best.id to worst else null
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.over || state.players.none { it.id == player }) return null
        if (state.vars[PHASE] == SWAP) {
            if (state.vars[readyKey(player)] == "1") return null
            return bestSwap(state, player)?.let { (h, i) -> Action.Move(player, listOf(h), upId(player), i) } ?: Action.Choose(player, "ready")
        }
        if (state.turn != player) return null
        if (source(state, player) == downId(player)) return Action.Move(player, listOf(downs(state, player).last().id), GameState.DISCARD)
        val g = pick(state, player) ?: return if (pile(state).isNotEmpty()) Action.Choose(player, "take") else null
        return Action.Move(player, g.map { it.id }, GameState.DISCARD)
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.vars[PHASE] == SWAP) {
            if (state.vars[readyKey(player)] == "1") return null
            val sw = bestSwap(state, player)
            val specials = parts.cards.filter { it.effect == "burn" || it.effect == "reset" }.joinToString(" and ") { Beating.selName(it.cards) }
            return if (sw != null) Hint("Put good cards face up for later${if (specials.isNotEmpty()) ": $specials, then high cards" else ": high cards"}. Swap your ${cardName(state.card(sw.first))} for the ${cardName(state.card(ups(state, player)[sw.second].id))}.", listOf(sw.first))
                else Hint("Your face-up cards are as good as your hand allows. Tap Ready.")
        }
        if (state.turn != player) return null
        if (source(state, player) == downId(player)) return Hint("Your face-down cards are next: tap one to turn it onto the pile. If it doesn't go, you pick up the pile.")
        val g = pick(state, player) ?: return Hint("Nothing you have beats the pile. Pick it up.")
        val t = counting(state, pile(state))
        val why = when {
            special(g[0]) != null -> "Nothing plain beats the pile, so play your ${cardName(g[0])}."
            t == null -> "The pile is empty: get rid of your lowest card."
            else -> "${if (g.size > 1) "Your ${ranksWord(g[0])} are" else "${cardName(g[0])} is"} the lowest you have that beats the pile."
        }
        val keepThem = special(g[0]) == null && groups(state, player).any { special(it[0]) != null }
        return Hint(why + if (keepThem) " Keep your special cards for when you need them." else "", g.map { it.id })
    }

    override fun badges(state: GameState): Map<String, String> {
        val out = outs(state)
        return state.players.mapNotNull { p ->
            when {
                state.vars[PHASE] == SWAP -> p.id to if (state.vars[readyKey(p.id)] == "1") "ready" else "swapping"
                p.id in out -> p.id to if (parts.end == "last-loses") "out ${ordinal(out.indexOf(p.id) + 1)}" else "out"
                state.over && parts.end == "last-loses" && p.id !in state.winners -> p.id to "loses"
                else -> null
            }
        }.toMap()
    }

    override fun status(state: GameState, viewer: String?): String {
        val last = state.vars[LAST]?.let { "$it " }.orEmpty()
        if (state.over) {
            val loser = state.players.firstOrNull { it.id !in state.winners }?.id
            return last + when {
                parts.end == "last-loses" && loser != null -> if (loser == viewer) "You're the last one holding cards. You lose!" else "${name(state, loser)} is the last one holding cards and loses."
                viewer in state.winners -> "You win!"
                else -> "${state.winners.joinToString(" and ") { name(state, it) }} ${if (state.winners.size > 1) "win" else "wins"}!"
            }
        }
        if (state.vars[PHASE] == SWAP) {
            val waiting = state.players.filter { state.vars[readyKey(it.id)] != "1" }
            return if (viewer != null && viewer in waiting.map { it.id }) "Swap cards between your hand and your face-up cards if you like, then tap Ready."
                else "Waiting for ${waiting.joinToString(" and ") { it.name }}."
        }
        val turn = state.turn
        val n = pile(state).size
        val pileWords = if (n == 0) "The pile is empty." else "Pile: $n."
        return if (turn == viewer) {
            val what = if (source(state, turn!!) == downId(turn)) "turn over a face-down card" else "play ${need(state)}"
            "${last}Your turn: $what${if (n > 0) ", or pick up the pile ($n)" else ""}."
        } else "$last${name(state, turn)}'s turn. $pileWords"
    }
}
