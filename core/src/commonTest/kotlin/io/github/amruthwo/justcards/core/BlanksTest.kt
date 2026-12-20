// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.pack.Pack
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackWriter
import io.github.amruthwo.justcards.core.pack.Packs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BlanksTest {
    @AfterTest fun reset() = Packs.clear()

    private val four = listOf("a", "b", "c", "d").map { Player(it, it.uppercase()) }

    /** A small game whose prompts are all [prompt] (so the number of blanks is known). */
    private fun small(prompt: String = "I like ____.", goal: Int = 7, swap: Int = 1) = BlanksGame(
        "say-what", "Test", "", emptyList(), BlanksParts(goal = goal, swap = swap),
    ) { TextCards.TextList(List(20) { prompt to null }, List(200) { "Answer $it." }) }

    /** The Say What? pack (as tools/make-say-what.py builds it) with the family deck, registered. */
    private fun sayWhat(): BlanksGame {
        fun deck(id: String, name: String, cards: List<JsonObject>) = kotlinx.serialization.json.buildJsonObject {
            put("id", JsonPrimitive(id)); put("name", JsonPrimitive(name)); put("kind", JsonPrimitive("text")); put("cards", JsonArray(cards))
        }.toString()
        val prompts = SayWhatDeck.prompts.mapIndexed { i, (t, p) -> JsonObject(listOfNotNull("id" to JsonPrimitive("p${i + 1}"), "text" to JsonPrimitive(t), p?.let { "pick" to JsonPrimitive(it) }).toMap()) }
        val answers = SayWhatDeck.answers.mapIndexed { i, t -> JsonObject(mapOf("id" to JsonPrimitive("a${i + 1}"), "text" to JsonPrimitive(t))) }
        val game = """{"mode":"rules","template":"blanks@1","parts":{"prompts":"family-prompts","answers":"family-answers","mix":true}}"""
        val e = PackWriter.entries(JsonObject(PackWriter.manifest("justcards.say-what", "Say What?", "game", 3..12) + mapOf(
            "format" to JsonPrimitive("1.2"), "requires" to JsonArray(listOf("cards:text@1", "rules:blanks@1").map(::JsonPrimitive)),
        )), mapOf("decks/family-prompts.json" to deck("family-prompts", "Family prompts", prompts), "decks/family-answers.json" to deck("family-answers", "Family answers", answers),
            "game.json" to game, "rules/en.md" to "Fill in the blanks.").mapValues { it.value.encodeToByteArray() })
        val p = read(e)
        Packs.register(p)
        return assertIs<BlanksGame>(Packs.game(p.key))
    }

    private fun ok(g: Game, s: GameState, a: Action): GameState = when (val r = Engine.apply(s, a, g)) {
        is Outcome.Applied -> r.state
        is Outcome.Rejected -> error("refused $a: ${r.reason.message}")
    }
    private fun refused(g: Game, s: GameState, a: Action): Reason = assertIs<Outcome.Rejected>(Engine.apply(s, a, g)).reason
    private fun hand(s: GameState, p: String) = s.handOf(p)!!.cards.map { it.id }
    private fun total(s: GameState) = s.zones.sumOf { it.cards.size }

    private fun play(g: BlanksGame, s0: GameState, who: List<String>): GameState {
        var s = s0
        for (p in who) s = ok(g, s, Action.Move(p, hand(s, p).take(g.picks(s)), BlanksGame.played(p)))
        return s
    }

    @Test fun theFamilyDeckIsReadFromItsTextFile() {
        assertEquals(100, SayWhatDeck.prompts.size)
        assertTrue(SayWhatDeck.answers.size >= 300, "about 300 answers")
        val all = SayWhatDeck.prompts.map { it.first } + SayWhatDeck.answers
        assertTrue(all.all { it.isNotBlank() && it.length <= TextCards.MAX_TEXT })
        assertTrue(SayWhatDeck.prompts.all { TextCards.blanks(it.first) in 1..3 })
        assertTrue(SayWhatDeck.prompts.count { TextCards.blanks(it.first) == 2 } >= 8, "some Pick 2 prompts")
        assertTrue(SayWhatDeck.answers.none { "___" in it })
        assertEquals(all.size, all.map { it.lowercase() }.distinct().size, "no card twice")
    }

    @Test fun parsingAndFillingIn() {
        val t = TextCards.parse("# note\n== Prompts ==\nA ____ day.\nTell me a joke. (pick 2)\n\n== Answers ==\nThe cat.\nRunning late.\n")
        assertEquals(listOf("A ____ day." to null, "Tell me a joke." to 2), t.prompts)
        assertEquals(listOf("The cat.", "Running late."), t.answers)
        assertEquals("Grandma's secret ingredient: a very confused penguin.", TextCards.fill("Grandma's secret ingredient: ____.", listOf("A very confused penguin.")))
        assertEquals("Dad's dance moves is the reason I'm late.", TextCards.fill("____ is the reason I'm late.", listOf("Dad's dance moves.")))
        assertEquals("I traded the last slice of pizza for Grandpa's snoring. Worst deal ever.",
            TextCards.fill("I traded ____ for ____. Worst deal ever.", listOf("The last slice of pizza.", "Grandpa's snoring.")))
        assertEquals("What's that? A goat.", TextCards.fill("What's that?", listOf("A goat.")))
        assertEquals(2, TextCards.picks("____ and ____."))
        assertEquals(1, TextCards.picks("No blank here."))
        assertEquals(3, TextCards.picks("No blank.", 3))
    }

    @Test fun setUpDealsTenAndTurnsUpAPrompt() {
        val sw = sayWhat()
        val s = sw.setup(5, four)
        assertEquals("a", sw.judge(s))
        for (p in four) assertEquals(10, s.handOf(p.id)!!.cards.size)
        val prompt = assertNotNull(sw.prompt(s))
        assertEquals("prompt", prompt.kind)
        assertTrue(s.zone(BlanksGame.PROMPT)!!.cards.single().up)
        assertEquals("blanks", s.vars["layout"])
        assertEquals(SayWhatDeck.prompts.size + SayWhatDeck.answers.size, total(s))
        // Others see the prompt's words, and their own hand's; never another hand's.
        val v = Views.of(s, "b", game = sw)
        assertEquals(prompt.text, v.zones.first { it.id == BlanksGame.PROMPT }.cards.single().text)
        assertTrue(v.zones.first { it.id == "hand:b" }.cards.all { it.text != null && it.kind == "answer" })
        assertTrue(v.zones.first { it.id == "hand:c" }.cards.all { it.text == null })
    }

    @Test fun aWholeRound() {
        val g = small()
        var s = g.setup(1, four)
        assertEquals("judge", refused(g, s, Action.Move("a", hand(s, "a").take(1), BlanksGame.played("a"))).code)
        assertEquals("too_many", refused(g, s, Action.Move("b", hand(s, "b").take(2), BlanksGame.played("b"))).code)
        assertEquals("wait", refused(g, s, Action.Choose("a", "go")).code)
        s = play(g, s, listOf("b", "c"))
        // Played cards stay hidden from the others, and from the judge.
        assertTrue(Views.of(s, "a", game = g).zones.first { it.id == "played:b" }.cards.all { it.id == null && it.text == null })
        assertTrue(Views.of(s, "b", game = g).zones.first { it.id == "played:b" }.cards.all { it.text != null })
        assertEquals("Go on without D", g.options(s, "a").single().label)
        s = play(g, s, listOf("d"))
        assertEquals("Turn them over", g.options(s, "a").single().label)
        assertEquals("judge_only", refused(g, s, Action.Choose("b", "go")).code)
        val o = Engine.apply(s, Action.Choose("a", "go"), g) as Outcome.Applied
        s = o.state
        assertNull(o.summary.from, "the reveal names no zone the cards came from")
        assertEquals(BlanksGame.JUDGING, g.phase(s))
        assertEquals(3, g.groups(s))
        // Nobody can tell whose answer is whose before the pick.
        for (viewer in listOf("a", "b", null)) {
            val v = Views.of(s, viewer, game = g)
            assertTrue(v.game!!.vars.keys.none { it.startsWith("who:") || it.startsWith("_") }, "no owners in $viewer's view")
            assertTrue(v.zones.filter { it.id.startsWith("group:") }.all { z -> z.owner == null && z.cards.all { it.up && it.text != null } })
            assertTrue(v.game!!.vars["fill:1"]!!.startsWith("I like "))
        }
        // The judge picks group 2 by tapping one of its cards.
        val pick = g.options(s, "a").first { it.label == "Pick this one" && it.matches(setOf(g.groupCards(s, 2).first())) }
        s = ok(g, s, pick.action)
        val winner = s.vars["who:2"]!!
        assertEquals(1, s.scores[winner])
        assertEquals("+1", g.badges(s)[winner])
        assertTrue(Views.of(s, "c", game = g).game!!.vars.keys.containsAll(listOf("who:1", "who:2", "who:3")))
        assertTrue(s.vars["last"]!!.contains("wins the round"))
        // Next round: everything tidied, hands back to ten, the judge moves on.
        s = ok(g, s, Action.Choose("c", "next"))
        assertEquals("b", g.judge(s))
        assertEquals(BlanksGame.PLAY, g.phase(s))
        assertTrue(s.zones.none { it.id.startsWith("group:") })
        assertTrue(s.vars.keys.none { it.startsWith("who:") || it.startsWith("fill:") || it.startsWith("_") })
        for (p in four) assertEquals(10, s.handOf(p.id)!!.cards.size)
        assertEquals("2", s.vars["round"])
    }

    @Test fun pickTwoGoesInOrderAndCanBeTakenBack() {
        val g = small("____ and ____.")
        var s = g.setup(2, four)
        val two = hand(s, "b").take(2)
        s = ok(g, s, Action.Move("b", listOf(two[1]), BlanksGame.played("b")))
        assertEquals("Play the next", g.options(s, "b").first().label)
        s = ok(g, s, Action.Move("b", listOf(two[0]), BlanksGame.played("b")))
        assertEquals(listOf(two[1], two[0]), g.playedBy(s, "b"))
        assertTrue(g.complete(s, "b"))
        s = ok(g, s, g.options(s, "b").first { it.label == "Take back" }.action)
        assertEquals(10, hand(s, "b").size)
        s = play(g, s, listOf("b", "c", "d"))
        s = ok(g, s, Action.Choose("a", "go"))
        val words = (1..3).map { s.vars["fill:$it"]!! }
        assertTrue(words.all { it.matches(Regex("Answer \\d+ and Answer \\d+\\.")) }, "$words")
    }

    @Test fun goingOnWithoutSomeone() {
        val g = small("____ and ____.")
        var s = g.setup(3, four)
        s = play(g, s, listOf("b", "c"))
        s = ok(g, s, Action.Move("d", hand(s, "d").take(1), BlanksGame.played("d")))
        s = ok(g, s, Action.Choose("a", "go"))
        assertEquals(2, g.groups(s))
        assertEquals(10, hand(s, "d").size, "a half-played answer goes back")
        assertEquals(20 + 200, total(s))
    }

    @Test fun oneSwapAGame() {
        val g = small()
        var s = g.setup(4, four)
        val before = hand(s, "c").toSet()
        s = ok(g, s, Action.Choose("c", "swap"))
        assertEquals(10, hand(s, "c").size)
        assertTrue(hand(s, "c").none { it in before })
        assertEquals("no_swaps", refused(g, s, Action.Choose("c", "swap")).code)
        assertTrue(g.options(s, "c").none { it.label == "Swap my hand" })
        s = ok(g, s, Action.Move("d", hand(s, "d").take(1), BlanksGame.played("d")))
        assertEquals("played", refused(g, s, Action.Choose("d", "swap")).code)
        assertEquals("no_swaps", refused(small(swap = 0), small(swap = 0).setup(4, four), Action.Choose("b", "swap")).code)
    }

    @Test fun firstToTheGoalWins() {
        val g = small(goal = 2)
        var s = g.withGoal(g.setup(6, four), 2)
        var rounds = 0
        while (!s.over && rounds < 40) {
            val j = g.judge(s)!!
            s = play(g, s, four.map { it.id } - j)
            s = ok(g, s, Action.Choose(j, "go"))
            s = ok(g, s, Action.Choose(j, "winner", "1"))
            if (!s.over) s = ok(g, s, Action.Choose(j, "next"))
            rounds++
        }
        assertTrue(s.over)
        assertEquals(2, s.scores[s.winners.single()])
        assertEquals(20 + 200, total(s), "no card lost or made in $rounds rounds")
    }

    @Test fun longGamesNeverRunOutOfCards() {
        // Twelve players and a keep-playing goal: decks are shuffled back in as they run out.
        val twelve = (1..12).map { Player("p$it", "P$it") }
        val sw = sayWhat()
        var s = sw.withGoal(sw.setup(9, twelve), 0)
        repeat(60) {
            val j = sw.judge(s)!!
            s = play(sw, s, twelve.map { it.id } - j)
            s = ok(sw, s, Action.Choose(j, "go"))
            s = ok(sw, s, Action.Choose(j, "winner", "${1 + it % 11}"))
            s = ok(sw, s, Action.Choose(twelve[0].id, "next"))
            for (p in twelve) assertEquals(10, s.handOf(p.id)!!.cards.size)
            assertNotNull(sw.prompt(s))
        }
        assertFalse(s.over)
        assertEquals(60, s.scores.values.sum())
    }

    @Test fun theJudgeLeaving() {
        val g = small()
        var s = g.setup(7, four)
        s = play(g, s, listOf("b", "c"))
        s = ok(g, s, Action.Leave("host", "a"))
        val j = g.judge(s)!!
        assertEquals("b", j)
        assertEquals(10, hand(s, "b").size, "the new judge takes their answer back")
        s = play(g, s, listOf("d"))
        s = ok(g, s, Action.Choose("b", "go"))
        assertEquals(2, g.groups(s))
        s = ok(g, s, Action.Leave("host", "c"))
        s = ok(g, s, Action.Leave("host", "d"))
        assertTrue(s.over, "one player left")
    }

    @Test fun guestsKeepTextCardsThroughTheMasker() {
        val sw = sayWhat()
        val s = sw.setup(8, four)
        val g = Masker().apply(Views.of(s, "b", game = sw))
        val mine = g.handOf("b")!!.cards.map { g.card(it.id) }
        assertTrue(mine.all { it.text != null && it.kind == "answer" })
        assertEquals("prompt", g.top(BlanksGame.PROMPT)!!.kind)
    }

    // ---- Packs: format 1.2 text decks and blanks@1 ----

    private val promptsDeck = """{"id":"my-prompts","name":"Prompts","kind":"text","color":"#7B2FBE","cards":[
        {"id":"p1","text":"My cat's name is ____."},{"id":"p2","text":"____ beats ____.","count":2},{"id":"p3","text":"Say something.","pick":2}]}"""
    private val answersDeck = """{"id":"my-answers","name":"Answers","kind":"text","cards":[""" +
        (1..60).joinToString(",") { """{"id":"a$it","text":"Thing $it."}""" } + "]}"

    private fun entries(game: String?, decks: Map<String, String>, format: String = "1.2", requires: List<String> = listOf("cards:text@1", "rules:blanks@1"), kind: String = "game") =
        PackWriter.entries(JsonObject(PackWriter.manifest("tester.blanks", "Blanks", kind, if (kind == "game") 3..8 else null) + mapOf(
            "format" to JsonPrimitive(format),
            "requires" to JsonArray(requires.map(::JsonPrimitive)),
        )), (decks.mapKeys { "decks/${it.key}.json" } + (if (game != null) mapOf("game.json" to game) else emptyMap())).mapValues { it.value.encodeToByteArray() })

    private fun read(e: List<io.github.amruthwo.justcards.core.pack.PackEntry>): Pack = when (val r = PackReader.read(e)) {
        is PackResult.Ok -> r.pack
        is PackResult.Bad -> error(r.reason)
    }
    private fun bad(e: List<io.github.amruthwo.justcards.core.pack.PackEntry>): String = assertIs<PackResult.Bad>(PackReader.read(e)).reason

    private val blanksGame = """{"mode":"rules","template":"blanks@1","parts":{"prompts":"my-prompts","answers":"my-answers","hand":7,"goal":5,"swap":0}}"""

    @Test fun aPackPlaysOnBlanks() {
        val p = read(entries(blanksGame, mapOf("my-prompts" to promptsDeck, "my-answers" to answersDeck)))
        Packs.register(p)
        val g = assertIs<BlanksGame>(Packs.game(p.key))
        assertEquals(Games.PARTY, g.group)
        var s = g.setup(3, four.take(3))
        assertEquals(4, s.cards.values.count { it.kind == "prompt" })
        assertEquals(60, s.cards.values.count { it.kind == "answer" })
        assertEquals(7, hand(s, "b").size)
        assertEquals("5", s.vars["goal"])
        val j = g.judge(s)!!
        s = play(g, s, listOf("a", "b", "c") - j)
        s = ok(g, s, Action.Choose(j, "go"))
        assertEquals(2, g.groups(s))
    }

    @Test fun theSayWhatPackPlaysWithItsFamilyDeck() {
        val sw = sayWhat()
        assertEquals("Say What?", sw.name)
        val s = sw.setup(11, four)
        assertEquals(SayWhatDeck.prompts.size, s.cards.values.count { it.kind == "prompt" })
        assertEquals(SayWhatDeck.answers.size, s.cards.values.count { it.kind == "answer" })
        assertTrue(sw.parts.mix)
        assertEquals("Rules", sw.guide.first().title)
    }

    @Test fun theHostMixesInDecksFromOtherPacks() {
        val sw = sayWhat()
        val extra = read(entries(null, mapOf("my-prompts" to promptsDeck, "my-answers" to answersDeck), kind = "deck", requires = listOf("cards:text@1")))
        Packs.register(extra)
        val choices = Packs.textDecks()
        assertEquals(listOf("tester.blanks/my-answers", "tester.blanks/my-prompts").sorted(), choices.filter { it.key.startsWith("tester.") }.map { it.key }.sorted())
        assertEquals(4, choices.first { it.key == "tester.blanks/my-prompts" }.prompts)
        val mix = assertNotNull(Packs.mix(listOf("tester.blanks/my-prompts", "tester.blanks/my-answers", "nobody/none"), sw))
        val s = sw.setup(2, four, mix)
        assertEquals(SayWhatDeck.prompts.size + 4, s.cards.values.count { it.kind == "prompt" })
        assertEquals(SayWhatDeck.answers.size + 60, s.cards.values.count { it.kind == "answer" })
        // The game's own decks are never added twice.
        assertNull(Packs.mix(listOf("justcards.say-what/family-prompts"), sw))
        // A pack of only text decks isn't listed as a game of its own.
        assertTrue(Packs.games().none { it.id == extra.gameId })
        assertTrue(Packs.games().any { it.id == sw.id })
    }

    @Test fun textDecksAreChecked() {
        val decks = mapOf("my-prompts" to promptsDeck, "my-answers" to answersDeck)
        assertTrue("1.2" in bad(entries(blanksGame, decks, format = "1.1")))
        assertTrue("cards:text@1" in bad(entries(blanksGame, decks, requires = listOf("rules:blanks@1"))))
        assertTrue("rules:blanks@1" in bad(entries(blanksGame, decks, requires = listOf("cards:text@1"))))
        fun deck(card: String) = mapOf("my-prompts" to """{"id":"my-prompts","name":"P","kind":"text","cards":[$card]}""", "my-answers" to answersDeck)
        assertTrue("3 blanks" in bad(entries(blanksGame, deck("""{"id":"x","text":"___ ___ ___ ___"}"""))))
        assertTrue("only text" in bad(entries(blanksGame, deck("""{"id":"x","text":"Hi.","suit":"S"}"""))))
        assertTrue("needs its text" in bad(entries(blanksGame, deck("""{"id":"x"}"""))))
        assertTrue("200" in bad(entries(blanksGame, deck("""{"id":"x","text":"${"a".repeat(201)}"}"""))))
        assertTrue("pick" in bad(entries(blanksGame, deck("""{"id":"x","text":"Hi.","pick":4}"""))))
        assertTrue("color" in bad(entries(blanksGame, mapOf("my-prompts" to promptsDeck.replace("#7B2FBE", "purple"), "my-answers" to answersDeck))))
        assertTrue("hand" in bad(entries(blanksGame.replace("\"hand\":7", "\"hand\":20"), decks)))
        assertTrue("nope" in bad(entries(blanksGame.replace("my-prompts\",", "nope\","), decks)))
        // A picture deck still needs faces; a text deck plays in free play as a deck pack.
        assertTrue("needs a face" in bad(entries(null, mapOf("pics" to """{"id":"pics","name":"P","cards":[{"id":"x","rank":"A","suit":"S"}]}"""), kind = "deck", requires = emptyList(), format = "1.0")))
        val deckPack = read(entries(null, mapOf("my-answers" to answersDeck), kind = "deck", requires = listOf("cards:text@1")))
        Packs.register(deckPack)
        val free = assertNotNull(Packs.game(deckPack.key)).setup(1, four.take(2))
        assertTrue(free.cards.values.all { it.kind == "answer" && it.text != null })
    }
}
