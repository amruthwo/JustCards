// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.cards

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.amruthwo.justcards.core.Rank
import io.github.amruthwo.justcards.core.Suit
import java.util.concurrent.ConcurrentHashMap

/**
 * Court figures (J, Q, K) from Chris Aguilar's Vectorized Playing Cards 1.3, LGPL-3.0-or-later, rendered to
 * assets/courts/ by tools/make-courts.sh. The stars' figures, and the
 * blue diamonds and green clubs of [get]'s fourColor, are changed from his (tools/make-star-courts.py). Decoded on
 * first use and kept: fifteen or so, each about 1 MB in memory.
 */
object Courts {
    private lateinit var app: Context
    private val cache = ConcurrentHashMap<String, ImageBitmap>()

    fun init(context: Context) { app = context.applicationContext }

    fun get(rank: Rank, suit: Suit, fourColor: Boolean = false): ImageBitmap? {
        val name = rank.label + CardPainter.code(suit) + if (fourColor && (suit == Suit.DIAMONDS || suit == Suit.CLUBS)) "4" else ""
        return cache[name] ?: runCatching {
            app.assets.open("courts/$name.webp").use { BitmapFactory.decodeStream(it) }.asImageBitmap()
        }.getOrNull()?.also { cache[name] = it }
    }

    /**
     * Rider-Waite-Smith tarot pictures (public domain, tools/make-tarot.sh), read from the web client's copy in
     * assets/web/tarot/. A few dozen are kept (about 1 MB each decoded); a full spread of a deck isn't on screen at once.
     */
    private val tarot = object : android.util.LruCache<String, ImageBitmap>(28) {}

    fun tarot(face: String): ImageBitmap? {
        val key = face.removePrefix("tarot/")
        return tarot.get(key) ?: runCatching {
            app.assets.open("web/tarot/$key.webp").use { BitmapFactory.decodeStream(it) }.asImageBitmap()
        }.getOrNull()?.also { tarot.put(key, it) }
    }
}
