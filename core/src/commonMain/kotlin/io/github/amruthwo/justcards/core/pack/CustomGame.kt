// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Card
import io.github.amruthwo.justcards.core.Decks
import io.github.amruthwo.justcards.core.FreestyleRules
import io.github.amruthwo.justcards.core.Game
import io.github.amruthwo.justcards.core.GameRules
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Games
import io.github.amruthwo.justcards.core.GuideSection
import io.github.amruthwo.justcards.core.Option
import io.github.amruthwo.justcards.core.Placed
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.Rank
import io.github.amruthwo.justcards.core.Reason
import io.github.amruthwo.justcards.core.SeededRandom
import io.github.amruthwo.justcards.core.Suit
import io.github.amruthwo.justcards.core.Summary
import io.github.amruthwo.justcards.core.SwitchDeck
import io.github.amruthwo.justcards.core.TarotDeck
import io.github.amruthwo.justcards.core.Visibility
import io.github.amruthwo.justcards.core.Zone
import io.github.amruthwo.justcards.core.ZoneKind
import io.github.amruthwo.justcards.core.ZoneLayout
import io.github.amruthwo.justcards.core.shuffledWith

/**
 * A pack's game (docs/jcdx-format.md section 6): freestyle with helpers. The table is set up as game.json says
 * (decks, extra zones, the deal, tokens); players move cards freely as at a real table, except that other players'
 * hands are private. Optional helpers: whose turn it is with a "Done" button, and a score sheet.
 * A deck pack plays as free play with its decks.
 */
class CustomGame(val pack: Pack) : Game {
    private val def: GameDef = pack.game ?: GameDef("freestyle", decks = pack.decks.keys.map { DeckUse(it) })
    override val id = pack.gameId
    override val name = pack.name()
    override val players = pack.manifest.players?.let { it.min..it.max } ?: 1..12
    override val blurb = pack.manifest.summary?.get(pack.lang, pack.lang)
        ?: if (pack.manifest.kind == Manifest.DECK) "Free play with this deck." else "A custom game."
    override val group = Games.CUSTOM
    override val scoreLabel = if (def.score.show) "points" else ""
    override val guide: List<GuideSection> = buildList {
        val rules = pack.rules[pack.lang] ?: pack.rules.values.firstOrNull()
        if (rules != null) add(GuideSection("Rules", rules, markdown = true))
        else add(GuideSection("How to play", blurb))
        add(GuideSection("At this table", "Nothing is enforced except that hands are private: move, flip and deal cards as the rules say." +
            (if (def.turns.show) " Tap Done when your turn is over." else "") +
            (if (def.score.show) " Use the score buttons to keep your points." else "")))
        add(GuideSection("Made by", "${pack.manifest.author.name}. ${pack.manifest.license}." +
            (pack.manifest.versionName?.let { " Version $it." } ?: "")))
    }

    override fun check(state: GameState, action: Action): Reason? {
        if (state.over && action !is Action.Join && action !is Action.Leave && action !is Action.Rename && action !is Action.Sort && action !is Action.Reorder) return GameRules.gameOver
        if (action !is Action.Choose) return FreestyleRules.check(state, action)
        return when (action.choice) {
            "done" -> if (!def.turns.show) GameRules.notInThisGame else if (state.turn != action.by) GameRules.notYourTurn else null
            "score" -> if (!def.score.show || action.value?.toIntOrNull() == null || state.players.none { it.id == action.by }) GameRules.notInThisGame else null
            else -> GameRules.notInThisGame
        }
    }

