// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Card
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
import io.github.amruthwo.justcards.core.SwitchDeck
import io.github.amruthwo.justcards.core.shuffledWith
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The shedding template, `shedding@1` (docs/jcdx-format.md section 13): play cards from your hand onto the pile by
 * matching it; special cards are wild or have effects; first out wins the round. Crazy Eights and Switcheroo written
 * as parts play exactly as the built-in games do (SheddingParityTest).
 */

/** A string or a list of strings, read as a list. */
object StringListSerializer : KSerializer<List<String>> {
    override val descriptor: SerialDescriptor = JsonElement.serializer().descriptor
    override fun deserialize(decoder: Decoder): List<String> = when (val e = (decoder as JsonDecoder).decodeJsonElement()) {
        is JsonPrimitive -> if (e.isString) listOf(e.content) else throw IllegalArgumentException("expected text or a list of text")
        is JsonArray -> e.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: throw IllegalArgumentException("expected a list of text") }
        else -> throw IllegalArgumentException("expected text or a list of text")
    }
    override fun serialize(encoder: Encoder, value: List<String>) = (encoder as JsonEncoder).encodeJsonElement(
        if (value.size == 1) JsonPrimitive(value[0]) else JsonArray(value.map(::JsonPrimitive)))
}

/** Picks cards by the deck's own ids (section 13.2). Every field given must match. */
@Serializable
data class Selector(
    @Serializable(with = StringListSerializer::class) val suit: List<String>? = null,
    @Serializable(with = StringListSerializer::class) val rank: List<String>? = null,
    @Serializable(with = StringListSerializer::class) val card: List<String>? = null,
    val joker: Boolean? = null,
) {
    val empty get() = suit == null && rank == null && card == null && joker == null
}

@Serializable
data class StartPart(val turnUp: Int = 1, val notWith: List<Selector> = emptyList())

@Serializable
data class MatchPart(val by: List<String> = listOf("suit", "rank"))

/** A draw count: a number, or "until-playable" ([n] null). */
@Serializable(with = DrawCountSerializer::class)
data class DrawCount(val n: Int?)

object DrawCountSerializer : KSerializer<DrawCount> {
    override val descriptor: SerialDescriptor = JsonElement.serializer().descriptor
    override fun deserialize(decoder: Decoder): DrawCount {
        val p = (decoder as JsonDecoder).decodeJsonElement() as? JsonPrimitive ?: throw IllegalArgumentException("draw count must be a number or \"until-playable\"")
        if (p.isString) { require(p.content == "until-playable") { "draw count must be a number or \"until-playable\"" }; return DrawCount(null) }
        return DrawCount(p.content.toIntOrNull() ?: throw IllegalArgumentException("draw count must be a whole number"))
    }
    override fun serialize(encoder: Encoder, value: DrawCount) =
        (encoder as JsonEncoder).encodeJsonElement(value.n?.let(::JsonPrimitive) ?: JsonPrimitive("until-playable"))
}

@Serializable
data class DrawPart(val count: DrawCount = DrawCount(1), val thenMayPlay: Boolean = true, val mayDrawInstead: Boolean = true)

@Serializable
data class Effect(val effect: String, val count: Int = 1, val twoPlayers: String = "skip", val direction: String = "play")

@Serializable
data class SpecialCard(val cards: Selector, val wild: Boolean = false, val effects: List<Effect> = emptyList())

@Serializable
data class StackPart(val effects: List<String> = listOf("draw"))

@Serializable
data class SheddingScore(val kind: String = "cards-left", val values: Map<String, Int> = emptyMap(), val goal: Int? = null, val rounds: Int? = null) {
    val multi get() = goal != null || rounds != null
    /** Whether the lowest total wins. */
    val low get() = kind != "points"
}

@Serializable
data class AnnouncePart(val at: Int = 1, val text: String = "1 card!")

@Serializable
data class SheddingParts(
    val start: StartPart = StartPart(),
    val match: MatchPart = MatchPart(),
    val draw: DrawPart = DrawPart(),
    val cards: List<SpecialCard> = emptyList(),
    val stack: StackPart? = null,
    val score: SheddingScore = SheddingScore(),
    val announce: AnnouncePart = AnnouncePart(),
)

object Shedding {
    const val TEMPLATE = "shedding@1"
    const val FEATURE = "rules:shedding@1"
    val effects = listOf("skip", "reverse", "draw", "choose-suit", "swap-hands", "play-again", "everyone-draws", "pass-hands", "discard-matching")
    /** Effects that take a count. */
    val counted = setOf("draw", "everyone-draws")

    fun parts(o: JsonObject?): SheddingParts = PackReader.json.decodeFromJsonElement(SheddingParts.serializer(), o ?: JsonObject(emptyMap()))

