// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** FreeCell and Spider. */
class PatienceTest {
    private fun GameState.okay(a: Action): GameState = when (val o = Engine.apply(this, a)) {
        is Outcome.Applied -> o.state
        is Outcome.Rejected -> error("rejected ${o.reason.code}: ${o.reason.message} for $a")
    }
    private fun GameState.refused(a: Action) = assertIs<Outcome.Rejected>(Engine.apply(this, a)).reason
    private val ann = listOf(Player("a", "Ann"))
    private fun GameState.allCards() = zones.flatMap { z -> z.cards.map { it.id } }

    /** Replaces columns with the given cards (by id), all face up; everything else goes to the free cells' first zone's... */
    private fun columns(s: GameState, cols: Map<String, List<Int>>): GameState =
        cols.entries.fold(s) { acc, (c, ids) -> acc.withZone(acc.zone(c)!!.copy(cards = ids.map { Placed(it, true) })) }

    /** The web client plays solitaires from what the view says: layout, piles, what can be lifted, where taps go. */
    @Test fun viewsDescribeTheSolitaire() {
        for (g in listOf(Klondike, FreeCell, Spider)) {
            val s = g.setup(4, ann)
            val v = Views.of(s, "a").game!!.vars
            assertEquals("solitaire", v["layout"])
            assertEquals(g.columns.joinToString(","), v["columns"])
            assertEquals(g.across.toString(), v["across"])
            val lift = v["lift"]!!.split(",").filter { it.isNotEmpty() }.map { it.toInt() }
            assertTrue(lift.isNotEmpty() && lift.all { g.canLift(s, it) }, g.id)
            for (kv in v["auto"]!!.split(",").filter { it.isNotEmpty() }) {
                val (id, to) = kv.split(":")
                assertEquals(g.autoTarget(s, id.toInt())!!.to, to)
                assertTrue(Engine.apply(s, Action.Move("a", g.runFrom(s, id.toInt()), to)) is Outcome.Applied, "$kv in ${g.id}")
            }
            g.stockTap(s, "a")?.let { assertEquals(it, Wire.json.decodeFromString(Action.serializer(), v["stock"]!!)) }
            assertEquals(null, Views.of(s, null).game!!.vars["lift"], "watchers get the layout only")
        }
    }

    /** A tap never sends a card from one column to another and the next tap straight back (Spider did). */
    @Test fun tapsDontBounceBetweenColumns() {
        for (g in listOf<Solitaire>(Klondike, FreeCell, Spider)) for (seed in 1L..40L) {
            var s = g.setup(seed, ann)
            val r = SeededRandom(seed)
            for (step in 0 until 150) {
                if (s.over) break
                val taps = s.allCards().filter { g.canLift(s, it) }.mapNotNull { id -> g.autoTarget(s, id)?.let { id to it } }
                if (taps.isEmpty()) {
                    val next = g.stockTap(s, "a")?.let { Engine.apply(s, it) as? Outcome.Applied } ?: break
                    s = next.state
                    continue
                }
                val (id, move) = taps[r.nextInt(taps.size)]
                val from = s.zoneOf(id)!!.id
                s = s.okay(move)
                // Going back can be fine (the move turned up a better card to sit on), but then it stays.
                val back = g.autoTarget(s, id)
                if (from in g.columns && move.to in g.columns && back?.to == from) {
                    val again = g.autoTarget(s.okay(back), id)
                    assertTrue(again?.to != move.to, "${g.id} seed $seed: card $id bounced $from -> ${move.to} -> $from -> ${move.to}")
                }
            }
        }
    }

    @Test fun freeCellDealsEverythingFaceUp() {
        val s = FreeCell.setup(4, ann)
        assertEquals(52, s.allCards().distinct().size)
        assertEquals(listOf(7, 7, 7, 7, 6, 6, 6, 6), FreeCell.columns.map { s.zone(it)!!.cards.size })
        assertTrue(FreeCell.columns.all { c -> s.zone(c)!!.cards.all { it.up } })
    }

    @Test fun freeCellRunsAreLimitedByFreeSpace() {
        var s = FreeCell.setup(4, ann)
        val c = s.cards.values
        fun card(r: Rank, suit: Suit) = c.first { it.rank == r && it.suit == suit }.id
        // A run of four (black 9, red 8, black 7, red 6) and a red 10 to move it onto.
        val run = listOf(card(Rank.NINE, Suit.SPADES), card(Rank.EIGHT, Suit.HEARTS), card(Rank.SEVEN, Suit.CLUBS), card(Rank.SIX, Suit.DIAMONDS))
        val ten = card(Rank.TEN, Suit.HEARTS)
        val rest = s.allCards().filter { it !in run && it != ten }
        // Fill every column, so there are no empty ones; t0 holds the run, t1 the 10.
        val cols = mutableMapOf("t0" to rest.take(2) + run, "t1" to rest.drop(2).take(3) + ten)
        rest.drop(5).chunked(8).let { chunks -> FreeCell.columns.drop(2).forEachIndexed { i, col -> cols[col] = rest.drop(5).filterIndexed { k, _ -> k % 6 == i } } }
        s = columns(s, cols)
        assertEquals(5, FreeCell.capacity(s, "t1"), "four free cells, no empty columns: five cards")
        s = s.okay(Action.Move("a", run, "t1"))
        // Fill three cells: now only two cards can move together.
        val tops = listOf("t2", "t3", "t4").map { s.zone(it)!!.cards.last().id }
        tops.forEachIndexed { i, id -> s = s.okay(Action.Move("a", listOf(id), "c$i")) }
        assertEquals(2, FreeCell.capacity(s, "t0"))
        assertEquals("room", s.refused(Action.Move("a", run.drop(1), "t5")).code.let { if (it == "column") "room" else it })
        assertEquals("cell", s.refused(Action.Move("a", listOf(run.last()), "c0")).code)
    }

