// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.pack.Pack
import io.github.amruthwo.justcards.core.pack.PackBeatingGame
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackSevensGame
import io.github.amruthwo.justcards.core.pack.PackWriter
import io.github.amruthwo.justcards.core.pack.Packs
import io.github.amruthwo.justcards.core.pack.Sevens
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The beating (Palace) and sevens (Fan Tan) templates: rules, computer players, options and refusals. */
class BeatingSevensTest {
    @AfterTest fun reset() = Packs.clear()

    private fun seats(n: Int) = (1..n).map { Player("p$it", "P$it") }

    // ------------------------------------------------------------------ Palace

    @Test fun palaceDealsTableCardsAndSwaps() {
        val g = palace(PALACE)
        val s = g.setup(3, seats(4))
        for (p in s.players) {
            assertEquals(3, g.downs(s, p.id).size); assertTrue(g.downs(s, p.id).none { it.up })
            assertEquals(3, g.ups(s, p.id).size); assertTrue(g.ups(s, p.id).all { it.up })
            assertEquals(3, g.hand(s, p.id).size)
        }
        assertEquals(52 - 36, s.zone(GameState.DECK)!!.cards.size)
        assertEquals("swap", s.vars[PackBeatingGame.PHASE]); assertNull(s.turn)
        // A hand card onto a face-up card swaps them.
        val h = g.hand(s, "p1")[0].id
        val u = g.ups(s, "p1")[1].id
        var t = apply(g, s, Action.Move("p1", listOf(h), PackBeatingGame.upId("p1"), 1))
        assertEquals(h, g.ups(t, "p1")[1].id); assertTrue(g.ups(t, "p1").all { it.up })
        assertTrue(g.hand(t, "p1").any { it.id == u }); assertEquals(3, g.hand(t, "p1").size)
        assertNotNull(g.check(t, Action.Move("p1", listOf(g.hand(t, "p1")[0].id), PackBeatingGame.upId("p1"))), "a swap needs its target")
        // Play starts once everyone is ready, with the lowest plain card's holder.
        for (p in t.players) t = apply(g, t, Action.Choose(p.id, "ready"))
        assertEquals("play", t.vars[PackBeatingGame.PHASE])
        val low = t.players.flatMap { p -> g.hand(t, p.id).map { p.id to t.card(it.id) } }.filter { g.special(it.second) == null }.minBy { g.value(it.second) * 10 + listOf(Suit.CLUBS, Suit.DIAMONDS, Suit.HEARTS, Suit.SPADES).indexOf(it.second.suit) }
        assertEquals(low.first, t.turn)
    }

