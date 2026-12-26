// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name

/**
 * Ladder Rummy, 2 to 10 players: a contract rummy with its own ladder of eight goals. Two decks and four jokers, or
 * from seven players three decks and six jokers ([decksFor]).
 * Each round everyone is dealt ten cards and works on the goal of their own rung: draw (from the deck or the top of
 * the discard pile), lay the whole goal down once you hold it, add cards to any melds on the table once you're down,
 * then discard. When someone goes out, everyone who got down climbs a rung and the cards left in hands cost points.
 * The first to finish the top rung wins; if several finish together, the fewest points wins.
 *
 * A set is three or more cards of one rank; a run is cards in sequence, any suits (ace low or high, no wrapping).
 * Jokers stand in for anything, but every meld needs at least two real cards.
 *
 * Melds lie in the table zone, one after another; vars "melds" records them ("s:1,2,3;r:4,5,6,7") and "groups"
 * their sizes for the clients, with "labels" their short names ("7 ×4;4–9", [label]) for a crowded table, where the
 * clients fold each meld to one or two cards. "layout" = "melds" lets them give the melds room by slimming the other
 * seats. Other vars: "phase" = "draw" | "play" | "scored", "round", "dealer" (a seat index),
 * "down" = who has laid their goal this round, "rung:<id>" = each player's rung (1 to 8), "result" = the last round's
 * outcome line, "took" = the card taken from the discard pile this turn (it can't go straight back).
 */
object LadderRummy : Game {
    override val id = "ladder-rummy"
    override val name = "Ladder Rummy"
    override val players = 2..10
    override val blurb = "Climb a ladder of eight rummy goals, sets and runs, one round at a time. Two decks and jokers, three for a big group."
    override val scoreLabel = "points"
    override val computers = true
    override val group = Games.FAMILY

    /** What a goal asks for: a set or a run of at least [size] cards. */
    data class Part(val run: Boolean, val size: Int) {
        val label get() = if (run) "a run of $size" else "a set of $size"
    }

    val ladder: List<List<Part>> = listOf(
        listOf(Part(false, 3), Part(false, 3)),
        listOf(Part(false, 3), Part(true, 4)),
        listOf(Part(true, 4), Part(true, 4)),
        listOf(Part(false, 4), Part(true, 4)),
        listOf(Part(false, 3), Part(false, 3), Part(false, 3)),
        listOf(Part(true, 7)),
        listOf(Part(false, 4), Part(false, 4)),
        listOf(Part(false, 3), Part(true, 6)),
    )

    fun goalText(rung: Int): String {
        val parts = ladder[rung - 1]
        val same = parts.all { it == parts.first() }
        if (same && parts.size > 1) {
            val n = when (parts.size) { 2 -> "two"; 3 -> "three"; else -> parts.size.toString() }
            return "$n ${if (parts.first().run) "runs" else "sets"} of ${parts.first().size}"
        }
        return parts.joinToString(" and ") { it.label }
    }

    override val guide = listOf(
        GuideSection("Goal", "Climb all eight rungs of the ladder. Each rung is a goal made of sets and runs; finish the top one first to win."),
        GuideSection("The cards", "Two decks with four jokers, 108 cards. From seven players, three decks with six jokers, 162 cards. Everyone gets ten cards."),
        GuideSection("The ladder", ladder.indices.joinToString("; ") { "${it + 1}: ${goalText(it + 1)}" } + "."),
        GuideSection("Sets and runs", "A set is three or more cards of the same rank, like 9 9 9. A run is cards in a row, in any suits, like 4 5 6 7; an ace can be low (A 2 3) or high (Q K A). Jokers stand in for any card, but each set or run needs at least two real cards."),
        GuideSection("Your turn", "Draw the top card of the deck, or take the top of the discard pile. If you hold your whole goal, select all of its cards and tap Lay down. A set or run may be longer than the goal asks, like a run of 5 for a run of 4. Once you're down you may add cards to any set or run on the table, one or several at a time. End your turn by discarding one card."),
        GuideSection("End of a round", "The round ends when someone plays or discards their last card. Everyone who laid down their goal climbs a rung; the others try the same rung again. Cards left in your hand cost points: 5 for 2 to 9, 10 for 10 to king, 15 for an ace and 25 for a joker."),
        GuideSection("Winning", "When someone finishes the top rung, the game ends. If more than one player does it in the same round, the one with the fewest points wins."),
    )

