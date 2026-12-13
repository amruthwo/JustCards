// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name

/**
 * Switcheroo, 2 to 8 players, with its own 104-card deck ([SwitchDeck]). Match the top card's colour or value;
 * action cards skip the next player, turn play around or make them draw two; wild cards call a colour; Wild Draw 4
 * also gives the next player four cards; a Swap is wild and trades your hand with another player's. First out wins.
 *
 * vars: "phase" = "play" | "colour" (the player who played a wild picks a colour) | "swap" (picks whom to swap with),
 * "colour" = the colour in force after a wild, "dir" = "1" or "-1", "drew" = "1" once the turn player has drawn,
 * "last" = what the last action card did, for the status line.
 */
object Switcheroo : Game {
    override val id = "switcheroo"
    override val name = "Switcheroo"
    override val players = 2..8
    override val blurb = "Match colours or numbers, skip, reverse, pile on cards, and swap hands. First out wins."
    override val scoreLabel = "cards"
    override val computers = true
    override val guide = listOf(
        GuideSection("Goal", "Be the first to play every card in your hand."),
        GuideSection("The deck", "Switcheroo has its own deck: four colours (coral sun, gold star, teal wave, plum moon), numbered 1 to 9, with action cards in each colour and a few wild ones. The symbol on each card tells the colours apart if they're hard to see."),
        GuideSection("Setup", "Everyone gets 7 cards. One numbered card is turned up to start the pile."),
        GuideSection("Your turn", "Play one card that matches the top card's colour, or its number or symbol. A teal 4 goes on any teal card or any 4."),
        GuideSection("Action cards", "Skip: the next player misses a turn. Reverse: play turns the other way (with two players it works like Skip). Draw 2: the next player takes two cards and misses a turn."),
        GuideSection("Wild cards", "Wild goes on anything; you say which colour comes next. Wild Draw 4 does that and the next player takes four cards and misses a turn. Swap is wild too: call a colour, then trade your whole hand with any other player."),
        GuideSection("Can't play?", "Draw one card. If it fits you may play it; otherwise pass. You may draw instead of playing if you'd rather keep a card back."),
        GuideSection("Winning", "The first player with no cards left wins. Everyone else's score is the cards they were left holding."),
    )

    private const val PHASE = "phase"
    private const val COLOUR = "colour"
    private const val DIR = "dir"
    private const val DREW = "drew"
    private const val LAST = "last"

    override fun setup(seed: Long, players: List<Player>): GameState {
        var s = GameState.freestyle(seed, players, cards = SwitchDeck.cards()).copy(game = id)
        s = (Engine.apply(s, Action.Deal(players.first().id, GameState.DECK, players.map { GameState.handId(it.id) }, 7), Freestyle) as Outcome.Applied).state
        // Start the pile with a numbered card: action and wild cards go to the bottom of the deck.
        var deck = s.zone(GameState.DECK)!!
        while (SwitchDeck.value(s.card(deck.cards.last().id).face).toIntOrNull() == null) deck = deck.copy(cards = listOf(deck.cards.last()) + deck.cards.dropLast(1))
        val first = deck.cards.last()
        s = s.withZone(deck.copy(cards = deck.cards.dropLast(1)))
        s = s.withZone(s.zone(GameState.DISCARD)!!.copy(cards = listOf(first.copy(up = true))))
        return counted(s.copy(turn = players.first().id, vars = mapOf(PHASE to "play", DIR to "1"), seq = 0))
    }

    fun value(c: Card) = SwitchDeck.value(c.face)
    fun colourOf(c: Card) = SwitchDeck.colour(c.face)
    private fun isWild(c: Card) = colourOf(c) == null

    /** The colour to match: the one called after a wild, else the top card's. */
    fun current(s: GameState): String? = s.vars[COLOUR] ?: s.top(GameState.DISCARD)?.let { colourOf(it) }

    fun canPlay(s: GameState, c: Card): Boolean {
        val top = s.top(GameState.DISCARD) ?: return true
        if (isWild(c)) return true
        return colourOf(c) == current(s) || (!isWild(top) && value(c) == value(top))
    }

    private fun colourWord(c: String) = c.replaceFirstChar { it.uppercase() }

