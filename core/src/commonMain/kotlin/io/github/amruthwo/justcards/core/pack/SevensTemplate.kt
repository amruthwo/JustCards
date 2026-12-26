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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The sevens template, `sevens@1` and `sevens@2` (docs/jcdx-format.md section 13.13): the sevens start four rows, one per suit, and
 * cards are added next to them in order, up to the king and down to the ace. Fan Tan, Sevens, Card Dominoes. Clients
 * draw the rows from layout "sevens" (TableLayout.sevens, table.ts sevens). Version 2 adds `trump`: a suit that leads
 * the way, so a card of another suit waits until the trump card of its rank is down, and `score.values`, points by rank for the
 * cards left in hand.
 */

/** `first`: the card that must be played first (whoever holds it leads), or "any". */
@Serializable
data class SevensStart(val rank: String = "7", val first: JsonElement? = null) {
    val any: Boolean get() = (first as? JsonPrimitive)?.takeIf { it.isString }?.content == "any"
    val firstCard: Selector? get() = when (val f = first) {
        null -> Selector(suit = listOf("D"), rank = listOf(rank))
        is JsonObject -> PackReader.json.decodeFromJsonElement(Selector.serializer(), f)
        else -> null
    }
}

@Serializable
data class SevensPass(@SerialName("when") val time: String = "stuck", val chips: Int = 1)

@Serializable
data class SevensScore(val kind: String = "chips", val chips: Int = 20, val perCard: Int = 1, val goal: Int? = null, val rounds: Int? = null,
    /** sevens@2, cards-left: what a card left in hand costs, by rank id; a rank not listed costs its number (ace 1, jack 11). Null: a point a card. */
    val values: Map<String, Int>? = null) {
    val multi get() = kind == "chips" || goal != null || rounds != null
}

@Serializable
data class SevensParts(
    val start: SevensStart = SevensStart(),
    val pass: SevensPass = SevensPass(),
    val score: SevensScore = SevensScore(),
    /** sevens@2: the suit ("S", "H", "D" or "C") whose row the other rows can't get ahead of. */
    val trump: String? = null,
) {
    /** The card that must be played first: the one named, else the trump suit's, else the diamond. Null for "any". */
    val firstCard: Selector? get() = if (trump != null && start.first == null) Selector(suit = listOf(trump), rank = listOf(start.rank)) else start.firstCard
}

object Sevens {
    const val TEMPLATE = "sevens@1"
    const val FEATURE = "rules:sevens@1"
    /** Format 1.6: version 1, a trump suit, and points by rank. */
    const val TEMPLATE2 = "sevens@2"
    const val FEATURE2 = "rules:sevens@2"
    val templates = setOf(TEMPLATE, TEMPLATE2)
    /** The rows, top to bottom: the suits alternate in color. */
    val rowSuits = listOf(Suit.SPADES, Suit.HEARTS, Suit.CLUBS, Suit.DIAMONDS)
    fun rowId(s: Suit) = "row:${s.name.first()}"

    fun parts(o: JsonObject?): SevensParts = PackReader.json.decodeFromJsonElement(SevensParts.serializer(), o ?: JsonObject(emptyMap()))

