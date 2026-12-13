// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import kotlinx.serialization.KSerializer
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
 * The parts of a `.jcdx` pack, as docs/jcdx-format.md (version 1.0) describes them. Unknown fields are ignored when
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

@Serializable
data class SuitDef(val id: String, val name: Text, val colour: String, val symbol: String)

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
    val face: JsonObject,
    val back: JsonObject? = null,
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
)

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

@Serializable(with = DealCountSerializer::class)
data class DealCount(val n: Int?) { val all get() = n == null }

object DealCountSerializer : KSerializer<DealCount> {
    override val descriptor: SerialDescriptor = JsonElement.serializer().descriptor
    override fun deserialize(decoder: Decoder): DealCount {
        val p = (decoder as JsonDecoder).decodeJsonElement() as? JsonPrimitive ?: throw IllegalArgumentException("count must be a number or \"all\"")
        if (p.isString) { require(p.content == "all") { "count must be a number or \"all\"" }; return DealCount(null) }
        return DealCount(p.content.toIntOrNull() ?: throw IllegalArgumentException("count must be a whole number"))
    }
    override fun serialize(encoder: Encoder, value: DealCount) =
        (encoder as JsonEncoder).encodeJsonElement(value.n?.let(::JsonPrimitive) ?: JsonPrimitive("all"))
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
    val colour: String? = null,
    val image: String? = null,
    val each: Int = 0,
    val shared: Int = 0,
)

@Serializable
data class GameDef(
    val mode: String,
    val decks: List<DeckUse>,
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
