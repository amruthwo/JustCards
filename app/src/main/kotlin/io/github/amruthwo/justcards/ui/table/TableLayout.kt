// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.GameView
import io.github.amruthwo.justcards.core.Solitaire
import io.github.amruthwo.justcards.core.ZoneKind
import io.github.amruthwo.justcards.ui.Design
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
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
    /** A pack's own zones and tokens ([TableLayout.isExtra]): where each lies, for labels and dropping. */
    val extra: Map<String, Rect> = emptyMap(),
    /** Seats round the edge of a table screen ([TableLayout] "ring"): the seat names' text size in px, else 0. */
    val ringText: Float = 0f,
    /** Folded melds (Ladder Rummy on a crowded table): where each one's label goes; empty when they lie open. */
    val melds: List<Rect> = emptyList(),
    /** Melds on a small screen: the other seats are only their name line, which then has the card count. */
    val slim: Boolean = false,
    /** Free play: each pile's handle (its count; tap for the pile menu, drag to move the pile). */
    val chips: Map<String, Rect> = emptyMap(),
    /** Free play: the grid of places, for dropping on an empty one. */
    val grid: Grid? = null,
    /** Free play: where a card dropped starts a new row of your area, and that row's zone id. */
    val newRow: Pair<String, Rect>? = null,
    /** Free play: the strip of piles beyond this screen's grid, and how far it can scroll (px). */
    val strip: Rect? = null,
    val stripMax: Float = 0f,
)

/**
 * Free play's grid of places: [cols] x [rows] cells of [cellW] x [cellH] from ([left], [top]); a card of width [cw]
 * lies at the top middle of its cell. Mirrors Grid in web/src/table.ts.
 */
data class Grid(val left: Float, val top: Float, val cellW: Float, val cellH: Float, val cols: Int, val rows: Int, val cw: Float) {
    fun card(c: Int, r: Int, aspect: Float) = Rect(left + c * cellW + (cellW - cw) / 2, top + r * cellH, left + c * cellW + (cellW + cw) / 2, top + r * cellH + cw * aspect)
    /** The cell under [p], if any. */
    fun cellAt(p: Offset): Pair<Int, Int>? {
        val c = ((p.x - left) / cellW).toInt(); val r = ((p.y - top) / cellH).toInt()
        return if (p.x >= left && p.y >= top && c in 0 until cols && r in 0 until rows) c to r else null
    }
}

/**
 * Lays out every card of [state] for the player [me] in a [w] x [h] px area: other players along the top, the
 * deck, discard pile and table in the middle, and [me]'s hand fanned along the bottom.
 */
/** How far down each row of the pyramid lies, as a share of a card's height (web table.ts PYRAMID_STEP). */
const val PYRAMID_STEP = 0.5f

/** Palace (beating@1): how far a face-up table card lies down over the face-down one, as a share of a card's height (web table.ts PALACE_DROP). */
const val PALACE_DROP = 0.22f

/** Fan Tan (sevens@1): the least share of a card's width each card of a row shows (web table.ts SEVENS_STEP). */
const val SEVENS_STEP = 0.34f

