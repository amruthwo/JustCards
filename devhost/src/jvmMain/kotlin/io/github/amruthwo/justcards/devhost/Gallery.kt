// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.devhost

import io.github.amruthwo.justcards.core.pack.Manifest
import io.github.amruthwo.justcards.core.pack.Pack
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackZip
import io.github.amruthwo.justcards.core.pack.Sha256
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File

/**
 * The pack gallery on GitHub Pages (docs/gallery, jcdx-format.md section 12). Every pack in packs/ is checked as the
 * app checks it; the index and thumbnails are written from the packs, never by hand. The same run is the pull request
 * check: it fails on any refused pack, a file not named <id>-<version>.jcdx, a pack over 10 MB, two files for one
 * version, a game needing a deck the gallery doesn't have, or (with a base index) an update that doesn't raise its
 * version. Licenses aren't judged: the report lists each picture's credit for the reviewer.
 *
 * Each game pack's "group" (its House of Cards shelf, core Store.packGroup) comes from its rules template. "added" is
 * when a pack id first came into the gallery (UTC, to the second): kept from the index as it stands, now for a new id, so
 * the index stays the same from run to run and "Recently added" can sort by it. "updated" (version 2 and later) is
 * when the current version came in, kept the same way, for the "Game updates" shelf.
 */
