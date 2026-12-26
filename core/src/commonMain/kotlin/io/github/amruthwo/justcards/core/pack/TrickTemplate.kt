// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Card
import io.github.amruthwo.justcards.core.Decks
import io.github.amruthwo.justcards.core.GameRules
import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name
import io.github.amruthwo.justcards.core.GameRules.suitName
import io.github.amruthwo.justcards.core.GameRules.suitSymbol
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Games
import io.github.amruthwo.justcards.core.GuideSection
import io.github.amruthwo.justcards.core.Hint
import io.github.amruthwo.justcards.core.Option
import io.github.amruthwo.justcards.core.Reason
import io.github.amruthwo.justcards.core.Suit
import io.github.amruthwo.justcards.core.Summary
import io.github.amruthwo.justcards.core.TrickGame
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The trick-taking template, `tricks@1` (docs/jcdx-format.md section 13.9): a pack sets up the app's trick engine
 * (TrickGame, the one Hearts, Spades, Oh Hell! and King run on) from parts. Oh Hell! written as parts plays exactly as
 * the built-in game does (TricksTemplateTest).
 */

@Serializable
data class TrickHands(val cards: DealCount = DealCount(null), val then: String = "same")

@Serializable
data class TrickTrump(val kind: String = "none", val suit: String? = null, val by: String? = null, val first: String = "turn-up")

/** `first`: "left-of-dealer", "trump-chooser", or a selector (whoever holds it leads it). */
@Serializable
data class TrickLead(val first: JsonElement? = null, val breaks: String? = null) {
    val firstWord: String? get() = (first as? JsonPrimitive)?.takeIf { it.isString }?.content ?: if (first == null) "left-of-dealer" else null
    val firstCard: Selector? get() = (first as? JsonObject)?.let { PackReader.json.decodeFromJsonElement(Selector.serializer(), it) }
}

@Serializable
data class TrickBid(val kind: String = "exact", val hook: Boolean = false)

@Serializable
data class PenaltyCards(val cards: Selector, val points: Int)

@Serializable
data class TrickScore(
    val kind: String = "tricks",
    val per: Int = 1, val over: Int = 0,
    val made: Int = 10, val perTrick: Int = 1, val missed: String = "zero",
    val cards: List<PenaltyCards> = emptyList(), val moon: Boolean = false,
    val goal: Int? = null, val rounds: Int? = null,
)

@Serializable
data class TricksParts(
    val remove: List<Selector> = emptyList(),
    val hands: TrickHands = TrickHands(),
    val trump: TrickTrump = TrickTrump(),
    val lead: TrickLead = TrickLead(),
    val partners: Boolean = false,
    val bid: TrickBid? = null,
    val score: TrickScore = TrickScore(),
)

object Tricks {
    const val TEMPLATE = "tricks@1"
    const val FEATURE = "rules:tricks@1"
    val suits = listOf("S", "H", "D", "C")
    val ranks = listOf("A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K")

    fun parts(o: JsonObject?): TricksParts = PackReader.json.decodeFromJsonElement(TricksParts.serializer(), o ?: JsonObject(emptyMap()))

    fun matches(sel: Selector, c: Card): Boolean {
        if (c.suit == null) return false
        if (sel.suit != null && c.suit.name.first().toString() !in sel.suit) return false
        if (sel.rank != null && c.rank.label !in sel.rank) return false
        return !sel.empty
    }

    /** The standard deck without the cards [p] removes. */
    fun deck(p: TricksParts) = Decks.standard().filter { c -> p.remove.none { matches(it, c) } }

    /** Cards per hand, deal by deal, for [players] at the table. */
    fun schedule(p: TricksParts, players: Int): List<Int> {
        val size = deck(p).size
        val base = (p.hands.cards.forPlayers(players) ?: (size / players)).coerceIn(1, maxOf(1, size / players))
        return when (p.hands.then) {
            "one-less" -> (base downTo 1).toList()
            "down-up" -> (base downTo 1).toList() + (2..base).toList()
            else -> listOf(base)
        }
    }