    /**
     * The problems with [p], as sentences, or none. [ranks] and [suits] are the ids the game's cards use (null when
     * not known, such as a deck from another pack), so a selector naming something no card has is caught.
     */
    fun problems(p: SheddingParts, ranks: Set<String>?, suits: Set<String>?, cardIds: Set<String>?): List<String> = buildList {
        fun sel(s: Selector, where: String) {
            if (s.empty) add("$where: a card choice needs a suit, rank, card or joker.")
            s.rank?.forEach { r -> if (ranks != null && r !in ranks) add("$where: no card in this game has the rank \"$r\".") }
            s.suit?.forEach { x -> if (suits != null && x !in suits) add("$where: no card in this game has the suit \"$x\".") }
            s.card?.forEach { x -> if (cardIds != null && x !in cardIds) add("$where: no card in this game has the id \"$x\".") }
        }
        if (p.start.turnUp !in 0..1) add("start: turnUp must be 0 or 1.")
        if (p.start.notWith.size > 10) add("start: at most 10 entries in notWith.")
        p.start.notWith.forEach { sel(it, "start") }
        if (p.match.by.isEmpty() || p.match.by.any { it !in listOf("suit", "rank") } || p.match.by.distinct().size != p.match.by.size)
            add("match: by must list \"suit\", \"rank\" or both.")
        p.draw.count.n?.let { if (it !in 1..10) add("draw: count must be 1 to 10, or \"until-playable\".") }
        if (p.cards.size > 30) add("cards: at most 30 special cards.")
        for ((i, c) in p.cards.withIndex()) {
            val w = "cards ${i + 1}"
            sel(c.cards, w)
            if (c.effects.size > 6) add("$w: at most 6 effects.")
            if (!c.wild && c.effects.isEmpty()) add("$w: a special card must be wild or have an effect.")
            for (e in c.effects) {
                if (e.effect !in effects) add("$w: \"${e.effect}\" isn't an effect of $TEMPLATE.")
                if (e.effect in counted && e.count !in 1..20) add("$w: ${e.effect} count must be 1 to 20.")
                if (e.effect == "reverse" && e.twoPlayers !in listOf("skip", "none")) add("$w: reverse twoPlayers must be \"skip\" or \"none\".")
                if (e.effect == "pass-hands" && e.direction !in listOf("left", "right", "play")) add("$w: pass-hands direction must be left, right or play.")
            }
        }
        p.stack?.let { if (it.effects != listOf("draw")) add("stack: effects must be [\"draw\"] in $TEMPLATE.") }
        if (p.score.kind !in listOf("none", "cards-left", "points")) add("score: kind must be none, cards-left or points.")
        if (p.score.goal != null && p.score.rounds != null) add("score: give goal or rounds, not both.")
        p.score.goal?.let { if (it !in 1..10000) add("score: goal must be 1 to 10000.") }
        p.score.rounds?.let { if (it !in 1..50) add("score: rounds must be 1 to 50.") }
        if (p.score.kind == "none" && p.score.multi) add("score: a game with no score plays one round.")
        p.score.values.forEach { (r, v) -> if (ranks != null && r !in ranks) add("score: no card in this game has the rank \"$r\"."); if (v !in 0..1000) add("score: values must be 0 to 1000.") }
        if (p.announce.at !in 0..5) add("announce: at must be 0 (off) to 5.")
        if (p.announce.text.isBlank() || p.announce.text.length > 20) add("announce: text must be 1 to 20 characters.")
    }
}

/**
 * A pack game on the shedding template. The table (decks, zones, deal, backs) is set up as for a freestyle game;
 * then a card is turned up and the template keeps the rules.
 *
 * vars: "phase" = "play" | "suit" (the player calls a suit) | "swap" (picks whom to swap with) | "scored" (between
 * rounds), "called" = the suit in force after a wild, "dir" = "1" or "-1", "drew" = "1" once the turn player has drawn,
 * "fx"/"card"/"adv"/"again" = effects still to run for the card just played, "owe" = cards a stacked draw adds up to,
 * "last" = what the last effect did, "round", "total:<id>" = scores so far, "first" = who started this round.
 */
class SheddingGame(val pack: Pack) : Game {
    private val def: GameDef = pack.game!!
    private val base = CustomGame(pack)
    val parts: SheddingParts = Shedding.parts(def.parts)
    private val score = parts.score

    override val id = pack.gameId
    override val name = pack.name()
    override val players = pack.manifest.players?.let { it.min..it.max } ?: 2..8
    override val blurb = pack.manifest.summary?.get(pack.lang, pack.lang) ?: "Match the pile; first out wins."
    override val group = Games.CUSTOM
    override val computers = true
    override val scoreLabel = when { score.kind == "none" -> ""; score.multi || score.kind == "points" -> "points"; else -> "cards" }

    // ---- The cards, as the deck names them ----

    /** What a card is in the deck's own ids. */
    data class Info(val suit: String?, val rank: String?, val id: String?, val joker: Boolean)

    private var infos = mapOf<String, CardDef?>()

    fun info(c: Card): Info {
        val f = c.face
        return when {
            f != null && f.startsWith("switch/") -> Info(SwitchDeck.colour(f), SwitchDeck.value(f), f.removePrefix("switch/"), false)
            f != null && f.startsWith("pack/") -> {
                val cd = infos[f] ?: run {
                    val parts = f.split("/")
                    val d = parts.getOrNull(1)?.let { k -> if (k == pack.key) pack else Packs.get(k) }?.decks?.get(parts.getOrNull(2) ?: "")
                    d?.cards?.firstOrNull { it.id == parts.getOrNull(3) }.also { infos = infos + (f to it) }
                }
                Info(cd?.suit, cd?.rank, cd?.id, cd?.rank == "joker" || c.rank == Rank.JOKER)
            }
            c.rank == Rank.JOKER -> Info(null, "joker", null, true)
            c.suit != null -> Info(c.suit.name.first().toString(), c.rank.label, null, false)
            else -> Info(null, null, null, false)
        }
    }