object Gallery {
    private const val MAX = 10 * 1024 * 1024
    private const val RECOMMENDED = 5 * 1024 * 1024
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = " " }

    fun run(dir: File, base: File?, checkOnly: Boolean): Int {
        val problems = mutableListOf<String>()
        val packs = mutableListOf<Triple<File, Pack, ByteArray>>()
        val files = File(dir, "packs").listFiles { f -> f.isFile && !f.name.startsWith(".") }.orEmpty().sortedBy { it.name }
        for (f in files) {
            val bytes = f.readBytes()
            if (!f.name.endsWith(".jcdx")) { problems += "${f.name}: only .jcdx files belong in packs/"; continue }
            if (bytes.size > MAX) { problems += "${f.name}: bigger than 10 MB"; continue }
            when (val r = PackZip.read(bytes)) {
                is PackResult.Bad -> problems += "${f.name}: refused: ${r.reason}"
                is PackResult.Ok -> {
                    val m = r.pack.manifest
                    val want = "${m.id}-${m.version}.jcdx"
                    if (f.name != want) problems += "${f.name}: should be named $want"
                    packs += Triple(f, r.pack, bytes)
                }
            }
        }
        for ((key, same) in packs.groupBy { it.second.id to it.second.manifest.version }) if (same.size > 1)
            problems += "${key.first} version ${key.second} is there more than once: ${same.joinToString { it.first.name }}"

        // Newest version of each id is listed; older files may stay for games that ask for them.
        val latest = packs.groupBy { it.second.id }.mapValues { (_, l) -> l.maxBy { it.second.manifest.version } }.values.sortedBy { it.second.id }
        val decks = packs.flatMap { (_, p, _) -> p.decks.keys.map { "pack:${p.id}/$it" to p.manifest.version } }
        for ((f, p, _) in packs) for (u in p.game?.decks.orEmpty()) if (u.deck.startsWith("pack:")) {
            val ref = u.deck.substringBefore("@")
            if (decks.none { it.first == ref && it.second >= (u.version ?: 0) })
                problems += "${f.name}: uses ${u.deck}${u.version?.let { " version $it" } ?: ""}, which isn't in the gallery"
        }
        base?.takeIf { it.exists() }?.let { b ->
            val old = (Json.parseToJsonElement(b.readText()).jsonObject["packs"] as? JsonArray).orEmpty().map { it.jsonObject }
            for (o in old) {
                val id = o["id"]!!.jsonPrimitive.content
                val ov = o["version"]!!.jsonPrimitive.int
                val now = latest.firstOrNull { it.second.id == id } ?: continue
                val sha = Sha256.hex(now.third)
                if (now.second.manifest.version < ov) problems += "$id: version ${now.second.manifest.version} is older than the gallery's $ov"
                else if (now.second.manifest.version == ov && sha != o["sha256"]!!.jsonPrimitive.content)
                    problems += "$id: changed without raising its version (still $ov)"
            }
        }

        // The day each id came in, as the index already says; new ids are added today.
        val indexFile = File(dir, "index.json")
        val before = indexFile.takeIf { it.exists() }?.let { f ->
            (Json.parseToJsonElement(f.readText()).jsonObject["packs"] as? JsonArray).orEmpty().map { it.jsonObject }.associateBy { it["id"]!!.jsonPrimitive.content }
        }.orEmpty()
        val addedBefore = before.mapNotNull { (id, o) -> o["added"]?.jsonPrimitive?.content?.let { id to it } }.toMap()
        /** When [id]'s [version] came in: as the index says if it already lists that version, else now. */
        fun updatedAt(id: String, version: Int, now: String): String? {
            if (version < 2) return null
            val o = before[id] ?: return now
            return o["updated"]?.jsonPrimitive?.content?.takeIf { o["version"]?.jsonPrimitive?.int == version } ?: now
        }
        val today = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()

        // Which games one person can play against the computer (Play solo on the website lists them).
        io.github.amruthwo.justcards.core.pack.Packs.clear()
        packs.forEach { io.github.amruthwo.justcards.core.pack.Packs.register(it.second) }
        fun solo(p: Pack) = p.game != null && io.github.amruthwo.justcards.core.pack.Packs.game(p.key)?.let { io.github.amruthwo.justcards.core.Games.solo(it) } == true

        val thumbs = File(dir, "thumbs")
        val thumbBytes = mutableMapOf<String, ByteArray>()
        val index = buildJsonObject {
            put("format", 1)
            putJsonArray("packs") {
                for ((f, p, bytes) in latest) {
                    val m = p.manifest
                    val lang = m.language
                    add(buildJsonObject {
                        put("id", m.id); put("version", m.version); m.versionName?.let { put("versionName", it) }
                        put("kind", m.kind); put("name", m.name.get(lang, lang)); m.summary?.let { put("summary", it.get(lang, lang)) }
                        io.github.amruthwo.justcards.core.Store.packGroup(m.kind, m.requires)?.let { put("group", it) }
                        if (solo(p)) put("solo", true)
                        put("added", addedBefore[m.id] ?: today)
                        updatedAt(m.id, m.version, today)?.let { put("updated", it) }
                        put("language", lang); put("author", m.author.name)
                        m.players?.let { putJsonObject("players") { put("min", it.min); put("max", it.max) } }
                        put("audience", m.audience); putJsonArray("tags") { m.tags.forEach { add(it) } }
                        m.minutes?.let { put("minutes", it) }
                        putJsonArray("requires") { m.requires.forEach { add(it) } }
                        putJsonArray("uses") { p.game?.decks.orEmpty().map { it.deck }.filter { it.startsWith("pack:") }.distinct().forEach { add(it) } }
                        put("format", m.format); put("license", m.license)
                        put("file", "packs/${f.name}"); put("size", bytes.size); put("sha256", Sha256.hex(bytes))
                        m.thumbnail?.let { t -> p.files[t]?.let { b ->
                            val ext = t.substringAfterLast('.')
                            thumbBytes["${m.id}.$ext"] = b
                            put("thumbnail", "thumbs/${m.id}.$ext")
                        } }
                    })
                }
            }
        }
        val text = pretty.encodeToString(JsonObject.serializer(), index) + "\n"

        // The reviewer's report.
        for ((f, p, bytes) in latest) {
            val m = p.manifest
            println("${f.name}: ${m.kind} \"${m.name.get(m.language, m.language)}\" by ${m.author.name}, ${bytes.size / 1024} KB, audience ${m.audience}, license ${m.license}")
            if (bytes.size > RECOMMENDED) println("  note: over the recommended 5 MB")
            m.basedOn?.let { println("  based on ${it.id} version ${it.version}${it.author?.let { a -> " by $a" } ?: ""}") }
            val pictures = p.files.keys.filter { it.startsWith("img/") }
            val credited = m.credits.flatMap { it.files }.toSet()
            for (c in m.credits) println("  credit: ${c.files.size} file(s): ${listOfNotNull(c.title, c.author?.let { "by $it" }, c.source, c.license ?: "no licence given").joinToString(", ")}")
            val bare = pictures.filterNot { it in credited }
            if (bare.isNotEmpty()) println("  no credit given: ${bare.joinToString()}")
        }
        if (problems.isNotEmpty()) {
            System.err.println("\nProblems:")
            problems.forEach { System.err.println("- $it") }
            return 1
        }
        val stale = indexFile.takeIf { it.exists() }?.readText() != text ||
            thumbBytes.any { (n, b) -> File(thumbs, n).takeIf { it.exists() }?.readBytes()?.contentEquals(b) != true } ||
            thumbs.listFiles().orEmpty().any { it.name !in thumbBytes }
        if (checkOnly) {
            if (stale) { System.err.println("index.json or thumbs/ is out of date: run tools/gallery.sh and commit the result"); return 1 }
            println("\n${latest.size} packs, index up to date")
            return 0
        }
        thumbs.mkdirs()
        thumbs.listFiles().orEmpty().filter { it.name !in thumbBytes }.forEach { it.delete() }
        for ((n, b) in thumbBytes) File(thumbs, n).writeBytes(b)
        indexFile.writeText(text)
        println("\n${latest.size} packs, wrote ${indexFile.path}")
        return 0
    }
}