    @Test fun palaceSpecialCardsAndBlindPlay() {
        val g = palace(PALACE)
        var s = ready(g, g.setup(5, seats(3)))
        val p = s.turn!!
        // Stack the table: the pile holds a 9; p holds a 10, two 4s and a 2.
        fun card(r: Rank, su: Suit) = s.cards.values.first { it.rank == r && it.suit == su }.id
        s = arrange(s, p, hand = listOf(card(Rank.TEN, Suit.HEARTS), card(Rank.FOUR, Suit.CLUBS), card(Rank.FOUR, Suit.SPADES), card(Rank.TWO, Suit.HEARTS)), pile = listOf(card(Rank.NINE, Suit.CLUBS)))
        assertEquals("low", g.check(s, Action.Move(p, listOf(card(Rank.FOUR, Suit.CLUBS)), GameState.DISCARD))?.code)
        // A 10 burns the pile and p plays again.
        var t = apply(g, s, Action.Move(p, listOf(card(Rank.TEN, Suit.HEARTS)), GameState.DISCARD))
        assertEquals(0, t.zone(GameState.DISCARD)!!.cards.size); assertEquals(s.zone(PackBeatingGame.BURNED)!!.cards.size + 2, t.zone(PackBeatingGame.BURNED)!!.cards.size); assertEquals(p, t.turn)
        // Two 4s together; then the next player may play anything on a 2.
        t = apply(g, t, Action.Move(p, listOf(card(Rank.FOUR, Suit.CLUBS), card(Rank.FOUR, Suit.SPADES)), GameState.DISCARD))
        assertTrue(t.turn != p)
        assertEquals("same", g.check(arrange(t, t.turn!!, hand = listOf(card(Rank.FIVE, Suit.CLUBS), card(Rank.SIX, Suit.CLUBS))), Action.Move(t.turn!!, listOf(card(Rank.FIVE, Suit.CLUBS), card(Rank.SIX, Suit.CLUBS)), GameState.DISCARD))?.code)
        // Four of a kind in a row burns.
        val q = t.turn!!
        var u = arrange(t, q, hand = listOf(card(Rank.FOUR, Suit.HEARTS), card(Rank.FOUR, Suit.DIAMONDS), card(Rank.KING, Suit.CLUBS)))
        u = apply(g, u, Action.Move(q, listOf(card(Rank.FOUR, Suit.HEARTS), card(Rank.FOUR, Suit.DIAMONDS)), GameState.DISCARD))
        assertEquals(0, u.zone(GameState.DISCARD)!!.cards.size); assertEquals(q, u.turn)
        // A reset: anything goes on a 2.
        var v = arrange(u, q, hand = listOf(card(Rank.TWO, Suit.HEARTS)), pile = listOf(card(Rank.ACE, Suit.CLUBS)))
        v = apply(g, v, Action.Move(q, listOf(card(Rank.TWO, Suit.HEARTS)), GameState.DISCARD))
        val r = v.turn!!
        v = arrange(v, r, hand = listOf(card(Rank.THREE, Suit.CLUBS)))
        assertNull(g.check(v, Action.Move(r, listOf(card(Rank.THREE, Suit.CLUBS)), GameState.DISCARD)))
        // Blind: hand and deck empty, face-up gone; a face-down card that doesn't go takes the pile with it.
        var w = arrange(v, r, hand = emptyList(), pile = listOf(card(Rank.KING, Suit.HEARTS)), deck = emptyList(), up = emptyList(), down = listOf(card(Rank.FIVE, Suit.HEARTS), card(Rank.SIX, Suit.HEARTS)))
        assertEquals(PackBeatingGame.downId(r), g.source(w, r))
        val opts = g.options(w, r)
        assertTrue(opts.any { it.label == "Turn card 1" })
        w = apply(g, w, Action.Move(r, to = GameState.DISCARD, from = PackBeatingGame.downId(r), at = listOf(0)))
        assertEquals(2, g.hand(w, r).size, "picked up the king and the five")
        assertEquals(1, g.downs(w, r).size)
        assertTrue(w.turn != r)
    }

    @Test fun palaceLastOneHoldingCardsLoses() {
        val g = palace(PALACE)
        var s = ready(g, g.setup(9, seats(3)))
        val (a, b, c) = s.players.map { it.id }
        fun card(r: Rank, su: Suit) = s.cards.values.first { it.rank == r && it.suit == su }.id
        // a's last card; b and c still hold cards.
        s = arrange(s, a, hand = listOf(card(Rank.ACE, Suit.SPADES)), deck = emptyList(), up = emptyList(), down = emptyList(), pile = emptyList()).copy(turn = a)
        s = apply(g, s, Action.Move(a, listOf(card(Rank.ACE, Suit.SPADES)), GameState.DISCARD))
        assertEquals(listOf(a), g.outs(s)); assertEquals("out 1st", g.badges(s)[a]); assertTrue(!s.over)
        assertTrue(s.turn != a)
        val nb = s.turn!!
        val other = if (nb == b) c else b
        s = arrange(s, nb, hand = listOf(card(Rank.TEN, Suit.CLUBS)), up = emptyList(), down = emptyList())
        s = apply(g, s, Action.Move(nb, listOf(card(Rank.TEN, Suit.CLUBS)), GameState.DISCARD))
        assertTrue(s.over)
        assertEquals(setOf(a, nb), s.winners.toSet())
        assertEquals("loses", g.badges(s)[other])
        assertTrue("last one holding cards" in g.status(s, other))
    }

    /** Computer players finish game after game; every card stays somewhere; every option offered is accepted. */
    @Test fun palaceBotsPlayToTheEnd() {
        val g = palace(PALACE)
        for (n in 2..5) for (seed in 1L..40L) {
            var s = g.setup(seed, seats(n))
            var guard = 0
            val rng = SeededRandom(seed)
            while (!s.over && guard++ < 3000) {
                val bots = s.players.mapNotNull { g.bot(s, it.id) }
                val a = bots.firstOrNull() ?: error("nobody can move: seed $seed, $n players")
                // Now and then, an offered option instead of the bot's move.
                val opts = s.players.flatMap { p -> g.options(s, p.id).filter { it.enabled }.map { it to p.id } }
                val pick = if (opts.isNotEmpty() && rng.nextInt(4) == 0) opts[rng.nextInt(opts.size)].first.let { o -> o.actionFor(o.cards.take(1)) } else a
                s = apply(g, s, pick)
                assertEquals(52, s.zones.sumOf { it.cards.size }, "cards lost: seed $seed")
                assertNotNull(g.status(s, "p1"))
            }
            assertTrue(s.over, "unfinished after $guard moves: seed $seed, $n players")
            assertEquals(n - 1, s.winners.size, "one loser: seed $seed")
        }
    }

