// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name
import io.github.amruthwo.justcards.core.GameRules.suitName
import io.github.amruthwo.justcards.core.GameRules.suitSymbol

/**
 * The parts every trick-taking game shares, so Hearts, Spades and Euchre only add their own bidding, passing and
 * scoring. Four seats; seats 1 and 3 are partners, as are 2 and 4, in games with [partners].
 *
 * Zones: the deck, a discard pile (Euchre's buried cards), "table" (the trick, cards in the order played), every
 * player's hand, and "won:<player>" for the tricks they took, face down.
 *
 * vars (all public): "layout" = "tricks" (clients lay the trick out toward the players), "phase", "dealer",
 * "round" (hand number, from 1), "trick" = the players who played to the trick on the table, in order, matching its
 * cards, "won" = who took the trick on the table once it's complete (it stays there until they lead again, so
 * everyone sees it), "took:<player>" = tricks taken this hand, "trump" = the trump suit's letter, "broken" = "1"
 * once hearts (Hearts) or spades (Spades) have been played, "result" = how the last hand scored, in words.
 */
abstract class TrickGame : Game {
    override val players = 4..4
    override val scoreLabel = "points"
    override val group = Games.TRICKS
    override val computers = true
    open val handSize = 13
    /** Cards each player gets this hand (Oh Hell! changes it from hand to hand). */
    open fun cardsFor(s: GameState): Int = handSize
    /** Points that end the game. */
    abstract val target: Int
    open val partners = false
    open fun deck(): List<Card> = Decks.standard()
    /** Extra zones per player (Hearts' passing pile). */
    open fun extraZones(p: Player): List<Zone> = emptyList()

    companion object {
        const val PHASE = "phase"
        const val PLAY = "play"
        const val DONE = "done"
        const val TRICK = "trick"
        const val WON = "won"
        const val TRUMP = "trump"
        const val BROKEN = "broken"
        const val DEALER = "dealer"
        const val ROUND = "round"
        const val LAYOUT = "layout"
        const val RESULT = "result"
        /** Everyone's seat, in order, so a computer player can take the seat of someone who leaves. */
        const val SEATS = "seats"
        const val LAST_DEALT = "lastDealt"
        fun took(p: String) = "took:$p"
        fun wonId(p: String) = "won:$p"
        /** Ace high. */
        fun high(r: Rank) = if (r == Rank.ACE) 14 else r.value
        fun suitOf(letter: String?): Suit? = Suit.standard.firstOrNull { it.name.first().toString() == letter }
        fun letter(s: Suit) = s.name.first().toString()
    }

    // ------------------------------------------------------------------ what each game decides

    /** Sets the phase and turn once the cards are dealt: passing, bidding or straight to play. */
    abstract fun startHand(s: GameState): GameState
    /** Scores a finished hand: [GameState.scores], the "result" words, and the end of the game if it came. */
    abstract fun scoreHand(s: GameState): GameState
    /** Judges moves outside the play phase (passing, bidding, Euchre's discard). */
    open fun checkPhase(s: GameState, a: Action): Reason? = GameRules.notInThisGame
    /** Moves outside the play phase, after the engine applied them (a pass, a discard). */
    open fun afterPhase(s: GameState, a: Action, summary: Summary): GameState = s
    open fun choosePhase(s: GameState, a: Action.Choose): Pair<GameState, Summary>? = null
    open fun optionsPhase(s: GameState, p: String): List<Option> = emptyList()
    open fun hintPhase(s: GameState, p: String): Hint? = null
    open fun statusPhase(s: GameState, viewer: String?): String = ""
    open fun badgePhase(s: GameState, p: String): String? = null
    /** Vars kept from one hand to the next (besides dealer, round, layout). */
    open fun keeps(key: String) = false
    /** Why [c] can't lead now, if it can't. */
    open fun leadRule(s: GameState, p: String, c: Card, hand: List<Card>): Reason? = null
    /** Why [c] can't be played when [p] has none of the suit led, if it can't. */
    open fun discardRule(s: GameState, p: String, c: Card, hand: List<Card>): Reason? = null
    /** Something to note after a card is played (hearts broken). */
    open fun onPlayed(s: GameState, p: String, c: Card): GameState = s
    /** The suit a card counts as (Euchre's left bower is trump). */
    open fun suitOf(s: GameState, c: Card): Suit = c.suit!!
    /** How strong [c] is in a trick led with [led]: highest takes it; below zero can't win. */
    open fun power(s: GameState, c: Card, led: Suit): Int = when {
        c.suit == trump(s) -> 100 + high(c.rank)
        suitOf(s, c) == led -> high(c.rank)
        else -> -1
    }
    /** The card a computer player would play, and that hints suggest. */
    abstract fun pick(s: GameState, p: String): Card
    /** A computer player's move outside the play phase. */
    open fun botPhase(s: GameState, p: String): Action? = null
    /** Whether [p] sits this hand out (Euchre: the partner of someone going alone). */
    open fun sitsOut(s: GameState, p: String): Boolean = false
    /** Something to note when [w] takes a trick (King's last two tricks). */
    open fun onTrickWon(s: GameState, w: String): GameState = s
    /** The hand can end before every card is played (King, once nothing more can be scored). */
    open fun handOver(s: GameState): Boolean = false
    /** Narrows [follow], the cards of the suit led that [p] holds, for games with more rules than following suit. */
    open fun followRule(s: GameState, p: String, follow: List<Card>): List<Card> = follow
    /** Why [c] can't be played when [p] can follow suit but the game asks for more (King: head the trick). */
    open fun followReason(s: GameState, p: String, c: Card): Reason? = null
    /** Whether [p] is dealt cards this hand (a pack's knockout game leaves out players who are out). */
    open fun dealtTo(s: GameState, p: String): Boolean = true
    /** Keep the id of the last card dealt (to the dealer) in "lastDealt", for a trump turned up from the dealer's hand. */
    open val markLastDealt = false