    /** The problems with [p] for a game of [players], as sentences, or none. */
    fun problems(p: TricksParts, players: IntRange): List<String> = buildList {
        fun sel(s: Selector, w: String) {
            if (s.empty || s.card != null || s.joker != null) add("$w: in $TEMPLATE a card choice names a suit (S H D C) and/or a rank (A 2 ... K).")
            s.suit?.forEach { if (it !in suits) add("$w: \"$it\" isn't a suit (S, H, D or C).") }
            s.rank?.forEach { if (it !in ranks) add("$w: \"$it\" isn't a rank (A, 2 to 10, J, Q, K).") }
        }
        p.remove.forEachIndexed { i, s -> sel(s, "parts.remove[$i]") }
        val size = deck(p).size
        if (size < 8) add("parts.remove leaves fewer than 8 cards.")
        if (players.first < 2 || players.last > 7) add("players: a $TEMPLATE game is for 2 to 7 players.")
        if (p.partners && (players.first != 4 || players.last != 4)) add("parts.partners needs exactly 4 players.")
        if (p.hands.then !in listOf("same", "one-less", "down-up")) add("parts.hands.then must be \"same\", \"one-less\" or \"down-up\".")
        for (n in players) {
            val c = p.hands.cards.forPlayers(n)
            if (c != null && (c < 1 || c * n > size)) { add("parts.hands: $n players can't each have ${c} cards from $size."); break }
        }
        val t = p.trump
        when (t.kind) {
            "none", "turn-up", "rotate" -> {}
            "suit" -> if (t.suit !in suits) add("parts.trump: a trump suit is S, H, D or C.")
            "chosen" -> {
                if (t.by != "dealer" && t.by != "most-tricks") add("parts.trump.by must be \"dealer\" or \"most-tricks\".")
                if (t.first != "turn-up" && t.first != "none") add("parts.trump.first must be \"turn-up\" or \"none\".")
            }
            else -> add("parts.trump.kind must be \"none\", \"suit\", \"turn-up\", \"rotate\" or \"chosen\".")
        }
        val l = p.lead
        when {
            l.firstCard != null -> sel(l.firstCard!!, "parts.lead.first")
            l.firstWord == "trump-chooser" -> if (t.kind != "chosen") add("parts.lead.first \"trump-chooser\" needs \"trump\": {\"kind\": \"chosen\"}.")
            l.firstWord != "left-of-dealer" -> add("parts.lead.first must be \"left-of-dealer\", \"trump-chooser\" or a card choice.")
        }
        l.breaks?.let { if (it !in suits) add("parts.lead.breaks must be a suit (S, H, D or C).") }
        p.bid?.let { if (it.kind != "exact") add("parts.bid.kind must be \"exact\" in $TEMPLATE.") }
        val s = p.score
        when (s.kind) {
            "tricks" -> if (s.per < 1 || s.over < 0) add("parts.score: per must be 1 or more and over 0 or more.")
            "bid" -> if (p.bid == null) add("parts.score \"bid\" needs bidding (parts.bid).")
            "penalty" -> {
                if (s.cards.isEmpty()) add("parts.score \"penalty\" needs cards with points.")
                s.cards.forEachIndexed { i, c -> sel(c.cards, "parts.score.cards[$i]"); if (c.points !in -100..100) add("parts.score.cards[$i]: points must be -100 to 100.") }
            }
            "knockout" -> {
                if (p.hands.then != "one-less") add("parts.score \"knockout\" needs \"hands\": {\"then\": \"one-less\"}.")
                if (s.goal != null || s.rounds != null) add("parts.score \"knockout\" has no goal or rounds.")
                if (p.partners) add("parts.score \"knockout\" can't be played in partners.")
            }
            else -> add("parts.score.kind must be \"tricks\", \"bid\", \"penalty\" or \"knockout\".")
        }
        if (p.bid != null && s.kind != "bid") add("parts.bid needs \"score\": {\"kind\": \"bid\"}.")
        if (p.bid != null && p.partners) add("parts.bid can't be played in partners in $TEMPLATE.")
        if (s.missed != "zero" && s.missed != "minus") add("parts.score.missed must be \"zero\" or \"minus\".")
        if (s.goal != null && s.rounds != null) add("parts.score: give goal or rounds, not both.")
        s.goal?.let { if (it !in 1..10000) add("parts.score.goal must be 1 to 10000.") }
        s.rounds?.let { if (it !in 1..100) add("parts.score.rounds must be 1 to 100.") }
    }

