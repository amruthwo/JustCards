// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.cards

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import io.github.amruthwo.justcards.core.pack.DrawCorner
import io.github.amruthwo.justcards.core.pack.DrawDeck
import io.github.amruthwo.justcards.core.pack.DrawElement
import io.github.amruthwo.justcards.core.pack.DrawFace
import io.github.amruthwo.justcards.core.pack.Shape
import io.github.amruthwo.justcards.ui.Design
import io.github.amruthwo.justcards.ui.ThemeSpec
import io.github.amruthwo.justcards.ui.hex
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws pack cards ("pack/<key>/<deck>/<card>") from the [io.github.amruthwo.justcards.core.pack.DrawDeck] the host
 * makes, in standard card units. Mirrors web/src/packs.ts: change both together.
 */
class PackPainter(private val theme: ThemeSpec, private val measurer: TextMeasurer) {
    private val g = Design.cards
    private val faceColour = hex(theme.card.face); private val edge = hex(theme.card.edge)
    private val ink = hex(theme.card.ink); private val red = hex(theme.card.red)
    private val displayFont = if (theme.card.font == "serif") FontFamily.Serif else FontFamily.SansSerif

    /** Draws the face [face] names; a plain card while its deck is on its way. */
    fun drawFace(scope: DrawScope, face: String) = with(scope) {
        @Suppress("UNUSED_VARIABLE") val v = PackArt.version // redraw when art arrives
        val p = face.split("/")
        val deck = if (p.size == 4) PackArt.deck(p[1], p[2]) else null
        val card = deck?.cards?.firstOrNull { it.id == p[3] }
        if (deck == null || card == null) { frame(); return@with }
        inCard(card.face, deck.shape, p[1])
        // Corner tabs keep their size and follow the card's edge in.
        val (_, at) = fitted(deck.shape)
        card.corner?.let { c ->
            translate(at.x - g.border / 2, at.y - g.border / 2) { corner(c) }
            rotate(180f, Offset(g.width / 2, g.height / 2)) { translate(at.x - g.border / 2, at.y - g.border / 2) { corner(c) } }
        }
    }

    /**
     * Draws a pack back: deck [ref] "pack/<key>/<deck>", or "pack/<key>/<deck>/<card>" for a card with its own back.
     * False if there is none (or it isn't here yet).
     */
    fun drawBack(scope: DrawScope, ref: String): Boolean = with(scope) {
        @Suppress("UNUSED_VARIABLE") val v = PackArt.version
        val p = ref.split("/")
        if (p.size != 3 && p.size != 4) return false
        val back = PackArt.deck(p[1], p[2])?.let { d ->
            val own = if (p.size == 4) d.cards.firstOrNull { it.id == p[3] }?.back else null
            (own ?: d.back)?.let { it to d.shape }
        } ?: return false
        inCard(back.first, back.second, p[1])
        return true
    }

    private fun DrawScope.frame() {
        val b = g.border
        drawRoundRect(faceColour, Offset(b / 2, b / 2), Size(g.width - b, g.height - b), CornerRadius(g.radius))
        drawRoundRect(edge, Offset(b / 2, b / 2), Size(g.width - b, g.height - b), CornerRadius(g.radius), style = Stroke(b))
    }

    /** The deck a pack ref ("pack/<key>/<deck>[/<card>]") names, if it is here. */
    private fun deckOf(ref: String): DrawDeck? {
        val p = ref.split("/")
        return if ((p.size == 3 || p.size == 4) && p[0] == "pack") PackArt.deck(p[1], p[2]) else null
    }

    /** A pack card's visible edge in card units when its deck has another shape than ours, else null. */
    fun outline(ref: String): Rect? {
        val d = deckOf(ref) ?: return null
        if (d.shape.standard) return null
        val (s, at) = fitted(d.shape)
        return Rect(at, Size(d.shape.width.toFloat() * s, d.shape.height.toFloat() * s))
    }

    /** The corner radius of a pack card's edge, in card units. */
    fun radius(it: String): Float = deckOf(it)?.let { d -> min(d.shape.radius.toFloat() * fitted(d.shape).first, g.radius) } ?: g.radius

    /** Where a deck of [shape] sits in a standard card: its scale and top-left corner (as large as fits, centered). */
    private fun fitted(shape: Shape): Pair<Float, Offset> {
        val b = g.border
        val sw = shape.width.toFloat(); val sh = shape.height.toFloat()
        val s = min((g.width - b) / sw, (g.height - b) / sh)
        return s to Offset((g.width - sw * s) / 2, (g.height - sh * s) / 2)
    }

