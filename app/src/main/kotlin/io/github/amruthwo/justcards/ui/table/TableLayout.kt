// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Klondike
import io.github.amruthwo.justcards.core.ZoneKind
import io.github.amruthwo.justcards.ui.Design
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** Where one card goes: top-left corner, width, rotation (degrees) and stacking order. All in px. */
data class Slot(val x: Float, val y: Float, val width: Float, val rotation: Float, val z: Float, val zone: String, val index: Int, val shown: Boolean = true)

/** Areas of the table, for labels and for working out where a dragged card was dropped. */
data class TableAreas(
    val deck: Rect,
    val discard: Rect,
    val table: Rect,
    val hand: Rect,
    val seats: Map<String, Rect>,
    val handWidth: Float,
    val cardWidth: Float,
    /** Extra piles some games have (Klondike's columns and foundations): where a card dropped there lands. */
    val piles: Map<String, Rect> = emptyMap(),
)

/**
 * Lays out every card of [state] for the player [me] in a [w] x [h] px area: other players along the top, the
 * deck, discard pile and table in the middle, and [me]'s hand fanned along the bottom.
 */
class TableLayout(private val w: Float, private val h: Float, private val density: Float, private val me: String) {
    private val aspect = Design.tokens.layout.cardAspect
    private val maxRotate = Design.tokens.layout.handMaxRotate
    private val landscape = w > h * 1.15f
    private fun dp(v: Float) = v * density

    private val seatedHandW = min(min(w / 4.4f, (h / if (landscape) 3.7f else 4.2f) / aspect), dp(132f))
    // Without a hand of your own (table mode, watching) the cards may grow much larger on a tablet. Set per layout().
    var handW = seatedHandW
        private set
    var cardW = min(handW * 0.82f, dp(104f))
        private set
    private val handH get() = handW * aspect
    private val cardH get() = cardW * aspect
    private val pad = dp(12f)
    private val seatedTop = h - seatedHandW * aspect * 1.08f - pad
    // Watching (no seat): no hand, so the table gets the whole height. Set per layout().
    private var handTop = seatedTop

    fun layout(state: GameState, selected: Set<Int>): Pair<Map<Int, Slot>, TableAreas> {
        if (state.game == Klondike.id) return solitaire(state)
        val seated = state.handOf(me) != null
        handW = if (seated) seatedHandW else min(min(w / 4.4f, (h / 2.4f) / aspect), dp(264f))
        cardW = min(handW * 0.82f, dp(if (seated) 104f else 208f))
        handTop = if (seated) seatedTop else h + handH * 0.2f
        val slots = HashMap<Int, Slot>(state.cards.size * 2)
        val others = state.players.filter { it.id != me }

        // Hand: a gentle fan along the bottom.
        val handRect = Rect(0f, handTop - handH * 0.2f, w, h.coerceAtLeast(handTop - handH * 0.2f))
        state.handOf(me)?.let { z -> fan(z.id, z.cards.map { it.id }, handTop, selected, slots) }

        // Other players along the top: small fans of (usually) backs.
        val seatH = if (others.isEmpty()) 0f else cardH * 0.62f + dp(28f)
        val seats = HashMap<String, Rect>()
        if (others.isNotEmpty()) {
            val seatW = w / others.size
            val ow = min(cardW * 0.5f, seatW * 0.5f)
            others.forEachIndexed { i, p ->
                val r = Rect(i * seatW, 0f, (i + 1) * seatW, seatH)
                seats[p.id] = r
                val z = state.handOf(p.id) ?: return@forEachIndexed
                val n = z.cards.size
                val room = r.width - pad * 2 - ow
                val step = if (n <= 1) 0f else min(ow * 0.32f, room / (n - 1))
                val total = step * (n - 1) + ow
                z.cards.forEachIndexed { k, c ->
                    slots[c.id] = Slot(r.center.x - total / 2 + k * step, r.top + dp(24f), ow, 0f, 10f + k, z.id, k)
                }
            }
        }

        // Middle: piles and table.
        val midTop = seatH + pad
        val midBottom = handRect.top - pad
        val deckRect: Rect
        val discardRect: Rect
        val tableRect: Rect
        // Room between the piles for their labels ("Discard · 52").
        val gap = max(pad * 1.5f, dp(84f) - cardW)
        if (landscape) {
            val y = midTop + (midBottom - midTop - cardH) / 2
            deckRect = Rect(pad * 2, y, pad * 2 + cardW, y + cardH)
            discardRect = Rect(deckRect.right + gap, y, deckRect.right + gap + cardW, y + cardH)
            tableRect = Rect(discardRect.right + pad * 3, midTop, w - pad * 2, midBottom)
        } else {
            val pilesW = cardW * 2 + gap
            val x = (w - pilesW) / 2
            deckRect = Rect(x, midTop, x + cardW, midTop + cardH)
            discardRect = Rect(x + cardW + gap, midTop, x + pilesW, midTop + cardH)
            tableRect = Rect(pad, deckRect.bottom + pad * 1.5f, w - pad, midBottom)
        }
        state.zone(GameState.DECK)?.let { stack(it.id, it.cards.map { c -> c.id }, deckRect, false, slots) }
        state.zone(GameState.DISCARD)?.let { stack(it.id, it.cards.map { c -> c.id }, discardRect, true, slots) }
        state.zones.filter { it.kind == ZoneKind.TABLE }.forEach { z -> spread(z.id, z.cards.map { it.id }, tableRect, selected, slots) }

        return slots to TableAreas(deckRect, discardRect, tableRect, handRect, seats, handW, cardW)
    }