    /** How to play, written from the parts. */
    fun guide(p: TricksParts): List<GuideSection> = buildList {
        val sched = when (p.hands.then) { "one-less" -> " Each hand after that has one card fewer, down to one."; "down-up" -> " Each hand after that has one card fewer, down to one, then they grow back."; else -> "" }
        val c = p.hands.cards
        add(GuideSection("The deal", (if (c.all) "All the cards are dealt out evenly." else if (c.varies) "The number of cards each depends on how many play." else "Everyone gets ${c.n} cards.") + sched +
            (if (p.remove.isNotEmpty()) " Some cards are taken out of the deck first (see the rules above)." else "")))
        val t = p.trump
        add(GuideSection("Trump", when (t.kind) {
            "suit" -> "${suitName(suitOf(t.suit)!!).replaceFirstChar { it.uppercase() }} are always trump: any trump beats every card of the other suits."
            "turn-up" -> "After the deal, the next card is turned up and its suit is trump. If every card was dealt, the dealer's last card is shown and its suit is trump."
            "rotate" -> "Trump changes each hand: hearts, diamonds, clubs, spades, then a hand with no trump."
            "chosen" -> (if (t.by == "dealer") "The dealer looks at their cards and chooses trump." else "The player who took the most tricks last hand chooses trump after the deal (a tie goes to the tied player nearest the dealer's left).") +
                (if (t.by == "most-tricks") if (t.first == "turn-up") " In the first hand, a card is turned up for trump." else " The first hand has no trump." else "")
            else -> "There is no trump: the highest card of the suit led takes the trick."
        }))
        if (p.bid != null) add(GuideSection("Bidding", "After the deal, starting left of the dealer, everyone says how many tricks they'll take." +
            if (p.bid.hook) " The dealer bids last and can't make the bids add up to the number of cards in a hand, so somebody will always miss." else ""))
        val first = p.lead.firstCard?.let { "Whoever holds ${selName(it)} leads it to the first trick." }
            ?: if (p.lead.firstWord == "trump-chooser") "The player who chose trump leads the first trick (left of the dealer when trump was turned up)." else "The player left of the dealer leads the first trick."
        val breaks = p.lead.breaks?.let { " ${suitName(suitOf(it)!!).replaceFirstChar { c -> c.uppercase() }} can't be led until one has been played, unless you hold nothing else." }.orEmpty()
        add(GuideSection("Tricks", "$first Follow the suit led if you can; if you can't, play anything. The highest trump, or else the highest card of the suit led, takes the trick, and its winner leads next. Aces are high.$breaks" +
            if (p.partners) " You play in partners: the player across from you is on your side, and your tricks count together." else ""))
        val s = p.score
        val end = when { s.goal != null -> " The game ends when someone reaches ${s.goal}."; s.rounds != null -> " The game lasts ${s.rounds} hands."; p.hands.then != "same" -> " The game ends after the last hand."; else -> " One hand is a game." }
        add(GuideSection("Scoring", when (s.kind) {
            "bid" -> "Take exactly your bid and score ${s.made} plus ${if (s.perTrick == 1) "your bid" else "${s.perTrick} for each trick bid"}." +
                (if (s.missed == "minus") " Miss and lose ${s.perTrick} for each trick you're off." else " Miss it, over or under, and score nothing for the hand.") + end + " Highest score wins."
            "penalty" -> "Each card you take counts against you: " + s.cards.joinToString("; ") { "${selName(it.cards)} ${it.points}" } + "." +
                (if (s.moon) " Take every one of them and you score nothing, while everyone else scores the lot." else "") + end + " Lowest score wins."
            "knockout" -> "Take no tricks in a hand and you're out. The last player left wins, or whoever takes the trick in the one-card hand."
            else -> (if (s.over > 0) "Score ${s.per} for each trick over ${s.over}." else "Score ${s.per} for each trick you take.") + end + " Highest score wins."
        }))
    }

