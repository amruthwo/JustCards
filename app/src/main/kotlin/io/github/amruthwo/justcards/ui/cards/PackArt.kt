// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.cards

import io.github.amruthwo.justcards.packs.readUpTo
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.amruthwo.justcards.core.pack.DrawDeck
import io.github.amruthwo.justcards.core.pack.PackServe
import io.github.amruthwo.justcards.core.pack.Packs
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Decks and pictures for pack cards. A host has its packs ([Packs]); a guest fetches them from the host's
 * /packs/ (core PackServe) the first time a card needs them. [version] goes up when something arrives, and painters
 * read it while drawing, so cards are drawn again.
 */
object PackArt {
    private const val TAG = "PackArt"
    var version by mutableIntStateOf(0)
        private set

    /** The host's address ("http://192.168.49.1:8080") while this phone is a guest; null when hosting. */
    @Volatile var remote: (() -> String)? = null

    private val decks = ConcurrentHashMap<String, DrawDeck>()
    private val pending: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    /** Decoded pictures, up to about 64 MB. */
    private val images = object : LruCache<String, ImageBitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun deck(key: String, id: String): DrawDeck? {
        val k = "$key/$id"
        decks[k]?.let { return it }
        Packs.drawDeck(key, id)?.let { decks[k] = it; return it }
        fetch(k, "packs/$key/deck/$id.json") { b -> decks[k] = PackServe.json.decodeFromString(DrawDeck.serializer(), b.decodeToString()) }
        return null
    }

    /** A pack card's name for screen readers, once its deck is here. */
    fun cardName(face: String): String? {
        val p = face.split("/")
        if (p.size != 4) return null
        return Packs.cardName(face) ?: deck(p[1], p[2])?.cards?.firstOrNull { it.id == p[3] }?.name
    }

    /** Picture [path] of pack [key], at most [maxSide] pixels on its longest side. */
    fun image(key: String, path: String, maxSide: Int = 1024): ImageBitmap? {
        val k = "$key/$path"
        images.get(k)?.let { return it }
        val local = Packs.get(key)?.files?.get(path)
        if (local != null) return decode(local, maxSide)?.also { images.put(k, it) }
        fetch("img:$k", "packs/$key/$path") { b -> decode(b, maxSide)?.let { images.put(k, it) } }
        return null
    }

    private fun decode(b: ByteArray, maxSide: Int): ImageBitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
        BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }.getOrNull()

    private fun fetch(id: String, path: String, use: (ByteArray) -> Unit) {
        val base = remote?.invoke() ?: return
        if (id in failed || !pending.add(id)) return
        pool.execute {
            try {
                val c = URI("$base/$path").toURL().openConnection() as HttpURLConnection
                c.connectTimeout = 4000; c.readTimeout = 8000
                if (c.responseCode == 200) {
                    val bytes = c.inputStream.use { it.readUpTo(io.github.amruthwo.justcards.core.pack.PackReader.MAX_IMAGE * 2) }
                    use(bytes)
                    main.post { version++ }
                } else failed += id
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't fetch $path", e)
                failed += id
            } finally {
                pending -= id
            }
        }
    }

    /** Forget fetched art (a new host may have other packs); local packs stay. */
    fun forgetRemote() { decks.clear(); failed.clear(); images.evictAll(); remote = null }
}