/** Fan Tan: on a short screen, how much of a row the row below may cover at most (web table.ts SEVENS_OVERLAP). */
const val SEVENS_OVERLAP = 0.45f
/** Room under a pile for its label ("Burned · 3"), kept clear of what lies below it, in dp (web table.ts PILE_LABEL). */
const val PILE_LABEL = 20f
/** Below this card width, in dp, a table's melds fold to a card or two each with a label (web table.ts MELD_FOLD). */
const val MELD_FOLD = 48f
/** How much of a folded meld's card shows above the row below it; the label sits at the bottom of that part (web table.ts MELD_SHOW). */
const val MELD_SHOW = 0.64f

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
    /** Palace: other seats have their table cards beside their hand (set per layout()), and the seat name line's height. */
    private var palaceBeside = false
    private var seatLabelH = 0f
    private val seatedTop = h - seatedHandW * aspect * 1.08f - pad
    // Watching (no seat): no hand, so the table gets the whole height. Set per layout().
    private var handTop = seatedTop

    /**
     * [places]: on a table screen, where people moved seats to match where they really sit (player id to place
     * round the edge, [Seats.arrange]); empty keeps turn order.
     */
    fun layout(state: GameState, selected: Set<Int>, game: GameView? = null, ccw: Boolean = false, places: Map<String, Int> = emptyMap(), scroll: Float = 0f): Pair<Map<Int, Slot>, TableAreas> {
        spanL = 0f; spanR = w
        Solitaire.of(state.game)?.let { return if (it.layout == "pyramid") pyramid(state, game) else solitaire(state, it) }
        if (game == null && state.game == io.github.amruthwo.justcards.core.Freestyle.id) return freePlay(state, selected, ccw, places, scroll)
        if (game?.vars?.get("layout") == "golf" || state.vars["layout"] == "golf") return golf(state, game?.vars ?: state.vars, ccw, places)
        if (game?.vars?.get("layout") == "blanks") return blanks(state, game, selected, ccw)
        val seated = state.handOf(me) != null
        handW = if (seated) seatedHandW else min(min(w / 4.4f, (h / 2.4f) / aspect), dp(264f))
        // Round the table: nobody's hand at the bottom (a table screen, or watching) on a screen big enough, so the
        // seats go round the edge in turn order, like people round a real table, and the cards play in the middle.
        // Not on a phone on its side: the middle gets too small. Mirrors table.ts.
        val ring = !seated && w >= dp(600f) && h >= dp(440f) && state.players.isNotEmpty()
        // Room for a seat above and below the middle and a card in it.
        cardW = minOf(handW * 0.82f, dp(if (seated) 104f else 208f), if (ring) (h - dp(80f)) / 2.5f / aspect else Float.MAX_VALUE)
        handTop = if (seated) seatedTop else h + handH * 0.2f
        val slots = HashMap<Int, Slot>(state.cards.size * 2)
        // The others in turn order, starting with whoever plays after you: left to right across the top, or right
        // to left when play goes counter-clockwise (then the next player sits on your right).
        val others = state.players.indexOfFirst { it.id == me }.let { i -> if (i < 0) state.players else state.players.drop(i + 1) + state.players.take(i) }
            .let { if (ccw) it.reversed() else it }

        // Hand: a gentle fan along the bottom.
        val handRect = Rect(0f, handTop - handH * 0.2f, w, h.coerceAtLeast(handTop - handH * 0.2f))
        state.handOf(me)?.let { z -> fan(z.id, z.cards.map { it.id }, handTop, selected, slots) }

        // Other players along the top: small fans of (usually) backs. In a pack's game, their own piles and rows
        // sit small under their hand.
        val plain = game?.vars?.get("layout") != "tricks" && game?.vars?.get("layout") != "reading"
        // Palace: each player's table cards, face up over face down, in front of their seat.
        val palace = game?.vars?.get("layout") == "palace"
        // Round the table, seats above and below take their table cards too: the piles in between get what's left.
        if (palace && ring) {
            val label = (2.2f * min(w, h) / 100f).coerceIn(dp(15f), dp(32f)) * 1.6f + dp(4f)
            cardW = min(cardW, (h - 2 * (label + dp(4f) + dp(44f) * aspect * (1 + PALACE_DROP) + dp(6f)) - pad * 4 - dp(30f)) / (2.24f * aspect))
        }
        val ownedSmall = min(cardW * 0.42f, dp(44f))
        val hasOwned = plain && state.zones.any { isExtra(it) && it.owner != null && it.owner != me }
        // The seat's name line: 24dp, or round the table as tall as its larger text (TableView uses ringText).
        val ringText = if (ring) (2.2f * min(w, h) / 100f).coerceIn(dp(15f), dp(32f)) else 0f
        val labelH = if (ring) ringText * 1.6f + dp(4f) else dp(24f)
        // A crowded table (seats narrower than 100dp, so five or more others on a phone held upright): two rows of
        // seats, the first half of the turn order above, the rest below and centered. Mirrors table.ts (SEAT_MIN).
        val rows = if (others.size > 1 && w / others.size < dp(100f)) 2 else 1
        val perRow = (others.size + rows - 1) / rows
        val seatW = if (ring) max(dp(150f), min(w * (if (others.size <= 4) 0.22f else 0.17f), dp(340f))) else w / max(1, perRow)
        // Palace: a seat wide enough for both has its table cards beside the hand rather than under it.
        // On a tight seat they may shrink by up to a quarter to fit there.
        val besideSmall = min(ownedSmall, (seatW - pad * 2 - min(cardW * 0.5f, seatW * 0.5f) * 1.5f) / (1.08f * 2 + 1))
        palaceBeside = palace && !ring && besideSmall >= ownedSmall * 0.75f
        val palaceSmall = if (palaceBeside) besideSmall else ownedSmall
        val palaceRowW = palaceSmall * (1.08f * 2 + 1)
        seatLabelH = labelH
        var rowH = if (others.isEmpty()) 0f else cardH * 0.62f + labelH + dp(4f) +
            if (hasOwned && !palaceBeside) ownedSmall * aspect * (if (palace) 1 + PALACE_DROP else 1f) + dp(6f) else 0f
        // Melds with a big group on a small screen: when the seats would leave the table under 30% of the height, the
        // others' hands shrink to their name line (with the card count). By the screen and the group only, so it doesn't
        // change mid-game. Mirrors table.ts.
        val slim = game?.vars?.get("layout") == "melds" && !ring && handRect.top - pad * 2 - rowH * rows - (if (landscape) 0f else cardH + pad * 1.5f) < h * 0.3f
        if (slim) rowH = labelH + dp(4f)
        val seatH = if (ring) 0f else rowH * rows
        val seats = HashMap<String, Rect>()
        val placed = if (ring) Seats.arrange(others.map { it.id }, places) else emptyList()
        if (others.isNotEmpty()) {
            val ow = min(cardW * 0.5f, seatW * 0.5f)
            others.forEachIndexed { i, p ->
                val row = i / perRow; val col = i % perRow
                val inRow = if (row == rows - 1) others.size - row * perRow else perRow
                val left = (w - inRow * seatW) / 2 + col * seatW
                val r = if (ring) ringSeat(placed.indexOf(p.id), others.size, seatW, rowH) else Rect(left, row * rowH, left + seatW, row * rowH + rowH)
                seats[p.id] = r
                val z = state.handOf(p.id)?.takeIf { p.id != dummyOf(state, game) } ?: return@forEachIndexed
                val n = z.cards.size
                val beside = if (palaceBeside) palaceRowW + pad else 0f
                val room = r.width - pad * 2 - ow - beside
                val step = if (n <= 1) 0f else min(ow * 0.32f, room / (n - 1))
                val total = step * (n - 1) + ow
                val cx = r.left + (r.width - beside) / 2
                if (slim) { z.cards.forEachIndexed { k, c -> slots[c.id] = Slot(cx - dp(8f), r.top, dp(16f), 0f, 10f + k, z.id, k, shown = false) }; return@forEachIndexed }
                z.cards.forEachIndexed { k, c ->
                    slots[c.id] = Slot(cx - total / 2 + k * step, r.top + labelH, ow, 0f, 10f + k, z.id, k)
                }
            }
        }

        // Middle: piles and table.
        val midTop = seatH + pad
        val midBottom = handRect.top - pad
        // The middle of the table: inside the ring of seats, or between the seats along the top and your hand.
        val inner = if (ring) Rect(seatW + pad * 2, rowH + pad * 2, w - seatW - pad * 2, h - rowH - pad * 2) else Rect(pad, midTop, w - pad, midBottom)
        var deckRect: Rect
        var discardRect: Rect
        var tableRect: Rect
        // Palace: three piles across the middle (upright or round the table) must fit its width, and round the table its height.
        if (palace && (ring || !landscape)) cardW = minOf(cardW, (inner.width - max(pad * 1.5f, dp(84f) - cardW) * 2) / 3f, if (ring) (inner.height - dp(30f)) / aspect else Float.MAX_VALUE)
        // Palace held upright: my table cards go under the piles (and their labels), so on a short screen the piles give
        // up room for them (palaceRows makes them 0.9 of a pile card).
        if (palace && !landscape && !ring && state.zones.any { (it.id == "up:$me" || it.id == "down:$me") && it.cards.isNotEmpty() })
            cardW = max(dp(24f), min(cardW, (midBottom - midTop - pad * 1.5f - dp(PILE_LABEL) - dp(22f)) / (aspect * (1 + 0.9f * (1 + PALACE_DROP)))))
        // Room between the piles for their labels ("Discard · 52").
        val gap = max(pad * 1.5f, dp(84f) - cardW)
        if (game?.vars?.get("layout") == "tricks") {
            // Trick games: no piles; the middle is the trick, laid out toward whoever played each card.
            var t = inner
            // Bridge: dummy's face-up hand in a row across the top of the middle, big enough to read and to play from.
            dummyOf(state, game)?.let { d -> state.handOf(d) }?.let { dz ->
                val n = dz.cards.size
                val dw = minOf(cardW * 0.9f, inner.width / (1 + 0.42f * (n - 1)), inner.height * 0.3f / aspect)
                val step = if (n <= 1) 0f else min(dw * 0.62f, (inner.width - dw) / (n - 1))
                val left = inner.left + (inner.width - (step * (n - 1) + dw)) / 2
                dz.cards.forEachIndexed { i, c -> slots[c.id] = Slot(left + i * step, inner.top - if (c.id in selected) dw * 0.15f else 0f, dw, 0f, 700f + i, dz.id, i) }
                t = Rect(inner.left, inner.top + dw * aspect + pad, inner.right, inner.bottom)
            }
            // A pack's trick game (tricks@1) shows the deck only for a turned-up trump, not the cards left over from the deal.
            val kitty = state.zone(GameState.DECK)?.takeIf { it.cards.isNotEmpty() && (game?.id?.startsWith("pack:") != true || it.cards.last().up) }
            val deck = if (kitty != null) Rect(t.center.x - cardW / 2, t.center.y - cardH / 2, t.center.x + cardW / 2, t.center.y + cardH / 2) else OFF
            kitty?.let { stack(it.id, it.cards.map { c -> c.id }, deck, false, slots) }
            trick(state, game, t, seats, slots, ring)
            owned(state, t, seats, selected, slots)
            return slots to TableAreas(deck, OFF, t, handRect, seats, handW, cardW, ringText = ringText)
        }
        if (game?.vars?.get("layout") == "corners") {
            // Kings in the Corner: the deck in the middle of a 3 x 3 grid, a pile on each side of it, kings in the corners.
            val t = inner
            val extra = HashMap<String, Rect>()
            val deck = corners(state, t, extra, slots)
            return slots to TableAreas(deck, OFF, t, handRect, seats, handW, cardW, extra = extra, ringText = ringText)
        }
        if (game?.vars?.get("layout") == "sevens") {
            // Fan Tan: four suit rows across the middle, no piles.
            val extra = HashMap<String, Rect>()
            sevens(state, inner, extra, slots)
            return slots to TableAreas(OFF, OFF, inner, handRect, seats, handW, cardW, extra = extra, ringText = ringText)
        }
        if (game?.vars?.get("layout") == "reading") {
            // A tarot reading: no piles to play with, so the spread gets the whole middle.
            deckRect = OFF; discardRect = OFF
            tableRect = inner
        } else if (ring) {
            // Piles in the middle; with cards on the table, the piles above them, or beside them on a short screen.
            val pilesW = cardW * 2 + gap
            val busy = state.zone(GameState.TABLE)?.cards?.isNotEmpty() == true
            val side = busy && inner.height < cardH * 1.8f + pad * 3
            val y = if (busy && !side) inner.top else inner.top + (inner.height - cardH) / 2 - dp(10f)
            val x = if (side) inner.left else inner.left + (inner.width - pilesW) / 2
            deckRect = Rect(x, y, x + cardW, y + cardH)
            discardRect = Rect(x + cardW + gap, y, x + pilesW, y + cardH)
            tableRect = when {
                side -> Rect(x + pilesW + pad * 2, inner.top, inner.right, inner.bottom)
                busy -> Rect(inner.left, y + cardH + pad * 3, inner.right, inner.bottom)
                else -> inner
            }
        } else if (landscape) {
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
        // Palace: a third pile, the burned cards, after the discard pile (the three centered together).
        val piles = HashMap<String, Rect>()
        if (palace) {
            val step = cardW + gap
            if (landscape && !ring) {
                val b = discardRect.translate(step, 0f)
                piles[io.github.amruthwo.justcards.core.pack.PackBeatingGame.BURNED] = b
                tableRect = Rect(b.right + pad * 3, tableRect.top, max(b.right + pad * 3, tableRect.right), tableRect.bottom)
            } else {
                deckRect = deckRect.translate(-step / 2, 0f); discardRect = discardRect.translate(-step / 2, 0f)
                piles[io.github.amruthwo.justcards.core.pack.PackBeatingGame.BURNED] = discardRect.translate(step, 0f)
                if (!ring) tableRect = Rect(tableRect.left, min(tableRect.bottom, tableRect.top + dp(PILE_LABEL)), tableRect.right, tableRect.bottom)
            }
            // Upright on a short screen: my table cards beside the piles, in one row, when that gives bigger cards than
            // one under the other.
            val n = max(state.zone("up:$me")?.cards?.size ?: 0, state.zone("down:$me")?.cards?.size ?: 0)
            if (!landscape && !ring && n > 0) {
                val midH = midBottom - midTop
                val rowShare = 0.9f * (1.1f * (n - 1) + 1)
                var sw = (inner.width - pad * 2 - dp(168f)) / (1 + rowShare) // gaps of 84dp - sw
                if (dp(84f) - sw < pad * 1.5f) sw = (inner.width - pad * 5) / (3 + rowShare)
                sw = minOf(sw, (midH - dp(PILE_LABEL)) / aspect, (midH - dp(22f)) / (aspect * 0.9f * (1 + PALACE_DROP)))
                if (sw > cardW * 1.1f) {
                    cardW = sw
                    val g = max(pad * 1.5f, dp(84f) - sw)
                    val y = midTop + max(0f, (midH - cardH - dp(PILE_LABEL)) / 2)
                    deckRect = Rect(inner.left, y, inner.left + sw, y + cardH)
                    discardRect = deckRect.translate(sw + g, 0f)
                    piles[io.github.amruthwo.justcards.core.pack.PackBeatingGame.BURNED] = discardRect.translate(sw + g, 0f)
                    val right = discardRect.right + sw + g + pad * 2
                    tableRect = Rect(right, midTop, max(right, inner.right), midBottom)
                }
            }
            piles.forEach { (zid, r) -> state.zone(zid)?.let { stack(it.id, it.cards.map { c -> c.id }, r, false, slots) } }
        }
        state.zone(GameState.DECK)?.let { stack(it.id, it.cards.map { c -> c.id }, deckRect, false, slots) }
        state.zone(GameState.DISCARD)?.let { stack(it.id, it.cards.map { c -> c.id }, discardRect, true, slots) }
        val extra = HashMap<String, Rect>()
        if (palace) tableRect = palaceRows(state, tableRect, palaceSmall, seats, selected, slots, extra)
        else if (plain) tableRect = extras(state, tableRect, ownedSmall, seats, selected, slots, extra)
        val groups = game?.vars?.get("groups")?.split(",")?.mapNotNull { it.toIntOrNull() }
        var melds = emptyList<Rect>()
        state.zones.filter { it.kind == ZoneKind.TABLE && it.owner == null && !isExtra(it) }.forEach { z ->
            if (z.id == GameState.TABLE && groups != null) melds = grouped(z.id, z.cards.map { it.id }, groups, game.vars["labels"]?.split(";")?.filter { it.isNotEmpty() }.orEmpty(), tableRect, slots)
            else spread(z.id, z.cards.map { it.id }, tableRect, selected, slots,
                // A tarot reading shows its few cards large, side by side.
                if (game?.vars?.get("layout") == "reading") min(tableRect.width / (z.cards.size * 1.12f), dp(220f))
                // Round the table, cards shrink (to 60%) rather than overlap, so each can be read from afar.
                else if (ring) max(cardW * 0.6f, min(cardW, tableRect.width / (z.cards.size * 1.06f))) else cardW)
        }
        // A tarot reading: cards dealt upside down lie that way.
        state.zone(GameState.TABLE)?.let { z ->
            game?.vars?.get("reversed")?.split(",")?.mapNotNull { it.toIntOrNull() }?.forEach { i ->
                z.cards.getOrNull(i)?.let { p -> slots[p.id]?.let { slots[p.id] = it.copy(rotation = 180f) } }
            }
        }

        return slots to TableAreas(deckRect, discardRect, tableRect, handRect, seats, handW, cardW, piles, extra = extra, ringText = ringText, melds = melds, slim = slim)
    }

    /**
     * Palace (beating@1): each player's table cards, a row of face-down cards with the face-up ones lying a little
     * lower over them ([PALACE_DROP]). Yours lie along the bottom of the [table] area, just above your hand (their place
     * is recorded as "up:<you>" in [extra], for swapping before play); the others' sit small along the bottom of their
     * seat. Returns what is left of the table area. Mirrors palaceRows() in web/src/table.ts.
     */
    private fun palaceRows(state: GameState, table: Rect, small: Float, seats: Map<String, Rect>, selected: Set<Int>, out: MutableMap<Int, Slot>, extra: MutableMap<String, Rect>): Rect {
        fun down(pid: String) = state.zone("down:$pid")?.cards.orEmpty()
        fun up(pid: String) = state.zone("up:$pid")?.cards.orEmpty()
        fun lay(pid: String, left: Float, top: Float, cw: Float, step: Float, z0: Float, lift: Boolean) {
            down(pid).forEachIndexed { i, c -> out[c.id] = Slot(left + i * step, top, cw, 0f, z0 + i, "down:$pid", i) }
            up(pid).forEachIndexed { i, c ->
                out[c.id] = Slot(left + i * step, top + cw * aspect * PALACE_DROP - if (lift && c.id in selected) cw * aspect * 0.12f else 0f, cw, 0f, z0 + 20 + i, "up:$pid", i)
            }
        }
        var r = table
        val n = max(down(me).size, up(me).size)
        if (n > 0) {
            val label = dp(16f)
            // Palace has no cards on the table itself, so its whole area is free for them.
            val cw = minOf(cardW * 0.9f, (r.height - label - dp(6f)) / (aspect * (1 + PALACE_DROP)), r.width / (n * 1.1f))
            val step = cw * 1.1f
            val used = label + cw * aspect * (1 + PALACE_DROP) + dp(6f)
            val top = r.bottom - used + label
            val rowW = step * (n - 1) + cw
            val left = r.left + (r.width - rowW) / 2
            extra["up:$me"] = Rect(left, top, left + rowW, top + cw * aspect * (1 + PALACE_DROP))
            lay(me, left, top, cw, step, 200f, true)
            r = Rect(r.left, r.top, r.right, max(r.top, r.bottom - used))
        }
        for ((pid, seat) in seats) {
            if (pid == me) continue
            val k = max(down(pid).size, up(pid).size)
            if (k == 0) continue
            val step = small * 1.08f
            val rowW = step * (k - 1) + small
            if (palaceBeside) lay(pid, seat.right - pad - rowW, seat.top + seatLabelH, small, step, 300f, false)
            else lay(pid, seat.center.x - rowW / 2, seat.bottom - small * aspect * (1 + PALACE_DROP) - dp(4f), small, step, 300f, false)
        }
        return r
    }

    /**
     * Fan Tan (sevens@1): the four suit rows in [r], one under another, or two by two when that gives bigger cards (a
     * phone on its side). Each row has a place for every rank, ace on the left to king on the right, and its cards
     * overlap like a fan, each showing at least [SEVENS_STEP] of its width, so every index can be read and the top end
     * shows whole. The line along the top is for the pot. Records each row's place in [extra] (for dropping, and the
     * outline of an empty row's starting place). Mirrors sevens() in web/src/table.ts.
     */
    private fun sevens(state: GameState, r: Rect, extra: MutableMap<String, Rect>, out: MutableMap<Int, Slot>) {
        val rows = state.zones.filter { it.id.startsWith("row:") }
        if (rows.isEmpty()) return
        val potH = dp(22f)
        val area = Rect(r.left, r.top + potH, r.right, max(r.top + potH, r.bottom))
        val gapX = pad
        val gapY = dp(6f)
        // On a short screen the rows may overlap, each lower one covering up to [SEVENS_OVERLAP] of the one above
        // (the indexes along the top stay in sight).
        fun fit(cols: Int): Float {
            val per = (rows.size + cols - 1) / cols
            val wEach = (area.width - gapX * (cols - 1)) / cols
            return min(wEach / (1 + 12 * SEVENS_STEP), area.height / (1 + (per - 1) * (1 - SEVENS_OVERLAP)) / aspect)
        }
        val cols = if (fit(2) > fit(1) * 1.1f) 2 else 1
        val per = (rows.size + cols - 1) / cols
        val cw = min(fit(cols), cardW)
        val ch = cw * aspect
        val wEach = (area.width - gapX * (cols - 1)) / cols
        val step = min(cw * 0.62f, (wEach - cw) / 12)
        val rowStep = if (per <= 1) 0f else min(ch + gapY, (area.height - ch) / (per - 1))
        val rowW = cw + 12 * step
        val blockW = rowW * cols + gapX * (cols - 1)
        val blockH = ch + rowStep * (per - 1)
        val left0 = area.left + (area.width - blockW) / 2
        val top0 = area.top + max(0f, (area.height - blockH) / 2)
        extra["pot"] = Rect(left0, top0 - potH, left0 + blockW, top0)
        rows.forEachIndexed { i, z ->
            val x = left0 + (i % cols) * (rowW + gapX)
            val y = top0 + (i / cols) * rowStep
            extra[z.id] = Rect(x, y, x + rowW, y + ch)
            z.cards.forEachIndexed { k, c ->
                val v = state.card(c.id).rank.value
                out[c.id] = Slot(x + (v - 1) * step, y, cw, 0f, 300f + i * 20 + v, z.id, k)
            }
        }
    }

    /**
     * Free play: the middle is a grid of places, 6 x 3 on a phone held upright, 8 x 3 on its side or a tablet, 10 x 4 on
     * a table screen ([gridSize]). Each pile lies at its cell as a stack (top card, a count), a row running right over
     * the empty cells beside it, or a column running down. Piles beyond this grid go in a strip under it that
     * scrolls sideways ([scroll] px). Your area (up to three rows) lies just above your hand, or beside the grid on
     * a screen on its side; the others' sit small at their seats. Mirrors freePlay() in web/src/table.ts.
     */
    private fun freePlay(state: GameState, selected: Set<Int>, ccw: Boolean, places: Map<String, Int>, scroll: Float): Pair<Map<Int, Slot>, TableAreas> {
        val fp = io.github.amruthwo.justcards.core.FreePlay
        val slots = HashMap<Int, Slot>(state.cards.size * 2)
        val seated = state.handOf(me) != null
        val ring = !seated && w >= dp(600f) && h >= dp(440f) && state.players.isNotEmpty()
        // On its side (not a table screen): the others sit in a column down the left (and the right, when watching),
        // your area takes a column on the right, and your hand peeks up from the bottom edge between them.
        val side = landscape && !ring
        handW = if (seated) seatedHandW else min(min(w / 4.4f, (h / 2.4f) / aspect), dp(264f))
        // Your hand peeks up from the bottom edge (its lower index off screen; all of it a fifth off on its side).
        handTop = if (!seated) h + handH * 0.2f else if (side) h - handH * 0.8f - pad * 0.5f else h - handH * 0.92f - pad * 0.5f
        val handRect = Rect(0f, handTop - handH * 0.2f, w, h.coerceAtLeast(handTop - handH * 0.2f))
        val others = state.players.indexOfFirst { it.id == me }.let { i -> if (i < 0) state.players else state.players.drop(i + 1) + state.players.take(i) }
            .let { if (ccw) it.reversed() else it }
        // Cards in the others' hands are only backs: small enough to leave the middle room, smaller still when the seats
        // take two rows.
        val crowded = !ring && !side && others.size > 1 && w / others.size < dp(100f)
        val seatCard = minOf(handW * 0.82f, dp(104f), h * 0.16f / aspect) * if (crowded) 0.75f else 1f
        cardW = seatCard
        val small = min(seatCard * 0.42f, dp(44f))
        val hasOwned = state.zones.any { fp.areaOf(it.id)?.first.let { o -> o != null && o != me } }
        val ringText = if (ring) (2.2f * min(w, h) / 100f).coerceIn(dp(15f), dp(32f)) else 0f
        val labelH = if (ring) ringText * 1.6f + dp(4f) else dp(24f)
        // The others' areas overlap the bottom of their (face-down) hand a little.
        val rowH0 = if (others.isEmpty()) 0f else seatCard * aspect * 0.62f + labelH + dp(4f) + if (hasOwned) small * aspect * 0.6f + dp(2f) else 0f
        val seats = HashMap<String, Rect>()
        val sideW = if (side && (others.isNotEmpty() || seated)) min(w * 0.22f, dp(200f)) else 0f
        var leftCol = false; var rightCol = seated && side
        var seatsH = 0f
        var ringW = 0f
        if (ring) {
            ringW = max(dp(150f), min(w * (if (others.size <= 4) 0.22f else 0.17f), dp(340f)))
            val placed = Seats.arrange(others.map { it.id }, places)
            others.forEach { p -> seats[p.id] = ringSeat(placed.indexOf(p.id), others.size, ringW, rowH0) }
        } else if (side) {
            // Seated: everyone down the left. Watching: half down each side.
            val left = if (seated) others else others.take((others.size + 1) / 2)
            val right = others.drop(left.size)
            for ((col, ps) in listOf(0 to left, 1 to right)) {
                if (ps.isEmpty()) continue
                if (col == 0) leftCol = true else rightCol = true
                val rh = min(rowH0, (h - pad) / ps.size)
                val x = if (col == 0) 0f else w - sideW
                ps.forEachIndexed { i, p -> seats[p.id] = Rect(x, pad / 2 + i * rh, x + sideW, pad / 2 + (i + 1) * rh) }
            }
        } else {
            // Along the top; two rows when crowded (seats narrower than 100dp). Mirrors the other layouts.
            val rows = if (crowded) 2 else 1
            val perRow = (others.size + rows - 1) / rows
            val seatW = w / max(1, perRow)
            others.forEachIndexed { i, p ->
                val row = i / perRow; val col = i % perRow
                val inRow = if (row == rows - 1) others.size - row * perRow else perRow
                val left = (w - inRow * seatW) / 2 + col * seatW
                seats[p.id] = Rect(left, row * rowH0, left + seatW, (row + 1) * rowH0)
            }
            seatsH = if (others.isEmpty()) 0f else rows * rowH0
        }
        // The others' hands: small fans of backs under their names.
        for (p in others) {
            val r = seats[p.id] ?: continue
            val z = state.handOf(p.id) ?: continue
            val ow = min(seatCard * 0.5f, r.width * 0.5f)
            val n = z.cards.size
            val step = if (n <= 1) 0f else min(ow * 0.32f, (r.width - pad * 2 - ow) / (n - 1))
            val total = step * (n - 1) + ow
            z.cards.forEachIndexed { k, c -> slots[c.id] = Slot(r.center.x - total / 2 + k * step, r.top + labelH, ow, 0f, 10f + k, z.id, k) }
        }
        if (side && seated) { spanL = if (leftCol) sideW else 0f; spanR = w - sideW }
        state.handOf(me)?.let { z -> fan(z.id, z.cards.map { it.id }, handTop, selected, slots) }
        val bottom = if (seated) handRect.top - pad else h - pad
        val inner = when {
            ring -> Rect(ringW + pad * 2, rowH0 + pad * 2, w - ringW - pad * 2, h - rowH0 - pad * 2)
            side -> Rect((if (leftCol) sideW else 0f) + pad, pad, w - (if (rightCol) sideW else 0f) - pad, bottom)
            else -> Rect(pad, seatsH + pad, w - pad, bottom)
        }
        val (cols, rows) = gridSize(seated, ring)
        val onGrid = state.zones.filter { fp.onGrid(it) || (it.id == GameState.TABLE && it.cards.isNotEmpty()) }
        // Where each pile lies; an old table's row (from a save before 0.6) takes the first free place.
        val cells = LinkedHashMap<String, Pair<Int, Int>>()
        for (z in onGrid) fp.cellOf(z)?.let { cells[z.id] = it }
        onGrid.filter { it.id !in cells }.forEach { z ->
            val used = cells.values.toSet()
            (0 until fp.ROWS).flatMap { r -> (0 until fp.COLS).map { c -> c to r } }.firstOrNull { it !in used }?.let { cells[z.id] = it }
        }
        val inside = cells.filterValues { (c, r) -> c < cols && r < rows }
        val outside = cells.filterValues { (c, r) -> c >= cols || r >= rows }.entries.sortedWith(compareBy({ it.value.second }, { it.value.first })).map { it.key }
        val stripRows = if (outside.isEmpty()) 0 else 1
        val myRows = state.zones.filter { fp.areaOf(it.id)?.first == me }.sortedBy { fp.areaOf(it.id)!!.second }
        val freeRow = (0 until fp.AREA_ROWS).firstOrNull { r -> myRows.none { fp.areaOf(it.id)!!.second == r } }
        // Rows shown in your area: yours, and an empty one to drop on while there is room for another.
        val bandRows = if (!seated) 0 else myRows.size + if (freeRow != null) 1 else 0
        val overlap = 0.45f // each row shows the top of the cards before it
        val gapY = dp(6f)
        val gridW = inner.width
        val totalRows = rows + stripRows
        val bandK = if (bandRows == 0 || side) 0f else 0.9f * (1 + overlap * (bandRows - 1))
        val bandW = if (side) sideW - pad * 1.5f else inner.width
        val maxW = if (seated) dp(104f) else if (ring) dp(160f) else dp(132f)
        // A pile nearly fills its place (a small gap to the next): on an upright phone the six columns set the size.
        val cw = minOf(gridW / cols - dp(5f), ((inner.height - totalRows * gapY - (if (bandK > 0f) pad else 0f)) / (totalRows + bandK)) / aspect, maxW)
        cardW = cw
        val ch = cw * aspect
        val cellW = gridW / cols
        val cellH = ch + gapY
        // Room to spare (few seats): the grid sits in the middle of it rather than against the top.
        val spare = inner.height - totalRows * cellH - (if (bandK > 0f) bandK * ch + pad else 0f)
        val gridTop = inner.top + max(0f, spare) / 2
        val grid = Grid(inner.left, gridTop, cellW, cellH, cols, rows, cw)
        val chipH = dp(20f)
        val chips = HashMap<String, Rect>()
        val extra = HashMap<String, Rect>()

        fun chipAt(x: Float, bottom: Float, zone: String) { chips[zone] = Rect(x - dp(24f), bottom - chipH - dp(3f), x + dp(24f), bottom - dp(3f)) }

        // A pile at [at] (one card's place), with room to the right ([roomX]) or below ([roomY]) for a row or column.
        fun pile(z: io.github.amruthwo.justcards.core.Zone, at: Rect, roomX: Float, roomY: Float, z0: Float) {
            val n = z.cards.size
            val look = fp.lookOf(z)
            val ids = z.cards.map { it.id }
            when {
                look == fp.ROW && n > 1 -> {
                    val step = min(cw * 0.55f, (roomX - cw) / (n - 1)).coerceAtLeast(0f)
                    ids.forEachIndexed { i, id -> slots[id] = Slot(at.left + i * step, at.top - if (id in selected) ch * 0.12f else 0f, cw, 0f, z0 + i, z.id, i) }
                    extra[z.id] = Rect(at.left, at.top, at.left + step * (n - 1) + cw, at.bottom)
                    chipAt(at.center.x, at.bottom, z.id)
                }
                look == fp.COLUMN && n > 1 -> {
                    val step = min(ch * 0.26f, (roomY - ch) / (n - 1)).coerceAtLeast(0f)
                    ids.forEachIndexed { i, id -> slots[id] = Slot(at.left - if (id in selected) cw * 0.1f else 0f, at.top + i * step, cw, 0f, z0 + i, z.id, i) }
                    extra[z.id] = Rect(at.left, at.top, at.right, at.top + step * (n - 1) + ch)
                    chipAt(at.center.x, at.top + step * (n - 1) + ch, z.id)
                }
                else -> {
                    val messy = z.id == GameState.DISCARD
                    ids.forEachIndexed { i, id ->
                        val nudge = min(i / 8, 4) * dp(0.8f)
                        val rot = if (messy) ((id * 2654435761L) % 7 - 3).toFloat() else 0f
                        slots[id] = Slot(at.left - nudge, at.top - nudge - if (id in selected && i == n - 1) ch * 0.08f else 0f, cw, rot, z0 + i, z.id, i, shown = n - 1 - i < 4)
                    }
                    extra[z.id] = at
                    chipAt(at.center.x, at.bottom, z.id)
                }
            }
        }

        // The grid: a row runs right over empty cells, a column down, as many as it needs, as far as the grid goes.
        // Piles claim cells in reading order, so a row and a column never run into the same cell.
        val claimed = inside.values.toHashSet()
        var deck = OFF
        var discard = OFF
        for ((zid, cell) in inside.entries.sortedWith(compareBy({ it.value.second }, { it.value.first }))) {
            val z = state.zone(zid) ?: continue
            val (c, r) = cell
            val at = grid.card(c, r, aspect)
            val n = z.cards.size
            val look = fp.lookOf(z)
            fun roomX(k: Int) = cellW * (k - 1) + cw + (cellW - cw) / 2
            fun roomY(k: Int) = cellH * (k - 1) + ch
            var right = 1
            if (look == fp.ROW) while (c + right < cols && (c + right to r) !in claimed && roomX(right) < cw + (n - 1) * cw * 0.55f) { claimed += c + right to r; right++ }
            var down = 1
            if (look == fp.COLUMN) while (r + down < rows && (c to r + down) !in claimed && roomY(down) < ch + (n - 1) * ch * 0.26f) { claimed += c to r + down; down++ }
            pile(z, at, roomX(right), roomY(down), 100f + (r * cols + c) * 2f)
            if (zid == GameState.DECK) deck = at
            if (zid == GameState.DISCARD) discard = at
        }
        // The strip: piles beyond this grid, one per cell, scrolled sideways.
        var strip: Rect? = null
        var stripMax = 0f
        if (outside.isNotEmpty()) {
            val top = gridTop + rows * cellH
            strip = Rect(inner.left, top, inner.left + gridW, top + cellH)
            stripMax = max(0f, outside.size * cellW - gridW)
            val sx = scroll.coerceIn(0f, stripMax)
            outside.forEachIndexed { i, zid ->
                val z = state.zone(zid) ?: return@forEachIndexed
                val x = inner.left + i * cellW + (cellW - cw) / 2 - sx
                val at = Rect(x, top, x + cw, top + ch)
                pile(z, at, cellW * 0.98f, ch, 900f + i * 2f)
                // Out of the strip's view: not drawn, not a drop target.
                if (at.right < strip.left || at.left > strip.right) {
                    z.cards.forEach { c -> slots[c.id] = slots[c.id]!!.copy(shown = false) }
                    extra.remove(zid); chips.remove(zid)
                }
                if (zid == GameState.DECK) deck = at
                if (zid == GameState.DISCARD) discard = at
            }
        }

        // Your area: rows of cards in front of you, each showing the tops of the cards of the row before.
        var newRow: Pair<String, Rect>? = null
        if (seated && bandRows > 0) {
            val band = if (side) Rect(w - sideW + pad * 0.5f, pad, w - pad, h - pad)
                else (inner.bottom - 0.9f * ch * (1 + overlap * (bandRows - 1))).let { top -> Rect(inner.left, top, inner.right, inner.bottom) }
            val aw = if (side) minOf(band.width * 0.5f, band.height / (aspect * (1 + overlap * (bandRows - 1))), dp(104f)) else cw * 0.9f
            val ah = aw * aspect
            val stepY = ah * overlap
            // On its side, the rows sit at the bottom of the column, nearest you.
            val top = if (side) band.bottom - ah * (1 + overlap * (bandRows - 1)) else band.top
            myRows.forEachIndexed { k, z ->
                val y = top + k * stepY
                val n = z.cards.size
                val stack = fp.lookOf(z) == fp.STACK
                val step = if (n <= 1 || stack) 0f else min(aw * 0.62f, (band.width - aw) / (n - 1))
                z.cards.forEachIndexed { i, c ->
                    val nudge = if (stack) min(i / 8, 4) * dp(0.8f) else 0f
                    slots[c.id] = Slot(band.left + i * step - nudge, y - nudge - if (c.id in selected) ah * 0.1f else 0f, aw, 0f, 600f + k * 40 + i, z.id, i, shown = !stack || n - 1 - i < 4)
                }
                // Where a drop lands on this row: the part of it that shows.
                extra[z.id] = Rect(band.left, y, band.right, y + if (k == bandRows - 1) ah else stepY)
                // The handle at the end of the row's cards, on the part that shows (the top), not at the far edge.
                val end = band.left + (n - 1).coerceAtLeast(0) * step + aw
                val cx = if (end + dp(52f) <= band.right) end + dp(4f) else end - dp(50f)
                chips[z.id] = Rect(cx, y + dp(2f), cx + dp(48f), y + dp(2f) + chipH)
            }
            if (freeRow != null) {
                val y = top + myRows.size * stepY
                newRow = fp.areaId(me, freeRow) to Rect(band.left, y, band.right, y + ah)
            }
        }

        // The others' areas: small rows side by side under their hand, at their seat.
        for ((pid, seat) in seats) {
            if (pid == me) continue
            var x = seat.left + dp(6f)
            val y = seat.bottom - small * aspect - dp(2f)
            for (z in state.zones.filter { fp.areaOf(it.id)?.first == pid }.sortedBy { it.id }) {
                val n = z.cards.size
                val zw = if (n <= 1) small else min(small + (n - 1) * small * 0.4f, seat.right - x - dp(6f)).coerceAtLeast(small)
                val step = if (n <= 1) 0f else (zw - small) / (n - 1)
                extra[z.id] = Rect(x, y, x + zw, y + small * aspect)
                z.cards.forEachIndexed { i, c -> slots[c.id] = Slot(x + i * step, y, small, 0f, 300f + i, z.id, i) }
                x += zw + dp(6f)
            }
        }
        return slots to TableAreas(deck, discard, inner, handRect, seats, handW, cw, extra = extra, ringText = ringText,
            chips = chips, grid = grid, newRow = newRow, strip = strip, stripMax = stripMax)
    }

    /** Free play's grid on this screen: 10 x 4 on a table screen (8 x 3 if it stands upright), 6 x 3 on a phone held upright, else 8 x 3. */
    fun gridSize(seated: Boolean, ring: Boolean): Pair<Int, Int> = when {
        ring -> if (w > h) 10 to 4 else 8 to 3
        w < h && w < dp(600f) -> 6 to 3
        else -> 8 to 3
    }

    /** Bridge: the dummy, once their hand is face up for everyone (vars "dummy"). */
    private fun dummyOf(state: GameState, game: GameView?): String? {
        val d = (game?.vars ?: state.vars).takeIf { it["layout"] == "tricks" }?.get("dummy") ?: return null
        val z = state.handOf(d) ?: return null
        return d.takeIf { z.cards.isNotEmpty() && z.cards.all { it.up } }
    }

    /**
     * Golf-style games: everyone's grid (vars "cols" across, two rows; zone "grid:<id>") and the card each player holds
     * this turn (their hand) beside it. Yours is large at the bottom with the deck, the discard pile and your card in a
     * row above it; the others' sit small at their seats, along the top or round the edge of a table screen. Grids go
     * in [TableAreas.extra], your card's place in [TableAreas.hand]. Mirrors golf() in web/src/table.ts.
     */
    /** Columns, rows and card width of the best grid for [n] cards in a [bw] x [bh] box (gap = share of a card). Mirrors bestGrid in table.ts. */
    data class Fit(val cols: Int, val rows: Int, val cw: Float)

    fun bestGrid(n: Int, bw: Float, bh: Float, gap: Float, maxRows: Int = 3): Fit {
        var best = Fit(max(1, n), 1, 0f)
        for (rows in 1..max(1, min(maxRows, n))) {
            val cols = (n + rows - 1) / rows
            val cw = min(bw / (cols + gap * (cols - 1)), bh / (aspect * rows + aspect * gap * (rows - 1)))
            if (cw > best.cw) best = Fit(cols, rows, cw)
        }
        return best
    }

    /** [n] units of [k] cards side by side, each with a [label] px tall above it. Mirrors bestUnits in table.ts. */
    fun bestUnits(n: Int, k: Int, bw: Float, bh: Float, label: Float = 0f): Fit {
        var best = Fit(1, max(1, n), 0f)
        for (cols in 1..max(1, n)) {
            val rows = (max(1, n) + cols - 1) / cols
            val unitW = k + 0.06f * (k - 1)
            val cw = min(bw / (cols * unitW + 0.16f * (cols - 1)), (bh - rows * label) / (rows * aspect + 0.1f * (rows - 1)))
            if (cw > best.cw) best = Fit(cols, rows, cw)
        }
        return best
    }

    /**
     * Say What? and other blanks@1 games: seat names along the top, the prompt and the answers in the middle, and your
     * answer cards in a grid you can read (beside the middle on a screen on its side). While the judge chooses, your
     * hand shrinks to a row peeking up from the bottom so the answers get the room. Mirrors blanks() in table.ts.
     * The middle's zones go in [TableAreas.extra]: "prompt", "played:<id>" while answers come in, "group:<n>" once
     * turned over, and "drop" (the whole middle, where a card from your hand is played).
     */
    private fun blanks(state: GameState, game: GameView, selected: Set<Int>, ccw: Boolean): Pair<Map<Int, Slot>, TableAreas> {
        val slots = HashMap<Int, Slot>(state.cards.size)
        val extra = HashMap<String, Rect>()
        val seats = HashMap<String, Rect>()
        val pad = dp(12f)
        val judging = (game.vars["phase"] ?: "play") != "play"
        val mine = state.handOf(me)
        val landscape = w > h * 1.15f

        // Seats: a row of names along the top (two rows when crowded).
        val others = state.players.indexOfFirst { it.id == me }.let { i -> if (i < 0) state.players else state.players.drop(i + 1) + state.players.take(i) }
            .let { if (ccw) it.reversed() else it }
        val n = others.size
        val rows = if (n > 1 && w / n < dp(100f)) 2 else 1
        val perRow = (n + rows - 1) / rows
        val rowH = dp(30f)
        val seatW = if (n > 0) w / perRow else w
        others.forEachIndexed { i, p ->
            val row = i / perRow; val col = i % perRow
            val inRow = if (row == rows - 1) n - row * perRow else perRow
            val left = (w - inRow * seatW) / 2 + col * seatW
            seats[p.id] = Rect(left, row * rowH, left + seatW, row * rowH + rowH)
        }
        val top = (if (n > 0) rows * rowH else 0f) + pad / 2

        // Your hand: a grid while you choose; a row of small cards while the judge does.
        var hand = OFF
        var hw = 0f
        var mid = Rect(pad, top, w - pad, h - pad)
        val cards = mine?.cards.orEmpty()
        val gap = 0.06f
        fun layGrid(cols: Int) = cards.forEachIndexed { i, c ->
            val col = i % cols; val row = i / cols
            slots[c.id] = Slot(hand.left + col * hw * (1 + gap), hand.top + row * hw * aspect * (1 + gap) - if (c.id in selected) hw * aspect * 0.1f else 0f, hw, 0f, 1000f + i, mine!!.id, i)
        }
        if (mine != null && !judging) {
            val fit = if (landscape) bestGrid(max(cards.size, 10), w * 0.46f - pad, h - top - pad * 2, gap) else bestGrid(max(cards.size, 10), w - pad * 2, h * 0.5f, gap)
            hw = min(fit.cw, dp(150f))
            val gw = fit.cols * hw + (fit.cols - 1) * hw * gap
            val gh = fit.rows * hw * aspect + (fit.rows - 1) * hw * aspect * gap
            if (landscape) {
                val y = top + (h - top - pad - gh) / 2
                hand = Rect(w - pad - gw, y, w - pad, y + gh)
                mid = Rect(pad, top, hand.left - pad * 2, h - pad)
            } else {
                hand = Rect((w - gw) / 2, h - pad - gh, (w + gw) / 2, h - pad)
                mid = Rect(pad, top, w - pad, hand.top - pad)
            }
            layGrid(fit.cols)
        } else if (mine != null) {
            // Judging: one overlapping row, peeking up from the bottom.
            hw = minOf((w - pad * 2) / 6f, h * 0.14f / aspect, dp(100f))
            val k = cards.size
            val step = if (k <= 1) 0f else min(hw * 1.04f, (w - pad * 2 - hw) / (k - 1))
            val rw = step * (k - 1) + hw
            val y = h - hw * aspect * 0.5f
            hand = Rect((w - rw) / 2, y, (w + rw) / 2, h)
            cards.forEachIndexed { i, c -> slots[c.id] = Slot(hand.left + i * step, y - if (c.id in selected) hw * 0.3f else 0f, hw, 0f, 1000f + i, mine.id, i) }
            mid = Rect(pad, top, w - pad, y - pad)
        }

        // The middle: the prompt, and beside it (or under it) the answers: face down by player while they come in,
        // then in numbered groups once turned over.
        val promptZone = state.zone("prompt")
        val promptCard = promptZone?.cards?.firstOrNull()?.let { state.cards[it.id] }
        val picks = (promptCard?.pick ?: Regex("_{3,}").findAll(promptCard?.text.orEmpty()).count().coerceAtLeast(1)).coerceIn(1, 3)
        val groups = game.vars["groups"]?.toIntOrNull() ?: 0
        val answerers = state.players.map { it.id }.filter { it != game.vars["judge"] }
        val units = if (judging) groups else answerers.size
        val k = if (judging) max(1, (1..groups).maxOfOrNull { state.zone("group:$it")?.cards?.size ?: 0 } ?: 1) else picks
        // While the judge chooses the prompt has been read: it gets less room and the answers more.
        val maxP = dp(220f); val cap = dp(if (judging) 170f else 90f); val label = dp(20f)
        data class Try(val onTop: Boolean, val pw: Float, val r: Rect, val fit: Fit, val cw: Float)
        val tries = listOf(false, true).map { onTop ->
            val pw = minOf(if (onTop) mid.height * (if (judging) 0.26f else 0.42f) / aspect else mid.width * (if (judging) 0.26f else 0.4f), if (onTop) mid.width * 0.5f else mid.height / aspect, maxP)
            val r = if (onTop) Rect(mid.left, mid.top + pw * aspect + pad, mid.right, mid.bottom) else Rect(mid.left + pw + pad * 1.5f, mid.top, mid.right, mid.bottom)
            val fit = bestUnits(max(units, 1), k, r.width, r.height, label)
            Try(onTop, pw, r, fit, min(fit.cw, cap))
        }
        // Judging: whichever gives the answers bigger cards. Answers coming in: whichever gives the prompt more room.
        // (Judging, a prompt under about 0.7 of an answer card is too small to read again.)
        val t = tries.maxBy { if (judging) min(it.cw, it.pw / 0.7f) else min(it.pw, it.cw * 2.5f) }
        val pw = t.pw
        val pRect = if (t.onTop) Rect(mid.left + (mid.width - pw) / 2, mid.top, mid.left + (mid.width + pw) / 2, mid.top + pw * aspect)
            else Rect(mid.left, mid.top + (mid.height - pw * aspect) / 2, mid.left + pw, mid.top + (mid.height + pw * aspect) / 2)
        extra["prompt"] = pRect
        promptZone?.cards?.forEachIndexed { i, c -> slots[c.id] = Slot(pRect.left, pRect.top, pw, 0f, 200f + i, promptZone.id, i) }
        val cw = t.cw; val fit = t.fit
        val unitW = cw * (k + 0.06f * (k - 1)); val unitH = cw * aspect
        val rowStep = unitH + label + cw * 0.1f
        val gw = fit.cols * unitW + (fit.cols - 1) * cw * 0.16f
        val gh = fit.rows * rowStep - cw * 0.1f
        val ox = t.r.left + (t.r.width - gw) / 2; val oy = t.r.top + (t.r.height - gh) / 2
        fun unitAt(u: Int): Rect {
            val col = u % fit.cols; val row = u / fit.cols
            val inRow = if (row == fit.rows - 1) max(1, units) - row * fit.cols else fit.cols
            val x0 = ox + (gw - (inRow * unitW + (inRow - 1) * cw * 0.16f)) / 2
            val x = x0 + col * (unitW + cw * 0.16f); val y = oy + label + row * rowStep
            return Rect(x, y, x + unitW, y + unitH)
        }
        fun lay(zid: String, r: Rect, z0: Float) = state.zone(zid)?.cards?.forEachIndexed { i, c ->
            slots[c.id] = Slot(r.left + i * cw * 1.06f, r.top - if (c.id in selected) cw * 0.12f else 0f, cw, 0f, z0 + i, zid, i)
        }
        if (judging) for (u in 0 until groups) { val r = unitAt(u); extra["group:${u + 1}"] = r; lay("group:${u + 1}", r, 300f + u * 4) }
        else answerers.forEachIndexed { u, p -> val r = unitAt(u); extra["played:$p"] = r; lay("played:$p", r, 300f + u * 4) }
        // Dropping a card anywhere in the middle plays it.
        if (mine != null && !judging && game.vars["judge"] != me) extra["drop"] = mid
        return slots to TableAreas(OFF, OFF, mid, hand, seats, maxOf(hw, cw, pw), cw, extra = extra)
    }

    private fun golf(state: GameState, vars: Map<String, String>, ccw: Boolean, places: Map<String, Int>): Pair<Map<Int, Slot>, TableAreas> {
        val cols = vars["cols"]?.toIntOrNull() ?: 3
        val rows0 = vars["rows"]?.toIntOrNull() ?: 2
        val mine = state.zone("grid:$me")
        val big = if (mine != null) 1f else 2f
        val ring = mine == null && w >= dp(600f) && h >= dp(440f) && state.players.isNotEmpty()
        val gapK = 0.08f
        val slots = HashMap<Int, Slot>(state.cards.size * 2)
        val extra = HashMap<String, Rect>()
        val seats = HashMap<String, Rect>()
        val others = state.players.indexOfFirst { it.id == me }.let { i -> if (i < 0) state.players else state.players.drop(i + 1) + state.players.take(i) }
            .let { if (ccw) it.reversed() else it }
        val ringText = if (ring) (2.2f * min(w, h) / 100f).coerceIn(dp(15f), dp(32f)) else 0f
        val labelH = if (ring) ringText * 1.6f + dp(4f) else dp(24f)
        fun gridW(cw: Float) = cw * (cols + gapK * (cols - 1))
        fun gridH(cw: Float) = cw * aspect * (rows0 + gapK * (rows0 - 1))
        fun lay(pid: String, x: Float, y: Float, cw: Float, z0: Float) {
            val g = state.zone("grid:$pid") ?: return
            extra[g.id] = Rect(x, y, x + gridW(cw), y + gridH(cw))
            g.cards.forEachIndexed { i, c -> slots[c.id] = Slot(x + (i % cols) * cw * (1 + gapK), y + (i / cols) * cw * aspect * (1 + gapK), cw, 0f, z0 + i, g.id, i) }
        }
        fun held(pid: String, x: Float, y: Float, cw: Float) {
            state.handOf(pid)?.cards?.forEachIndexed { i, c -> slots[c.id] = Slot(x, y, cw, 6f, 900f + i, GameState.handId(pid), i) }
        }

        val n = others.size
        val rows = if (!ring && n > 1 && w / n < dp(100f)) 2 else 1
        val perRow = (n + rows - 1) / rows
        val seatW = if (ring) max(dp(170f), min(w * (if (n <= 4) 0.24f else 0.19f), dp(380f))) else if (n > 0) w / perRow else w
        val seatCw = minOf((seatW - pad) / (cols + gapK * (cols - 1) + 1.15f),
            if (ring) (h * 0.36f - labelH) / (aspect * (rows0 + gapK * (rows0 - 1))) else (h * (if (rows > 1) 0.13f else 0.17f)) / (aspect * (rows0 + gapK * (rows0 - 1))), dp(46f) * big)
        val rowH = labelH + gridH(seatCw) + dp(8f)
        val placed = if (ring) Seats.arrange(others.map { it.id }, places) else emptyList()
        others.forEachIndexed { i, p ->
            val row = i / perRow; val col = i % perRow
            val inRow = if (row == rows - 1) n - row * perRow else perRow
            val left = (w - inRow * seatW) / 2 + col * seatW
            val r = if (ring) ringSeat(placed.indexOf(p.id), n, seatW, rowH) else Rect(left, row * rowH, left + seatW, row * rowH + rowH)
            seats[p.id] = r
            val gx = r.left + (r.width - gridW(seatCw) - seatCw * 1.15f) / 2
            lay(p.id, gx, r.top + labelH, seatCw, 10f + i * 20)
            held(p.id, gx + gridW(seatCw) + seatCw * 0.15f, r.top + labelH + seatCw * 0.2f, seatCw)
        }
        val top = if (ring) 0f else if (n > 0) rows * rowH + pad else pad

        val deck: Rect
        val discard: Rect
        var hand = OFF
        var gw = 0f
        if (ring) {
            val inner = Rect(seatW + pad * 2, rowH + pad * 2, w - seatW - pad * 2, h - rowH - pad * 2)
            cardW = minOf(inner.width / 3.4f, inner.height / aspect, dp(104f) * big)
            val gap = cardW * 0.4f
            val x = inner.left + (inner.width - cardW * 2 - gap) / 2; val y = inner.top + (inner.height - cardW * aspect) / 2
            deck = Rect(x, y, x + cardW, y + cardW * aspect)
            discard = Rect(x + cardW + gap, y, x + cardW * 2 + gap, y + cardW * aspect)
        } else if (landscape && mine != null) {
            val room = h - top - pad
            gw = minOf(room / (aspect * (rows0 + gapK * (rows0 - 1))), (w * 0.58f) / (cols + gapK * (cols - 1)), dp(130f))
            val gx = w - pad * 2 - gridW(gw); val gy = top + (room - gridH(gw)) / 2
            lay(me, gx, gy, gw, 200f)
            val left = gx - pad * 3
            cardW = minOf(gw * 0.9f, (left - pad * 2) / 2.5f, (room - dp(44f)) / (aspect * 2.25f))
            val gap = cardW * 0.4f
            val x = pad + (left - pad - cardW * 2 - gap) / 2
            val y = top + (room - cardW * aspect * 2.25f - dp(44f)) / 2
            deck = Rect(x, y, x + cardW, y + cardW * aspect)
            discard = Rect(x + cardW + gap, y, x + cardW * 2 + gap, y + cardW * aspect)
            val hx = x + (cardW + gap) / 2; val hy = y + cardW * aspect * 1.25f
            hand = Rect(hx, hy, hx + cardW, hy + cardW * aspect)
        } else {
            val room = h - top - pad * 2
            gw = if (mine != null) minOf((w - pad * 2) / (cols + gapK * (cols - 1)), room / (aspect * (rows0 + gapK * (rows0 - 1) + 0.8f) + 0.5f), dp(130f)) else 0f
            cardW = if (mine != null) gw * 0.8f else minOf(w / 4f, (h - top) / aspect / 1.6f, dp(104f) * big)
            val gap = cardW * 0.4f
            val rowW = cardW * (if (mine != null) 3 else 2) + gap * (if (mine != null) 2 else 1)
            val used = cardW * aspect + dp(26f) + (if (mine != null) gridH(gw) else 0f)
            val y = top + max(0f, (room - used) / 2)
            val x = (w - rowW) / 2
            deck = Rect(x, y, x + cardW, y + cardW * aspect)
            discard = Rect(x + cardW + gap, y, x + cardW * 2 + gap, y + cardW * aspect)
            if (mine != null) {
                val hx = x + (cardW + gap) * 2
                hand = Rect(hx, y, hx + cardW, y + cardW * aspect)
                lay(me, (w - gridW(gw)) / 2, y + cardW * aspect + dp(26f), gw, 200f)
            }
        }
        handW = if (gw > 0f) gw else cardW
        state.zone(GameState.DECK)?.let { stack(it.id, it.cards.map { c -> c.id }, deck, false, slots) }
        state.zone(GameState.DISCARD)?.let { stack(it.id, it.cards.map { c -> c.id }, discard, true, slots) }
        state.handOf(me)?.cards?.forEachIndexed { i, c -> slots[c.id] = Slot(hand.left, hand.top, hand.width, 0f, 1000f + i, GameState.handId(me), i) }
        return slots to TableAreas(deck, discard, OFF, hand, seats, handW, cardW, extra = extra, ringText = ringText)
    }

    /**
     * Place [i] of [n] round the edge of a table screen, clockwise from the bottom middle: on a rectangle rather
     * than an ellipse, so the diagonal seats go into the corners, clear of the middle. Mirrors ringSeat in table.ts.
     */
    private fun ringSeat(i: Int, n: Int, sw: Float, sh: Float): Rect {
        val a = PI / 2 + i * 2 * PI / n
        val c = cos(a).toFloat(); val s = sin(a).toFloat(); val k = max(kotlin.math.abs(c), kotlin.math.abs(s))
        val rx = w / 2 - sw / 2 - pad; val ry = h / 2 - sh / 2 - pad
        val x = w / 2 + rx * c / k; val y = h / 2 + ry * s / k
        return Rect(x - sw / 2, y - sh / 2, x + sw / 2, y + sh / 2)
    }

    /**
     * The Kings in the Corner table: a 3 x 3 grid in [r], the deck in the middle. Each pile's cards cascade down a
     * little, so the bottom card (the one that moves the pile) shows. Records each pile's place in [extra]; answers
     * the deck's. Mirrors corners() in web/src/table.ts.
     */
    private fun corners(state: GameState, r: Rect, extra: MutableMap<String, Rect>, out: MutableMap<Int, Slot>): Rect {
        // A wide, short table (landscape): two rows, piles cascading to the right, so each row needs only a card's height.
        val across = r.width > r.height * 1.6f
        val cols = if (across) 5 else 3
        val rows = if (across) 2 else 3
        val cw = if (across) minOf(cardW, r.width / cols / 1.75f, r.height / rows / 1.08f / aspect) else minOf(cardW, r.width / 3 * 0.78f, r.height / 3 * 0.72f / aspect)
        val ch = cw * aspect
        val cellW = if (across) min(r.width / cols, cw * 1.75f) else min(r.width / 3, cw * 1.5f)
        val cellH = if (across) min(r.height / rows, ch * 1.08f) else min(r.height / 3, ch * 1.55f)
        val left = r.left + (r.width - cellW * cols) / 2
        val top = r.top + (r.height - cellH * rows) / 2
        // A card's place in a cell: at the start of the cascade's way, centered the other way.
        val m = if (across) max(0f, (cellW - cw) * 0.1f) else max(0f, (cellH - ch) * 0.1f)
        fun at(col: Int, row: Int): Rect {
            val x = if (across) left + col * cellW + m else left + col * cellW + (cellW - cw) / 2
            val y = if (across) top + row * cellH + (cellH - ch) / 2 else top + row * cellH + m
            return Rect(x, y, x + cw, y + ch)
        }
        val deck = if (across) (left + (cellW - cw) / 2).let { x -> (top + cellH - ch / 2).let { y -> Rect(x, y, x + cw, y + ch) } }
            else (left + cellW + (cellW - cw) / 2).let { x -> (top + cellH + (cellH - ch) / 2).let { y -> Rect(x, y, x + cw, y + ch) } }
        state.zone(GameState.DECK)?.let { z ->
            z.cards.forEachIndexed { i, c ->
                val nudge = min(i / 8, 4) * dp(0.8f)
                out[c.id] = Slot(deck.left - nudge, deck.top - nudge, cw, 0f, 100f + i, z.id, i, shown = z.cards.size - 1 - i < 3)
            }
        }
        for ((id, cell) in if (across) ACROSS_CELLS else CORNER_CELLS) {
            val z = state.zone(id) ?: continue
            val place = at(cell.first, cell.second)
            val n = z.cards.size
            val step = when {
                n <= 1 -> 0f
                across -> min(cw * 0.24f, (cellW - cw - m * 2) / (n - 1))
                else -> min(ch * 0.2f, (cellH - ch - m * 2) / (n - 1))
            }
            val run = step * max(0, n - 1)
            extra[id] = if (across) Rect(place.left, place.top, place.right + run, place.bottom) else Rect(place.left, place.top, place.right, place.bottom + run)
            z.cards.forEachIndexed { i, c -> out[c.id] = Slot(place.left + if (across) i * step else 0f, place.top + if (across) 0f else i * step, cw, 0f, 200f + i, id, i) }
        }
        return deck
    }

    /**
     * A pack's own zones (and tokens). Shared ones lie in a strip along the top of the table area, yours in a strip
     * along its bottom, just above your hand; each pile or row gets a labeled place there ([extra] records it).
     * Other players' zones sit small under their hand at their seat. Returns what is left of the table area.
     * Mirrors extras() in web/src/table.ts.
     */
    private fun extras(state: GameState, table: Rect, small: Float, seats: Map<String, Rect>, selected: Set<Int>, out: MutableMap<Int, Slot>, extra: MutableMap<String, Rect>): Rect {
        val mine = state.zones.filter { isExtra(it) && it.owner == me }
        val shared = state.zones.filter { isExtra(it) && it.owner == null }
        val label = dp(16f)
        var r = table
        fun strip(zs: List<io.github.amruthwo.justcards.core.Zone>, top: Float, cw: Float) {
            val gap = dp(10f)
            val piles = zs.count { it.layout == io.github.amruthwo.justcards.core.ZoneLayout.STACK }
            val rows = zs.size - piles
            val free = max(0f, r.width - piles * (cw + gap) - rows * gap)
            val weight = zs.filter { it.layout != io.github.amruthwo.justcards.core.ZoneLayout.STACK }.sumOf { max(3, it.cards.size) }
            var x = r.left
            for (z in zs) {
                val stack = z.layout == io.github.amruthwo.justcards.core.ZoneLayout.STACK
                val zw = if (stack) cw else max(cw, if (weight > 0) free * max(3, z.cards.size) / weight else free)
                val place = Rect(x, top + label, x + zw, top + label + cw * aspect)
                extra[z.id] = place
                val n = z.cards.size
                if (stack) z.cards.forEachIndexed { i, c ->
                    val nudge = min(i / 6, 4) * dp(0.8f)
                    out[c.id] = Slot(x - nudge, place.top - nudge, cw, 0f, 200f + i, z.id, i, shown = n - 1 - i < 3)
                } else {
                    val step = if (n <= 1) 0f else min(cw * 1.04f, (zw - cw) / (n - 1))
                    z.cards.forEachIndexed { i, c ->
                        out[c.id] = Slot(x + i * step, place.top - if (c.id in selected) cw * aspect * 0.12f else 0f, cw, 0f, 200f + i, z.id, i)
                    }
                }
                x += zw + gap
            }
        }
        if (shared.isNotEmpty()) {
            val cw = min(cardW, (r.height * 0.4f - label) / aspect)
            strip(shared, r.top, cw)
            val used = label + cw * aspect + dp(8f)
            r = Rect(r.left, r.top + used, r.right, max(r.top + used, r.bottom))
        }
        if (mine.isNotEmpty()) {
            val cw = min(cardW * 0.8f, (r.height * 0.5f - label) / aspect)
            val used = label + cw * aspect + dp(6f)
            strip(mine, r.bottom - used, cw)
            r = Rect(r.left, r.top, r.right, max(r.top, r.bottom - used))
        }
        // Other players' zones: small, side by side under their hand.
        for ((pid, seat) in seats) {
            if (pid == me) continue
            var x = seat.left + dp(6f)
            val y = seat.bottom - small * aspect - dp(4f)
            for (z in state.zones.filter { isExtra(it) && it.owner == pid }) {
                val n = z.cards.size
                val stack = z.layout == io.github.amruthwo.justcards.core.ZoneLayout.STACK
                val zw = if (stack || n <= 1) small else min(small + (n - 1) * small * 0.4f, seat.right - x - dp(6f))
                val step = if (n <= 1 || stack) 0f else (zw - small) / (n - 1)
                extra[z.id] = Rect(x, y, x + max(zw, small), y + small * aspect)
                z.cards.forEachIndexed { i, c ->
                    out[c.id] = Slot(x + i * step - if (stack) min(i / 6, 3) * dp(0.6f) else 0f, y, small, 0f, 300f + i, z.id, i, shown = !stack || n - 1 - i < 2)
                }
                x += max(zw, small) + dp(6f)
            }
        }
        return r
    }

    /**
     * Solitaire: the game's top row (Klondike's stock, waste and foundations; FreeCell's cells and foundations;
     * Spider's stock and finished runs) and its columns below, each cascading down (face-down cards closer
     * together), squeezed if a column grows too long for the screen.
     */
    private fun solitaire(state: GameState, game: Solitaire): Pair<Map<Int, Slot>, TableAreas> {
        val slots = HashMap<Int, Slot>(128)
        val n = game.across
        val gap = dp(if (n > 8) 3f else 4f)
        val cw = min((w - dp(8f) - gap * (n - 1)) / n, if (landscape) (h - pad * 3) / 3.4f / aspect else dp(96f))
        val ch = cw * aspect
        val left = (w - (cw * n + gap * (n - 1))) / 2
        fun x(i: Int) = left + i * (cw + gap)
        val top = pad
        val piles = HashMap<String, Rect>()
        val nowhere = Rect(-100_000f, -100_000f, -100_000f + cw, -100_000f + ch)
        var deckRect = nowhere
        var wasteRect = nowhere
        for ((zid, i) in game.topRow) {
            val r = Rect(x(i), top, x(i) + cw, top + ch)
            when (zid) {
                GameState.DECK -> deckRect = r
                GameState.DISCARD -> wasteRect = r
                else -> piles[zid] = r
            }
            state.zone(zid)?.let { stackAt(it.id, it.cards.map { c -> c.id }, r, cw, slots) }
        }
        val colTop = top + ch + pad * 1.5f
        val room = h - colTop - pad
        game.columns.forEachIndexed { i, c ->
            val z = state.zone(c) ?: return@forEachIndexed
            val down = z.cards.count { !it.up }
            val up = z.cards.size - down
            // Spread out while there's room (more of each card shows); squeezed below when a column gets long.
            var downStep = ch * 0.14f
            var upStep = ch * (if (n > 8) 0.30f else 0.36f)
            val need = down * downStep + (up - 1).coerceAtLeast(0) * upStep + ch
            if (need > room) { val k = (room - ch) / (need - ch); downStep *= k; upStep *= k }
            var y = colTop
            z.cards.forEachIndexed { k, p ->
                slots[p.id] = Slot(x(i), y, cw, 0f, 200f + k, z.id, k)
                y += if (p.up) upStep else downStep
            }
            piles[c] = Rect(x(i), colTop, x(i) + cw, max(colTop + ch, y - (if (z.cards.lastOrNull()?.up == true) upStep else downStep) + ch))
        }
        val offHand = Rect(0f, h * 2, w, h * 2)
        return slots to TableAreas(deckRect, wasteRect, Rect(0f, colTop, w, h), offHand, emptyMap(), handW, cw, piles)
    }

    /**
     * A pairs solitaire (pairs@1): the pyramid of seven rows, each overlapping the one above by half a card, with the
     * stock, the waste and the cards taken off in a row along the top (upright) or down the sides (on its side).
     * "grid" in the game's vars gives each card's place. Mirrors pyramid in web/src/table.ts: change both together.
     */
    private fun pyramid(state: GameState, game: GameView?): Pair<Map<Int, Slot>, TableAreas> {
        val slots = HashMap<Int, Slot>(64)
        val rows = io.github.amruthwo.justcards.core.pack.Pairs.ROWS
        val step = PYRAMID_STEP
        val gap = dp(6f)
        val cw: Float
        val py: Float
        val pl: Float // the pyramid's left edge (its bottom row)
        val deckR: Rect; val wasteR: Rect; val outR: Rect
        if (landscape) {
            cw = minOf((w - dp(16f) - gap * 6 - pad * 4) / 9f, (h - pad * 2) / (aspect * (1 + (rows - 1) * step)), dp(130f))
            val ch = cw * aspect
            val total = cw * 9 + gap * 6 + pad * 4
            val x0 = (w - total) / 2
            py = (h - ch * (1 + (rows - 1) * step)) / 2
            pl = x0 + cw + pad * 2
            deckR = Rect(x0, py, x0 + cw, py + ch)
            wasteR = Rect(x0, py + ch + gap * 2, x0 + cw, py + ch * 2 + gap * 2)
            outR = Rect(x0 + total - cw, py, x0 + total, py + ch)
        } else {
            cw = minOf((w - dp(16f) - gap * 6) / 7f, (h - pad * 3.5f) / (aspect * (2 + (rows - 1) * step)), dp(110f))
            val ch = cw * aspect
            val totalH = ch + pad * 1.5f + ch * (1 + (rows - 1) * step)
            val top = max(pad, (h - totalH) / 2)
            pl = (w - (cw * 7 + gap * 6)) / 2
            fun x(i: Int) = pl + i * (cw + gap)
            deckR = Rect(x(0), top, x(0) + cw, top + ch)
            wasteR = Rect(x(1), top, x(1) + cw, top + ch)
            outR = Rect(x(6), top, x(6) + cw, top + ch)
            py = top + ch + pad * 1.5f
        }
        val ch = cw * aspect
        for ((zid, r) in listOf(GameState.DECK to deckR, GameState.DISCARD to wasteR, io.github.amruthwo.justcards.core.pack.PackPairsGame.OUT to outR))
            state.zone(zid)?.let { stackAt(it.id, it.cards.map { c -> c.id }, r, cw, slots) }
        val grid = (game?.vars?.get("grid") ?: state.vars[io.github.amruthwo.justcards.core.pack.PackPairsGame.GRID])?.split(",")?.mapNotNull { it.toIntOrNull() }.orEmpty()
        val zone = state.zone(io.github.amruthwo.justcards.core.pack.PackPairsGame.PYRAMID)
        val left = zone?.cards?.map { it.id }?.toSet().orEmpty()
        var i = 0
        for (r in 0 until rows) for (k in 0..r) {
            val id = grid.getOrNull(i++) ?: continue
            if (id !in left) continue
            val x = pl + (rows - 1 - r) * (cw + gap) / 2 + k * (cw + gap)
            slots[id] = Slot(x, py + r * step * ch, cw, 0f, 200f + r * 10 + k, io.github.amruthwo.justcards.core.pack.PackPairsGame.PYRAMID, zone!!.cards.indexOfFirst { it.id == id })
        }
        val pyr = Rect(pl, py, pl + cw * 7 + gap * 6, py + ch * (1 + (rows - 1) * step))
        val offHand = Rect(0f, h * 2, w, h * 2)
        return slots to TableAreas(deckR, wasteR, pyr, offHand, emptyMap(), handW, cw, mapOf(io.github.amruthwo.justcards.core.pack.PackPairsGame.OUT to outR))
    }

    private val OFF = Rect(-100_000f, -100_000f, -99_000f, -99_000f)

    /**
     * The trick in the middle: each card lies toward the player who played it (yours below the center, the
     * others' toward their seats along the top), so you can see who played what. "trick" in the game's vars lists
     * the players in the order of the cards; a card beyond that list is yours, being played right now.
     */
    private fun trick(state: GameState, game: GameView, r: Rect, seats: Map<String, Rect>, out: MutableMap<Int, Slot>, ring: Boolean = false) {
        val z = state.zone(GameState.TABLE) ?: return
        val order = game.vars["trick"]?.split(",")?.filter { it.isNotEmpty() }.orEmpty()
        val tw = min(cardW, r.height / aspect / 2.0f)
        val th = tw * aspect
        val sx = min(r.width / 2 - tw * 0.6f, tw * 1.45f)
        val sy = min(r.height / 2 - th / 2, th * 0.62f)
        z.cards.forEachIndexed { i, p ->
            val who = order.getOrNull(i) ?: me
            val seat = seats[who]
            val (x, y, rot) = if (ring && seat != null) {
                // Toward the seat, wherever it is round the table.
                val dx = seat.center.x - r.center.x; val dy = seat.center.y - r.center.y
                val len = kotlin.math.hypot(dx / sx, dy / sy).takeIf { it > 0f } ?: 1f
                Triple(r.center.x + dx / len, r.center.y + dy / len, dx / (kotlin.math.abs(dx) + kotlin.math.abs(dy) + 1f) * 8f)
            } else if (who == me || seat == null) Triple(r.center.x, r.center.y + sy, 0f) else {
                val t = ((seat.center.x - w / 2) / (w / 2)).coerceIn(-1f, 1f)
                Triple(r.center.x + t * sx, r.center.y - sy * (1 - kotlin.math.abs(t)), t * 8f)
            }
            val lift = if (game.vars["won"] == who) 60f else 0f
            out[p.id] = Slot(x - tw / 2, y - th / 2, tw, rot, 500f + i + lift, z.id, i)
        }
    }

    /**
     * Piles that belong to one player (tricks they took, cards they're passing): small, at their seat. Your own
     * passing cards (a spread zone) lie face up in a row in the middle; your tricks sit bottom left.
     */
    private fun owned(state: GameState, r: Rect, seats: Map<String, Rect>, selected: Set<Int>, out: MutableMap<Int, Slot>) {
        val small = cardW * 0.42f
        for (z in state.zones) {
            if (z.kind != ZoneKind.TABLE || z.owner == null || z.cards.isEmpty()) continue
            val ids = z.cards.map { it.id }
            if (z.owner == me && z.layout == io.github.amruthwo.justcards.core.ZoneLayout.SPREAD) {
                val tw = min(cardW, r.height / aspect / 2.1f)
                val step = tw * 1.1f
                val left = r.center.x - (step * (ids.size - 1) + tw) / 2
                ids.forEachIndexed { i, id -> out[id] = Slot(left + i * step, r.center.y - tw * aspect / 2 - if (id in selected) tw * aspect * 0.12f else 0f, tw, 0f, 600f + i, z.id, i) }
                continue
            }
            val at = if (z.owner == me) Offset(r.left + dp(4f), r.bottom - small * aspect - dp(4f))
                else seats[z.owner]?.let { Offset(it.right - small - dp(6f), it.top + dp(24f) + cardH * 0.12f) } ?: continue
            ids.forEachIndexed { i, id -> out[id] = Slot(at.x - min(i / 4, 3) * dp(0.6f), at.y - min(i / 4, 3) * dp(0.6f), small, 0f, 300f + i, z.id, i, shown = ids.size - 1 - i < 2) }
        }
    }

    /** A neat pile at [r] (no mess): only the top few cards are drawn. */
    private fun stackAt(zone: String, ids: List<Int>, r: Rect, cw: Float, out: MutableMap<Int, Slot>) {
        ids.forEachIndexed { i, id ->
            val nudge = min(i / 10, 3) * dp(0.6f)
            out[id] = Slot(r.left - nudge, r.top - nudge, cw, 0f, 100f + i, zone, i, shown = ids.size - 1 - i < 3)
        }
    }

    /** Spacing of a fan of [n] cards: the step between cards and the left edge. */
    /** The part of the width your hand fans across (free play on its side keeps it between the side columns). */
    private var spanL = 0f
    private var spanR = w

    private fun fanMetrics(n: Int): Pair<Float, Float> {
        val room = spanR - spanL - pad * 2 - handW
        val step = if (n <= 1) 0f else min(handW * 0.62f, room / (n - 1))
        return step to spanL + (spanR - spanL - (step * (n - 1) + handW)) / 2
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
     * Where [held] would go in [me]'s hand if dropped with its center at [x]: a fractional position 0..n, where n is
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

    /** The table: rows of overlapping cards, centered. */
    private fun spread(zone: String, ids: List<Int>, r: Rect, selected: Set<Int>, out: MutableMap<Int, Slot>, most: Float = cardW) {
        val n = ids.size
        if (n == 0) return
        val tw = min(most, r.height / aspect)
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

    /**
     * Melds (Ladder Rummy): the table's cards in groups of [sizes], each a tight fan, groups side by side and wrapping
     * into rows, cards shrunk until everything fits. On a crowded table (cards narrower than [MELD_FOLD]) each meld
     * folds: a set to one card, a run to its first and last, each with a label ([labels], "7 ×4" or "4–9"), and the
     * rows overlap so that only the tops show; holding one opens it. Returns the folded melds' boxes, or none. Mirrors grouped() in web/src/table.ts.
     */
    private fun grouped(zone: String, ids: List<Int>, sizes: List<Int>, labels: List<String>, r: Rect, out: MutableMap<Int, Slot>): List<Rect> {
        if (ids.isEmpty()) return emptyList()
        fun run(g: Int) = '–' in labels[g]
        fun widthOf(g: Int, tw: Float, folded: Boolean) = if (folded) max(dp(48f), if (run(g)) tw * 1.45f else tw) else tw + (sizes[g] - 1) * tw * 0.3f
        fun gapOf(tw: Float, folded: Boolean) = tw * if (folded) 0.2f else 0.35f
        fun rowOf(tw: Float, folded: Boolean) = tw * aspect * if (folded) MELD_SHOW else 1.06f
        fun heightOf(tw: Float, n: Int, folded: Boolean) = rowOf(tw, folded) * (n - 1) + tw * aspect * if (folded) 1f else 1.06f
        fun fit(folded: Boolean): Pair<Float, List<List<Int>>> {
            var tw = min(cardW, r.height / aspect)
            while (true) {
                val rows = mutableListOf<MutableList<Int>>()
                var used = 0f
                for (g in sizes.indices) {
                    val gw = widthOf(g, tw, folded)
                    if (rows.isEmpty() || used + gapOf(tw, folded) + gw > r.width) { rows += mutableListOf(g); used = gw } else { rows.last() += g; used += gapOf(tw, folded) + gw }
                }
                if (heightOf(tw, rows.size, folded) <= r.height || tw < dp(18f)) return tw to rows
                tw *= 0.95f
            }
        }
        var folded = false
        var (tw, rows) = fit(false)
        if (tw < dp(MELD_FOLD) && labels.size == sizes.size) {
            val f = fit(true)
            if (f.first > tw * 1.15f) { folded = true; tw = f.first; rows = f.second }
        }
        val th = tw * aspect
        val starts = sizes.runningFold(0) { a, b -> a + b }
        val boxes = arrayOfNulls<Rect>(sizes.size)
        val top = r.top + max(0f, (r.height - heightOf(tw, rows.size, folded)) / 2)
        rows.forEachIndexed { row, gs ->
            val total = gs.sumOf { widthOf(it, tw, folded).toDouble() }.toFloat() + gapOf(tw, folded) * (gs.size - 1)
            var x = r.left + (r.width - total) / 2
            val y = top + row * rowOf(tw, folded)
            for (g in gs) {
                val gw = widthOf(g, tw, folded)
                val n = sizes[g]
                for (k in 0 until n) {
                    val i = starts[g] + k
                    val id = ids.getOrNull(i) ?: continue
                    // Folded: a set shows its first card (never a joker), a run its first card under its last.
                    out[id] = if (!folded) Slot(x + k * tw * 0.3f, y, tw, 0f, 500f + i, zone, i) else {
                        val cx = x + (gw - if (run(g)) tw * 1.45f else tw) / 2
                        if (run(g)) Slot(cx + if (k > 0) tw * 0.45f else 0f, y, tw, 0f, 500f + i, zone, i, shown = k == 0 || k == n - 1)
                        else Slot(cx, y, tw, 0f, 500f + starts[g] + n - k, zone, i, shown = k == 0)
                    }
                }
                if (folded) boxes[g] = Rect(x, y, x + gw, y + th * MELD_SHOW)
                x += gw + gapOf(tw, folded)
            }
        }
        return boxes.filterNotNull()
    }

    companion object {
        /** Zones other than the deck, the discard pile, the table and hands: a pack's own piles and rows, and tokens. */
        /** Cells of the Kings in the Corner grid: column and row of each pile. Mirrors CORNER_CELLS in web/src/table.ts. */
        val CORNER_CELLS = mapOf(
            "corner-nw" to (0 to 0), "north" to (1 to 0), "corner-ne" to (2 to 0),
            "west" to (0 to 1), "east" to (2 to 1),
            "corner-sw" to (0 to 2), "south" to (1 to 2), "corner-se" to (2 to 2),
        )
        /** The same on a wide, short table: two rows, the deck on the left, the corners at the ends. */
        val ACROSS_CELLS = mapOf(
            "corner-nw" to (1 to 0), "north" to (2 to 0), "east" to (3 to 0), "corner-ne" to (4 to 0),
            "corner-sw" to (1 to 1), "west" to (2 to 1), "south" to (3 to 1), "corner-se" to (4 to 1),
        )

        fun isExtra(z: io.github.amruthwo.justcards.core.Zone) =
            z.id != GameState.DECK && z.id != GameState.DISCARD && z.id != GameState.TABLE && z.kind != ZoneKind.HAND

        /** Index a card dropped with its center at [x] would take among [others] (slots of the target zone, without it). */
        fun indexAt(x: Float, others: List<Slot>): Int = others.count { it.x + it.width / 2 < x }

        /** Where each meld of [sizes] lies: the box round its cards, from the [slots] of the table's cards ([ids], in order). */
        fun meldRects(ids: List<Int>, slots: Map<Int, Slot>, sizes: List<Int>, aspect: Float): List<Rect> {
            var i = 0
            return sizes.map { k ->
                val first = ids.getOrNull(i)?.let { slots[it] }
                val last = ids.getOrNull(i + k - 1)?.let { slots[it] }
                i += k
                if (first == null || last == null) Rect(-1e5f, -1e5f, -1e5f, -1e5f) else Rect(first.x, first.y, last.x + last.width, first.y + first.width * aspect)
            }
        }

        /**
         * The meld a card dropped with its center at [at] is meant for: the nearest within [margin] that [fits], or else
         * the nearest one (the host then says why the card doesn't go there). Anywhere on a meld will do. Null when none
         * is that near. Mirrors meldAt in web/src/table.ts.
         */
        fun meldAt(rects: List<Rect>, at: Offset, margin: Float, fits: (Int) -> Boolean): Int? {
            fun far(r: Rect) = Offset(maxOf(r.left - at.x, 0f, at.x - r.right), maxOf(r.top - at.y, 0f, at.y - r.bottom)).getDistance()
            val near = rects.indices.map { it to far(rects[it]) }.filter { it.second <= margin }.sortedBy { it.second }
            return (near.firstOrNull { fits(it.first) } ?: near.firstOrNull())?.first
        }

        fun near(a: Offset, r: Rect, margin: Float) = a.x in (r.left - margin)..(r.right + margin) && a.y in (r.top - margin)..(r.bottom + margin)
    }
}

/**
 * Where everyone sits round a table screen. People can move seats on the screen to match where they really sit:
 * a place (0 at the bottom middle, then clockwise) per player id, kept on that device. Mirrors arrange/swapPlaces
 * in web/src/table.ts.
 */
object Seats {
    /**
     * The player ids in [turnOrder] by place round the table: those with a saved place in that order (so when
     * someone leaves, the rest keep their order round the table), then newcomers in turn order.
     */
    fun arrange(turnOrder: List<String>, places: Map<String, Int>): List<String> {
        val (placed, fresh) = turnOrder.partition { it in places }
        return placed.sortedBy { places.getValue(it) } + fresh
    }

    /** [places] with [a] and [b] changed round (every seated player's place saved, so the others stay put). */
    fun swap(turnOrder: List<String>, places: Map<String, Int>, a: String, b: String): Map<String, Int> {
        val now = arrange(turnOrder, places).withIndex().associate { (i, id) -> id to i }.toMutableMap()
        val pa = now[a] ?: return places
        val pb = now[b] ?: return places
        now[a] = pb; now[b] = pa
        return places + now
    }
}