    // ------------------------------------------------------------------ helpers

    fun trump(s: GameState): Suit? = suitOf(s.vars[TRUMP])
    fun hand(s: GameState, p: String): List<Card> = s.handOf(p)?.cards?.map { s.card(it.id) }.orEmpty()
    fun seat(s: GameState, p: String) = s.players.indexOfFirst { it.id == p }
    fun partner(s: GameState, p: String): String? = if (!partners) null else s.players.getOrNull((seat(s, p) + 2) % 4)?.id
    fun team(s: GameState, p: String) = seat(s, p) % 2
    fun teamOf(s: GameState, t: Int) = s.players.filterIndexed { i, _ -> i % 2 == t }.map { it.id }
    fun teamName(s: GameState, t: Int, viewer: String?) = teamOf(s, t).let { ids ->
        if (viewer in ids) "You and ${name(s, ids.first { it != viewer })}" else ids.joinToString(" and ") { name(s, it) }
    }
    fun tricksTaken(s: GameState, p: String) = s.vars[took(p)]?.toIntOrNull() ?: 0
    fun dealer(s: GameState) = s.vars[DEALER] ?: s.players.last().id
    /** The players in this hand, in seat order. */
    fun active(s: GameState): List<String> = s.players.map { it.id }.filter { !sitsOut(s, it) }
    /** The next player after [p] who is in this hand. */
    fun nextActive(s: GameState, p: String?): String? {
        val ids = s.players.map { it.id }
        val i = ids.indexOf(p)
        return (ids.drop(i + 1) + ids.take(i + 1)).firstOrNull { !sitsOut(s, it) }
    }
    fun order(s: GameState): List<String> = s.vars[TRICK]?.split(",")?.filter { it.isNotEmpty() }.orEmpty()
    /** The trick on the table is complete (waiting for its winner to lead). */
    fun complete(s: GameState) = s.vars[WON] != null
    /** The cards of the trick being played now (empty when leading). */
    fun current(s: GameState): List<Card> = if (complete(s)) emptyList() else s.zone(GameState.TABLE)!!.cards.map { s.card(it.id) }
    fun ledSuit(s: GameState): Suit? = current(s).firstOrNull()?.let { suitOf(s, it) }
    /** Cards [p] has taken this hand, including a finished trick still on the table. */
    fun taken(s: GameState, p: String): List<Card> =
        s.zone(wonId(p))?.cards.orEmpty().map { s.card(it.id) } + if (s.vars[WON] == p) s.zone(GameState.TABLE)!!.cards.map { s.card(it.id) } else emptyList()
    /** Whoever's card is winning the trick being played now, and that card. */
    fun winning(s: GameState): Pair<String, Card>? {
        val cards = current(s)
        if (cards.isEmpty()) return null
        val led = suitOf(s, cards.first())
        val i = cards.indices.maxBy { power(s, cards[it], led) }
        return order(s)[i] to cards[i]
    }
    fun firstTrick(s: GameState) = !complete(s) && s.players.all { s.zone(wonId(it.id))?.cards.isNullOrEmpty() }

