// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name

/**
 * Hearts, 4 players, every one for themselves. Each heart taken costs a point and the queen of spades 13. Before
 * each hand everyone passes three cards: left, right, across, then a hand with no passing. The 2 of clubs leads
 * the first trick, which may not carry points; hearts can't be led until one has been played. Taking every point
 * ("shooting the moon") gives the 26 to everyone else instead. When someone reaches 100, the lowest score wins.
 *
 * Passing: each player moves cards from their hand to "pass:<player>" (only they see it) and may take them back;
 * when everyone has three there, they change hands.
 */
object Hearts : TrickGame() {
    override val id = "hearts"
    override val name = "Hearts"
    override val target = 100
    override val blurb = "Dodge the hearts and the queen of spades. Lowest score wins."
    override val guide = listOf(
        GuideSection("Goal", "Take as few points as you can. Every heart in a trick you take is 1 point, and the queen of spades is 13. When someone reaches 100 points, whoever has the fewest wins."),
        GuideSection("Passing", "Before each hand, choose three cards to pass: to the left, then to the right, then across, then a hand with no passing, and round again. Tap a card, then Pass. Pass the cards you'd least like to keep, like the queen of spades or high hearts."),
        GuideSection("Tricks", "Whoever has the 2 of clubs leads it to the first trick. Everyone plays one card in turn and must follow the suit led if they can. The highest card of the suit led takes the trick, and its winner leads next. There are no trumps."),
        GuideSection("Hearts are held back", "You can't lead a heart until a heart has been played on another suit, unless hearts are all you have. Nobody may play a heart or the queen of spades on the first trick unless they have nothing else."),
        GuideSection("Shooting the moon", "Take all 13 hearts and the queen of spades in one hand and you score nothing; everyone else gets 26 instead. Risky, and wonderful when it works."),
    )

    private const val PASS = "pass"
    fun passId(p: String) = "pass:$p"

    override fun extraZones(p: Player) = listOf(Zone(passId(p.id), ZoneKind.TABLE, Visibility.OWNER, ZoneLayout.SPREAD, owner = p.id))

    private fun isQueen(c: Card) = c.rank == Rank.QUEEN && c.suit == Suit.SPADES
    private fun points(c: Card) = when { c.suit == Suit.HEARTS -> 1; isQueen(c) -> 13; else -> 0 }

    /** Seats to the left the cards go this hand: 1 left, 3 right, 2 across, 0 no passing. */
    fun passShift(s: GameState) = when ((s.vars[ROUND]?.toIntOrNull() ?: 1) % 4) { 1 -> 1; 2 -> 3; 3 -> 2; else -> 0 }
    private fun passWord(s: GameState) = when (passShift(s)) { 1 -> "left"; 3 -> "right"; else -> "across" }
    fun passTarget(s: GameState, p: String) = s.players[(seat(s, p) + passShift(s)) % s.players.size].id
    private fun passing(s: GameState, p: String) = s.zone(passId(p))!!.cards.map { s.card(it.id) }

    override fun startHand(s: GameState): GameState =
        if (passShift(s) == 0) startPlay(s) else s.withVar(PHASE, PASS).copy(turn = null)

    private fun startPlay(s: GameState): GameState {
        val lead = s.players.first { p -> hand(s, p.id).any { it.rank == Rank.TWO && it.suit == Suit.CLUBS } }.id
        return s.withVar(PHASE, PLAY).copy(turn = lead)
    }

    override fun checkPhase(s: GameState, a: Action): Reason? {
        if (s.vars[PHASE] != PASS) return GameRules.notInThisGame
        if (a !is Action.Move || a.cards.size != 1) return Reason("pass_cards", "Choose three cards to pass ${passWord(s)}.")
        val from = s.zoneOf(a.cards.single())?.id
        val mine = GameState.handId(a.by)
        return when {
            from == mine && a.to == passId(a.by) -> if (passing(s, a.by).size >= 3) Reason("three", "You've chosen three already. Take one back to change.") else null
            from == passId(a.by) && a.to == mine -> null
            else -> Reason("pass_cards", "Choose three cards from your hand to pass ${passWord(s)}.")
        }
    }

