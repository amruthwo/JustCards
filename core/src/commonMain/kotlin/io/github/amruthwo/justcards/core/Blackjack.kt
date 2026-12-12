// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.name

/**
 * Blackjack with play-money chips, 1 to 6 players against the house (the app deals for it). Each round: everyone
 * bets, two cards each (face up) and two for the dealer (one face down); players hit, stand or double in turn; the
 * dealer reveals and draws to 17 or more; bets are settled (blackjack pays 3 to 2). Chips never run out: a player
 * who goes broke gets a fresh 100 at the next round.
 *
 * The dealer's cards are the table zone, which hides face-down cards from everyone. Players' hands are public.
 * vars: "phase" = "bet" | "play" | "done"; "bet:<p>" = the stake; "sit:<p>" = sitting this round out;
 * "res:<p>" = how the round went; "dealer" = the dealer's total once revealed.
 */
object Blackjack : Game {
    override val id = "blackjack"
    override val name = "Blackjack"
    override val players = 1..6
    override val blurb = "Beat the dealer to 21 without going over. Play money only."
    override val scoreLabel = "chips"
    override val group = Games.CASINO
    override val guide = listOf(
        GuideSection("Goal", "Finish closer to 21 than the dealer without going over. Everyone plays against the dealer, not each other."),
        GuideSection("Card values", "Number cards count their number, J, Q and K count 10, and an ace counts 1 or 11, whichever helps."),
        GuideSection("Betting", "Each round starts with everyone placing a bet with their chips. Chips are play money: if you run out, you get 100 more."),
        GuideSection("Your turn", "Hit to take another card, or stand to stop. Double doubles your bet for exactly one more card (only on your first two cards)."),
        GuideSection("Blackjack", "An ace with a 10, J, Q or K as your first two cards is a blackjack. It pays one and a half times your bet, unless the dealer has one too."),
        GuideSection("The dealer", "When everyone is done, the dealer turns over the hidden card and must draw until reaching 17 or more."),
        GuideSection("Winning", "Beat the dealer's total, or stay in while the dealer goes over 21, to win your bet. A tie gives your bet back. Going over 21 loses it."),
    )

    const val START_CHIPS = 100
    val BETS = listOf(5, 10, 25, 50)
    private const val PHASE = "phase"
    private const val DEALER = GameState.TABLE

