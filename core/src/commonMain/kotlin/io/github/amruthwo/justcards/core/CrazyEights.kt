// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name
import io.github.amruthwo.justcards.core.GameRules.suitName
import io.github.amruthwo.justcards.core.GameRules.suitSymbol

/**
 * Crazy Eights, 2 to 7 players. Match the top of the discard pile by suit or rank; eights are wild and let you
 * call a suit. If you can't (or don't want to) play, draw one card, then play it or pass. First to empty their
 * hand wins. When the deck runs out, the discard pile (all but its top card) is shuffled into a new deck.
 *
 * vars: "phase" = "play" | "suit" (the player who just played an eight picks a suit), "suit" = the called suit,
 * "drew" = "1" once the turn player has drawn.
 */
object CrazyEights : Game {
    override val id = "crazy-eights"
    override val name = "Crazy Eights"
    override val players = 2..7
    override val blurb = "Match the suit or rank, eights are wild. First to get rid of every card wins."
    override val scoreLabel = "cards"
    override val guide = listOf(
        GuideSection("Goal", "Be the first to play every card in your hand."),
        GuideSection("Setup", "Two players get 7 cards each; three or more get 5. One card is turned face up to start the discard pile."),
        GuideSection("Your turn", "Play one card onto the discard pile that matches its suit or its rank. A 7 of hearts can go on any heart or any 7."),
        GuideSection("Eights are wild", "You can play an 8 on anything. Then you call the suit the next player has to follow."),
        GuideSection("Can't play?", "Draw one card from the deck. If it fits, you may play it; otherwise pass. You may also draw instead of playing, if you'd rather keep your cards."),
        GuideSection("Winning", "The first player with no cards left wins. The others' scores show how many cards they were stuck with."),
    )

    private const val PHASE = "phase"
    private const val SUIT = "suit"
    private const val DREW = "drew"

    override fun setup(seed: Long, players: List<Player>): GameState {
        var s = GameState.freestyle(seed, players).copy(game = id)
        val n = if (players.size == 2) 7 else 5
        s = (Engine.apply(s, Action.Deal(players.first().id, GameState.DECK, players.map { GameState.handId(it.id) }, n), Freestyle) as Outcome.Applied).state
        // Start the discard pile with a card that isn't an eight (eights go to the bottom of the deck).
        var deck = s.zone(GameState.DECK)!!
        while (s.card(deck.cards.last().id).rank == Rank.EIGHT) deck = deck.copy(cards = listOf(deck.cards.last()) + deck.cards.dropLast(1))
        val first = deck.cards.last()
        s = s.withZone(deck.copy(cards = deck.cards.dropLast(1)))
        s = s.withZone(s.zone(GameState.DISCARD)!!.copy(cards = listOf(first.copy(up = true))))
        return counted(s.copy(turn = players.first().id, vars = mapOf(PHASE to "play"), seq = 0))
    }

    private fun currentSuit(s: GameState): Suit? = s.vars[SUIT]?.let { v -> Suit.standard.firstOrNull { it.name.first().toString() == v } } ?: s.top(GameState.DISCARD)?.suit

    fun canPlay(s: GameState, c: Card): Boolean {
        val top = s.top(GameState.DISCARD) ?: return true
        return c.rank == Rank.EIGHT || c.rank == top.rank || c.suit == currentSuit(s)
    }

    private fun need(s: GameState): String {
        val top = s.top(GameState.DISCARD) ?: return "any card"
        val suit = currentSuit(s)!!
        return if (s.vars[SUIT] != null) "a ${suitSymbol(suit)} or an 8" else "a ${top.rank.label} or a ${suitSymbol(suit)}, or an 8"
    }

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (action.by != state.turn) return GameRules.notYourTurn
        val phase = state.vars[PHASE]
        val hand = GameState.handId(action.by)
        return when (action) {
            is Action.Move -> when {
                phase != "play" -> Reason("choose_suit", "Choose a suit for your eight first.")
                action.cards.size != 1 || action.to != GameState.DISCARD -> Reason("one_card", "Play one card onto the discard pile.")
                state.zoneOf(action.cards.single())?.id != hand -> Reason("not_yours", "Play a card from your hand.")
                !canPlay(state, state.card(action.cards.single())) -> Reason("no_match", "That doesn't match. Play ${need(state)}.")
                else -> null
            }
            is Action.Draw -> when {
                phase != "play" -> Reason("choose_suit", "Choose a suit for your eight first.")
                action.from != GameState.DECK || action.to != hand || action.count != 1 -> Reason("draw_one", "Draw one card from the deck.")
                state.vars[DREW] == "1" -> Reason("drew", "You've drawn already. Play a card or pass.")
                else -> null
            }
            is Action.Choose -> when (action.choice) {
                "suit" -> if (phase != "suit") Reason("no_eight", "Only after playing an eight.")
                    else if (action.value !in listOf("S", "H", "C", "D")) Reason("bad_suit", "Choose spades, hearts, clubs or diamonds.") else null
                "pass" -> if (phase != "play") Reason("choose_suit", "Choose a suit for your eight first.")
                    else if (state.vars[DREW] != "1" && state.zone(GameState.DECK)!!.cards.isNotEmpty()) Reason("draw_first", "Draw a card first; you can pass after that.")
                    else null
                else -> GameRules.notInThisGame
            }
            else -> GameRules.notInThisGame
        }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> = when (action.choice) {
        "suit" -> state.withVar(SUIT, action.value).withVar(PHASE, "play").let { nextTurn(it) } to Summary("suit", action.by)
        else -> nextTurn(state) to Summary("pass", action.by)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        // Whoever leaves on their turn passes it on.
        if (action is Action.Leave && state.turn != null && state.players.none { it.id == state.turn })
            return state.copy(turn = state.players.firstOrNull()?.id).withVar(DREW, null).withVar(PHASE, "play").withVar(SUIT, null).let { if (it.players.size < 2 && !it.over) it.copy(over = true, turn = null, winners = it.players.map { p -> p.id }) else it }
        var s = state
        when (action) {
            is Action.Move -> {
                s = s.withVar(SUIT, null)
                if (s.handOf(action.by)!!.cards.isEmpty()) s = s.copy(over = true, winners = listOf(action.by), turn = null)
                else if (s.card(action.cards.single()).rank == Rank.EIGHT) s = s.withVar(PHASE, "suit")
                else s = nextTurn(s)
            }
            is Action.Draw -> s = s.withVar(DREW, "1")
            else -> {}
        }
        return counted(s)
    }

