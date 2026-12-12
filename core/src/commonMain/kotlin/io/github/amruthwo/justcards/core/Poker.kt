// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.name

/**
 * Poker hands: the best five of up to seven cards, as a number that compares the way hands rank (bigger wins),
 * and its name. Aces are high, and low in the five-high straight.
 */
object PokerHands {
    const val HIGH = 0; const val PAIR = 1; const val TWO_PAIR = 2; const val TRIPS = 3; const val STRAIGHT = 4
    const val FLUSH = 5; const val FULL = 6; const val QUADS = 7; const val STRAIGHT_FLUSH = 8

    fun high(r: Rank) = if (r == Rank.ACE) 14 else r.value
    fun category(score: Long) = (score / POW5).toInt()
    private const val POW5 = 15L * 15 * 15 * 15 * 15

    /** The score of exactly five cards. */
    fun five(cards: List<Card>): Long {
        val ranks = cards.map { high(it.rank) }.sortedDescending()
        val flush = cards.map { it.suit }.distinct().size == 1
        val distinct = ranks.distinct()
        val straightTop = when {
            distinct.size == 5 && ranks[0] - ranks[4] == 4 -> ranks[0]
            distinct == listOf(14, 5, 4, 3, 2) -> 5
            else -> 0
        }
        // Ranks grouped by how many of each, biggest groups first, then higher ranks.
        val groups = ranks.groupBy { it }.map { (r, l) -> l.size to r }.sortedWith(compareByDescending<Pair<Int, Int>> { it.first }.thenByDescending { it.second })
        val counts = groups.map { it.first }
        val (cat, kick) = when {
            straightTop > 0 && flush -> STRAIGHT_FLUSH to listOf(straightTop)
            counts[0] == 4 -> QUADS to groups.map { it.second }
            counts == listOf(3, 2) -> FULL to groups.map { it.second }
            flush -> FLUSH to ranks
            straightTop > 0 -> STRAIGHT to listOf(straightTop)
            counts[0] == 3 -> TRIPS to groups.map { it.second }
            counts == listOf(2, 2, 1) -> TWO_PAIR to groups.map { it.second }
            counts[0] == 2 -> PAIR to groups.map { it.second }
            else -> HIGH to ranks
        }
        return kick.plus(List(5 - kick.size) { 0 }).fold(cat.toLong()) { acc, r -> acc * 15 + r }
    }

    /** The best score of any five of [cards] (five to seven). */
    fun best(cards: List<Card>): Long {
        if (cards.size <= 5) return five(cards)
        var best = 0L
        val n = cards.size
        // Leave out every choice of (n - 5) cards: two of seven, one of six.
        for (a in 0 until n) for (b in (if (n == 7) a + 1 else n) until (if (n == 7) n else n + 1)) {
            val five = cards.filterIndexed { i, _ -> i != a && i != b }
            best = maxOf(best, five(five))
        }
        return best
    }

    private fun word(v: Int, plural: Boolean = true) = when (v) {
        14 -> if (plural) "aces" else "ace"; 13 -> if (plural) "kings" else "king"; 12 -> if (plural) "queens" else "queen"
        11 -> if (plural) "jacks" else "jack"; else -> if (plural) "${v}s" else "$v"
    }

    /** "a pair of 9s", "two pair, kings and 4s", "a flush, ace high". */
    fun describe(score: Long): String {
        val k = (4 downTo 0).map { ((score / pow(it)) % 15).toInt() }
        return when (category(score)) {
            STRAIGHT_FLUSH -> if (k[0] == 14) "a royal flush" else "a straight flush, ${word(k[0], false)} high"
            QUADS -> "four ${word(k[0])}"
            FULL -> "a full house, ${word(k[0])} over ${word(k[1])}"
            FLUSH -> "a flush, ${word(k[0], false)} high"
            STRAIGHT -> "a straight, ${word(k[0], false)} high"
            TRIPS -> "three ${word(k[0])}"
            TWO_PAIR -> "two pair, ${word(k[0])} and ${word(k[1])}"
            PAIR -> "a pair of ${word(k[0])}"
            else -> "${word(k[0], false)} high"
        }
    }

