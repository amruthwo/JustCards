// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

/**
 * What the host serves under /packs/ so guests can draw pack cards: `/packs/<key>/deck/<deck>.json` (a [DrawDeck])
 * and `/packs/<key>/img/<file>` (a picture from the pack). A pack's key names its exact content, so both never
 * change and may be cached for good. Shared by the Android host and devhost.
 */
object PackServe {
    class Reply(val bytes: ByteArray, val type: String)

    /** Every field written out (shapes keep their default size), nulls left out. */
    val json = kotlinx.serialization.json.Json { encodeDefaults = true; explicitNulls = false }

    /** The reply for [path] (without the leading "/packs/"), or null for not found. */
    fun get(path: String): Reply? {
        val parts = path.split("/")
        if (parts.size < 3) return null
        val p = Packs.get(parts[0]) ?: return null
        return when (parts[1]) {
            "deck" -> {
                if (parts.size != 3 || !parts[2].endsWith(".json")) return null
                val d = Packs.drawDeck(p.key, parts[2].removeSuffix(".json")) ?: return null
                Reply(json.encodeToString(DrawDeck.serializer(), d).encodeToByteArray(), "application/json")
            }
            "img" -> {
                val file = parts.drop(1).joinToString("/")
                val b = p.files[file] ?: return null
                val info = ImageInfo.of(b) ?: return null
                Reply(b, "image/" + info.type)
            }
            else -> null
        }
    }
}