    /**
     * The face at its own shape inside a standard card's space, fitted and centered: as tall as our cards and narrower
     * (or the other way round), with the table showing around it, not a border. Same as web/src/packs.ts inCard.
     */
    private fun DrawScope.inCard(f: DrawFace, shape: Shape, key: String) {
        val b = g.border
        val sw = shape.width.toFloat(); val sh = shape.height.toFloat()
        val (s, at) = fitted(shape)
        val r = min(shape.radius.toFloat() * s, g.radius)
        val size = Size(sw * s, sh * s)
        drawRoundRect(faceColour, at, size, CornerRadius(r))
        translate(at.x, at.y) {
            scale(s, s, Offset.Zero) {
                clipPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, sw, sh, CornerRadius(r / s))) }) {
                    drawRoundRect(f.background?.let(::colour) ?: faceColour, Offset.Zero, Size(sw, sh), CornerRadius(r / s))
                    for (e in f.elements) element(e, key, sw)
                }
            }
        }
        drawRoundRect(edge, at + Offset(b / 2, b / 2), Size(size.width - b, size.height - b), CornerRadius(r), style = Stroke(b))
    }

    private fun DrawScope.paint(e: DrawElement, draw: (Color, androidx.compose.ui.graphics.drawscope.DrawStyle) -> Unit) {
        e.fill?.let { draw(colour(it), Fill) }
        e.stroke?.let { if (e.strokeWidth > 0) draw(colour(it), Stroke(e.strokeWidth.toFloat())) }
    }

    private fun DrawScope.element(e: DrawElement, key: String, shapeW: Float) {
        val x = e.x.toFloat(); val y = e.y.toFloat(); val w = e.w.toFloat(); val h = e.h.toFloat()
        when (e.type) {
            "rect" -> paint(e) { c, st -> drawRoundRect(c, Offset(x, y), Size(w, h), CornerRadius(e.radius.toFloat()), style = st) }
            "ellipse" -> paint(e) { c, st -> drawOval(c, Offset(x, y), Size(w, h), style = st) }
            "path" -> {
                val path = e.suit?.let { suitPath(it) } ?: path(e.path ?: return)
                val vb = if (e.suit != null) listOf(0.0, 0.0, 100.0, 100.0) else e.viewBox
                val fill = e.fill?.let(::colour) ?: e.suit?.let { suitColour(it) }
                val body: DrawScope.() -> Unit = {
                    fill?.let { drawPath(path, it) }
                    e.stroke?.let { if (e.strokeWidth > 0) drawPath(path, colour(it), style = Stroke(e.strokeWidth.toFloat())) }
                }
                if (vb != null && w > 0 && h > 0) {
                    val k = min(w / vb[2].toFloat(), h / vb[3].toFloat())
                    rotate(e.rotate.toFloat(), Offset(x + w / 2, y + h / 2)) {
                        translate(x + (w - vb[2].toFloat() * k) / 2, y + (h - vb[3].toFloat() * k) / 2) {
                            scale(k, k, Offset.Zero) { translate(-vb[0].toFloat(), -vb[1].toFloat()) { body() } }
                        }
                    }
                } else body()
            }
            "text" -> text(e)
            "image" -> image(e, key)
            "pips" -> {
                val n = e.value.toString()
                val path = e.suit?.let { suitPath(it) } ?: path(e.path ?: return)
                val vb = if (e.suit != null) listOf(0.0, 0.0, 100.0, 100.0) else e.viewBox ?: listOf(0.0, 0.0, 100.0, 100.0)
                val fill = e.fill?.let(::colour) ?: e.suit?.let { suitColour(it) } ?: ink
                for ((fx, fy) in g.pips.layouts[n].orEmpty()) {
                    val size = (if (n == "1") g.pips.aceSize else g.pips.size) * (w / g.width)
                    val px = x + fx * w; val py = y + fy * h
                    val k = size / max(vb[2], vb[3]).toFloat()
                    rotate(if (fy > 0.5f && n != "1") 180f else 0f, Offset(px, py)) {
                        translate(px - size / 2, py - size / 2) { scale(k, k, Offset.Zero) { translate(-vb[0].toFloat(), -vb[1].toFloat()) { drawPath(path, fill) } } }
                    }
                }
            }
        }
    }

    private fun DrawScope.text(e: DrawElement) {
        val t = e.text ?: return
        val size = e.size.toFloat()
        val style = TextStyle(
            fontFamily = if (e.font == "display") displayFont else FontFamily.SansSerif,
            fontWeight = if (e.weight == "bold") FontWeight.Bold else FontWeight.Normal,
            fontSize = 100.sp, color = e.fill?.let(::colour) ?: ink,
        )
        val layout = measurer.measure(t, style)
        val k = size / 100.sp.toPx()
        val tw = layout.size.width * k
        val sx = if (e.maxWidth > 0 && tw > e.maxWidth) e.maxWidth.toFloat() / tw else 1f
        val x = e.x.toFloat(); val y = e.y.toFloat()
        val left = when (e.align) { "centre" -> x - tw * sx / 2; "end" -> x - tw * sx; else -> x }
        rotate(e.rotate.toFloat(), Offset(x, y - size * 0.35f)) {
            translate(left, y - layout.firstBaseline * k) { scale(k * sx, k, Offset.Zero) { drawText(layout) } }
        }
    }

    private fun DrawScope.image(e: DrawElement, key: String) {
        val path = e.image ?: return
        val sheet = e.cell != null && e.columns > 0 && e.rows > 0
        val bmp = PackArt.image(key, path, if (sheet) 2048 else 1024) ?: return
        // The source rectangle in the decoded picture (which may be smaller than the original).
        var sx = 0f; var sy = 0f; var sw = bmp.width.toFloat(); var sh = bmp.height.toFloat()
        if (sheet) {
            sw = bmp.width.toFloat() / e.columns; sh = bmp.height.toFloat() / e.rows
            sx = (e.cell!! % e.columns) * sw; sy = (e.cell!! / e.columns) * sh
        }
        val x = e.x.toFloat(); val y = e.y.toFloat(); val w = e.w.toFloat(); val h = e.h.toFloat()
        if (w <= 0 || h <= 0) return
        if (e.fit == "contain") {
            val k = min(w / sw, h / sh)
            val dw = sw * k; val dh = sh * k
            drawImage(bmp, IntOffset(sx.roundToInt(), sy.roundToInt()), IntSize(sw.roundToInt(), sh.roundToInt()),
                IntOffset((x + (w - dw) / 2).roundToInt(), (y + (h - dh) / 2).roundToInt()), IntSize(dw.roundToInt(), dh.roundToInt()), filterQuality = FilterQuality.High)
        } else {
            // Cover: crop the source to the box's shape, centered.
            val k = max(w / sw, h / sh)
            val cw = w / k; val ch = h / k
            val cx = sx + (sw - cw) / 2; val cy = sy + (sh - ch) / 2
            drawImage(bmp, IntOffset(cx.roundToInt(), cy.roundToInt()), IntSize(cw.roundToInt(), ch.roundToInt()),
                IntOffset(x.roundToInt(), y.roundToInt()), IntSize(w.roundToInt(), h.roundToInt()), filterQuality = FilterQuality.High)
        }
    }

    /** The corner tab, as on tarot cards: the label, and the suit symbol under it. Mirrors corner in packs.ts. */
    private fun DrawScope.corner(c: DrawCorner) {
        val x = 8f; val y = 8f; val w = 46f
        val colour = c.suit?.let { suitColour(it) } ?: c.colour?.let(::colour) ?: ink
        val symbol = c.suit != null || c.path != null
        val h = if (symbol) 76f else 44f
        drawRoundRect(faceColour, Offset(x, y), Size(w, h), CornerRadius(10f))
        drawRoundRect(edge, Offset(x, y), Size(w, h), CornerRadius(10f), style = Stroke(2f))
        text(DrawElement("text", (x + w / 2).toDouble(), (y + 32).toDouble(), text = c.label, size = 30.0, align = "centre", font = "display", weight = "bold",
            fill = null, maxWidth = (w - 10).toDouble()), colour)
        if (symbol) {
            val path = c.suit?.let { suitPath(it) } ?: path(c.path!!)
            val vb = if (c.suit != null) listOf(0.0, 0.0, 100.0, 100.0) else c.viewBox ?: listOf(0.0, 0.0, 100.0, 100.0)
            val size = 26f; val k = size / max(vb[2], vb[3]).toFloat()
            translate(x + w / 2 - size / 2, y + 54 - size / 2) { scale(k, k, Offset.Zero) { translate(-vb[0].toFloat(), -vb[1].toFloat()) { drawPath(path, colour) } } }
        }
    }

    private fun DrawScope.text(e: DrawElement, colour: Color) {
        val style = TextStyle(fontFamily = displayFont, fontWeight = FontWeight.Bold, fontSize = 100.sp, color = colour)
        val layout = measurer.measure(e.text ?: return, style)
        val k = e.size.toFloat() / 100.sp.toPx()
        val tw = layout.size.width * k
        val sx = if (tw > e.maxWidth) e.maxWidth.toFloat() / tw else 1f
        translate(e.x.toFloat() - tw * sx / 2, e.y.toFloat() - layout.firstBaseline * k) { scale(k * sx, k, Offset.Zero) { drawText(layout) } }
    }

    private fun suitColour(s: String) = if (s == "H" || s == "D") red else ink
    private fun suitPath(s: String): Path = path(g.suits.getValue(s))

    companion object {
        private val paths = ConcurrentHashMap<String, Path>()
        fun path(d: String): Path = paths.getOrPut(d) { runCatching { PathParser().parsePathString(d).toPath() }.getOrElse { Path() } }

        /** "#RRGGBB" or "#RRGGBBAA" (CSS order: alpha last). */
        fun colour(s: String): Color {
            val h = s.removePrefix("#")
            val rgb = h.take(6).toLong(16)
            val a = if (h.length == 8) h.substring(6).toLong(16) else 0xFF
            return Color((a shl 24) or rgb)
        }
    }
}