    private fun counted(s: GameState) = s.copy(scores = s.players.associate { it.id to (s.handOf(it.id)?.cards?.size ?: 0) })

    /** Passes the turn on, and refills an empty deck from the discard pile. */
    private fun nextTurn(state: GameState): GameState {
        var s = state.copy(turn = state.nextPlayer(state.turn)).withVar(DREW, null)
        val deck = s.zone(GameState.DECK)!!
        val discard = s.zone(GameState.DISCARD)!!
        if (deck.cards.isEmpty() && discard.cards.size > 1) {
            val rng = SeededRandom(s.rng)
            val fresh = discard.cards.dropLast(1).map { it.copy(up = false) }.shuffledWith(rng)
            s = s.withZone(deck.copy(cards = fresh)).withZone(discard.copy(cards = listOf(discard.cards.last()))).copy(rng = rng.state)
        }
        return s
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.turn != player) return emptyList()
        if (state.vars[PHASE] == "suit") return Suit.standard.map {
            Option("${suitSymbol(it)} ${suitName(it).replaceFirstChar { c -> c.uppercase() }}", Action.Choose(player, "suit", it.name.first().toString()), primary = true)
        }
        val hand = state.handOf(player)!!.cards.map { state.card(it.id) }
        val drew = state.vars[DREW] == "1"
        val deckEmpty = state.zone(GameState.DECK)!!.cards.isEmpty()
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

    override val computers = true

    /** A computer player plays what fits (keeping eights for when it's stuck), calls its longest suit, else draws. */
    override fun bot(state: GameState, player: String): Action? {
        if (state.over || state.turn != player) return null
        val hand = state.handOf(player)!!.cards.map { state.card(it.id) }
        if (state.vars[PHASE] == "suit") {
            val most = hand.mapNotNull { it.suit }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: Suit.SPADES
            return Action.Choose(player, "suit", most.name.first().toString())
        }
        val bySuit = hand.groupingBy { it.suit }.eachCount()
        val ok = hand.filter { canPlay(state, it) }
        val pick = ok.filter { it.rank != Rank.EIGHT }.maxByOrNull { (bySuit[it.suit] ?: 0) * 20 + it.rank.value } ?: ok.firstOrNull()
        return when {
            pick != null -> Action.Move(player, listOf(pick.id), GameState.DISCARD)
            state.vars[DREW] != "1" && state.zone(GameState.DECK)!!.cards.isNotEmpty() -> Action.Draw(player, GameState.DECK, GameState.handId(player))
            else -> Action.Choose(player, "pass")
        }
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.turn != player || state.over) return null
        if (state.vars[PHASE] == "suit") {
            val most = state.handOf(player)!!.cards.mapNotNull { state.card(it.id).suit }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            return Hint(most?.let { "Call the suit you hold most of: ${suitName(it)}." } ?: "Call any suit.")
        }
        val ok = state.handOf(player)!!.cards.map { state.card(it.id) }.filter { canPlay(state, it) }
        val nonEight = ok.filter { it.rank != Rank.EIGHT }
        return when {
            nonEight.isNotEmpty() -> Hint("You can play ${nonEight.joinToString { cardName(it) }}. Save your eights for when you're stuck.", nonEight.map { it.id })
            ok.isNotEmpty() -> Hint("Only an eight fits. Play it and call a suit you have.", ok.map { it.id })
            state.vars[DREW] == "1" -> Hint("Nothing fits. Pass.")
            else -> Hint("Nothing fits. Draw a card.")
        }
    }

    override fun status(state: GameState, viewer: String?): String {
        if (state.over) return if (viewer in state.winners) "You win!" else "${name(state, state.winners.firstOrNull())} wins!"
        val turn = state.turn
        val called = state.vars[SUIT]?.let { v -> Suit.standard.first { it.name.first().toString() == v } }?.let { " Suit called: ${suitSymbol(it)}." }.orEmpty()
        return when {
            state.vars[PHASE] == "suit" -> if (turn == viewer) "Choose a suit." else "${name(state, turn)} is choosing a suit."
            turn == viewer -> "Your turn: play ${need(state)}.$called"
            else -> "${name(state, turn)}'s turn.$called"
        }
    }
}
