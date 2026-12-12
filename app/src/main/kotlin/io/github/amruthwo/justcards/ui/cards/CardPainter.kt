// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.cards

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.amruthwo.justcards.core.Rank
import io.github.amruthwo.justcards.core.Suit
import io.github.amruthwo.justcards.ui.CardGeometry
import io.github.amruthwo.justcards.ui.Design
import io.github.amruthwo.justcards.ui.ThemeSpec
import io.github.amruthwo.justcards.ui.hex
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What a face shows; null rank means a back. */
data class Face(val rank: Rank?, val suit: Suit?, val red: Boolean)

/**
 * Draws cards from design/cards.json, in card units (the geometry's width x height) scaled to the canvas.
 * Mirrors web/src/cards.ts: change both together.
 */
class CardPainter(private val theme: ThemeSpec, private val fourColor: Boolean, private val measurer: TextMeasurer) {
    private val g: CardGeometry = Design.cards
    private val c = theme.card
    private val face = hex(c.face); private val edge = hex(c.edge); private val ink = hex(c.ink); private val red = hex(c.red)
    private val court = hex(c.court); private val courtLine = hex(c.courtLine)
    private val back = hex(c.back); private val backPattern = hex(c.backPattern); private val backAccent = hex(c.backAccent)
    private val font = if (c.font == "serif") FontFamily.Serif else FontFamily.SansSerif

    fun color(f: Face): Color {
        if (fourColor && f.suit != null) {
            val m = if (theme.dark) Design.tokens.fourColorDark else Design.tokens.fourColor
            return hex(m.getValue(code(f.suit)))
        }
        return if (f.red) red else ink
    }

    fun draw(scope: DrawScope, f: Face) = with(scope) {
        val s = size.width / g.width
        scale(s, s, pivot = Offset.Zero) {
            if (f.rank == null) drawBack() else drawFace(f)
        }
    }

    private fun DrawScope.cardShape(fill: Color) {
        val b = g.border
        drawRoundRect(fill, Offset(b / 2, b / 2), Size(g.width - b, g.height - b), CornerRadius(g.radius))
        drawRoundRect(edge, Offset(b / 2, b / 2), Size(g.width - b, g.height - b), CornerRadius(g.radius), style = Stroke(b))
    }

    private fun DrawScope.pip(suit: Suit, cx: Float, cy: Float, size: Float, flip: Boolean, color: Color) {
        val path = paths.getValue(code(suit))
        translate(cx, cy) {
            rotate(if (flip) 180f else 0f, Offset.Zero) {
                translate(-size / 2, -size / 2) {
                    scale(size / 100f, size / 100f, Offset.Zero) { drawPath(path, color) }
                }
            }
        }
    }

    /** Text centred on [x], baseline at [baseline], in card units. [maxWidth] squeezes it horizontally ("10"). */
    private fun DrawScope.text(t: String, x: Float, baseline: Float, size: Float, color: Color, maxWidth: Float = Float.MAX_VALUE, spacing: Float = 0f) {
        // Measure at a fixed large size in px units, then scale: keeps glyphs crisp and independent of density.
        val style = TextStyle(fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 100.sp, color = color, letterSpacing = (spacing * 100 / size).sp)
        val layout = measurer.measure(t, style)
        val k = size / 100.sp.toPx() // the same meaning as SVG font-size: the em size, in card units
        val w = layout.size.width * k
        val sx = if (w > maxWidth) maxWidth / w else 1f
        translate(x - w * sx / 2, baseline - layout.firstBaseline * k) {
            scale(k * sx, k, Offset.Zero) { drawText(layout) }
        }
    }

    private fun DrawScope.corner(f: Face, color: Color) {
        val ix = g.index
        if (f.rank == Rank.JOKER) {
            "JOKER".forEachIndexed { i, ch -> text(ch.toString(), ix.x, 40f + i * 30f, 30f, color) }
            return
        }
        text(f.rank!!.label, ix.x, ix.rankBaseline, ix.rankSize, color, maxWidth = ix.rankSize * 0.92f)
        f.suit?.let { pip(it, ix.x, ix.pipTop + ix.pipSize / 2, ix.pipSize, false, color) }
    }

