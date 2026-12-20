// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Card
import io.github.amruthwo.justcards.core.Decks
import io.github.amruthwo.justcards.core.GameRules
import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.GuideSection
import io.github.amruthwo.justcards.core.Hint
import io.github.amruthwo.justcards.core.Option
import io.github.amruthwo.justcards.core.Placed
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.Reason
import io.github.amruthwo.justcards.core.SeededRandom
import io.github.amruthwo.justcards.core.Solitaire
import io.github.amruthwo.justcards.core.Summary
import io.github.amruthwo.justcards.core.Visibility
import io.github.amruthwo.justcards.core.Zone
import io.github.amruthwo.justcards.core.ZoneKind
import io.github.amruthwo.justcards.core.ZoneLayout
import io.github.amruthwo.justcards.core.shuffledWith
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/*
 * The pairs solitaire template, `pairs@1` (docs/jcdx-format.md section 13.11): cards come off in pairs that add up to
 * a number. Version 1 has one layout, the pyramid, drawn by both clients from view vars (layout "pyramid").
 */

/** `passes`: times through the stock, a number or "unlimited". */
@Serializable
data class PairsStock(val passes: JsonElement? = null) {
    val passLimit: Int? get() = when (val p = passes) { null -> 3; is JsonPrimitive -> if (p.isString) null else p.intOrNull; else -> null }
}

@Serializable
data class PairsParts(val layout: String = "pyramid", val sum: Int = 13, val stock: PairsStock = PairsStock(), val win: String = "pyramid")

object Pairs {
    const val TEMPLATE = "pairs@1"
    const val FEATURE = "rules:pairs@1"
    const val ROWS = 7
    const val SIZE = ROWS * (ROWS + 1) / 2

    fun parts(o: JsonObject?): PairsParts = PackReader.json.decodeFromJsonElement(PairsParts.serializer(), o ?: JsonObject(emptyMap()))

    fun problems(p: PairsParts): List<String> = buildList {
        if (p.layout != "pyramid") add("parts.layout must be \"pyramid\" in $TEMPLATE.")
        if (p.sum !in 2..26) add("parts.sum must be 2 to 26.")
        val w = p.stock.passes
        if (w != null && !(w is JsonPrimitive && ((w.isString && w.content == "unlimited") || (!w.isString && (w.intOrNull ?: 0) in 1..10))))
            add("parts.stock.passes must be 1 to 10 or \"unlimited\".")
        if (p.win != "pyramid" && p.win != "all") add("parts.win must be \"pyramid\" or \"all\".")
    }

    fun guide(p: PairsParts): List<GuideSection> = buildList {
        add(GuideSection("Goal", if (p.win == "all") "Clear every card: the pyramid, the stock and the waste." else "Clear the pyramid."))
        add(GuideSection("The deal", "28 cards are dealt face up in a pyramid of seven rows, each row overlapping the one above. The other 24 make the stock."))
        val alone = (1..13).filter { it == p.sum }
        add(GuideSection("Pairs", "Remove two free cards that add up to ${p.sum}: ace 1, jack 11, queen 12, king 13." +
            (if (alone.isNotEmpty()) " A card worth ${p.sum} on its own${if (p.sum == 13) " (a king)" else ""} comes off by itself." else "") +
            " A card is free when no card below covers it. The top cards of the stock and the waste are free too."))
        add(GuideSection("The stock", "Tap the stock to turn its card onto the waste." + when (val n = p.stock.passLimit) {
            null -> " When it runs out, tap again to turn the waste back over, as often as you like."
            1 -> " You go through the stock once."
            else -> " You may go through the stock $n times."
        }))
        add(GuideSection("Playing", "Tap a card worth ${p.sum} to remove it. Otherwise tap one card, then its partner, or drag one onto the other. To pair the stock's top card, tap its partner first."))
    }
}

