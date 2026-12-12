// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.LayoutDirection
import io.github.amruthwo.justcards.ui.cards.CardPainter
import io.github.amruthwo.justcards.ui.cards.Face
import kotlin.random.Random

/**
 * The solitaire victory: the foundation cards leap off one at a time, kings first, and bounce along the bottom
 * of the table leaving a trail of copies behind them, like the old desktop solitaire games. Each frame draws the
 * card onto a picture that is never cleared, which is what leaves the trail. A tap ends it early.
 *
 * [piles] are the foundations' rectangles, [cards] each foundation's cards from bottom (ace) to top (king).
 */
@Composable
fun WinCascade(width: Float, height: Float, cardW: Float, cardH: Float, piles: List<Rect>, cards: List<List<Face>>, painter: CardPainter, onDone: () -> Unit) {
    val density = LocalDensity.current
    val bitmap = remember(width, height) { ImageBitmap(width.toInt().coerceAtLeast(1), height.toInt().coerceAtLeast(1)) }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(bitmap) {
        val canvas = Canvas(bitmap)
        val scope = CanvasDrawScope()
        val rnd = Random(System.nanoTime())
        val px = density.density
        // Kings from every pile, then queens, and so on down to the aces.
        val order = (12 downTo 0).flatMap { rank -> piles.indices.mapNotNull { p -> cards.getOrNull(p)?.getOrNull(rank)?.let { p to it } } }
        val gravity = 0.55f * px
        for ((pile, face) in order) {
            var x = piles[pile].left
            var y = piles[pile].top
            var vx = (rnd.nextFloat() * 5f + 2.5f) * px * (if (rnd.nextBoolean()) 1 else -1)
            var vy = -(rnd.nextFloat() * 9f + 1f) * px
            val floor = height - cardH
            while (x > -cardW && x < width) {
                withFrameNanos { }
                // Two physics steps a frame keeps the copies close together, so the trail looks solid.
                repeat(2) {
                    vy += gravity
                    x += vx; y += vy
                    if (y > floor) { y = floor; vy = -vy * (0.62f + rnd.nextFloat() * 0.2f) }
                    canvas.save()
                    canvas.translate(x, y)
                    scope.draw(density, LayoutDirection.Ltr, canvas, Size(cardW, cardH)) { painter.draw(this, face) }
                    canvas.restore()
                }
                frame++
            }
        }
        onDone()
    }
    Canvas(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { onDone() }) {
        frame // redraw every frame
        drawImage(bitmap)
    }
}