    fun suitOf(letter: String?): Suit? = TrickGame.suitOf(letter)

    fun selName(s: Selector): String {
        val suit = s.suit?.joinToString(" or ") { suitName(suitOf(it)!!) }
        val rank = s.rank?.joinToString(" or ") { when (it) { "A" -> "ace"; "K" -> "king"; "Q" -> "queen"; "J" -> "jack"; else -> it } }
        return when {
            suit != null && rank != null -> "the $rank of $suit"
            suit != null -> "each of the $suit"
            else -> "each $rank"
        }
    }
}

/** A pack's trick-taking game on `tricks@1`. */
class PackTrickGame(val pack: Pack) : TrickGame() {
    val parts: TricksParts = Tricks.parts(pack.game!!.parts)
    private val score = parts.score

    override val id = pack.gameId
    override val name = pack.name()
    override val players = pack.manifest.players?.let { it.min..it.max } ?: 2..7
    override val fillTo = 4.coerceIn(players.first, players.last)
    override val group = Games.TRICKS
    override val target = 0
    override val partners = parts.partners
    override val scoreLabel = if (score.kind == "knockout") "" else "points"
    override val blurb = pack.manifest.summary?.get(pack.lang, pack.lang) ?: "Follow suit and take tricks."
    override val guide: List<GuideSection> = buildList {
        val rules = pack.rules[pack.lang] ?: pack.rules.values.firstOrNull()
        if (rules != null) add(GuideSection("Rules", rules, markdown = true))
        addAll(Tricks.guide(parts))
        val m = pack.manifest
        add(GuideSection("Made by", "${m.author.name}. ${m.license}." + (m.versionName?.let { " Version $it." } ?: "")))
    }
    override val markLastDealt = parts.trump.kind == "turn-up" || parts.trump.first == "turn-up"

    private val cards = Tricks.deck(parts)

    /** Knockout Whist keeps no score (who's still in is the score), so clients show none. */
    override fun setup(seed: Long, players: List<io.github.amruthwo.justcards.core.Player>): GameState =
        super.setup(seed, players).let { if (score.kind == "knockout") it.copy(scores = emptyMap()) else it }
    override fun deck(): List<Card> = cards

    companion object {
        const val BID = "bid"
        const val CHOOSE = "choose"
        /** Who chooses trump next hand (most tricks), kept from hand to hand. */
        const val CHOOSER = "chooser"
        /** Who chose trump this hand. */
        const val CHOSE = "chose"
        /** The dealer's card turned up for trump, when every card was dealt. */
        const val TURNUP = "turnup"
        fun bidKey(p: String) = "bid:$p"
        fun outKey(p: String) = "out:$p"
    }

    fun bidOf(s: GameState, p: String) = s.vars[bidKey(p)]?.toIntOrNull()
    fun out(s: GameState, p: String) = s.vars[outKey(p)] == "1"
    fun schedule(s: GameState) = Tricks.schedule(parts, s.players.size)
    private fun round(s: GameState) = s.vars[ROUND]?.toIntOrNull() ?: 1
    override fun cardsFor(s: GameState): Int = schedule(s).let { it[(round(s) - 1).coerceIn(0, it.size - 1)] }
    override fun keeps(key: String) = key == CHOOSER || key.startsWith("out:")
    override fun sitsOut(s: GameState, p: String) = out(s, p)
    override fun dealtTo(s: GameState, p: String) = !out(s, p)
    private fun points(c: Card) = score.cards.firstOrNull { Tricks.matches(it.cards, c) }?.points ?: 0
    private fun leftOfDealer(s: GameState) = nextActive(s, dealer(s))

    // ------------------------------------------------------------------ the hand starts