    fun problems(p: SevensParts, players: IntRange, template: String = TEMPLATE): List<String> = buildList {
        if (players.first < 2 || players.last > 8) add("players: a $template game is for 2 to 8 players.")
        if (p.trump != null) {
            if (template == TEMPLATE) add("parts.trump needs the template $TEMPLATE2.")
            if (p.trump !in Tricks.suits) add("parts.trump: \"${p.trump}\" isn't a suit (S, H, D or C).")
            // Another suit's card couldn't be played first, and the dealer's left may not hold the trump card.
            val first = try { p.firstCard } catch (e: Exception) { null }
            if (p.start.any || first?.suit != listOf(p.trump)) add("parts.start.first must be the trump suit's card (or left out) when there is a trump.")
        }
        if (p.start.rank !in Tricks.ranks) add("parts.start.rank must be a rank (A, 2 to 10, J, Q, K).")
        val f = p.start.first
        if (f != null && !p.start.any) {
            val sel = try { p.start.firstCard } catch (e: Exception) { null }
            if (sel == null || sel.suit?.size != 1 || sel.rank?.size != 1 || sel.card != null || sel.joker != null) add("parts.start.first must be \"any\" or one card, such as {\"suit\": \"D\", \"rank\": \"${p.start.rank}\"}.")
            else {
                if (sel.suit[0] !in Tricks.suits) add("parts.start.first: \"${sel.suit[0]}\" isn't a suit (S, H, D or C).")
                if (sel.rank[0] != p.start.rank) add("parts.start.first must be a card of the starting rank, ${p.start.rank}.")
            }
        }
        if (p.pass.time !in listOf("stuck", "any")) add("parts.pass.when must be \"stuck\" or \"any\".")
        if (p.pass.chips !in 0..10) add("parts.pass.chips must be 0 to 10.")
        val s = p.score
        s.values?.let { v ->
            if (template == TEMPLATE) add("parts.score.values needs the template $TEMPLATE2.")
            if (s.kind != "cards-left") add("parts.score.values is for \"cards-left\" scoring.")
            for ((r, n) in v) {
                if (r !in Tricks.ranks) add("parts.score.values: \"$r\" isn't a rank (A, 2 to 10, J, Q, K).")
                if (n !in 0..1000) add("parts.score.values: $r must be 0 to 1000 points.")
            }
        }
        when (s.kind) {
            "chips" -> {
                if (s.chips !in 1..1000) add("parts.score.chips must be 1 to 1000.")
                if (s.perCard !in 0..10) add("parts.score.perCard must be 0 to 10.")
                if (s.goal != null || s.rounds != null) add("parts.score \"chips\" ends when someone runs out of chips: no goal or rounds.")
            }
            "cards-left" -> {
                if (s.goal != null && s.rounds != null) add("parts.score: give goal or rounds, not both.")
                s.goal?.let { if (it !in 1..10000) add("parts.score.goal must be 1 to 10000.") }
                s.rounds?.let { if (it !in 1..50) add("parts.score.rounds must be 1 to 50.") }
            }
            else -> add("parts.score.kind must be \"chips\" or \"cards-left\".")
        }
    }

    /** What [c] costs when it's left in someone's hand. */
    fun cost(s: SevensScore, c: Card): Int = s.values?.let { it[c.rank.label] ?: c.rank.value } ?: 1

    /** The costs in words: "an ace is 1, number cards count their number, and J, Q and K are 10". */
    private fun costs(s: SevensScore): String {
        val v = s.values ?: return "a point for every card"
        fun of(id: String) = v[id] ?: Rank.standard.first { it.label == id }.value
        val pips = (2..10).map { it.toString() }
        val faces = listOf("J", "Q", "K")
        val odd = pips.filter { of(it) != it.toInt() }
        return "an ace is ${of("A")}, number cards count their number" + (if (odd.isEmpty()) "" else " (" + odd.joinToString { "$it is ${of(it)}" } + ")") +
            if (faces.map(::of).distinct().size == 1) ", and J, Q and K are ${of("K")} each" else ", " + faces.joinToString { "$it is ${of(it)}" }
    }

    private fun rankName(id: String) = when (id) { "A" -> "ace"; "J" -> "jack"; "Q" -> "queen"; "K" -> "king"; else -> id }

