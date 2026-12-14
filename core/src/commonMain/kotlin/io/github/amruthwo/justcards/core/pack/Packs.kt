// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import io.github.amruthwo.justcards.core.Game

/**
 * The packs this device has, so games and card names can find them. The host (Android or devhost) registers what it
 * has stored; guests never need it, since the host sends them [DrawDeck]s. Thread-safe by replacing whole maps.
 */
object Packs {
    /** The deck id of a pack's tokens, which can't clash with a real deck (deck ids have no underscore). */
    const val TOKENS = "_tokens"

    private var byKey: Map<String, Pack> = emptyMap()
    private var games: Map<String, Game> = emptyMap()
    private var names: Map<String, String> = emptyMap()
    private var drawn: Map<String, DrawDeck> = emptyMap()

    fun all(): List<Pack> = byKey.values.toList()
    fun get(key: String): Pack? = byKey[key]

    /** The newest version of pack [id] here. */
    fun latest(id: String): Pack? = byKey.values.filter { it.id == id }.maxByOrNull { it.manifest.version }

    fun register(p: Pack) {
        byKey = byKey + (p.key to p)
        names = names + namesOf(p)
        games = games - p.key
        drawn = drawn.filterKeys { !it.startsWith("${p.key}/") }
    }

    fun unregister(key: String) {
        byKey = byKey - key
        games = games - key
        names = names.filterKeys { !it.startsWith("pack/$key/") }
        drawn = drawn.filterKeys { !it.startsWith("$key/") }
    }

    fun clear() { byKey = emptyMap(); games = emptyMap(); names = emptyMap(); drawn = emptyMap(); backs = emptyMap() }

    /** The game for pack [key], or null if this device doesn't have it (or a deck it needs). */
    fun game(key: String): Game? {
        games[key]?.let { return it }
        val p = byKey[key] ?: return null
        if (missing(p).isNotEmpty()) return null
        val g: Game = if (p.game?.mode == "rules") SheddingGame(p) else CustomGame(p)
        return g.also { games = games + (key to it) }
    }

    /** The games of every pack here that can be played (newest version of each). */
    fun games(): List<Game> = byKey.values.groupBy { it.id }.values.mapNotNull { v -> v.maxBy { it.manifest.version }.let { game(it.key) } }

    /** Decks from other packs that [p]'s game needs and this device doesn't have, as "owner.name/deck". */
    fun missing(p: Pack): List<String> =
        p.game?.decks.orEmpty().filter { it.deck.startsWith("pack:") && deckFor(p, it) == null }.map { it.deck.removePrefix("pack:") }

    /** The pack and deck a game's deck entry names, if this device has it: one of [p]'s own, or another pack's. */
    fun deckFor(p: Pack, use: DeckUse): Pair<Pack, DeckDef>? {
        if (use.deck.startsWith("builtin:")) return null
        if (!use.deck.startsWith("pack:")) return p.decks[use.deck]?.let { p to it }
        val (pid, did) = use.deck.removePrefix("pack:").split("/").let { it[0] to it.getOrElse(1) { "" } }
        val candidates = byKey.values.filter { it.id == pid && it.manifest.version >= (use.version ?: 0) && did in it.decks }
            .filter { c -> use.sha256 == null || c.manifest.files["decks/$did.json"]?.sha256 == use.sha256 }
        val best = candidates.maxByOrNull { it.manifest.version } ?: return null
        return best to best.decks.getValue(did)
    }

    /**
     * Which back a face-down pack card shows: "pack/<key>/<deck>/<card>" if the card has its own back,
     * "pack/<key>/<deck>" if its deck has one, or null for the theme's back.
     */
    fun backOf(face: String): String? {
        if (!face.startsWith("pack/")) return null
        backs[face]?.let { return it.ifEmpty { null } }
        val (_, key, deckId, cardId) = face.split("/").takeIf { it.size == 4 } ?: return null
        val d = (byKey[key] ?: return null).decks[deckId] // not cached until the pack is here
        val builtin = { o: kotlinx.serialization.json.JsonObject -> (o["style"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "builtin" && o.size == 1 }
        val ref = when {
            d == null -> null
            d.cards.firstOrNull { it.id == cardId }?.back?.let { !builtin(it) } == true -> face
            !builtin(d.back) -> "pack/$key/$deckId"
            // The theme's back, drawn at the deck's own shape (a tarot deck): the shape shows anyway, so naming
            // the deck gives nothing away.
            !d.shape.standard -> "pack/$key/$deckId"
            else -> null
        }
        backs = backs + (face to (ref ?: ""))
        return ref
    }
    private var backs = mapOf<String, String>()

    /** A pack card's name from its face "pack/<key>/<deck>/<card>", or null if unknown here. */
    fun cardName(face: String): String? = names[face]

    /** Deck [deckId] of pack [key] ready to draw, or null. [Packs.TOKENS] gives the pack's tokens. */
    fun drawDeck(key: String, deckId: String): DrawDeck? {
        drawn["$key/$deckId"]?.let { return it }
        val p = byKey[key] ?: return null
        val d = if (deckId == TOKENS) tokenDeck(p) else p.decks[deckId]?.let { Faces(it, images(p), p.lang, p.lang).deck() }
        return d?.also { drawn = drawn + ("$key/$deckId" to it) }
    }

    private fun images(p: Pack): Map<String, ImageInfo> =
        p.files.filterKeys { it.startsWith("img/") }.mapNotNull { (k, v) -> ImageInfo.of(v)?.let { k to it } }.toMap()

    /** Tokens drawn as round chips with their name, on a card-sized face. */
    private fun tokenDeck(p: Pack): DrawDeck {
        val shape = Shape()
        val cards = p.game?.tokens.orEmpty().map { t ->
            val name = t.name.get(p.lang, p.lang)
            val els = buildList {
                if (t.image != null) {
                    val info = p.files[t.image]?.let { ImageInfo.of(it) }
                    add(DrawElement("image", 25.0, 75.0, 200.0, 200.0, image = t.image, fit = "contain", pw = info?.width ?: 0, ph = info?.height ?: 0))
                }
                else {
                    add(DrawElement("ellipse", 25.0, 75.0, 200.0, 200.0, fill = t.color, stroke = "#00000040", strokeWidth = 6.0))
                    add(DrawElement("ellipse", 55.0, 105.0, 140.0, 140.0, stroke = "#FFFFFF99", strokeWidth = 6.0))
                }
                add(DrawElement("text", 125.0, 320.0, text = name, size = 30.0, align = "centre", font = "body", weight = "bold", maxWidth = 220.0))
            }
            DrawCard(t.id, name, null, DrawFace(null, els))
        }
        return DrawDeck(TOKENS, "Tokens", shape, null, cards)
    }

    private fun namesOf(p: Pack): Map<String, String> = buildMap {
        for (d in p.decks.values) {
            val f = Faces(d, emptyMap(), p.lang, p.lang)
            for (c in d.cards) put("pack/${p.key}/${d.id}/${c.id}", f.cardName(c))
        }
        for (t in p.game?.tokens.orEmpty()) put("pack/${p.key}/$TOKENS/${t.id}", t.name.get(p.lang, p.lang))
    }
}