    /** How promising four to a flush or a straight is (0 if neither), for a hand of category [cat] so far. */
    fun drawing(cards: List<Card>, cat: Int): Double {
        if (cat >= STRAIGHT) return 0.0
        var v = 0.0
        if (cards.groupBy { it.suit }.values.maxOf { it.size } == 4) v = 0.42
        val ranks = cards.map { high(it.rank) }.toSet().let { if (14 in it) it + 1 else it }
        if ((1..10).any { lo -> (lo..lo + 4).count { it in ranks } == 4 }) v = maxOf(v, 0.38)
        return v
    }

    private fun pow(n: Int): Long { var p = 1L; repeat(n) { p *= 15 }; return p }
}

/**
 * What every poker game here shares: play-money chips (scores), blinds of [SMALL] and [BIG], a fresh [START] for
 * anyone broke at the next hand, no-limit betting rounds, side pots and the showdown. Each game adds how cards are
 * dealt between betting rounds ([nextRound]), and any rounds that aren't betting ([special]: the draw).
 *
 * Zones: shared cards are [GameState.TABLE]; hands are owner-only until shown. Scores are chips in front of each
 * player. vars: "phase" (the game's rounds, then "done"); "button"; "high" (the bet to match this round); "raise"
 * (the last raise, the least the next one must add); "bet:p" (put in this round), "put:p" (this hand), "fold:p",
 * "acted:p", "in:p" (dealt into this hand), "won:p", "show:p" (hand name at a showdown), "result", "order" (the
 * seats when the hand was dealt, so play goes on in the right place when someone leaves).
 */
abstract class Poker : Game {
    override val computers = true
    override val fillTo = 4
    override val scoreLabel = "chips"
    override val group = Games.CASINO

    val START = 100
    val SMALL = 1
    val BIG = 2
    val PHASE = "phase"
    val DONE = "done"
    /** Cards dealt to each player at the start of a hand. */
    abstract val holeCards: Int

    // ------------------------------------------------------------------ what each game decides

    /** The betting round just ended (and two or more are still in): deal on, start the next round, or [finish]. */
    protected abstract fun nextRound(s: GameState): GameState
    /** 0 (hopeless) to 1 (the nuts, near enough), for computer players and hints. */
    protected abstract fun strength(s: GameState, p: String): Double
    /** "a pair of 9s", "two high cards": what [p] holds, in words. */
    protected abstract fun holding(s: GameState, p: String): String
    /** Whether a small call is worth it to see more cards. */
    protected open fun moreToCome(s: GameState): Boolean = false
    /** Whether the current phase isn't a betting round (the draw); the hooks below run it. */
    protected open fun special(s: GameState): Boolean = false
    protected open fun checkSpecial(s: GameState, a: Action): Reason? = GameRules.notInThisGame
    protected open fun chooseSpecial(s: GameState, a: Action.Choose): Pair<GameState, Summary>? = null
    protected open fun afterSpecial(s: GameState, a: Action): GameState = s
    protected open fun optionsSpecial(s: GameState, p: String): List<Option> = emptyList()
    protected open fun botSpecial(s: GameState, p: String): Action? = null
    protected open fun hintSpecial(s: GameState, p: String): Hint? = null
    protected open fun statusSpecial(s: GameState, viewer: String?): String = ""
    protected open fun badgeSpecial(s: GameState, p: String): String? = null
    /** Someone left during a special round; carry on from the seat [from] (just before theirs). */
    protected open fun continueSpecial(s: GameState, from: String): GameState = s

