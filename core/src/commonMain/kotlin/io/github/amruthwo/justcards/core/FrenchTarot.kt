// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name

/**
 * French Tarot for four, with the 78-card tarot deck ([TarotDeck]): the 21 trumps (the numbered major arcana), the
 * Excuse (The Fool) and four suits of fourteen. Everyone gets 18 cards and six go to the dog. One player, the taker,
 * bids to play alone against the other three; they need enough card points, fewer the more oudlers (trump 1,
 * trump 21 and the Excuse) they capture.
 *
 * This version keeps the heart of the game and leaves out the bonuses: no handfuls, no little one at the end, no slam.
 * The Excuse stays with the side that played it, without the half-point exchange. A game is four hands.
 *
 * Shares the trick table with the other trick games, for the clients: vars "layout" = "tricks", "trick" = who played
 * to the trick on the table in order, "won" = who took it once complete; zones "won:<player>" hold tricks taken.
 * Bids are Choose "contract" (value 0 to pass, or the multiplier): not "bid", which clients draw as number chips.
 * Its own vars: "phase" = "bid" | "dog" | "play" | "done", "dealer", "round", "bid:<player>" = 0 (pass) or the
 * contract's multiplier, "taker", "contract", "dog" = the dog's cards in words once shown, "result", "seats" (for
 * [Bots.takeOver] when someone leaves).
 */
object FrenchTarot : Game {
    override val id = "french-tarot"
    override val name = "French Tarot"
    override val players = 4..4
    override val scoreLabel = "points"
    override val group = Games.TAROT
    override val computers = true
    override val blurb = "The classic trick-taking game with the tarot deck: one taker against three, trumps and the Excuse."
    const val HANDS = 4

    val contracts = linkedMapOf(1 to "Petite", 2 to "Garde", 4 to "Garde sans", 6 to "Garde contre")

    override val guide = listOf(
        GuideSection("The deck", "78 tarot cards: four suits of 14 (king, queen, knight, jack, then 10 down to 1; knights are marked C, for cavalier), 21 trumps numbered 1 to 21, and the Excuse (The Fool). Trumps beat every suit card; higher trumps beat lower ones."),
        GuideSection("Taker against three", "Each hand, one player takes on the other three. Everyone gets 18 cards and six go face down to the dog."),
        GuideSection("Bidding", "Starting left of the dealer, each player passes or bids higher than the bid before: Petite, Garde, Garde sans, Garde contre. If everyone passes, the cards are dealt again. The highest bidder is the taker."),
        GuideSection("The dog", "Petite or Garde: the taker shows the dog, adds it to their hand and sets six cards aside (not kings, not the 1, 21 or Excuse, and trumps only if they must). Those six count for the taker. Garde sans: the dog stays hidden but counts for the taker. Garde contre: it counts for the defenders."),
        GuideSection("Playing", "Follow the suit led. If you can't, you must play a trump, and whenever trumps are on the table you must beat the highest one if you can. With neither, play anything. The Excuse can be played at any time; it never wins the trick and comes back to its own side."),
        GuideSection("Counting", "Oudlers (trump 1, trump 21, the Excuse) and kings are worth 4.5, queens 3.5, knights 2.5, jacks 1.5 and every other card 0.5; 91 in all. The taker needs 56 with no oudlers, 51 with one, 41 with two and 36 with all three."),
        GuideSection("Scoring", "The hand is worth 25 plus how far over or under the target the taker finished, times the contract: Petite 1, Garde 2, Garde sans 4, Garde contre 6. The taker wins or loses that from each defender. After four hands, the highest score wins."),
        GuideSection("Left out", "This version skips the bonuses of the full game: handfuls of trumps, the little one at the end, and slams."),
    )

