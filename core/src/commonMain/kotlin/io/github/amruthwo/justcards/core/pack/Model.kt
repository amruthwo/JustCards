// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * The parts of a `.jcdx` pack, as docs/jcdx-format.md (version 1.2) describes them. Unknown fields are ignored when
 * reading. Faces stay as JSON ([CardDef.face], [DeckDef.styles]) because a style's blanks are free-form; [Faces]
 * reads them.
 */

/** Text in one language, or translations by language tag. */
@Serializable(with = TextSerializer::class)
data class Text(val plain: String? = null, val byLang: Map<String, String> = emptyMap()) {
    /** The text in [lang], else [fallback], else any. */
    fun get(lang: String, fallback: String): String =
        plain ?: byLang[lang] ?: byLang[lang.substringBefore('-')] ?: byLang[fallback] ?: byLang.values.firstOrNull() ?: ""

    val all: List<String> get() = listOfNotNull(plain) + byLang.values

    companion object {
        fun of(s: String) = Text(s)
    }
}

object TextSerializer : KSerializer<Text> {
    override val descriptor: SerialDescriptor = JsonElement.serializer().descriptor
    override fun deserialize(decoder: Decoder): Text {
        val e = (decoder as JsonDecoder).decodeJsonElement()
        return when (e) {
            is JsonPrimitive -> if (e.isString) Text(e.content) else throw IllegalArgumentException("text must be a string")
            is JsonObject -> Text(null, e.mapValues { (_, v) -> v.jsonPrimitive.also { require(it.isString) { "translations must be strings" } }.content })
            else -> throw IllegalArgumentException("text must be a string or translations")
        }
    }
    override fun serialize(encoder: Encoder, value: Text) {
        val e = value.plain?.let(::JsonPrimitive) ?: JsonObject(value.byLang.mapValues { JsonPrimitive(it.value) })
        (encoder as JsonEncoder).encodeJsonElement(e)
    }
}

@Serializable
data class Author(val name: String, val url: String? = null)

@Serializable
data class PlayerRange(val min: Int, val max: Int)

@Serializable
data class FileEntry(val sha256: String, val size: Long)

@Serializable
data class BasedOn(val id: String, val version: Int, val author: String? = null)

@Serializable
data class Credit(
    val files: List<String>,
    val title: String? = null,
    val author: String? = null,
    val source: String? = null,
    val license: String? = null,
    val changes: String? = null,
)

@Serializable
data class Manifest(
    val format: String,
    val kind: String,
    val id: String,
    val version: Int,
    val versionName: String? = null,
    val name: Text,
    val summary: Text? = null,
    val language: String,
    val author: Author,
    val license: String,
    val players: PlayerRange? = null,
    val audience: String,
    val tags: List<String> = emptyList(),
    val minutes: Int? = null,
    val basedOn: BasedOn? = null,
    val requires: List<String> = emptyList(),
    val thumbnail: String? = null,
    val credits: List<Credit> = emptyList(),
    val files: Map<String, FileEntry>,
) {
    companion object {
        const val GAME = "game"
        const val DECK = "deck"
        val audiences = listOf("kids", "mixed", "adults")
    }
}

@Serializable
data class Shape(val width: Double = 250.0, val height: Double = 350.0, val radius: Double = 16.0) {
    /** The same proportions as the app's own cards (250 x 350), so it fills a card's space. */
    val standard: Boolean get() = kotlin.math.abs(width * 350.0 - height * 250.0) < 0.01 * width * 350.0
}

/** A suit. The 1.0 spelling `colour` is still read (format 1.1 writes `color`). */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SuitDef(val id: String, val name: Text, @JsonNames("colour") val color: String, val symbol: String)

@Serializable
data class RankDef(val id: String, val name: Text? = null, val label: String, val value: Int = 0)

@Serializable
data class SymbolDef(val path: String, val viewBox: List<Double> = listOf(0.0, 0.0, 100.0, 100.0))

@Serializable
data class SheetDef(val columns: Int, val rows: Int)

@Serializable
data class CardDef(
    val id: String,
    val suit: String? = null,
    val rank: String? = null,
    val label: String? = null,
    val corner: Boolean = true,
    val name: Text? = null,
    val count: Int = 1,
    /** The card's face; every card of a picture deck has one, a text deck's cards don't. */
    val face: JsonObject? = null,
    val back: JsonObject? = null,
    /** A text card's words (format 1.2, a deck with kind "text"): 1 to 200 characters, blanks as ____. */
    val text: String? = null,
    /** How many answers a text prompt takes, when that isn't its number of blanks. */
    val pick: Int? = null,
)

@Serializable
data class DeckDef(
    val id: String,
    val name: Text,
    val shape: Shape = Shape(),
    val suits: List<SuitDef> = emptyList(),
    val ranks: List<RankDef> = emptyList(),
    val symbols: Map<String, SymbolDef> = emptyMap(),
    val styles: Map<String, JsonObject> = emptyMap(),
    val sheets: Map<String, SheetDef> = emptyMap(),
    val back: JsonObject = JsonObject(mapOf("style" to JsonPrimitive("builtin"))),
    val cards: List<CardDef>,
    /** "text" for a deck of text cards (format 1.2, `cards:text@1`); left out for picture cards. */
    val kind: String? = null,
    /** A text deck's prompt color (#RRGGBB), in place of the game's own. */
    @OptIn(ExperimentalSerializationApi::class) @JsonNames("colour") val color: String? = null,
) {
    val text: Boolean get() = kind == TEXT

    companion object {
        const val TEXT = "text"
    }
}

