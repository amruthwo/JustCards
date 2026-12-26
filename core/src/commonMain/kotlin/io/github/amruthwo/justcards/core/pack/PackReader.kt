// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import kotlinx.serialization.json.Json

/** One file from a pack's ZIP, in archive order. [stored]: kept without compression. */
class PackEntry(val name: String, val bytes: ByteArray, val stored: Boolean)

sealed interface PackResult {
    class Ok(val pack: Pack) : PackResult
    /** The pack was refused; [reason] says why in words a person can act on. */
    class Bad(val reason: String) : PackResult
}

/**
 * Checks a pack against docs/jcdx-format.md (sections 2 to 10) and reads it. Every check runs before anything in the
 * pack is used; the first failure refuses the whole pack. Unzipping (with its own size limits) is the platform's job:
 * see PackZip on the JVM.
 */
object PackReader {
    const val MIMETYPE = "application/vnd.justcards.jcdx+zip"
    const val MAX_PACK = 10L * 1024 * 1024
    const val MAX_UNPACKED = 25L * 1024 * 1024
    const val MAX_ENTRIES = 1000
    const val MAX_JSON = 1024 * 1024
    const val MAX_IMAGE = 2 * 1024 * 1024
    const val MAX_SIDE = 2048
    const val MAX_SHEET_SIDE = 4096
    const val MAX_PIXELS = 16_000_000L
    const val MAX_DECK_CARDS = 500
    const val MAX_GAME_CARDS = 1000
    const val MAX_DECKS = 16
    const val MAX_RULES = 200 * 1024
    const val MAX_LANGUAGES = 20
    const val MAX_PATHS_PER_DECK = 200 * 1024
    const val MAX_ZONES = 12
    const val MAX_TOKENS = 8
    /** Features this app knows (section 10). Format 1.0 needs none. */
    val features: Set<String> = setOf(Shedding.FEATURE, io.github.amruthwo.justcards.core.Blanks.FEATURE, TEXT_FEATURE, Tricks.FEATURE, Patience.FEATURE, Pairs.FEATURE, Beating.FEATURE, Sevens.FEATURE, Sevens.FEATURE2, Rummy.FEATURE)
    /** Text cards (format 1.2). */
    const val TEXT_FEATURE = "cards:text@1"
    const val MAX_TEXT_DECK_CARDS = 1000
    const val MAX_TEXT_GAME_CARDS = 2000

    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false }

    private val NAME = Regex("[a-z0-9_.\\-/]{1,128}")
    private val ID = Regex("[a-z0-9-]+\\.[a-z0-9-]+")
    private val LOCAL_ID = Regex("[a-z0-9-]{1,64}")
    private val LANG = Regex("[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*")
    private val SHA = Regex("[0-9a-f]{64}")

    fun read(entries: List<PackEntry>): PackResult = try {
        PackResult.Ok(check(entries))
    } catch (e: PackError) {
        PackResult.Bad(e.message ?: "The pack is damaged.")
    } catch (e: IllegalArgumentException) {
        PackResult.Bad(e.message ?: "The pack is damaged.")
    } catch (e: Exception) {
        PackResult.Bad("The pack is damaged (${e::class.simpleName}).")
    }

    private fun fail(msg: String): Nothing = throw PackError(msg)

    private fun check(entries: List<PackEntry>): Pack {
        // Section 2: the container.
        if (entries.isEmpty()) fail("This isn't a Just Cards pack: it is empty.")
        if (entries.size > MAX_ENTRIES) fail("The pack has more than $MAX_ENTRIES files.")
        val first = entries.first()
        if (first.name != "mimetype" || first.bytes.decodeToString() != MIMETYPE) fail("This isn't a Just Cards pack (no mimetype entry first).")
        if (!first.stored) fail("The pack's mimetype entry must be stored without compression.")
        val seen = mutableSetOf<String>()
        var total = 0L
        for (e in entries) {
            val n = e.name
            if (!NAME.matches(n) || n.startsWith("/") || n.endsWith("/") || n.split("/").any { it.isEmpty() || it == ".." || it == "." })
                fail("The pack holds a file with a name that isn't allowed: \"${n.take(60)}\".")
            if (!seen.add(n.lowercase())) fail("The pack holds \"$n\" twice.")
            total += e.bytes.size
            if (total > MAX_UNPACKED) fail("The pack unpacks to more than 25 MB.")
        }
        val byName = entries.associate { it.name to it.bytes }

        // Section 3: the manifest.
        val mBytes = byName["manifest.json"] ?: fail("The pack has no manifest.json.")
        val m = decode<Manifest>(mBytes, "manifest.json")
        val (major, _) = m.format.split(".").let { (it.getOrNull(0)?.toIntOrNull() ?: -1) to (it.getOrNull(1)?.toIntOrNull() ?: -1) }
        if (major < 1 || m.format.split(".").size != 2) fail("The pack's format \"${m.format}\" isn't a version number.")
        if (major > 1) fail("This pack needs a newer Just Cards (format ${m.format}).")
        val unknown = m.requires.filter { it !in features }
        if (unknown.isNotEmpty()) fail("This pack needs a newer Just Cards (it uses ${unknown.joinToString()}).")
        if (m.kind != Manifest.GAME && m.kind != Manifest.DECK) fail("The pack's kind must be \"game\" or \"deck\".")
        if (m.id.length > 64 || !ID.matches(m.id)) fail("The pack's id \"${m.id.take(64)}\" must look like owner.name, in lowercase.")
        if (m.version < 1) fail("The pack's version must be 1 or more.")
        if (m.name.all.isEmpty() || m.name.all.any { it.isBlank() || it.length > 60 }) fail("The pack's name must be 1 to 60 characters.")
        if (m.summary?.all?.any { it.length > 200 } == true) fail("The pack's summary must be at most 200 characters.")
        if (!LANG.matches(m.language)) fail("The pack's language \"${m.language}\" isn't a language tag such as en or pt-BR.")
        if (m.author.name.isBlank() || m.author.name.length > 100) fail("The pack needs an author name of at most 100 characters.")
        if (m.license.isBlank() || m.license.length > 200) fail("The pack needs a license.")
        if (m.audience !in Manifest.audiences) fail("The pack's audience must be kids, mixed or adults.")
        if (m.tags.size > 8 || m.tags.any { it.isBlank() || it.length > 30 || it != it.lowercase() }) fail("A pack has at most 8 tags, in lowercase.")
        m.players?.let { if (it.min < 1 || it.max > 12 || it.min > it.max) fail("Players must be from 1 to 12, minimum first.") }
        if (m.kind == Manifest.GAME && m.players == null) fail("A game pack must say how many can play.")

        // Every file is listed with its checksum, and nothing else is in the pack.
        for ((path, f) in m.files) {
            val b = byName[path] ?: fail("The pack is missing \"$path\".")
            if (path == "manifest.json" || path == "mimetype") fail("The manifest may not list \"$path\".")
            if (b.size.toLong() != f.size) fail("\"$path\" isn't the size the manifest says.")
            if (!SHA.matches(f.sha256) || Sha256.hex(b) != f.sha256) fail("\"$path\" is damaged (its checksum doesn't match).")
        }
        val files = m.files.keys.associateWith { byName.getValue(it) }

        for ((path, b) in files) if (path.endsWith(".json") && b.size > MAX_JSON) fail("\"$path\" is larger than 1 MB.")

        // Decks.
        val deckFiles = files.filterKeys { it.startsWith("decks/") }
        if (deckFiles.size > MAX_DECKS) fail("A pack holds at most $MAX_DECKS decks.")
        val decks = deckFiles.map { (path, b) ->
            if (!path.endsWith(".json") || path.count { it == '/' } != 1) fail("\"$path\": decks are JSON files directly in decks/.")
            val d = decode<DeckDef>(b, path)
            if (path != "decks/${d.id}.json") fail("\"$path\" must hold the deck \"${path.removePrefix("decks/").removeSuffix(".json")}\" (its id says \"${d.id}\").")
            d
        }.associateBy { it.id }
        if (m.kind == Manifest.DECK && decks.isEmpty()) fail("A deck pack needs at least one deck.")

        // Pictures: still PNG, WebP or JPEG, within the size limits. Sheets may be larger.
        val sheetPaths = decks.values.flatMap { it.sheets.keys }.toSet()
        val images = mutableMapOf<String, ImageInfo>()
        for ((path, b) in files) {
            val isPicture = path.startsWith("img/") || path == m.thumbnail
            if (!isPicture) continue
            val info = ImageInfo.of(b) ?: fail("\"$path\" isn't a PNG, WebP or JPEG picture.")
            if (info.animated) fail("\"$path\" is animated; pictures must be still.")
            if (b.size > MAX_IMAGE) fail("\"$path\" is larger than 2 MB.")
            val side = if (path in sheetPaths) MAX_SHEET_SIDE else MAX_SIDE
            if (info.width < 1 || info.height < 1 || info.width > side || info.height > side) fail("\"$path\" is ${info.width} x ${info.height} pixels; the most is $side on a side.")
            if (info.width.toLong() * info.height > MAX_PIXELS) fail("\"$path\" has more than 16 million pixels.")
            images[path] = info
        }
        m.thumbnail?.let { t ->
            val info = images[t] ?: fail("The thumbnail \"$t\" isn't in the pack.")
            if (info.width > 512 || info.height > 512) fail("The thumbnail must be at most 512 x 512 pixels.")
        }

        // Credits name real files, each at most once.
        val credited = mutableSetOf<String>()
        for (c in m.credits) for (f in c.files) {
            if (f !in files) fail("A credit names \"$f\", which isn't in the pack.")
            if (!credited.add(f)) fail("\"$f\" appears in more than one credit.")
        }

        // Rule sheets.
        val rules = files.filterKeys { it.startsWith("rules/") }.map { (path, b) ->
            val lang = path.removePrefix("rules/").removeSuffix(".md")
            if (!path.endsWith(".md") || !LANG.matches(lang)) fail("\"$path\": rule sheets are rules/<language>.md, such as rules/en.md.")
            if (b.size > MAX_RULES) fail("\"$path\" is larger than 200 KB.")
            lang to utf8(b, path)
        }.toMap()
        if (rules.size > MAX_LANGUAGES) fail("A pack has rule sheets in at most $MAX_LANGUAGES languages.")

        decks.values.forEach { checkDeck(it, images, m) }

        // The game.
        val gBytes = files["game.json"]
        if (m.kind == Manifest.DECK && gBytes != null) fail("A deck pack may not hold game.json.")
        if (m.kind == Manifest.GAME && gBytes == null) fail("A game pack needs game.json.")
        val game = gBytes?.let { decode<GameDef>(it, "game.json") }?.also { checkGame(it, decks, images, m) }

        val key = Sha256.hex(mBytes).take(16)
        return Pack(key, m, game, decks, rules, files + ("manifest.json" to mBytes))
    }

    private inline fun <reified T> decode(b: ByteArray, path: String): T {
        val text = utf8(b, path)
        return try {
            json.decodeFromString<T>(text)
        } catch (e: PackError) {
            throw e
        } catch (e: Exception) {
            fail("\"$path\" isn't valid: ${e.message?.lineSequence()?.firstOrNull()?.take(160) ?: "it doesn't parse"}")
        }
    }

    private fun utf8(b: ByteArray, path: String): String = try {
        b.decodeToString(throwOnInvalidSequence = true)
    } catch (e: Exception) {
        fail("\"$path\" isn't UTF-8 text.")
    }

    private fun checkDeck(d: DeckDef, images: Map<String, ImageInfo>, m: Manifest) {
        val w = "Deck \"${d.id}\""
        if (!LOCAL_ID.matches(d.id)) fail("$w: ids use a-z, 0-9 and -.")
        if (d.kind != null && !d.text) fail("$w: kind must be \"text\" or left out.")
        if (d.text) return checkTextDeck(d, m)
        if (d.color != null) fail("$w: color is only for a text deck.")
        val s = d.shape
        if (s.width <= 0 || s.height <= 0 || s.width > 10000 || s.height > 10000 || s.width / s.height !in 0.5..2.0) fail("$w: the card shape must be between 1:2 and 2:1.")
        if (s.radius < 0 || s.radius > minOf(s.width, s.height) / 2) fail("$w: the corner radius doesn't fit the card.")
        var pathChars = 0
        for ((name, sym) in d.symbols) {
            Faces.path(sym.path, "$w, symbol \"$name\"")
            Faces.viewBox(kotlinx.serialization.json.JsonArray(sym.viewBox.map { kotlinx.serialization.json.JsonPrimitive(it) }), "$w, symbol \"$name\"")
            pathChars += sym.path.length
        }
        if (pathChars > MAX_PATHS_PER_DECK) fail("$w: its shapes add up to more than 200 KB.")
        val suitIds = mutableSetOf<String>()
        for (su in d.suits) {
            if (!LOCAL_ID.matches(su.id) && su.id !in Faces.STANDARD_SUITS) fail("$w: suit ids use a-z, 0-9 and -.")
            if (su.id in Faces.STANDARD_SUITS) fail("$w: the suit id \"${su.id}\" is a standard suit's.")
            if (!suitIds.add(su.id)) fail("$w has the suit \"${su.id}\" twice.")
            Faces.colour(kotlinx.serialization.json.JsonPrimitive(su.color), "$w, suit \"${su.id}\" color")
            if (su.symbol !in d.symbols) fail("$w: suit \"${su.id}\" uses the symbol \"${su.symbol}\", which the deck doesn't have.")
        }
        val rankIds = mutableSetOf<String>()
        for (r in d.ranks) {
            if (r.id.isBlank() || r.id.length > 16) fail("$w: rank ids are 1 to 16 characters.")
            if (!rankIds.add(r.id)) fail("$w has the rank \"${r.id}\" twice.")
            if (r.label.isEmpty() || r.label.length > 3) fail("$w: rank \"${r.id}\" needs a label of 1 to 3 characters.")
        }
        for ((path, sh) in d.sheets) {
            if (path !in images) fail("$w declares the sheet \"$path\", which isn't a picture in the pack.")
            if (sh.columns !in 1..100 || sh.rows !in 1..100) fail("$w: a sheet has 1 to 100 columns and rows.")
        }
        val cardIds = mutableSetOf<String>()
        var total = 0
        val faces = Faces(d, images, m.language, m.language)
        for (c in d.cards) {
            val cw = "$w, card \"${c.id}\""
            if (c.id.isBlank() || c.id.length > 64 || !LOCAL_ID.matches(c.id)) fail("$cw: card ids use a-z, 0-9 and -.")
            if (!cardIds.add(c.id)) fail("$w has the card \"${c.id}\" twice.")
            if (c.count !in 1..20) fail("$cw: count must be 1 to 20.")
            c.suit?.let { if (it !in Faces.STANDARD_SUITS && it !in suitIds) fail("$cw uses the suit \"$it\", which the deck doesn't have.") }
            c.rank?.let { if (it !in Faces.STANDARD_RANKS && it !in rankIds) fail("$cw uses the rank \"$it\", which the deck doesn't have.") }
            if (c.rank == "joker" && c.suit != null) fail("$cw: a joker has no suit.")
            c.label?.let { if (it.isEmpty() || it.length > 3) fail("$cw: a label is 1 to 3 characters.") }
            if (c.face == null) fail("$cw needs a face.")
            if (c.text != null || c.pick != null) fail("$cw: text and pick are only for a text deck (\"kind\": \"text\").")
            total += c.count
        }
        for (c in d.cards) c.back?.let { faces.face(it, c, "$w, card \"${c.id}\" back") }
        if (d.cards.isEmpty()) fail("$w has no cards.")
        if (total > MAX_DECK_CARDS) fail("$w has more than $MAX_DECK_CARDS cards.")
        faces.deck()
    }

    /** Format 1.2: a deck of text cards (prompts with blanks, answers), drawn from their words. */
    private fun checkTextDeck(d: DeckDef, m: Manifest) {
        val w = "Deck \"${d.id}\""
        val minor = m.format.substringAfter(".").toIntOrNull() ?: 0
        if (minor < 2) fail("$w: text cards need \"format\": \"1.2\" in the manifest.")
        if (TEXT_FEATURE !in m.requires) fail("The manifest must list \"$TEXT_FEATURE\" in requires.")
        if (d.suits.isNotEmpty() || d.ranks.isNotEmpty() || d.symbols.isNotEmpty() || d.styles.isNotEmpty() || d.sheets.isNotEmpty())
            fail("$w: a text deck has no suits, ranks, symbols, styles or sheets.")
        d.color?.let { Faces.colour(kotlinx.serialization.json.JsonPrimitive(it), "$w color") }
        val ids = mutableSetOf<String>()
        var total = 0
        for (c in d.cards) {
            val cw = "$w, card \"${c.id}\""
            if (c.id.isBlank() || c.id.length > 64 || !LOCAL_ID.matches(c.id)) fail("$cw: card ids use a-z, 0-9 and -.")
            if (!ids.add(c.id)) fail("$w has the card \"${c.id}\" twice.")
            if (c.count !in 1..20) fail("$cw: count must be 1 to 20.")
            val t = c.text ?: fail("$cw needs its text.")
            if (t.isBlank() || t.length > io.github.amruthwo.justcards.core.TextCards.MAX_TEXT) fail("$cw: text is 1 to 200 characters.")
            if (c.suit != null || c.rank != null || c.label != null || c.face != null || c.back != null) fail("$cw: a text card has only text (and pick).")
            val blanks = io.github.amruthwo.justcards.core.TextCards.blanks(t)
            if (blanks > io.github.amruthwo.justcards.core.TextCards.MAX_BLANKS) fail("$cw has more than 3 blanks.")
            c.pick?.let { if (it !in 1..3) fail("$cw: pick must be 1 to 3.") }
            total += c.count
        }
        if (d.cards.isEmpty()) fail("$w has no cards.")
        if (total > MAX_TEXT_DECK_CARDS) fail("$w has more than $MAX_TEXT_DECK_CARDS cards.")
    }

    private fun checkGame(g: GameDef, decks: Map<String, DeckDef>, images: Map<String, ImageInfo>, m: Manifest) {
        val minor = m.format.substringAfter(".").toIntOrNull() ?: 0
        if (g.mode != "freestyle" && g.mode != "rules") fail("game.json: mode must be \"freestyle\" or \"rules\".")
        if (g.mode == "rules" && g.template == io.github.amruthwo.justcards.core.Blanks.TEMPLATE) return checkBlanks(g, decks, m, minor)
        if (g.mode == "rules" && g.template == Tricks.TEMPLATE) return checkTricks(g, m, minor)
        if (g.mode == "rules" && g.template == Patience.TEMPLATE) return checkSolitaire(g, m, minor, Patience.TEMPLATE, Patience.FEATURE) { Patience.problems(Patience.parts(it)) }
        if (g.mode == "rules" && g.template == Pairs.TEMPLATE) return checkSolitaire(g, m, minor, Pairs.TEMPLATE, Pairs.FEATURE) { Pairs.problems(Pairs.parts(it)) }
        val range = m.players?.let { it.min..it.max }
        if (g.mode == "rules" && g.template == Beating.TEMPLATE) return checkDealt(g, m, minor, Beating.TEMPLATE, Beating.FEATURE) { Beating.problems(Beating.parts(it), range ?: 2..5) }
        if (g.mode == "rules" && g.template == Sevens.TEMPLATE) return checkDealt(g, m, minor, Sevens.TEMPLATE, Sevens.FEATURE) { Sevens.problems(Sevens.parts(it), range ?: 3..8) }
        if (g.mode == "rules" && g.template == Sevens.TEMPLATE2) return checkDealt(g, m, minor, Sevens.TEMPLATE2, Sevens.FEATURE2, 6) { Sevens.problems(Sevens.parts(it), range ?: 3..8, Sevens.TEMPLATE2) }
        if (g.mode == "rules" && g.template == Rummy.TEMPLATE) return checkRummy(g, m, minor)
        if (g.mode == "rules" && g.decks.any { u -> decks[u.deck]?.text == true }) fail("game.json: ${Shedding.TEMPLATE} can't play with text decks.")
        if (g.mode == "rules") {
            if (minor < 1) fail("A game with rules needs \"format\": \"1.1\" in the manifest.")
            if (g.template != Shedding.TEMPLATE) fail(if (g.template == null) "game.json: a rules game needs a template, such as \"${Shedding.TEMPLATE}\"." else "This game uses the template \"${g.template}\", which needs a newer Just Cards.")
            if (Shedding.FEATURE !in m.requires) fail("The manifest must list \"${Shedding.FEATURE}\" in requires.")
            if (g.decks.any { it.deck == "builtin:tarot" || it.deck == Rummy.FIVE_SUIT }) fail("game.json: ${Shedding.TEMPLATE} plays with standard, Switcheroo or pack decks, not the tarot or five-suit deck.")
            val parts = try { Shedding.parts(g.parts) } catch (e: Exception) { fail("game.json parts: ${e.message?.substringBefore("\n") ?: "not readable"}") }
            // The ids the game's cards use, when every deck is known here.
            var ranks: MutableSet<String>? = mutableSetOf(); var suits: MutableSet<String>? = mutableSetOf(); var ids: MutableSet<String>? = mutableSetOf()
            for (u in g.decks) when {
                u.deck == "builtin:standard" -> {
                    ranks?.addAll((u.ranks ?: Faces.STANDARD_RANKS.filter { it != "joker" }) + if (u.jokers > 0) listOf("joker") else emptyList())
                    suits?.addAll(u.suits ?: Faces.STANDARD_SUITS.toList()); ids = null
                }
                u.deck == "builtin:switcheroo" -> {
                    ranks?.addAll((1..9).map { "$it" } + io.github.amruthwo.justcards.core.SwitchDeck.actions + listOf("wild", "wild4", "swap"))
                    suits?.addAll(io.github.amruthwo.justcards.core.SwitchDeck.colours)
                    ids?.addAll(io.github.amruthwo.justcards.core.SwitchDeck.cards().map { it.face!!.removePrefix("switch/") })
                }
                u.deck.startsWith("pack:") -> { ranks = null; suits = null; ids = null }
                else -> decks[u.deck]?.let { d -> ranks?.addAll(d.cards.mapNotNull { it.rank }); suits?.addAll(d.cards.mapNotNull { it.suit }); ids?.addAll(d.cards.map { it.id }) }
            }
            Shedding.problems(parts, ranks, suits, ids).firstOrNull()?.let { fail("game.json: $it") }
        } else if (g.template != null || g.parts != null) fail("game.json: template and parts are only for a rules game.")
        if (minor < 1 && g.deal.any { it.count.varies }) fail("Deal counts by players need \"format\": \"1.1\" in the manifest.")
        if (g.decks.isEmpty()) fail("game.json: the game needs at least one deck.")
        var cards = 0
        var textCards = 0
        for (u in g.decks) {
            if (u.copies !in 1..8) fail("game.json: copies must be 1 to 8.")
            val one = when {
                u.deck == "builtin:standard" -> {
                    if (u.jokers !in 0..2) fail("game.json: a standard deck has 0 to 2 jokers.")
                    u.ranks?.forEach { if (it !in Faces.STANDARD_RANKS || it == "joker") fail("game.json: \"$it\" isn't a standard rank.") }
                    u.suits?.forEach { if (it !in Faces.STANDARD_SUITS) fail("game.json: \"$it\" isn't a standard suit (S, H, D or C).") }
                    (u.ranks?.size ?: 13) * (u.suits?.size ?: 4) + u.jokers
                }
                u.deck == Rummy.FIVE_SUIT -> {
                    if (minor < 7) fail("The five-suit deck needs \"format\": \"1.7\" in the manifest.")
                    if (u.jokers !in 0..2) fail("game.json: a five-suit deck has 0 to 2 jokers.")
                    u.ranks?.forEach { if (it !in Faces.STANDARD_RANKS || it == "joker") fail("game.json: \"$it\" isn't a standard rank.") }
                    u.suits?.forEach { if (it !in Rummy.suits) fail("game.json: \"$it\" isn't one of the five suits (S, H, D, C or T).") }
                    (u.ranks?.size ?: 13) * (u.suits?.size ?: 5) + u.jokers
                }
                u.deck == "builtin:tarot" -> 78
                u.deck == "builtin:switcheroo" -> 104
                u.deck.startsWith("pack:") -> {
                    val ref = u.deck.removePrefix("pack:")
                    val (pid, did) = ref.split("/").let { if (it.size == 2) it[0] to it[1] else fail("game.json: \"${u.deck}\" must look like pack:owner.name/deck.") }
                    if (!ID.matches(pid) || !LOCAL_ID.matches(did)) fail("game.json: \"${u.deck}\" must look like pack:owner.name/deck.")
                    u.sha256?.let { if (!SHA.matches(it)) fail("game.json: sha256 must be 64 lowercase hex digits.") }
                    0
                }
                else -> decks[u.deck]?.cards?.sumOf { it.count } ?: fail("game.json uses the deck \"${u.deck}\", which isn't in the pack.")
            }
            if (decks[u.deck]?.text == true) textCards += one * u.copies else cards += one * u.copies
        }
        if (cards > MAX_GAME_CARDS) fail("game.json: the game has more than $MAX_GAME_CARDS cards.")
        if (textCards > MAX_TEXT_GAME_CARDS) fail("game.json: the game has more than $MAX_TEXT_GAME_CARDS text cards.")
        val reserved = setOf("deck", "discard", "table", "hands", "tokens")
        val zoneIds = mutableSetOf<String>()
        if (g.zones.size > MAX_ZONES) fail("game.json: at most $MAX_ZONES zones.")
        for (z in g.zones) {
            if (!LOCAL_ID.matches(z.id) || z.id in reserved) fail("game.json: zone \"${z.id}\" needs another id.")
            if (!zoneIds.add(z.id)) fail("game.json has the zone \"${z.id}\" twice.")
            if (z.kind !in listOf("pile", "row")) fail("game.json: zone \"${z.id}\" kind must be pile or row.")
            if (z.owner != null && z.owner != "each") fail("game.json: zone \"${z.id}\" owner must be \"each\" or left out.")
            if (z.visibility !in listOf("public", "owner", "hidden")) fail("game.json: zone \"${z.id}\" visibility must be public, owner or hidden.")
            if (z.layout !in listOf("stack", "spread", "fan")) fail("game.json: zone \"${z.id}\" layout must be stack, spread or fan.")
            z.name?.all?.forEach { if (it.length > 30) fail("game.json: zone names are at most 30 characters.") }
        }
        for (d in g.deal) {
            if (d.to !in listOf("hands", "discard", "table") && d.to !in zoneIds) fail("game.json deals to \"${d.to}\", which isn't a zone.")
            if ((d.count.n ?: 0) !in 0..MAX_GAME_CARDS || d.count.byPlayers.values.any { it !in 0..MAX_GAME_CARDS }) fail("game.json: a deal count must be 0 or more.")
            m.players?.let { r -> if (d.count.varies) for (n in r.min..r.max) if (d.count.byPlayers.keys.none { n in DealCount.range(it)!! }) fail("game.json: a deal count doesn't say how many for $n players.") }
        }
        if (g.deal.size > 20) fail("game.json: at most 20 deal steps.")
        if (g.turns.direction !in listOf("clockwise", "counterclockwise")) fail("game.json: turns direction must be clockwise or counterclockwise.")
        if (g.turns.first !in listOf("left-of-dealer", "dealer", "random")) fail("game.json: turns first must be left-of-dealer, dealer or random.")
        if (g.tokens.size > MAX_TOKENS) fail("game.json: at most $MAX_TOKENS kinds of token.")
        val tokenIds = mutableSetOf<String>()
        for (t in g.tokens) {
            if (!LOCAL_ID.matches(t.id) || !tokenIds.add(t.id)) fail("game.json: token ids must be unique and use a-z, 0-9 and -.")
            if (t.each !in 0..50 || t.shared !in 0..200) fail("game.json: token \"${t.id}\": each is 0 to 50, shared 0 to 200.")
            if (t.color == null && t.image == null) fail("game.json: token \"${t.id}\" needs a color or a picture.")
            t.color?.let { Faces.colour(kotlinx.serialization.json.JsonPrimitive(it), "game.json: token \"${t.id}\" color") }
            t.image?.let { if (it !in images) fail("game.json: token \"${t.id}\" uses \"$it\", which isn't a picture in the pack.") }
            t.name.all.forEach { if (it.isBlank() || it.length > 30) fail("game.json: token names are 1 to 30 characters.") }
        }
    }

    /** A trick-taking game (format 1.3): the standard deck, dealt by the template. */
    private fun checkTricks(g: GameDef, m: Manifest, minor: Int) {
        if (minor < 3) fail("A ${Tricks.TEMPLATE} game needs \"format\": \"1.3\" in the manifest.")
        if (Tricks.FEATURE !in m.requires) fail("The manifest must list \"${Tricks.FEATURE}\" in requires.")
        val d = g.decks.singleOrNull()
        if (d == null || d.deck != "builtin:standard" || d.copies != 1 || d.jokers != 0 || d.ranks != null || d.suits != null)
            fail("game.json: a ${Tricks.TEMPLATE} game plays with one standard deck, {\"deck\": \"builtin:standard\"} (take cards out with parts.remove).")
        if (g.zones.isNotEmpty() || g.deal.isNotEmpty() || g.tokens.isNotEmpty()) fail("game.json: a ${Tricks.TEMPLATE} game has no zones, deal or tokens: the template deals.")
        val parts = try { Tricks.parts(g.parts) } catch (e: Exception) { fail("game.json parts: ${e.message?.substringBefore("\n") ?: "not readable"}") }
        Tricks.problems(parts, m.players?.let { it.min..it.max } ?: 2..7).firstOrNull()?.let { fail("game.json: $it") }
    }

    /** A one-player solitaire (format 1.4): the standard deck, dealt by the template. */
    private fun checkSolitaire(g: GameDef, m: Manifest, minor: Int, template: String, feature: String, problems: (kotlinx.serialization.json.JsonObject?) -> List<String>) {
        if (minor < 4) fail("A $template game needs \"format\": \"1.4\" in the manifest.")
        if (feature !in m.requires) fail("The manifest must list \"$feature\" in requires.")
        val d = g.decks.singleOrNull()
        if (d == null || d.deck != "builtin:standard" || d.copies != 1 || d.jokers != 0 || d.ranks != null || d.suits != null)
            fail("game.json: a $template game plays with one standard deck, {\"deck\": \"builtin:standard\"}.")
        if (g.zones.isNotEmpty() || g.deal.isNotEmpty() || g.tokens.isNotEmpty()) fail("game.json: a $template game has no zones, deal or tokens: the template deals.")
        m.players?.let { if (it.min != 1 || it.max != 1) fail("players: a $template game is for one player (min 1, max 1).") }
        val found = try { problems(g.parts) } catch (e: Exception) { fail("game.json parts: ${e.message?.substringBefore("\n") ?: "not readable"}") }
        found.firstOrNull()?.let { fail("game.json: $it") }
    }

    /** A game for several players on one standard deck, dealt by the template (format 1.5: beating@1, sevens@1; 1.6: sevens@2). */
    private fun checkDealt(g: GameDef, m: Manifest, minor: Int, template: String, feature: String, since: Int = 5, problems: (kotlinx.serialization.json.JsonObject?) -> List<String>) {
        if (minor < since) fail("A $template game needs \"format\": \"1.$since\" in the manifest.")
        if (feature !in m.requires) fail("The manifest must list \"$feature\" in requires.")
        val d = g.decks.singleOrNull()
        if (d == null || d.deck != "builtin:standard" || d.copies != 1 || d.jokers != 0 || d.ranks != null || d.suits != null)
            fail("game.json: a $template game plays with one standard deck, {\"deck\": \"builtin:standard\"}.")
        if (g.zones.isNotEmpty() || g.deal.isNotEmpty() || g.tokens.isNotEmpty()) fail("game.json: a $template game has no zones, deal or tokens: the template deals.")
        val found = try { problems(g.parts) } catch (e: Exception) { fail("game.json parts: ${e.message?.substringBefore("\n") ?: "not readable"}") }
        found.firstOrNull()?.let { fail("game.json: $it") }
    }

    /** A rummy (format 1.7): the standard or the five-suit deck, as many copies as parts.deck says. */
    private fun checkRummy(g: GameDef, m: Manifest, minor: Int) {
        if (minor < 7) fail("A ${Rummy.TEMPLATE} game needs \"format\": \"1.7\" in the manifest.")
        if (Rummy.FEATURE !in m.requires) fail("The manifest must list \"${Rummy.FEATURE}\" in requires.")
        val range = m.players?.let { it.min..it.max } ?: fail("A ${Rummy.TEMPLATE} game needs players in the manifest.")
        val d = g.decks.singleOrNull()
        if (d == null || d.deck !in Rummy.decks || d.copies != 1 || d.jokers != 0 || d.ranks != null || d.suits != null)
            fail("game.json: a ${Rummy.TEMPLATE} game plays with {\"deck\": \"${Rummy.FIVE_SUIT}\"} or {\"deck\": \"builtin:standard\"} (copies, jokers and cards left out go in parts.deck).")
        if (g.zones.isNotEmpty() || g.deal.isNotEmpty() || g.tokens.isNotEmpty()) fail("game.json: a ${Rummy.TEMPLATE} game has no zones, deal or tokens: the template deals.")
        val parts = try { Rummy.parts(g.parts) } catch (e: Exception) { fail("game.json parts: ${e.message?.substringBefore("\n") ?: "not readable"}") }
        Rummy.problems(parts, range, d.deck).firstOrNull()?.let { fail("game.json: $it") }
    }

    /** A fill-in-the-blank game (format 1.2): its parts name the text decks for prompts and answers. */
    private fun checkBlanks(g: GameDef, decks: Map<String, DeckDef>, m: Manifest, minor: Int) {
        val t = io.github.amruthwo.justcards.core.Blanks
        if (minor < 2) fail("A ${t.TEMPLATE} game needs \"format\": \"1.2\" in the manifest.")
        if (t.FEATURE !in m.requires) fail("The manifest must list \"${t.FEATURE}\" in requires.")
        if (g.decks.isNotEmpty() || g.zones.isNotEmpty() || g.deal.isNotEmpty() || g.tokens.isNotEmpty())
            fail("game.json: a ${t.TEMPLATE} game names its decks in parts (prompts, answers) and has no decks, zones, deal or tokens.")
        val parts = try { t.parts(g.parts) } catch (e: Exception) { fail("game.json parts: ${e.message?.substringBefore("\n") ?: "not readable"}") }
        val text = decks.filterValues { it.text }.mapValues { (_, d) -> d.cards.sumOf { it.count } }
        t.problems(parts, text).firstOrNull()?.let { fail("game.json: $it") }
        val total = (parts.prompts + parts.answers).distinct().sumOf { text.getValue(it) }
        if (total > MAX_TEXT_GAME_CARDS) fail("game.json: the game has more than $MAX_TEXT_GAME_CARDS text cards.")
        m.players?.let { if (it.min < 3) fail("A ${t.TEMPLATE} game needs at least 3 players.") }
    }
}
