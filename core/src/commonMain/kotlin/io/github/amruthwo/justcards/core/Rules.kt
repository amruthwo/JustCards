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
            is Action.Deal, is Action.Gather, is Action.Join, is Action.Leave, is Action.Rename -> null
        }
    }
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