    fun matches(sel: Selector, c: Card): Boolean {
        val i = info(c)
        return (sel.suit == null || i.suit in sel.suit) && (sel.rank == null || i.rank in sel.rank) &&
            (sel.card == null || i.id in sel.card) && (sel.joker == null || i.joker == sel.joker)
    }

    private fun special(c: Card): SpecialCard? = parts.cards.firstOrNull { matches(it.cards, c) }
    fun isWild(c: Card) = special(c)?.wild == true
    private fun stacks(c: Card) = parts.stack != null && special(c)?.effects?.any { it.effect == "draw" } == true

    /** Every suit the game's cards use, in deck order. */
    private fun suitsOf(s: GameState): List<String> = s.cards.values.sortedBy { it.id }.mapNotNull { info(it).suit }.distinct()

    private fun deckOf(face: String?): DeckDef? = face?.takeIf { it.startsWith("pack/") }?.split("/")?.let { p ->
        (if (p[1] == pack.key) pack else Packs.get(p[1]))?.decks?.get(p[2])
    }

    /** "color" for the Switcheroo deck, else "suit". */
    private fun noun(s: GameState) = if (s.cards.values.any { it.face?.startsWith("switch/") == true }) "colour" else "suit"

    private fun suitWord(s: GameState, id: String): String {
        Suit.standard.firstOrNull { it.name.first().toString() == id && s.cards.values.any { c -> c.suit == it } }?.let { return GameRules.suitSymbol(it) }
        if (id in SwitchDeck.colours) return id.replaceFirstChar { it.uppercase() }
        val lang = pack.lang
        return s.cards.values.firstNotNullOfOrNull { c -> deckOf(c.face)?.suits?.firstOrNull { it.id == id }?.name?.get(lang, lang) } ?: id
    }

    private fun suitLabel(s: GameState, id: String): String {
        Suit.standard.firstOrNull { it.name.first().toString() == id && s.cards.values.any { c -> c.suit == it } }
            ?.let { return "${GameRules.suitSymbol(it)} ${GameRules.suitName(it).replaceFirstChar { c -> c.uppercase() }}" }
        return suitWord(s, id)
    }

    private fun rankWord(c: Card): String {
        val i = info(c)
        val f = c.face
        if (f != null && f.startsWith("switch/")) return when (i.rank) { "skip" -> "Skip"; "reverse" -> "Reverse"; "draw2" -> "Draw 2"; else -> i.rank ?: "" }
        deckOf(f)?.ranks?.firstOrNull { it.id == i.rank }?.let { r -> return r.name?.get(pack.lang, pack.lang) ?: r.label }
        return i.rank ?: cardName(c)
    }

    /** A card's points when someone else goes out: the pack's values, else the rank's value, else a usual default. */
    fun value(c: Card): Int {
        val i = info(c)
        score.values[i.rank ?: ""]?.let { return it }
        deckOf(c.face)?.ranks?.firstOrNull { it.id == i.rank }?.let { if (it.value > 0) return it.value }
        if (c.face?.startsWith("switch/") == true) return i.rank?.toIntOrNull() ?: if (i.suit == null) 50 else 20
        return when (c.rank) {
            Rank.JOKER -> 25; Rank.ACE -> 1; Rank.JACK, Rank.QUEEN, Rank.KING -> 10
            Rank.SPECIAL, Rank.KNIGHT -> 0
            else -> c.rank.value
        }
    }

    // ---- Matching ----

    private fun top(s: GameState) = s.top(GameState.DISCARD)

    /** The suit to follow: the one called after a wild, else the top card's. */
    fun current(s: GameState): String? = s.vars[CALLED] ?: top(s)?.let { info(it).suit }

    fun canPlay(s: GameState, c: Card): Boolean {
        if (owe(s) > 0) return stacks(c)
        val t = top(s) ?: return true
        if (isWild(c)) return true
        val cur = current(s)
        if (isWild(t) && cur == null) return true
        val ci = info(c)
        if ("suit" in parts.match.by && ci.suit != null && ci.suit == cur) return true
        return "rank" in parts.match.by && !isWild(t) && ci.rank != null && ci.rank == info(t).rank
    }

    private fun need(s: GameState): String {
        val t = top(s) ?: return "any card"
        if (owe(s) > 0) return "a card that makes the next player draw, or take ${owe(s)}"
        val cur = current(s)
        val wild = if (parts.cards.any { it.wild }) "a wild card" else null
        val bits = listOfNotNull(
            cur?.takeIf { "suit" in parts.match.by }?.let { "a ${suitWord(s, it)} card" },
            if ("rank" in parts.match.by && !isWild(t)) "a ${rankWord(t)}" else null,
            wild,
        )
        return when (bits.size) { 0 -> "any card"; 1 -> bits[0]; else -> bits.dropLast(1).joinToString(", ") + " or " + bits.last() }
    }

    // ---- Turns ----

    private fun owe(s: GameState) = s.vars[OWE]?.toIntOrNull() ?: 0

    /** The player [k] seats after [p] in the current direction. */
    private fun nextFrom(s: GameState, p: String?, k: Int = 1): String? {
        if (s.players.isEmpty()) return null
        val i = s.players.indexOfFirst { it.id == p }.coerceAtLeast(0)
        val d = s.vars[DIR]?.toIntOrNull() ?: 1
        return s.players[(i + d * k).mod(s.players.size)].id
    }