    @Test fun freeCellFinishesWhenEverythingCanGoHome() {
        var s = FreeCell.setup(4, ann)
        // Columns of one suit each, king at the bottom: every card can go home in order.
        val bySuit = Suit.entries.map { suit -> s.cards.values.filter { it.suit == suit }.sortedByDescending { it.rank.value }.map { it.id } }
        s = columns(s, FreeCell.columns.associateWith { emptyList<Int>() } + bySuit.mapIndexed { i, ids -> "t$i" to ids }.toMap())
        val finish = FreeCell.options(s, "a").single()
        s = s.okay(finish.action)
        assertTrue(s.over); assertEquals(listOf("a"), s.winners); assertEquals(52, s.scores["a"])
    }

    @Test fun spiderDealsAndClearsAFullRun() {
        var s = Spider.setup(9, ann)
        assertEquals(104, s.allCards().distinct().size)
        assertEquals(50, s.zone(GameState.DECK)!!.cards.size)
        assertEquals(54, Spider.columns.sumOf { s.zone(it)!!.cards.size })
        s = s.okay(Action.Choose("a", "deal"))
        assertEquals(40, s.zone(GameState.DECK)!!.cards.size)
        assertTrue(Spider.columns.all { s.zone(it)!!.cards.last().up })
        // Build K..2 in t0 and the ace on t1; moving the ace on completes the run, which clears away.
        val spades = s.cards.values.groupBy { it.rank }
        val run = Rank.standard.sortedByDescending { it.value }.map { spades.getValue(it).first().id }
        val others = s.allCards().filter { it !in run }
        s = s.copy(zones = s.zones.map { z ->
            when (z.id) {
                "t0" -> z.copy(cards = listOf(Placed(others[0], false)) + run.dropLast(1).map { Placed(it, true) })
                "t1" -> z.copy(cards = listOf(Placed(others[1], true), Placed(run.last(), true)))
                GameState.DECK -> z.copy(cards = others.drop(2).take(40).map { Placed(it, false) })
                in Spider.columns -> z.copy(cards = others.drop(42).filterIndexed { k, _ -> k % 8 == Spider.columns.indexOf(z.id) - 2 }.map { Placed(it, true) })
                else -> z
            }
        })
        assertEquals(104, s.allCards().distinct().size)
        s = s.okay(Action.Move("a", listOf(run.last()), "t0"))
        assertEquals(13, s.zone("f0")!!.cards.size, "the run cleared away")
        assertEquals(listOf(others[0]), s.zone("t0")!!.cards.map { it.id })
        assertTrue(s.zone("t0")!!.cards.single().up, "and the card under it turned over")
        assertEquals(1, s.scores["a"])
    }

    @Test fun spiderWontDealOverAnEmptyColumnAndOnlyMovesOneSuitRuns() {
        var s = Spider.setup(9, ann)
        val t0 = s.zone("t0")!!
        s = s.withZone(t0.copy(cards = emptyList())).withZone(s.zone(GameState.DISCARD)?.let { it } ?: s.zone("f0")!!.copy(cards = t0.cards))
        assertEquals("gap", s.refused(Action.Choose("a", "deal")).code)
        assertTrue(Spider.inOrder(listOf(Card(1, Rank.SEVEN, Suit.SPADES), Card(2, Rank.SIX, Suit.SPADES))))
        assertTrue(!Spider.inOrder(listOf(Card(1, Rank.SEVEN, Suit.SPADES), Card(2, Rank.SIX, Suit.HEARTS))))
    }

    @Test fun hintsAlwaysSuggestALegalMove() {
        for (game in listOf<Solitaire>(Klondike, FreeCell, Spider)) repeat(5) { seed ->
            var s = game.setup(seed.toLong(), ann)
            var steps = 0
            while (!s.over && steps++ < 400) {
                val h = assertNotNull(game.hint(s, "a"), "${game.name} seed $seed: a hint")
                val move = h.cards.firstOrNull()?.let { game.autoTarget(s, it) }
                val next = move ?: game.options(s, "a").firstOrNull { it.enabled }?.action ?: game.stockTap(s, "a") ?: break
                s = when (val o = Engine.apply(s, next)) { is Outcome.Applied -> o.state; is Outcome.Rejected -> break }
                assertEquals(if (game === Spider) 104 else 52, s.allCards().distinct().size)
            }
        }
    }
}