    fun guide(p: SevensParts): List<GuideSection> = buildList {
        val r = rankName(p.start.rank)
        val rs = "${r}s"
        add(GuideSection("Goal", "Be the first to play all your cards."))
        add(GuideSection("The deal", "All the cards are dealt out; some players may get one more than others."))
        add(GuideSection("The rows", "The $rs start four rows, one for each suit. Cards go next to them in order: up to the king on one side, down to the ace on the other. A row can only grow at its ends."))
        add(GuideSection("Who starts", if (p.start.any) "The player left of the dealer starts a row with any $r."
            else "Whoever holds ${p.firstCard?.let { Beating.selName(it) } ?: "the first card"} plays it first."))
        p.trump?.let { t ->
            val clubs = GameRules.suitName(Suit.standard.first { it.name.first().toString() == t })
            add(GuideSection("Trumps", "The $clubs row leads the way. A card of any other suit has to wait until the card of its rank is down in $clubs: no 9 of another suit before the 9 of $clubs, and no 5 before the 5 of $clubs."))
        }
        val chips = p.score.kind == "chips" && p.pass.chips > 0
        add(GuideSection("Your turn", "Play one card: a $r to start a new row, or a card next to the end of a row of its suit. " +
            (if (p.pass.time == "stuck") "If you can, you must; " else "You may pass instead; ") +
            "if you can't, pass" + (if (chips) " and pay ${p.pass.chips} chip${if (p.pass.chips == 1) "" else "s"} into the pot." else ".")))
        val s = p.score
        add(GuideSection("Winning", when {
            s.kind == "chips" -> "Everyone starts with ${s.chips} chips. The first out takes the pot" +
                (if (s.perCard > 0) ", plus ${if (s.perCard == 1) "a chip" else "${s.perCard} chips"} from each player for every card they still hold." else ".") +
                " The game ends when someone runs out of chips, and the most chips wins."
            s.values != null -> "When someone goes out, everyone else adds up the cards they hold: ${costs(s)}. " + when {
                s.goal != null -> "When someone reaches ${s.goal}, the game is over and the lowest total wins."
                s.rounds != null -> "After ${s.rounds} rounds, the lowest total wins."
                else -> "One round; the first out wins."
            }
            s.goal != null -> "When someone goes out, everyone else counts the cards they hold. When someone reaches ${s.goal}, the lowest total wins."
            s.rounds != null -> "When someone goes out, everyone else counts the cards they hold. After ${s.rounds} rounds, the lowest total wins."
            else -> "The first out wins."
        }))
    }
}

/**
 * A pack game on `sevens@1` or `sevens@2`.
 *
 * Zones: a hand each and "row:S", "row:H", "row:C", "row:D" (each row's cards in rank order, ace first). vars:
 * "layout" = "sevens", "start" (the starting rank's number), "phase" = "play" | "scored", "lead" = the card that must
 * be played first, "pot", "round", "dealer", "last", "passed" = who passed last, "total:<id>" unused (scores hold the
 * chips or totals).
 */