    override fun setup(seed: Long, players: List<Player>): GameState {
        val rng = SeededRandom(seed)
        val cards = mutableListOf<Card>()
        for (use in def.decks) repeat(use.copies) { cards += deckCards(use, cards.size) }
        val tokenCards = mutableMapOf<String, MutableList<Card>>()
        fun token(t: TokenDef, zone: String, n: Int) = repeat(n) {
            val c = Card(cards.size, Rank.SPECIAL, null, face = "pack/${pack.key}/${Packs.TOKENS}/${t.id}")
            cards += c
            tokenCards.getOrPut(zone) { mutableListOf() } += c
        }
        for (t in def.tokens) {
            for (p in players) token(t, tokenZone(p.id), t.each)
            token(t, TOKENS, t.shared)
        }
        val deckIds = cards.filter { c -> tokenCards.values.none { c in it } }.map { it.id }
        val order = deckIds.shuffledWith(rng)
        val zones = mutableListOf(
            Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = order.map { Placed(it, false) }),
            Zone(GameState.DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK),
            Zone(GameState.TABLE, ZoneKind.TABLE, Visibility.HIDDEN, ZoneLayout.SPREAD),
        )
        for (p in players) zones += Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id)
        for (z in def.zones) {
            val vis = when (z.visibility) { "hidden" -> Visibility.HIDDEN; "owner" -> Visibility.OWNER; else -> Visibility.PUBLIC }
            val layout = when (z.layout) { "spread" -> ZoneLayout.SPREAD; "fan" -> ZoneLayout.FAN; else -> ZoneLayout.STACK }
            if (z.owner == "each") for (p in players) zones += Zone("${z.id}:${p.id}", ZoneKind.TABLE, vis, layout, owner = p.id)
            else zones += Zone(z.id, ZoneKind.TABLE, vis, layout)
        }
        for ((zid, list) in tokenCards) {
            val owner = zid.removePrefix("$TOKENS:").takeIf { zid != TOKENS }
            zones += Zone(zid, ZoneKind.TABLE, Visibility.PUBLIC, ZoneLayout.STACK, owner = owner, cards = list.map { Placed(it.id, true) })
        }
        var s = GameState(0, seed, rng.state, cards.associateBy { it.id }, zones, players, game = id)
        for (step in def.deal) s = deal(s, step)
        var vars = mapOf<String, String>()
        val names = def.zones.mapNotNull { z -> z.name?.let { "${z.id}=${it.get(pack.lang, pack.lang).replace(";", ",").replace("=", "-")}" } } +
            def.tokens.firstOrNull()?.let { listOf("$TOKENS=Tokens") }.orEmpty()
        if (names.isNotEmpty()) vars = vars + ("zones" to names.joinToString(";"))
        backFor()?.let { vars = vars + ("back" to it) }
        if (def.turns.direction == "counterclockwise") vars = vars + ("dir" to "-1")
        val turn = if (!def.turns.show || players.isEmpty()) null else when (def.turns.first) {
            "dealer" -> players.first().id
            "random" -> players[SeededRandom(seed xor 0x5eed).nextInt(players.size)].id
            else -> s.copy(vars = vars).let { step(it, players.first().id) }
        }
        val scores = if (def.score.show) players.associate { it.id to def.score.start } else emptyMap()
        return s.copy(vars = vars, turn = turn, scores = scores)
    }

    /** The back every face-down card shows: a pack deck's own back, when the game uses exactly one deck that has one. */
    private fun backFor(): String? {
        val packDecks = def.decks.mapNotNull { u -> Packs.deckFor(pack, u) }
        if (packDecks.size != def.decks.size || packDecks.map { it.first.key to it.second.id }.distinct().size != 1) return null
        val (p, d) = packDecks.first()
        return if ((d.back["style"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "builtin" && d.back.size == 1) null else "pack/${p.key}/${d.id}"
    }

    /** The cards of one deck entry, ids from [first] (free play uses it for a pack's deck). */
    fun deckCards(use: DeckUse, first: Int): List<Card> = when (use.deck) {
        "builtin:standard", "builtin:five-suit" -> {
            val ranks = use.ranks?.toSet()
            val suits = use.suits?.toSet()
            val std = (if (use.deck == "builtin:standard") Decks.standard() else Decks.fiveSuit()).filter { c ->
                (ranks == null || STANDARD_RANK[c.rank] in ranks) && (suits == null || c.suit!!.code in suits)
            }
            val jokers = (0 until use.jokers).map { i -> Card(0, Rank.JOKER, null, red = i % 2 == 1) }
            (std + jokers).mapIndexed { i, c -> c.copy(id = first + i) }
        }
        "builtin:tarot" -> TarotDeck.cards(first)
        "builtin:switcheroo" -> SwitchDeck.cards(first)
        else -> {
            val (p, d) = Packs.deckFor(pack, use) ?: error("deck ${use.deck} is missing")
            var id = first
            d.cards.flatMap { c -> List(c.count) { engineCard(id++, p, d, c) } }
        }
    }

    private fun engineCard(id: Int, p: Pack, d: DeckDef, c: CardDef): Card {
        if (d.text) return textCard(id, c)
        val face = "pack/${p.key}/${d.id}/${c.id}"
        val suit = when (c.suit) { "S" -> Suit.SPADES; "H" -> Suit.HEARTS; "D" -> Suit.DIAMONDS; "C" -> Suit.CLUBS; else -> null }
        // A rank the deck defines itself is its own, even with a standard name such as "2".
        val rank = c.rank?.takeIf { r -> d.ranks.none { it.id == r } }?.let { r -> STANDARD_RANK.entries.firstOrNull { it.value == r }?.key }
        return when {
            rank == Rank.JOKER && c.suit == null -> Card(id, Rank.JOKER, null, red = false, face = face)
            rank != null && rank != Rank.JOKER && suit != null -> Card(id, rank, suit, face = face)
            else -> Card(id, Rank.SPECIAL, null, face = face)
        }
    }

    /** Runs one deal step: cards go from the top of the deck, one at a time round the players for per-player places. */
    internal fun deal(s0: GameState, step: DealStep): GameState {
        var s = s0
        val targets: List<String> = when {
            step.to == "hands" -> s.players.map { GameState.handId(it.id) }
            step.to == "discard" -> listOf(GameState.DISCARD)
            step.to == "table" -> listOf(GameState.TABLE)
            def.zones.first { it.id == step.to }.owner == "each" -> s.players.map { "${step.to}:${it.id}" }
            else -> listOf(step.to)
        }
        if (targets.isEmpty()) return s
        val perPlayer = targets.size > 1 || step.to == "hands"
        val rounds = step.count.forPlayers(s.players.size) ?: Int.MAX_VALUE
        var dealt = 0
        loop@ while (true) {
            for (t in targets) {
                if (perPlayer && dealt / targets.size >= rounds) break@loop
                if (!perPlayer && dealt >= rounds) break@loop
                val deck = s.zone(GameState.DECK)!!
                val top = deck.cards.lastOrNull() ?: break@loop
                s = s.withZone(deck.copy(cards = deck.cards.dropLast(1)))
                val z = s.zone(t)!!
                s = s.withZone(z.copy(cards = z.cards + Placed(top.id, step.faceUp)))
                dealt++
            }
        }
        return s
    }

    /** The player after [from] in the game's direction. */
    private fun step(s: GameState, from: String): String? {
        val ps = s.players
        if (ps.isEmpty()) return null
        val i = ps.indexOfFirst { it.id == from }.coerceAtLeast(0)
        val d = if (s.vars["dir"] == "-1") -1 else 1
        return ps[(i + d).mod(ps.size)].id
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary>? = when (action.choice) {
        "done" -> state.copy(turn = step(state, action.by)) to Summary("choose", action.by)
        "score" -> {
            val v = action.value!!.toInt().coerceIn(-1000, 1000)
            var s = state.copy(scores = state.scores + (action.by to ((state.scores[action.by] ?: def.score.start) + v)))
            val goal = def.score.goal
            if (goal != null && s.scores.values.any { it >= goal }) {
                val best = if (def.score.lowWins) s.scores.values.min() else s.scores.values.max()
                s = s.copy(over = true, winners = s.scores.filterValues { it == best }.keys.toList(), turn = null)
            }
            s to Summary("choose", action.by)
        }
        else -> null
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        // Someone left: keep the turn with a player who is still here.
        if (action is Action.Leave && state.turn == action.player) return state.copy(turn = state.players.firstOrNull()?.id)
        return state
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.players.none { it.id == player }) return emptyList()
        return buildList {
            if (def.turns.show && state.turn == player) add(Option("Done", Action.Choose(player, "done"), primary = true))
            if (def.score.show) {
                add(Option("Score +1", Action.Choose(player, "score", value = "1")))
                add(Option("Score −1", Action.Choose(player, "score", value = "-1")))
            }
        }
    }

    override fun status(state: GameState, viewer: String?): String = when {
        state.over -> state.winners.map { GameRules.name(state, it) }.let { if (it.isEmpty()) "Game over" else "${it.joinToString(" and ")} won" }
        def.turns.show && state.turn != null -> if (state.turn == viewer) "Your turn" else "${GameRules.name(state, state.turn)}'s turn"
        else -> name
    }

    companion object {
        const val TOKENS = "tokens"
        fun tokenZone(player: String) = "$TOKENS:$player"
        private val STANDARD_RANK = mapOf(
            Rank.ACE to "A", Rank.TWO to "2", Rank.THREE to "3", Rank.FOUR to "4", Rank.FIVE to "5", Rank.SIX to "6", Rank.SEVEN to "7",
            Rank.EIGHT to "8", Rank.NINE to "9", Rank.TEN to "10", Rank.JACK to "J", Rank.QUEEN to "Q", Rank.KING to "K", Rank.JOKER to "joker",
        )
    }
}

/** A text deck's card for the engine: a prompt if it has a blank or asks for a pick, else an answer. */
fun textCard(id: Int, c: CardDef): Card {
    val t = c.text.orEmpty()
    return if (c.pick != null || io.github.amruthwo.justcards.core.TextCards.blanks(t) > 0) io.github.amruthwo.justcards.core.TextCards.prompt(id, t, c.pick)
    else io.github.amruthwo.justcards.core.TextCards.answer(id, t)
}