    @Test fun palaceFirstOutWins() {
        val g = palace(PALACE.replace("last-loses", "first-wins"))
        var s = g.setup(4, seats(3))
        var guard = 0
        while (!s.over && guard++ < 3000) s = apply(g, s, s.players.firstNotNullOf { g.bot(s, it.id) })
        assertTrue(s.over); assertEquals(1, s.winners.size)
    }

    // ------------------------------------------------------------------ Fan Tan

    @Test fun fanTanStartsWithTheSevenOfDiamonds() {
        val g = fanTan(FAN_TAN)
        val s = g.setup(2, seats(4))
        assertEquals(listOf(13, 13, 13, 13), s.players.map { g.hand(s, it.id).size })
        val seven = s.cards.values.first { it.rank == Rank.SEVEN && it.suit == Suit.DIAMONDS }
        assertEquals(s.zoneOf(seven.id)!!.owner, s.turn)
        val p = s.turn!!
        val other = g.hand(s, p).firstOrNull { it.id != seven.id && it.rank == Rank.SEVEN }
        if (other != null) assertEquals("lead", g.check(s, Action.Move(p, listOf(other.id), Sevens.rowId(other.suit!!)))?.code)
        assertEquals("can_play", g.check(s, Action.Choose(p, "pass"))?.code)
        // Dropped anywhere in the middle, it goes to its own row.
        val t = apply(g, s, Action.Move(p, listOf(seven.id), GameState.TABLE))
        assertEquals(listOf(seven.id), t.zone(Sevens.rowId(Suit.DIAMONDS))!!.cards.map { it.id })
        assertEquals(t.nextPlayer(p), t.turn)
        assertEquals(listOf(20, 20, 20, 20), t.players.map { t.scores[it.id] })
    }

    @Test fun fanTanRowsGrowAtTheEnds() {
        val g = fanTan(FAN_TAN)
        var s = g.setup(6, seats(3))
        val ids = s.cards.values.associateBy { it.toString() }
        s = arrangeRows(s, mapOf(Suit.HEARTS to listOf("6H", "7H", "8H")))
        val p = s.turn!!
        s = s.withZone(s.handOf(p)!!.copy(cards = listOf("5H", "9H", "10H", "7S").map { Placed(ids.getValue(it).id, false) }))
        assertTrue(g.fits(s, ids.getValue("5H"))); assertTrue(g.fits(s, ids.getValue("9H"))); assertTrue(!g.fits(s, ids.getValue("10H"))); assertTrue(g.fits(s, ids.getValue("7S")))
        val t = apply(g, s, Action.Move(p, listOf(ids.getValue("5H").id), "row:H"))
        assertEquals(listOf("5H", "6H", "7H", "8H"), t.zone("row:H")!!.cards.map { t.card(it.id).toString() })
        assertEquals("no_fit", g.check(s, Action.Move(p, listOf(ids.getValue("10H").id), "row:H"))?.code)
    }

    @Test fun fanTanPassingPaysThePotAndTheWinnerCollects() {
        val g = fanTan(FAN_TAN)
        var s = g.setup(11, seats(3))
        val ids = s.cards.values.associateBy { it.toString() }
        s = arrangeRows(s, mapOf(Suit.DIAMONDS to listOf("7D")))
        val (a, b, c) = s.players.map { it.id }
        fun give(st: GameState, p: String, cards: List<String>) = st.withZone(st.handOf(p)!!.copy(cards = cards.map { Placed(ids.getValue(it).id, false) }))
        s = give(give(give(s, a, listOf("2C")), b, listOf("8D")), c, listOf("KS", "QS", "JS")).copy(turn = a)
        s = apply(g, s, Action.Choose(a, "pass"))
        assertEquals(19, s.scores[a]); assertEquals("1", s.vars[PackSevensGame.POT])
        s = apply(g, s, Action.Move(b, listOf(ids.getValue("8D").id), "row:D"))
        // b went out: the pot (1) plus a chip a card from a (1) and c (3).
        assertEquals(25, s.scores[b]); assertEquals(18, s.scores[a]); assertEquals(17, s.scores[c])
        assertEquals("scored", s.vars[PackSevensGame.PHASE])
        assertEquals(60, s.scores.values.sum())
        s = apply(g, s, Action.Choose(c, "next"))
        assertEquals("play", s.vars[PackSevensGame.PHASE]); assertEquals(52, s.zones.sumOf { it.cards.size })
    }

