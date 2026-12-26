// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/** The result of trying an action. */
sealed interface Outcome {
    data class Applied(val state: GameState, val summary: Summary) : Outcome
    data class Rejected(val reason: Reason) : Outcome
}

/** Applies actions to states. Pure: the same state and action always give the same result, so games replay exactly. */
object Engine {

    /** Applies [raw] under [rules]: the state's own game unless given (freestyle for plain tables). */
    fun apply(given: GameState, raw: Action, rules: Rules = Games.byId(given.game)): Outcome {
        val resolved = when (val r = resolve(given, raw)) {
            is Action -> r
            else -> return Outcome.Rejected(r as Reason)
        }
        val game = rules as? Game
        // Free play makes the pile an action puts cards on, if it isn't there yet.
        val (state, action) = game?.prepare(given, resolved) ?: (given to resolved)
        validate(state, action)?.let { return Outcome.Rejected(it) }
        rules.check(state, action)?.let { return Outcome.Rejected(it) }
        val (next, summary) = if (action is Action.Choose) {
            game?.choose(state, action) ?: return Outcome.Rejected(GameRules.notInThisGame)
        } else perform(state, action)
        val after = game?.after(next, action, summary) ?: next
        return Outcome.Applied(after.copy(seq = state.seq + 1), summary)
    }

    /** Replays [actions] from [start]; throws if any is rejected (a corrupt save). */
    fun replay(start: GameState, actions: List<Action>, rules: Rules = Games.byId(start.game)): GameState {
        // Through a timeline, so an Undo in the save takes back the step before it as it did at the table.
        val t = Timeline(start)
        for (a in actions) {
            val o = t.apply(a, rules)
            if (o is Outcome.Rejected) error("replay failed at seq ${t.state.seq}: ${o.reason.code}")
        }
        return t.state
    }

    /** Undo needs the steps before, which a [Timeline] keeps: the engine alone can't. */
    private val needsTimeline = Reason("no_undo", "Undo needs the table's history.")

    /** Turns cards named by position into cards named by id (returns the action, or a [Reason] if a position is wrong). */
    private fun resolve(s: GameState, a: Action): Any {
        fun ids(from: String?, at: List<Int>): List<Int>? {
            val z = s.zone(from ?: return null) ?: return null
            if (at.isEmpty() || at.distinct().size != at.size || at.any { it !in z.cards.indices }) return null
            return at.map { z.cards[it].id }
        }
        return when {
            a is Action.Move && a.cards.isEmpty() && a.from != null ->
                ids(a.from, a.at)?.let { a.copy(cards = it, from = null, at = emptyList()) } ?: Reasons.cardMissing
            a is Action.Flip && a.cards.isEmpty() && a.from != null ->
                ids(a.from, a.at)?.let { a.copy(cards = it, from = null, at = emptyList()) } ?: Reasons.cardMissing
            else -> a
        }
    }