    override fun startHand(s: GameState): GameState {
        val t = parts.trump
        return when (t.kind) {
            "suit" -> afterTrump(s.withVar(TRUMP, t.suit))
            "turn-up" -> afterTrump(turnUp(s))
            "rotate" -> afterTrump(listOf("H", "D", "C", "S", null)[(round(s) - 1) % 5].let { if (it == null) s else s.withVar(TRUMP, it) })
            "chosen" -> {
                val chooser = if (t.by == "dealer") dealer(s) else s.vars[CHOOSER]
                if (chooser == null || out(s, chooser)) afterTrump(if (t.first == "turn-up") turnUp(s) else s)
                else s.withVar(PHASE, CHOOSE).withVar(CHOSE, chooser).copy(turn = chooser)
            }
            else -> afterTrump(s)
        }
    }

    /** Turns up the next card of the deck for trump, or shows the dealer's last card when every card was dealt. */
    private fun turnUp(s: GameState): GameState {
        val deck = s.zone(GameState.DECK)!!
        if (deck.cards.isEmpty()) {
            val id = s.vars[LAST_DEALT]?.toIntOrNull() ?: return s
            return s.withVar(TRUMP, letter(s.card(id).suit!!)).withVar(TURNUP, id.toString())
        }
        val top = deck.cards.last()
        return s.withZone(deck.copy(cards = deck.cards.dropLast(1) + top.copy(up = true))).withVar(TRUMP, letter(s.card(top.id).suit!!))
    }

    private fun afterTrump(s: GameState): GameState =
        if (parts.bid != null) s.withVar(PHASE, BID).copy(turn = leftOfDealer(s))
        else s.withVar(PHASE, PLAY).copy(turn = firstLeader(s))

    private fun firstLeader(s: GameState): String? {
        parts.lead.firstCard?.let { sel ->
            val holder = active(s).firstOrNull { p -> hand(s, p).any { Tricks.matches(sel, it) } }
            return holder ?: leftOfDealer(s)
        }
        if (parts.lead.firstWord == "trump-chooser") s.vars[CHOSE]?.let { return it }
        return leftOfDealer(s)
    }

    // ------------------------------------------------------------------ choosing trump and bidding

    /** The bid the dealer may not make, or null for the others. */
    fun hook(s: GameState, p: String): Int? {
        if (parts.bid?.hook != true || p != dealer(s)) return null
        val others = s.players.filter { it.id != p }.sumOf { bidOf(s, it.id) ?: 0 }
        return (cardsFor(s) - others).takeIf { it >= 0 }
    }

    override fun checkPhase(s: GameState, a: Action): Reason? {
        when (s.vars[PHASE]) {
            CHOOSE -> {
                if (a.by != s.turn) return GameRules.notYourTurn
                if (a !is Action.Choose || a.choice != "trump") return Reason("choose_trump", "Choose the trump suit first.")
                if (a.value !in Tricks.suits) return Reason("bad_trump", "Choose spades, hearts, diamonds or clubs.")
                return null
            }
            BID -> {
                if (a.by != s.turn) return GameRules.notYourTurn
                if (a !is Action.Choose || a.choice != "bid") return Reason("bid_first", "Bid first: how many tricks will you take?")
                val n = a.value?.toIntOrNull() ?: return Reason("bad_bid", "Bid a number of tricks.")
                if (n !in 0..cardsFor(s)) return Reason("bad_bid", "Bid from 0 to ${cardsFor(s)}.")
                if (n == hook(s, a.by)) return Reason("hook", "As dealer you can't bid $n: the bids would add up to ${cardsFor(s)}, and someone has to miss.")
                return null
            }
        }
        return GameRules.notInThisGame
    }

    override fun choosePhase(s: GameState, a: Action.Choose): Pair<GameState, Summary>? {
        if (a.choice == "trump" && s.vars[PHASE] == CHOOSE) return afterTrump(s.withVar(TRUMP, a.value)) to Summary("trump", a.by)
        if (a.choice != "bid" || s.vars[PHASE] != BID) return null
        var next = s.withVar(bidKey(a.by), a.value)
        val all = active(next).all { bidOf(next, it) != null }
        next = if (all) next.withVar(PHASE, PLAY).copy(turn = firstLeader(next)) else next.copy(turn = nextActive(next, a.by))
        return next to Summary("bid", a.by)
    }

