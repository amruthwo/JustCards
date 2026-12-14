// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name

/**
 * President (also called Scum), 3 to 7 players, five rounds. The whole deck is dealt. Cards rank 3 (low) up to king,
 * ace, then 2 (high). The leader plays one card, or a pair, three or four of a kind; each player after must play the
 * same number of cards of a higher rank, or pass (and stays out until the pile is cleared). When everyone else has
 * passed, the pile is cleared and the last player to play leads again. The first out is President, then
 * Vice-President; the last is Scum, the one before Vice-Scum. Next round, Scum hands the President their two best
 * cards and gets two back of the President's choosing; Vice-Scum and Vice-President swap one (four players or more).
 * Scum leads. Each round scores players minus place (the President most, Scum nothing); after five rounds the highest
 * total wins.
 *
 * vars: "phase" = "play" | "give" (President and Vice-President choose cards to give back) | "scored", "need" = how many
 * cards each play must be (0 to lead), "top" = the power of the rank to beat, "passed" = who has passed since the last
 * play, "lead" = who played last, "done" = who has gone out this round, in order, "roles" = last round's order,
 * "owe:<player>" = how many cards they still have to give back, "round", "last" = what just happened.
 */
object President : Game {
    override val id = "president"
    override val name = "President"
    override val players = 3..7
    override val fillTo = 4
    override val blurb = "Play higher and higher sets. First out is President; last out is Scum, and pays for it next round."
    override val scoreLabel = "points"
    override val computers = true
    const val ROUNDS = 5
    override val guide = listOf(
        GuideSection("Goal", "Get rid of your cards first, round after round. Also known as Scum or Asshole."),
        GuideSection("Card order", "3 is lowest, then 4 up to king, then ace, and 2 is highest. Suits don't matter."),
        GuideSection("Playing", "The leader plays one card, or a pair, three of a kind or four of a kind. Each player after them must play the same number of cards of a higher rank, or pass. Once you pass, you're out until the pile is cleared."),
        GuideSection("Clearing the pile", "When everyone else has passed, the pile is cleared and whoever played last leads again with anything."),
        GuideSection("Roles", "The first out is President, the second Vice-President. The last left with cards is Scum, the one before them Vice-Scum. (With three players: President, Citizen, Scum.)"),
        GuideSection("Swapping cards", "Before the next round, Scum gives the President their two best cards, and the President gives back any two. Vice-Scum gives the Vice-President their best card and gets one back. Scum leads first. In the first round, whoever has the 3♣ leads."),
        GuideSection("Scoring", "Each round, the President scores one point fewer than there are players, the next out one fewer, and so on down to nothing for Scum. After five rounds, the highest total wins."),
    )

    private const val PHASE = "phase"
    private const val NEED = "need"
    private const val TOP = "top"
    private const val PASSED = "passed"
    private const val LEAD = "lead"
    private const val DONE = "done"
    private const val ROLES = "roles"
    private const val ROUND = "round"
    private const val LAST = "last"
    private fun owe(p: String) = "owe:$p"

    fun power(r: Rank) = when (r) { Rank.ACE -> 11; Rank.TWO -> 12; else -> r.value - 3 }
    private fun list(s: GameState, k: String) = s.vars[k]?.split(",")?.filter { it.isNotEmpty() }.orEmpty()
    private fun hand(s: GameState, p: String) = s.handOf(p)?.cards?.map { s.card(it.id) }.orEmpty()
    private fun sorted(s: GameState, ids: List<Placed>) = ids.sortedWith(compareBy({ power(s.card(it.id).rank) }, { s.card(it.id).suit?.ordinal ?: 0 }))

    fun role(s: GameState, place: Int, n: Int = s.players.size): String = when {
        place == 0 -> "President"
        place == n - 1 -> "Scum"
        n >= 4 && place == 1 -> "Vice-President"
        n >= 4 && place == n - 2 -> "Vice-Scum"
        else -> "Citizen"
    }

    override fun setup(seed: Long, players: List<Player>): GameState {
        val s = GameState.freestyle(seed, players).copy(game = id, scores = players.associate { it.id to 0 })
        return dealRound(s, 1, emptyList()).copy(seq = 0)
    }