    @Test fun fanTanBotsPlayToTheEnd() {
        for (parts in listOf(FAN_TAN, """{"start":{"first":"any"},"pass":{"when":"any","chips":0},"score":{"kind":"cards-left","rounds":3}}""")) {
            val g = fanTan(parts)
            for (n in 3..8) for (seed in 1L..10L) {
                var s = g.setup(seed, seats(n))
                var guard = 0
                while (!s.over && guard++ < 20000) {
                    val a = if (s.vars[PackSevensGame.PHASE] == "scored") Action.Choose("p1", "next") else s.players.firstNotNullOfOrNull { g.bot(s, it.id) } ?: error("stuck: seed $seed")
                    s = apply(g, s, a)
                    if (g.parts.score.kind == "chips") assertEquals(20 * n, s.scores.values.sum() + (s.vars[PackSevensGame.POT]?.toIntOrNull() ?: 0), "chips: seed $seed")
                    if (s.vars[PackSevensGame.PHASE] == "play") assertEquals(52, s.zones.sumOf { it.cards.size })
                    for (o in s.turn?.let { g.options(s, it) }.orEmpty().filter { it.enabled && it.action is Action.Move }) assertNull(g.check(s, o.action), "offered $o")
                }
                assertTrue(s.over, "unfinished: seed $seed, $n players, $parts")
            }
        }
    }

    // ------------------------------------------------------------------ Sevens with a trump suit (sevens@2)

    @Test fun trumpSuitLeadsTheWay() {
        val g = sevens(SEVENS)
        var s = g.setup(2, seats(4))
        val ids = s.cards.values.associateBy { it.toString() }
        val lead = ids.getValue("7C")
        val p = s.turn!!
        assertEquals(s.zoneOf(lead.id)!!.owner, p); assertEquals(lead.id.toString(), s.vars[PackSevensGame.LEAD])
        // Clubs from 6 to 9; diamonds from 7 to 8.
        s = arrangeRows(s, mapOf(Suit.CLUBS to listOf("6C", "7C", "8C", "9C"), Suit.DIAMONDS to listOf("7D", "8D")))
        s = s.withZone(s.handOf(p)!!.copy(cards = listOf("9D", "10C", "6D", "7H", "5C").map { Placed(ids.getValue(it).id, false) }))
        for (c in listOf("9D", "10C", "6D", "7H", "5C")) assertTrue(g.fits(s, ids.getValue(c)), c)
        s = apply(g, s, Action.Move(p, listOf(ids.getValue("9D").id), "row:D")).copy(turn = p)
        // The 10 of diamonds is next in its row but waits for the 10 of clubs; the same downward for the 5.
        s = s.withZone(s.handOf(p)!!.copy(cards = listOf("10D", "6D", "5D", "10C").map { Placed(ids.getValue(it).id, false) }))
        val held = g.check(s, Action.Move(p, listOf(ids.getValue("10D").id), "row:D"))
        assertEquals("no_fit", held?.code); assertTrue("waits for the 10 of clubs" in held!!.message, held.message)
        s = apply(g, s, Action.Move(p, listOf(ids.getValue("6D").id), "row:D")).copy(turn = p)
        assertTrue(!g.fits(s, ids.getValue("5D")))
        s = apply(g, s, Action.Move(p, listOf(ids.getValue("10C").id), "row:C")).copy(turn = p)
        assertTrue(g.fits(s, ids.getValue("10D"))); assertTrue(!g.fits(s, ids.getValue("5D")))
    }