    private fun need(s: GameState): String {
        val top = s.top(GameState.DISCARD) ?: return "any card"
        val col = current(s)?.let(::colourWord) ?: "any"
        return if (isWild(top)) "a $col card or a wild" else "a $col card, a ${valueWord(value(top))}, or a wild"
    }

    private fun valueWord(v: String) = when (v) { "skip" -> "Skip"; "reverse" -> "Reverse"; "draw2" -> "Draw 2"; else -> v }

    /** The seat after [p] in the current direction. */
    private fun after(s: GameState, p: String?): String? {
        if (s.players.isEmpty()) return null
        val i = s.players.indexOfFirst { it.id == p }.coerceAtLeast(0)
        val d = s.vars[DIR]?.toIntOrNull() ?: 1
        return s.players[(i + d).mod(s.players.size)].id
    }

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (action.by != state.turn) return GameRules.notYourTurn
        val phase = state.vars[PHASE]
        val hand = GameState.handId(action.by)
        val waiting = when (phase) { "colour" -> Reason("choose_colour", "Choose a colour first."); "swap" -> Reason("choose_swap", "Choose whom to swap with first."); else -> null }
        return when (action) {
            is Action.Move -> when {
                waiting != null -> waiting
                action.cards.size != 1 || action.to != GameState.DISCARD -> Reason("one_card", "Play one card onto the pile.")
                state.zoneOf(action.cards.single())?.id != hand -> Reason("not_yours", "Play a card from your hand.")
                !canPlay(state, state.card(action.cards.single())) -> Reason("no_match", "That doesn't match. Play ${need(state)}.")
                else -> null
            }
            is Action.Draw -> when {
                waiting != null -> waiting
                action.from != GameState.DECK || action.to != hand || action.count != 1 -> Reason("draw_one", "Draw one card from the deck.")
                state.vars[DREW] == "1" -> Reason("drew", "You've drawn already. Play a card or pass.")
                else -> null
            }
            is Action.Choose -> when (action.choice) {
                "colour" -> if (phase != "colour") Reason("no_wild", "Only after playing a wild card.")
                    else if (action.value !in SwitchDeck.colours) Reason("bad_colour", "Choose coral, gold, teal or plum.") else null
                "swap" -> if (phase != "swap") Reason("no_swap", "Only after playing a Swap.")
                    else if (action.value == action.by || state.players.none { it.id == action.value }) Reason("bad_swap", "Choose another player.") else null
                "pass" -> if (waiting != null) waiting
                    else if (state.vars[DREW] != "1" && state.zone(GameState.DECK)!!.cards.isNotEmpty()) Reason("draw_first", "Draw a card first; you can pass after that.")
                    else null
                else -> GameRules.notInThisGame
            }
            else -> GameRules.notInThisGame
        }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> = when (action.choice) {
        "colour" -> {
            val s = state.withVar(COLOUR, action.value)
            val top = s.top(GameState.DISCARD)!!
            when (value(top)) {
                "swap" -> if (s.players.size == 2) swap(s, action.by, s.players.first { it.id != action.by }.id) to Summary("swap", action.by)
                    else s.withVar(PHASE, "swap") to Summary("colour", action.by)
                "wild4" -> penalise(s.withVar(PHASE, "play"), action.by, 4) to Summary("colour", action.by)
                else -> nextTurn(s.withVar(PHASE, "play")) to Summary("colour", action.by)
            }
        }
        "swap" -> swap(state, action.by, action.value!!) to Summary("swap", action.by)
        else -> nextTurn(state) to Summary("pass", action.by)
    }

    private fun swap(state: GameState, a: String, b: String): GameState {
        val ha = state.handOf(a)!!; val hb = state.handOf(b)!!
        val s = state.withZone(ha.copy(cards = hb.cards)).withZone(hb.copy(cards = ha.cards))
            .withVar(LAST, "${name(state, a)} swapped hands with ${name(state, b)}.").withVar(PHASE, "play")
        return counted(nextTurn(s))
    }

    /** The next player takes [n] cards and loses their turn. */
    private fun penalise(state: GameState, by: String, n: Int): GameState {
        val victim = after(state, by)!!
        var s = state
        repeat(n) { s = drawInto(s, victim) }
        s = s.withVar(LAST, "${name(s, victim)} draws $n and misses a turn.")
        return counted(nextTurn(s.copy(turn = victim)))
    }