    override fun setup(seed: Long, players: List<Player>): GameState {
        val rng = SeededRandom(seed)
        val deck = Decks.standard()
        val zones = buildList {
            add(Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = deck.shuffledWith(rng).map { Placed(it.id, false) }))
            add(Zone(GameState.DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK))
            add(Zone(GameState.TABLE, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD))
            for (p in players) add(Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id))
        }
        val s = GameState(0, seed, rng.state, deck.associateBy { it.id }, zones, players, game = id,
            vars = mapOf("button" to (players.lastOrNull()?.id ?: "")), scores = players.associate { it.id to START })
        return newHand(s)
    }

    // ------------------------------------------------------------------ helpers

    protected fun n(s: GameState, key: String) = s.vars[key]?.toIntOrNull() ?: 0
    protected fun chips(s: GameState, p: String) = s.scores[p] ?: 0
    protected fun bet(s: GameState, p: String) = n(s, "bet:$p")
    protected fun high(s: GameState) = n(s, "high")
    protected fun inHand(s: GameState, p: String) = s.vars["in:$p"] != null && s.vars["fold:$p"] == null
    /** Still in the hand and able to bet (not all in). */
    protected fun canBet(s: GameState, p: String) = inHand(s, p) && chips(s, p) > 0
    fun pot(s: GameState) = s.vars.filterKeys { it.startsWith("put:") }.values.sumOf { it.toIntOrNull() ?: 0 }
    protected fun toCall(s: GameState, p: String) = minOf(high(s) - bet(s, p), chips(s, p))
    /** The smallest total a raise must reach this round. */
    protected fun minRaiseTo(s: GameState) = high(s) + maxOf(n(s, "raise"), BIG)
    protected fun cards(s: GameState, p: String) = s.handOf(p)?.cards?.map { s.card(it.id) }.orEmpty()
    protected fun board(s: GameState) = s.zone(GameState.TABLE)!!.cards.map { s.card(it.id) }

    /** Seat order starting after [from]. */
    protected fun after(s: GameState, from: String?): List<String> {
        val ids = s.players.map { it.id }
        val i = ids.indexOf(from)
        return if (i < 0) ids else ids.drop(i + 1) + ids.take(i + 1)
    }

    /** Puts [amount] (at most their chips) of [p]'s chips in front of them for this round. */
    private fun put(s: GameState, p: String, amount: Int): GameState {
        val a = minOf(amount, chips(s, p))
        return s.copy(scores = s.scores + (p to chips(s, p) - a))
            .withVar("bet:$p", (bet(s, p) + a).toString()).withVar("put:$p", (n(s, "put:$p") + a).toString())
    }

    /** Moves the top card of the deck to [to]; if the deck is empty, the discards are shuffled in first. */
    protected fun moveTop(state: GameState, to: String, up: Boolean): GameState {
        var s = state
        if (s.zone(GameState.DECK)!!.cards.isEmpty()) {
            val rng = SeededRandom(s.rng)
            val d = s.zone(GameState.DISCARD)!!
            s = s.withZone(s.zone(GameState.DECK)!!.copy(cards = d.cards.map { it.copy(up = false) }.shuffledWith(rng))).withZone(d.copy(cards = emptyList())).copy(rng = rng.state)
        }
        val deck = s.zone(GameState.DECK)!!
        val top = deck.cards.last()
        return s.withZone(deck.copy(cards = deck.cards.dropLast(1))).withZone(s.zone(to)!!.let { it.copy(cards = it.cards + Placed(top.id, up)) })
    }

    /** A new betting round after the first: bets cleared, first player after the button to act (or null). */
    protected fun newRound(state: GameState, phase: String): GameState {
        val s = state.copy(vars = state.vars.filterKeys { !it.startsWith("bet:") && !it.startsWith("acted:") } + mapOf("high" to "0", "raise" to BIG.toString(), PHASE to phase))
        return s.copy(turn = nextToAct(s, s.vars["button"]))
    }

    /** Gathers the cards, moves the button, posts the blinds and deals. */
    private fun newHand(state: GameState): GameState {
        var s = state
        // Everyone's cards back into the deck, shuffled.
        val all = s.zones.filter { it.id != GameState.DECK }.flatMap { it.cards }.map { it.copy(up = false) }
        val rng = SeededRandom(s.rng)
        s = s.copy(zones = s.zones.map { if (it.id == GameState.DECK) it.copy(cards = (it.cards.map { c -> c.copy(up = false) } + all).shuffledWith(rng)) else it.copy(cards = emptyList()) }, rng = rng.state)
        // Broke players get a fresh stack; a new hand's vars.
        val ids = s.players.map { it.id }
        val scores = ids.associateWith { p -> chips(s, p).takeIf { it > 0 } ?: START }
        val button = after(s, s.vars["button"]).firstOrNull() ?: return s
        val hand = n(s, "hand") + 1
        s = s.copy(scores = scores, vars = mapOf(PHASE to "pre", "button" to button, "hand" to hand.toString(), "raise" to BIG.toString(), "order" to ids.joinToString(",")) +
            ids.associate { "in:$it" to "1" }, over = false, winners = emptyList())
        if (ids.size < 2) return s.copy(turn = null).withVar(PHASE, DONE).withVar("result", "Waiting for another player.")
        // Heads-up the button posts the small blind and acts first in the first round.
        val order = after(s, button)
        val sb = if (ids.size == 2) button else order[0]
        val bb = after(s, sb)[0]
        s = put(put(s, sb, SMALL), bb, BIG).withVar("high", BIG.toString())
        repeat(holeCards) { for (p in after(s, sb).let { listOf(sb) + it.dropLast(1) }) s = moveTop(s, GameState.handId(p), false) }
        return s.copy(turn = nextToAct(s, bb))
    }

    /** Who acts after [from] this round, or null when the round is over. */
    protected fun nextToAct(s: GameState, from: String?): String? {
        val live = s.players.map { it.id }.filter { inHand(s, it) }
        if (live.size <= 1) return null
        val betting = live.filter { canBet(s, it) }
        val owing = betting.filter { s.vars["acted:$it"] == null || bet(s, it) < high(s) }
        // Nobody left to act, or only one player can still bet and has nothing to match.
        if (owing.isEmpty() || (betting.size == 1 && bet(s, betting[0]) >= high(s))) return null
        return after(s, from).firstOrNull { it in owing }
    }

    /** After a betting action by [p]: the next player, or the next round, or the showdown. */
    private fun advance(s: GameState, p: String): GameState {
        nextToAct(s, p)?.let { return s.copy(turn = it) }
        if (s.players.count { inHand(s, it.id) } <= 1) return finish(s)
        return nextRound(s)
    }

    /** Ends the hand: one player left takes everything, or the best hands share each pot. */
    protected fun finish(state: GameState): GameState {
        var s = state.copy(turn = null).withVar(PHASE, DONE)
        val live = s.players.map { it.id }.filter { inHand(s, it) }
        val puts = s.vars.filterKeys { it.startsWith("put:") }.mapKeys { it.key.removePrefix("put:") }.mapValues { it.value.toIntOrNull() ?: 0 }
        val won = HashMap<String, Int>()
        if (live.size == 1) {
            won[live[0]] = puts.values.sum()
            s = s.withVar("result", "${name(s, live[0])} wins ${puts.values.sum()} chips. Everyone else folded.")
        } else {
            val board = board(s)
            val score = live.associateWith { p -> PokerHands.best(board + cards(s, p)) }
            // Side pots: each level of what was put in is shared by the best hand among those who put that much.
            var prev = 0
            for (level in puts.values.filter { it > 0 }.distinct().sorted()) {
                val amount = puts.values.sumOf { minOf(it, level) - minOf(it, prev) }
                val eligible = live.filter { (puts[it] ?: 0) >= level }.ifEmpty { live }
                prev = level
                if (amount == 0) continue
                val best = eligible.maxOf { score.getValue(it) }
                val winners = after(s, s.vars["button"]).filter { it in eligible && score.getValue(it) == best }
                winners.forEachIndexed { i, w -> won[w] = (won[w] ?: 0) + amount / winners.size + if (i < amount % winners.size) 1 else 0 }
            }
            // Show the hands that made it to the end.
            for (p in live) {
                val h = s.handOf(p)!!
                s = s.withZone(h.copy(cards = h.cards.map { it.copy(up = true) })).withVar("show:$p", PokerHands.describe(score.getValue(p)))
            }
            val top = won.maxBy { it.value }.key
            val names = won.keys.sortedByDescending { won[it] }.joinToString(" and ") { name(s, it) }
            s = s.withVar("result", if (won.size == 1) "${name(s, top)} wins ${won[top]} chips with ${PokerHands.describe(score.getValue(top))}."
                else "$names share the pot.")
        }
        for ((p, w) in won) s = s.copy(scores = s.scores + (p to chips(s, p) + w)).withVar("won:$p", w.toString())
        return s
    }

    // ------------------------------------------------------------------ rules

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (action is Action.Choose && action.choice == "next") return if (state.vars[PHASE] == DONE) null else Reason("not_yet", "The hand isn't over yet.")
        if (state.vars[PHASE] == DONE) return Reason("hand_over", "This hand is over. Deal the next one.")
        if (special(state)) return checkSpecial(state, action)
        if (action !is Action.Choose) return Reason("use_buttons", "Use the poker buttons: check, call, raise or fold.")
        val p = action.by
        if (state.turn != p) return GameRules.notYourTurn
        return when (action.choice) {
            "fold" -> null
            "check" -> if (bet(state, p) < high(state)) Reason("bet_to_match", "There's a bet of ${high(state) - bet(state, p)} to match: call, raise or fold.") else null
            "call" -> if (bet(state, p) >= high(state)) Reason("nothing_to_call", "There's nothing to call. Check instead.") else null
            "raise" -> {
                val to = action.value?.toIntOrNull() ?: return Reason("bad_raise", "Say how much to raise to.")
                val most = bet(state, p) + chips(state, p)
                when {
                    to > most -> Reason("too_much", "You only have ${chips(state, p)} chips.")
                    to <= high(state) -> Reason("too_little", "A raise has to be more than the current bet of ${high(state)}.")
                    to < minRaiseTo(state) && to != most -> Reason("too_little", "The smallest raise is to ${minRaiseTo(state)}.")
                    else -> null
                }
            }
            else -> GameRules.notInThisGame
        }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary>? {
        val p = action.by
        if (action.choice == "next") return newHand(state) to Summary("gather", p)
        if (special(state)) return chooseSpecial(state, action)
        var s = state.withVar("acted:$p", "1")
        val type = when (action.choice) {
            "fold" -> { s = s.withVar("fold:$p", "1"); "fold" }
            "check" -> "check"
            "call" -> { s = put(s, p, high(s) - bet(s, p)); "bet" }
            else -> {
                val to = action.value!!.toInt()
                val by = to - high(s)
                if (by >= maxOf(n(s, "raise"), BIG)) s = s.withVar("raise", by.toString())
                s = put(s, p, to - bet(s, p)).withVar("high", to.toString())
                // Everyone else has to answer the raise.
                s = s.copy(vars = s.vars.filterKeys { !it.startsWith("acted:") || it == "acted:$p" })
                "bet"
            }
        }
        val before = s.zone(GameState.TABLE)!!.cards.size
        s = advance(s, p)
        val dealt = s.zone(GameState.TABLE)!!.cards.drop(before).map { it.id }
        return s to if (dealt.isNotEmpty() && type != "bet") Summary("deal", p, GameState.DECK, GameState.TABLE, dealt) else Summary(type, p)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        var s = state
        // Someone sitting down mid-hand gets chips and plays from the next hand.
        if (action is Action.Join && action.player.id !in s.scores) s = s.copy(scores = s.scores + (action.player.id to START))
        if (action is Action.Leave) {
            val p = action.player
            s = s.withVar("in:$p", null).copy(scores = s.scores - p)
            if (s.vars[PHASE] != DONE) {
                val live = s.players.count { inHand(s, it.id) }
                s = when {
                    live <= 1 -> finish(s)
                    s.turn == p || s.turn == null -> {
                        // Play goes on from the seat before theirs, so the next player along acts.
                        val order = s.vars["order"]?.split(",").orEmpty()
                        val i = order.indexOf(p)
                        val before = (order.take(maxOf(i, 0)).reversed() + order.drop(i + 1).reversed()).firstOrNull { id -> s.players.any { it.id == id } }
                            ?: s.vars["button"] ?: p
                        if (special(s)) continueSpecial(s.copy(turn = null), before) else advance(s.copy(turn = null), before)
                    }
                    else -> s
                }
            }
        } else if (action is Action.Move && special(s)) s = afterSpecial(s, action)
        return s
    }

    // ------------------------------------------------------------------ what players see and can do

    override fun options(state: GameState, player: String): List<Option> {
        if (state.vars[PHASE] == DONE) return if (state.players.any { it.id == player }) listOf(Option("Next hand", Action.Choose(player, "next"), primary = true)) else emptyList()
        if (special(state)) return optionsSpecial(state, player)
        if (state.turn != player) return emptyList()
        val owe = high(state) - bet(state, player)
        val c = chips(state, player)
        val most = bet(state, player) + c
        val advice = advise(state, player)
        val out = mutableListOf<Option>()
        out += Option("Fold", Action.Choose(player, "fold"), primary = advice == "fold" && owe > 0)
        out += if (owe <= 0) Option("Check", Action.Choose(player, "check"), primary = advice == "check" || advice == "fold")
            else Option(if (c <= owe) "Call $c (all in)" else "Call ${minOf(owe, c)}", Action.Choose(player, "call"), primary = advice == "call")
        if (c > owe) {
            val p = pot(state)
            val word = if (high(state) == 0) "Bet" else "Raise to"
            val sizes = listOf(minRaiseTo(state), high(state) + (p + owe) / 2, high(state) + p + owe)
                .map { it.coerceAtMost(most) }.filter { it >= minRaiseTo(state) || it == most }.distinct().filter { it < most }
            sizes.forEachIndexed { i, to -> out += Option("$word $to", Action.Choose(player, "raise", to.toString()), primary = advice == "raise" && i == 0) }
            out += Option("All in ($most)", Action.Choose(player, "raise", most.toString()))
        }
        return out
    }

    /** "fold", "check", "call" or "raise": what a sensible player would do now. */
    protected fun advise(s: GameState, p: String, bluff: Boolean = false): String {
        val st = strength(s, p)
        val owe = toCall(s, p)
        val price = if (owe <= 0) 0.0 else owe.toDouble() / (pot(s) + owe)
        return when {
            st >= 0.75 || (bluff && owe == 0) -> "raise"
            owe <= 0 -> if (st >= 0.55) "raise" else "check"
            st >= 0.5 && owe <= chips(s, p) / 3 -> "call"
            st >= price + 0.15 -> "call"
            owe <= BIG && st >= 0.2 && moreToCome(s) -> "call" // cheap enough to see more cards
            else -> "fold"
        }
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.vars[PHASE] == DONE) return null
        if (special(state)) return botSpecial(state, player)
        if (state.turn != player) return null
        // A little unpredictability that replays the same: now and then a bet on nothing.
        val dice = ((state.seq * 31 + player.hashCode()) % 100 + 100) % 100
        val opts = options(state, player)
        return when (advise(state, player, bluff = dice < 8)) {
            "raise" -> opts.firstOrNull { it.label.startsWith("Bet") || it.label.startsWith("Raise") }?.action
                ?: opts.firstOrNull { it.label.startsWith("Call") || it.label == "Check" }?.action
            "call" -> opts.firstOrNull { it.label.startsWith("Call") }?.action ?: opts.firstOrNull { it.label == "Check" }?.action
            "check" -> opts.firstOrNull { it.label == "Check" }?.action
            else -> opts.firstOrNull { it.label == "Check" }?.action ?: opts.firstOrNull { it.label == "Fold" }?.action
        }
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.vars[PHASE] == DONE) return null
        if (special(state)) return hintSpecial(state, player)
        if (state.turn != player) return null
        val mine = cards(state, player)
        if (mine.isEmpty()) return null
        val have = holding(state, player)
        val owe = toCall(state, player)
        val text = when (advise(state, player)) {
            "raise" -> "You have $have. That's strong: bet or raise to build the pot."
            "call" -> "You have $have. Calling $owe to win a pot of ${pot(state)} is worth it."
            "check" -> "You have $have. Checking is free: see what comes."
            else -> "You have $have. Folding saves your chips for a better hand."
        }
        return Hint(text, mine.map { it.id })
    }

    override fun status(state: GameState, viewer: String?): String {
        if (state.vars[PHASE] == DONE) return state.vars["result"] ?: "Hand over."
        val potText = "Pot ${pot(state)}."
        if (special(state)) return "$potText ${statusSpecial(state, viewer)}"
        val owe = viewer?.let { high(state) - bet(state, it) } ?: 0
        return when (state.turn) {
            null -> potText
            viewer -> if (owe > 0) "$potText Your turn: $owe to call." else "$potText Your turn: check or bet."
            else -> "$potText ${name(state, state.turn)} to act."
        }
    }

    override fun badges(state: GameState): Map<String, String> = state.players.associate { p ->
        val id = p.id
        val parts = mutableListOf<String>()
        if (state.vars["button"] == id) parts += "dealer"
        when {
            state.vars[PHASE] == DONE -> {
                state.vars["won:$id"]?.let { parts += "won $it" }
                state.vars["show:$id"]?.let { parts += it }
            }
            state.vars["in:$id"] == null -> parts += "next hand"
            state.vars["fold:$id"] != null -> parts += "folded"
            special(state) -> badgeSpecial(state, id)?.let { parts += it }
            chips(state, id) == 0 -> parts += "all in"
            bet(state, id) > 0 -> parts += "bet ${bet(state, id)}"
            state.vars["acted:$id"] != null -> parts += "checked"
        }
        id to parts.joinToString(" · ")
    }.filterValues { it.isNotEmpty() }
}