    @Test fun cardsLeftCostTheirValue() {
        val g = sevens(SEVENS)
        var s = g.setup(2, seats(3))
        val ids = s.cards.values.associateBy { it.toString() }
        val p = s.turn!!
        s = arrangeRows(s, mapOf(Suit.CLUBS to listOf("6C", "7C")))
        val others = s.players.map { it.id }.filter { it != p }
        fun give(who: String, cards: String) { s = s.withZone(s.handOf(who)!!.copy(cards = cards.split(" ").map { Placed(ids.getValue(it).id, false) })) }
        give(p, "8C"); give(others[0], "AS 2H 7D"); give(others[1], "10D JS QH KC 9S")
        s = apply(g, s, Action.Move(p, listOf(ids.getValue("8C").id), "row:C"))
        assertEquals(mapOf(p to 0, others[0] to 10, others[1] to 49), s.scores)
        assertEquals("scored", s.vars[PackSevensGame.PHASE])
        assertTrue(Sevens.guide(g.parts).any { "J, Q and K are 10 each" in it.text }, Sevens.guide(g.parts).last().text)
        // Without values, every card costs a point, as before.
        assertEquals(1, Sevens.cost(sevens("""{"trump":"C","score":{"kind":"cards-left","goal":25}}""").parts.score, ids.getValue("KC")))
    }

    @Test fun trumpBotsPlayToTheEnd() {
        val g = sevens(SEVENS)
        for (n in 3..8) for (seed in 1L..20L) {
            var s = g.setup(seed, seats(n))
            var guard = 0
            while (!s.over && guard++ < 20000) {
                val a = if (s.vars[PackSevensGame.PHASE] == "scored") Action.Choose("p1", "next") else s.players.firstNotNullOfOrNull { g.bot(s, it.id) } ?: error("stuck: seed $seed")
                // Someone at the table can always play: the next club is in a hand.
                if (s.vars[PackSevensGame.PHASE] == "play") assertTrue(s.players.any { g.playable(s, it.id).isNotEmpty() }, "blocked: seed $seed")
                s = apply(g, s, a)
                fun row(x: Suit) = s.zone(Sevens.rowId(x))!!.cards.map { s.card(it.id).rank }
                if (s.vars[PackSevensGame.PHASE] == "play") for (x in Suit.entries) assertTrue(row(Suit.CLUBS).containsAll(row(x)), "$x got ahead: seed $seed")
            }
            assertTrue(s.over, "unfinished: seed $seed, $n players")
            assertTrue(s.scores.values.max() >= 100); assertEquals(s.scores.values.min(), s.scores[s.winners.first()])
        }
    }

    @Test fun badPartsAreRefused() {
        fun refused(template: String, parts: String, words: String, format: String = "1.5", players: IntRange = 3..5) {
            val r = PackReader.read(entries(rules(template, parts), template, format, players))
            assertIs<PackResult.Bad>(r, "accepted: $parts")
            assertTrue(words in r.reason, "\"${r.reason}\" should say \"$words\"")
        }
        refused("beating@1", "{}", "1.5", format = "1.4")
        refused("beating@1", """{"table":{"down":6}}""", "0 to 5")
        refused("beating@1", """{"hand":{"cards":10}}""", "can't each have")
        refused("beating@1", """{"beat":{"by":"lower"}}""", "equal-or-higher")
        refused("beating@1", """{"cards":[{"cards":{"rank":"11"},"effect":"burn"}]}""", "isn't a rank")
        refused("beating@1", """{"cards":[{"cards":{"rank":"7"},"effect":"skip"}]}""", "effect must be")
        refused("beating@1", """{"end":"most"}""", "last-loses")
        refused("beating@1", "{}", "2 to 8", players = 1..4)
        refused("sevens@1", """{"start":{"rank":"14"}}""", "must be a rank")
        refused("sevens@1", """{"start":{"first":{"suit":"D","rank":"8"}}}""", "starting rank")
        refused("sevens@1", """{"pass":{"when":"never"}}""", "\"stuck\"")
        refused("sevens@1", """{"score":{"kind":"chips","rounds":3}}""", "no goal or rounds")
        refused("sevens@1", """{"score":{"kind":"points"}}""", "\"cards-left\"")
        refused("sevens@1", "{}", "1.5", format = "1.3")
        refused("sevens@1", """{"trump":"C"}""", "sevens@2")
        refused("sevens@2", """{"trump":"C"}""", "1.6")
        refused("sevens@2", """{"trump":"X"}""", "isn't a suit", format = "1.6")
        refused("sevens@2", """{"trump":"C","start":{"first":"any"}}""", "trump suit's card", format = "1.6")
        refused("sevens@2", """{"trump":"C","start":{"first":{"suit":"D","rank":"7"}}}""", "trump suit's card", format = "1.6")
    }

    // ------------------------------------------------------------------ helpers

    private fun ready(g: PackBeatingGame, s0: GameState): GameState {
        var s = s0
        for (p in s.players) s = apply(g, s, Action.Choose(p.id, "ready"))
        return s
    }