class PackSevensGame(
    override val id: String,
    override val name: String,
    val parts: SevensParts,
    override val players: IntRange = 3..8,
    override val blurb: String = "Build the suits out from the sevens.",
    extraGuide: List<GuideSection> = emptyList(),
    madeBy: GuideSection? = null,
) : Game {
    constructor(pack: Pack) : this(
        pack.gameId, pack.name(), Sevens.parts(pack.game!!.parts),
        pack.manifest.players?.let { it.min..it.max } ?: 3..8,
        pack.manifest.summary?.get(pack.lang, pack.lang) ?: "Build the suits out from the sevens.",
        listOfNotNull((pack.rules[pack.lang] ?: pack.rules.values.firstOrNull())?.let { GuideSection("Rules", it, markdown = true) }),
        pack.manifest.let { m -> GuideSection("Made by", "${m.author.name}. ${m.license}." + (m.versionName?.let { " Version $it." } ?: "")) },
    )

    private val score = parts.score
    override val group = Games.FAMILY
    override val computers = true
    override val fillTo = 4.coerceIn(players.first, players.last)
    override val scoreLabel = when { score.kind == "chips" -> "chips"; score.multi || score.values != null -> "points"; else -> "cards" }
    override val guide: List<GuideSection> = extraGuide + Sevens.guide(parts) + listOfNotNull(madeBy)
    private val startRank: Int = Rank.standard.first { it.label == parts.start.rank }.value
    private val trump: Suit? = parts.trump?.let { t -> Suit.standard.first { it.name.first().toString() == t } }

    companion object {
        const val PHASE = "phase"
        const val LEAD = "lead"
        const val POT = "pot"
        const val ROUND = "round"
        const val DEALER = "dealer"
        const val LAST = "last"
    }

    // ------------------------------------------------------------------ reading the table

    private fun row(s: GameState, suit: Suit) = s.zone(Sevens.rowId(suit))?.cards.orEmpty().map { s.card(it.id).rank.value }
    fun hand(s: GameState, p: String) = s.handOf(p)?.cards.orEmpty().map { s.card(it.id) }
    private fun pot(s: GameState) = s.vars[POT]?.toIntOrNull() ?: 0

    fun fits(s: GameState, c: Card): Boolean {
        val suit = c.suit ?: return false
        s.vars[LEAD]?.toIntOrNull()?.let { return it == c.id }
        return !waits(s, c) && next(s, c, suit)
    }

    /** With a trump suit: whether the trump card of [c]'s rank is still to come, which holds [c] back. */
    private fun waits(s: GameState, c: Card) = trump != null && c.suit != trump && c.rank.value !in row(s, trump)

    /** Whether [c] starts its row or goes on one of its ends. */
    private fun next(s: GameState, c: Card, suit: Suit): Boolean {
        val r = row(s, suit)
        if (r.isEmpty()) return c.rank.value == startRank
        return c.rank.value == r.min() - 1 || c.rank.value == r.max() + 1
    }

    fun playable(s: GameState, p: String) = hand(s, p).filter { fits(s, it) }

    // ------------------------------------------------------------------ setting up

    override fun setup(seed: Long, players: List<Player>): GameState {
        val totals = players.associate { it.id to if (score.kind == "chips") score.chips else 0 }
        val base = GameState(0, seed, seed, Decks.standard().associateBy { it.id }, emptyList(), players, game = id,
            vars = mapOf("layout" to "sevens", "start" to startRank.toString(), ROUND to "1", DEALER to (players.lastOrNull()?.id ?: "")),
            scores = if (score.multi) totals else emptyMap())
        return deal(base, seed)
    }

    /** A fresh round: every card dealt out from the dealer's left; the holder of the first card (or the dealer's left) starts. */
    private fun deal(s0: GameState, seed: Long): GameState {
        val rng = SeededRandom(seed)
        val deck = Decks.standard().shuffledWith(rng)
        val ps = s0.players
        val from = (ps.indexOfFirst { it.id == s0.vars[DEALER] } + 1).mod(maxOf(1, ps.size))
        val hands = ps.associate { it.id to mutableListOf<Placed>() }
        deck.forEachIndexed { i, c -> if (ps.isNotEmpty()) hands.getValue(ps[(from + i) % ps.size].id) += Placed(c.id, false) }
        val zones = ps.map { Zone(GameState.handId(it.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = it.id, cards = hands.getValue(it.id)) } +
            Sevens.rowSuits.map { Zone(Sevens.rowId(it), ZoneKind.TABLE, Visibility.PUBLIC, ZoneLayout.SPREAD) }
        var s = s0.copy(zones = zones, rng = rng.state, over = false, winners = emptyList()).withVar(PHASE, "play").withVar(POT, "0").withVar("passed", null)
        val leadCard = parts.firstCard?.takeIf { !parts.start.any }?.let { sel -> deck.firstOrNull { Tricks.matches(sel, it) } }
        val starter = leadCard?.let { c -> s.zoneOf(c.id)?.owner } ?: ps.getOrNull(from)?.id
        s = s.copy(turn = starter).withVar(LEAD, leadCard?.id?.toString())
        return s.withVar(LAST, leadCard?.let { "${name(s, starter)} has ${cardName(it)} and starts." })
    }

    // ------------------------------------------------------------------ rules

    /** A card dropped anywhere in the middle goes to its own suit's row, at the end it fits. */
    override fun prepare(state: GameState, action: Action): Pair<GameState, Action> {
        if (action !is Action.Move || action.cards.size != 1) return state to action
        if (!action.to.startsWith("row:") && action.to != GameState.TABLE && action.to != GameState.DISCARD) return state to action
        val c = state.cards[action.cards[0]] ?: return state to action
        val suit = c.suit ?: return state to action
        val r = row(state, suit)
        val index = if (r.isNotEmpty() && c.rank.value < r.min()) 0 else r.size
        return state to action.copy(to = Sevens.rowId(suit), index = index)
    }

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        val p = action.by
        if (state.players.none { it.id == p }) return GameRules.notInThisGame
        if (state.vars[PHASE] == "scored") return if (action is Action.Choose && action.choice == "next") null else Reason("round_over", "The round is over. Tap Next round.")
        if (p != state.turn) return GameRules.notYourTurn
        return when (action) {
            is Action.Move -> {
                val id = action.cards.singleOrNull() ?: return Reason("one", "Play one card at a time.")
                if (state.zoneOf(id)?.id != GameState.handId(p)) return Reason("not_yours", "Play a card from your hand.")
                val c = state.card(id)
                if (!action.to.startsWith("row:")) return Reason("row", "Play it onto the rows in the middle.")
                state.vars[LEAD]?.toIntOrNull()?.let { if (it != id) return Reason("lead", "Play ${cardName(state.card(it))} first.") }
                if (!fits(state, c)) return Reason("no_fit", why(state, c))
                null
            }
            is Action.Choose -> when {
                action.choice != "pass" -> GameRules.notInThisGame
                parts.pass.time == "stuck" && playable(state, p).isNotEmpty() -> Reason("can_play", "You have a card that fits, so you must play it.")
                else -> null
            }
            else -> GameRules.notInThisGame
        }
    }

    private fun why(s: GameState, c: Card): String {
        val r = row(s, c.suit!!)
        val suit = GameRules.suitName(c.suit)
        if (next(s, c, c.suit) && waits(s, c)) return "${cardName(c)} waits for the ${label(c.rank.value)} of ${GameRules.suitName(trump!!)}."
        return if (r.isEmpty()) "The ${suit} row hasn't started: it needs its ${parts.start.rank} first."
            else "That doesn't fit: the $suit row runs ${label(r.min())} to ${label(r.max())}, so it takes ${listOfNotNull(if (r.min() > 1) label(r.min() - 1) else null, if (r.max() < 13) label(r.max() + 1) else null).joinToString(" or ").ifEmpty { "nothing more" }}."
    }

    private fun label(v: Int) = Rank.standard.first { it.value == v }.label

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> {
        if (action.choice == "next") return nextRound(state) to Summary("next", action.by)
        val p = action.by
        var s = state
        val chips = if (score.kind == "chips") minOf(parts.pass.chips, s.scores[p] ?: 0) else 0
        if (chips > 0) s = s.copy(scores = s.scores + (p to (s.scores[p] ?: 0) - chips)).withVar(POT, (pot(s) + chips).toString())
        s = s.withVar(LAST, "${name(s, p)} passed${if (chips > 0) " and paid $chips" else ""}.").withVar("passed", p)
        // Nobody can play at all (only after someone left with cards the rows need): fewest cards wins the round.
        if (s.players.none { playable(s, it.id).isNotEmpty() }) return roundOver(s, s.players.minBy { hand(s, it.id).size }.id) to Summary("pass", p)
        return s.copy(turn = s.nextPlayer(p)) to Summary("pass", p)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        if (action is Action.Leave) {
            var s = state
            if (s.over) return s
            if (s.players.size < 2) return s.copy(over = true, turn = null, winners = s.players.map { it.id })
            s.vars[LEAD]?.toIntOrNull()?.let { if (s.zoneOf(it) == null) s = s.withVar(LEAD, null) }
            if (s.players.none { it.id == s.turn }) s = s.copy(turn = s.players.first().id)
            return s
        }
        if (action !is Action.Move || state.vars[PHASE] != "play") return state
        val p = action.by
        val c = state.card(action.cards[0])
        var s = state.withVar(LEAD, null).withVar("passed", null).withVar(LAST, "${name(state, p)} played ${cardName(c)}.")
        if (s.handOf(p)!!.cards.isEmpty()) return roundOver(s, p)
        return s.copy(turn = s.nextPlayer(p))
    }

    private fun roundOver(s0: GameState, winner: String): GameState {
        var s = s0
        val left = s.players.associate { it.id to hand(s, it.id).size }
        if (score.kind == "chips") {
            val scores = s.scores.toMutableMap()
            var won = pot(s)
            for (p in s.players) if (p.id != winner) {
                val pay = minOf(score.perCard * (left[p.id] ?: 0), scores[p.id] ?: 0)
                scores[p.id] = (scores[p.id] ?: 0) - pay
                won += pay
            }
            scores[winner] = (scores[winner] ?: 0) + won
            s = s.copy(scores = scores, turn = null).withVar(POT, "0").withVar(LAST, "${name(s, winner)} went out and takes $won chips.")
            if (scores.values.any { it <= 0 }) {
                val best = scores.values.max()
                return s.copy(over = true, winners = scores.filterValues { it == best }.keys.toList())
            }
            return s.withVar(PHASE, "scored")
        }
        val cost = s.players.associate { it.id to hand(s, it.id).sumOf { c -> Sevens.cost(score, c) } }
        if (!score.multi) return s.copy(over = true, turn = null, winners = listOf(winner), scores = cost).withVar(LAST, "${name(s, winner)} went out.")
        val totals = s.players.associate { it.id to (s.scores[it.id] ?: 0) + cost.getValue(it.id) }
        val round = s.vars[ROUND]?.toIntOrNull() ?: 1
        s = s.copy(scores = totals, turn = null).withVar(LAST, "${name(s, winner)} went out. Cards left count against you.")
        val done = score.goal?.let { g -> totals.values.any { it >= g } } ?: (round >= (score.rounds ?: 1))
        if (done) {
            val best = totals.values.min()
            return s.copy(over = true, winners = totals.filterValues { it == best }.keys.toList())
        }
        return s.withVar(PHASE, "scored")
    }

    private fun nextRound(state: GameState): GameState {
        val round = (state.vars[ROUND]?.toIntOrNull() ?: 1) + 1
        val dealer = state.nextPlayer(state.vars[DEALER]) ?: state.players.first().id
        val seed = SeededRandom(state.rng xor (round.toLong() * 0x9E3779B97F4A7C15uL.toLong())).nextLong()
        return deal(state.withVar(ROUND, round.toString()).withVar(DEALER, dealer), seed)
    }

    // ------------------------------------------------------------------ options, computer players, hints

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.players.none { it.id == player }) return emptyList()
        if (state.vars[PHASE] == "scored") return listOf(Option("Next round", Action.Choose(player, "next"), primary = true))
        if (state.turn != player) return emptyList()
        val ok = playable(state, player)
        val best = pick(state, player)
        val plays = hand(state, player).map { c ->
            val fits = c in ok
            Option("Play", Action.Move(player, listOf(c.id), Sevens.rowId(c.suit!!)), fits, if (fits) null else why(state, c), listOf(c.id), primary = fits)
        }
        val mayPass = parts.pass.time == "any" || ok.isEmpty()
        val cost = if (score.kind == "chips" && parts.pass.chips > 0) " (pay ${parts.pass.chips})" else ""
        return plays + Option("Pass$cost", Action.Choose(player, "pass"), mayPass, if (mayPass) null else "You have a card that fits, so you must play it.", primary = best == null)
    }

    /**
     * The card a sensible player plays: the one that opens the way to most of their own cards, holding back starting
     * cards and cards next to them that would only help the others. Null when nothing fits.
     */
    fun pick(s: GameState, p: String): Card? {
        val ok = playable(s, p)
        if (ok.isEmpty()) return null
        val mine = hand(s, p)
        fun worth(c: Card): Int {
            val suit = c.suit!!
            val v = c.rank.value
            val same = mine.filter { it.suit == suit && it.id != c.id }.map { it.rank.value }
            val up = same.count { it > v && v >= startRank }
            val down = same.count { it < v && v <= startRank }
            // What this card unlocks for you, and how far toward the end of its row it is (ends are worth shedding).
            // A trump also lets your own cards of its rank go.
            val gain = (if (v == startRank) same.size else up + down) + if (suit == trump) mine.count { it.suit != trump && it.rank == c.rank } else 0
            val far = kotlin.math.abs(v - startRank)
            // Points by rank: the dear cards first, when the choice is otherwise even.
            val dear = if (score.values != null) Sevens.cost(score, c) / 3 else 0
            return gain * 10 + far + dear + if (gain == 0 && (v == startRank || far == 1)) -15 else 0
        }
        return ok.maxBy { worth(it) }
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.over || state.vars[PHASE] == "scored" || state.turn != player) return null
        val c = pick(state, player) ?: return Action.Choose(player, "pass")
        return Action.Move(player, listOf(c.id), Sevens.rowId(c.suit!!))
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.vars[PHASE] == "scored") return Hint("Tap Next round when everyone's ready.")
        if (state.turn != player) return null
        state.vars[LEAD]?.toIntOrNull()?.let { return Hint("You hold ${cardName(state.card(it))}: play it to start.", listOf(it)) }
        val c = pick(state, player) ?: return Hint("Nothing fits. Pass.")
        val r = row(state, c.suit!!)
        val where = if (r.isEmpty()) "starts the ${GameRules.suitName(c.suit)} row" else "goes on the ${label(if (c.rank.value < r.min()) r.min() else r.max())}${GameRules.suitSymbol(c.suit)}"
        val more = playable(state, player).size > 1
        return Hint("${cardName(c)} $where${if (more) ", and opens the way for more of your cards" else ""}.", listOf(c.id))
    }

    override fun status(state: GameState, viewer: String?): String {
        val last = state.vars[LAST]?.let { "$it " }.orEmpty()
        if (state.over) return last + if (viewer in state.winners) "You win!" else "${state.winners.joinToString(" and ") { name(state, it) }} ${if (state.winners.size > 1) "win" else "wins"}!"
        if (state.vars[PHASE] == "scored") return "${last}Round ${state.vars[ROUND]} is over. Tap Next round."
        val pot = if (score.kind == "chips") " Pot: ${pot(state)}." else ""
        val turn = state.turn
        if (turn != viewer) return "$last${name(state, turn)}'s turn.$pot"
        state.vars[LEAD]?.toIntOrNull()?.let { return "${last}Your turn: play ${cardName(state.card(it))}." }
        return if (viewer != null && playable(state, viewer).isEmpty()) "${last}Nothing fits: pass.$pot" else "${last}Your turn: play a card next to a row, or a ${parts.start.rank} to start one.${trump?.let { " ${GameRules.suitName(it).replaceFirstChar { c -> c.uppercase() }} lead the way." }.orEmpty()}$pot"
    }

    /** Who passed last, beside their card count (a badge takes the count's place on the seat's label). */
    override fun badges(state: GameState): Map<String, String> =
        state.vars["passed"]?.takeIf { !state.over && state.vars[PHASE] == "play" }?.let { mapOf(it to "${hand(state, it).size} · passed") }.orEmpty()
}