    /** Deals round [round]; [roles] is last round's finishing order (empty in the first). */
    private fun dealRound(state: GameState, round: Int, roles: List<String>): GameState {
        val rng = SeededRandom(state.rng)
        val all = state.zones.flatMap { z -> z.cards.map { it.id } }.sorted().shuffledWith(rng)
        val n = state.players.size
        var s = state.copy(rng = rng.state, zones = state.zones.map { z ->
            if (z.kind == ZoneKind.HAND) {
                val i = state.players.indexOfFirst { it.id == z.owner }
                z.copy(cards = sorted(state, all.filterIndexed { k, _ -> k % n == i }.map { Placed(it, false) }))
            } else z.copy(cards = emptyList())
        }, vars = mapOf(ROUND to round.toString(), PHASE to "play", NEED to "0", TOP to "-1"), over = false, winners = emptyList())
        val known = roles.filter { r -> s.players.any { it.id == r } }
        if (known.size < 2) {
            // First round: whoever holds the 3 of clubs leads.
            val three = s.players.first { p -> hand(s, p.id).any { it.rank == Rank.THREE && it.suit == Suit.CLUBS } }.id
            return s.copy(turn = three)
        }
        s = s.withVar(ROLES, known.joinToString(","))
        // Scum and Vice-Scum hand over their best cards at once; President and Vice-President choose what to give back.
        fun give(from: String, to: String, k: Int) {
            val best = hand(s, from).sortedByDescending { power(it.rank) }.take(k).map { it.id }.toSet()
            val hf = s.handOf(from)!!; val ht = s.handOf(to)!!
            s = s.withZone(hf.copy(cards = hf.cards.filter { it.id !in best })).withZone(ht.copy(cards = sorted(s, ht.cards + best.map { Placed(it, false) })))
            s = s.withVar(owe(to), k.toString())
        }
        give(known.last(), known.first(), 2)
        if (known.size >= 4) give(known[known.size - 2], known[1], 1)
        return s.withVar(PHASE, "give").withVar(LAST, "${name(s, known.last())} gave ${name(s, known.first())} their two best cards.").copy(turn = null)
    }

    private fun receiver(s: GameState, giver: String): String? {
        val roles = list(s, ROLES)
        return when (giver) { roles.firstOrNull() -> roles.last(); roles.getOrNull(1) -> if (roles.size >= 4) roles[roles.size - 2] else null; else -> null }
    }