    override fun optionsPhase(s: GameState, p: String): List<Option> {
        if (s.turn != p) return emptyList()
        return when (s.vars[PHASE]) {
            CHOOSE -> {
                val best = bestSuit(s, p)
                listOf(Suit.SPADES, Suit.HEARTS, Suit.DIAMONDS, Suit.CLUBS).map {
                    Option("${suitSymbol(it)} ${suitName(it).replaceFirstChar { c -> c.uppercase() }}", Action.Choose(p, "trump", letter(it)), primary = it == best)
                }
            }
            BID -> {
                val suggest = estimate(s, p)
                val banned = hook(s, p)
                (0..cardsFor(s)).map { n ->
                    Option("$n", Action.Choose(p, "bid", "$n"), n != banned, if (n == banned) "The bids can't add up to ${cardsFor(s)}." else null, primary = n == suggest)
                }
            }
            else -> emptyList()
        }
    }

    override fun hintPhase(s: GameState, p: String): Hint? {
        if (s.turn != p) return null
        return when (s.vars[PHASE]) {
            CHOOSE -> Hint("Choose the suit you hold most of, with high cards: ${suitName(bestSuit(s, p))}.")
            BID -> Hint("Count aces, high trumps and kings you can protect. That's about ${estimate(s, p)}." + hook(s, p)?.let { " You can't bid $it." }.orEmpty())
            else -> null
        }
    }

    override fun statusPhase(s: GameState, viewer: String?): String = when (s.vars[PHASE]) {
        CHOOSE -> if (s.turn == viewer) "Choose trump for this hand." else "${name(s, s.turn)} is choosing trump."
        BID -> {
            val t = trump(s)?.let { " Trump: ${suitSymbol(it)}." }.orEmpty()
            val bids = s.players.sumOf { bidOf(s, it.id) ?: 0 }
            val cards = cardsFor(s)
            if (s.turn == viewer) "Your bid: $cards card${if (cards == 1) "" else "s"}, bids so far $bids.$t" else "${name(s, s.turn)} is bidding.$t"
        }
        else -> ""
    }

    override fun badgePhase(s: GameState, p: String): String? {
        if (out(s, p)) return "out"
        if (s.vars[PHASE] == CHOOSE) return if (s.turn == p) "choosing trump" else null
        if (parts.bid == null) return null
        val b = bidOf(s, p)
        return when {
            s.vars[PHASE] == BID -> b?.let { "bid $it" } ?: if (s.turn == p) "bidding" else null
            b == null -> null
            else -> "bid $b · took ${tricksTaken(s, p)}"
        }
    }

    // ------------------------------------------------------------------ rules of play

    override fun leadRule(s: GameState, p: String, c: Card, hand: List<Card>): Reason? {
        val sel = parts.lead.firstCard
        if (sel != null && firstTrick(s)) {
            val must = hand.filter { Tricks.matches(sel, it) }
            if (must.isNotEmpty() && c !in must) return Reason("lead_card", "Lead ${cardName(must.first())} to the first trick.")
        }
        val b = parts.lead.breaks?.let { Tricks.suitOf(it) } ?: return null
        if (c.suit == b && s.vars[BROKEN] != "1" && hand.any { it.suit != b })
            return Reason("not_broken", "You can't lead ${suitName(b)} until one has been played.")
        return null
    }

    override fun onPlayed(s: GameState, p: String, c: Card): GameState =
        if (parts.lead.breaks != null && c.suit == Tricks.suitOf(parts.lead.breaks)) s.withVar(BROKEN, "1") else s

    // ------------------------------------------------------------------ scoring

