// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.pack.CustomGame
import io.github.amruthwo.justcards.core.pack.ImageInfo
import io.github.amruthwo.justcards.core.pack.Pack
import io.github.amruthwo.justcards.core.pack.PackEntry
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackWriter
import io.github.amruthwo.justcards.core.pack.Packs
import io.github.amruthwo.justcards.core.pack.Sha256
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

class PackTest {
    @AfterTest fun reset() = Packs.clear()

    @Test fun sha256MatchesKnownValues() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.hex(ByteArray(0)))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.hex("abc".encodeToByteArray()))
        assertEquals("248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()))
    }

    @Test fun picturesAreRecognisedFromTheirHeaders() {
        assertEquals(ImageInfo("webp", 500, 700, false), ImageInfo.of(webp(500, 700)))
        assertEquals(ImageInfo("png", 300, 420, false), ImageInfo.of(png(300, 420)))
        assertEquals(ImageInfo("jpeg", 640, 480, false), ImageInfo.of(jpeg(640, 480)))
        assertNull(ImageInfo.of("<svg xmlns='http://www.w3.org/2000/svg'/>".encodeToByteArray()))
        assertTrue(ImageInfo.of(webpAnimated(10, 10))!!.animated)
    }

    @Test fun aGoodPackIsRead() {
        val p = read(sample())
        assertEquals("tester.pantry", p.id)
        assertEquals(setOf("pantry"), p.decks.keys)
        assertEquals("Shuffle, deal seven, play.", p.rules["en"])
        assertEquals(16, p.key.length)
    }

    @Test fun americanAndBritishSpellingsDrawTheSameCards() {
        // Format 1.0 wrote colour, centre and {suit.colour}; 1.1 writes color, center and {suit.color}. Both are read.
        val old = read(sample())
        val us = read(sample().map { e ->
            if (e.name != "decks/pantry.json") e
            else PackEntry(e.name, e.bytes.decodeToString().replace("colour", "color").replace("\"centre\"", "\"center\"").encodeToByteArray(), e.stored)
        }.let { entries -> PackWriter.entries(PackReader.json.decodeFromString(JsonObject.serializer(), entries[1].bytes.decodeToString()).let { JsonObject(it - "files") },
            entries.drop(2).associate { it.name to it.bytes }) })
        assertTrue(us.files.getValue("decks/pantry.json").decodeToString().let { "color" in it && "colour" !in it && "\"center\"" in it })
        Packs.register(old); Packs.register(us)
        assertEquals(Packs.drawDeck(old.key, "pantry"), Packs.drawDeck(us.key, "pantry"))
        assertEquals(old.decks.getValue("pantry").suits, us.decks.getValue("pantry").suits)
    }

    @Test fun badPacksAreRefusedWithAReason() {
        fun refused(entries: List<PackEntry>, words: String) {
            val r = PackReader.read(entries)
            assertIs<PackResult.Bad>(r, "expected a refusal mentioning $words")
            assertTrue(r.reason.contains(words), "\"${r.reason}\" should mention \"$words\"")
        }
        val good = sample()
        refused(good.drop(1), "mimetype")
        refused(good.map { if (it.name == "rules/en.md") PackEntry(it.name, "changed".encodeToByteArray(), false) else it }, "rules/en.md")
        refused(good + PackEntry("../evil", ByteArray(1), false), "name that isn't allowed")
        refused(good + PackEntry("rules/en.md", ByteArray(1), false), "twice")
        refused(pack(requires = listOf("rules:canasta@1")), "newer Just Cards")
        refused(pack(face = """{"style":"big","colour":"#000000","extra":"{nope}"}""", styleText = "{nope2}"), "{nope2}")
        refused(pack(extraFiles = mapOf("img/fake.webp" to "not a picture".encodeToByteArray())), "isn't a PNG")
        refused(pack(extraFiles = mapOf("img/big.webp" to webp(3000, 100))), "2048")
        refused(pack(extraFiles = mapOf("img/moving.webp" to webpAnimated(10, 10))), "animated")
        refused(pack(face = """{"image":"img/missing.webp"}"""), "isn't in the pack")
        refused(pack(game = """{"mode":"freestyle","decks":[{"deck":"nope"}]}"""), "\"nope\"")
        refused(pack(game = """{"mode":"freestyle","decks":[{"deck":"pantry"}],"zones":[{"id":"table"}]}"""), "another id")
    }

    @Test fun stylesAreFilledIn() {
        val p = read(sample())
        Packs.register(p)
        val d = Packs.drawDeck(p.key, "pantry")!!
        val jam3 = d.cards.first { it.id == "jam-3" }
        assertEquals("Three of Jam", jam3.name)
        assertEquals("3", jam3.face.elements.first { it.type == "text" }.text)
        assertEquals("#B3261E", jam3.face.background)
        assertEquals("3", jam3.corner!!.label)
        assertNotNull(jam3.corner.path)
        val queen = d.cards.first { it.id == "queen" }
        assertEquals("image", queen.face.elements.single().type)
        assertEquals("img/queen.webp", queen.face.elements.single().image)
        assertNull(queen.corner)
    }

    @Test fun aPackGameSetsUpTheTable() {
        val p = read(sample())
        Packs.register(p)
        val g = Games.byId(p.gameId)
        assertIs<CustomGame>(g)
        val players = listOf(Player("a", "Ann"), Player("b", "Bob"), Player("c", "Cy"))
        val s = g.setup(7, players)
        // 2 suits x 3 ranks x 2 copies + 1 queen = 13 pantry cards; 4 standard aces; tokens: 3 each, 5 shared.
        assertEquals(13 + 4 + 3 * 3 + 5, s.cards.size)
        for (pl in players) assertEquals(2, s.handOf(pl.id)!!.cards.size)
        for (pl in players) assertEquals(1, s.zone("pile:${pl.id}")!!.cards.size)
        assertEquals(1, s.zone(GameState.DISCARD)!!.cards.size)
        assertTrue(s.zone(GameState.DISCARD)!!.cards.single().up)
        assertEquals(17 - 6 - 3 - 1, s.zone(GameState.DECK)!!.cards.size)
        assertEquals(3, s.zone(CustomGame.tokenZone("a"))!!.cards.size)
        assertEquals(5, s.zone(CustomGame.TOKENS)!!.cards.size)
        assertEquals("b", s.turn)
        assertEquals("pile=Pile;tokens=Tokens", s.vars["zones"])
        assertEquals(mapOf("a" to 0, "b" to 0, "c" to 0), s.scores)
        // Names of pack cards come from the pack.
        val queen = s.cards.values.first { it.face == "pack/${p.key}/pantry/queen" }
        assertEquals("Queen of Jam", Decks.name(queen.face))
        assertEquals(Rank.SPECIAL, queen.rank)
        val ace = s.cards.values.first { it.rank == Rank.ACE }
        assertEquals(Suit.SPADES, ace.suit) // standard cards stay standard
    }

    @Test fun turnsAndScoresHelp() {
        val p = read(sample())
        Packs.register(p)
        val players = listOf(Player("a", "Ann"), Player("b", "Bob"))
        var s = Games.byId(p.gameId).setup(1, players)
        assertEquals("b", s.turn)
        assertIs<Outcome.Rejected>(Engine.apply(s, Action.Choose("a", "done")))
        s = (Engine.apply(s, Action.Choose("b", "done")) as Outcome.Applied).state
        assertEquals("a", s.turn)
        // Moving cards stays free, as in free play.
        val card = s.zone(GameState.DECK)!!.cards.last().id
        s = (Engine.apply(s, Action.Move("b", listOf(card), GameState.TABLE, up = true)) as Outcome.Applied).state
        // Someone else's hand is still private.
        val theirs = s.handOf("a")!!.cards.first().id
        assertIs<Outcome.Rejected>(Engine.apply(s, Action.Move("b", listOf(theirs), GameState.TABLE)))
        repeat(9) { s = (Engine.apply(s, Action.Choose("a", "score", "1")) as Outcome.Applied).state }
        assertFalse(s.over)
        s = (Engine.apply(s, Action.Choose("a", "score", "1")) as Outcome.Applied).state
        assertTrue(s.over)
        assertEquals(listOf("a"), s.winners)
    }

    @Test fun aDeckPackPlaysAsFreePlay() {
        val p = read(pack(kind = "deck", game = null))
        Packs.register(p)
        val s = Games.byId(p.gameId).setup(3, listOf(Player("a", "Ann")))
        assertEquals(13, s.zone(GameState.DECK)!!.cards.size)
        assertEquals("pack/${p.key}/pantry", s.vars["back"])
    }

    @Test fun faceDownCardsNameTheirBack() {
        val p = read(pack(queenExtra = ""","back":{"background":"#B3261E","elements":[]}"""))
        Packs.register(p)
        assertNotNull(Packs.drawDeck(p.key, "pantry")!!.cards.first { it.id == "queen" }.back)
        val s = Games.byId(p.gameId).setup(3, listOf(Player("a", "Ann"), Player("b", "Bob")))
        val hidden = Views.of(s, "a").zones.first { it.id == GameState.DECK }.cards.filter { it.id == null }
        val faces = s.zone(GameState.DECK)!!.cards.map { s.cards.getValue(it.id).face }
        assertEquals(faces.map { f -> when {
            f == null -> null // the standard aces: the theme's back
            f.endsWith("/queen") -> f // its own back
            else -> "pack/${p.key}/pantry"
        } }, hidden.map { it.back })
    }

    /** A deck of another shape with the theme's back still names its deck, so clients draw that back at its shape. */
    @Test fun shapedDecksNameTheirDeckForTheThemeBack() {
        val plain = read(pack(back = """{"style":"builtin"}""", id = "tester.plain"))
        val tall = read(pack(back = """{"style":"builtin"}""", shape = """"shape":{"width":250,"height":430,"radius":12},""", id = "tester.tall"))
        Packs.register(plain); Packs.register(tall)
        assertEquals(null, Packs.backOf("pack/${plain.key}/pantry/jam-1"))
        assertEquals("pack/${tall.key}/pantry", Packs.backOf("pack/${tall.key}/pantry/jam-1"))
    }

    @Test fun anUnknownPackFallsBackToFreePlay() {
        assertEquals(Freestyle, Games.byId("pack:0123456789abcdef"))
    }

    // ---------------------------------------------------------------- building test packs

    private fun read(entries: List<PackEntry>): Pack = when (val r = PackReader.read(entries)) {
        is PackResult.Ok -> r.pack
        is PackResult.Bad -> error(r.reason)
    }

    private fun sample() = pack()

    private val defaultGame = """
        {"mode":"freestyle",
         "decks":[{"deck":"pantry"},{"deck":"builtin:standard","ranks":["A"]}],
         "zones":[{"id":"pile","name":"Pile","kind":"pile","owner":"each","visibility":"public","layout":"stack"}],
         "deal":[{"to":"hands","count":2},{"to":"pile","count":1},{"to":"discard","count":1,"faceUp":true}],
         "turns":{"show":true},
         "score":{"show":true,"goal":10},
         "tokens":[{"id":"chip","name":"Chip","colour":"#F2C14E","each":3,"shared":5}]}
    """.trimIndent()

    private fun pack(
        kind: String = "game",
        requires: List<String> = emptyList(),
        face: String = """{"style":"big"}""",
        styleText: String = "{rank.label}",
        game: String? = defaultGame,
        extraFiles: Map<String, ByteArray> = emptyMap(),
        queenExtra: String = "",
        back: String = """{"background":"#2B2D42","elements":[{"type":"rect","x":20,"y":20,"w":210,"h":310,"radius":10,"stroke":"#FFFFFF","strokeWidth":4}]}""",
        shape: String = "",
        id: String = "tester.pantry",
    ): List<PackEntry> {
        val deck = """
            {"id":"pantry","name":"Pantry deck",
             "suits":[{"id":"jam","name":"Jam","colour":"#B3261E","symbol":"jar"},{"id":"bread","name":"Bread","colour":"#8B5A2B","symbol":"loaf"}],
             "ranks":[{"id":"1","label":"1","value":1},{"id":"2","label":"2","value":2},{"id":"3","name":"Three","label":"3","value":3}],
             "symbols":{"jar":{"path":"M10 30 L90 30 L80 95 L20 95 Z"},"loaf":{"path":"M5 50 C5 20 95 20 95 50 L95 95 L5 95 Z"}},
             "styles":{"big":{"background":"{suit.colour}","elements":[
                {"type":"ellipse","x":35,"y":85,"w":180,"h":180,"fill":"#FFFFFF"},
                {"type":"text","text":"$styleText","x":125,"y":205,"size":100,"align":"centre","font":"display","colour":"{suit.colour}"},
                {"type":"symbol","name":"{suit.symbol}","x":100,"y":260,"w":50,"h":50}]}},
             "back":$back,$shape
             "cards":[
               {"id":"jam-1","suit":"jam","rank":"1","count":2,"face":$face},
               {"id":"jam-2","suit":"jam","rank":"2","count":2,"face":{"style":"big"}},
               {"id":"jam-3","suit":"jam","rank":"3","count":2,"face":{"style":"big"}},
               {"id":"bread-1","suit":"bread","rank":"1","count":2,"face":{"style":"big"}},
               {"id":"bread-2","suit":"bread","rank":"2","count":2,"face":{"style":"big"}},
               {"id":"bread-3","suit":"bread","rank":"3","count":2,"face":{"style":"big"}},
               {"id":"queen","name":"Queen of Jam","corner":false,"face":{"image":"img/queen.webp"}$queenExtra}]}
        """.trimIndent()
        val files = buildMap {
            put("decks/pantry.json", deck.encodeToByteArray())
            put("rules/en.md", "Shuffle, deal seven, play.".encodeToByteArray())
            put("img/queen.webp", webp(500, 700))
            if (game != null) put("game.json", game.encodeToByteArray())
            putAll(extraFiles)
        }
        var m = PackWriter.manifest(id, "Pantry", kind, if (kind == "game") 2..6 else null)
        if (requires.isNotEmpty()) m = JsonObject(m + ("requires" to kotlinx.serialization.json.JsonArray(requires.map { JsonPrimitive(it) })))
        return PackWriter.entries(m, files)
    }

    companion object {
        private fun le(v: Int, n: Int) = ByteArray(n) { (v ushr (8 * it)).toByte() }
        private fun bytes(vararg parts: Any): ByteArray = parts.flatMap { p ->
            when (p) { is String -> p.encodeToByteArray().toList(); is ByteArray -> p.toList(); is Int -> listOf(p.toByte()); else -> error("?") }
        }.toByteArray()

        fun webp(w: Int, h: Int): ByteArray = bytes("RIFF", le(100, 4), "WEBP", "VP8X", le(10, 4), 0, 0, 0, 0, le(w - 1, 3), le(h - 1, 3), ByteArray(20))
        fun webpAnimated(w: Int, h: Int): ByteArray = bytes("RIFF", le(100, 4), "WEBP", "VP8X", le(10, 4), 0x02, 0, 0, 0, le(w - 1, 3), le(h - 1, 3), ByteArray(20))
        fun png(w: Int, h: Int): ByteArray {
            fun be(v: Int) = ByteArray(4) { (v ushr (24 - 8 * it)).toByte() }
            return bytes(0x89, "PNG", 0x0D, 0x0A, 0x1A, 0x0A, be(13), "IHDR", be(w), be(h), 8, 6, 0, 0, 0, be(0), be(0), "IEND", be(0))
        }
        fun jpeg(w: Int, h: Int): ByteArray =
            bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 16, "JFIF", 0, ByteArray(9), 0xFF, 0xC0, 0, 17, 8, h ushr 8, h and 0xff, w ushr 8, w and 0xff, 3, ByteArray(12))
    }
}
