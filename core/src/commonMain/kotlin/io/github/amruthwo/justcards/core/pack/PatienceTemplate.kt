// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Card
import io.github.amruthwo.justcards.core.Decks
import io.github.amruthwo.justcards.core.Engine
import io.github.amruthwo.justcards.core.Freestyle
import io.github.amruthwo.justcards.core.GameRules
import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.suitName
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.GuideSection
import io.github.amruthwo.justcards.core.Hint
import io.github.amruthwo.justcards.core.Option
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.Placed
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.Rank
import io.github.amruthwo.justcards.core.Reason
import io.github.amruthwo.justcards.core.Reasons
import io.github.amruthwo.justcards.core.SeededRandom
import io.github.amruthwo.justcards.core.Solitaire
import io.github.amruthwo.justcards.core.Summary
import io.github.amruthwo.justcards.core.Visibility
import io.github.amruthwo.justcards.core.Zone
import io.github.amruthwo.justcards.core.ZoneKind
import io.github.amruthwo.justcards.core.ZoneLayout
import io.github.amruthwo.justcards.core.shuffledWith
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/*
 * The columns-and-foundations solitaire template, `patience@1` (docs/jcdx-format.md section 13.10): Klondike, Yukon,
 * Russian Solitaire and Golf solitaire are all one shape. Klondike written as parts plays exactly as the built-in game
 * does (PatienceTemplateTest).
 */

/** `cards` and `down`: one number for every column, a list (one per column), or for `down` the word "klondike". */
@Serializable
data class PatienceColumns(val count: Int = 7, val cards: JsonElement? = null, val down: JsonElement? = null)

@Serializable
data class PatienceBuild(val by: String = "alternate")

@Serializable
data class PatienceFoundations(val kind: String = "suits", val wrap: Boolean = false, val kingStops: Boolean = false)

/** `passes`: a number, or "unlimited" (the default). */
@Serializable
data class PatienceStock(val kind: String = "waste", val count: Int = 1, val passes: JsonElement? = null) {
    /** Times through the stock, or null for no limit. */
    val passLimit: Int? get() = (passes as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
}

@Serializable
data class PatienceParts(
    val columns: PatienceColumns = PatienceColumns(),
    val build: PatienceBuild = PatienceBuild(),
    val move: String = "run",
    val empty: String = "king",
    val foundations: PatienceFoundations = PatienceFoundations(),
    val stock: PatienceStock = PatienceStock(),
)

object Patience {
    const val TEMPLATE = "patience@1"
    const val FEATURE = "rules:patience@1"

    fun parts(o: JsonObject?): PatienceParts = PackReader.json.decodeFromJsonElement(PatienceParts.serializer(), o ?: JsonObject(emptyMap()))

    /** A list of numbers, one per column, from a number, a list, or (for [klondike]) the word "klondike"; null if unreadable. */
    private fun perColumn(e: JsonElement?, count: Int, default: (Int) -> Int, klondike: Boolean): List<Int>? = when {
        e == null -> List(count, default)
        e is JsonPrimitive && e.isString -> if (klondike && e.content == "klondike") List(count) { it } else null
        e is JsonPrimitive -> e.intOrNull?.let { n -> List(count) { n } }
        e is JsonArray -> e.map { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.intOrNull ?: return null }
        else -> null
    }

    fun cards(p: PatienceParts) = perColumn(p.columns.cards, p.columns.count, { it + 1 }, false)
    fun down(p: PatienceParts) = perColumn(p.columns.down, p.columns.count, { it }, true)