    override fun scoreHand(s: GameState): GameState {
        val scores = s.scores.toMutableMap()
        var next = s
        val words: String
        val ids = s.players.map { it.id }
        fun add(p: String, d: Int) { scores[p] = (scores[p] ?: 0) + d }
        when (score.kind) {
            "bid" -> words = active(s).joinToString("; ") { p ->
                val bid = bidOf(s, p) ?: 0
                val took = tricksTaken(s, p)
                val got = if (bid == took) score.made + score.perTrick * bid else if (score.missed == "minus") -score.perTrick * kotlin.math.abs(bid - took) else 0
                add(p, got)
                "${name(s, p)} ${if (bid == took) "made $bid, +$got" else "bid $bid, took $took" + if (got != 0) ", $got" else ""}"
            }
            "penalty" -> {
                val sides = if (partners) listOf(teamOf(s, 0), teamOf(s, 1)) else ids.map { listOf(it) }
                val pts = sides.map { side -> side.sumOf { p -> taken(s, p).sumOf { points(it) } } }
                val all = cards.sumOf { points(it) }
                val moon = if (score.moon && all > 0) sides.indices.firstOrNull { i -> pts[i] == all && sides[i].sumOf { p -> taken(s, p).count { points(it) != 0 } } == cards.count { points(it) != 0 } } else null
                words = sides.indices.joinToString("; ") { i ->
                    val got = if (moon == null) pts[i] else if (i == moon) 0 else all
                    sides[i].forEach { add(it, got) }
                    "${sides[i].joinToString(" and ") { name(s, it) }} ${if (i == moon) "took them all!" else "+$got"}"
                }
            }
            "knockout" -> {
                val gone = active(s).filter { tricksTaken(s, it) == 0 }
                gone.forEach { next = next.withVar(outKey(it), "1") }
                words = if (gone.isEmpty()) "Everyone took a trick." else gone.joinToString(" and ") { name(s, it) } + (if (gone.size == 1) " took no tricks and is out." else " took no tricks and are out.")
            }
            else -> {
                val sides = if (partners) listOf(teamOf(s, 0), teamOf(s, 1)) else ids.map { listOf(it) }
                words = sides.joinToString("; ") { side ->
                    val took = side.sumOf { tricksTaken(s, it) }
                    val got = score.per * maxOf(0, took - score.over)
                    side.forEach { add(it, got) }
                    "${side.joinToString(" and ") { name(s, it) }} took $took, +$got"
                }
            }
        }
        // Who chooses trump next hand: most tricks, ties to the tied player nearest the dealer's left.
        if (parts.trump.kind == "chosen" && parts.trump.by == "most-tricks") {
            val from = seat(s, dealer(s)) + 1
            val order = ids.indices.map { ids[(from + it) % ids.size] }.filter { !out(next, it) }
            order.maxByOrNull { tricksTaken(s, it) }?.let { best -> next = next.withVar(CHOOSER, order.first { tricksTaken(s, it) == tricksTaken(s, best) }) }
        }
        next = next.copy(scores = scores).withVar(RESULT, "$words.".replace("..", "."))
        val last = parts.hands.then != "same" && round(s) >= schedule(s).size
        if (score.kind == "knockout") {
            val left = active(next)
            if (left.size <= 1 || last) {
                val winners = if (left.size == 1) left else left.filter { tricksTaken(s, it) == left.maxOf { p -> tricksTaken(s, p) } }
                next = next.copy(over = true, winners = winners)
            }
            return next
        }
        val low = score.kind == "penalty"
        val ended = when {
            score.goal != null -> scores.values.any { it >= score.goal } || last
            score.rounds != null -> round(s) >= score.rounds || last
            else -> last || parts.hands.then == "same"
        }
        if (ended) {
            val best = if (low) scores.values.min() else scores.values.max()
            next = next.copy(over = true, winners = scores.filterValues { it == best }.keys.toList())
        }
        return next
    }

    // ------------------------------------------------------------------ computer players

    private fun bestSuit(s: GameState, p: String): Suit =
        listOf(Suit.SPADES, Suit.HEARTS, Suit.DIAMONDS, Suit.CLUBS).maxBy { suit -> hand(s, p).filter { it.suit == suit }.let { it.size * 20 + it.sumOf { c -> high(c.rank) } } }