/**
 * Texas Hold'em, no limit, 2 to 8 players (computer players fill up to four). Two cards each that only their owner
 * sees, then four rounds of betting around five shared cards: the flop of three, the turn, the river.
 */
object Holdem : Poker() {
    override val id = "holdem"
    override val name = "Texas Hold'em"
    override val players = 2..8
    override val holeCards = 2
    override val blurb = "Two cards each, five to share, and a lot of bluffing. Play money only."
    override val guide = listOf(
        GuideSection("Goal", "Win chips by having the best hand when the cards are shown, or by betting until everyone else gives up. Chips are play money: if you run out, you get $START more."),
        GuideSection("Each hand", "Everyone gets two cards that only they can see. Five shared cards are then laid out in the middle: three at once (the flop), then one (the turn), then one more (the river)."),
        GuideSection("Betting", "There's a round of betting before the flop and after each new card. On your turn, check (bet nothing) if nobody has bet, or call to match the bet, raise to bet more, or fold to give up the hand."),
        GuideSection("Blinds", "The two players after the dealer button put in $SMALL and $BIG chips before the cards are dealt, so there's always something to play for. The button moves one seat each hand."),
        GuideSection("Your hand", "Your hand is the best five cards out of your two and the five shared ones. From best to worst: straight flush, four of a kind, full house, flush, straight, three of a kind, two pair, a pair, high card."),
        GuideSection("All in", "You can always bet everything you have. If you can't match a bet, you can still go all in and play for the part of the pot you matched."),
    )
    private val streets = listOf("pre", "flop", "turn", "river")