    /** The problems with [p], as sentences, or none. */
    fun problems(p: PatienceParts): List<String> = buildList {
        val n = p.columns.count
        if (n !in 1..10) add("parts.columns.count must be 1 to 10.")
        val cards = cards(p)
        val down = down(p)
        if (cards == null) add("parts.columns.cards must be a number or a list of numbers, one for each column.")
        if (down == null) add("parts.columns.down must be a number, a list of numbers, or \"klondike\".")
        if (cards != null && cards.size != n) add("parts.columns.cards lists ${cards.size} columns, but there are $n.")
        if (down != null && down.size != n) add("parts.columns.down lists ${down.size} columns, but there are $n.")
        if (cards != null && cards.size == n) {
            if (cards.any { it < 0 || it > 52 }) add("parts.columns.cards: a column holds 0 to 52 cards.")
            else if (cards.sum() > 52) add("parts.columns deals ${cards.sum()} cards, but the deck has 52.")
            else if (cards.sum() == 0) add("parts.columns deals no cards.")
            if (down != null && down.size == n && down.indices.any { down[it] < 0 || down[it] > cards[it] }) add("parts.columns.down: a column can't have more face-down cards than cards.")
        }
        if (p.build.by !in listOf("alternate", "suit", "any", "none")) add("parts.build.by must be \"alternate\", \"suit\", \"any\" or \"none\".")
        if (p.move !in listOf("run", "any-group", "one")) add("parts.move must be \"run\", \"any-group\" or \"one\".")
        if (p.empty !in listOf("king", "any", "none")) add("parts.empty must be \"king\", \"any\" or \"none\".")
        val f = p.foundations
        when (f.kind) {
            "suits" -> if (f.wrap || f.kingStops) add("parts.foundations: wrap and kingStops are for \"single\" foundations.")
            "single" -> {
                if (p.build.by != "none") add("parts.foundations \"single\" needs \"build\": {\"by\": \"none\"}: the columns are only played off.")
                if (f.wrap && f.kingStops) add("parts.foundations: give wrap or kingStops, not both.")
            }
            else -> add("parts.foundations.kind must be \"suits\" or \"single\".")
        }
        val s = p.stock
        when (s.kind) {
            "none" -> {}
            "waste" -> {
                if (s.count != 1 && s.count != 3) add("parts.stock.count must be 1 or 3.")
                val w = s.passes
                if (w != null && !(w is JsonPrimitive && ((w.isString && w.content == "unlimited") || (!w.isString && (w.intOrNull ?: 0) in 1..10))))
                    add("parts.stock.passes must be 1 to 10 or \"unlimited\".")
            }
            "foundation" -> if (f.kind != "single") add("parts.stock \"foundation\" needs \"foundations\": {\"kind\": \"single\"}.")
            else -> add("parts.stock.kind must be \"none\", \"waste\" or \"foundation\".")
        }
        if (s.kind == "none" && cards != null && cards.size == n && cards.sum() < 52) add("parts.columns deals ${cards.sum()} cards with no stock: deal all 52, or give the rest a stock.")
    }

    private fun buildWords(by: String) = when (by) {
        "suit" -> "down by suit: the 6 of hearts goes on the 7 of hearts"
        "any" -> "down regardless of suit: any 6 goes on any 7"
        else -> "down in alternating colors: a red 6 goes on a black 7"
    }

