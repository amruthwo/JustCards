// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * A tarot reading, for fun: pick a spread, the cards are laid face down, and anyone at the table turns them over
 * one at a time. Each card shows its Rider-Waite-Smith picture, some of them upside down, with a light-hearted line
 * for where it lies ([TarotMeanings]). Entertainment only, and the guide and every reading say so.
 *
 * vars: "layout" = "reading" (clients show vars.reading under the cards and turn the cards at the vars.reversed
 * positions upside down), "phase" = "pick" | "reveal" | "done", "spread" = a key of [spreads], "reversed" = table
 * positions dealt upside down ("0,2"), "reading" = one line per card turned over, separated by newlines.
 */
object TarotReading : Game {
    override val id = "tarot-reading"
    override val name = "Tarot reading"
    override val players = 1..8
    override val group = Games.TAROT
    override val blurb = "Lay out the tarot and turn the cards one by one, for a light-hearted reading. Just for fun."
    override val guide = listOf(
        GuideSection("Just for fun", "This is a party game, not a prediction. The cards are shuffled at random and the lines are written to make you smile, not to tell your future."),
        GuideSection("The cards", "A full tarot deck of 78 pictures, drawn by Pamela Colman Smith for the Rider-Waite-Smith deck of 1909: 22 picture cards (the major arcana, from The Fool to The World) and four suits of 14 cards, wands, cups, swords and pentacles."),
        GuideSection("A reading", "Choose a spread: one card for the day, three for past, present and future, or a five-card cross. The cards are laid face down; anyone at the table can turn the next one over."),
        GuideSection("Upside down", "Some cards land upside down. Their line is the flip side of the card's usual one."),
        GuideSection("Again", "When every card is up, pick a spread to shuffle the whole deck and read again."),
    )

    /** Spread key to its label and the name of each position, in dealing order. */
    val spreads = linkedMapOf(
        "one" to ("One card" to listOf("Today")),
        "three" to ("Past, present, future" to listOf("Past", "Present", "Future")),
        "cross" to ("Five-card cross" to listOf("Where you are", "What's in the way", "What helps", "What to let go", "Where it's heading")),
    )

    private const val PHASE = "phase"
    private const val SPREAD = "spread"
    private const val REVERSED = "reversed"
    private const val READING = "reading"
    const val NOTE = "For fun only."

    override fun setup(seed: Long, players: List<Player>): GameState {
        val s = GameState.freestyle(seed, players, cards = TarotDeck.cards()).copy(game = id)
        return s.copy(vars = mapOf("layout" to "reading", PHASE to "pick"), seq = 0)
    }

    private fun table(s: GameState) = s.zone(GameState.TABLE)!!

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        val phase = state.vars[PHASE]
        return when (action) {
            is Action.Choose -> when (action.choice) {
                "spread" -> if (action.value !in spreads) Reason("bad_spread", "Choose one of the spreads.")
                    else if (phase == "reveal") Reason("reading", "Finish turning these cards over first.") else null
                "all" -> if (phase != "reveal") Reason("no_cards", "Choose a spread first.") else null
                else -> GameRules.notInThisGame
            }
            is Action.Flip -> when {
                phase != "reveal" -> Reason("no_cards", "Choose a spread first.")
                action.cards.any { id -> state.zoneOf(id)?.id != GameState.TABLE } -> Reason("table_only", "Turn over a card in the spread.")
                action.cards.any { id -> table(state).cards.first { it.id == id }.up } -> Reason("already_up", "That card is already face up.")
                else -> null
            }
            else -> GameRules.notInThisGame
        }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> = when (action.choice) {
        "spread" -> lay(state, action.value!!) to Summary("deal", action.by, GameState.DECK, GameState.TABLE, count = spreads.getValue(action.value).second.size)
        else -> {
            val t = table(state)
            val ids = t.cards.filter { !it.up }.map { it.id }
            read(state.withZone(t.copy(cards = t.cards.map { it.copy(up = true) }))) to Summary("flip", action.by, cards = ids)
        }
    }

    /** Gathers and shuffles the whole deck, then deals the spread face down, some cards upside down. */
    private fun lay(state: GameState, spread: String): GameState {
        val rng = SeededRandom(state.rng)
        val deck = state.zone(GameState.DECK)!!
        val all = (deck.cards + table(state).cards).map { it.copy(up = false) }.shuffledWith(rng)
        val n = spreads.getValue(spread).second.size
        val reversed = (0 until n).filter { rng.nextInt(3) == 0 }
        val s = state.withZone(deck.copy(cards = all.drop(n))).withZone(table(state).copy(cards = all.take(n)))
        return s.copy(rng = rng.state).withVar(PHASE, "reveal").withVar(SPREAD, spread)
            .withVar(REVERSED, reversed.joinToString(",")).withVar(READING, null)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState = if (action is Action.Flip) read(state) else state

    /** Writes the lines for the cards turned over so far, and ends the reading when they're all up. */
    private fun read(state: GameState): GameState {
        val names = spreads[state.vars[SPREAD]]?.second ?: return state
        val reversed = reversedAt(state)
        val cards = table(state).cards
        val lines = cards.mapIndexedNotNull { i, p ->
            if (!p.up) return@mapIndexedNotNull null
            val c = state.card(p.id)
            val turned = i in reversed
            "${names.getOrElse(i) { "Card ${i + 1}" }}: ${Decks.name(c.face)}${if (turned) ", upside down" else ""}. ${TarotMeanings.line(c.face!!, turned)}"
        }
        val done = cards.all { it.up }
        return state.withVar(READING, (lines + if (done) listOf(NOTE) else emptyList()).joinToString("\n").ifEmpty { null })
            .withVar(PHASE, if (done) "done" else "reveal")
    }

    fun reversedAt(state: GameState): Set<Int> = state.vars[REVERSED].orEmpty().split(",").mapNotNull { it.toIntOrNull() }.toSet()

    override fun options(state: GameState, player: String): List<Option> {
        if (state.vars[PHASE] == "reveal") {
            val next = table(state).cards.indexOfFirst { !it.up }
            return listOf(
                Option("Turn the next card", Action.Flip(player, from = GameState.TABLE, at = listOf(next)), primary = true),
                Option("Turn them all", Action.Choose(player, "all")),
            )
        }
        return spreads.map { (k, v) -> Option(v.first, Action.Choose(player, "spread", k), primary = state.vars[PHASE] == "pick") }
    }

    override fun status(state: GameState, viewer: String?): String = when (state.vars[PHASE]) {
        "reveal" -> {
            val left = table(state).cards.count { !it.up }
            "Turn the cards over one at a time: $left to go."
        }
        "done" -> "Your reading. $NOTE"
        else -> "Choose a spread. $NOTE"
    }

    override fun hint(state: GameState, player: String): Hint? = when (state.vars[PHASE]) {
        "pick" -> Hint("New to tarot? Start with one card for the day.")
        "reveal" -> Hint("Tap Turn the next card. The line for each card appears below the spread.")
        else -> null
    }
}
