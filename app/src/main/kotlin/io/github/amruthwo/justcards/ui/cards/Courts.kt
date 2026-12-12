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
 * assets/courts/ by tools/make-courts.sh. Decoded on first use and kept: twelve images, about 3 MB in memory.
 */
object Courts {
    private lateinit var app: Context
    private val cache = ConcurrentHashMap<String, ImageBitmap>()

    fun init(context: Context) { app = context.applicationContext }

    fun get(rank: Rank, suit: Suit): ImageBitmap? {
        val name = rank.label + CardPainter.code(suit)
        return cache[name] ?: runCatching {
            app.assets.open("courts/$name.webp").use { BitmapFactory.decodeStream(it) }.asImageBitmap()
        }.getOrNull()?.also { cache[name] = it }
    }
}