    private fun refill(state: GameState): GameState {
        val deck = state.zone(GameState.DECK)!!
        val discard = state.zone(GameState.DISCARD)!!
        if (deck.cards.isNotEmpty() || discard.cards.size < 2) return state
        val rng = SeededRandom(state.rng)
        val fresh = discard.cards.dropLast(1).map { it.copy(up = false) }.shuffledWith(rng)
        return state.withZone(deck.copy(cards = fresh)).withZone(discard.copy(cards = listOf(discard.cards.last()))).copy(rng = rng.state)
    }

    private fun drawInto(state: GameState, player: String): GameState {
        val s = refill(state)
        val deck = s.zone(GameState.DECK)!!
        if (deck.cards.isEmpty()) return s
        val hand = s.handOf(player)!!
        return s.withZone(deck.copy(cards = deck.cards.dropLast(1))).withZone(hand.copy(cards = hand.cards + deck.cards.last().copy(up = false)))
    }

    private fun nextTurn(state: GameState, to: String?): GameState = refill(state.copy(turn = to).withVar(DREW, null))

    private fun noCards(s: GameState) = s.zone(GameState.DECK)!!.cards.isEmpty() && s.zone(GameState.DISCARD)!!.cards.size < 2

    private fun counted(s: GameState): GameState =
        if (score.kind == "cards-left" && !score.multi) s.copy(scores = s.players.associate { it.id to (s.handOf(it.id)?.cards?.size ?: 0) }) else s

    // ---- Setup and rounds ----

    override fun setup(seed: Long, players: List<Player>): GameState {
        val s = deal(seed, players, 0)
        val totals = if (score.multi) players.associate { it.id to 0 } else emptyMap()
        return counted(s.copy(scores = totals, vars = s.vars + (ROUND to "1")))
    }

    /** A fresh table for one round, [first] (a seat index) starting. */
    private fun deal(seed: Long, players: List<Player>, first: Int): GameState {
        var s = base.setup(seed, players)
        if (parts.start.turnUp > 0) {
            var deck = s.zone(GameState.DECK)!!
            var tries = deck.cards.size
            // Cards that can't start the pile go to the bottom of the deck, and the next is tried.
            while (tries-- > 0 && parts.start.notWith.any { matches(it, s.card(deck.cards.last().id)) })
                deck = deck.copy(cards = listOf(deck.cards.last()) + deck.cards.dropLast(1))
            deck.cards.lastOrNull()?.let { c ->
                s = s.withZone(deck.copy(cards = deck.cards.dropLast(1)))
                val d = s.zone(GameState.DISCARD)!!
                s = s.withZone(d.copy(cards = d.cards + c.copy(up = true)))
            }
        }
        val keep = s.vars.filterKeys { it == "zones" || it == "back" }
        val turn = if (players.isEmpty()) null else players[first.mod(players.size)].id
        return s.copy(turn = turn, vars = keep + mapOf(PHASE to "play", DIR to "1", FIRST to first.toString()), seq = 0, scores = emptyMap())
    }

    /** The round is over: [by] went out. Scores it, and ends the game or waits for the next round. */
    private fun roundOver(state: GameState, by: String): GameState {
        val s = state.withVar(FX, null).withVar(CARD, null).withVar(ADV, null).withVar(AGAIN, null).withVar(OWE, null).withVar(DREW, null).withVar(CALLED, null)
        fun hand(p: String) = s.handOf(p)?.cards?.map { s.card(it.id) }.orEmpty()
        val pts: Map<String, Int> = when (score.kind) {
            "points" -> s.players.associate { p -> p.id to if (p.id == by) s.players.filter { it.id != by }.sumOf { o -> hand(o.id).sumOf(::value) } else 0 }
            "cards-left" -> s.players.associate { it.id to hand(it.id).size }
            else -> emptyMap()
        }
        if (!score.multi) {
            val shown = if (score.kind == "points") pts else s.scores
            return counted(s.copy(over = true, winners = listOf(by), turn = null, scores = shown)).withVar(PHASE, "play")
        }
        val totals = s.players.associate { it.id to (s.scores[it.id] ?: 0) + (pts[it.id] ?: 0) }
        val round = s.vars[ROUND]?.toIntOrNull() ?: 1
        val done = score.goal?.let { g -> totals.values.any { it >= g } } ?: (round >= (score.rounds ?: 1))
        val result = "${name(s, by)} went out. " + if (score.kind == "points") "${name(s, by)} scores ${pts[by] ?: 0}." else "Cards left count against you."
        if (done) {
            val best = if (score.low) totals.values.min() else totals.values.max()
            return s.copy(over = true, turn = null, scores = totals, winners = totals.filterValues { it == best }.keys.toList()).withVar(LAST, result).withVar(PHASE, "play")
        }
        return s.copy(turn = null, scores = totals).withVar(PHASE, "scored").withVar(LAST, result)
    }

    private fun nextRound(state: GameState): GameState {
        val round = (state.vars[ROUND]?.toIntOrNull() ?: 1) + 1
        val first = (state.vars[FIRST]?.toIntOrNull() ?: 0) + 1
        val fresh = deal(SeededRandom(state.rng xor (round.toLong() * 0x9E3779B97F4A7C15uL.toLong())).nextLong(), state.players, first)
        return state.copy(cards = fresh.cards, zones = fresh.zones, rng = fresh.rng, turn = fresh.turn, vars = fresh.vars + (ROUND to round.toString()))
    }