    private const val PHASE = "phase"
    private const val ROUND = "round"
    private const val DEALER = "dealer"
    private const val DOWN = "down"
    private const val MELDS = "melds"
    private const val GROUPS = "groups"
    private const val LABELS = "labels"
    private const val RESULT = "result"
    private const val TOOK = "took"
    private fun rungKey(p: String) = "rung:$p"
    const val TOP = 8

    /** Decks for [players]: about as many cards left to draw from with ten people as with six. */
    fun decksFor(players: Int) = if (players > 6) 3 else 2

    fun deck(decks: Int = 2): List<Card> = (0 until decks).flatMap { d -> Decks.standard(2).let { one -> one.map { it.copy(id = it.id + d * one.size) } } }

    override fun setup(seed: Long, players: List<Player>): GameState {
        var s = GameState.freestyle(seed, players, cards = deck(decksFor(players.size))).copy(game = id)
        s = s.copy(vars = players.associate { rungKey(it.id) to "1" } + mapOf("layout" to "melds", ROUND to "1", DEALER to "0"), scores = players.associate { it.id to 0 })
        return deal(s).copy(seq = 0)
    }

    /** Gathers every card, shuffles, deals ten each and turns one up; the player after the dealer starts. */
    private fun deal(state: GameState): GameState {
        val rng = SeededRandom(state.rng)
        val all = state.zones.flatMap { it.cards }.map { it.copy(up = false) }.shuffledWith(rng)
        var rest = all
        var s = state
        for (p in state.players) {
            val hand = s.handOf(p.id)!!
            s = s.withZone(hand.copy(cards = rest.take(10)))
            rest = rest.drop(10)
        }
        s = s.withZone(s.zone(GameState.DISCARD)!!.copy(cards = listOf(rest.first().copy(up = true))))
        s = s.withZone(s.zone(GameState.DECK)!!.copy(cards = rest.drop(1)))
        s = s.withZone(s.zone(GameState.TABLE)!!.copy(cards = emptyList()))
        val dealer = (s.vars[DEALER]?.toIntOrNull() ?: 0).mod(s.players.size)
        return s.copy(rng = rng.state, turn = s.players[(dealer + 1) % s.players.size].id, over = false)
            .withVar(PHASE, "draw").withVar(TOOK, null).withVar(DOWN, null).withVar(MELDS, null).withVar(GROUPS, null).withVar(LABELS, null)
    }

    // ---- melds -----------------------------------------------------------------------------------------------

    data class Meld(val run: Boolean, val cards: List<Int>)

    fun melds(s: GameState): List<Meld> = s.vars[MELDS].orEmpty().split(";").filter { it.isNotBlank() }.map { m ->
        Meld(m.startsWith("r"), m.substringAfter(":").split(",").map { it.toInt() })
    }

    private fun withMelds(s: GameState, melds: List<Meld>): GameState {
        val table = s.zone(GameState.TABLE)!!
        val order = melds.flatMap { it.cards }.map { Placed(it, true) }
        return s.withZone(table.copy(cards = order))
            .withVar(MELDS, melds.joinToString(";") { (if (it.run) "r:" else "s:") + it.cards.joinToString(",") }.ifEmpty { null })
            .withVar(GROUPS, melds.joinToString(",") { it.cards.size.toString() }.ifEmpty { null })
            .withVar(LABELS, melds.joinToString(";") { label(s, it) }.ifEmpty { null })
    }

    /** A meld in a few characters: "7 ×4" for four sevens, "4–9" for a run, whose ends say what can go on it (jokers there count as the card they stand for). */
    fun label(s: GameState, m: Meld): String {
        val cards = m.cards.map { s.card(it) }
        val i = cards.indexOfFirst { !joker(it) }
        if (!m.run) return "${cards[i].rank.label} ×${cards.size}"
        // An ace is low only at the start of a run, so the first real card that isn't an ace places the rest.
        val k = cards.indexOfFirst { !joker(it) && it.rank != Rank.ACE }
        val low = cards[k].rank.value - k
        fun name(v: Int) = if (v == 14) "A" else Rank.standard.first { it.value == v }.label
        return "${name(low)}–${name(low + cards.size - 1)}"
    }