    // ------------------------------------------------------------------ rules

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (state.players.none { it.id == action.by }) return GameRules.notInThisGame
        return when (state.vars[PHASE]) {
            "scored" -> if (action is Action.Choose && action.choice == "next") null else Reason("round_over", "The round is over. Tap Next round.")
            "give" -> {
                val k = state.vars[owe(action.by)]?.toIntOrNull() ?: return Reason("wait", "Waiting for the President to give cards back.")
                when {
                    action !is Action.Move || action.to != GameState.handId(receiver(state, action.by) ?: "") -> Reason("give", "Choose $k card${if (k == 1) "" else "s"} to give back.")
                    action.cards.size != k -> Reason("give", "Give back exactly $k card${if (k == 1) "" else "s"}.")
                    action.cards.any { state.zoneOf(it)?.id != GameState.handId(action.by) } -> Reason("not_yours", "Give cards from your hand.")
                    else -> null
                }
            }
            else -> {
                if (action.by != state.turn) return GameRules.notYourTurn
                when (action) {
                    is Action.Choose -> if (action.choice != "pass") GameRules.notInThisGame
                        else if (need(state) == 0) Reason("lead", "You're leading: play any card or set.") else null
                    is Action.Move -> playReason(state, action.by, action.cards.map { state.card(it) }, action.to)
                    else -> GameRules.notInThisGame
                }
            }
        }
    }

    private fun need(s: GameState) = s.vars[NEED]?.toIntOrNull() ?: 0
    private fun top(s: GameState) = s.vars[TOP]?.toIntOrNull() ?: -1

    private fun playReason(s: GameState, p: String, cards: List<Card>, to: String = GameState.TABLE): Reason? {
        val n = need(s)
        return when {
            to != GameState.TABLE -> Reason("table", "Play your cards to the middle.")
            cards.isEmpty() || cards.size > 4 -> Reason("count", "Play 1 to 4 cards of the same rank.")
            cards.any { s.zoneOf(it.id)?.id != GameState.handId(p) } -> Reason("not_yours", "Play cards from your hand.")
            cards.map { it.rank }.distinct().size != 1 -> Reason("same", "The cards must all be the same rank.")
            n > 0 && cards.size != n -> Reason("count", "Play ${words(n)}, like the cards on the pile.")
            power(cards.first().rank) <= top(s) -> Reason("higher", "Play something higher than ${tableWords(s)}.")
            else -> null
        }
    }

    private fun words(n: Int) = when (n) { 1 -> "one card"; 2 -> "a pair"; 3 -> "three of a kind"; else -> "four of a kind" }
    private fun tableWords(s: GameState) = s.zone(GameState.TABLE)!!.cards.map { s.card(it.id) }.let { cs ->
        if (cs.isEmpty()) "nothing" else if (cs.size == 1) cardName(cs[0]) else "${listOf("", "", "two", "three", "four")[cs.size]} ${GameRules.plural(cs[0].rank).lowercase()}"
    }

    private fun stillIn(s: GameState) = s.players.map { it.id }.filter { hand(s, it).isNotEmpty() }

    /** The next player after [p] who still has cards and hasn't passed. */
    private fun nextPlayer(s: GameState, p: String): String? {
        val ids = s.players.map { it.id }
        val i = ids.indexOf(p)
        val passed = list(s, PASSED)
        return (ids.drop(i + 1) + ids.take(i + 1)).firstOrNull { hand(s, it).isNotEmpty() && it !in passed && it != p }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary>? = when (action.choice) {
        "next" -> {
            val order = list(state, DONE)
            dealRound(state, (state.vars[ROUND]?.toIntOrNull() ?: 1) + 1, order) to Summary("deal", action.by, GameState.DECK, null, count = 52)
        }
        "pass" -> advance(state.withVar(PASSED, (list(state, PASSED) + action.by).joinToString(",")), action.by) to Summary("pass", action.by)
        else -> null
    }

    /** After [p] played or passed: the next player, or the pile cleared if everyone else has passed. */
    private fun advance(s0: GameState, p: String): GameState {
        var s = s0
        val lead = s.vars[LEAD]
        val next = nextPlayer(s, p)
        val leadIn = lead != null && hand(s, lead).isNotEmpty()
        // Everyone but the last player to play has passed (or gone out): clear the pile.
        if (lead != null && (next == null || next == lead) || (lead != null && next != null && stillIn(s).all { it == lead || it in list(s, PASSED) })) {
            val t = s.zone(GameState.TABLE)!!
            val d = s.zone(GameState.DISCARD)!!
            s = s.withZone(d.copy(cards = d.cards + t.cards)).withZone(t.copy(cards = emptyList()))
                .withVar(NEED, "0").withVar(TOP, "-1").withVar(PASSED, null).withVar(LAST, "Everyone passed. ${name(s, lead)} cleared the pile.")
            val leader = if (leadIn) lead else nextPlayer(s, lead)
            return s.copy(turn = leader)
        }
        return s.copy(turn = next)
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        if (action is Action.Leave) {
            val s = state.withVar(DONE, list(state, DONE).filter { it != action.player }.joinToString(","))
            if (s.players.size < 2) return s.copy(over = true, winners = s.players.map { it.id }, turn = null)
            return if (s.turn == action.player || s.players.none { it.id == s.turn }) s.copy(turn = stillIn(s).firstOrNull()) else s
        }
        if (action !is Action.Move) return state
        var s = state
        if (s.vars[PHASE] == "give") {
            val to = receiver(s, action.by)!!
            val h = s.handOf(to)!!
            s = s.withZone(h.copy(cards = sorted(s, h.cards))).withVar(owe(action.by), null)
            if (s.players.none { s.vars[owe(it.id)] != null }) {
                val scum = list(s, ROLES).last()
                s = s.withVar(PHASE, "play").withVar(LAST, "Cards swapped. ${name(s, scum)}, as Scum, leads.").copy(turn = scum)
            }
            return s
        }
        // A new play: the one before it goes to the discard pile.
        val t = s.zone(GameState.TABLE)!!
        val played = action.cards.toSet()
        val d = s.zone(GameState.DISCARD)!!
        s = s.withZone(d.copy(cards = d.cards + t.cards.filter { it.id !in played })).withZone(t.copy(cards = t.cards.filter { it.id in played }.map { it.copy(up = true) }))
        val r = s.card(action.cards.first()).rank
        s = s.withVar(NEED, action.cards.size.toString()).withVar(TOP, power(r).toString()).withVar(LEAD, action.by).withVar(LAST, null)
        if (hand(s, action.by).isEmpty()) {
            val done = list(s, DONE) + action.by
            s = s.withVar(DONE, done.joinToString(","))
            val left = stillIn(s)
            if (left.size <= 1) return endRound(s.withVar(DONE, (done + left).joinToString(",")))
            s = s.withVar(LAST, "${name(s, action.by)} is out: ${role(s, done.size - 1)}!")
        }
        return advance(s, action.by)
    }

    private fun endRound(s0: GameState): GameState {
        val order = list(s0, DONE)
        val n = s0.players.size
        val scores = s0.scores.toMutableMap()
        order.forEachIndexed { i, p -> scores[p] = (scores[p] ?: 0) + (n - 1 - i) }
        val words = order.mapIndexed { i, p -> "${role(s0, i)}: ${name(s0, p)}" }.joinToString(". ") + "."
        var s = s0.copy(scores = scores, turn = null).withVar(PHASE, "scored").withVar(LAST, words)
        if ((s.vars[ROUND]?.toIntOrNull() ?: 1) >= ROUNDS) {
            val best = scores.values.max()
            s = s.copy(over = true, winners = scores.filterValues { it == best }.keys.toList())
        }
        return s
    }

    // ------------------------------------------------------------------ options, computers, hints

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.players.none { it.id == player }) return emptyList()
        val h = hand(state, player)
        return when (state.vars[PHASE]) {
            "scored" -> listOf(Option("Next round", Action.Choose(player, "next"), primary = true))
            "give" -> {
                val k = state.vars[owe(player)]?.toIntOrNull() ?: return emptyList()
                listOf(Option("Give back $k", Action.Move(player, emptyList(), GameState.handId(receiver(state, player)!!)), cards = h.map { it.id }, primary = true, selection = true))
            }
            else -> if (state.turn != player) emptyList() else listOfNotNull(
                Option("Play", Action.Move(player, emptyList(), GameState.TABLE), cards = h.map { it.id }, primary = true, selection = true),
                if (need(state) > 0) Option("Pass", Action.Choose(player, "pass"), primary = best(state, player) == null) else null,
            )
        }
    }

    /** Sets [p] could play now, lowest first. */
    private fun plays(s: GameState, p: String): List<List<Card>> {
        val n = need(s)
        return hand(s, p).groupBy { it.rank }.values.filter { power(it.first().rank) > top(s) && it.size >= maxOf(n, 1) }
            .sortedBy { power(it.first().rank) }
            .flatMap { g -> if (n > 0) listOf(g.take(n)) else listOf(g) }
    }

    /** The play a computer would make: the lowest set that fits, saving aces and 2s while the hand is long. */
    private fun best(s: GameState, p: String): List<Card>? {
        val options = plays(s, p)
        if (options.isEmpty()) return null
        val h = hand(s, p)
        if (need(s) == 0) {
            // Lead the lowest rank, as many as there are.
            return options.first()
        }
        // Don't break a bigger set for a smaller play unless the hand is nearly gone.
        val whole = options.filter { set -> h.count { it.rank == set.first().rank } == set.size }
        val pick = whole.firstOrNull() ?: options.first()
        if (power(pick.first().rank) >= 11 && h.size > pick.size + 3) return null
        return pick
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.over) return null
        return when (state.vars[PHASE]) {
            "give" -> state.vars[owe(player)]?.toIntOrNull()?.let { k ->
                Action.Move(player, hand(state, player).sortedBy { power(it.rank) }.take(k).map { it.id }, GameState.handId(receiver(state, player)!!))
            }
            "play" -> if (state.turn != player) null else best(state, player)?.let { Action.Move(player, it.map { c -> c.id }, GameState.TABLE) } ?: Action.Choose(player, "pass")
            else -> null
        }
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.over) return null
        return when (state.vars[PHASE]) {
            "give" -> state.vars[owe(player)]?.toIntOrNull()?.let { k ->
                val low = hand(state, player).sortedBy { power(it.rank) }.take(k)
                Hint("Give back your lowest: ${low.joinToString { cardName(it) }}.", low.map { it.id })
            }
            "play" -> if (state.turn != player) null else best(state, player)?.let { b ->
                Hint((if (need(state) == 0) "Lead low: " else "You can beat it with ") + b.joinToString { cardName(it) } + ".", b.map { it.id })
            } ?: Hint(if (plays(state, player).isEmpty()) "Nothing beats ${tableWords(state)}. Pass." else "Save your aces and 2s for later: pass.")
            else -> null
        }
    }

    override fun badges(state: GameState): Map<String, String> {
        val done = list(state, DONE)
        val roles = list(state, ROLES)
        return state.players.mapNotNull { p ->
            val i = done.indexOf(p.id)
            when {
                i >= 0 -> p.id to role(state, i)
                state.vars[PHASE] != "scored" && roles.indexOf(p.id) >= 0 -> p.id to role(state, roles.indexOf(p.id)).lowercase()
                p.id in list(state, PASSED) -> p.id to "passed"
                else -> null
            }
        }.toMap()
    }

    override fun status(state: GameState, viewer: String?): String {
        val last = state.vars[LAST]?.let { "$it " }.orEmpty()
        if (state.over) return last + if (viewer in state.winners) "You win the game!" else "${state.winners.joinToString(" and ") { name(state, it) }} win${if (state.winners.size == 1) "s" else ""} the game!"
        return when (state.vars[PHASE]) {
            "scored" -> "${last}Round ${state.vars[ROUND]} of $ROUNDS is over. Tap Next round."
            "give" -> state.vars[viewer?.let { owe(it) } ?: ""]?.let { "${last}Choose $it card${if (it == "1") "" else "s"} to give back." } ?: "${last}Waiting for cards to be given back."
            else -> {
                val pile = if (need(state) == 0) "" else " Beat ${tableWords(state)}."
                if (state.turn == viewer) "${last}Your turn${if (need(state) == 0) ": lead anything." else "."}$pile" else "$last${name(state, state.turn)}'s turn.$pile"
            }
        }
    }
}