    override fun setup(seed: Long, players: List<Player>): GameState {
        val rng = SeededRandom(seed)
        val deck = Decks.standard()
        val order = deck.shuffledWith(rng)
        val zones = buildList {
            add(Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = order.map { Placed(it.id, false) }))
            add(Zone(GameState.DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK))
            add(Zone(DEALER, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD, owner = "dealer"))
            for (p in players) add(Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.PUBLIC, ZoneLayout.FAN, owner = p.id))
        }
        return GameState(0, seed, rng.state, deck.associateBy { it.id }, zones, players, game = id,
            vars = mapOf(PHASE to "bet"), scores = players.associate { it.id to START_CHIPS })
    }

    /** The best total of [cards] and whether it is soft (an ace counted as 11). */
    fun total(cards: List<Card>): Pair<Int, Boolean> {
        var t = cards.sumOf { minOf(it.rank.value, 10) }
        val ace = cards.any { it.rank == Rank.ACE }
        return if (ace && t + 10 <= 21) (t + 10) to true else t to false
    }

    private fun cardsOf(s: GameState, zone: String) = s.zone(zone)?.cards?.map { s.card(it.id) }.orEmpty()
    private fun handTotal(s: GameState, p: String) = total(cardsOf(s, GameState.handId(p))).first
    private fun blackjack(cards: List<Card>) = cards.size == 2 && total(cards).first == 21
    private fun bet(s: GameState, p: String) = s.vars["bet:$p"]?.toIntOrNull()
    private fun inRound(s: GameState, p: String) = bet(s, p) != null
    private fun chips(s: GameState, p: String) = s.scores[p] ?: START_CHIPS

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (action !is Action.Choose) return Reason("use_buttons", "Use the Blackjack buttons: bet, hit, stand or double.")
        val p = action.by
        val phase = state.vars[PHASE]
        return when (action.choice) {
            "bet" -> {
                val amount = action.value?.toIntOrNull()
                when {
                    phase != "bet" -> Reason("not_betting", "Bets are placed at the start of a round.")
                    inRound(state, p) || state.vars["sit:$p"] != null -> Reason("already_bet", "You're already in for this round.")
                    amount == null || amount !in BETS -> Reason("bad_bet", "Bet ${BETS.joinToString()} chips.")
                    amount > chips(state, p) -> Reason("too_much", "You only have ${chips(state, p)} chips.")
                    else -> null
                }
            }
            "sit" -> if (phase != "bet" || inRound(state, p)) Reason("not_betting", "You can only sit out before betting.") else null
            "hit", "stand", "double" -> when {
                phase != "play" -> Reason("not_playing", "Wait for the cards to be dealt.")
                state.turn != p -> GameRules.notYourTurn
                action.choice == "double" && cardsOf(state, GameState.handId(p)).size != 2 -> Reason("double_two", "You can only double on your first two cards.")
                action.choice == "double" && chips(state, p) < 2 * (bet(state, p) ?: 0) -> Reason("double_chips", "You need ${2 * (bet(state, p) ?: 0)} chips to double.")
                else -> null
            }
            "next" -> if (phase != "done") Reason("round_on", "Finish this round first.") else null
            else -> GameRules.notInThisGame
        }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> {
        val p = action.by
        return when (action.choice) {
            "bet" -> startIfReady(state.withVar("bet:$p", action.value)) to Summary("bet", p)
            "sit" -> startIfReady(state.withVar("sit:$p", "1")) to Summary("sit", p)
            "hit" -> {
                val (s, id) = deal(state, GameState.handId(p), true)
                val t = handTotal(s, p)
                val done = if (t >= 21) advance(s.withVar("res:$p", if (t > 21) "bust" else null)) else s
                done to Summary("draw", p, GameState.DECK, GameState.handId(p), listOf(id))
            }
            "stand" -> advance(state) to Summary("stand", p)
            "double" -> {
                val s0 = state.withVar("bet:$p", (2 * bet(state, p)!!).toString())
                val (s, id) = deal(s0, GameState.handId(p), true)
                val t = handTotal(s, p)
                advance(s.withVar("res:$p", if (t > 21) "bust" else null)) to Summary("draw", p, GameState.DECK, GameState.handId(p), listOf(id))
            }
            else -> nextRound(state) to Summary("gather", p)
        }
    }

    /** Moves the top card of the deck to [zone]. Reshuffles the discard pile in first if the deck is empty. */
    private fun deal(state: GameState, zone: String, up: Boolean): Pair<GameState, Int> {
        var s = state
        if (s.zone(GameState.DECK)!!.cards.isEmpty()) {
            val rng = SeededRandom(s.rng)
            val d = s.zone(GameState.DISCARD)!!
            s = s.withZone(s.zone(GameState.DECK)!!.copy(cards = d.cards.map { it.copy(up = false) }.shuffledWith(rng))).withZone(d.copy(cards = emptyList())).copy(rng = rng.state)
        }
        val deck = s.zone(GameState.DECK)!!
        val top = deck.cards.last()
        s = s.withZone(deck.copy(cards = deck.cards.dropLast(1)))
        s = s.withZone(s.zone(zone)!!.let { it.copy(cards = it.cards + Placed(top.id, up)) })
        return s to top.id
    }

    /** Deals the round once everyone with chips has bet or sat out. */
    private fun startIfReady(state: GameState): GameState {
        if (state.players.any { !inRound(state, it.id) && state.vars["sit:${it.id}"] == null }) return state
        val bettors = state.players.map { it.id }.filter { inRound(state, it) }
        if (bettors.isEmpty()) return nextRound(state)
        var s = state
        repeat(2) { round ->
            for (p in bettors) s = deal(s, GameState.handId(p), true).first
            s = deal(s, DEALER, round == 0).first
        }
        s = s.withVar(PHASE, "play")
        for (p in bettors) if (blackjack(cardsOf(s, GameState.handId(p)))) s = s.withVar("res:$p", "blackjack")
        // The dealer peeks: with a blackjack, the round ends at once.
        if (blackjack(cardsOf(s, DEALER))) return settle(s)
        return s.copy(turn = null).let { advance(it, fromStart = true) }
    }

    /** Moves to the next player still to act, or plays the dealer's hand and settles when nobody is left. */
    private fun advance(state: GameState, fromStart: Boolean = false): GameState {
        val order = state.players.map { it.id }.filter { inRound(state, it) }
        val i = if (fromStart) -1 else order.indexOf(state.turn)
        val next = order.drop(i + 1).firstOrNull { state.vars["res:$it"] == null }
        if (next != null) return state.copy(turn = next)
        return settle(dealerPlays(state.copy(turn = null)))
    }

    private fun dealerPlays(state: GameState): GameState {
        var s = state
        val zone = s.zone(DEALER)!!
        s = s.withZone(zone.copy(cards = zone.cards.map { it.copy(up = true) }))
        // The dealer only draws if someone is still in with a hand that could win.
        val anyoneIn = s.players.any { inRound(s, it.id) && s.vars["res:${it.id}"] != "bust" && s.vars["res:${it.id}"] != "blackjack" }
        while (anyoneIn && total(cardsOf(s, DEALER)).first < 17) s = deal(s, DEALER, true).first
        return s
    }

    private fun settle(state: GameState): GameState {
        var s = state
        val zone = s.zone(DEALER)!!
        s = s.withZone(zone.copy(cards = zone.cards.map { it.copy(up = true) }))
        val dealerCards = cardsOf(s, DEALER)
        val d = total(dealerCards).first
        val dealerBj = blackjack(dealerCards)
        val scores = s.scores.toMutableMap()
        for (p in s.players.map { it.id }.filter { inRound(s, it) }) {
            val b = bet(s, p)!!
            val cards = cardsOf(s, GameState.handId(p))
            val t = total(cards).first
            val bj = blackjack(cards)
            // [res] is the sentence for this player's own status line, [out] the short word on their seat.
            val (delta, res, out) = when {
                t > 21 -> Triple(-b, "You went over 21 with $t and lost $b.", "bust · −$b")
                bj && !dealerBj -> Triple(b * 3 / 2, "Blackjack! You won ${b * 3 / 2}.", "blackjack · +${b * 3 / 2}")
                dealerBj && !bj -> Triple(-b, "The dealer has blackjack. You lost $b.", "$t · −$b")
                d > 21 -> Triple(b, "The dealer went over with $d. You won $b with $t.", "$t · +$b")
                t > d -> Triple(b, "Your $t beats the dealer's $d. You won $b.", "$t · +$b")
                t == d -> Triple(0, "Your $t ties the dealer's $d. Your bet comes back.", "$t · push")
                else -> Triple(-b, "The dealer's $d beats your $t. You lost $b.", "$t · −$b")
            }
            scores[p] = (scores[p] ?: START_CHIPS) + delta
            s = s.withVar("res:$p", res).withVar("out:$p", out)
        }
        return s.copy(scores = scores, turn = null).withVar(PHASE, "done").withVar("dealer", d.toString())
    }

    /** Clears the table for a new round of bets; tops up anyone who went broke. */
    private fun nextRound(state: GameState): GameState {
        var s = state
        val used = s.zones.filter { it.id == DEALER || it.kind == ZoneKind.HAND }.flatMap { it.cards }.map { it.copy(up = false) }
        s = s.copy(zones = s.zones.map { if (it.id == DEALER || it.kind == ZoneKind.HAND) it.copy(cards = emptyList()) else it })
        s = s.withZone(s.zone(GameState.DISCARD)!!.let { it.copy(cards = it.cards + used) })
        // Shuffle everything back once the deck runs low, so a round never runs dry.
        if (s.zone(GameState.DECK)!!.cards.size < 15 + 6 * s.players.size) {
            val rng = SeededRandom(s.rng)
            val all = (s.zone(GameState.DECK)!!.cards + s.zone(GameState.DISCARD)!!.cards).map { it.copy(up = false) }.shuffledWith(rng)
            s = s.withZone(s.zone(GameState.DECK)!!.copy(cards = all)).withZone(s.zone(GameState.DISCARD)!!.copy(cards = emptyList())).copy(rng = rng.state)
        }
        val vars = s.vars.filterKeys { !it.startsWith("bet:") && !it.startsWith("sit:") && !it.startsWith("res:") && !it.startsWith("out:") && it != "dealer" } + (PHASE to "bet")
        val scores = s.scores.mapValues { (_, c) -> if (c < BETS.first()) START_CHIPS else c } + s.players.filter { it.id !in s.scores }.associate { it.id to START_CHIPS }
        return s.copy(vars = vars, scores = scores, turn = null)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        // A player who sits down mid-game gets chips; one who leaves mid-round is dropped from it.
        var s = state
        if (action is Action.Join && action.player.id !in s.scores) s = s.copy(scores = s.scores + (action.player.id to START_CHIPS))
        if (action is Action.Leave) {
            s = s.withVar("bet:${action.player}", null).withVar("sit:${action.player}", null)
            if (s.vars[PHASE] == "bet") s = startIfReady(s)
            else if (s.vars[PHASE] == "play" && (s.turn == action.player || s.turn == null)) s = advance(s.copy(turn = s.turn?.takeIf { it != action.player }), fromStart = s.turn == action.player)
        }
        return s
    }

    override fun options(state: GameState, player: String): List<Option> {
        val phase = state.vars[PHASE]
        val c = chips(state, player)
        return when {
            phase == "bet" && !inRound(state, player) && state.vars["sit:$player"] == null ->
                BETS.map { b -> Option("Bet $b", Action.Choose(player, "bet", b.toString()), b <= c, if (b > c) "You have $c chips." else null, primary = b == BETS[1]) } +
                    Option("Sit out", Action.Choose(player, "sit"))
            phase == "play" && state.turn == player -> {
                val cards = cardsOf(state, GameState.handId(player))
                val t = total(cards).first
                val b = bet(state, player) ?: 0
                val canDouble = cards.size == 2 && c >= 2 * b
                listOf(
                    Option("Hit", Action.Choose(player, "hit"), primary = t < 17),
                    Option("Stand", Action.Choose(player, "stand"), primary = t >= 17),
                    Option("Double", Action.Choose(player, "double"), canDouble,
                        if (cards.size != 2) "Only on your first two cards." else if (!canDouble) "You need ${2 * b} chips." else null),
                )
            }
            phase == "done" -> listOf(Option("Next round", Action.Choose(player, "next"), primary = true))
            else -> emptyList()
        }
    }

    override fun badges(state: GameState): Map<String, String> = state.players.mapNotNull { p ->
        val id = p.id
        when {
            state.vars["out:$id"] != null -> id to state.vars.getValue("out:$id")
            state.vars["sit:$id"] != null -> id to "sitting out"
            state.vars[PHASE] == "bet" && inRound(state, id) -> id to "bet ${bet(state, id)}"
            state.vars[PHASE] == "bet" -> id to "betting"
            state.vars[PHASE] == "play" && inRound(state, id) -> id to handTotal(state, id).let { t -> if (t > 21) "$t · bust" else "$t" }
            else -> null
        }
    }.toMap()

    override fun hint(state: GameState, player: String): Hint? {
        if (state.vars[PHASE] != "play" || state.turn != player) return null
        val (t, soft) = total(cardsOf(state, GameState.handId(player)))
        val up = cardsOf(state, DEALER).zip(state.zone(DEALER)!!.cards).firstOrNull { it.second.up }?.first
        val dealer = up?.let { if (it.rank == Rank.ACE) 11 else minOf(it.rank.value, 10) } ?: 10
        val text = when {
            (t == 10 || t == 11) && cardsOf(state, GameState.handId(player)).size == 2 && dealer < t -> "With $t, doubling is a good bet."
            soft && t <= 17 -> "Your ace makes this a soft $t: hitting can't bust you."
            t <= 11 -> "You can't go over with one more card. Hit."
            t >= 17 -> "Stand: $t is strong, and another card would likely bust you."
            dealer in 2..6 -> "The dealer shows $dealer and may well bust. Standing on $t is usual."
            else -> "The dealer shows $dealer, likely to reach 17 or more. Hitting on $t is usual."
        }
        return Hint(text)
    }

    override fun status(state: GameState, viewer: String?): String = when (state.vars[PHASE]) {
        "bet" -> {
            val waiting = state.players.filter { !inRound(state, it.id) && state.vars["sit:${it.id}"] == null }
            when {
                viewer != null && waiting.any { it.id == viewer } -> "Place your bet. You have ${chips(state, viewer)} chips."
                else -> "Waiting for bets from ${waiting.joinToString { it.name }}."
            }
        }
        "play" -> {
            val mine = viewer?.let { if (inRound(state, it)) " You have ${handTotal(state, it)}." else "" }.orEmpty()
            (if (state.turn == viewer) "Your turn: hit or stand." else "${name(state, state.turn)}'s turn.") + mine
        }
        "done" -> viewer?.let { state.vars["res:$it"] } ?: state.vars["dealer"]?.toIntOrNull().let { d ->
            when { d == null -> "Round over."; d > 21 -> "The dealer went over with $d."; else -> "The dealer has $d." }
        }
        else -> ""
    }
}