    private fun joker(c: Card) = c.rank == Rank.JOKER

    /** The cards as a set of at least [min], or null. */
    fun asSet(cards: List<Card>, min: Int): List<Card>? {
        val real = cards.filter { !joker(it) }
        if (cards.size < min || real.size < 2 || real.map { it.rank }.distinct().size != 1) return null
        return real + cards.filter(::joker)
    }

    /** The cards in run order (jokers in the gaps, then at the ends), at least [min] long, or null. */
    fun asRun(cards: List<Card>, min: Int): List<Card>? {
        val real = cards.filter { !joker(it) }
        val jokers = cards.filter(::joker)
        if (cards.size < min || real.size < 2) return null
        for (aceHigh in listOf(false, true)) {
            fun v(c: Card) = if (aceHigh && c.rank == Rank.ACE) 14 else c.rank.value
            val sorted = real.sortedBy(::v)
            if (sorted.zipWithNext().any { (a, b) -> v(a) == v(b) }) return null
            val lo = v(sorted.first()); val hi = v(sorted.last())
            val gaps = hi - lo + 1 - sorted.size
            if (gaps > jokers.size) continue
            var extra = jokers.size - gaps
            var top = hi; var bottom = lo
            val maxTop = if (aceHigh) 14 else 13
            while (extra > 0 && top < maxTop) { top++; extra-- }
            while (extra > 0 && bottom > 1) { bottom--; extra-- }
            if (extra > 0) continue
            if (aceHigh && bottom == 1) continue
            val left = jokers.toMutableList()
            val byValue = sorted.associateBy(::v)
            return (bottom..top).map { byValue[it] ?: left.removeAt(0) }
        }
        return null
    }

    /** One way to lay [parts] exactly with these cards (each part at its exact size), or null. Tries naturals first. */
    fun find(cards: List<Card>, parts: List<Part>): List<List<Card>>? {
        if (parts.isEmpty()) return emptyList()
        val part = parts.first()
        for (meld in candidates(cards, part)) {
            val ids = meld.map { it.id }.toSet()
            val rest = find(cards.filter { it.id !in ids }, parts.drop(1)) ?: continue
            return listOf(meld) + rest
        }
        return null
    }

    /**
     * Every one of [cards] laid as [parts], each part at least its size (a run of 5 for "a run of 3"), or null.
     * Small hands (at most eleven cards), so trying the subsets for each part is quick.
     */
    fun split(cards: List<Card>, parts: List<Part>): List<List<Card>>? {
        if (parts.isEmpty()) return if (cards.isEmpty()) emptyList() else null
        val part = parts.first()
        fun fits(m: List<Card>) = if (part.run) asRun(m, part.size) else asSet(m, part.size)
        if (parts.size == 1) return fits(cards)?.let { listOf(it) }
        val room = cards.size - parts.drop(1).sumOf { it.size }
        if (cards.size > 16 || room < part.size) return null
        for (mask in 1 until (1 shl cards.size)) {
            val n = mask.countOneBits()
            if (n < part.size || n > room) continue
            val pick = cards.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
            val meld = fits(pick) ?: continue
            val rest = split(cards.filterIndexed { i, _ -> mask and (1 shl i) == 0 }, parts.drop(1)) ?: continue
            return listOf(meld) + rest
        }
        return null
    }

    private fun candidates(cards: List<Card>, part: Part): Sequence<List<Card>> = sequence {
        val jokers = cards.filter(::joker)
        val real = cards.filter { !joker(it) }
        if (!part.run) {
            for ((_, same) in real.groupBy { it.rank }.entries.sortedByDescending { it.value.size }) {
                // As many real cards as fit first, then fewer, so the rest can make another set: four kings and
                // two jokers are two sets of king, king, joker, not three kings and a king with two jokers.
                for (k in minOf(same.size, part.size) downTo 2) {
                    val need = part.size - k
                    if (need <= jokers.size) yield(same.take(k) + jokers.take(need))
                }
            }
        } else {
            for (start in 1..(15 - part.size)) {
                val picked = mutableListOf<Card>()
                var used = 0
                for (v in start until start + part.size) {
                    val c = real.firstOrNull { (if (v == 14) Rank.ACE else null)?.let { a -> it.rank == a } ?: (it.rank.value == v) }
                    if (c != null) picked += c else used++
                }
                if (picked.size >= 2 && used <= jokers.size) yield(picked + jokers.take(used))
            }
        }
    }