    /** Puts cards where a test wants them, taking each from wherever it was; cards displaced go to the burned pile. */
    private fun arrange(s0: GameState, p: String, hand: List<Int>? = null, pile: List<Int>? = null, deck: List<Int>? = null, up: List<Int>? = null, down: List<Int>? = null): GameState {
        var s = s0
        val want = listOfNotNull(hand?.let { GameState.handId(p) to it }, pile?.let { GameState.DISCARD to it }, deck?.let { GameState.DECK to it },
            up?.let { PackBeatingGame.upId(p) to it }, down?.let { PackBeatingGame.downId(p) to it })
        val moving = want.flatMap { it.second }.toSet()
        val displaced = want.flatMap { (z, _) -> s.zone(z)!!.cards.map { it.id } }.filter { it !in moving }
        s = s.copy(zones = s.zones.map { z -> z.copy(cards = z.cards.filter { it.id !in moving && it.id !in displaced || z.id == PackBeatingGame.BURNED && it.id !in moving }) })
        val b = s.zone(PackBeatingGame.BURNED)!!
        s = s.withZone(b.copy(cards = b.cards + displaced.map { Placed(it, false) }))
        for ((z, ids) in want) s = s.withZone(s.zone(z)!!.copy(cards = ids.map { Placed(it, z == GameState.DISCARD || z.startsWith("up:")) }))
        return s
    }

    /** Fan Tan rows as given (card names like "7H"), taking the cards out of the hands. */
    private fun arrangeRows(s0: GameState, rows: Map<Suit, List<String>>): GameState {
        val byName = s0.cards.values.associateBy { it.toString() }
        val ids = rows.values.flatten().map { byName.getValue(it).id }.toSet()
        var s = s0.copy(zones = s0.zones.map { z -> z.copy(cards = z.cards.filter { it.id !in ids }) }).withVar(PackSevensGame.LEAD, null)
        for ((suit, names) in rows) s = s.withZone(s.zone(Sevens.rowId(suit))!!.copy(cards = names.map { Placed(byName.getValue(it).id, true) }))
        return s
    }

    private fun apply(g: Game, s: GameState, a: Action): GameState = when (val r = Engine.apply(s, a, g)) {
        is Outcome.Applied -> r.state
        is Outcome.Rejected -> error("refused $a: ${r.reason}")
    }

    private fun rules(template: String, parts: String) = """{"mode":"rules","template":"$template","decks":[{"deck":"builtin:standard"}],"parts":$parts}"""

    private fun entries(game: String, template: String, format: String = "1.5", players: IntRange = 2..8) =
        PackWriter.entries(JsonObject(PackWriter.manifest("tester.game", "Game", players = players) + mapOf(
            "format" to JsonPrimitive(format),
            "requires" to JsonArray(listOf(JsonPrimitive("rules:$template"))),
        )), mapOf("game.json" to game.encodeToByteArray()))

    private fun load(template: String, parts: String, players: IntRange): Game {
        val p: Pack = when (val r = PackReader.read(entries(rules(template, parts), template, if (template == "sevens@2") "1.6" else "1.5", players))) { is PackResult.Ok -> r.pack; is PackResult.Bad -> error(r.reason) }
        Packs.register(p)
        return assertNotNull(Packs.game(p.key))
    }

    private fun palace(parts: String) = assertIs<PackBeatingGame>(load("beating@1", parts, 2..5))
    private fun fanTan(parts: String) = assertIs<PackSevensGame>(load("sevens@1", parts, 3..8))
    private fun sevens(parts: String) = assertIs<PackSevensGame>(load("sevens@2", parts, 3..8))
    private val SEVENS = """{"trump":"C","pass":{"when":"stuck","chips":0},"score":{"kind":"cards-left","goal":100,"values":{"J":10,"Q":10,"K":10}}}"""

    companion object {
        val PALACE = """{"table":{"down":3,"up":3,"swap":true},"hand":{"cards":3,"refill":true},"beat":{"by":"equal-or-higher","aces":"high"},"same":true,
            "cards":[{"cards":{"rank":"2"},"effect":"reset"},{"cards":{"rank":"10"},"effect":"burn"}],"burnFour":true,"end":"last-loses"}"""
        val FAN_TAN = """{"start":{"rank":"7","first":{"suit":"D","rank":"7"}},"pass":{"when":"stuck","chips":1},"score":{"kind":"chips","chips":20,"perCard":1}}"""
    }
}