    /** How to play, written from the parts. */
    fun guide(p: PatienceParts): List<GuideSection> = buildList {
        val single = p.foundations.kind == "single"
        val cards = cards(p).orEmpty()
        val down = down(p).orEmpty()
        val same = cards.distinct().size == 1
        add(GuideSection("Goal", if (single) "Clear every column onto the pile." else "Move all 52 cards onto the four foundations, one per suit, in order from ace to king."))
        add(GuideSection("The deal", "${p.columns.count} columns are dealt" + (if (same) ", ${cards.firstOrNull() ?: 0} cards each" else "") +
            when { down.all { it == 0 } -> ", all face up."; down.indices.all { down[it] == cards[it] - 1 } -> ", with only the top card face up."; else -> ", some face down; the cards on top are face up." } +
            if (p.stock.kind != "none" && cards.sum() < 52) " The other cards make the stock." else ""))
        if (single) {
            add(GuideSection("The pile", "Move the top card of a column onto the pile when it is one rank above or below the pile's top card, in any suit." +
                when { p.foundations.wrap -> " Aces and kings are next to each other."; p.foundations.kingStops -> " Nothing goes on a king."; else -> "" } +
                " The columns are never built on."))
        } else {
            if (p.build.by != "none") add(GuideSection("The columns", "Build the columns ${buildWords(p.build.by)}."))
            add(GuideSection("Moving cards", when (p.move) {
                "any-group" -> "You can move any face-up card together with every card on top of it, in order or not."
                "one" -> "Only the top card of a column moves."
                else -> "You can move a face-up card together with the ordered cards on top of it."
            } + " When a face-down card is uncovered, it turns over."))
            add(GuideSection("Empty columns", when (p.empty) { "any" -> "Any card, or group, can go into an empty column."; "none" -> "An empty column stays empty."; else -> "Only a king, or a group starting with a king, can go into an empty column." }))
        }
        val st = p.stock
        when (st.kind) {
            "waste" -> add(GuideSection("The stock", "Tap the stock to turn up ${if (st.count == 3) "three cards" else "one card"}; the top card of the waste can be played." +
                when (val n = st.passLimit) { null -> " When it runs out, tap again to turn the waste back over. There is no limit."; 1 -> " You go through the stock once."; else -> " You may go through the stock $n times." }))
            "foundation" -> add(GuideSection("The stock", "When nothing fits, tap the stock to turn its top card onto the pile. The game starts with one card turned up there."))
        }
        add(GuideSection("Shortcuts", "Tap a card to send it ${if (single) "onto the pile" else "home to a foundation, or to the best column it fits"}." +
            if (!single) " When every card is face up and the rest can go home, Finish plays them for you." else ""))
    }
}

/** A pack's columns-and-foundations solitaire on `patience@1`. Also used, with Klondike's parts, to test parity. */
class PackPatienceGame(
    override val id: String,
    override val name: String,
    val parts: PatienceParts,
    override val blurb: String = "Build the columns and send the cards home.",
    extraGuide: List<GuideSection> = emptyList(),
    madeBy: GuideSection? = null,
) : Solitaire {
    constructor(pack: Pack) : this(
        pack.gameId, pack.name(), Patience.parts(pack.game!!.parts),
        pack.manifest.summary?.get(pack.lang, pack.lang) ?: "Build the columns and send the cards home.",
        listOfNotNull((pack.rules[pack.lang] ?: pack.rules.values.firstOrNull())?.let { GuideSection("Rules", it, markdown = true) }),
        pack.manifest.let { m -> GuideSection("Made by", "${m.author.name}. ${m.license}." + (m.versionName?.let { " Version $it." } ?: "")) },
    )

    override val players = 1..1
    private val single = parts.foundations.kind == "single"
    private val stockKind = parts.stock.kind
    override val scoreLabel = if (single) "left" else "home"
    override val guide: List<GuideSection> = extraGuide + Patience.guide(parts) + listOfNotNull(madeBy)

    private val counts = Patience.cards(parts)!!
    private val downs = Patience.down(parts)!!
    override val columns = (0 until parts.columns.count).map { "t$it" }
    override val foundations = if (single) listOf("f0") else (0..3).map { "f$it" }
    override val across: Int
    override val topRow: Map<String, Int>

    init {
        val stockSlots = when (stockKind) { "waste" -> 2; "foundation" -> 1; else -> 0 }
        if (single) {
            across = maxOf(columns.size, stockSlots + 1)
            val f = when (stockKind) { "foundation" -> 1; "waste" -> minOf(3, across - 1); else -> (across - 1) / 2 }
            topRow = buildMap {
                if (stockSlots >= 1) put(GameState.DECK, 0)
                if (stockSlots == 2) put(GameState.DISCARD, 1)
                put("f0", f)
            }
        } else {
            across = maxOf(columns.size, if (stockSlots > 0) stockSlots + 1 + 4 else 4)
            topRow = buildMap {
                if (stockSlots >= 1) put(GameState.DECK, 0)
                if (stockSlots == 2) put(GameState.DISCARD, 1)
                foundations.forEachIndexed { i, f -> put(f, across - 4 + i) }
            }
        }
    }

    override fun stockTap(s: GameState, player: String): Action? = if (stockKind == "none") null else Action.Choose(player, "turn")

    // ------------------------------------------------------------------ what goes where

    private fun red(c: Card) = Solitaire.red(c)

    /** Whether [card] may lie on [under] in a column, by the build rule. */
    private fun builds(under: Card, card: Card): Boolean = under.rank.value == card.rank.value + 1 && when (parts.build.by) {
        "alternate" -> red(under) != red(card)
        "suit" -> under.suit == card.suit
        "any" -> true
        else -> false
    }

    private fun colours(u: Card, c: Card) = when (parts.build.by) { "alternate" -> red(u) != red(c); "suit" -> u.suit == c.suit; else -> true }

    /** Whether the cards from [i] up in column [z] form an ordered run, each built on the one under it. */
    private fun ordered(s: GameState, z: Zone, i: Int): Boolean {
        for (k in i + 1..z.cards.lastIndex) if (!z.cards[k].up || !builds(s.card(z.cards[k - 1].id), s.card(z.cards[k].id))) return false
        return true
    }

    /** Whether [cards] (bottom first) may go onto [to]. */
    fun fits(s: GameState, cards: List<Card>, to: String): Boolean {
        val z = s.zone(to) ?: return false
        val first = cards.first()
        val top = z.cards.lastOrNull()?.let { s.card(it.id) }
        return when (to) {
            in foundations -> cards.size == 1 && if (single) {
                top == null || singleFits(top, first)
            } else if (top == null) first.rank == Rank.ACE else top.suit == first.suit && first.rank.value == top.rank.value + 1
            in columns -> if (top == null) when (parts.empty) { "king" -> first.rank == Rank.KING; "any" -> true; else -> false }
                else z.cards.last().up && builds(top, first)
            else -> false
        }
    }

    private fun singleFits(top: Card, c: Card): Boolean {
        if (parts.foundations.kingStops && top.rank == Rank.KING) return false
        val d = kotlin.math.abs(top.rank.value - c.rank.value)
        return d == 1 || (parts.foundations.wrap && d == 12)
    }

    override fun canLift(s: GameState, card: Int): Boolean {
        val z = s.zoneOf(card) ?: return false
        val i = z.cards.indexOfFirst { it.id == card }
        if (!z.cards[i].up || z.id == GameState.DECK) return false
        if (z.id in columns) return when (parts.move) { "one" -> i == z.cards.lastIndex; "run" -> ordered(s, z, i); else -> true }
        if (single && z.id in foundations) return false
        return i == z.cards.lastIndex
    }

    private fun movable(s: GameState, ids: List<Int>): Reason? {
        val z = s.zoneOf(ids.first()) ?: return Reasons.cardMissing
        val i = z.cards.indexOfFirst { it.id == ids.first() }
        if (!z.cards[i].up) return Reason("face_down", "That card is face down.")
        if (z.id == GameState.DECK) return Reason("stock", "Tap the stock to turn a card over.")
        if (single && z.id in foundations) return Reason("pile_stays", "Cards on the pile stay there.")
        if (z.id !in columns && i != z.cards.lastIndex) return Reason("not_top", "Only the top card of that pile can move.")
        if (z.cards.drop(i).map { it.id } != ids) return Reason("run", "Move the card together with everything on top of it.")
        if (z.id in columns && parts.move == "one" && i != z.cards.lastIndex) return Reason("not_top", "Only the top card of a column can move.")
        if (z.id in columns && parts.move == "run" && !ordered(s, z, i)) return Reason("run_order", "Only an ordered run moves together.")
        return null
    }

    override fun setup(seed: Long, players: List<Player>): GameState {
        val rng = SeededRandom(seed)
        val deck = Decks.standard()
        val order = deck.shuffledWith(rng).map { it.id }.toMutableList()
        val zones = mutableListOf<Zone>()
        val cols = columns.mapIndexed { i, id ->
            val cards = (0 until counts[i]).map { k -> Placed(order.removeAt(order.lastIndex), k >= downs[i]) }
            Zone(id, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD, cards = cards)
        }
        val starter = if (stockKind == "foundation" && order.isNotEmpty()) listOf(Placed(order.removeAt(order.lastIndex), true)) else emptyList()
        zones += Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = order.map { Placed(it, false) })
        zones += Zone(GameState.DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK)
        zones += foundations.mapIndexed { i, f -> Zone(f, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.STACK, cards = if (i == 0) starter else emptyList()) }
        zones += cols
        for (p in players) zones += Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id)
        val s = GameState(0, seed, rng.state, deck.associateBy { it.id }, zones, players, game = id, turn = players.firstOrNull()?.id,
            scores = players.associate { it.id to 0 })
        return s.copy(scores = players.associate { it.id to score(s) })
    }

    private fun home(s: GameState) = foundations.sumOf { s.zone(it)!!.cards.size }
    private fun left(s: GameState) = columns.sumOf { s.zone(it)!!.cards.size }
    private fun score(s: GameState) = if (single) left(s) else home(s)
    private fun won(s: GameState) = if (single) left(s) == 0 else home(s) == 52
    private fun pass(s: GameState) = s.vars[PASS]?.toIntOrNull() ?: 1
    private fun passesLeft(s: GameState) = parts.stock.passLimit?.let { pass(s) < it } ?: true

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (state.players.isNotEmpty() && action.by != state.turn) return Reason("solo", "This is ${GameRules.name(state, state.turn)}'s solitaire game.")
        return when (action) {
            is Action.Move -> movable(state, action.cards) ?: run {
                val cards = action.cards.map { state.card(it) }
                val first = cards.first()
                when {
                    action.to !in columns && action.to !in foundations -> Reason("where", if (single) "Cards go onto the pile." else "Cards go onto a column or a foundation.")
                    action.to in foundations && cards.size > 1 -> Reason("one_home", "Foundations take one card at a time.")
                    fits(state, cards, action.to) -> null
                    action.to in foundations && single -> {
                        val top = state.zone(action.to)!!.cards.last().let { state.card(it.id) }
                        if (parts.foundations.kingStops && top.rank == Rank.KING) Reason("king_stops", "Nothing goes on a king.")
                        else Reason("pile", "The pile takes a card one rank above or below its top card: ${cardName(first)} doesn't fit on ${cardName(top)}.")
                    }
                    action.to in foundations -> Reason("home", if (state.zone(action.to)!!.cards.isEmpty()) "A foundation starts with an ace." else "Foundations build up by suit: the next card of the same suit.")
                    state.zone(action.to)!!.cards.isEmpty() -> if (parts.empty == "none") Reason("empty_stays", "An empty column stays empty.") else Reason("king", "Only a king can go into an empty column.")
                    else -> when (parts.build.by) {
                        "none" -> Reason("no_build", "Cards can't be put on the columns.")
                        "suit" -> Reason("column", "Columns build down by suit: a ${cardName(first)} needs the ${Solitaire.above(first.rank)?.label ?: "next card"} of ${suitName(first.suit!!)}.")
                        "any" -> Reason("column", "Columns build down: a ${cardName(first)} needs a ${Solitaire.above(first.rank)?.label ?: "card"}.")
                        else -> Reason("column", "Columns build down in alternating colors: a ${cardName(first)} needs a ${if (red(first)) "black" else "red"} ${Rank.standard.firstOrNull { it.value == first.rank.value + 1 }?.label ?: "card"}.")
                    }
                }
            }
            is Action.Draw, is Action.Flip -> Reason("stock", "Tap the stock to turn a card over.")
            is Action.Choose -> when (action.choice) {
                "turn" -> turnProblem(state)
                "finish" -> if (single) GameRules.notInThisGame else if (!canFinish(state)) Reason("not_yet", "Turn every card face up first.") else null
                else -> GameRules.notInThisGame
            }
            else -> GameRules.notInThisGame
        }
    }

    private fun turnProblem(s: GameState): Reason? {
        val stock = s.zone(GameState.DECK)!!.cards
        val waste = s.zone(GameState.DISCARD)!!.cards
        return when (stockKind) {
            "none" -> GameRules.notInThisGame
            "foundation" -> if (stock.isEmpty()) Reason("empty", "The stock is empty.") else null
            else -> when {
                stock.isEmpty() && waste.isEmpty() -> Reason("empty", "The stock and the waste are both empty.")
                stock.isEmpty() && !passesLeft(s) -> Reason("passes", "No more passes through the stock.")
                else -> null
            }
        }
    }

    private fun canFinishBasic(s: GameState) = !single && s.zone(GameState.DECK)!!.cards.isEmpty() && s.zone(GameState.DISCARD)!!.cards.isEmpty() &&
        columns.all { c -> s.zone(c)!!.cards.all { it.up } } && !s.over

    /** Finish is offered when the rest can all go home, lowest first (always so in Klondike once every card shows). */
    private fun canFinish(s: GameState) = canFinishBasic(s) && home(finishAll(s, s.turn ?: "").first) == 52

    private fun finishAll(state: GameState, by: String): Pair<GameState, List<Int>> {
        var s = state
        val moved = mutableListOf<Int>()
        while (true) {
            val next = columns.mapNotNull { c -> s.zone(c)!!.cards.lastOrNull()?.id }
                .mapNotNull { id -> foundations.firstOrNull { f -> fits(s, listOf(s.card(id)), f) }?.let { id to it } }
                .minByOrNull { s.card(it.first).rank.value } ?: break
            s = (Engine.apply(s, Action.Move(by, listOf(next.first), next.second), Freestyle) as Outcome.Applied).state
            moved += next.first
        }
        return s to moved
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> = when (action.choice) {
        "turn" -> {
            val stock = state.zone(GameState.DECK)!!
            val waste = state.zone(GameState.DISCARD)!!
            when {
                stockKind == "foundation" -> {
                    val f = state.zone(foundations.first())!!
                    val top = stock.cards.last()
                    state.withZone(stock.copy(cards = stock.cards.dropLast(1))).withZone(f.copy(cards = f.cards + top.copy(up = true))) to
                        Summary("draw", action.by, stock.id, f.id, listOf(top.id))
                }
                stock.cards.isEmpty() -> {
                    val back = waste.cards.reversed().map { it.copy(up = false) }
                    val next = state.withZone(stock.copy(cards = back)).withZone(waste.copy(cards = emptyList()))
                    (if (parts.stock.passLimit != null) next.withVar(PASS, (pass(state) + 1).toString()) else next) to Summary("move", action.by, waste.id, stock.id, back.map { it.id })
                }
                else -> {
                    val taken = stock.cards.takeLast(parts.stock.count).reversed()
                    state.withZone(stock.copy(cards = stock.cards.dropLast(taken.size))).withZone(waste.copy(cards = waste.cards + taken.map { it.copy(up = true) })) to
                        Summary("draw", action.by, stock.id, waste.id, taken.map { it.id })
                }
            }
        }
        else -> {
            // Finish: play every remaining card home, lowest first.
            val (s, moved) = finishAll(state, action.by)
            s.copy(seq = state.seq) to Summary("move", action.by, null, foundations.first(), moved)
        }
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        var s = Solitaire.turnUp(state, columns)
        val p = s.players.firstOrNull()?.id
        s = s.copy(scores = if (p != null) mapOf(p to score(s)) else emptyMap(), turn = p)
        if (won(s)) s = s.copy(over = true, winners = listOfNotNull(p), turn = null)
        else if (stuck(s)) s = s.copy(over = true, winners = emptyList(), turn = null)
        return s
    }

    /**
     * True when no move can make progress, ever: no card the stock can still bring up fits anywhere, nothing can go
     * home, no move uncovers a face-down card, and no shuffling of groups between columns changes that (one move
     * ahead, as Klondike checks; for games that move any group, whose columns needn't be in order, a search of the
     * shuffles that gives up, not stuck, when it grows too big).
     */
    fun stuck(s: GameState): Boolean {
        if (parts.move != "any-group") return stuckOneAhead(s)
        val budget = intArrayOf(SEARCH_BUDGET)
        return !progress(s, SEARCH_DEPTH, HashSet(), budget, pool(s))
    }

    /** The cards the stock can still bring up, or null when the stock can always be turned (that is progress). */
    private fun pool(s: GameState): List<Placed>? {
        val stock = s.zone(GameState.DECK)!!.cards
        val waste = s.zone(GameState.DISCARD)!!.cards
        return when (stockKind) {
            "waste" -> stock + if (passesLeft(s)) waste else listOfNotNull(waste.lastOrNull())
            "foundation" -> if (stock.isNotEmpty()) null else emptyList()
            else -> emptyList()
        }
    }

    private fun poolFits(s: GameState, pool: List<Placed>) = pool.any { c -> (foundations + columns).any { fits(s, listOf(s.card(c.id)), it) } }

    private fun stuckOneAhead(s: GameState): Boolean {
        val pool = pool(s) ?: return false
        if (poolFits(s, pool)) return false
        for (c in columns) {
            val z = s.zone(c)!!
            for (i in z.cards.indices) {
                if (!z.cards[i].up || !canLift(s, z.cards[i].id)) continue
                val run = z.cards.drop(i)
                val runCards = run.map { s.card(it.id) }
                if (run.size == 1 && foundations.any { fits(s, runCards, it) }) return false
                for (to in columns) {
                    if (to == c || !fits(s, runCards, to)) continue
                    if (i > 0 && !z.cards[i - 1].up) return false
                    if (i == 0) continue // a whole column (a king's run) onto an empty column changes nothing
                    val dest = s.zone(to)!!
                    val after = s.withZone(z.copy(cards = z.cards.take(i))).withZone(dest.copy(cards = dest.cards + run))
                    if (poolFits(after, pool)) return false
                    if (foundations.any { fits(after, listOf(after.card(z.cards[i - 1].id)), it) }) return false
                }
            }
        }
        return true
    }

    /** Whether some run of up to [depth] column moves from [s] lets a card go home, uncovers one, or lets the stock help. */
    private fun progress(s: GameState, depth: Int, seen: HashSet<List<List<Int>>>, budget: IntArray, pool: List<Placed>?): Boolean {
        if (pool == null || poolFits(s, pool)) return true
        if (!seen.add(columns.map { c -> s.zone(c)!!.cards.map { it.id } })) return false
        if (--budget[0] < 0) return true
        for (c in columns) {
            val z = s.zone(c)!!
            for (i in z.cards.indices) {
                if (!z.cards[i].up || !canLift(s, z.cards[i].id)) continue
                val run = z.cards.drop(i)
                val runCards = run.map { s.card(it.id) }
                if (run.size == 1 && foundations.any { fits(s, runCards, it) }) return true
                if (depth <= 0) continue
                for (to in columns) {
                    if (to == c || !fits(s, runCards, to)) continue
                    if (i > 0 && !z.cards[i - 1].up) return true
                    if (i == 0 && s.zone(to)!!.cards.isEmpty()) continue
                    val dest = s.zone(to)!!
                    val after = s.withZone(z.copy(cards = z.cards.take(i))).withZone(dest.copy(cards = dest.cards + run))
                    if (progress(after, depth - 1, seen, budget, pool)) return true
                }
            }
        }
        return false
    }

    /** Where a tap on [card] sends it: home if it can go, else the best column. */
    override fun autoTarget(s: GameState, card: Int): Action.Move? {
        val p = s.turn ?: return null
        val run = runFrom(s, card)
        if (run.isEmpty() || movable(s, run) != null) return null
        val cards = run.map { s.card(it) }
        val from = s.zoneOf(card)!!.id
        if (run.size == 1) foundations.firstOrNull { it != from && fits(s, cards, it) }?.let { return Action.Move(p, run, it) }
        val fromIndex = s.zone(from)!!.cards.indexOfFirst { it.id == card }
        val pointless = from in columns && fromIndex == 0 && cards.first().rank == Rank.KING
        if (from in columns && Solitaire.settled(s, from, fromIndex) { u, c -> colours(u, c) }) return null
        return columns.filter { it != from && fits(s, cards, it) }
            .sortedBy { if (s.zone(it)!!.cards.isEmpty()) 1 else 0 }
            .firstOrNull { !(pointless && s.zone(it)!!.cards.isEmpty()) }?.let { Action.Move(p, run, it) }
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.turn != player) return emptyList()
        val stockEmpty = state.zone(GameState.DECK)!!.cards.isEmpty()
        val turn = when (stockKind) {
            "none" -> null
            "foundation" -> Option("Turn a card", Action.Choose(player, "turn"), !stockEmpty, if (stockEmpty) "The stock is empty." else null)
            else -> {
                val problem = turnProblem(state)
                val limit = parts.stock.passLimit
                val label = if (!stockEmpty) "Turn a card" else if (limit != null && passesLeft(state)) "Turn the waste over (${limit - pass(state)} left)" else "Turn the waste over"
                Option(label, Action.Choose(player, "turn"), problem == null, problem?.let { if (it.code == "empty") "Nothing left to turn." else it.message })
            }
        }
        return listOfNotNull(turn, if (canFinish(state)) Option("Finish", Action.Choose(player, "finish"), primary = true) else null)
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over) return null
        val candidates = buildList {
            state.zone(GameState.DISCARD)!!.cards.lastOrNull()?.let { add(it.id) }
            for (c in columns) {
                val z = state.zone(c)!!
                z.cards.indexOfFirst { it.up }.takeIf { it >= 0 }?.let { add(z.cards[it].id) }
                z.cards.lastOrNull()?.let { add(it.id) }
            }
            // Games that move any group: every face-up card is a candidate.
            if (parts.move == "any-group") for (c in columns) state.zone(c)!!.cards.filter { it.up }.forEach { add(it.id) }
        }.distinct()
        for (id in candidates) {
            val m = autoTarget(state, id) ?: continue
            if (m.to in foundations) return Hint(if (single) "${cardName(state.card(id))} can go on the pile." else "${cardName(state.card(id))} can go home to a foundation.", listOf(id))
        }
        for (id in candidates) {
            val z = state.zoneOf(id)!!
            val i = z.cards.indexOfFirst { it.id == id }
            val m = autoTarget(state, id) ?: continue
            if (z.id in columns && i > 0 && !z.cards[i - 1].up) return Hint("Move ${cardName(state.card(id))} to uncover a face-down card.", listOf(id))
            if (z.id == GameState.DISCARD && m.to in columns) return Hint("${cardName(state.card(id))} from the waste fits on a column.", listOf(id))
        }
        val stockEmpty = state.zone(GameState.DECK)!!.cards.isEmpty()
        val wasteEmpty = state.zone(GameState.DISCARD)!!.cards.isEmpty()
        return when {
            stockKind == "foundation" && !stockEmpty -> Hint("Nothing fits on the pile. Turn a card from the stock.")
            stockKind == "waste" && !stockEmpty -> Hint("No good moves showing. Turn a card from the stock.")
            stockKind == "waste" && !wasteEmpty && passesLeft(state) -> Hint("Turn the waste over and go through the stock again.")
            else -> candidates.firstOrNull { autoTarget(state, it) != null }?.let { Hint("Try moving ${cardName(state.card(it))}.", listOf(it)) }
                ?: Hint("No moves left. Start a new deal from the menu.")
        }
    }

    override fun status(state: GameState, viewer: String?): String {
        if (single) {
            val n = left(state)
            val cards = "$n card${if (n == 1) "" else "s"} left in the columns."
            return when {
                state.over && n == 0 -> "Solved! Every column is clear."
                state.over -> "No moves left. $cards"
                else -> cards
            }
        }
        val home = home(state)
        return when {
            state.over && home == 52 -> "Solved! All 52 cards are home."
            state.over -> "No moves left. $home of 52 cards made it home."
            else -> "$home of 52 cards home."
        }
    }

    companion object {
        /** How far, and how many positions, the stuck search for games that move any group looks. */
        const val SEARCH_DEPTH = 12
        const val SEARCH_BUDGET = 4000
        /** Times the waste has been turned back into the stock, plus one; kept only when passes are limited. */
        const val PASS = "pass"
    }
}