    /**
     * Klondike: stock and waste top left, four foundations top right, seven columns below, each cascading down
     * (face-down cards closer together), squeezed if a column grows too long for the screen.
     */
    private fun solitaire(state: GameState): Pair<Map<Int, Slot>, TableAreas> {
        val slots = HashMap<Int, Slot>(64)
        val gap = dp(4f)
        val cw = min((w - dp(8f) - gap * 6) / 7, if (landscape) (h - pad * 3) / 3.4f / aspect else dp(96f))
        val ch = cw * aspect
        val left = (w - (cw * 7 + gap * 6)) / 2
        fun x(i: Int) = left + i * (cw + gap)
        val top = pad
        val piles = HashMap<String, Rect>()
        val deckRect = Rect(x(0), top, x(0) + cw, top + ch)
        val wasteRect = Rect(x(1), top, x(1) + cw, top + ch)
        Klondike.foundations.forEachIndexed { i, f -> piles[f] = Rect(x(3 + i), top, x(3 + i) + cw, top + ch) }
        state.zone(GameState.DECK)?.let { stackAt(it.id, it.cards.map { c -> c.id }, deckRect, cw, slots) }
        state.zone(GameState.DISCARD)?.let { stackAt(it.id, it.cards.map { c -> c.id }, wasteRect, cw, slots) }
        for (f in Klondike.foundations) state.zone(f)?.let { stackAt(it.id, it.cards.map { c -> c.id }, piles.getValue(f), cw, slots) }
        val colTop = top + ch + pad * 1.5f
        val room = h - colTop - pad
        Klondike.columns.forEachIndexed { i, c ->
            val z = state.zone(c) ?: return@forEachIndexed
            val down = z.cards.count { !it.up }
            val up = z.cards.size - down
            // Spread out while there's room (more of each card shows); squeezed below when a column gets long.
            var downStep = ch * 0.14f
            var upStep = ch * 0.36f
            val need = down * downStep + (up - 1).coerceAtLeast(0) * upStep + ch
            if (need > room) { val k = (room - ch) / (need - ch); downStep *= k; upStep *= k }
            var y = colTop
            z.cards.forEachIndexed { k, p ->
                slots[p.id] = Slot(x(i), y, cw, 0f, 200f + k, z.id, k)
                y += if (p.up) upStep else downStep
            }
            piles[c] = Rect(x(i), colTop, x(i) + cw, max(colTop + ch, y - (if (z.cards.lastOrNull()?.up == true) upStep else downStep) + ch))
        }
        val nowhere = Rect(0f, h * 2, w, h * 2)
        return slots to TableAreas(deckRect, wasteRect, Rect(0f, colTop, w, h), nowhere, emptyMap(), handW, cw, piles)
    }

    /** A neat pile at [r] (no mess): only the top few cards are drawn. */
    private fun stackAt(zone: String, ids: List<Int>, r: Rect, cw: Float, out: MutableMap<Int, Slot>) {
        ids.forEachIndexed { i, id ->
            val nudge = min(i / 10, 3) * dp(0.6f)
            out[id] = Slot(r.left - nudge, r.top - nudge, cw, 0f, 100f + i, zone, i, shown = ids.size - 1 - i < 3)
        }
    }

    /** Spacing of a fan of [n] cards: the step between cards and the left edge. */
    private fun fanMetrics(n: Int): Pair<Float, Float> {
        val room = w - pad * 2 - handW
        val step = if (n <= 1) 0f else min(handW * 0.62f, room / (n - 1))
        return step to (w - (step * (n - 1) + handW)) / 2
    }

    /** Where position [p] (0..n-1, fractional allowed) of a fan of [n] cards lies: x, y and rotation. */
    private fun fanAt(n: Int, p: Float): Triple<Float, Float, Float> {
        val (step, left) = fanMetrics(n)
        val t = if (n <= 1) 0f else (p - (n - 1) / 2f) / ((n - 1) / 2f) // -1..1
        val spread = min(1f, n / 10f)
        return Triple(left + p * step, handTop + t * t * handH * 0.08f * spread, t * maxRotate * spread)
    }

