// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * Free play's Undo: anyone at the table may take it back one step, and everyone is told who did and what.
 * The steps are kept by a [Timeline] on the host, not in the state.
 */
object Undo {
    /** How many steps back the host keeps. */
    const val KEEP = 20

    val nothing = Reason("nothing_to_undo", "There's nothing to undo.")
    val notHere = Reason("no_undo", "Undo is only in free play.")

    /** Why [by] can't undo at this table, or null. */
    fun check(s: GameState, by: String): Reason? = when {
        s.game != Freestyle.id -> notHere
        s.players.none { it.id == by } -> Reasons.noPlayer
        else -> null
    }

    /** Seating and renaming change who is at the table: they are never undone, and nothing before them is. */
    fun breaks(a: Action) = a is Action.Join || a is Action.Leave || a is Action.Rename
}

/**
 * A table and its last [keep] steps, so [Action.Undo] can go back: the host's way of applying actions, and the way a
 * save replays. Undo puts back the state before the last step (with a new sequence number, so clients take it).
 */
class Timeline(start: GameState, private val keep: Int = Undo.KEEP) {
    var state: GameState = start
        private set
    private val past = ArrayDeque<Pair<GameState, Summary>>()

    /** Starts again from [s] with nothing to undo (a new game, a loaded save, a handover). */
    fun reset(s: GameState) { state = s; past.clear() }

    /** Steps that can be taken back now. */
    val steps: Int get() = past.size

    fun apply(a: Action, rules: Rules = Games.byId(state.game)): Outcome {
        if (a is Action.Undo) {
            Undo.check(state, a.by)?.let { return Outcome.Rejected(it) }
            val (before, done) = past.removeLastOrNull() ?: return Outcome.Rejected(Undo.nothing)
            state = before.copy(seq = state.seq + 1)
            return Outcome.Applied(state, Summary("undo", a.by, count = done.count, undid = done.type))
        }
        val o = Engine.apply(state, a, rules)
        if (o is Outcome.Applied) {
            if (Undo.breaks(a)) past.clear() else {
                past.addLast(state to o.summary)
                while (past.size > keep) past.removeFirst()
            }
            state = o.state
        }
        return o
    }
}

/** Free play's score pad (vars "sheet:<player>", a box per round, comma separated) and counters (vars "count:<player>"). */
object ScorePad {
    const val MAX_ROUNDS = 99
    const val MAX = 999_999
    val badRound = Reason("bad_round", "There's no such round on the score pad.")
    val tooBig = Reason("too_big", "That number is too big for the score pad.")
    val nothingToAdd = Reason("nothing_to_do", "There's nothing to add.")

    fun sheetKey(p: String) = "sheet:$p"
    fun countKey(p: String) = "count:$p"

    /** [p]'s boxes, one per round; an empty string is a box left blank. */
    fun boxes(vars: Map<String, String>, p: String): List<String> = vars[sheetKey(p)]?.takeIf { it.isNotEmpty() }?.split(",") ?: emptyList()

    /** How many rounds the pad has (the longest column). */
    fun rounds(s: GameState, vars: Map<String, String> = s.vars) = s.players.maxOfOrNull { boxes(vars, it.id).size } ?: 0

    /** [p]'s total: the sum of their boxes. */
    fun total(vars: Map<String, String>, p: String) = boxes(vars, p).sumOf { it.toIntOrNull() ?: 0 }

    fun counter(vars: Map<String, String>, p: String) = vars[countKey(p)]?.toIntOrNull()

    /** The table's facts free play sends every client (Views): the pad and the counters. */
    fun shared(vars: Map<String, String>) = vars.filterKeys { it.startsWith("sheet:") || it.startsWith("count:") }

    fun validate(s: GameState, a: Action): Reason? = when (a) {
        is Action.Score -> when {
            a.clear -> null
            a.player == null || s.players.none { it.id == a.player } -> Reasons.noPlayer
            a.round < 0 || a.round >= MAX_ROUNDS || a.round > rounds(s) -> badRound
            a.value != null && (a.value > MAX || a.value < -MAX) -> tooBig
            else -> null
        }
        is Action.Counter -> when {
            a.clear -> null
            a.player == null || s.players.none { it.id == a.player } -> Reasons.noPlayer
            ((counter(s.vars, a.player) ?: 0).toLong() + a.add).let { it > MAX || it < -MAX } -> tooBig
            a.add == 0 -> nothingToAdd
            else -> null
        }
        else -> null
    }

    fun perform(s: GameState, a: Action): Pair<GameState, Summary> = when (a) {
        is Action.Score -> {
            val next = if (a.clear) s.copy(vars = s.vars.filterKeys { !it.startsWith("sheet:") }) else {
                val p = a.player!!
                val list = boxes(s.vars, p).toMutableList()
                while (list.size <= a.round) list += ""
                list[a.round] = a.value?.toString() ?: ""
                while (list.isNotEmpty() && list.last().isEmpty()) list.removeAt(list.lastIndex)
                s.withVar(sheetKey(p), list.joinToString(",").ifEmpty { null })
            }
            next to Summary("score", a.by, count = 0)
        }
        is Action.Counter -> {
            val next = if (a.clear) s.copy(vars = s.vars.filterKeys { !it.startsWith("count:") }) else {
                val v = (counter(s.vars, a.player!!) ?: 0) + a.add
                s.withVar(countKey(a.player), v.toString())
            }
            next to Summary("counter", a.by, count = 0)
        }
        else -> error("not a score pad action")
    }
}
