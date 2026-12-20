// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalSerializationApi::class)

package io.github.amruthwo.justcards.core.pack

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A deck made ready to draw: every card's face with styles filled in, symbols turned into paths, pictures named by
 * their path in the pack, and the text in one language. The host sends this to clients (GET /packs/<key>/deck/<id>.json),
 * so the web page and Android draw the same thing without knowing the pack format. Coordinates are in [shape] units.
 */
@Serializable
data class DrawDeck(val id: String, val name: String, val shape: Shape, val back: DrawFace?, val cards: List<DrawCard>)

@Serializable
data class DrawCard(
    val id: String,
    val name: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val corner: DrawCorner? = null,
    val face: DrawFace,
    /** This card's own back, when it has one (rare: it shows which card is face down). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val back: DrawFace? = null,
)

/**
 * The corner index the app adds: [label] (a rank's label or the card's own), and a suit symbol: [suit] for one of
 * the four standard suits (drawn with the app's own symbol and colors), or [path] in [viewBox] colored [colour].
 */
@Serializable
data class DrawCorner(
    val label: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val suit: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val path: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val viewBox: List<Double>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val colour: String? = null,
)

@Serializable
data class DrawFace(
    @EncodeDefault(EncodeDefault.Mode.NEVER) val background: String? = null,
    val elements: List<DrawElement> = emptyList(),
)

/**
 * One thing drawn on a card. [type] is rect, ellipse, path, text, image or pips; the other fields are those of
 * docs/jcdx-format.md section 5.2. A symbol element arrives as a path. An image names a pack file in [image]; a sheet
 * cell gives [cell] and the sheet's [columns] and [rows]. Pips give [value] (1 to 10) and the suit as in [DrawCorner].
 */
@Serializable
data class DrawElement(
    val type: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val x: Double = 0.0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val y: Double = 0.0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val w: Double = 0.0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val h: Double = 0.0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val radius: Double = 0.0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val fill: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val stroke: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val strokeWidth: Double = 0.0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val path: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val viewBox: List<Double>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val text: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val size: Double = 0.0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val align: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val font: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val weight: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val maxWidth: Double = 0.0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val rotate: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val image: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val cell: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val columns: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val rows: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val fit: String? = null,
    /** The picture's size in pixels (the whole sheet for a cell). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val pw: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val ph: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val value: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val suit: String? = null,
)

class PackError(message: String) : Exception(message)

/** Turns a deck's JSON faces into [DrawDeck]s, checking every reference on the way. */
class Faces(private val deck: DeckDef, private val images: Map<String, ImageInfo>, private val lang: String, private val fallback: String) {
    private val suits = deck.suits.associateBy { it.id }
    private val ranks = deck.ranks.associateBy { it.id }

    fun deck(): DrawDeck = DrawDeck(
        deck.id, deck.name.get(lang, fallback), deck.shape,
        builtinOr(deck.back, "the deck's back") { face(it, null, "the deck's back") },
        // A text deck's cards are drawn from their words (TextCards), not from faces.
        if (deck.text) emptyList() else deck.cards.map { card(it) },
    )

    private fun builtinOr(face: JsonObject, where: String, f: (JsonObject) -> DrawFace): DrawFace? =
        if ((face["style"] as? JsonPrimitive)?.content == "builtin") { if (face.size != 1) throw PackError("$where: a built-in back takes nothing else"); null } else f(face)

    fun card(c: CardDef): DrawCard {
        val where = "card \"${c.id}\""
        val label = cornerLabel(c)
        val corner = if (!c.corner || label == null) null else {
            val s = c.suit
            when {
                s == null -> DrawCorner(label)
                s in STANDARD_SUITS -> DrawCorner(label, suit = s)
                else -> suits.getValue(s).let { sd -> deck.symbols.getValue(sd.symbol).let { DrawCorner(label, path = it.path, viewBox = it.viewBox, colour = sd.color) } }
            }
        }
        return DrawCard(c.id, cardName(c), corner, face(c.face ?: throw PackError("$where needs a face"), c, where), c.back?.let { b -> builtinOr(b, "$where back") { face(it, c, "$where back") } })
    }

    private fun cornerLabel(c: CardDef): String? = c.label ?: c.rank?.let { r ->
        ranks[r]?.label ?: if (r == "joker") "★" else r
    }

    fun cardName(c: CardDef): String {
        c.name?.let { return it.get(lang, fallback) }
        c.text?.let { return it }
        if (c.rank == "joker") return "Joker"
        // A rank the deck defines itself is named by the deck (or its label), even if its id is a standard one.
        val r = c.rank?.let { ranks[it]?.let { d -> d.name?.get(lang, fallback) ?: d.label } ?: STANDARD_RANK_NAMES[it] ?: it }
        val s = c.suit?.let { suits[it]?.name?.get(lang, fallback) ?: STANDARD_SUIT_NAMES[it] }
        return when {
            r != null && s != null -> "$r of $s"
            r != null -> r
            s != null -> s
            else -> c.label ?: c.id
        }
    }

    /** A face from its JSON: a picture, a drawing, or a style with blanks. [c] is null for backs. */
    fun face(o: JsonObject, c: CardDef?, where: String): DrawFace {
        val style = (o["style"] as? JsonPrimitive)?.content
        if (style != null) {
            val s = deck.styles[style] ?: throw PackError("$where uses the style \"$style\", which the deck doesn't have")
            if (s["style"] != null) throw PackError("style \"$style\" may not use another style")
            val filled = fill(s, blanks(o, c, where), "$where (style \"$style\")") as JsonObject
            return drawing(filled, c, "$where (style \"$style\")")
        }
        if (o["image"] != null && o["elements"] == null) {
            val img = image(o, where)
            return DrawFace(null, listOf(img.copy(x = 0.0, y = 0.0, w = deck.shape.width, h = deck.shape.height, fit = "cover")))
        }
        return drawing(o, c, where)
    }

    private fun blanks(o: JsonObject, c: CardDef?, where: String): Map<String, String> {
        val m = mutableMapOf<String, String>()
        if (c != null) {
            m["name"] = cardName(c)
            cornerLabel(c)?.let { m["label"] = it }
            c.rank?.let { r ->
                m["rank.label"] = ranks[r]?.label ?: if (r == "joker") "★" else r
                m["rank.name"] = ranks[r]?.let { d -> d.name?.get(lang, fallback) ?: d.label } ?: STANDARD_RANK_NAMES[r] ?: r
            }
            c.suit?.let { s ->
                val sd = suits[s]
                m["suit.name"] = sd?.name?.get(lang, fallback) ?: STANDARD_SUIT_NAMES[s] ?: s
                // "suit.colour" is the 1.0 spelling, still filled in for older packs.
                m["suit.color"] = sd?.color ?: STANDARD_SUIT_COLOURS.getValue(s)
                m["suit.colour"] = m.getValue("suit.color")
                m["suit.symbol"] = s
            }
        }
        for ((k, v) in o) if (k != "style") {
            val p = v as? JsonPrimitive ?: throw PackError("$where: the blank \"$k\" must be text")
            m[k] = p.content
        }
        return m
    }

    private fun fill(e: JsonElement, blanks: Map<String, String>, where: String): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { fill(it.value, blanks, where) })
        is JsonArray -> JsonArray(e.map { fill(it, blanks, where) })
        is JsonPrimitive -> if (!e.isString || '{' !in e.content) e else JsonPrimitive(BLANK.replace(e.content) { m ->
            blanks[m.groupValues[1]] ?: throw PackError("$where: nothing fills the blank {${m.groupValues[1]}}")
        })
        JsonNull -> e
    }

    private fun drawing(o: JsonObject, c: CardDef?, where: String): DrawFace {
        val bg = o["background"]?.let { colour(it, "$where background") }
        val els = (o["elements"] ?: JsonArray(emptyList())) as? JsonArray ?: throw PackError("$where: elements must be a list")
        if (els.size > MAX_ELEMENTS) throw PackError("$where has more than $MAX_ELEMENTS elements")
        return DrawFace(bg, els.mapIndexed { i, el -> element(el as? JsonObject ?: throw PackError("$where: element ${i + 1} is not an object"), c, "$where, element ${i + 1}") })
    }

    private fun element(o: JsonObject, c: CardDef?, where: String): DrawElement {
        fun num(k: String, d: Double = 0.0): Double {
            val p = o[k] ?: return d
            val v = (p as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull() ?: throw PackError("$where: \"$k\" must be a number")
            if (!v.isFinite() || v < -10000 || v > 10000) throw PackError("$where: \"$k\" is out of range")
            return v
        }
        fun str(k: String): String? = o[k]?.let { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: throw PackError("$where: \"$k\" must be text") }
        fun col(k: String) = o[k]?.let { colour(it, "$where \"$k\"") }
        fun box() = listOf(num("x"), num("y"), num("w"), num("h"))
        fun rotate(): Int = num("rotate").toInt().also { if (it != 0 && it != 180) throw PackError("$where: rotate must be 0 or 180") }
        val type = str("type") ?: throw PackError("$where has no type")
        return when (type) {
            "rect", "ellipse" -> box().let { (x, y, w, h) -> DrawElement(type, x, y, w, h, radius = num("radius"), fill = col("fill"), stroke = col("stroke"), strokeWidth = num("strokeWidth")) }
            "path" -> {
                val d = path(str("path") ?: throw PackError("$where has no path"), where)
                val vb = o["viewBox"]?.let { viewBox(it, where) }
                val (x, y, w, h) = box()
                DrawElement(type, x, y, w, h, fill = col("fill"), stroke = col("stroke"), strokeWidth = num("strokeWidth"), path = d, viewBox = vb)
            }
            "symbol" -> {
                val name = str("name") ?: throw PackError("$where has no symbol name")
                val (x, y, w, h) = box()
                val explicit = col("fill")
                when {
                    name in STANDARD_SUITS -> DrawElement("path", x, y, w, h, fill = explicit, suit = name, rotate = rotate())
                    suits[name] != null -> suits.getValue(name).let { sd ->
                        val sym = deck.symbols.getValue(sd.symbol)
                        DrawElement("path", x, y, w, h, fill = explicit ?: sd.color, path = sym.path, viewBox = sym.viewBox, rotate = rotate())
                    }
                    deck.symbols[name] != null -> deck.symbols.getValue(name).let { DrawElement("path", x, y, w, h, fill = explicit ?: "#000000", path = it.path, viewBox = it.viewBox, rotate = rotate()) }
                    else -> throw PackError("$where uses the symbol \"$name\", which the deck doesn't have")
                }
            }
            "text" -> {
                val t = o["text"]?.let { e -> textOf(e, "$where text") } ?: throw PackError("$where has no text")
                if (t.length > MAX_TEXT) throw PackError("$where: text longer than $MAX_TEXT characters")
                // "centre" is the 1.0 spelling. Drawn decks keep "centre" on the wire, which every client knows.
                val align = (str("align") ?: "start").let { if (it == "center") "centre" else it }
                if (align !in listOf("start", "centre", "end")) throw PackError("$where: align must be start, center or end")
                val font = str("font")?.also { if (it !in listOf("display", "body")) throw PackError("$where: font must be display or body") }
                val weight = str("weight")?.also { if (it !in listOf("normal", "bold")) throw PackError("$where: weight must be normal or bold") }
                val size = num("size", 24.0).also { if (it <= 0) throw PackError("$where: size must be above 0") }
                DrawElement(type, num("x"), num("y"), text = t, size = size, align = align, font = font, weight = weight, fill = col("color") ?: col("colour"), maxWidth = num("maxWidth"), rotate = rotate())
            }
            "image" -> {
                val fit = str("fit") ?: "cover"
                if (fit !in listOf("cover", "contain")) throw PackError("$where: fit must be cover or contain")
                box().let { (x, y, w, h) -> image(o, where).copy(x = x, y = y, w = w, h = h, fit = fit) }
            }
            "pips" -> {
                val card = c ?: throw PackError("$where: pips need a card")
                val v = card.rank?.let { r -> ranks[r]?.value ?: STANDARD_RANK_VALUES[r] } ?: 0
                if (v !in 1..10) throw PackError("$where: pips need a rank from 1 to 10")
                val s = card.suit ?: throw PackError("$where: pips need a suit")
                val area = if (o["area"] == null) listOf(0.0, 0.0, deck.shape.width, deck.shape.height) else (o["area"] as? JsonObject)?.let { a ->
                    listOf("x", "y", "w", "h").map { k -> (a[k] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: throw PackError("$where: area needs x, y, w and h") }
                } ?: throw PackError("$where: area needs x, y, w and h")
                if (s in STANDARD_SUITS) DrawElement(type, area[0], area[1], area[2], area[3], value = v, suit = s)
                else suits.getValue(s).let { sd -> deck.symbols.getValue(sd.symbol).let { DrawElement(type, area[0], area[1], area[2], area[3], value = v, path = it.path, viewBox = it.viewBox, fill = sd.color) } }
            }
            else -> throw PackError("$where: unknown element type \"$type\"")
        }
    }

    private fun textOf(e: JsonElement, where: String): String = when {
        e is JsonPrimitive && e.isString -> e.content
        e is JsonObject -> Text(null, e.mapValues { (it.value as? JsonPrimitive)?.content ?: throw PackError("$where: translations must be text") }).get(lang, fallback)
        else -> throw PackError("$where must be text")
    }

    private fun image(o: JsonObject, where: String): DrawElement {
        val path = (o["image"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw PackError("$where: image must be a file path")
        val info = images[path] ?: throw PackError("$where uses the picture \"$path\", which isn't in the pack")
        val cell = o["cell"]?.let { (it as? JsonPrimitive)?.content?.toIntOrNull() ?: throw PackError("$where: cell must be a whole number") }
        if (cell == null) return DrawElement("image", image = path, pw = info.width, ph = info.height)
        val sheet = deck.sheets[path] ?: throw PackError("$where uses a cell of \"$path\", which the deck doesn't declare as a sheet")
        if (cell !in 0 until sheet.columns * sheet.rows) throw PackError("$where: cell $cell is outside the sheet")
        return DrawElement("image", image = path, cell = cell, columns = sheet.columns, rows = sheet.rows, pw = info.width, ph = info.height)
    }

    companion object {
        val STANDARD_SUITS = setOf("S", "H", "D", "C")
        val STANDARD_RANKS = listOf("A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "joker")
        val STANDARD_SUIT_NAMES = mapOf("S" to "Spades", "H" to "Hearts", "D" to "Diamonds", "C" to "Clubs")
        val STANDARD_SUIT_COLOURS = mapOf("S" to "#1C1B1F", "H" to "#C62828", "D" to "#C62828", "C" to "#1C1B1F")
        val STANDARD_RANK_NAMES = mapOf("A" to "Ace", "J" to "Jack", "Q" to "Queen", "K" to "King", "joker" to "Joker",
            "2" to "Two", "3" to "Three", "4" to "Four", "5" to "Five", "6" to "Six", "7" to "Seven", "8" to "Eight", "9" to "Nine", "10" to "Ten")
        val STANDARD_RANK_VALUES = mapOf("A" to 1, "2" to 2, "3" to 3, "4" to 4, "5" to 5, "6" to 6, "7" to 7, "8" to 8, "9" to 9, "10" to 10, "J" to 11, "Q" to 12, "K" to 13)
        const val MAX_ELEMENTS = 200
        const val MAX_TEXT = 200
        const val MAX_PATH = 8000
        private val BLANK = Regex("\\{([a-z0-9._-]+)\\}", RegexOption.IGNORE_CASE)
        private val COLOUR = Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")
        private val PATH_OK = Regex("[MmLlHhVvCcSsQqTtAaZz0-9eE.,+\\- \\n\\t]*")

        fun colour(e: JsonElement, where: String): String {
            val s = (e as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (s == null || !COLOUR.matches(s)) throw PackError("$where must be a color like #1A2B3C")
            return s
        }

        fun path(d: String, where: String): String {
            if (d.length > MAX_PATH) throw PackError("$where: path longer than $MAX_PATH characters")
            if (!PATH_OK.matches(d)) throw PackError("$where: a path may only hold the letters MLHVCSQTAZ and numbers")
            return d
        }

        fun viewBox(e: JsonElement, where: String): List<Double> {
            val l = (e as? JsonArray)?.map { (it as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN }
            if (l == null || l.size != 4 || l.any { !it.isFinite() } || l[2] <= 0 || l[3] <= 0) throw PackError("$where: viewBox must be four numbers [x, y, width, height]")
            return l
        }
    }
}
