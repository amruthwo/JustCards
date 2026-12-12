// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TricksTest {
    private fun GameState.okay(a: Action): GameState = when (val o = Engine.apply(this, a)) {
        is Outcome.Applied -> o.state
        is Outcome.Rejected -> error("rejected ${o.reason.code}: ${o.reason.message} for $a at ${vars["phase"]}")
    }
    private fun GameState.refused(a: Action): Reason = assertIs<Outcome.Rejected>(Engine.apply(this, a)).reason
    private fun GameState.allCards() = zones.flatMap { z -> z.cards.map { it.id } }

    private val people = listOf(Player("a", "Ann"), Player("b", "Ben"), Player("c", "Cat"), Player("d", "Dev"))
    private fun bots() = (1..4).fold(emptyList<Player>()) { acc, _ -> acc + Bots.make(acc) }
    private fun card(s: GameState, rank: Rank, suit: Suit) = s.cards.values.first { it.rank == rank && it.suit == suit }

    /** Four computer players play [game] to the end; someone deals each next hand. Checks every step on the way. */
    private fun playOut(game: TrickGame, seed: Long, players: List<Player> = bots(), chooser: (GameState, String) -> Action? = { s, p -> game.bot(s, p) }): Pair<GameState, List<Action>> {
        var s = game.setup(seed, players)
        val start = s
        val actions = mutableListOf<Action>()
        val deckSize = s.allCards().size
        for (step in 0 until 20_000) {
            if (s.over) break
            val a = if (s.vars["phase"] == TrickGame.DONE) Action.Choose(s.players.first().id, "next")
                else s.players.sortedBy { if (it.id == s.turn) 0 else 1 }.firstNotNullOfOrNull { chooser(s, it.id) }
            assertNotNull(a, "seed $seed step $step: nobody can move in phase ${s.vars["phase"]}")
            s = s.okay(a)
            actions += a
            assertEquals(deckSize, s.allCards().size, "cards conserved")
            assertEquals(deckSize, s.allCards().distinct().size, "no card twice")
        }
        assertTrue(s.over, "seed $seed: game finished")
        assertEquals(s, Engine.replay(start, actions), "replays exactly")
        return s to actions
    }

    @Test fun computersFinishWholeGamesOfEach() {
        for (game in listOf(Hearts, Spades, Euchre)) repeat(12) { seed ->
            val (end, actions) = playOut(game, seed.toLong())
            assertTrue(end.winners.isNotEmpty())
            if (seed == 0) println("${game.name}: ${actions.size} moves, winners ${end.winners}, scores ${end.scores}")
        }
    }

    /** A random but legal player, for checking that the computer players play better than chance. */
    private fun randomPlayer(game: TrickGame, seed: Int): (GameState, String) -> Action? {
        val rng = SeededRandom(seed.toLong() * 7919 + 13)
        return { s, p ->
            val opts = game.options(s, p).filter { it.enabled && it.label != "Keep" }
            if (opts.isEmpty()) null else opts[rng.nextInt(opts.size)].action
        }
    }

    @Test fun computersBeatRandomPlay() {
        for (game in listOf(Spades, Euchre)) {
            var wins = 0
            val n = 20
            repeat(n) { seed ->
                val players = bots()
                val smart = setOf(players[0].id, players[2].id)
                val rnd = randomPlayer(game, seed)
                val (end, _) = playOut(game, 100L + seed, players) { s, p -> if (p in smart) game.bot(s, p) else rnd(s, p) }
                if (end.winners.all { it in smart }) wins++
            }
            println("${game.name}: computers beat random play in $wins of $n games")
            assertTrue(wins >= n * 0.7, "${game.name}: $wins of $n")
        }
        // Hearts: low scores are good.
        var better = 0
        repeat(20) { seed ->
            val players = bots()
            val smart = setOf(players[0].id, players[2].id)
            val rnd = randomPlayer(Hearts, seed)
            val (end, _) = playOut(Hearts, 200L + seed, players) { s, p -> if (p in smart) Hearts.bot(s, p) else rnd(s, p) }
            val mine = smart.sumOf { end.scores.getValue(it) }
            val theirs = end.scores.filterKeys { it !in smart }.values.sum()
            if (mine < theirs) better++
        }
        println("Hearts: computers scored lower than random play in $better of 20 games")
        assertTrue(better >= 14)
    }

    @Test fun heartsPassingGoesToTheRightPlayerAndTwoOfClubsLeads() {
        var s = Hearts.setup(5, people)
        assertEquals("pass", s.vars["phase"])
        assertEquals(1, Hearts.passShift(s)) // first hand passes left
        val given = mutableMapOf<String, List<Int>>()
        for (p in people) {
            val three = s.handOf(p.id)!!.cards.take(3).map { it.id }
            given[p.id] = three
            for (c in three) s = s.okay(Action.Move(p.id, listOf(c), Hearts.passId(p.id)))
            if (p != people.last()) {
                assertEquals(3, s.zone(Hearts.passId(p.id))!!.cards.size)
                // Face down: only their owner sees them.
                assertTrue(s.zone(Hearts.passId(p.id))!!.cards.none { it.up })
                assertTrue(Views.of(s, people.last().id).zones.first { it.id == Hearts.passId(p.id) }.cards.all { it.id == null })
            }
        }
        assertEquals("play", s.vars["phase"])
        for ((i, p) in people.withIndex()) {
            val left = people[(i + 1) % 4].id
            assertTrue(s.handOf(left)!!.cards.map { it.id }.containsAll(given.getValue(p.id)), "${p.name}'s cards went left")
            assertEquals(13, s.handOf(p.id)!!.cards.size)
        }
        val two = card(s, Rank.TWO, Suit.CLUBS)
        assertEquals(s.zoneOf(two.id)!!.owner, s.turn)
        val other = s.handOf(s.turn!!)!!.cards.first { it.id != two.id }.id
        assertEquals("two_clubs", s.refused(Action.Move(s.turn!!, listOf(other), GameState.TABLE)).code)
    }

    @Test fun heartsCantBeLedUntilBrokenAndTheMoonPaysEveryoneElse() {
        // A hand where Ann holds every heart.
        var s = Hearts.setup(1, people).withVar("round", "4") // the hold hand: no passing
        s = Hearts.deal(s)
        assertEquals("play", s.vars["phase"])
        val hearts = s.cards.values.filter { it.suit == Suit.HEARTS }
        val annHand = s.handOf("a")!!
        val swap = annHand.cards.map { s.card(it.id) }.filter { it.suit != Suit.HEARTS }.toMutableList()
        // Swap Ann's non-hearts for everyone else's hearts.
        var st = s
        for (h in hearts) {
            val z = st.zoneOf(h.id)!!
            if (z.owner == "a") continue
            val give = swap.removeAt(0)
            st = st.withZone(z.copy(cards = z.cards.map { if (it.id == h.id) it.copy(id = give.id) else it }))
            val a = st.handOf("a")!!
            st = st.withZone(a.copy(cards = a.cards.map { if (it.id == give.id) it.copy(id = h.id) else it }))
        }
        val lead = st.players.first { p -> st.handOf(p.id)!!.cards.any { st.card(it.id).let { c -> c.rank == Rank.TWO && c.suit == Suit.CLUBS } } }.id
        st = st.copy(turn = lead)
        if (lead == "a") {
            val h = st.handOf("a")!!.cards.first { st.card(it.id).suit == Suit.HEARTS }.id
            assertEquals("two_clubs", st.refused(Action.Move("a", listOf(h), GameState.TABLE)).code)
        }
        // Scoring a moon: Ann took 26.
        val qs = card(st, Rank.QUEEN, Suit.SPADES)
        val won = st.zone(TrickGame.wonId("a"))!!
        st = st.withZone(won.copy(cards = (hearts + qs).map { Placed(it.id, false) }))
        val scored = Hearts.scoreHand(st.copy(zones = st.zones.map { z -> if (z.kind == ZoneKind.HAND) z.copy(cards = z.cards.filter { c -> c.id !in (hearts + qs).map { it.id } }) else z }))
        assertEquals(0, scored.scores["a"])
        assertEquals(26, scored.scores["b"])
        assertTrue(scored.vars["result"]!!.contains("moon"))
    }

    @Test fun spadesScoresBidsBagsAndNil() {
        var s = Spades.setup(3, people)
        // Ann & Cat bid 4 + 3 and take 9 (2 bags); Ben bids nil and takes 1, Dev bids 5 and takes 3.
        s = s.withVar("bid:a", "4").withVar("bid:c", "3").withVar("bid:b", "0").withVar("bid:d", "5")
            .withVar("took:a", "5").withVar("took:c", "4").withVar("took:b", "1").withVar("took:d", "3")
        val r = Spades.scoreHand(s)
        assertEquals(72, r.scores["a"]); assertEquals(72, r.scores["c"])
        assertEquals(-150, r.scores["b"]); assertEquals(-150, r.scores["d"]) // nil failed −100, bid 5 took 3: −50
        assertEquals("2", r.vars["bags:0"])
        // Ten bags cost 100.
        val r2 = Spades.scoreHand(s.withVar("bags:0", "9"))
        assertEquals(72 - 100, r2.scores["a"])
        assertEquals("1", r2.vars["bags:0"])
    }

    @Test fun spadesCantBeLedUntilBroken() {
        var s = Spades.setup(8, people)
        while (s.vars["phase"] == "bid") s = s.okay(Action.Choose(s.turn!!, "bid", "3"))
        val p = s.turn!!
        val hand = s.handOf(p)!!.cards.map { s.card(it.id) }
        val spade = hand.firstOrNull { it.suit == Suit.SPADES }
        if (spade != null && hand.any { it.suit != Suit.SPADES }) assertEquals("not_broken", s.refused(Action.Move(p, listOf(spade.id), GameState.TABLE)).code)
    }

    @Test fun euchreBowersAndStickTheDealer() {
        var s = Euchre.setup(4, people)
        assertEquals(24, s.cards.size)
        assertEquals(4, s.zone(GameState.DECK)!!.cards.size)
        assertTrue(s.zone(GameState.DECK)!!.cards.last().up)
        val dealer = s.vars["dealer"]!!
        // Everyone passes twice round: the dealer can't pass the second time.
        repeat(4) { s = s.okay(Action.Choose(s.turn!!, "pass")) }
        assertEquals("call", s.vars["phase"])
        repeat(3) { s = s.okay(Action.Choose(s.turn!!, "pass")) }
        assertEquals(dealer, s.turn)
        assertEquals("stuck", s.refused(Action.Choose(dealer, "pass")).code)
        val up = s.vars["up"]!!
        assertEquals("turned_down", s.refused(Action.Choose(dealer, "call", up)).code)
        val call = listOf("S", "H", "C", "D").first { it != up }
        s = s.okay(Action.Choose(dealer, "call", call))
        assertEquals("play", s.vars["phase"])
        val trump = TrickGame.suitOf(call)!!
        val right = card(s, Rank.JACK, trump)
        val leftSuit = mapOf(Suit.SPADES to Suit.CLUBS, Suit.CLUBS to Suit.SPADES, Suit.HEARTS to Suit.DIAMONDS, Suit.DIAMONDS to Suit.HEARTS).getValue(trump)
        val left = card(s, Rank.JACK, leftSuit)
        val ace = card(s, Rank.ACE, trump)
        assertEquals(trump, Euchre.suitOf(s, left))
        assertTrue(Euchre.power(s, right, trump) > Euchre.power(s, left, trump))
        assertTrue(Euchre.power(s, left, trump) > Euchre.power(s, ace, trump))
        assertTrue(Euchre.power(s, left, leftSuit) > Euchre.power(s, card(s, Rank.ACE, leftSuit), leftSuit))
    }

    @Test fun euchreOrderUpGivesTheDealerTheCardToBury() {
        var s = Euchre.setup(9, people)
        val dealer = s.vars["dealer"]!!
        val up = s.zone(GameState.DECK)!!.cards.last().id
        s = s.okay(Action.Choose(s.turn!!, "order"))
        assertEquals("bury", s.vars["phase"])
        assertEquals(dealer, s.turn)
        assertEquals(6, s.handOf(dealer)!!.cards.size)
        assertTrue(s.handOf(dealer)!!.cards.any { it.id == up })
        s = s.okay(Action.Move(dealer, listOf(s.handOf(dealer)!!.cards.first().id), GameState.DISCARD))
        assertEquals("play", s.vars["phase"])
        assertEquals(0, s.zone(GameState.DECK)!!.cards.size)
        assertTrue(s.zone(GameState.DISCARD)!!.cards.none { it.up })
    }

    @Test fun goingAloneBenchesThePartnerAndScoresFourForAllFive() {
        var aloneHands = 0
        var fours = 0
        for (seed in 0 until 300) {
            var s = Euchre.setup(seed.toLong(), people)
            val first = s.turn!!
            // The first bidder goes alone, whatever they hold.
            s = s.okay(Action.Choose(first, "alone"))
            val mate = Euchre.partner(s, first)!!
            assertTrue(Euchre.sitsOut(s, mate))
            assertEquals(0, s.handOf(mate)!!.cards.size, "the partner's cards are put away")
            while (s.vars["phase"] != TrickGame.DONE) {
                s = s.okay(assertNotNull(s.players.firstNotNullOfOrNull { Euchre.bot(s, it.id) }, "seed $seed: someone moves in ${s.vars["phase"]}"))
                assertTrue(s.turn != mate, "the partner never plays")
                if (s.vars[TrickGame.WON] != null) assertEquals(3, s.zone(GameState.TABLE)!!.cards.size, "three cards to a trick")
            }
            aloneHands++
            if (Euchre.tricksTaken(s, first) == 5) { fours++; assertEquals(4, s.scores[first]) }
            assertEquals(24, s.zones.sumOf { it.cards.size })
        }
        assertEquals(300, aloneHands)
        assertTrue(fours > 0, "someone takes all five alone now and then")
    }

    @Test fun computersSometimesGoAloneWithAMonsterHand() {
        var alone = 0
        repeat(40) { seed -> if (playOut(Euchre, seed.toLong()).second.any { it is Action.Choose && (it.choice == "alone" || it.choice == "callalone") }) alone++ }
        assertTrue(alone > 0, "over 40 games someone went alone")
    }

    @Test fun aFinishedTrickStaysUntilItsWinnerLeads() {
        var s = Spades.setup(11, people)
        while (s.vars["phase"] == "bid") s = s.okay(Action.Choose(s.turn!!, "bid", "3"))
        repeat(4) { s = s.okay(Action.Move(s.turn!!, listOf(Spades.pick(s, s.turn!!).id), GameState.TABLE)) }
        val w = s.vars["won"]
        assertNotNull(w)
        assertEquals(w, s.turn)
        assertEquals(4, s.zone(GameState.TABLE)!!.cards.size)
        assertEquals("1", s.vars["took:$w"])
        s = s.okay(Action.Move(w, listOf(Spades.pick(s, w).id), GameState.TABLE))
        assertEquals(1, s.zone(GameState.TABLE)!!.cards.size)
        assertEquals(4, s.zone(TrickGame.wonId(w))!!.cards.size)
        assertEquals(w, s.vars["trick"])
    }

    @Test fun aComputerTakesTheSeatOfSomeoneWhoLeaves() {
        var s = Euchre.setup(2, people)
        val ben = s.handOf("b")!!.cards.map { it.id }
        s = s.okay(Action.Leave("a", "b"))
        assertEquals(4, s.players.size)
        val bot = s.players[1]
        assertTrue(Bots.isBot(bot.id))
        assertEquals(ben, s.handOf(bot.id)!!.cards.map { it.id })
        assertEquals(listOf("a", bot.id, "c", "d"), s.players.map { it.id })
        assertNotNull(s.zone(TrickGame.wonId(bot.id)))
        // The game goes on to the end.
        while (!s.over) {
            val a = if (s.vars["phase"] == TrickGame.DONE) Action.Choose("a", "next")
                else Bots.next(s) ?: s.players.firstNotNullOf { p -> Euchre.bot(s, p.id) }
            s = s.okay(a)
        }
    }

    @Test fun computersPassAfterAPersonHasPassed() {
        val seats = Bots.fill(Hearts, listOf(Player("wann", "Ann")))
        var s = Hearts.setup(21, seats)
        repeat(3) { val o = Hearts.options(s, "wann").first { it.primary && it.enabled }; s = s.okay(o.action) }
        var steps = 0
        while (s.vars["phase"] == "pass" && steps++ < 20) s = s.okay(assertNotNull(Bots.next(s), "a computer passes"))
        assertEquals("play", s.vars["phase"])
    }

    @Test fun computersFinishCrazyEightsAndGoFish() {
        for (game in listOf(CrazyEights, GoFish)) repeat(30) { seed ->
            val players = listOf(people[0]) + Bots.make(listOf(people[0])).let { b -> listOf(b, Bots.make(listOf(people[0], b))) }
            var s = game.setup(seed.toLong(), players)
            var steps = 0
            while (!s.over && steps++ < 3000) {
                val a = s.players.firstNotNullOfOrNull { game.bot(s, it.id) }
                    ?: game.options(s, s.turn ?: break).firstOrNull { it.enabled }?.action
                    ?: error("${game.name} seed $seed: stuck")
                s = s.okay(a)
            }
            assertTrue(s.over, "${game.name} seed $seed finished")
        }
    }

    @Test fun botsFillEmptySeats() {
        val two = Bots.fill(Spades, people.take(2))
        assertEquals(4, two.size)
        assertEquals(2, two.count { Bots.isBot(it.id) })
        assertEquals(listOf("a", two[1].id, "b", two[3].id), two.map { it.id }) // the two people are partners
        assertEquals(2, Bots.fill(CrazyEights, people.take(2)).size)
        assertEquals("x,b", Seating.renameIds(Spades.setup(1, two).withVar("trick", "a,b"), mapOf("a" to "x")).vars["trick"])
    }
}