    private fun DrawScope.drawFace(f: Face) {
        val W = g.width; val H = g.height
        val color = color(f)
        cardShape(face)
        corner(f, color)
        rotate(180f, Offset(W / 2, H / 2)) { corner(f, color) }
        val cs = g.court
        when (f.rank) {
            Rank.JOKER -> {
                courtPanel()
                translate(W / 2 - 60, H / 2 - 66) { scale(1.2f, 1.2f, Offset.Zero) { drawPath(star, color) } }
                text("JOKER", W / 2, H / 2 + 84, 26f, color, spacing = 3f)
            }
            Rank.JACK, Rank.QUEEN, Rank.KING -> {
                courtPanel()
                drawLine(courtLine, Offset(cs.insetX + 10, H / 2), Offset(W - cs.insetX - 10, H / 2), 1.5f)
                for (flip in listOf(false, true)) rotate(if (flip) 180f else 0f, Offset(W / 2, H / 2)) {
                    translate(W / 2 - 22, cs.insetY + 10) {
                        scale(0.44f, 0.44f, Offset.Zero) {
                            drawPath(ornaments.getValue(f.rank), courtLine, style = Stroke(5f, join = StrokeJoin.Round))
                        }
                    }
                    text(f.rank.label, W / 2 - 18, H / 2 - 22, cs.letterSize * 0.8f, color)
                    f.suit?.let { pip(it, W / 2 + 34, H / 2 - 50, cs.pipSize * 0.8f, false, color) }
                }
            }
            else -> {
                val n = if (f.rank == Rank.ACE) "1" else f.rank!!.label
                for ((fx, fy) in g.pips.layouts[n].orEmpty()) {
                    val size = if (n == "1") g.pips.aceSize else g.pips.size
                    pip(f.suit!!, fx * W, fy * H, size, fy > 0.5f && n != "1", color)
                }
            }
        }
    }

    private fun DrawScope.courtPanel() {
        val cs = g.court
        val tl = Offset(cs.insetX, cs.insetY)
        val sz = Size(g.width - 2 * cs.insetX, g.height - 2 * cs.insetY)
        drawRoundRect(court, tl, sz, CornerRadius(cs.radius))
        drawRoundRect(courtLine, tl, sz, CornerRadius(cs.radius), style = Stroke(2f))
    }

    private fun DrawScope.drawBack() {
        val W = g.width; val H = g.height; val m = 14f
        cardShape(back)
        val frame = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(m, m, W - m, H - m, CornerRadius(10f))) }
        clipPath(frame) {
            var k = -H
            while (k < W + H) {
                drawLine(backPattern.copy(alpha = 0.55f), Offset(k, m), Offset(k + (H - 2 * m), H - m), 1.6f)
                drawLine(backPattern.copy(alpha = 0.55f), Offset(k + (H - 2 * m), m), Offset(k, H - m), 1.6f)
                k += 22f
            }
        }
        drawPath(frame, backPattern, style = Stroke(2.5f))
        drawCircle(back, 44f, Offset(W / 2, H / 2))
        drawCircle(backAccent, 44f, Offset(W / 2, H / 2), style = Stroke(3f))
        listOf(Suit.SPADES, Suit.HEARTS, Suit.CLUBS, Suit.DIAMONDS).forEachIndexed { i, s ->
            val a = i * PI / 2 - PI / 2
            pip(s, W / 2 + cos(a).toFloat() * 24, H / 2 + sin(a).toFloat() * 24, 24f, false, backAccent)
        }
    }

    companion object {
        fun code(s: Suit) = when (s) { Suit.SPADES -> "S"; Suit.HEARTS -> "H"; Suit.CLUBS -> "C"; Suit.DIAMONDS -> "D" }
        private fun parse(d: String) = PathParser().parsePathString(d).toPath()
        private val paths by lazy { Design.cards.suits.mapValues { parse(it.value) } }
        private val star by lazy { parse(Design.cards.star) }
        private val ornaments by lazy {
            mapOf(
                Rank.KING to parse("M8 72 L8 30 L28 50 L50 18 L72 50 L92 30 L92 72 Z"),
                Rank.QUEEN to parse("M10 72 L18 34 L34 52 L50 24 L66 52 L82 34 L90 72 Z M50 6 A8 8 0 1 1 49.9 6 Z"),
                Rank.JACK to parse("M6 72 C10 40 30 26 50 22 C70 26 90 40 94 72 Z M50 22 L50 6"),
            )
        }
    }
}
