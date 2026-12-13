// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalJsExport::class)

package io.github.amruthwo.justcards.core.pack

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The pack checker and face resolver for the deck builder on the website (docs/builder), so it checks packs exactly
 * as the app does. Bundled from this module's JS library build; answers are JSON strings.
 */
@JsExport
object PackTools {
    /**
     * Checks a whole pack given as its files in archive order. Answers {"ok":true,"key":...,"id":...} or
     * {"ok":false,"reason":...}.
     */
    fun check(names: Array<String>, data: Array<ByteArray>, stored: BooleanArray): String {
        val entries = names.indices.map { PackEntry(names[it], data[it], stored[it]) }
        return when (val r = PackReader.read(entries)) {
            is PackResult.Ok -> buildJsonObject { put("ok", true); put("key", r.pack.key); put("id", r.pack.id) }.toString()
            is PackResult.Bad -> buildJsonObject { put("ok", false); put("reason", r.reason) }.toString()
        }
    }

    /**
     * A deck ready to draw ([DrawDeck] as JSON) from its JSON and the pictures it may use ({"img/a.webp":[w,h]}),
     * or {"error":...} saying what is wrong with it.
     */
    fun drawDeck(deckJson: String, imagesJson: String, lang: String): String = try {
        val deck = PackReader.json.decodeFromString(DeckDef.serializer(), deckJson)
        val sizes = PackReader.json.parseToJsonElement(imagesJson) as JsonObject
        val images = sizes.mapValues { (_, v) ->
            val wh = (v as kotlinx.serialization.json.JsonArray).map { (it as JsonPrimitive).content.toInt() }
            ImageInfo("webp", wh[0], wh[1], false)
        }
        PackServe.json.encodeToString(DrawDeck.serializer(), Faces(deck, images, lang, lang).deck())
    } catch (e: Exception) {
        buildJsonObject { put("error", e.message ?: "The deck isn't valid.") }.toString()
    }

    /** What a picture is, from its first bytes: {"type","width","height","animated"} or null. */
    fun imageInfo(data: ByteArray): String? = ImageInfo.of(data)?.let {
        buildJsonObject { put("type", it.type); put("width", it.width); put("height", it.height); put("animated", it.animated) }.toString()
    }

    fun sha256(data: ByteArray): String = Sha256.hex(data)
}