/** A pack's pairs solitaire on `pairs@1`: the pyramid. */
class PackPairsGame(
    override val id: String,
    override val name: String,
    val parts: PairsParts,
    override val blurb: String = "Pairs that add up to 13 come off the pyramid.",
    extraGuide: List<GuideSection> = emptyList(),
    madeBy: GuideSection? = null,
) : Solitaire {
    constructor(pack: Pack) : this(
        pack.gameId, pack.name(), Pairs.parts(pack.game!!.parts),
        pack.manifest.summary?.get(pack.lang, pack.lang) ?: "Pairs that add up to 13 come off the pyramid.",
        listOfNotNull((pack.rules[pack.lang] ?: pack.rules.values.firstOrNull())?.let { GuideSection("Rules", it, markdown = true) }),
        pack.manifest.let { m -> GuideSection("Made by", "${m.author.name}. ${m.license}." + (m.versionName?.let { " Version $it." } ?: "")) },
    )

    override val players = 1..1
    override val scoreLabel = "cleared"
    override val guide: List<GuideSection> = extraGuide + Pairs.guide(parts) + listOfNotNull(madeBy)
    override val layout = "pyramid"
    override val columns = emptyList<String>()
    override val foundations = listOf(OUT)
    override val topRow = mapOf(GameState.DECK to 0, GameState.DISCARD to 1, OUT to 6)

    override fun stockTap(s: GameState, player: String): Action = Action.Choose(player, "turn")

    /** The pyramid's cards by place, row by row from the top (row r has r + 1 places), as dealt. */
    fun grid(s: GameState): List<Int> = s.vars[GRID]?.split(",")?.mapNotNull { it.toIntOrNull() }.orEmpty()

    private fun value(c: Card) = c.rank.value
    private fun alone(c: Card) = value(c) == parts.sum

    /** Pyramid cards that no card below covers, then the top cards of the stock and the waste. */
    fun free(s: GameState): List<Int> {
        val left = s.zone(PYRAMID)!!.cards.map { it.id }.toSet()
        val g = grid(s)
        val out = mutableListOf<Int>()
        var i = 0
        for (r in 0 until Pairs.ROWS) for (k in 0..r) {
            val id = g.getOrNull(i) ?: return out
            if (id in left && (r == Pairs.ROWS - 1 || (g[i + r + 1] !in left && g[i + r + 2] !in left))) out += id
            i++
        }
        s.zone(GameState.DECK)!!.cards.lastOrNull()?.takeIf { it.up }?.let { out += it.id }
        s.zone(GameState.DISCARD)!!.cards.lastOrNull()?.let { out += it.id }
        return out
    }

    override fun partners(s: GameState, card: Int): List<Int> {
        val f = free(s)
        if (card !in f) return emptyList()
        val v = value(s.card(card))
        return f.filter { it != card && value(s.card(it)) + v == parts.sum }
    }

    override fun canLift(s: GameState, card: Int) = card in free(s)

    override fun autoTarget(s: GameState, card: Int): Action.Move? {
        val p = s.turn ?: return null
        return if (card in free(s) && alone(s.card(card))) Action.Move(p, listOf(card), OUT) else null
    }

    override fun pairMove(s: GameState, a: Int, b: Int): Action.Move? {
        val p = s.turn ?: return null
        return if (b in partners(s, a)) Action.Move(p, listOf(a, b), OUT) else null
    }

    override fun setup(seed: Long, players: List<Player>): GameState {
        val rng = SeededRandom(seed)
        val deck = Decks.standard()
        val order = deck.shuffledWith(rng).map { it.id }.toMutableList()
        val pyramid = (0 until Pairs.SIZE).map { order.removeAt(order.lastIndex) }
        val stock = order.mapIndexed { i, id -> Placed(id, i == order.lastIndex) }
        val zones = listOf(
            Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = stock),
            Zone(GameState.DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK),
            Zone(OUT, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.STACK),
            Zone(PYRAMID, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD, cards = pyramid.map { Placed(it, true) }),
        ) + players.map { Zone(GameState.handId(it.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = it.id) }
        return GameState(0, seed, rng.state, deck.associateBy { it.id }, zones, players, game = id, turn = players.firstOrNull()?.id,
            scores = players.associate { it.id to 0 }, vars = mapOf(GRID to pyramid.joinToString(",")))
    }

    private fun pass(s: GameState) = s.vars[PASS]?.toIntOrNull() ?: 1
    private fun passesLeft(s: GameState) = parts.stock.passLimit?.let { pass(s) < it } ?: true
    private fun pyramidLeft(s: GameState) = s.zone(PYRAMID)!!.cards.size
    private fun allLeft(s: GameState) = pyramidLeft(s) + s.zone(GameState.DECK)!!.cards.size + s.zone(GameState.DISCARD)!!.cards.size
    private fun won(s: GameState) = if (parts.win == "all") allLeft(s) == 0 else pyramidLeft(s) == 0

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (state.players.isNotEmpty() && action.by != state.turn) return Reason("solo", "This is ${GameRules.name(state, state.turn)}'s solitaire game.")
        return when (action) {
            is Action.Move -> {
                val f = free(state)
                val cards = action.cards.map { state.card(it) }
                when {
                    action.to != OUT -> Reason("where", "Cards come off in pairs: tap one card, then its partner.")
                    action.cards.size > 2 -> Reason("two", "Take two cards at a time.")
                    action.cards.any { it !in f } -> Reason("covered", if (action.cards.any { state.zoneOf(it)?.id == PYRAMID }) "That card is covered: free the cards below it first." else "Only the top card of the stock or the waste is free.")
                    cards.size == 1 && !alone(cards[0]) -> Reason("pair", "${cardName(cards[0])} needs a partner: together they must add up to ${parts.sum}.")
                    cards.size == 2 && cards.sumOf { value(it) } != parts.sum -> Reason("sum", "${cardName(cards[0])} and ${cardName(cards[1])} add up to ${cards.sumOf { value(it) }}, not ${parts.sum}.")
                    else -> null
                }
            }
            is Action.Draw, is Action.Flip -> Reason("stock", "Tap the stock to turn a card over.")
            is Action.Choose -> if (action.choice == "turn") turnProblem(state) else GameRules.notInThisGame
            else -> GameRules.notInThisGame
        }
    }

    private fun turnProblem(s: GameState): Reason? {
        val stock = s.zone(GameState.DECK)!!.cards
        val waste = s.zone(GameState.DISCARD)!!.cards
        return when {
            stock.isEmpty() && waste.isEmpty() -> Reason("empty", "The stock and the waste are both empty.")
            stock.isEmpty() && !passesLeft(s) -> Reason("passes", "No more passes through the stock.")
            else -> null
        }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> {
        val stock = state.zone(GameState.DECK)!!
        val waste = state.zone(GameState.DISCARD)!!
        if (stock.cards.isEmpty()) {
            val back = waste.cards.reversed().map { it.copy(up = false) }
            return state.withZone(stock.copy(cards = back)).withZone(waste.copy(cards = emptyList())).withVar(PASS, (pass(state) + 1).toString()) to
                Summary("move", action.by, waste.id, stock.id, back.map { it.id })
        }
        val top = stock.cards.last()
        return state.withZone(stock.copy(cards = stock.cards.dropLast(1))).withZone(waste.copy(cards = waste.cards + top.copy(up = true))) to
            Summary("draw", action.by, stock.id, waste.id, listOf(top.id))
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        var s = state
        // The stock's top card always lies face up.
        val stock = s.zone(GameState.DECK)!!
        if (stock.cards.isNotEmpty() && !stock.cards.last().up) s = s.withZone(stock.copy(cards = stock.cards.dropLast(1) + stock.cards.last().copy(up = true)))
        val p = s.players.firstOrNull()?.id
        s = s.copy(scores = if (p != null) mapOf(p to s.zone(OUT)!!.cards.size) else emptyMap(), turn = p)
        if (won(s)) s = s.copy(over = true, winners = listOfNotNull(p), turn = null)
        else if (stuck(s)) s = s.copy(over = true, winners = emptyList(), turn = null)
        return s
    }

    /** A move that can be made now: a card alone, or a pair, among the free cards. */
    private fun moveNow(s: GameState): List<Int>? {
        val f = free(s)
        f.firstOrNull { alone(s.card(it)) }?.let { return listOf(it) }
        for (a in f) partners(s, a).firstOrNull()?.let { return listOf(a, it) }
        return null
    }

    /**
     * True when nothing can ever come off again: no move now, and no card the stock can still bring up (all of it
     * while the stock can be turned) comes off alone, pairs with a free pyramid card, or pairs with another such card.
     */
    fun stuck(s: GameState): Boolean {
        if (moveNow(s) != null) return false
        if (turnProblem(s) != null) return true
        val stock = s.zone(GameState.DECK)!!.cards
        val waste = s.zone(GameState.DISCARD)!!.cards
        val pool = (stock + if (passesLeft(s)) waste else listOfNotNull(waste.lastOrNull())).map { s.card(it.id) }
        val left = s.zone(PYRAMID)!!.cards.map { it.id }.toSet()
        val pyramidFree = free(s).filter { it in left }.map { value(s.card(it)) }
        if (pool.any { c -> alone(c) || pyramidFree.any { it + value(c) == parts.sum } }) return false
        val values = pool.map { value(it) }
        return values.indices.none { i -> values.indices.any { j -> j != i && values[i] + values[j] == parts.sum } }
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.turn != player) return emptyList()
        val stockEmpty = state.zone(GameState.DECK)!!.cards.isEmpty()
        val problem = turnProblem(state)
        val limit = parts.stock.passLimit
        val label = if (!stockEmpty) "Turn a card" else if (limit != null && passesLeft(state)) "Turn the waste over (${limit - pass(state)} left)" else "Turn the waste over"
        return listOf(Option(label, Action.Choose(player, "turn"), problem == null, problem?.let { if (it.code == "empty") "Nothing left to turn." else it.message }))
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over) return null
        moveNow(state)?.let { m ->
            val c = m.map { state.card(it) }
            return if (m.size == 1) Hint("${cardName(c[0])} comes off on its own.", m) else Hint("${cardName(c[0])} and ${cardName(c[1])} add up to ${parts.sum}.", m)
        }
        val stockEmpty = state.zone(GameState.DECK)!!.cards.isEmpty()
        return when {
            !stockEmpty -> Hint("No pairs showing. Turn a card from the stock.")
            turnProblem(state) == null -> Hint("Turn the waste over and go through the stock again.")
            else -> Hint("No moves left. Start a new deal from the menu.")
        }
    }

    override fun status(state: GameState, viewer: String?): String {
        val left = pyramidLeft(state)
        val cleared = Pairs.SIZE - left
        val passes = parts.stock.passLimit?.let { n -> if (n > 1 && !state.over) " Pass ${pass(state)} of $n." else "" }.orEmpty()
        return when {
            state.over && won(state) -> if (parts.win == "all") "Solved! Every card is cleared." else "Solved! The pyramid is clear."
            state.over -> "No moves left. $cleared of ${Pairs.SIZE} pyramid cards cleared."
            parts.win == "all" -> "${allLeft(state)} cards to go, $left in the pyramid.$passes"
            else -> "$cleared of ${Pairs.SIZE} pyramid cards cleared.$passes"
        }
    }

    companion object {
        const val PYRAMID = "pyramid"
        const val OUT = "out"
        /** The pyramid's card ids by place, as dealt. */
        const val GRID = "grid"
        const val PASS = "pass"
    }
}
