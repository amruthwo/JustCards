// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private class Bit(
    var x: Float, var y: Float, var vx: Float, var vy: Float,
    var turn: Float, val spin: Float, var flip: Float, val flipSpeed: Float,
    val w: Float, val h: Float, val color: Color, val round: Boolean,
)

/**
 * A burst of confetti in the theme's colours, fired from both bottom corners, each time [shot] goes up.
 * Draws nothing between bursts and never takes touches.
 */
@Composable
fun Confetti(shot: Int, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val colors = listOf(cs.primary, cs.secondary, cs.tertiary, cs.primaryContainer, cs.tertiaryContainer, Color(0xFFFFD54F), Color(0xFFE53935))
    val bits = remember { ArrayList<Bit>() }
    var frame by remember { mutableLongStateOf(0L) }
    var size by remember { mutableLongStateOf(0L) }
    LaunchedEffect(shot) {
        if (shot <= 0) return@LaunchedEffect
        val w = (size shr 32).toFloat(); val h = (size and 0xffffffffL).toFloat()
        if (w <= 0f) return@LaunchedEffect
        val r = Random(shot)
        bits.clear()
        val u = minOf(w, h) / 100f
        repeat(140) { i ->
            val left = i % 2 == 0
            val a = Math.toRadians((if (left) -60.0 else -120.0) + r.nextDouble(-18.0, 18.0)).toFloat()
            val speed = (1.6f + r.nextFloat() * 1.3f) * h / 100f
            bits += Bit(
                x = if (left) 0f else w, y = h * 0.92f, vx = cos(a) * speed, vy = sin(a) * speed,
                turn = r.nextFloat() * 360f, spin = r.nextFloat() * 14f - 7f, flip = r.nextFloat() * 6f, flipSpeed = 0.1f + r.nextFloat() * 0.2f,
                w = u * (1.4f + r.nextFloat()), h = u * (2.2f + r.nextFloat() * 1.6f), color = colors[r.nextInt(colors.size)], round = r.nextInt(5) == 0,
            )
        }
        var last = 0L
        val g = h / 100f * 0.055f
        while (bits.isNotEmpty()) {
            withFrameNanos { t ->
                val dt = if (last == 0L) 1f else ((t - last) / 16_666_667f).coerceIn(0.2f, 3f)
                last = t
                bits.removeAll { b ->
                    b.vy += g * dt; b.vx *= 0.985f; b.vy = minOf(b.vy, h / 100f * 0.7f)
                    b.x += b.vx * dt + sin(b.flip) * 0.6f; b.y += b.vy * dt
                    b.turn += b.spin * dt; b.flip += b.flipSpeed * dt
                    b.y > h + 40f
                }
                frame = t
            }
        }
    }
    Canvas(modifier.fillMaxSize()) {
        size = (this.size.width.toLong() shl 32) or this.size.height.toLong()
        @Suppress("UNUSED_EXPRESSION") frame
        for (b in bits) {
            val squash = kotlin.math.abs(cos(b.flip)).coerceAtLeast(0.15f)
            rotate(b.turn, Offset(b.x, b.y)) {
                if (b.round) drawCircle(b.color, b.w * 0.8f, Offset(b.x, b.y))
                else drawRect(b.color, Offset(b.x - b.w / 2, b.y - b.h * squash / 2), Size(b.w, b.h * squash))
            }
        }
    }
}