    // ---- moves -----------------------------------------------------------------------------------------------

    fun rung(s: GameState, p: String) = s.vars[rungKey(p)]?.toIntOrNull() ?: 1
    fun isDown(s: GameState, p: String) = p in s.vars[DOWN].orEmpty().split(",")
    private fun hand(s: GameState, p: String) = s.handOf(p)!!.cards.map { s.card(it.id) }

    /** The meld [c] can be added to, as the new meld, or null. */
    private fun layOff(s: GameState, meld: Meld, c: Card): Meld? = layOff(s, meld, listOf(c))

    /** The meld with all of [cards] added, or null if they don't all fit together. */
    private fun layOff(s: GameState, meld: Meld, cards: List<Card>): Meld? {
        val all = meld.cards.map { s.card(it) } + cards
        val laid = if (meld.run) asRun(all, 3) else asSet(all, 3)
        return laid?.let { Meld(meld.run, it.map { x -> x.id }) }
    }

    /** The cards in [hand] that can go on [meld], alone or together with others from the hand. */
    private fun fitting(s: GameState, meld: Meld, hand: List<Card>): Set<Int> {
        val on = meld.cards.map { s.card(it) }
        val values = on.filter { !joker(it) }.map { it.rank.value }.toSet()
        val rank = on.firstOrNull { !joker(it) }?.rank
        val maybe = hand.filter { joker(it) || if (meld.run) it.rank.value !in values else it.rank == rank }
        if (maybe.size > 11) return maybe.filter { layOff(s, meld, it) != null }.map { it.id }.toSet()
        val out = mutableSetOf<Int>()
        for (mask in 1 until (1 shl maybe.size)) {
            val pick = maybe.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
            if (pick.all { it.id in out }) continue
            if (layOff(s, meld, pick) != null) out += pick.map { it.id }
        }
        return out
    }

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (action is Action.Choose && action.choice == "next") return if (state.vars[PHASE] == "scored") null else Reason("not_yet", "The round isn't over.")
        if (action.by != state.turn) return GameRules.notYourTurn
        val phase = state.vars[PHASE]
        val handId = GameState.handId(action.by)
        val drawFirst = Reason("draw_first", "Draw a card first, from the deck or the discard pile.")
        return when (action) {
            is Action.Draw -> when {
                phase != "draw" -> Reason("drew", "You've drawn already.")
                action.from != GameState.DECK || action.to != handId || action.count != 1 -> Reason("draw_one", "Draw one card from the deck.")
                else -> null
            }
            is Action.Move -> {
                val ids = action.cards
                when {
                    phase == "draw" && action.to == handId && ids.size == 1 && state.zone(GameState.DISCARD)!!.cards.lastOrNull()?.id == ids.single() -> null
                    phase == "draw" -> drawFirst
                    ids.isEmpty() || ids.any { state.zoneOf(it)?.id != handId } -> Reason("not_yours", "Use cards from your hand.")
                    action.to == GameState.DISCARD -> when {
                        ids.size != 1 -> Reason("one_card", "Discard one card.")
                        ids.single().toString() == state.vars[TOOK] && state.handOf(action.by)!!.cards.size > 1 -> Reason("took", "You just took that card. Discard a different one.")
                        else -> null
                    }
                    action.to == GameState.TABLE && action.index == null -> layDownReason(state, action.by, ids)
                    action.to == GameState.TABLE -> when {
                        !isDown(state, action.by) -> Reason("not_down", "Lay down your own goal before adding to the table.")
                        melds(state).getOrNull(action.index!!)?.let { layOff(state, it, ids.map { id -> state.card(id) }) } == null ->
                            Reason("no_fit", if (ids.size == 1) "That card doesn't fit there." else "Those cards don't fit there together.")
                        else -> null
                    }
                    else -> GameRules.notInThisGame
                }
            }
            else -> GameRules.notInThisGame
        }
    }

    private fun layDownReason(s: GameState, p: String, ids: List<Int>): Reason? {
        if (isDown(s, p)) return Reason("down", "You've laid your goal already. Add cards to the melds on the table instead.")
        val parts = ladder[rung(s, p) - 1]
        val need = parts.sumOf { it.size }
        if (ids.size < need) return Reason("count", "Your goal is ${goalText(rung(s, p))}: select at least $need cards.")
        if (split(ids.map { s.card(it) }, parts) == null) return Reason("not_goal", "Those cards don't make ${goalText(rung(s, p))}" +
            if (ids.size > need) " with every card used." else ".")
        if (ids.size == s.handOf(p)!!.cards.size) return Reason("keep_one", "Keep a card to discard at the end of your turn.")
        return null
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> {
        val s = deal(state.withVar(RESULT, null).withVar(ROUND, ((state.vars[ROUND]?.toIntOrNull() ?: 1) + 1).toString())
            .withVar(DEALER, ((state.vars[DEALER]?.toIntOrNull() ?: 0) + 1).toString()))
        return s to Summary("deal", action.by, GameState.DECK, count = s.players.size * 10)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        if (action is Action.Leave) {
            var s = state
            if (s.players.size < 2 && !s.over) return s.copy(over = true, turn = null, winners = s.players.map { it.id })
            if (s.turn != null && s.players.none { it.id == s.turn }) s = s.copy(turn = s.players.first().id).withVar(PHASE, "draw")
            return s
        }
        if (action.by != state.turn && action !is Action.Choose) return state
        var s = state
        when (action) {
            is Action.Draw -> s = s.withVar(PHASE, "play")
            is Action.Move -> when {
                action.to == GameState.handId(action.by) -> s = s.withVar(PHASE, "play").withVar(TOOK, action.cards.single().toString())
                action.to == GameState.DISCARD -> {
                    s = s.withVar(TOOK, null)
                    s = if (s.handOf(action.by)!!.cards.isEmpty()) endRound(s, action.by)
                        else refill(s.copy(turn = s.nextPlayer(action.by)).withVar(PHASE, "draw"))
                }
                action.index == null -> {
                    val parts = ladder[rung(s, action.by) - 1]
                    val laid = split(action.cards.map { s.card(it) }, parts)!!
                    val new = laid.mapIndexed { i, m -> Meld(parts[i].run, (if (parts[i].run) asRun(m, 3)!! else m).map { it.id }) }
                    s = withMelds(s, melds(s) + new).withVar(DOWN, (s.vars[DOWN].orEmpty().split(",").filter { it.isNotBlank() } + action.by).joinToString(","))
                }
                else -> {
                    val all = melds(s)
                    val i = action.index!!
                    val fixed = layOff(s, all[i], action.cards.map { s.card(it) })!!
                    s = withMelds(s, all.mapIndexed { k, m -> if (k == i) fixed else m })
                    if (s.handOf(action.by)!!.cards.isEmpty()) s = endRound(s, action.by)
                }
            }
            else -> {}
        }
        return s
    }

    fun points(c: Card) = when {
        c.rank == Rank.JOKER -> 25
        c.rank == Rank.ACE -> 15
        c.rank.value >= 10 -> 10
        else -> 5
    }

    private fun endRound(state: GameState, out: String): GameState {
        var s = state
        val climbed = s.players.filter { isDown(s, it.id) }
        val scores = s.players.associate { p -> p.id to (s.scores[p.id] ?: 0) + hand(s, p.id).sumOf(::points) }
        val finished = climbed.filter { rung(s, it.id) == TOP }
        for (p in climbed) s = s.withVar(rungKey(p.id), (rung(s, p.id) + 1).coerceAtMost(TOP + 1).toString())
        s = s.copy(scores = scores, turn = null)
        val line = "${name(s, out)} went out. " + if (climbed.isEmpty()) "Nobody climbed." else "Climbing: ${climbed.joinToString { it.name }}."
        if (finished.isNotEmpty()) {
            val best = finished.minOf { scores.getValue(it.id) }
            return s.copy(over = true, winners = finished.filter { scores.getValue(it.id) == best }.map { it.id }).withVar(RESULT, line).withVar(PHASE, "scored")
        }
        return s.withVar(RESULT, line).withVar(PHASE, "scored")
    }

    private fun refill(state: GameState): GameState {
        val deck = state.zone(GameState.DECK)!!
        val discard = state.zone(GameState.DISCARD)!!
        if (deck.cards.isNotEmpty() || discard.cards.size < 2) return state
        val rng = SeededRandom(state.rng)
        val fresh = discard.cards.dropLast(1).map { it.copy(up = false) }.shuffledWith(rng)
        return state.withZone(deck.copy(cards = fresh)).withZone(discard.copy(cards = listOf(discard.cards.last()))).copy(rng = rng.state)
    }

    // ---- what players see ------------------------------------------------------------------------------------

    private fun meldName(s: GameState, m: Meld): String {
        val real = m.cards.map { s.card(it) }.filter { !joker(it) }
        return if (m.run) "the run ${real.first().rank.label} to ${real.last().rank.label}" else "the ${GameRules.plural(real.first().rank)}"
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.vars[PHASE] == "scored") return if (state.over) emptyList() else listOf(Option("Next round", Action.Choose(player, "next"), primary = true))
        if (state.over || state.turn != player) return emptyList()
        val handId = GameState.handId(player)
        val cards = hand(state, player)
        if (state.vars[PHASE] == "draw") {
            val top = state.top(GameState.DISCARD)
            return listOfNotNull(
                Option("Draw", Action.Draw(player, GameState.DECK, handId), primary = top == null || !wants(state, player, top)),
                top?.let { Option("Take ${cardName(it)}", Action.Move(player, listOf(it.id), handId), primary = wants(state, player, it)) },
            )
        }
        val out = mutableListOf<Option>()
        if (!isDown(state, player)) {
            val plan = find(cards, ladder[rung(state, player) - 1])
            out += Option("Lay down", Action.Move(player, emptyList(), GameState.TABLE), cards = cards.map { it.id }, selection = true, primary = plan != null)
        } else {
            val melds = melds(state)
            // One button per meld, for whatever is selected: a single card, or several that fit on together.
            melds.forEachIndexed { i, m ->
                val fit = fitting(state, m, cards)
                if (fit.isNotEmpty()) out += Option("Add to ${meldName(state, m)}", Action.Move(player, emptyList(), GameState.TABLE, index = i),
                    cards = fit.toList(), primary = true, selection = true)
            }
        }
        val bad = discardPick(state, player)
        for (c in cards) {
            val took = c.id.toString() == state.vars[TOOK] && cards.size > 1
            out += Option("Discard", Action.Move(player, listOf(c.id), GameState.DISCARD), !took, if (took) "You just took that card. Discard a different one." else null,
                listOf(c.id), primary = c.id == bad?.id && out.none { it.primary && c.id in it.cards })
        }
        return out
    }

    /** Whether the discard pile's top card helps: it pairs with a rank or sits next to cards we hold. */
    private fun wants(s: GameState, p: String, c: Card): Boolean {
        if (joker(c)) return true
        val cards = hand(s, p)
        if (isDown(s, p)) return melds(s).any { layOff(s, it, c) != null }
        val parts = ladder[rung(s, p) - 1]
        val wantSets = parts.any { !it.run }; val wantRuns = parts.any { it.run }
        if (wantSets && cards.count { it.rank == c.rank } >= 1) return true
        if (wantRuns && cards.none { it.rank == c.rank } && cards.count { kotlin.math.abs(it.rank.value - c.rank.value) in 1..2 } >= 2) return true
        return false
    }

    /** The card to throw away: the least useful, most costly one. */
    private fun discardPick(s: GameState, p: String): Card? {
        val cards = hand(s, p)
        val choices = cards.filter { it.id.toString() != s.vars[TOOK] }.ifEmpty { cards }
        if (cards.isEmpty()) return null
        val down = isDown(s, p)
        val parts = ladder[rung(s, p) - 1]
        val keep = if (down) emptySet() else find(cards, parts)?.flatten()?.map { it.id }?.toSet().orEmpty()
        fun useful(c: Card): Int {
            if (joker(c)) return 100
            if (c.id in keep) return 90
            if (down) return if (melds(s).any { layOff(s, it, c) != null }) 80 else 0
            var u = 0
            if (parts.any { !it.run }) u += (cards.count { it.rank == c.rank && it.id != c.id }) * 20
            if (parts.any { it.run }) u += cards.filter { it.id != c.id && it.rank != c.rank }.count { kotlin.math.abs(it.rank.value - c.rank.value) <= 2 } * 8
            return u
        }
        return choices.minWith(compareBy<Card>({ useful(it) }, { -points(it) }))
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.over || state.turn != player) return null
        val handId = GameState.handId(player)
        val cards = hand(state, player)
        if (state.vars[PHASE] == "draw") {
            val top = state.top(GameState.DISCARD)
            return if (top != null && wants(state, player, top)) Action.Move(player, listOf(top.id), handId)
            else if (state.zone(GameState.DECK)!!.cards.isNotEmpty()) Action.Draw(player, GameState.DECK, handId)
            else top?.let { Action.Move(player, listOf(it.id), handId) }
        }
        if (!isDown(state, player)) {
            val plan = find(cards, ladder[rung(state, player) - 1])
            if (plan != null && plan.sumOf { it.size } < cards.size) return Action.Move(player, plan.flatten().map { it.id }, GameState.TABLE)
        } else {
            val melds = melds(state)
            // Keep one card to discard, unless the last card can be laid off to go out.
            for (c in cards) melds.forEachIndexed { i, m -> if (layOff(state, m, c) != null) return Action.Move(player, listOf(c.id), GameState.TABLE, index = i) }
        }
        return discardPick(state, player)?.let { Action.Move(player, listOf(it.id), GameState.DISCARD) }
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over || state.turn != player) return null
        val cards = hand(state, player)
        if (state.vars[PHASE] == "draw") {
            val top = state.top(GameState.DISCARD)
            return if (top != null && wants(state, player, top)) Hint("The ${cardName(top)} on the discard pile helps you. Take it.", listOf(top.id))
            else Hint("Nothing useful on the discard pile. Draw from the deck.")
        }
        if (!isDown(state, player)) {
            val plan = find(cards, ladder[rung(state, player) - 1])
            if (plan != null) return Hint("You have ${goalText(rung(state, player))}! Select these cards and tap Lay down.", plan.flatten().map { it.id })
        } else {
            val fits = cards.filter { c -> melds(state).any { layOff(state, it, c) != null } }
            if (fits.isNotEmpty()) return Hint("You can add ${fits.joinToString { cardName(it) }} to the table.", fits.map { it.id })
        }
        val bad = discardPick(state, player) ?: return null
        return Hint("Discard the card that helps least: ${cardName(bad)}.", listOf(bad.id))
    }

    override fun badges(state: GameState): Map<String, String> = state.players.associate { p ->
        val r = rung(state, p.id)
        p.id to (if (r > TOP) "Top!" else "Rung $r") + if (isDown(state, p.id) && state.vars[PHASE] != "scored") " · down" else ""
    }

    override fun status(state: GameState, viewer: String?): String {
        val result = state.vars[RESULT]
        if (state.over) {
            val w = state.winners
            return (result?.let { "$it " }.orEmpty()) + if (viewer in w) "You win!" else "${w.joinToString(" and ") { name(state, it) }} ${if (w.size > 1) "win" else "wins"}!"
        }
        if (state.vars[PHASE] == "scored") return "$result Tap Next round."
        val goal = viewer?.takeIf { v -> state.players.any { it.id == v } }?.let { v ->
            if (isDown(state, v)) " You're down." else " Your goal: ${goalText(rung(state, v))}."
        }.orEmpty()
        val turn = state.turn
        return when {
            turn != viewer -> "${name(state, turn)}'s turn.$goal"
            state.vars[PHASE] == "draw" -> "Your turn: draw a card.$goal"
            isDown(state, turn!!) -> "Add cards to the table, or tap a card to discard it."
            else -> "Lay down your goal if you have it, then tap a card to discard.$goal"
        }
    }
}