    private fun fan(zone: String, ids: List<Int>, top: Float, selected: Set<Int>, out: MutableMap<Int, Slot>) {
        val n = ids.size
        val lift = handH * Design.tokens.layout.liftFraction
        ids.forEachIndexed { i, id ->
            val (x, y, rot) = fanAt(n, i.toFloat())
            out[id] = Slot(x, y + (top - handTop) - if (id in selected) lift else 0f, handW, rot, 1000f + i, zone, i)
        }
    }

    /**
     * Where [held] would go in [me]'s hand if dropped with its centre at [x]: a fractional position 0..n, where n is
     * the number of other cards in the hand. Rounded, it is the index to insert at.
     */
    fun gapAt(state: GameState, held: Int, x: Float): Float {
        val n = (state.handOf(me)?.cards?.count { it.id != held } ?: 0) + 1
        val (step, left) = fanMetrics(n)
        if (step == 0f) return 0f
        return ((x - handW / 2 - left) / step).coerceIn(0f, (n - 1).toFloat())
    }

    /**
     * [me]'s hand with room opening for [held] at fractional position [gap]: each card eases aside according to how
     * close it is to the finger, so the gap follows the finger smoothly instead of jumping between arrangements.
     */
    fun handWithGap(state: GameState, held: Int, gap: Float, selected: Set<Int>): Map<Int, Slot> {
        val z = state.handOf(me) ?: return emptyMap()
        val others = z.cards.filter { it.id != held }
        val n = others.size + 1
        val lift = handH * Design.tokens.layout.liftFraction
        val out = HashMap<Int, Slot>()
        others.forEachIndexed { j, c ->
            // 0 when well left of the finger, 1 when well right of it, smooth in between.
            val push = 1f / (1f + exp(-(j + 0.5f - gap) * 6f))
            val p = j + push
            val (x, y, rot) = fanAt(n, p)
            out[c.id] = Slot(x, y - if (c.id in selected) lift else 0f, handW, rot, 1000f + p, z.id, z.cards.indexOfFirst { it.id == c.id })
        }
        return out
    }

    /** A pile: only the top few cards are drawn, each nudged a little so the pile looks thick. */
    private fun stack(zone: String, ids: List<Int>, r: Rect, messy: Boolean, out: MutableMap<Int, Slot>) {
        val n = ids.size
        ids.forEachIndexed { i, id ->
            val depth = n - 1 - i // 0 = top
            val nudge = min(i / 8, 4) * dp(0.8f)
            val rot = if (messy) ((id * 2654435761L) % 7 - 3).toFloat() else 0f
            out[id] = Slot(r.left - nudge, r.top - nudge, cardW, rot, 100f + i, zone, i, shown = depth < 4)
        }
    }

    /** The table: rows of overlapping cards, centred. */
    private fun spread(zone: String, ids: List<Int>, r: Rect, selected: Set<Int>, out: MutableMap<Int, Slot>) {
        val n = ids.size
        if (n == 0) return
        val tw = min(cardW, r.height / aspect)
        val th = tw * aspect
        val minStep = tw * 0.34f
        val perRow = max(1, ((r.width - tw) / minStep).toInt() + 1)
        val rows = (n + perRow - 1) / perRow
        val rowStep = if (rows <= 1) 0f else min(th * 0.55f, (r.height - th) / (rows - 1))
        val lift = th * 0.12f
        val blockH = th + rowStep * (rows - 1)
        val top = r.top + max(0f, (r.height - blockH) / 2)
        for (row in 0 until rows) {
            val inRow = ids.subList(row * perRow, min(n, (row + 1) * perRow))
            val step = if (inRow.size <= 1) 0f else min(tw * 1.08f, (r.width - tw) / (inRow.size - 1))
            val total = step * (inRow.size - 1) + tw
            val left = r.left + (r.width - total) / 2
            inRow.forEachIndexed { k, id ->
                val i = row * perRow + k
                out[id] = Slot(left + k * step, top + row * rowStep - if (id in selected) lift else 0f, tw, 0f, 500f + i, zone, i)
            }
        }
    }

    companion object {
        /** Index a card dropped with its centre at [x] would take among [others] (slots of the target zone, without it). */
        fun indexAt(x: Float, others: List<Slot>): Int = others.count { it.x + it.width / 2 < x }

        fun near(a: Offset, r: Rect, margin: Float) = a.x in (r.left - margin)..(r.right + margin) && a.y in (r.top - margin)..(r.bottom + margin)
    }
}