    private const val PHASE = "phase"
    private const val DEALER = "dealer"
    private const val ROUND = "round"
    private const val TAKER = "taker"
    private const val CONTRACT = "contract"
    private const val TRICK = "trick"
    private const val WON = "won"
    private const val DOG = "dog"
    private const val RESULT = "result"
    private fun bidKey(p: String) = "bid:$p"
    fun wonId(p: String) = "won:$p"

    // ---- cards ---------------------------------------------------------------------------------------------------

    /** The trump number (1 to 21), 0 for the Excuse, null for a suit card. */
    fun trump(c: Card): Int? = TarotDeck.major(c)
    fun isExcuse(c: Card) = trump(c) == 0
    fun isTrump(c: Card) = (trump(c) ?: 0) > 0
    fun oudler(c: Card) = trump(c).let { it == 0 || it == 1 || it == 21 }
    private fun rankPower(r: Rank) = when (r) { Rank.JACK -> 11; Rank.KNIGHT -> 12; Rank.QUEEN -> 13; Rank.KING -> 14; else -> r.value }

    /** Card points, doubled so they stay whole: 91 points are 182 here. */
    fun points2(c: Card): Int = when {
        oudler(c) -> 9
        isTrump(c) -> 1
        else -> when (c.rank) { Rank.KING -> 9; Rank.QUEEN -> 7; Rank.KNIGHT -> 5; Rank.JACK -> 3; else -> 1 }
    }

    fun target(oudlers: Int) = when (oudlers) { 0 -> 56; 1 -> 51; 2 -> 41; else -> 36 }

    private fun sortKey(c: Card): Int = trump(c)?.let { it } ?: (100 * (1 + listOf(Suit.SPADES, Suit.HEARTS, Suit.CLUBS, Suit.DIAMONDS).indexOf(c.suit)) + rankPower(c.rank))

    private fun fmt(p2: Int) = if (p2 % 2 == 0) "${p2 / 2}" else "${p2 / 2}.5"

    // ---- setup ---------------------------------------------------------------------------------------------------