    /** Checks the action makes sense at all: zones exist, cards are present, counts are positive. */
    private fun validate(s: GameState, a: Action): Reason? {
        fun zoneOk(id: String) = if (s.zone(id) == null) Reasons.noZone(id) else null
        return when (a) {
            is Action.Draw -> zoneOk(a.from) ?: zoneOk(a.to) ?: when {
                a.count < 1 -> Reasons.badCount
                s.zone(a.from)!!.cards.size < a.count -> Reasons.notEnough(a.from, a.count, s.zone(a.from)!!.cards.size)
                else -> null
            }
            is Action.Move -> zoneOk(a.to) ?: if (a.cards.isEmpty() || a.cards.distinct().size != a.cards.size || a.cards.any { s.zoneOf(it) == null }) Reasons.cardMissing else null
            is Action.Flip -> if (a.cards.isEmpty() || a.cards.any { s.zoneOf(it) == null }) Reasons.cardMissing else null
            is Action.Shuffle -> zoneOk(a.zone)
            is Action.Sort -> zoneOk(a.zone)
            is Action.Reorder -> zoneOk(a.zone) ?: if (a.order.sorted() != s.zone(a.zone)!!.cards.map { it.id }.sorted()) Reasons.badOrder else null
            is Action.Deal -> zoneOk(a.from) ?: a.to.firstNotNullOfOrNull { zoneOk(it) } ?: when {
                a.count < 1 || a.to.isEmpty() -> Reasons.badCount
                s.zone(a.from)!!.cards.size < a.count * a.to.size -> Reasons.notEnough(a.from, a.count * a.to.size, s.zone(a.from)!!.cards.size)
                else -> null
            }
            is Action.Gather -> zoneOk(a.into)
            is Action.Join -> if (s.players.any { it.id == a.player.id }) Reasons.playerExists else null
            is Action.Leave -> if (s.players.none { it.id == a.player }) Reasons.noPlayer else null
            is Action.Rename -> if (s.players.none { it.id == a.player }) Reasons.noPlayer else null
            is Action.Pile -> FreePlay.validate(s, a)
            // Only free play has a score pad: a game keeps its own scoresheet in the same vars.
            is Action.Score, is Action.Counter -> if (s.game != Freestyle.id) GameRules.notInThisGame else ScorePad.validate(s, a)
            is Action.Undo -> Undo.check(s, a.by) ?: needsTimeline
            is Action.Choose -> null // the game checks its own choices
        }
    }

    /** Whether a card arriving in [zone] lies face up, unless the action says otherwise. */
    private fun defaultUp(zone: Zone) = zone.vars["land"]?.let { it == "up" } ?: (zone.kind == ZoneKind.TABLE || zone.kind == ZoneKind.DISCARD)

