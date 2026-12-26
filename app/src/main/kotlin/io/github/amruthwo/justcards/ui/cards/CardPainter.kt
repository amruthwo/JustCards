// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.cards

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.luminance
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import io.github.amruthwo.justcards.core.Rank
import io.github.amruthwo.justcards.core.Suit
import io.github.amruthwo.justcards.ui.CardGeometry
import io.github.amruthwo.justcards.ui.Design
import io.github.amruthwo.justcards.ui.ThemeSpec
import io.github.amruthwo.justcards.ui.hex
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What a face shows; null rank means a back. [face] names a card from a deck file (tarot, Switcheroo). A text card
 * (Say What?) has its words in [text], its [kind] ("prompt" or "answer") and, for a prompt, [pick] when given.
 */
data class Face(
    val rank: Rank?, val suit: Suit?, val red: Boolean, val face: String? = null, val back: String? = null,
    val text: String? = null, val kind: String? = null, val pick: Int? = null,
)

/**
 * Draws cards from design/cards.json, in card units (the geometry's width x height) scaled to the canvas.
 * Mirrors web/src/cards.ts: change both together.
 */
class CardPainter(
    private val theme: ThemeSpec,
    private val fourColor: Boolean,
    private val measurer: TextMeasurer,
    /** A pack deck whose back face-down cards show ("pack/<key>/<deck>", the game's vars.back), or null for the theme's. */
    private val backRef: String? = null,
    /** Large print: a big corner index and one big rank and suit in the middle, for small screens and tired eyes. */
    private val large: Boolean = false,
) {
    private val pack by lazy { PackPainter(theme, measurer) }
    /** Draws a round's wild cards: amber, the same in every theme (design/themes.json wildCard). */
    val wild: CardPainter by lazy {
        val w = Design.tokens.wildCard
        CardPainter(theme.copy(card = theme.card.copy(face = w.face, edge = w.edge, ink = w.ink, red = w.red, court = w.court, courtLine = w.courtLine)), fourColor, measurer, backRef, large)
    }
    private val g: CardGeometry = Design.cards
    private val c = theme.card
    private val face = hex(c.face); private val edge = hex(c.edge); private val ink = hex(c.ink); private val red = hex(c.red)
    private val court = hex(c.court); private val courtLine = hex(c.courtLine)
    private val back = hex(c.back); private val backPattern = hex(c.backPattern); private val backAccent = hex(c.backAccent)
    private val font = if (c.font == "serif") FontFamily.Serif else FontFamily.SansSerif

    fun color(f: Face): Color {
        if ((fourColor || f.suit == Suit.STARS) && f.suit != null) {
            // By the cards, not the theme: a dark theme can have white cards (Midnight, Ember).
            val m = if (face.luminance() < 0.5f) Design.tokens.fourColorDark else Design.tokens.fourColor
            return hex(m.getValue(code(f.suit)))
        }
        return if (f.red) red else ink
    }

    fun draw(scope: DrawScope, f: Face) = with(scope) {
        val s = size.width / g.width
        scale(s, s, pivot = Offset.Zero) {
            when {
                f.rank == null -> (f.back ?: backRef).let { ref ->
                    if (ref == null || !pack.drawBack(this, ref)) {
                        // A pack deck of another shape (tarot) that uses the theme's back: drawn at its shape.
                        val r = ref?.let { pack.outline(it) }
                        if (r == null) drawBack() else translate(r.left - g.border / 2, r.top - g.border / 2) { drawBack(r.width + g.border, r.height + g.border, pack.radius(it = ref)) }
                    }
                }
                f.text != null -> drawText(f)
                f.face?.startsWith("pack/") == true -> pack.drawFace(this, f.face)
                f.face?.startsWith("tarot/") == true -> drawTarot(f.face)
                f.face?.startsWith("switch/") == true -> drawSwitch(f.face)
                f.face?.startsWith("tee/") == true -> drawTee(f.face)
                else -> drawFace(f)
            }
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

    /** Text centered on [x], baseline at [baseline], in card units. [maxWidth] squeezes it horizontally ("10"). */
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

    // ---- Text cards (Say What?) ----

    private val promptFill = hex(theme.ui.primaryContainer); private val promptInk = hex(theme.ui.onPrimaryContainer)
    private val brandFont = io.github.amruthwo.justcards.ui.JcType.brand

    /** A run of a line: words or a blank, at x (card units from TEXT.x) and w wide. */
    private class Piece(val text: String?, val x: Float, val w: Float)
    private class Fitted(val size: Float, val lines: List<List<Piece>>)
    private val fitted = HashMap<String, Fitted>()
    private val ems = HashMap<String, Float>()

    /** A string's width in ems of the brand font at [weight] (independent of the screen's density). */
    private fun DrawScope.em(t: String, weight: Int): Float = ems.getOrPut("$weight|$t") {
        measurer.measure(t, TextStyle(fontFamily = brandFont, fontWeight = FontWeight(weight), fontSize = 100.sp)).size.width / 100.sp.toPx()
    }

    /** Mirrors textTokens in web/src/cards.ts: words, parts after a hyphen (joined), and long words cut when [split]. */
    private fun DrawScope.tokens(text: String, size: Float, weight: Int, split: Boolean): List<Pair<String, Boolean>> {
        val out = mutableListOf<Pair<String, Boolean>>()
        for (word in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            word.split(Regex("(?<=-)(?=.)")).forEachIndexed { k, part ->
                if (split && !BLANK.containsMatchIn(part) && em(part, weight) * size > TEXT.w) {
                    var cur = ""; var first = true
                    for (ch in part) {
                        if (cur.isNotEmpty() && em("$cur$ch-", weight) * size > TEXT.w) { out += "$cur-" to (!first || k > 0); first = false; cur = ch.toString() } else cur += ch
                    }
                    out += cur to (!first || k > 0)
                } else out += part to (k > 0)
            }
        }
        return out
    }

    /** Mirrors wrapText in web/src/cards.ts. */
    private fun DrawScope.wrap(text: String, size: Float, weight: Int, split: Boolean): List<List<Piece>>? {
        val space = em(" ", weight) * size
        val lines = mutableListOf<List<Piece>>()
        var line = mutableListOf<Piece>(); var x = 0f
        for ((word, join) in tokens(text, size, weight, split)) {
            val parts = mutableListOf<Piece>()
            var wx = 0f; var at = 0
            for (m in BLANK.findAll(word)) {
                if (m.range.first > at) { val t = word.substring(at, m.range.first); val w = em(t, weight) * size; parts += Piece(t, wx, w); wx += w }
                parts += Piece(null, wx, size * TEXT.blankEm); wx += size * TEXT.blankEm
                at = m.range.last + 1
            }
            if (at < word.length) { val t = word.substring(at); val w = em(t, weight) * size; parts += Piece(t, wx, w); wx += w }
            if (wx > TEXT.w) return null
            val gap = if (join) 0f else space
            if (line.isNotEmpty() && x + gap + wx > TEXT.w) { lines += line; line = mutableListOf(); x = 0f }
            val base = if (line.isNotEmpty()) x + gap else 0f
            for (p in parts) line += Piece(p.text, base + p.x, p.w)
            x = base + wx
        }
        if (line.isNotEmpty()) lines += line
        return lines
    }

    /** Mirrors fitText in web/src/cards.ts: whole words down to TEXT.keep, then breaking long words, down to TEXT.min. */
    private fun DrawScope.fit(text: String, weight: Int): Fitted = fitted.getOrPut("$weight|$text") {
        fun fits(sz: Float, split: Boolean) = wrap(text, sz, weight, split)?.takeIf { it.size * sz * TEXT.line <= TEXT.bottom - TEXT.top }
        var sz = TEXT.max
        while (sz >= TEXT.keep) { fits(sz, false)?.let { return@getOrPut Fitted(sz, it) }; sz -= TEXT.step }
        sz = TEXT.max
        while (sz >= TEXT.min) { fits(sz, true)?.let { return@getOrPut Fitted(sz, it) }; sz -= TEXT.step }
        Fitted(TEXT.min, wrap(text, TEXT.min, weight, true).orEmpty())
    }

    private fun DrawScope.words(t: String, x: Float, baseline: Float, size: Float, weight: Int, color: Color, alpha: Float = 1f) {
        val layout = measurer.measure(t, TextStyle(fontFamily = brandFont, fontWeight = FontWeight(weight), fontSize = 100.sp, color = color.copy(alpha = alpha)))
        val k = size / 100.sp.toPx()
        translate(x, baseline - layout.firstBaseline * k) { scale(k, k, Offset.Zero) { drawText(layout) } }
    }

    /**
     * A text card: a prompt on the theme's primary container color with each blank as a rounded slot, or an answer on
     * the card's paper, in JC Flex; a speech-bubble mark and "Say What?" at the foot ("PICK 2" in its place on a prompt
     * that takes more than one). Mirrors textCardSvg in web/src/cards.ts.
     */
    private fun DrawScope.drawText(f: Face) {
        val prompt = f.kind == "prompt"
        val fill = if (prompt) promptFill else face
        val inkC = if (prompt) promptInk else ink
        val weight = if (prompt) 800 else 600
        val text = f.text.orEmpty()
        cardShape(fill)
        val fitText = fit(text, weight)
        val size = fitText.size
        fitText.lines.forEachIndexed { i, ln ->
            val y = TEXT.top + size * (0.9f + i * TEXT.line)
            for (p in ln) {
                if (p.text == null) drawRoundRect(inkC.copy(alpha = 0.22f), Offset(TEXT.x + p.x, y - size * 0.72f), Size(p.w, size * 0.86f), CornerRadius(size * 0.43f))
                else words(p.text, TEXT.x + p.x, y, size, weight, inkC)
            }
        }
        val m = TEXT.mark; val mx = TEXT.markX; val my = TEXT.markY
        val markC = inkC.copy(alpha = 0.75f)
        drawRoundRect(markC, Offset(mx, my), Size(m, m * 0.74f), CornerRadius(m * 0.3f))
        drawPath(Path().apply { moveTo(mx + m * 0.22f, my + m * 0.68f); relativeLineTo(-m * 0.06f, m * 0.3f); relativeLineTo(m * 0.32f, -m * 0.3f); close() }, markC)
        val picks = (f.pick ?: BLANK.findAll(text).count().coerceAtLeast(1)).coerceIn(1, 3)
        if (prompt && picks > 1) {
            drawRoundRect(inkC, Offset(TEXT.brandX, my - 4f), Size(84f, 30f), CornerRadius(15f))
            val t = "PICK $picks"
            words(t, TEXT.brandX + 42f - em(t, 800) * 18f / 2, my + 17f, 18f, 800, fill)
        } else words("Say What?", TEXT.brandX, TEXT.brandY, TEXT.brand, 800, inkC, 0.75f)
    }

    private fun DrawScope.corner(f: Face, color: Color) {
        val ix = g.index
        if (f.rank == Rank.JOKER) {
            "JOKER".forEachIndexed { i, ch -> text(ch.toString(), ix.x, 40f + i * 30f, 30f, color) }
            return
        }
        if (large) {
            val lp = LARGE
            text(f.rank!!.label, lp.x, lp.rankBaseline, lp.rankSize, color, maxWidth = lp.rankWidth)
            f.suit?.let { pip(it, lp.x, lp.pipTop + lp.pipSize / 2, lp.pipSize, false, color) }
            return
        }
        text(f.rank!!.label, ix.x, ix.rankBaseline, ix.rankSize, color, maxWidth = ix.rankSize * 0.82f)
        f.suit?.let { pip(it, ix.x, ix.pipTop + ix.pipSize / 2, ix.pipSize, false, color) }
    }

    /** A tarot card: its picture, as tall as the card, on the theme's card face. */
    private fun DrawScope.drawTarot(face: String) {
        val W = g.width; val H = g.height
        cardShape(this@CardPainter.face)
        val art = Courts.tarot(face) ?: return
        val m = g.border * 2.5f
        val k = min((W - 2 * m) / art.width, (H - 2 * m) / art.height)
        val w = art.width * k; val h = art.height * k
        drawImage(art, dstOffset = IntOffset(((W - w) / 2).roundToInt(), ((H - h) / 2).roundToInt()),
            dstSize = IntSize(w.roundToInt(), h.roundToInt()), filterQuality = FilterQuality.High)
        tarotIndex(face)
        rotate(180f, Offset(W / 2, H / 2)) { tarotIndex(face) }
    }

    /**
     * The corner tab of a tarot card, so a fanned hand can be read: the trump's number (a star for the Excuse), or
     * the rank and the French suit pip (wands clubs, cups hearts, swords spades, pentacles diamonds). Mirrors
     * tarotIndex in web/src/cards.ts.
     */
    private fun DrawScope.tarotIndex(face: String) {
        val key = face.removePrefix("tarot/")
        val x = 8f; val y = 8f; val w = 46f
        if (key.startsWith("major-")) {
            val n = key.removePrefix("major-").toInt()
            drawRoundRect(ink, Offset(x, y), Size(w, 44f), CornerRadius(10f))
            text(if (n == 0) "★" else n.toString(), x + w / 2, y + 32, if (n >= 10) 26f else 30f, this@CardPainter.face)
            return
        }
        val suit = when (key.substringBefore("-")) { "wands" -> Suit.CLUBS; "cups" -> Suit.HEARTS; "swords" -> Suit.SPADES; else -> Suit.DIAMONDS }
        val color = if (suit.red) red else ink
        val label = when (val r = key.substringAfter("-")) { "ace" -> "1"; "page" -> "J"; "knight" -> "C"; "queen" -> "Q"; "king" -> "K"; else -> r }
        drawRoundRect(this@CardPainter.face, Offset(x, y), Size(w, 76f), CornerRadius(10f))
        drawRoundRect(edge, Offset(x, y), Size(w, 76f), CornerRadius(10f), style = Stroke(2f))
        text(label, x + w / 2, y + 32, 30f, color, maxWidth = w - 12)
        pip(suit, x + w / 2, y + 54, 26f, false, color)
    }

    /** One of Tee Time's own cards. Mirrors teeSvg in web/src/cards.ts. */
    private fun DrawScope.drawTee(face: String) {
        val W = g.width; val H = g.height
        val t = g.tee
        val key = face.removePrefix("tee/")
        val n = key.toIntOrNull() ?: 0
        val fill = hex(when (key) { "eagle" -> t.eagle; "mulligan" -> t.mulligan; else -> t.bands.getValue(if (n <= 4) "fairway" else if (n <= 8) "rough" else "hazard") })
        val white = Color.White
        cardShape(fill)
        val cx = W / 2; val cy = H / 2
        // The ball: white, with a ring of faint dimples.
        drawCircle(white, t.ball, Offset(cx, cy))
        for (i in 0 until 10) {
            val a = i / 10.0 * 2 * Math.PI
            drawCircle(Color.Black.copy(alpha = 0.07f), t.dimple, Offset(cx + kotlin.math.cos(a).toFloat() * t.ball * 0.8f, cy + kotlin.math.sin(a).toFloat() * t.ball * 0.8f))
        }
        fun glyph(d: String, x: Float, y: Float, size: Float, c: Color) = translate(x - size / 2, y - size / 2) {
            scale(size / 100f, size / 100f, Offset.Zero) { drawPath(switchPath(d), c) }
        }
        when (key) {
            "eagle" -> { glyph(t.glyphs.getValue("wing"), cx, cy - 14, 112f, fill); text("−3", cx, cy + 58, 38f, fill) }
            "mulligan" -> glyph(t.glyphs.getValue("flag"), cx + 4, cy, 104f, fill)
            else -> text(key, cx, cy + t.centreText * 0.36f, t.centreText, fill)
        }
        // 6 and 9 are underlined, so they read the right way up in the turned corner.
        val turnable = key == "6" || key == "9"
        fun bar(x: Float, y: Float, w: Float, h: Float, c: Color) { if (turnable) drawRoundRect(c, Offset(x - w / 2, y), Size(w, h), CornerRadius(h / 2)) }
        bar(cx, cy + t.centreText * 0.36f + 8, t.centreText * 0.46f, 7f, fill)
        val corner = {
            val x = g.index.x + 4
            when (key) {
                "eagle" -> text("−3", x + 2, 50f, t.cornerText * 0.8f, white)
                "mulligan" -> glyph(t.glyphs.getValue("flag"), x, 36f, t.cornerGlyph, white)
                else -> { text(key, x + if (key.length > 1) 4 else 0, 50f, t.cornerText, white); bar(x, 54f, t.cornerText * 0.5f, 4f, white) }
            }
        }
        corner()
        rotate(180f, Offset(W / 2, H / 2)) { corner() }
    }

    /** One of Switcheroo's own cards. Mirrors switchSvg in web/src/cards.ts. */
    private fun DrawScope.drawSwitch(face: String) {
        val W = g.width; val H = g.height
        val sw = g.switch
        val colour = io.github.amruthwo.justcards.core.SwitchDeck.colour(face)
        val value = io.github.amruthwo.justcards.core.SwitchDeck.value(face)
        val fill = hex(colour?.let { sw.colours.getValue(it) } ?: sw.wild)
        val white = Color.White
        cardShape(fill)
        // The white panel in the middle, with the value in the card's color (wild cards: the four-colour wheel).
        val p = sw.panel.size
        drawRoundRect(white, Offset((W - p) / 2, (H - p) / 2), Size(p, p), CornerRadius(sw.panel.radius))
        val cx = W / 2; val cy = H / 2
        fun glyph(d: String, x: Float, y: Float, size: Float, c: Color) = translate(x - size / 2, y - size / 2) {
            scale(size / 100f, size / 100f, Offset.Zero) { drawPath(switchPath(d), c) }
        }
        fun wheel(x: Float, y: Float, r: Float) = sw.colours.values.forEachIndexed { i, hx ->
            drawArc(hex(hx), -90f + i * 90f, 90f, true, Offset(x - r, y - r), Size(2 * r, 2 * r))
        }
        when (value) {
            "skip", "reverse" -> glyph(sw.glyphs.getValue(value), cx, cy, 120f, fill)
            "draw2" -> text("+2", cx, cy + sw.centreText * 0.36f, sw.centreText, fill)
            "wild" -> wheel(cx, cy, sw.wheel)
            "wild4" -> { wheel(cx, cy, sw.wheel); text("+4", cx, cy + sw.centreText * 0.3f, sw.centreText * 0.8f, white) }
            "swap" -> { wheel(cx, cy, sw.wheel); glyph(sw.glyphs.getValue("swap"), cx, cy, 96f, white) }
            else -> text(value, cx, cy + sw.centreText * 0.36f, sw.centreText, fill)
        }
        // Corners: the value small, and the color's symbol under it, both white.
        val corner = {
            val x = g.index.x + 4
            when (value) {
                "skip", "reverse", "swap" -> glyph(sw.glyphs.getValue(value), x, 34f, sw.cornerText, white)
                "wild" -> wheel(x, 34f, sw.cornerText * 0.42f)
                "draw2" -> text("+2", x, 48f, sw.cornerText, white)
                "wild4" -> text("+4", x, 48f, sw.cornerText, white)
                else -> text(value, x, 48f, sw.cornerText, white)
            }
            colour?.let { glyph(sw.symbols.getValue(it), x, 76f, sw.cornerSymbol, white) }
        }
        corner()
        rotate(180f, Offset(W / 2, H / 2)) { corner() }
    }

    private fun DrawScope.drawFace(f: Face) {
        val W = g.width; val H = g.height
        val color = color(f)
        cardShape(face)
        corner(f, color)
        rotate(180f, Offset(W / 2, H / 2)) { corner(f, color) }
        val cs = g.court
        if (large && f.rank != Rank.JOKER && f.suit != null) {
            // One big rank and suit in the middle, in place of the pips and the court picture.
            val lp = LARGE
            text(f.rank!!.label, W / 2, lp.centreBaseline, lp.centreRank, color, maxWidth = lp.centreWidth)
            pip(f.suit, W / 2, lp.centrePipY, lp.centrePip, false, color)
            return
        }
        when (f.rank) {
            Rank.JOKER -> {
                courtPanel()
                translate(W / 2 - 60, H / 2 - 66) { scale(1.2f, 1.2f, Offset.Zero) { drawPath(star, color) } }
                text("JOKER", W / 2, H / 2 + 84, 26f, color, spacing = 3f)
            }
            Rank.JACK, Rank.QUEEN, Rank.KING -> f.suit?.let { suit ->
                // A cropped court card from Chris Aguilar's deck (tools/make-courts.sh), fitted into the panel.
                val art = Courts.get(f.rank, suit, fourColor) ?: return@let
                val bw = W - 2 * cs.insetX; val bh = H - 2 * cs.insetY
                val k = min(bw / art.width, bh / art.height)
                val w = art.width * k; val h = art.height * k
                drawImage(
                    art, dstOffset = IntOffset((W - w).div(2).roundToInt(), (H - h).div(2).roundToInt()),
                    dstSize = IntSize(w.roundToInt(), h.roundToInt()), filterQuality = FilterQuality.High,
                )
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

    /**
     * Where a card's visible edge is, in card units, when it isn't the whole card: a pack card of another shape
     * (face or back). The table's shadow and selection outline follow it. Null for a full-size card.
     */
    fun outline(f: Face): Rect? = (if (f.rank == null) f.back ?: backRef else f.face)?.let { pack.outline(it) }
    fun outlineRadius(f: Face): Float = (if (f.rank == null) f.back ?: backRef else f.face)?.let { pack.radius(it) } ?: g.radius

    /** The theme's back, [W] x [H] card units (another size for a pack deck of another shape: cut to fit, not squashed). */
    private fun DrawScope.drawBack(W: Float = g.width, H: Float = g.height, R: Float = g.radius) {
        val m = 14f
        val b = g.border
        drawRoundRect(back, Offset(b / 2, b / 2), Size(W - b, H - b), CornerRadius(R))
        drawRoundRect(edge, Offset(b / 2, b / 2), Size(W - b, H - b), CornerRadius(R), style = Stroke(b))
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
        fun code(s: Suit) = s.code
        private fun parse(d: String) = PathParser().parsePathString(d).toPath()
        private val paths by lazy { Design.cards.suits.mapValues { parse(it.value) } }
        private val star by lazy { parse(Design.cards.star) }
        private val switchPaths = java.util.concurrent.ConcurrentHashMap<String, androidx.compose.ui.graphics.Path>()
        private fun switchPath(d: String) = switchPaths.getOrPut(d) { parse(d) }
    }
}

/**
 * Large-print card sizes, in card units (250 x 350). The same numbers are in web/src/cards.ts (LARGE): change both.
 * The corner is 1.7 times the usual index; the middle holds one rank and suit as big as fits between the corners.
 */
private object LARGE {
    const val x = 36f; const val rankBaseline = 70f; const val rankSize = 66f; const val rankWidth = 58f
    const val pipTop = 80f; const val pipSize = 40f
    const val centreBaseline = 200f; const val centreRank = 118f; const val centreWidth = 112f
    const val centrePipY = 250f; const val centrePip = 76f
}

private val BLANK = Regex("_{3,}")

/**
 * Text card geometry and sizes, in card units (250 x 350). The same numbers are in web/src/cards.ts (TEXT): change both.
 */
private object TEXT {
    const val x = 20f; const val w = 210f; const val top = 30f; const val bottom = 286f
    const val max = 40f; const val keep = 32f; const val min = 20f; const val step = 2f; const val line = 1.18f; const val blankEm = 2.4f
    const val markX = 20f; const val markY = 306f; const val mark = 24f; const val brandX = 52f; const val brandY = 326f; const val brand = 19f
}

