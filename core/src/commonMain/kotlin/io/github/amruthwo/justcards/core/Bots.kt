// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * Computer players. They are ordinary seats whose ids start with [PREFIX]; the host plays their moves for them
 * (a little after each change, so people can follow), using each game's own [Game.bot]. They never see more than
 * a person in their seat would.
 */
object Bots {
    const val PREFIX = "cpu-"
    private val names = listOf("Chip", "Dot", "Pip", "Bit", "Echo", "Nova", "Mo", "Ziggy", "Fern", "Tux")
    private val emoji = listOf("🤖", "👾", "🦾", "🛸", "🎲", "🧩", "🪐", "🦉", "🌵", "🐧")

    fun isBot(id: String?) = id?.startsWith(PREFIX) == true

    /** A new computer player whose id and name nobody in [taken] has. */
    fun make(taken: List<Player>): Player {
        val i = generateSequence(1) { it + 1 }.first { n -> taken.none { it.id == "$PREFIX$n" } }
        val name = names.firstOrNull { n -> taken.none { it.name == n } } ?: "Bot $i"
        return Player("$PREFIX$i", name, emoji[(i - 1) % emoji.size], color = ((i * 3) % 9) + 1)
    }

    /**
     * [players] with computer players added up to [seats] (by default [Game.fillTo]; the host may choose more, up to
     * the game's most), if [game] has them.
     */
    fun fill(game: Game, players: List<Player>, seats: Int = game.fillTo): List<Player> {
        if (!game.computers) return players
        val out = players.toMutableList()
        while (out.size < seats.coerceIn(game.fillTo, game.players.last)) out += make(out)
        // Two people in a partnership game play together, against two computers (partners sit across).
        if (game is TrickGame && game.partners && players.size == 2 && out.size == 4) return listOf(out[0], out[2], out[1], out[3])
        return out
    }

    /** How many computer players [game] would add to [people] players. */
    fun needed(game: Game, people: Int, seats: Int = game.fillTo) =
        if (game.computers) (seats.coerceIn(game.fillTo, game.players.last) - people).coerceAtLeast(0) else 0

    /** The table sizes a host can choose for [game] with [people] there: from what's needed up to the game's most. */
    fun sizes(game: Game, people: Int): IntRange =
        if (!game.computers || people >= game.players.last) IntRange.EMPTY else maxOf(people, game.fillTo)..game.players.last

    /** The next move a computer player at [state] would make, if any: whoever's turn it is first. */
    fun next(state: GameState): Action? {
        if (state.over) return null
        val game = Games.byId(state.game)
        // Whoever's turn it is goes first, except in Cheat, where the others may call out the last cards before
        // the next player covers them.
        val callFirst = state.game == Cheat.id
        val bots = state.players.filter { isBot(it.id) }.sortedBy { if ((it.id == state.turn) != callFirst) 0 else 1 }
        for (b in bots) game.bot(state, b.id)?.let { return it }
        return null
    }

    /** How long a host should wait before a computer player's [next] move, in ms. */
    fun delay(state: GameState): Long = when {
        state.vars[TrickGame.WON] != null -> 1500 // let everyone see the finished trick
        state.turn == null -> 450 // passing cards, all at once
        state.game == Cheat.id && state.vars["claim"] != null -> 2600 // time for people to call Cheat!
        else -> 850
    }

    /**
     * After someone leaves a game that needs every seat: a computer player sits down in their place with their
     * cards (which the engine put on the discard pile, [count] of them on top), so the game goes on.
     */
    fun takeOver(state: GameState, left: String, count: Int): GameState {
        val seats = state.vars["seats"]?.split(",") ?: return state
        val bot = make(state.players)
        val discard = state.zone(GameState.DISCARD) ?: return state
        val cards = discard.cards.takeLast(count)
        val hand = Zone(GameState.handId(left), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = left, cards = cards.map { it.copy(up = false) })
        val i = seats.indexOf(left).coerceAtLeast(0)
        val back = state.copy(
            players = state.players.toMutableList().apply { add(i.coerceAtMost(size), Player(left, bot.name, bot.emoji, bot.color)) },
            zones = state.zones.map { if (it.id == discard.id) it.copy(cards = discard.cards.dropLast(count)) else it } + hand,
        )
        return Seating.renameIds(back, mapOf(left to bot.id))
    }
}