    private fun drawInto(state: GameState, player: String): GameState {
        var s = refill(state)
        val deck = s.zone(GameState.DECK)!!
        if (deck.cards.isEmpty()) return s
        val hand = s.handOf(player)!!
        s = s.withZone(deck.copy(cards = deck.cards.dropLast(1))).withZone(hand.copy(cards = hand.cards + deck.cards.last().copy(up = false)))
        return s
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        if (action is Action.Leave && state.turn != null && state.players.none { it.id == state.turn })
            return state.copy(turn = state.players.firstOrNull()?.id).withVar(DREW, null).withVar(PHASE, "play")
                .let { if (it.players.size < 2 && !it.over) it.copy(over = true, turn = null, winners = it.players.map { p -> p.id }) else it }
        var s = state
        when (action) {
            is Action.Move -> {
                val c = s.card(action.cards.single())
                s = s.withVar(COLOUR, null).withVar(LAST, null)
                val two = s.players.size == 2
                when {
                    s.handOf(action.by)!!.cards.isEmpty() -> s = s.copy(over = true, winners = listOf(action.by), turn = null)
                    isWild(c) -> s = s.withVar(PHASE, "colour")
                    value(c) == "skip" -> s = skipNext(s, action.by)
                    value(c) == "reverse" -> {
                        s = s.withVar(DIR, if (s.vars[DIR] == "-1") "1" else "-1")
                        s = if (two) skipNext(s, action.by) else nextTurn(s).withVar(LAST, "Play turns around.")
                    }
                    value(c) == "draw2" -> s = penalise(s, action.by, 2)
                    else -> s = nextTurn(s)
                }
            }
            is Action.Draw -> s = s.withVar(DREW, "1")
            else -> {}
        }
        return counted(s)
    }

    private fun skipNext(state: GameState, by: String): GameState {
        val skipped = after(state, by)!!
        return nextTurn(state.copy(turn = skipped)).withVar(LAST, "${name(state, skipped)} misses a turn.")
    }

    private fun counted(s: GameState) = s.copy(scores = s.players.associate { it.id to (s.handOf(it.id)?.cards?.size ?: 0) })

    private fun refill(state: GameState): GameState {
        val deck = state.zone(GameState.DECK)!!
        val discard = state.zone(GameState.DISCARD)!!
        if (deck.cards.isNotEmpty() || discard.cards.size < 2) return state
        val rng = SeededRandom(state.rng)
        val fresh = discard.cards.dropLast(1).map { it.copy(up = false) }.shuffledWith(rng)
        return state.withZone(deck.copy(cards = fresh)).withZone(discard.copy(cards = listOf(discard.cards.last()))).copy(rng = rng.state)
    }

