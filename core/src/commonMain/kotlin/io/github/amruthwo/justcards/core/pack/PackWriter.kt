// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Lays out a pack's files in the order docs/jcdx-format.md section 2 gives (mimetype, manifest, game, decks, rules,
 * pictures, thumbnail), with the manifest's `files` filled in from the files themselves. Zipping them is the
 * platform's job (PackZip on the JVM). Pictures are marked stored; text is marked for compression.
 */
object PackWriter {
    fun entries(manifest: JsonObject, files: Map<String, ByteArray>): List<PackEntry> {
        val listed = buildJsonObject {
            for ((path, b) in files.entries.sortedBy { order(it.key) }) put(path, buildJsonObject { put("sha256", Sha256.hex(b)); put("size", b.size) })
        }
        val m = JsonObject(manifest + ("files" to listed))
        val text = PackReader.json.encodeToString(JsonObject.serializer(), m)
        return buildList {
            add(PackEntry("mimetype", PackReader.MIMETYPE.encodeToByteArray(), stored = true))
            add(PackEntry("manifest.json", text.encodeToByteArray(), stored = false))
            for ((path, b) in files.entries.sortedBy { order(it.key) }) add(PackEntry(path, b, stored = isPicture(path)))
        }
    }

    fun isPicture(path: String) = path.endsWith(".webp") || path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg")

    private fun order(path: String): String = when {
        path == "game.json" -> "1"
        path.startsWith("decks/") -> "2$path"
        path.startsWith("rules/") -> "3$path"
        path.startsWith("img/") -> "4$path"
        else -> "5$path"
    }

    /** A minimal manifest, for tests and tools. */
    fun manifest(id: String, name: String, kind: String = Manifest.GAME, players: IntRange? = 2..6, version: Int = 1): JsonObject = buildJsonObject {
        put("format", "1.0"); put("kind", kind); put("id", id); put("version", version); put("name", name)
        put("language", "en"); put("author", buildJsonObject { put("name", "Tester") }); put("license", "CC0-1.0")
        players?.let { put("players", buildJsonObject { put("min", it.first); put("max", it.last) }) }
        put("audience", "mixed"); put("requires", kotlinx.serialization.json.JsonArray(emptyList()))
    }

    @Suppress("unused")
    private fun s(v: String) = JsonPrimitive(v)
}