    override fun setup(seed: Long, players: List<Player>): GameState {
        val rng = SeededRandom(seed)
        val cards = TarotDeck.cards()
        val zones = buildList {
            add(Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = cards.map { Placed(it.id, false) }))
            add(Zone(GameState.DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK))
            add(Zone(GameState.TABLE, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD))
            for (p in players) add(Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id))
            for (p in players) add(Zone(wonId(p.id), ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.STACK, owner = p.id))
        }
        val s = GameState(0, seed, rng.state, cards.associateBy { it.id }, zones, players, game = id,
            vars = mapOf("layout" to "tricks", DEALER to players.last().id, ROUND to "1", "seats" to players.joinToString(",") { it.id }), scores = players.associate { it.id to 0 })
        return deal(s).copy(seq = 0)
    }

    /** Shuffles everything and deals 18 each (from the dealer's left) and six to the dog; bidding starts. */
    private fun deal(state: GameState): GameState {
        val rng = SeededRandom(state.rng)
        val all = state.zones.flatMap { z -> z.cards.map { it.id } }.sorted().shuffledWith(rng)
        val n = state.players.size
        val dealer = state.players.indexOfFirst { it.id == state.vars[DEALER] }.coerceAtLeast(0)
        val first = (dealer + 1) % n
        val hands = List(n) { i -> all.subList(i * 18, i * 18 + 18) }
        val dog = all.drop(18 * n)
        val s = state.copy(rng = rng.state, zones = state.zones.map { z ->
            when {
                z.id == GameState.DECK -> z.copy(cards = dog.map { Placed(it, false) })
                z.kind == ZoneKind.HAND -> {
                    val i = (state.players.indexOfFirst { it.id == z.owner } - first).mod(n)
                    z.copy(cards = hands[i].sortedBy { sortKey(state.card(it)) }.map { Placed(it, false) })
                }
                else -> z.copy(cards = emptyList())
            }
        })
        val keep = s.vars.filterKeys { it == DEALER || it == ROUND || it == "layout" || it == "seats" }
        return s.copy(vars = keep + (PHASE to "bid"), turn = state.players[first].id)
    }

    // ---- reading the state ---------------------------------------------------------------------------------------

    fun hand(s: GameState, p: String) = s.handOf(p)?.cards?.map { s.card(it.id) }.orEmpty()
    fun taker(s: GameState) = s.vars[TAKER]
    fun contract(s: GameState) = s.vars[CONTRACT]?.toIntOrNull() ?: 0
    private fun order(s: GameState) = s.vars[TRICK]?.split(",")?.filter { it.isNotEmpty() }.orEmpty()
    private fun complete(s: GameState) = s.vars[WON] != null
    fun current(s: GameState): List<Card> = if (complete(s)) emptyList() else s.zone(GameState.TABLE)!!.cards.map { s.card(it.id) }
    private fun highBid(s: GameState) = s.players.maxOf { s.vars[bidKey(it.id)]?.toIntOrNull() ?: 0 }
    private fun sameSide(s: GameState, a: String, b: String) = a == b || (a != taker(s) && b != taker(s))

    /** The suit led ("S", "H", "C", "D"), "T" for trumps, or null if nothing but the Excuse is down yet. */
    private fun led(cards: List<Card>): String? = cards.firstOrNull { !isExcuse(it) }?.let { if (isTrump(it)) "T" else it.suit!!.name.take(1) }
    private fun lane(c: Card) = if (isTrump(c)) "T" else if (isExcuse(c)) "E" else c.suit!!.name.take(1)

    private fun power(c: Card, led: String?): Int = when {
        isExcuse(c) -> -1
        isTrump(c) -> 100 + trump(c)!!
        lane(c) == led -> rankPower(c.rank)
        else -> 0
    }

    /** Who is winning the trick on the table, and with which card. */
    fun winning(s: GameState, cards: List<Card> = current(s)): Pair<String, Card>? {
        if (cards.isEmpty()) return null
        val l = led(cards)
        val i = cards.indices.maxBy { power(cards[it], l) }
        return order(s)[i] to cards[i]
    }

    /** The cards [p] may play now. */
    fun legal(s: GameState, p: String): List<Card> {
        val h = hand(s, p)
        val table = current(s)
        val l = led(table) ?: return h
        val excuse = h.filter(::isExcuse)
        val trumps = h.filter(::isTrump)
        val top = table.filter(::isTrump).maxOfOrNull { trump(it)!! } ?: 0
        fun overtrump() = trumps.filter { trump(it)!! > top }.ifEmpty { trumps }
        if (l != "T") {
            val follow = h.filter { lane(it) == l }
            if (follow.isNotEmpty()) return follow + excuse
        }
        if (trumps.isNotEmpty()) return overtrump() + excuse
        return h
    }

    private fun whyNot(s: GameState, p: String, c: Card): Reason? {
        if (c in legal(s, p)) return null
        val l = led(current(s))
        val h = hand(s, p)
        return when {
            l != null && l != "T" && h.any { lane(it) == l } -> Reason("follow_suit", "Follow the suit led.")
            h.any { isTrump(it) && c.let { x -> isTrump(x) } } -> Reason("overtrump", "You must play a higher trump than the one on the table.")
            else -> Reason("trump", "You can't follow, so you must play a trump.")
        }
    }

    // ---- rules ---------------------------------------------------------------------------------------------------

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (state.players.none { it.id == action.by }) return GameRules.notInThisGame
        val phase = state.vars[PHASE]
        if (phase == "done") return if (action is Action.Choose && action.choice == "next") null else Reason("hand_over", "This hand is over. Tap Next hand.")
        if (action.by != state.turn) return GameRules.notYourTurn
        return when (phase) {
            "bid" -> if (action !is Action.Choose || action.choice != "contract") Reason("bid", "Pass or bid.") else {
                val v = action.value?.toIntOrNull()
                when {
                    v == null || (v != 0 && v !in contracts) -> Reason("bad_bid", "Pass, or bid one of the contracts.")
                    v != 0 && v <= highBid(state) -> Reason("too_low", "Bid higher than ${contracts[highBid(state)]}, or pass.")
                    else -> null
                }
            }
            "dog" -> if (action !is Action.Move || action.to != wonId(action.by)) Reason("set_aside", "Select six cards to set aside.") else asideReason(state, action.by, action.cards)
            "play" -> when {
                action !is Action.Move -> Reason("play_card", "Play a card.")
                action.cards.size != 1 || action.to != GameState.TABLE -> Reason("one_card", "Play one card to the middle.")
                state.zoneOf(action.cards.single())?.id != GameState.handId(action.by) -> Reason("not_yours", "Play a card from your hand.")
                else -> whyNot(state, action.by, state.card(action.cards.single()))
            }
            else -> GameRules.notInThisGame
        }
    }

    /** What may go in the taker's set-aside: no kings or oudlers, and trumps only when nothing else is left. */
    private fun canSetAside(c: Card) = c.rank != Rank.KING && !oudler(c)

    private fun asideReason(s: GameState, p: String, ids: List<Int>): Reason? {
        if (ids.size != 6) return Reason("six", "Set aside exactly six cards.")
        if (ids.any { s.zoneOf(it)?.id != GameState.handId(p) }) return Reason("not_yours", "Set aside cards from your hand.")
        val cards = ids.map { s.card(it) }
        if (cards.any { !canSetAside(it) }) return Reason("no_kings", "Kings, the 1, the 21 and the Excuse can't be set aside.")
        val plain = hand(s, p).count { canSetAside(it) && !isTrump(it) }
        if (cards.count(::isTrump) > (6 - plain).coerceAtLeast(0)) return Reason("no_trumps", "Set aside trumps only if you have nothing else to put there.")
        return null
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> {
        if (action.choice == "next") {
            val s = state.withVar(DEALER, state.nextPlayer(state.vars[DEALER])).withVar(ROUND, ((state.vars[ROUND]?.toIntOrNull() ?: 1) + 1).toString())
            return deal(s) to Summary("deal", action.by, GameState.DECK, count = 78)
        }
        val v = action.value!!.toInt()
        var s = state.withVar(bidKey(action.by), v.toString())
        val bids = s.players.count { s.vars[bidKey(it.id)] != null }
        if (bids < s.players.size) return s.copy(turn = s.nextPlayer(action.by)) to Summary(if (v == 0) "pass" else "bid", action.by)
        val best = highBid(s)
        if (best == 0) {
            // Everyone passed: the next dealer deals again.
            s = deal(s.withVar(DEALER, s.nextPlayer(s.vars[DEALER])).withVar(RESULT, null))
            return s.withVar(RESULT, "Everyone passed, so the cards were dealt again.") to Summary("deal", action.by, GameState.DECK, count = 78)
        }
        val taker = s.players.first { s.vars[bidKey(it.id)] == best.toString() }.id
        s = s.withVar(TAKER, taker).withVar(CONTRACT, best.toString())
        val dog = s.zone(GameState.DECK)!!
        val dogCards = dog.cards.map { s.card(it.id) }
        s = when (best) {
            1, 2 -> {
                val hand = s.handOf(taker)!!
                val all = (hand.cards + dog.cards.map { it.copy(up = false) }).sortedBy { sortKey(s.card(it.id)) }
                s.withZone(dog.copy(cards = emptyList())).withZone(hand.copy(cards = all))
                    .withVar(DOG, dogCards.sortedBy(::sortKey).joinToString { cardName(it) }).withVar(PHASE, "dog").copy(turn = taker)
            }
            else -> {
                val to = if (best == 4) taker else s.players.first { it.id != taker }.id
                val pile = s.zone(wonId(to))!!
                startPlay(s.withZone(dog.copy(cards = emptyList())).withZone(pile.copy(cards = pile.cards + dog.cards.map { it.copy(up = false) })))
            }
        }
        return s to Summary("bid", action.by)
    }

    private fun startPlay(s: GameState): GameState {
        val dealer = s.players.indexOfFirst { it.id == s.vars[DEALER] }
        return s.withVar(PHASE, "play").copy(turn = s.players[(dealer + 1) % s.players.size].id)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        if (action is Action.Leave) return Bots.takeOver(state, action.player, summary.count)
        if (action !is Action.Move) return state
        if (state.vars[PHASE] == "dog") return startPlay(state)
        if (state.vars[PHASE] != "play") return state
        var s = state
        val p = action.by
        // The trick still on the table goes to whoever took it as the next one starts.
        if (complete(s)) s = collect(s, keepLast = true)
        val order = order(s) + p
        s = s.withVar(TRICK, order.joinToString(","))
        if (order.size < s.players.size) return s.copy(turn = s.nextPlayer(p))
        val (w, _) = winning(s)!!
        s = s.withVar(WON, w)
        return if (s.players.all { hand(s, it.id).isEmpty() }) score(collect(s, keepLast = false)) else s.copy(turn = w)
    }

    /** Puts the finished trick in its winner's pile; the Excuse goes to its own side. [keepLast]: leave the newest card on the table. */
    private fun collect(s: GameState, keepLast: Boolean): GameState {
        val table = s.zone(GameState.TABLE)!!
        val trick = if (keepLast) table.cards.dropLast(1) else table.cards
        val w = s.vars[WON]!!
        val who = order(s)
        var out = s
        trick.forEachIndexed { i, placed ->
            val c = s.card(placed.id)
            // The Excuse stays with its own side (the taker, or the defender who played it).
            val to = if (isExcuse(c) && !sameSide(s, who[i], w)) who[i] else w
            val pile = out.zone(wonId(to))!!
            out = out.withZone(pile.copy(cards = pile.cards + placed.copy(up = false)))
        }
        return out.withZone(out.zone(GameState.TABLE)!!.copy(cards = if (keepLast) listOf(table.cards.last()) else emptyList()))
            .withVar(WON, null).withVar(TRICK, null)
    }

    private fun score(state: GameState): GameState {
        val t = taker(state)!!
        val won = state.zone(wonId(t))!!.cards.map { state.card(it.id) }
        val p2 = won.sumOf(::points2)
        val oudlers = won.count(::oudler)
        val need = target(oudlers)
        val made = p2 >= need * 2
        val diff = (kotlin.math.abs(p2 - need * 2) + 1) / 2
        val worth = (25 + diff) * contract(state)
        val scores = state.players.associate { p ->
            val delta = if (p.id == t) (if (made) 3 else -3) * worth else (if (made) -1 else 1) * worth
            p.id to (state.scores[p.id] ?: 0) + delta
        }
        val line = "${name(state, t)} (${contracts[contract(state)]}) took ${fmt(p2)} with $oudlers oudler${if (oudlers == 1) "" else "s"}, " +
            "needing $need: ${if (made) "made it" else "fell short"}, ${if (made) "+" else "-"}${worth * 3}."
        var s = state.copy(scores = scores, turn = null).withVar(RESULT, line).withVar(PHASE, "done")
        if ((s.vars[ROUND]?.toIntOrNull() ?: 1) >= HANDS) {
            val best = scores.values.max()
            s = s.copy(over = true, winners = scores.filterValues { it == best }.keys.toList())
        }
        return s
    }

    // ---- what players see ----------------------------------------------------------------------------------------

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.players.none { it.id == player }) return emptyList()
        return when (state.vars[PHASE]) {
            "done" -> listOf(Option("Next hand", Action.Choose(player, "next"), primary = true))
            "bid" -> if (state.turn != player) emptyList() else {
                val advice = bidAdvice(state, player)
                listOf(Option("Pass", Action.Choose(player, "contract", "0"), primary = advice == 0)) + contracts.map { (v, label) ->
                    val ok = v > highBid(state)
                    Option(label, Action.Choose(player, "contract", v.toString()), ok, if (ok) null else "Bid higher than ${contracts[highBid(state)]}.", primary = ok && advice == v)
                }
            }
            "dog" -> if (state.turn != player) emptyList() else
                listOf(Option("Set aside", Action.Move(player, emptyList(), wonId(player)), cards = hand(state, player).filter(::canSetAside).map { it.id }, selection = true, primary = true))
            "play" -> if (state.turn != player) emptyList() else {
                val best = pick(state, player)
                hand(state, player).map { c ->
                    val why = whyNot(state, player, c)
                    Option("Play", Action.Move(player, listOf(c.id), GameState.TABLE), why == null, why?.message, listOf(c.id), primary = c == best)
                }
            }
            else -> emptyList()
        }
    }

    /** How strong a hand is for taking: oudlers, trumps (big ones more), kings and queens. */
    fun handValue(cards: List<Card>): Int {
        var v = 0
        for (c in cards) v += when {
            oudler(c) -> if (trump(c) == 1 && cards.count(::isTrump) < 5) 4 else 10
            isTrump(c) -> if (trump(c)!! >= 16) 3 else 2
            c.rank == Rank.KING -> 6
            c.rank == Rank.QUEEN -> 3
            c.rank == Rank.KNIGHT -> 2
            else -> 0
        }
        return v
    }

    private fun bidAdvice(s: GameState, p: String): Int {
        val v = handValue(hand(s, p))
        val want = when { v >= 95 -> 6; v >= 82 -> 4; v >= 62 -> 2; v >= 50 -> 1; else -> 0 }
        return if (want > highBid(s)) want else 0
    }

    /** The six a computer taker sets aside: low cards of its shortest suits, to void them. */
    private fun asidePick(s: GameState, p: String): List<Int> {
        val h = hand(s, p)
        val plain = h.filter { canSetAside(it) && !isTrump(it) }
        val bySuit = plain.groupBy { it.suit }
        val ordered = plain.sortedWith(compareBy<Card>({ bySuit.getValue(it.suit).size }, { points2(it) }, { rankPower(it.rank) }))
        val pick = ordered.take(6).toMutableList()
        if (pick.size < 6) pick += h.filter { isTrump(it) && !oudler(it) }.sortedBy { trump(it) }.take(6 - pick.size)
        return pick.map { it.id }
    }

    /** A computer player's card: win tricks worth winning cheaply, feed points to a winning partner, else throw low. */
    fun pick(s: GameState, p: String): Card {
        val options = legal(s, p)
        if (options.size == 1) return options.single()
        val table = current(s)
        val noExcuse = options.filter { !isExcuse(it) }
        val excuse = options.firstOrNull(::isExcuse)
        val handSize = hand(s, p).size
        val isTaker = p == taker(s)
        if (led(table) == null) {
            // Leading. The taker with many trumps draws them out; otherwise a king, or a low card of a long suit.
            val trumps = noExcuse.filter(::isTrump)
            if (isTaker && trumps.size >= 7) return trumps.filter { trump(it) != 1 }.maxByOrNull { trump(it)!! } ?: trumps.first()
            noExcuse.firstOrNull { it.rank == Rank.KING && !isTrump(it) }?.let { return it }
            val plain = noExcuse.filter { !isTrump(it) }
            if (plain.isNotEmpty()) {
                val bySuit = plain.groupBy { it.suit }
                return plain.filter { bySuit.getValue(it.suit).size == bySuit.values.maxOf { l -> l.size } }.minBy { rankPower(it.rank) }
            }
            if (excuse != null && handSize <= 3) return excuse
            return noExcuse.filter { trump(it) != 1 }.minByOrNull { trump(it) ?: 0 } ?: options.first()
        }
        val (w, wc) = winning(s)!!
        val l = led(table)
        val last = order(s).size == s.players.size - 1
        val takerPlayed = isTaker || taker(s) in order(s)
        val friendWins = !isTaker && w != taker(s) && (last || takerPlayed || power(wc, l) >= 115)
        val beats = noExcuse.filter { power(it, l) > power(wc, l) }
        val worth = table.sumOf(::points2)
        return when {
            friendWins -> noExcuse.filter { !isTrump(it) || trump(it) != 1 }.maxByOrNull { points2(it) * 10 - (if (isTrump(it)) 5 else 0) } ?: options.first()
            beats.isNotEmpty() && (worth >= 4 || last || isTaker) -> beats.filter { trump(it) != 1 || last }.minByOrNull { power(it, l) } ?: beats.minBy { power(it, l) }
            excuse != null && handSize <= 4 -> excuse
            else -> noExcuse.filter { trump(it) != 1 }.minByOrNull { points2(it) * 100 + power(it, l) } ?: noExcuse.minByOrNull { points2(it) } ?: options.first()
        }
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.over || state.turn != player) return null
        return when (state.vars[PHASE]) {
            "bid" -> Action.Choose(player, "contract", bidAdvice(state, player).toString())
            "dog" -> Action.Move(player, asidePick(state, player), wonId(player))
            "play" -> Action.Move(player, listOf(pick(state, player).id), GameState.TABLE)
            else -> null
        }
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over || state.turn != player) return null
        return when (state.vars[PHASE]) {
            "bid" -> {
                val v = bidAdvice(state, player)
                Hint(if (v == 0) "Your hand isn't strong enough to take on three players. Pass." else "A good hand: try ${contracts[v]}. Oudlers, long trumps and kings make a taker.")
            }
            "dog" -> {
                val ids = asidePick(state, player)
                Hint("Select six cards to set aside. Emptying a short suit lets you trump it later.", ids)
            }
            "play" -> {
                val c = pick(state, player)
                Hint("A good choice: ${cardName(c)}.", listOf(c.id))
            }
            else -> null
        }
    }

    override fun badges(state: GameState): Map<String, String> {
        val t = taker(state)
        return when (state.vars[PHASE]) {
            "bid" -> state.players.mapNotNull { p -> state.vars[bidKey(p.id)]?.toIntOrNull()?.let { p.id to (contracts[it] ?: "Pass") } }.toMap()
            else -> if (t == null) emptyMap() else state.players.associate { p -> p.id to if (p.id == t) "taker · ${contracts[contract(state)]}" else "defence" }
        }
    }

    override fun status(state: GameState, viewer: String?): String {
        if (state.over) {
            val names = state.winners.map { if (it == viewer) "You" else name(state, it) }
            return (state.vars[RESULT]?.let { "$it " }.orEmpty()) + if (viewer in state.winners) "You win!" else "${names.joinToString(" and ")} win${if (names.size == 1) "s" else ""}!"
        }
        val turn = state.turn
        val t = taker(state)
        return when (state.vars[PHASE]) {
            "done" -> state.vars[RESULT] ?: "Hand over."
            "bid" -> (state.vars[RESULT]?.let { "$it " }.orEmpty()) + if (turn == viewer) "Your bid." else "${name(state, turn)} is bidding."
            "dog" -> "The dog: ${state.vars[DOG]}. " + if (turn == viewer) "Select six cards to set aside." else "${name(state, turn)} is setting six aside."
            else -> {
                val wonBy = state.vars[WON]?.let { if (it == viewer) "You took the trick. " else "${name(state, it)} took the trick. " }.orEmpty()
                val who = if (t == viewer) "You're the taker (${contracts[contract(state)]})." else "${name(state, t)} is the taker (${contracts[contract(state)]})."
                wonBy + (if (turn == viewer) "Your turn. " else "${name(state, turn)}'s turn. ") + who
            }
        }
    }
}