    override fun afterPhase(state: GameState, a: Action, summary: Summary): GameState {
        if (state.vars[PHASE] != PASS) return state
        // Cards being passed lie face down: only their owner sees them.
        val s = state.copy(zones = state.zones.map { z -> if (z.id.startsWith("pass:")) z.copy(cards = z.cards.map { it.copy(up = false) }) else z })
        if (s.players.any { passing(s, it.id).size < 3 }) return s
        // Everyone has chosen: the cards change hands.
        var next = s
        for (p in s.players) {
            val give = s.zone(passId(p.id))!!.cards
            val to = passTarget(s, p.id)
            val hand = next.handOf(to)!!
            next = next.withZone(hand.copy(cards = hand.cards + give.map { it.copy(up = false) })).withZone(next.zone(passId(p.id))!!.copy(cards = emptyList()))
        }
        return startPlay(next)
    }

    override fun leadRule(s: GameState, p: String, c: Card, hand: List<Card>): Reason? = when {
        firstTrick(s) && !(c.rank == Rank.TWO && c.suit == Suit.CLUBS) && hand.any { it.rank == Rank.TWO && it.suit == Suit.CLUBS } ->
            Reason("two_clubs", "The 2♣ leads the first trick.")
        c.suit == Suit.HEARTS && s.vars[BROKEN] == null && hand.any { it.suit != Suit.HEARTS } ->
            Reason("not_broken", "Hearts can't be led until one has been played on another suit.")
        else -> null
    }

    override fun discardRule(s: GameState, p: String, c: Card, hand: List<Card>): Reason? =
        if (firstTrick(s) && points(c) > 0 && hand.any { points(it) == 0 }) Reason("first_trick", "No hearts or queen of spades on the first trick.") else null

    override fun onPlayed(s: GameState, p: String, c: Card) = if (c.suit == Suit.HEARTS) s.withVar(BROKEN, "1") else s

    fun handPoints(s: GameState, p: String) = taken(s, p).sumOf { points(it) }

    override fun scoreHand(s: GameState): GameState {
        val pts = s.players.associate { it.id to handPoints(s, it.id) }
        val moon = pts.entries.firstOrNull { it.value == 26 }?.key
        val add = if (moon != null) s.players.associate { it.id to if (it.id == moon) 0 else 26 } else pts
        val scores = s.players.associate { it.id to (s.scores[it.id] ?: 0) + add.getValue(it.id) }
        val result = if (moon != null) "${name(s, moon)} shot the moon! Everyone else takes 26."
            else "This hand: " + s.players.joinToString(", ") { "${name(s, it.id)} ${add.getValue(it.id)}" } + "."
        var next = s.copy(scores = scores).withVar(RESULT, result)
        if (scores.values.any { it >= target }) {
            val low = scores.values.min()
            next = next.copy(over = true, winners = scores.filterValues { it == low }.keys.toList())
        }
        return next
    }

    override fun optionsPhase(s: GameState, p: String): List<Option> {
        if (s.vars[PHASE] != PASS) return emptyList()
        val chosen = passing(s, p)
        val suggest = passPick(s, p)
        return hand(s, p).map { c ->
            Option("Pass ${passWord(s)}", Action.Move(p, listOf(c.id), passId(p)), chosen.size < 3, if (chosen.size >= 3) "You've chosen three. Take one back to change." else null, listOf(c.id), primary = c in suggest)
        } + chosen.map { c -> Option("Keep", Action.Move(p, listOf(c.id), GameState.handId(p)), cards = listOf(c.id)) }
    }

    override fun hintPhase(s: GameState, p: String): Hint? {
        if (s.vars[PHASE] != PASS || passing(s, p).size >= 3) return null
        val pick = passPick(s, p).filter { it !in passing(s, p) }
        return Hint("Pass cards that could cost you points: the queen of spades, the ace and king of spades, and high hearts. Try ${pick.joinToString { cardName(it) }}.", pick.map { it.id })
    }