    // ---- Rules ----

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        val phase = state.vars[PHASE]
        if (phase == "scored") return if (action is Action.Choose && action.choice == "next" && state.players.any { it.id == action.by }) null
            else Reason("round_over", "The round is over. Tap Next round.")
        if (action.by != state.turn) return GameRules.notYourTurn
        val hand = GameState.handId(action.by)
        val waiting = when (phase) { "suit" -> Reason("choose_suit", "Choose a ${noun(state)} first."); "swap" -> Reason("choose_swap", "Choose whom to swap with first."); else -> null }
        val owe = owe(state)
        return when (action) {
            is Action.Move -> when {
                waiting != null -> waiting
                action.cards.size != 1 || action.to != GameState.DISCARD -> Reason("one_card", "Play one card onto the pile.")
                state.zoneOf(action.cards.single())?.id != hand -> Reason("not_yours", "Play a card from your hand.")
                state.vars[DREW] == "1" && !parts.draw.thenMayPlay -> Reason("drew", "You've drawn. Pass.")
                !canPlay(state, state.card(action.cards.single())) ->
                    if (owe > 0) Reason("owe", "Play a card that makes the next player draw, or take $owe.") else Reason("no_match", "That doesn't match. Play ${need(state)}.")
                else -> null
            }
            is Action.Draw -> when {
                waiting != null -> waiting
                action.from != GameState.DECK || action.to != hand || action.count != 1 -> Reason("draw_one", "Draw from the deck.")
                state.vars[DREW] == "1" -> Reason("drew", "You've drawn already. Play a card or pass.")
                noCards(state) -> Reason("empty", "The deck is empty.")
                owe == 0 && !parts.draw.mayDrawInstead && playable(state, action.by).isNotEmpty() -> Reason("can_play", "You have a card that fits. Play it.")
                else -> null
            }
            is Action.Choose -> when (action.choice) {
                "suit" -> if (phase != "suit") Reason("no_wild", "Only after playing a card that calls a ${noun(state)}.")
                    else if (action.value !in suitsOf(state)) Reason("bad_suit", "Choose one of the ${noun(state)}s.") else null
                "swap" -> if (phase != "swap") Reason("no_swap", "Only after playing a card that swaps hands.")
                    else if (action.value == action.by || state.players.none { it.id == action.value }) Reason("bad_swap", "Choose another player.") else null
                "pass" -> when {
                    waiting != null -> waiting
                    owe > 0 -> Reason("owe", "Take the cards, or play a card that passes them on.")
                    state.vars[DREW] != "1" && !noCards(state) -> Reason("draw_first", "Draw a card first; you can pass after that.")
                    else -> null
                }
                else -> GameRules.notInThisGame
            }
            else -> GameRules.notInThisGame
        }
    }

    private fun playable(s: GameState, p: String) = s.handOf(p)!!.cards.map { s.card(it.id) }.filter { canPlay(s, it) }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> = when (action.choice) {
        "next" -> counted(nextRound(state)) to Summary("next", action.by)
        "suit" -> counted(resume(state.withVar(CALLED, action.value).withVar(PHASE, "play"), action.by)) to Summary("suit", action.by)
        "swap" -> counted(resume(swap(state.withVar(PHASE, "play"), action.by, action.value!!), action.by)) to Summary("swap", action.by)
        else -> counted(nextTurn(state, nextFrom(state, action.by))) to Summary("pass", action.by)
    }

    /** Goes on with the effects of the card being resolved, after a choice. */
    private fun resume(s: GameState, by: String): GameState {
        val card = s.vars[CARD]?.toIntOrNull()?.let { s.card(it) } ?: return nextTurn(s, nextFrom(s, by))
        return effects(s, by, card, s.vars[FX]?.toIntOrNull() ?: 0, s.vars[ADV]?.toIntOrNull() ?: 1, s.vars[AGAIN] == "1")
    }

    private fun swap(state: GameState, a: String, b: String): GameState {
        val ha = state.handOf(a)!!; val hb = state.handOf(b)!!
        return state.withZone(ha.copy(cards = hb.cards)).withZone(hb.copy(cards = ha.cards)).withVar(LAST, "${name(state, a)} swapped hands with ${name(state, b)}.")
    }

    /**
     * Runs the effects of [card], played by [by], from effect [from]. [adv] is how many seats the turn moves on when
     * they're done (1, plus one for each player who misses a turn); [again] gives [by] another turn.
     */
    private fun effects(s0: GameState, by: String, card: Card, from: Int, adv0: Int, again0: Boolean): GameState {
        var s = s0; var adv = adv0; var again = again0
        val fx = special(card)?.effects.orEmpty()
        fun pause(phase: String, i: Int) = s.withVar(PHASE, phase).withVar(FX, (i + 1).toString()).withVar(CARD, card.id.toString())
            .withVar(ADV, adv.toString()).withVar(AGAIN, if (again) "1" else null)
        for (i in from until fx.size) {
            val e = fx[i]
            when (e.effect) {
                "skip" -> { val v = nextFrom(s, by, adv); adv++; s = s.withVar(LAST, "${name(s, v)} misses a turn.") }
                "reverse" -> {
                    s = s.withVar(DIR, if (s.vars[DIR] == "-1") "1" else "-1")
                    if (s.players.size == 2 && e.twoPlayers == "skip") { val v = nextFrom(s, by, adv); adv++; s = s.withVar(LAST, "${name(s, v)} misses a turn.") }
                    else s = s.withVar(LAST, "Play turns around.")
                }
                "draw" -> if (parts.stack != null) {
                    s = s.withVar(OWE, (owe(s) + e.count).toString())
                    s = s.withVar(LAST, "${name(s, nextFrom(s, by, adv))} must take ${owe(s)}, or pass them on.")
                } else {
                    val v = nextFrom(s, by, adv)!!
                    repeat(e.count) { s = drawInto(s, v) }
                    adv++
                    s = s.withVar(LAST, "${name(s, v)} draws ${e.count} and misses a turn.")
                }
                "choose-suit" -> return pause("suit", i)
                "swap-hands" -> when {
                    s.players.size == 2 -> s = swap(s, by, s.players.first { it.id != by }.id)
                    s.players.size > 2 -> return pause("swap", i)
                }
                "play-again" -> { again = true; s = s.withVar(LAST, "${name(s, by)} plays again.") }
                "everyone-draws" -> {
                    for (p in s.players) if (p.id != by) repeat(e.count) { s = drawInto(s, p.id) }
                    s = s.withVar(LAST, "Everyone else draws ${e.count}.")
                }
                "pass-hands" -> {
                    val d = when (e.direction) { "left" -> 1; "right" -> -1; else -> s.vars[DIR]?.toIntOrNull() ?: 1 }
                    val ids = s.players.map { it.id }
                    val hands = ids.map { s.handOf(it)!!.cards }
                    for ((k, p) in ids.withIndex()) s = s.withZone(s.handOf(ids[(k + d).mod(ids.size)])!!.copy(cards = hands[k]))
                    s = s.withVar(LAST, "Everyone passed their hand.")
                }
                "discard-matching" -> {
                    val suit = s.vars[CALLED] ?: info(card).suit
                    if (suit != null) {
                        val hand = s.handOf(by)!!
                        val (out, keep) = hand.cards.partition { info(s.card(it.id)).suit == suit }
                        if (out.isNotEmpty()) {
                            val d = s.zone(GameState.DISCARD)!!
                            // Under the card just played, so it stays on top.
                            s = s.withZone(hand.copy(cards = keep)).withZone(d.copy(cards = d.cards.dropLast(1) + out.map { it.copy(up = true) } + d.cards.last()))
                            s = s.withVar(LAST, "${name(s, by)} discarded ${out.size} more.")
                            if (keep.isEmpty()) return roundOver(s, by)
                        }
                    }
                }
            }
        }
        s = s.withVar(PHASE, "play").withVar(FX, null).withVar(CARD, null).withVar(ADV, null).withVar(AGAIN, null)
        return nextTurn(s, if (again) by else nextFrom(s, by, adv))
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        if (action is Action.Leave && state.turn != null && state.players.none { it.id == state.turn }) {
            val s = state.copy(turn = state.players.firstOrNull()?.id).withVar(DREW, null).withVar(PHASE, "play")
                .withVar(FX, null).withVar(CARD, null).withVar(ADV, null).withVar(AGAIN, null)
            return counted(if (s.players.size < 2 && !s.over) s.copy(over = true, turn = null, winners = s.players.map { it.id }) else s)
        }
        var s = state
        when (action) {
            is Action.Move -> {
                val c = s.card(action.cards.single())
                s = s.withVar(CALLED, null).withVar(LAST, null)
                s = if (s.handOf(action.by)!!.cards.isEmpty()) roundOver(s, action.by)
                    else effects(s, action.by, c, 0, 1, false)
            }
            is Action.Draw -> {
                val owe = owe(s)
                if (owe > 0) {
                    repeat(owe - 1) { s = drawInto(s, action.by) }
                    s = nextTurn(s.withVar(OWE, null).withVar(LAST, "${name(s, action.by)} took $owe."), nextFrom(s, action.by))
                } else {
                    s = s.withVar(DREW, "1")
                    val n = parts.draw.count.n
                    if (n == null) {
                        var guard = 200
                        while (guard-- > 0 && !canPlay(s, s.card(s.handOf(action.by)!!.cards.last().id)) && !noCards(s)) s = drawInto(s, action.by)
                    } else repeat(n - 1) { s = drawInto(s, action.by) }
                    if (!parts.draw.thenMayPlay) s = nextTurn(s, nextFrom(s, action.by))
                }
            }
            else -> {}
        }
        return counted(s)
    }

    // ---- Options, computer players, hints ----

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over) return emptyList()
        if (state.vars[PHASE] == "scored") return if (state.players.any { it.id == player }) listOf(Option("Next round", Action.Choose(player, "next"), primary = true)) else emptyList()
        if (state.turn != player) return emptyList()
        when (state.vars[PHASE]) {
            "suit" -> return suitsOf(state).map { Option(suitLabel(state, it), Action.Choose(player, "suit", it), primary = true) }
            "swap" -> return state.players.filter { it.id != player }.map {
                Option("Swap with ${it.name} (${state.handOf(it.id)?.cards?.size ?: 0})", Action.Choose(player, "swap", it.id), primary = true)
            }
        }
        val hand = state.handOf(player)!!.cards.map { state.card(it.id) }
        val drew = state.vars[DREW] == "1"
        val empty = noCards(state)
        val owe = owe(state)
        val ok = hand.filter { canPlay(state, it) }
        val playLocked = drew && !parts.draw.thenMayPlay
        val plays = hand.map { c ->
            val fits = c in ok && !playLocked
            Option("Play", Action.Move(player, listOf(c.id), GameState.DISCARD), fits, if (fits) null else "Doesn't fit: play ${need(state)}.", listOf(c.id), primary = fits)
        }
        if (owe > 0) return plays + Option("Take $owe", Action.Draw(player, GameState.DECK, GameState.handId(player)), !empty, if (empty) "The deck is empty." else null, primary = ok.isEmpty())
        val mayDraw = !drew && !empty && (parts.draw.mayDrawInstead || ok.isEmpty())
        val drawWhy = when { drew -> "You've drawn already."; empty -> "The deck is empty."; !mayDraw -> "You have a card that fits."; else -> null }
        return plays + listOf(
            Option("Draw", Action.Draw(player, GameState.DECK, GameState.handId(player)), mayDraw, drawWhy, primary = ok.isEmpty() && !drew),
            Option("Pass", Action.Choose(player, "pass"), drew || empty, if (drew || empty) null else "Draw a card first.", primary = drew && (ok.isEmpty() || playLocked)),
        )
    }

    private fun bestSuit(state: GameState, player: String): String =
        state.handOf(player)!!.cards.mapNotNull { state.card(it.id).takeIf { c -> !isWild(c) }?.let { c -> info(c).suit } }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: suitsOf(state).first()

    /** Plays a fitting plain card (action cards first when the next player is nearly out), keeps wilds for last. */
    override fun bot(state: GameState, player: String): Action? {
        if (state.over || state.turn != player) return null
        when (state.vars[PHASE]) {
            "suit" -> return Action.Choose(player, "suit", bestSuit(state, player))
            "swap" -> return Action.Choose(player, "swap", state.players.filter { it.id != player }.minBy { state.handOf(it.id)?.cards?.size ?: 99 }.id)
            "scored" -> return null
        }
        val hand = state.handOf(player)!!.cards.map { state.card(it.id) }
        val opts = options(state, player)
        val ok = hand.filter { c -> opts.any { it.enabled && it.cards == listOf(c.id) } }
        val nextHas = state.handOf(nextFrom(state, player) ?: player)?.cards?.size ?: 7
        val bySuit = hand.groupingBy { info(it).suit }.eachCount()
        val pick = ok.filter { !isWild(it) }.maxByOrNull {
            (if (special(it) != null && nextHas <= 2) 100 else 0) + (bySuit[info(it).suit] ?: 0) * 5 + (info(it).rank?.toIntOrNull() ?: 4)
        } ?: ok.firstOrNull()
        return when {
            pick != null -> Action.Move(player, listOf(pick.id), GameState.DISCARD)
            opts.any { it.action is Action.Draw && it.enabled } -> Action.Draw(player, GameState.DECK, GameState.handId(player))
            else -> Action.Choose(player, "pass")
        }
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over) return null
        if (state.vars[PHASE] == "scored") return Hint("Tap Next round when everyone's ready.")
        if (state.turn != player) return null
        when (state.vars[PHASE]) {
            "suit" -> return Hint("Call the ${noun(state)} you hold most of: ${suitWord(state, bestSuit(state, player))}.")
            "swap" -> {
                val least = state.players.filter { it.id != player }.minByOrNull { state.handOf(it.id)?.cards?.size ?: 99 }
                return Hint(least?.let { "${it.name} has the fewest cards. Swapping with them gets you closer to going out." } ?: "Pick a player.")
            }
        }
        val ok = playable(state, player)
        val plain = ok.filter { !isWild(it) }
        return when {
            owe(state) > 0 && ok.isNotEmpty() -> Hint("Pass the draw on with ${ok.joinToString { cardName(it) }}, or take ${owe(state)}.", ok.map { it.id })
            owe(state) > 0 -> Hint("Nothing passes it on. Take ${owe(state)}.")
            state.vars[DREW] == "1" && !parts.draw.thenMayPlay -> Hint("Pass.")
            plain.isNotEmpty() -> Hint("You can play ${plain.joinToString { cardName(it) }}. Keep wild cards for when you're stuck.", plain.map { it.id })
            ok.isNotEmpty() -> Hint("Only a wild card fits. Play it.", ok.map { it.id })
            state.vars[DREW] == "1" || noCards(state) -> Hint("Nothing fits. Pass.")
            else -> Hint("Nothing fits. Draw a card.")
        }
    }

    override fun badges(state: GameState): Map<String, String> {
        val a = parts.announce
        if (a.at == 0 || state.over || state.vars[PHASE] == "scored") return emptyMap()
        return state.players.mapNotNull { p -> if (state.handOf(p.id)?.cards?.size == a.at) p.id to a.text else null }.toMap()
    }

    override fun status(state: GameState, viewer: String?): String {
        val last = state.vars[LAST]?.let { "$it " }.orEmpty()
        if (state.over) return last + if (viewer in state.winners) "You win!" else "${state.winners.joinToString(" and ") { name(state, it) }} ${if (state.winners.size > 1) "win" else "wins"}!"
        if (state.vars[PHASE] == "scored") return "${last}Round ${state.vars[ROUND]} is over. Tap Next round."
        val turn = state.turn
        val called = state.vars[CALLED]?.let { " ${noun(state).replaceFirstChar { c -> c.uppercase() }}: ${suitWord(state, it)}." }.orEmpty()
        val way = if (state.vars[DIR] == "-1" && state.players.size > 2) " (reversed)" else ""
        return when (state.vars[PHASE]) {
            "suit" -> if (turn == viewer) "Choose a ${noun(state)}." else "${name(state, turn)} is choosing a ${noun(state)}."
            "swap" -> if (turn == viewer) "Choose whom to swap hands with." else "${name(state, turn)} is choosing whom to swap with."
            else -> if (turn == viewer) "${last}Your turn$way: play ${need(state)}.$called" else "$last${name(state, turn)}'s turn$way.$called"
        }
    }

    // ---- The guide, written from the parts ----

    override val guide: List<GuideSection> = buildList {
        val rules = pack.rules[pack.lang] ?: pack.rules.values.firstOrNull()
        if (rules != null) add(GuideSection("Rules", rules, markdown = true))
        add(GuideSection("Goal", "Be the first to play every card in your hand."))
        val by = parts.match.by
        add(GuideSection("Your turn", "Play one card onto the pile that matches the top card's " +
            (if (by.size == 2) "suit or rank" else by.single()) + "." + if (parts.cards.any { it.wild }) " Wild cards go on anything." else ""))
        if (parts.cards.isNotEmpty()) add(GuideSection("Special cards", parts.cards.joinToString("\n") { "- ${describe(it.cards)}: ${describeCard(it)}" }, markdown = true))
        parts.stack?.let { add(GuideSection("Passing it on", "When you're told to draw, you may play a card that makes others draw instead, adding to the total for the next player.")) }
        val n = parts.draw.count.n
        add(GuideSection("Can't play?", (if (n == null) "Draw until you get a card that fits." else "Draw ${if (n == 1) "a card" else "$n cards"}.") +
            (if (parts.draw.thenMayPlay) " Then you may play a card that fits, or pass." else " Then your turn ends.") +
            (if (parts.draw.mayDrawInstead) " You may draw even when you could play." else " You can only draw when nothing fits.")))
        add(GuideSection("Winning", when {
            score.goal != null && score.kind == "points" -> "Going out scores the points of everyone else's cards. The first to ${score.goal} wins."
            score.goal != null -> "When someone goes out, everyone else adds up the cards they hold. When someone reaches ${score.goal}, the lowest total wins."
            score.rounds != null && score.kind == "points" -> "Going out scores the points of everyone else's cards. After ${score.rounds} rounds, the highest total wins."
            score.rounds != null -> "When someone goes out, everyone else adds up the cards they hold. After ${score.rounds} rounds, the lowest total wins."
            score.kind == "points" -> "The first out wins, and scores the points of everyone else's cards."
            else -> "The first player with no cards left wins."
        }))
        add(GuideSection("Made by", "${pack.manifest.author.name}. ${pack.manifest.license}." + (pack.manifest.versionName?.let { " Version $it." } ?: "")))
    }

    private fun describe(sel: Selector): String {
        val bits = buildList {
            sel.card?.let { add(it.joinToString(" or ")) }
            sel.rank?.let { r -> add(r.joinToString(" or ") { id -> rankName(id) }) }
            sel.suit?.let { add("of " + it.joinToString(" or ")) }
            if (sel.joker == true) add("Jokers")
        }
        return bits.joinToString(" ").replaceFirstChar { it.uppercase() }
    }

    private fun rankName(id: String): String {
        when (id) { "skip" -> return "Skip"; "reverse" -> return "Reverse"; "draw2" -> return "Draw 2"; "wild" -> return "Wild"; "wild4" -> return "Wild Draw 4"; "swap" -> return "Swap" }
        for (d in pack.decks.values) d.ranks.firstOrNull { it.id == id }?.let { return it.name?.get(pack.lang, pack.lang) ?: it.label }
        return when (id) { "A" -> "Aces"; "J" -> "Jacks"; "Q" -> "Queens"; "K" -> "Kings"; "joker" -> "Jokers"; else -> "${id}s" }
    }

    private fun describeCard(c: SpecialCard): String = (listOfNotNull(if (c.wild) "wild" else null) + c.effects.map { e ->
        when (e.effect) {
            "skip" -> "the next player misses a turn"
            "reverse" -> "play turns the other way" + if (e.twoPlayers == "skip") " (with two players, the other misses a turn)" else ""
            "draw" -> "the next player draws ${e.count}" + if (parts.stack != null) " unless they pass it on" else " and misses a turn"
            "choose-suit" -> "you call the suit to follow"
            "swap-hands" -> "you trade hands with a player you choose"
            "play-again" -> "you play again"
            "everyone-draws" -> "everyone else draws ${e.count}"
            "pass-hands" -> "everyone passes their hand " + when (e.direction) { "left" -> "to the left"; "right" -> "to the right"; else -> "on, the way play goes" }
            "discard-matching" -> "you also discard every card of that suit from your hand"
            else -> e.effect
        }
    }).joinToString("; ").replaceFirstChar { it.uppercase() } + "."

    companion object {
        const val PHASE = "phase"
        const val CALLED = "called"
        const val DIR = "dir"
        const val DREW = "drew"
        const val FX = "fx"
        const val CARD = "card"
        const val ADV = "adv"
        const val AGAIN = "again"
        const val OWE = "owe"
        const val LAST = "last"
        const val ROUND = "round"
        const val FIRST = "first"
    }
}