    /** The cards [p] may play now. */
    fun legal(s: GameState, p: String): List<Card> {
        val h = hand(s, p)
        val led = ledSuit(s) ?: return h.filter { leadRule(s, p, it, h) == null }.ifEmpty { h }
        val follow = h.filter { suitOf(s, it) == led }
        if (follow.isNotEmpty()) return followRule(s, p, follow).ifEmpty { follow }
        return h.filter { discardRule(s, p, it, h) == null }.ifEmpty { h }
    }

    /** Why [c] can't be played now (for grayed-out buttons and refusals). */
    fun whyNot(s: GameState, p: String, c: Card): Reason? {
        if (c in legal(s, p)) return null
        val h = hand(s, p)
        val led = ledSuit(s) ?: return leadRule(s, p, c, h)
        if (h.any { suitOf(s, it) == led }) return if (suitOf(s, c) == led) followReason(s, p, c) ?: Reason("follow_suit", "Follow suit: play ${a(led)}.") else Reason("follow_suit", "Follow suit: play ${a(led)}.")
        return discardRule(s, p, c, h)
    }

    fun a(suit: Suit) = when (suit) { Suit.HEARTS -> "a heart"; Suit.SPADES -> "a spade"; Suit.CLUBS -> "a club"; Suit.DIAMONDS -> "a diamond"; Suit.STARS -> "a star" }

    /** Suits in alternating colors, high cards to the right: how dealt hands are arranged. */
    open fun sortKey(c: Card): Int = listOf(Suit.CLUBS, Suit.DIAMONDS, Suit.SPADES, Suit.HEARTS).indexOf(c.suit) * 100 + high(c.rank)

    // ------------------------------------------------------------------ setup and dealing