/** One entry of game.json's `decks`: a built-in deck, one of this pack's, or one from another pack. */
@Serializable
data class DeckUse(
    val deck: String,
    val jokers: Int = 0,
    val copies: Int = 1,
    val ranks: List<String>? = null,
    val suits: List<String>? = null,
    val version: Int? = null,
    val sha256: String? = null,
)

@Serializable
data class ZoneDef(
    val id: String,
    val name: Text? = null,
    val kind: String = "pile",
    val owner: String? = null,
    val visibility: String = "public",
    val layout: String = "stack",
)

/**
 * A deal step's count: a number, "all" ([n] null), or (format 1.1) numbers by how many players there are, keyed
 * "2", "3-4" or "5+" ([byPlayers]).
 */
@Serializable(with = DealCountSerializer::class)
data class DealCount(val n: Int?, val byPlayers: Map<String, Int> = emptyMap()) {
    val all get() = n == null && byPlayers.isEmpty()
    val varies get() = byPlayers.isNotEmpty()

    /** How many for [players] players: null means the whole deck; a count with no key for them gives 0. */
    fun forPlayers(players: Int): Int? = if (!varies) n else byPlayers.entries.firstOrNull { (k, _) -> players in range(k)!! }?.value ?: 0

    companion object {
        /** The players a key covers, or null if it isn't "N", "N-M" or "N+". */
        fun range(key: String): IntRange? = when {
            key.endsWith("+") -> key.dropLast(1).toIntOrNull()?.let { it..99 }
            "-" in key -> key.split("-").let { p -> if (p.size != 2) null else p[0].toIntOrNull()?.let { a -> p[1].toIntOrNull()?.let { b -> if (a <= b) a..b else null } } }
            else -> key.toIntOrNull()?.let { it..it }
        }
    }
}

object DealCountSerializer : KSerializer<DealCount> {
    override val descriptor: SerialDescriptor = JsonElement.serializer().descriptor
    override fun deserialize(decoder: Decoder): DealCount {
        val e = (decoder as JsonDecoder).decodeJsonElement()
        if (e is JsonObject) {
            val m = e.mapValues { (k, v) ->
                require(DealCount.range(k) != null) { "a deal count key must be a number of players such as \"2\", \"3-4\" or \"5+\", not \"$k\"" }
                (v as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull() ?: throw IllegalArgumentException("deal counts by players must be whole numbers")
            }
            require(m.isNotEmpty()) { "a deal count by players needs at least one entry" }
            return DealCount(null, m)
        }
        val p = e as? JsonPrimitive ?: throw IllegalArgumentException("count must be a number, \"all\", or numbers by players")
        if (p.isString) { require(p.content == "all") { "count must be a number or \"all\"" }; return DealCount(null) }
        return DealCount(p.content.toIntOrNull() ?: throw IllegalArgumentException("count must be a whole number"))
    }
    override fun serialize(encoder: Encoder, value: DealCount) = (encoder as JsonEncoder).encodeJsonElement(when {
        value.varies -> JsonObject(value.byPlayers.mapValues { JsonPrimitive(it.value) })
        else -> value.n?.let(::JsonPrimitive) ?: JsonPrimitive("all")
    })
}

@Serializable
data class DealStep(val to: String, val count: DealCount, val faceUp: Boolean = false)

@Serializable
data class TurnsDef(val show: Boolean = false, val direction: String = "clockwise", val first: String = "left-of-dealer")

@Serializable
data class ScoreDef(val show: Boolean = false, val start: Int = 0, val goal: Int? = null, val lowWins: Boolean = false)

@Serializable
data class TokenDef(
    val id: String,
    val name: Text,
    @OptIn(ExperimentalSerializationApi::class) @JsonNames("colour") val color: String? = null,
    val image: String? = null,
    val each: Int = 0,
    val shared: Int = 0,
)

@Serializable
data class GameDef(
    /** "freestyle", or (format 1.1) "rules" with a [template] and its [parts]. */
    val mode: String,
    val template: String? = null,
    val parts: JsonObject? = null,
    /** The decks the game is dealt from. A blanks@1 game names its text decks in its parts instead. */
    val decks: List<DeckUse> = emptyList(),
    val zones: List<ZoneDef> = emptyList(),
    val deal: List<DealStep> = emptyList(),
    val turns: TurnsDef = TurnsDef(),
    val score: ScoreDef = ScoreDef(),
    val tokens: List<TokenDef> = emptyList(),
)

/**
 * A pack that passed every check: its manifest, game, decks and rule sheets, plus the raw files so they can be
 * served and stored. [key] names this exact content (the first 16 hex digits of the manifest's SHA-256): two packs
 * with the same key are identical, file for file.
 */
class Pack(
    val key: String,
    val manifest: Manifest,
    val game: GameDef?,
    val decks: Map<String, DeckDef>,
    val rules: Map<String, String>,
    val files: Map<String, ByteArray>,
) {
    val id get() = manifest.id
    val lang get() = manifest.language
    fun name(lang: String = this.lang) = manifest.name.get(lang, this.lang)
    /** The game id this pack runs under ([io.github.amruthwo.justcards.core.Games.byId]). */
    val gameId get() = "pack:$key"
}