    /** Likely tricks (as Oh Hell!'s computer players count them); never the banned bid. */
    fun estimate(s: GameState, p: String): Int {
        val h = hand(s, p)
        val t = trump(s)
        var e = 0.0
        val bySuit = h.groupBy { it.suit!! }
        for ((suit, cs) in bySuit) {
            val ranks = cs.map { high(it.rank) }
            if (suit == t) {
                e += ranks.count { it >= 12 } * 0.9 + (cs.size - 2).coerceAtLeast(0) * 0.5
            } else {
                if (14 in ranks) e += 0.85
                if (13 in ranks && cs.size >= 2) e += 0.5
            }
        }
        val trumps = bySuit[t]?.size ?: 0
        if (trumps >= 2) e += Suit.standard.count { it != t && (bySuit[it]?.size ?: 0) == 0 } * 0.5
        val cards = cardsFor(s)
        var n = (e * (if (cards <= 3) 0.8 else 1.0)).let { kotlin.math.round(it).toInt() }.coerceIn(0, cards)
        if (n == hook(s, p)) n = if (n > 0 && e < n) n - 1 else if (n < cards) n + 1 else n - 1
        return n
    }

    override fun botPhase(s: GameState, p: String): Action? = when {
        s.turn != p -> null
        s.vars[PHASE] == CHOOSE -> Action.Choose(p, "trump", letter(bestSuit(s, p)))
        s.vars[PHASE] == BID -> Action.Choose(p, "bid", estimate(s, p).toString())
        else -> null
    }

    override fun pick(s: GameState, p: String): Card = when (score.kind) {
        "penalty" -> dodge(s, p)
        "bid" -> playToWin(s, p, wantTricks = tricksTaken(s, p) < (bidOf(s, p) ?: 0))
        else -> playToWin(s, p)
    }

    /** Keep clear of penalty cards: lead low, duck under the winning card, and throw the worst card when void. */
    private fun dodge(s: GameState, p: String): Card {
        val options = legal(s, p)
        val w = winning(s)
        val led = ledSuit(s)
        fun rank(c: Card) = high(c.rank)
        if (w == null || led == null) return options.filter { points(it) == 0 }.minByOrNull { rank(it) } ?: options.minBy { rank(it) }
        if (hand(s, p).any { suitOf(s, it) == led }) {
            val under = options.filter { power(s, it, led) < power(s, w.second, led) }
            val last = order(s).size == active(s).size - 1
            val trickPoints = current(s).sumOf { points(it) }
            return when {
                last && trickPoints <= 0 -> options.filter { points(it) <= 0 }.maxByOrNull { rank(it) } ?: options.minBy { points(it) }
                under.isNotEmpty() -> under.maxBy { rank(it) }
                else -> options.filter { points(it) <= 0 }.maxByOrNull { rank(it) } ?: options.minBy { points(it) }
            }
        }
        return options.maxWith(compareBy<Card>({ points(it) }, { rank(it) }))
    }

    override fun why(s: GameState, p: String, c: Card): String {
        if (score.kind == "penalty") return if (points(c) > 0 && ledSuit(s) != null && hand(s, p).none { suitOf(s, it) == ledSuit(s) }) "Get rid of a penalty card while you can't follow." else "Keep clear of penalty cards."
        val bid = bidOf(s, p) ?: return super.why(s, p, c)
        val took = tricksTaken(s, p)
        return when {
            took >= bid -> "You have your $bid, so try not to take more."
            else -> "You need ${bid - took} more trick${if (bid - took == 1) "" else "s"}. " + super.why(s, p, c)
        }.trim()
    }

    override fun status(state: GameState, viewer: String?): String {
        val base = super.status(state, viewer)
        if (state.vars[PHASE] != PLAY) return base
        val shown = state.vars[TURNUP]?.toIntOrNull()?.takeIf { firstTrick(state) }?.let { " The dealer's ${cardName(state.card(it))} set trump." }.orEmpty()
        val sched = schedule(state)
        if (sched.size == 1) return base + shown
        val cards = cardsFor(state)
        return "$base$shown Hand ${round(state)} of ${sched.size}, $cards card${if (cards == 1) "" else "s"}."
    }
}