    override fun moreToCome(s: GameState) = board(s).isNotEmpty()

    override fun nextRound(s: GameState): GameState {
        // On to the next street, dealing out the rest if at most one player can still bet.
        var st = s
        while (true) {
            val street = streets.indexOf(st.vars[PHASE])
            if (street == streets.lastIndex) return finish(st)
            st = moveTop(st, GameState.DISCARD, false) // burn a card
            repeat(if (street == 0) 3 else 1) { st = moveTop(st, GameState.TABLE, true) }
            st = newRound(st, streets[street + 1])
            if (st.turn != null) return st
        }
    }

    override fun holding(s: GameState, p: String): String {
        val hole = cards(s, p)
        val board = board(s)
        if (board.isNotEmpty()) return PokerHands.describe(PokerHands.best(board + hole))
        val (a, b) = hole.map { PokerHands.high(it.rank) }.sortedDescending()
        return when { a == b -> "a pair in your hand"; a >= 13 && b >= 10 -> "two high cards"; hole[0].suit == hole[1].suit -> "two of a suit"; else -> "two unmatched cards" }
    }

    override fun strength(s: GameState, p: String): Double {
        val hole = cards(s, p)
        if (hole.size < 2) return 0.0
        val board = board(s)
        val (a, b) = hole.map { PokerHands.high(it.rank) }.sortedDescending()
        if (board.isEmpty()) {
            var v = (a + b) / 28.0 * 0.55
            if (a == b) v = 0.55 + a / 14.0 * 0.45
            if (hole[0].suit == hole[1].suit) v += 0.06
            if (a - b in 1..2) v += 0.04
            return v.coerceIn(0.0, 1.0)
        }
        val mine = PokerHands.best(board + hole)
        val table = PokerHands.best(board)
        val cat = PokerHands.category(mine)
        val boardCat = PokerHands.category(table)
        // A made hand counts for less when the board alone makes most of it.
        var v = when (cat) {
            PokerHands.HIGH -> 0.1 + a / 14.0 * 0.15
            PokerHands.PAIR -> if (boardCat == PokerHands.PAIR) 0.25 else 0.45 + ((mine / 50625L) % 15) / 14.0 * 0.15
            PokerHands.TWO_PAIR -> if (boardCat >= PokerHands.PAIR) 0.55 else 0.7
            PokerHands.TRIPS -> 0.78
            PokerHands.STRAIGHT -> 0.84
            PokerHands.FLUSH -> 0.88
            else -> 0.95
        }
        if (cat <= boardCat && cat < PokerHands.STRAIGHT) v = minOf(v, 0.3)
        // Draws, while there are cards to come.
        if (board.size < 5) v = maxOf(v, PokerHands.drawing(board + hole, cat))
        return v
    }
}