    override fun setup(seed: Long, players: List<Player>): GameState {
        val rng = SeededRandom(seed)
        val cards = deck()
        val zones = buildList {
            add(Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = cards.map { Placed(it.id, false) }))
            add(Zone(GameState.DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK))
            add(Zone(GameState.TABLE, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD))
            for (p in players) add(Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id))
            for (p in players) add(Zone(wonId(p.id), ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.STACK, owner = p.id))
            for (p in players) addAll(extraZones(p))
        }
        val s = GameState(0, seed, rng.state, cards.associateBy { it.id }, zones, players, game = id,
            vars = mapOf(LAYOUT to "tricks", DEALER to players.last().id, ROUND to "1", SEATS to players.joinToString(",") { it.id }), scores = players.associate { it.id to 0 })
        return deal(s).copy(seq = 0)
    }

    /** Gathers every card, shuffles, deals [handSize] to each player from the dealer's left, and starts the hand. */
    fun deal(state: GameState): GameState {
        val rng = SeededRandom(state.rng)
        val all = state.zones.flatMap { z -> z.cards.map { it.id } }.sorted().shuffledWith(rng)
        val n = state.players.size
        val first = (seat(state, dealer(state)) + 1) % n
        val hands = List(n) { mutableListOf<Int>() }
        val to = (0 until n).map { (first + it) % n }.filter { dealtTo(state, state.players[it].id) }
        var k = 0
        repeat(cardsFor(state)) { for (i in to) hands[i] += all[k++] }
        val rest = all.drop(k)
        var s = state.copy(rng = rng.state, zones = state.zones.map { z ->
            when {
                z.id == GameState.DECK -> z.copy(cards = rest.map { Placed(it, false) })
                z.kind == ZoneKind.HAND -> {
                    val i = state.players.indexOfFirst { it.id == z.owner }
                    z.copy(cards = hands[i].sortedBy { sortKey(state.card(it)) }.map { Placed(it, false) })
                }
                else -> z.copy(cards = emptyList())
            }
        })
        s = s.copy(vars = s.vars.filterKeys { it == DEALER || it == ROUND || it == LAYOUT || it == SEATS || keeps(it) })
        if (markLastDealt && k > 0) s = s.withVar(LAST_DEALT, all[k - 1].toString())
        return startHand(s)
    }

    /** Ends the hand: scores it and waits for someone to deal the next (or ends the game). */
    private fun endHand(state: GameState): GameState {
        return scoreHand(state).copy(turn = null).withVar(PHASE, DONE)
    }

    // ------------------------------------------------------------------ rules

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (state.players.none { it.id == action.by }) return GameRules.notInThisGame
        return when (state.vars[PHASE]) {
            PLAY -> checkPlay(state, action)
            DONE -> if (action is Action.Choose && action.choice == "next") null else Reason("hand_over", "This hand is over. Tap Next hand to deal again.")
            else -> checkPhase(state, action)
        }
    }

    private fun checkPlay(s: GameState, a: Action): Reason? {
        if (a.by != s.turn) return GameRules.notYourTurn
        if (a !is Action.Move) return if (a is Action.Choose) Reason("play_card", "Play a card.") else GameRules.notInThisGame
        if (a.cards.size != 1 || a.to != GameState.TABLE) return Reason("one_card", "Play one card to the middle.")
        if (s.zoneOf(a.cards.single())?.id != GameState.handId(a.by)) return Reason("not_yours", "Play a card from your hand.")
        return whyNot(s, a.by, s.card(a.cards.single()))
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary>? {
        if (action.choice == "next" && state.vars[PHASE] == DONE) {
            val s = state.withVar(DEALER, state.nextPlayer(dealer(state))).withVar(ROUND, ((state.vars[ROUND]?.toIntOrNull() ?: 1) + 1).toString())
            return deal(s) to Summary("deal", action.by, GameState.DECK, null, count = cardsFor(s) * state.players.size)
        }
        return choosePhase(state, action)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        if (action is Action.Leave) return Bots.takeOver(state, action.player, summary.count)
        if (action is Action.Join || action is Action.Rename || action is Action.Sort || action is Action.Reorder) return state
        if (state.vars[PHASE] != PLAY || action !is Action.Move) return afterPhase(state, action, summary)
        var s = state
        val p = action.by
        val table = s.zone(GameState.TABLE)!!
        // The finished trick still on the table goes to whoever took it, as the next one is led.
        s.vars[WON]?.let { w ->
            val pile = s.zone(wonId(w))!!
            s = s.withZone(pile.copy(cards = pile.cards + table.cards.dropLast(1).map { it.copy(up = false) }))
                .withZone(table.copy(cards = listOf(table.cards.last()))).withVar(WON, null).withVar(TRICK, null)
        }
        val order = order(s) + p
        s = onPlayed(s.withVar(TRICK, order.joinToString(",")), p, s.card(action.cards.single()))
        if (order.size < active(s).size) return s.copy(turn = nextActive(s, p))
        val (w, _) = winning(s)!!
        s = onTrickWon(s.withVar(WON, w).withVar(took(w), (tricksTaken(s, w) + 1).toString()), w)
        return if (s.players.all { hand(s, it.id).isEmpty() } || handOver(s)) endHand(s) else s.copy(turn = w)
    }

    // ------------------------------------------------------------------ what players see and can do

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.players.none { it.id == player }) return emptyList()
        return when (state.vars[PHASE]) {
            DONE -> listOf(Option("Next hand", Action.Choose(player, "next"), primary = true))
            PLAY -> if (state.turn != player) emptyList() else {
                val best = pick(state, player)
                hand(state, player).map { c ->
                    val why = whyNot(state, player, c)
                    Option("Play", Action.Move(player, listOf(c.id), GameState.TABLE), why == null, why?.message, listOf(c.id), primary = c == best)
                }
            }
            else -> optionsPhase(state, player)
        }
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.over) return null
        return when (state.vars[PHASE]) {
            DONE -> null // people deal the next hand when they're ready
            PLAY -> if (state.turn == player) Action.Move(player, listOf(pick(state, player).id), GameState.TABLE) else null
            else -> botPhase(state, player)
        }
    }

    override fun hint(state: GameState, player: String): Hint? = when (state.vars[PHASE]) {
        PLAY -> if (state.turn != player) null else {
            val c = pick(state, player)
            val led = ledSuit(state)
            val follow = led != null && hand(state, player).any { suitOf(state, it) == led }
            Hint((if (follow) "Follow suit: play ${a(led!!)}. " else "") + "A good choice: ${cardName(c)}. ${why(state, player, c)}".trim(), listOf(c.id))
        }
        DONE -> null
        else -> hintPhase(state, player)
    }

    /** A few words on why [pick] chose [c]. */
    open fun why(s: GameState, p: String, c: Card): String {
        val w = winning(s)
        return when {
            w == null -> ""
            partners && w.first == partner(s, p) && power(s, c, ledSuit(s)!!) < power(s, w.second, ledSuit(s)!!) -> "Your partner is winning this trick."
            power(s, c, ledSuit(s)!!) > power(s, w.second, ledSuit(s)!!) -> "It takes the trick."
            else -> "It can't win, so keep your better cards."
        }
    }

    override fun status(state: GameState, viewer: String?): String {
        if (state.over) {
            val names = state.winners.map { if (it == viewer) "You" else name(state, it) }
            val result = state.vars[RESULT]?.let { " $it" }.orEmpty()
            return when {
                viewer in state.winners -> "You win!$result"
                else -> "${names.joinToString(" and ")} win${if (names.size == 1 && names[0] != "You") "s" else ""}!$result"
            }
        }
        return when (state.vars[PHASE]) {
            DONE -> state.vars[RESULT] ?: "Hand over."
            PLAY -> {
                val trumpNote = trump(state)?.takeIf { this !is Hearts }?.let { " Trump: ${suitSymbol(it)}." }.orEmpty()
                val wonBy = state.vars[WON]?.let { if (it == viewer) "You took the trick. " else "${name(state, it)} took the trick. " }.orEmpty()
                val turn = state.turn
                when {
                    turn == viewer && ledSuit(state) == null -> "${wonBy}Your lead.$trumpNote"
                    turn == viewer -> "Your turn: ${ledSuit(state)?.let { "${suitName(it)} led" }}.$trumpNote"
                    else -> "$wonBy${name(state, turn)}'s turn.$trumpNote"
                }
            }
            else -> statusPhase(state, viewer)
        }
    }

    override fun badges(state: GameState): Map<String, String> = state.players.mapNotNull { p ->
        val playing = state.vars[PHASE] == PLAY || state.vars[PHASE] == DONE
        (badgePhase(state, p.id) ?: if (playing) "took ${tricksTaken(state, p.id)}" else null)?.let { p.id to it }
    }.toMap()

    // ------------------------------------------------------------------ shared play for computer players

    /** Lowest first: rank, with trumps above everything else. */
    fun strength(s: GameState, c: Card): Int = (if (suitOf(s, c) == trump(s)) 100 else 0) + power(s, c, suitOf(s, c))

    /**
     * Plain trick-taking sense for games where tricks are good (Spades, Euchre): don't beat your partner, win as
     * cheaply as you can, and otherwise throw your weakest card. [wantTricks] false (a nil bid, enough tricks
     * already) plays to lose instead.
     */
    fun playToWin(s: GameState, p: String, wantTricks: Boolean = true): Card {
        val options = legal(s, p)
        val w = winning(s)
        val led = ledSuit(s)
        if (w == null || led == null) {
            // Leading: a sure winner if there is one, otherwise something small.
            if (!wantTricks) return options.minBy { strength(s, it) }
            val sure = options.filter { isBoss(s, it) && suitOf(s, it) != trump(s) }
            return sure.maxByOrNull { strength(s, it) } ?: options.filter { suitOf(s, it) != trump(s) }.minByOrNull { strength(s, it) } ?: options.minBy { strength(s, it) }
        }
        val beats = options.filter { power(s, it, led) > power(s, w.second, led) }
        val last = order(s).size == active(s).size - 1
        val partnerWinning = partners && w.first == partner(s, p) && (last || isBoss(s, w.second))
        return when {
            !wantTricks -> options.filter { power(s, it, led) < power(s, w.second, led) }.maxByOrNull { strength(s, it) } ?: options.maxBy { strength(s, it) }
            partnerWinning || beats.isEmpty() -> options.minBy { strength(s, it) }
            else -> beats.minBy { power(s, it, led) }
        }
    }

    /**
     * No card that might still be out can beat [c] in its own suit (trumps aside), judging only by what its holder
     * could know: the cards played so far and their own hand. Computer players never peek.
     */
    fun isBoss(s: GameState, c: Card): Boolean {
        val owner = s.zoneOf(c.id)?.owner?.takeIf { s.zoneOf(c.id)?.kind == ZoneKind.HAND }
        val known = (s.players.flatMap { taken(s, it.id) } + current(s) + owner?.let { hand(s, it) }.orEmpty()).map { it.id }.toSet()
        val suit = suitOf(s, c)
        return deck().none { o -> o.id !in known && o.id != c.id && suitOf(s, o) == suit && power(s, o, suit) > power(s, c, suit) }
    }
}
