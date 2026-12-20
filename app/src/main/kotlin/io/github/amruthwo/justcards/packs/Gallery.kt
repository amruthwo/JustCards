// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.packs

import android.content.Context
import android.net.Uri
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackZip
import io.github.amruthwo.justcards.core.pack.Sha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * House of Cards, the store on the project's GitHub Pages site (docs/gallery, jcdx-format.md section 12): packs, built-in games, games to come. Opened only when the
 * person asks, like update checks. A downloaded pack must match the size and SHA-256 its index gives, and is then
 * checked like any pack file before anything is added.
 */
object Gallery {
    const val BASE = "https://amruthwo.github.io/JustCards/gallery/"
    private const val USER_AGENT = "JustCards-Gallery"
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    /** Where the store is read from. Debug builds only: files/gallery-base.txt may name another, for testing. */
    @Volatile private var base = BASE

    fun init(c: Context) {
        if (!io.github.amruthwo.justcards.BuildConfig.DEBUG) return
        File(c.filesDir, "gallery-base.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.endsWith("/") }?.let { base = it }
    }

    @Serializable data class Index(val format: Int = 1, val packs: List<Entry> = emptyList())
    @Serializable data class Players(val min: Int, val max: Int)
    @Serializable data class Entry(
        val id: String, val version: Int, val versionName: String? = null, val kind: String, val name: String,
        val summary: String? = null, val author: String = "", val players: Players? = null, val audience: String = "mixed",
        val tags: List<String> = emptyList(), val minutes: Int? = null, val requires: List<String> = emptyList(),
        val uses: List<String> = emptyList(), val file: String, val size: Long, val sha256: String, val thumbnail: String? = null,
        /** The House of Cards shelf of a game pack (core Store.packGroup); worked out from [requires] when missing. */
        val group: String? = null,
        /** When the pack first came into the gallery (UTC), for "Recently added". */
        val added: String? = null,
        /** When this version came in (UTC), from version 2 on, for "Game updates". */
        val updated: String? = null,
    ) {
        /** Its shelf: a category, or null for a freestyle game ("Games from players") or a deck. */
        val shelf: String? get() = group ?: io.github.amruthwo.justcards.core.Store.packGroup(kind, requires)

        /** Pack ids of the deck packs this game uses ("pack:owner.name/deck" -> "owner.name"). */
        fun needs(): List<String> = uses.map { it.removePrefix("pack:").substringBefore('/') }.distinct()
    }

    suspend fun index(): Index = withContext(Dispatchers.IO) {
        json.decodeFromString(Index.serializer(), String(get("index.json", 1_000_000), Charsets.UTF_8))
    }

    /** A game still to come (docs/gallery/soon.json, written by hand). [id] is the game's id once it is built in. */
    @Serializable data class Soon(val id: String, val name: String, val summary: String = "", val group: String = "", val players: Players? = null)
    @Serializable data class SoonList(val format: Int = 1, val soon: List<Soon> = emptyList())

    /** Games still to come, less any this version already has. Empty when the site can't be reached. */
    suspend fun soon(): List<Soon> = withContext(Dispatchers.IO) {
        runCatching { json.decodeFromString(SoonList.serializer(), String(get("soon.json", 200_000), Charsets.UTF_8)).soon }.getOrDefault(emptyList())
            .filter { s -> io.github.amruthwo.justcards.core.Games.all.none { it.id == s.id } }
    }

    suspend fun thumbnail(e: Entry): ByteArray? = withContext(Dispatchers.IO) {
        e.thumbnail?.takeIf { safe(it) }?.let { runCatching { get(it, 600_000) }.getOrNull() }
    }

    /**
     * Downloads [e] and checks it against the index, then saves it in the cache. Answers a file Uri for the import
     * dialog, or throws with a reason a person can read.
     */
    suspend fun download(c: Context, e: Entry): Uri = withContext(Dispatchers.IO) {
        val bytes = verified(e)
        val dir = File(c.cacheDir, "gallery").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "${e.id}-${e.version}.jcdx")
        f.writeBytes(bytes)
        Uri.fromFile(f)
    }

    /** Downloads and adds [e] straight away (a deck pack the person agreed to get along with a game). */
    suspend fun addNow(e: Entry): String? = withContext(Dispatchers.IO) {
        val bytes = try { verified(e) } catch (x: Exception) { return@withContext x.message }
        when (val r = PackZip.read(bytes)) {
            is PackResult.Bad -> r.reason
            is PackResult.Ok -> { PackStore.add(PackStore.Incoming.Ready(r.pack, bytes, null)); null }
        }
    }

    private fun verified(e: Entry): ByteArray {
        if (!safe(e.file) || e.size > PackReader.MAX_PACK) throw IllegalStateException("House of Cards lists this pack wrongly.")
        val bytes = get(e.file, PackReader.MAX_PACK.toInt())
        if (bytes.size.toLong() != e.size || Sha256.hex(bytes) != e.sha256)
            throw IllegalStateException("The download didn't match the checksum House of Cards gives. Try again later.")
        return bytes
    }

    /** Only plain relative paths inside the gallery. */
    private fun safe(path: String) = Regex("^[A-Za-z0-9._/-]+$").matches(path) && ".." !in path && !path.startsWith("/")

    private fun get(path: String, max: Int): ByteArray {
        val conn = (URL(URL(base), path).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", USER_AGENT)
            connectTimeout = 10_000
            readTimeout = 20_000
        }
        try {
            if (conn.responseCode != 200) throw IllegalStateException("House of Cards answered ${conn.responseCode}.")
            conn.inputStream.use { s ->
                val b = s.readUpTo(max + 1)
                if (b.size > max) throw IllegalStateException("The download is too big.")
                return b
            }
        } finally {
            conn.disconnect()
        }
    }
}