    private fun perform(s: GameState, a: Action): Pair<GameState, Summary> = when (a) {
        is Action.Draw -> {
            val from = s.zone(a.from)!!
            val to = s.zone(a.to)!!
            val taken = from.cards.takeLast(a.count).reversed() // top card first, as if drawn one by one
            val up = a.up ?: defaultUp(to)
            val next = s.withZone(from.copy(cards = from.cards.dropLast(a.count)))
                .let { it.withZone(it.zone(a.to)!!.let { z -> z.copy(cards = z.cards + taken.map { c -> Placed(c.id, up) }) }) }
            next to Summary("draw", a.by, a.from, a.to, taken.map { it.id })
        }
        is Action.Move -> {
            var next = s
            val fromZones = a.cards.map { s.zoneOf(it)!!.id }.distinct()
            for (zid in fromZones) next = next.withZone(next.zone(zid)!!.let { z -> z.copy(cards = z.cards.filterNot { it.id in a.cards }) })
            val to = next.zone(a.to)!!
            val up = a.up ?: defaultUp(to)
            val moving = a.cards.map { Placed(it, up) }
            val at = (a.index ?: to.cards.size).coerceIn(0, to.cards.size)
            next = next.withZone(to.copy(cards = to.cards.take(at) + moving + to.cards.drop(at)))
            next to Summary("move", a.by, fromZones.singleOrNull(), a.to, a.cards)
        }
        is Action.Flip -> {
            var next = s
            for (id in a.cards) {
                val z = next.zoneOf(id)!!
                next = next.withZone(z.copy(cards = z.cards.map { if (it.id == id) it.copy(up = !it.up) else it }))
            }
            next to Summary("flip", a.by, cards = a.cards)
        }
        is Action.Shuffle -> {
            val rng = SeededRandom(s.rng)
            val z = s.zone(a.zone)!!
            val shuffled = z.cards.shuffledWith(rng)
            s.withZone(z.copy(cards = shuffled)).copy(rng = rng.state) to Summary("shuffle", a.by, a.zone, a.zone, count = z.cards.size)
        }
        is Action.Sort -> {
            val z = s.zone(a.zone)!!
            val key = sortKey(s, a.mode, a.aceHigh)
            val sorted = z.cards.sortedBy(key)
            s.withZone(z.copy(cards = sorted)) to Summary("sort", a.by, a.zone, a.zone, count = z.cards.size)
        }
        is Action.Reorder -> {
            val z = s.zone(a.zone)!!
            val byId = z.cards.associateBy { it.id }
            s.withZone(z.copy(cards = a.order.map { byId.getValue(it) })) to Summary("reorder", a.by, a.zone, a.zone, count = z.cards.size)
        }
        is Action.Deal -> {
            var next = s
            val dealt = mutableListOf<Int>()
            repeat(a.count) {
                for (target in a.to) {
                    val from = next.zone(a.from)!!
                    val top = from.cards.last()
                    val to = next.zone(target)!!
                    next = next.withZone(from.copy(cards = from.cards.dropLast(1)))
                        .let { it.withZone(to.copy(cards = to.cards + Placed(top.id, a.up(to)))) }
                    dealt += top.id
                }
            }
            next to Summary("deal", a.by, a.from, null, dealt)
        }
        is Action.Gather -> {
            val rng = SeededRandom(s.rng)
            val all = s.zones.flatMap { z -> z.cards.map { it.id } }
            val pile = all.sorted().shuffledWith(rng).map { Placed(it, false) }
            val next = s.copy(zones = s.zones.map { if (it.id == a.into) it.copy(cards = pile) else it.copy(cards = emptyList()) }, rng = rng.state)
            next to Summary("gather", a.by, null, a.into, count = all.size)
        }
        is Action.Join -> {
            val hand = Zone(GameState.handId(a.player.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = a.player.id)
            s.copy(players = s.players + a.player, zones = s.zones + hand) to Summary("join", a.by, to = hand.id)
        }
        is Action.Rename ->
            s.copy(players = s.players.map { if (it.id == a.player) it.copy(name = a.name, emoji = a.emoji, color = if (a.color > 0) a.color else it.color) else it }) to Summary("rename", a.by)
        is Action.Leave -> {
            val hand = s.handOf(a.player)
            var next = s.copy(players = s.players.filterNot { it.id == a.player })
            if (hand != null) {
                val discard = next.zone(GameState.DISCARD)
                next = next.copy(zones = next.zones.filterNot { it.id == hand.id })
                if (discard != null) next = next.withZone(discard.copy(cards = discard.cards + hand.cards.map { it.copy(up = false) }))
            }
            next to Summary("leave", a.by, from = hand?.id, to = GameState.DISCARD, count = hand?.cards?.size ?: 0)
        }
        is Action.Pile -> FreePlay.perform(s, a)
        is Action.Score, is Action.Counter -> ScorePad.perform(s, a)
        is Action.Undo -> error("handled by Timeline")
        is Action.Choose -> error("handled by the game")
    }

    private fun Action.Deal.up(to: Zone) = defaultUp(to)

    private val suitOrder = listOf(Suit.SPADES, Suit.HEARTS, Suit.CLUBS, Suit.DIAMONDS, Suit.STARS)

    private fun sortKey(s: GameState, mode: SortMode, aceHigh: Boolean): (Placed) -> Int = { p ->
        val c = s.cards.getValue(p.id)
        if (c.rank == Rank.JOKER) 10_000 + (if (c.red) 1 else 0)
        else if (c.rank == Rank.SPECIAL) 20_000 + Decks.order(c)
        else {
            // A tarot knight goes between the jack and the queen.
            val r = if (aceHigh && c.rank == Rank.ACE) 28 else if (c.rank == Rank.KNIGHT) 23 else c.rank.value * 2
            val su = suitOrder.indexOf(c.suit)
            when (mode) {
                SortMode.SUIT -> su * 100 + r
                SortMode.RANK -> r * 10 + su
            }
        }
    }
}