    private fun nextTurn(state: GameState): GameState = refill(state.copy(turn = after(state, state.turn)).withVar(DREW, null))

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.turn != player) return emptyList()
        when (state.vars[PHASE]) {
            "colour" -> return SwitchDeck.colours.map { Option(colourWord(it), Action.Choose(player, "colour", it), primary = true) }
            "swap" -> return state.players.filter { it.id != player }.map {
                Option("Swap with ${it.name} (${state.handOf(it.id)?.cards?.size ?: 0})", Action.Choose(player, "swap", it.id), primary = true)
            }
        }
        val hand = state.handOf(player)!!.cards.map { state.card(it.id) }
        val drew = state.vars[DREW] == "1"
        val deckEmpty = state.zone(GameState.DECK)!!.cards.isEmpty() && state.zone(GameState.DISCARD)!!.cards.size < 2
        val playable = hand.filter { canPlay(state, it) }
        return hand.map { c ->
            val ok = canPlay(state, c)
            Option("Play", Action.Move(player, listOf(c.id), GameState.DISCARD), ok, if (ok) null else "Doesn't match: play ${need(state)}.", listOf(c.id), primary = ok)
        } + listOf(
            Option("Draw", Action.Draw(player, GameState.DECK, GameState.handId(player)), !drew && !deckEmpty,
                if (drew) "You've drawn already." else if (deckEmpty) "The deck is empty." else null, primary = playable.isEmpty() && !drew),
            Option("Pass", Action.Choose(player, "pass"), drew || deckEmpty, if (drew || deckEmpty) null else "Draw a card first.", primary = drew && playable.isEmpty()),
        )
    }

    private fun bestColour(state: GameState, player: String): String =
        state.handOf(player)!!.cards.mapNotNull { colourOf(state.card(it.id)) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: SwitchDeck.colours.first()

    /** Plays a fitting coloured card (actions first when the next player is close to out), keeps wilds for last. */
    override fun bot(state: GameState, player: String): Action? {
        if (state.over || state.turn != player) return null
        when (state.vars[PHASE]) {
            "colour" -> return Action.Choose(player, "colour", bestColour(state, player))
            // Take the smallest hand on offer.
            "swap" -> return Action.Choose(player, "swap", state.players.filter { it.id != player }.minBy { state.handOf(it.id)?.cards?.size ?: 99 }.id)
        }
        val hand = state.handOf(player)!!.cards.map { state.card(it.id) }
        val ok = hand.filter { canPlay(state, it) }
        val nextHas = state.handOf(after(state, player) ?: player)?.cards?.size ?: 7
        val byColour = hand.groupingBy { colourOf(it) }.eachCount()
        val coloured = ok.filter { !isWild(it) }
        val pick = coloured.maxByOrNull {
            val action = value(it).toIntOrNull() == null
            (if (action && nextHas <= 2) 100 else 0) + (byColour[colourOf(it)] ?: 0) * 5 + (value(it).toIntOrNull() ?: 4)
        } ?: ok.firstOrNull { value(it) == "swap" && state.players.any { p -> p.id != player && (state.handOf(p.id)?.cards?.size ?: 99) < hand.size - 1 } }
            ?: ok.firstOrNull { value(it) != "swap" } ?: ok.firstOrNull()
        return when {
            pick != null -> Action.Move(player, listOf(pick.id), GameState.DISCARD)
            state.vars[DREW] != "1" && options(state, player).any { it.label == "Draw" && it.enabled } -> Action.Draw(player, GameState.DECK, GameState.handId(player))
            else -> Action.Choose(player, "pass")
        }
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.turn != player || state.over) return null
        when (state.vars[PHASE]) {
            "colour" -> return Hint("Call the colour you hold most of: ${colourWord(bestColour(state, player))}.")
            "swap" -> {
                val least = state.players.filter { it.id != player }.minByOrNull { state.handOf(it.id)?.cards?.size ?: 99 }
                return Hint(least?.let { "${it.name} has the fewest cards. Swapping with them gets you closer to going out." } ?: "Pick a player.")
            }
        }
        val ok = state.handOf(player)!!.cards.map { state.card(it.id) }.filter { canPlay(state, it) }
        val coloured = ok.filter { !isWild(it) }
        return when {
            coloured.isNotEmpty() -> Hint("You can play ${coloured.joinToString { cardName(it) }}. Keep wild cards for when you're stuck.", coloured.map { it.id })
            ok.isNotEmpty() -> Hint("Only a wild card fits. Play it and call a colour you have.", ok.map { it.id })
            state.vars[DREW] == "1" -> Hint("Nothing fits. Pass.")
            else -> Hint("Nothing fits. Draw a card.")
        }
    }

    override fun badges(state: GameState): Map<String, String> =
        state.players.mapNotNull { p -> if (!state.over && state.handOf(p.id)?.cards?.size == 1) p.id to "1 card!" else null }.toMap()

    override fun status(state: GameState, viewer: String?): String {
        if (state.over) return if (viewer in state.winners) "You win!" else "${name(state, state.winners.firstOrNull())} wins!"
        val turn = state.turn
        val last = state.vars[LAST]?.let { "$it " }.orEmpty()
        val called = state.vars[COLOUR]?.let { " Colour: ${colourWord(it)}." }.orEmpty()
        val way = if (state.vars[DIR] == "-1" && state.players.size > 2) " (reversed)" else ""
        return when (state.vars[PHASE]) {
            "colour" -> if (turn == viewer) "Choose a colour." else "${name(state, turn)} is choosing a colour."
            "swap" -> if (turn == viewer) "Choose whom to swap hands with." else "${name(state, turn)} is choosing whom to swap with."
            else -> if (turn == viewer) "${last}Your turn$way: play ${need(state)}.$called" else "$last${name(state, turn)}'s turn$way.$called"
        }
    }
}