    override fun statusPhase(s: GameState, viewer: String?): String {
        if (s.vars[PHASE] != PASS) return ""
        val n = viewer?.let { passing(s, it).size }
        val waiting = s.players.filter { passing(s, it.id).size < 3 }.map { it.id }
        return when {
            n != null && n < 3 -> "Choose 3 cards to pass ${passWord(s)} to ${name(s, passTarget(s, viewer))} ($n of 3)."
            else -> "Waiting for ${waiting.filter { it != viewer }.joinToString(" and ") { name(s, it) }} to pass."
        }
    }

    override fun badgePhase(s: GameState, p: String): String? = when (s.vars[PHASE]) {
        PASS -> if (passing(s, p).size >= 3) "ready" else "passing"
        else -> "${handPoints(s, p)} pts"
    }

    // ------------------------------------------------------------------ computer players

    /** The three cards a computer player passes: the queen and big spades (unless well guarded), high hearts, high cards. */
    fun passPick(s: GameState, p: String): List<Card> {
        val h = hand(s, p)
        val spades = h.count { it.suit == Suit.SPADES }
        fun danger(c: Card): Int = when {
            c.suit == Suit.SPADES && c.rank in listOf(Rank.QUEEN, Rank.KING, Rank.ACE) -> if (spades >= 5) high(c.rank) else 100 + high(c.rank)
            c.suit == Suit.HEARTS -> if (high(c.rank) >= 10) 40 + high(c.rank) else high(c.rank) - 6 // low hearts are safe to keep
            else -> high(c.rank) + (13 - h.count { it.suit == c.suit }) // shorten a suit to get a void
        }
        return h.sortedByDescending { danger(it) }.take(3)
    }

    override fun botPhase(s: GameState, p: String): Action? {
        if (s.vars[PHASE] != PASS || passing(s, p).size >= 3) return null
        val c = passPick(s, p).first { it !in passing(s, p) }
        return Action.Move(p, listOf(c.id), passId(p))
    }

    override fun pick(s: GameState, p: String): Card {
        val options = legal(s, p)
        val w = winning(s)
        val led = ledSuit(s)
        val queenOut = s.players.none { pl -> taken(s, pl.id).any { isQueen(it) } } && current(s).none { isQueen(it) }
        if (w == null || led == null) {
            // Lead low, from a suit other than hearts; don't lead big spades while the queen is out.
            val safe = options.filter { it.suit != Suit.HEARTS && !(queenOut && it.suit == Suit.SPADES && high(it.rank) >= 12) }
            return (safe.ifEmpty { options }).minBy { high(it.rank) }
        }
        val follow = hand(s, p).any { suitOf(s, it) == led }
        if (follow) {
            val under = options.filter { power(s, it, led) < power(s, w.second, led) }
            val last = order(s).size == s.players.size - 1
            val trickPoints = current(s).sumOf { points(it) }
            return when {
                // Nothing to fear: last to play and no points in it, take it with the biggest card (but not the queen).
                last && trickPoints == 0 -> options.filter { !isQueen(it) }.maxByOrNull { high(it.rank) } ?: options.first()
                under.isNotEmpty() -> under.maxBy { high(it.rank) } // the highest card that still ducks
                else -> options.filter { !isQueen(it) }.maxByOrNull { high(it.rank) } ?: options.first()
            }
        }
        // Can't follow: get rid of the queen, then big spades, then the highest heart, then the highest card.
        return options.firstOrNull { isQueen(it) }
            ?: options.filter { it.suit == Suit.SPADES && high(it.rank) > 12 && queenOut }.maxByOrNull { high(it.rank) }
            ?: options.filter { it.suit == Suit.HEARTS }.maxByOrNull { high(it.rank) }
            ?: options.maxBy { high(it.rank) }
    }

    override fun why(s: GameState, p: String, c: Card): String {
        val w = winning(s) ?: return if (c.suit != Suit.HEARTS) "Lead low and keep out of trouble." else ""
        val led = ledSuit(s)!!
        return when {
            isQueen(c) && power(s, c, led) < 0 -> "Someone else takes the queen."
            power(s, c, led) < 0 -> "You have none of the suit led, so get rid of a card that could cost you later."
            power(s, c, led) < power(s, w.second, led) -> "It stays under the winning card."
            else -> "You'll take this trick anyway, so play high."
        }
    }
}
