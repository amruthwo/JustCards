// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * Decides whether an action is allowed by a game's rules. The engine checks that an action makes sense first
 * (zones exist, cards are where it says), so rules only judge what is legal in the game.
 */
fun interface Rules {
    /** Null if allowed, else why not. */
    fun check(state: GameState, action: Action): Reason?
}

/**
 * Freestyle: the table enforces nothing a real table wouldn't, except that other players' hands are private.
 * You can't take, flip or rearrange cards in someone else's hand.
 */
object FreestyleRules : Rules {
    override fun check(state: GameState, action: Action): Reason? {
        fun othersHand(zoneId: String?): Boolean {
            val z = zoneId?.let(state::zone) ?: return false
            return z.kind == ZoneKind.HAND && z.owner != action.by
        }
        return when (action) {
            is Action.Draw -> if (othersHand(action.from)) Reasons.notYourHand else null
            is Action.Move -> if (action.cards.any { othersHand(state.zoneOf(it)?.id) }) Reasons.notYourHand else null
            is Action.Flip -> if (action.cards.any { othersHand(state.zoneOf(it)?.id) }) Reasons.notYourHand else null
            is Action.Sort -> if (othersHand(action.zone)) Reasons.notYourHand else null
            is Action.Reorder -> if (othersHand(action.zone)) Reasons.notYourHand else null
            is Action.Shuffle -> if (othersHand(action.zone)) Reasons.notYourHand else null
            is Action.Pile -> if (state.game != Freestyle.id) GameRules.notInThisGame else if (othersHand(action.zone)) Reasons.notYourHand else null
            is Action.Deal, is Action.Gather, is Action.Join, is Action.Leave, is Action.Rename -> null
            is Action.Undo, is Action.Score, is Action.Counter -> if (state.game != Freestyle.id) GameRules.notInThisGame else null
            is Action.Choose -> GameRules.notInThisGame
        } ?: FreePlay.check(state, action)
    }
}

/** Free play as a [Game]: one deck, a discard pile, a table row, and nothing enforced but private hands. */
object Freestyle : Game, Rules by FreestyleRules {
    override fun prepare(state: GameState, action: Action) = FreePlay.prepare(state, action)
    override fun after(state: GameState, action: Action, summary: Summary) = FreePlay.tidy(state, action)
    override val id = "freestyle"
    override val name = "Free play"
    override val group = Games.FREE
    override val players = 1..12
    override val blurb = "One deck and no rules: deal, draw, play and pass however you like."
    override val guide = listOf(
        GuideSection("What it is", "A table with a deck, a discard pile and room to play cards, and nothing enforced. Use it for any game you know, or make one up. Choose the deck under Free play in Choose a game."),
        GuideSection("Piles", "Drop cards on an empty place to start a pile there. Tap a pile's label to make it a stack, a row or a column, to choose whether cards put on it land face up or face down, or to turn it over. Drag the label to move the whole pile."),
        GuideSection("Your area", "Drop cards just above your hand to lay them out in front of you, in up to three rows: everyone sees them, and only you can take them back."),
        GuideSection("Moving cards", "Tap the deck to draw. Drag a card to another player's seat to give it to them face down. Tap cards to select them, then use the buttons."),
        GuideSection("Dealing", "Deal gives every player the same number of cards from the deck. Collect all gathers every card back into the deck and shuffles it."),
    )
    override fun setup(seed: Long, players: List<Player>) = FreePlay.table(seed, players)
}

/** Every game the host can start. */
object Games {
    val all: List<Game> by lazy { listOf(Freestyle, CrazyEights, Switcheroo, LadderRummy, GoFish, Blackjack, Holdem, FiveCardDraw, Hearts, Spades, Euchre, Bridge, OhHell, King, Cheat, President, OldMaid, KingsCorner, Golf, TeeTime, Klondike, FreeCell, Spider, TarotReading, FrenchTarot) }
    fun byId(id: String): Game =
        if (id.startsWith("pack:")) io.github.amruthwo.justcards.core.pack.Packs.game(id.removePrefix("pack:")) ?: Freestyle
        else all.firstOrNull { it.id == id } ?: Freestyle

    const val FREE = "Free play"
    const val FAMILY = "Family games"
    const val CASINO = "Casino and poker"
    const val TRICKS = "Trick-taking"
    const val SOLITAIRE = "Solitaire"
    const val TAROT = "Tarot"
    /** Games from `.jcdx` packs ([io.github.amruthwo.justcards.core.pack.CustomGame]). */
    /** Party games: fill-in-the-blank games (blanks@1 packs such as Say What?) and later deduction games. */
    const val PARTY = "Party games"
    const val CUSTOM = "Custom games"
    /** The groups of the game list, in order. Free play, which has no rules, comes last. */
    val groups = listOf(FAMILY, PARTY, CASINO, TRICKS, SOLITAIRE, TAROT, CUSTOM, FREE)

    /** Games whose name, blurb or group mentions [query] (every word of it, any case), in [all]'s order. */
    fun search(query: String, games: List<Game> = all + io.github.amruthwo.justcards.core.pack.Packs.games()): List<Game> {
        val words = query.lowercase().split(" ").filter { it.isNotBlank() }
        return games.filter { g -> words.all { w -> listOf(g.name, g.blurb, g.group, g.id).any { it.lowercase().contains(w) } } }
    }

    /**
     * Whether one person can play [g] alone: a solitaire, or a game the computer can fill. Play solo on the website
     * (core jsMain LocalTable) lists these, and the gallery index marks such packs `"solo": true`.
     */
    fun solo(g: Game): Boolean = g !== Freestyle && (g.players.first <= 1 || g.computers) && Bots.needed(g, 1) + 1 >= g.players.first

    /** Every game's rules, as JSON for GET /games. */
    fun guidesJson(): String = Wire.json.encodeToString(
        kotlinx.serialization.builtins.ListSerializer(GameGuide.serializer()),
        (all + io.github.amruthwo.justcards.core.pack.Packs.games()).map { GameGuide(it.id, it.name, it.blurb, it.players.first, it.players.last, it.guide) },
    )
}

object Reasons {
    val notYourHand = Reason("not_your_hand", "That's another player's hand.")
    fun noZone(id: String) = Reason("no_zone", "There is no \"$id\" here.")
    fun notEnough(zone: String, want: Int, have: Int) = Reason("not_enough_cards", "\"$zone\" has $have cards, not $want.")
    val cardMissing = Reason("card_missing", "That card isn't there any more.")
    val badOrder = Reason("bad_order", "That isn't a rearrangement of the same cards.")
    val playerExists = Reason("player_exists", "That player is already at the table.")
    val noPlayer = Reason("no_player", "That player isn't at the table.")
    val badCount = Reason("bad_count", "The number of cards must be at least one.")
}
