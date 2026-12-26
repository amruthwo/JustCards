// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.amruthwo.justcards.R

/**
 * The magnifying glass: press its button and drag over the table, and a lens above the finger shows what's under it,
 * bigger; letting go puts it away. The press belongs to the button from start to end, so no card can move. The table
 * is drawn again larger (not enlarged as a picture), so the cards stay sharp. As in the web client (main.ts, fillLens).
 */
class LensState(internal val layer: GraphicsLayer) {
    /** Where the finger is, in the window; null while the lens is away. */
    internal var finger by mutableStateOf<Offset?>(null)
    internal var table by mutableStateOf(Rect.Zero)
    /** The lens is up: cards must be drawn afresh, not from their kept pictures, to be sharp when enlarged. */
    val up by androidx.compose.runtime.derivedStateOf { finger != null }

    /** On the table: what the lens magnifies. */
    val source: Modifier = Modifier
        .onGloballyPositioned { c -> table = Rect(c.positionInRoot(), Size(c.size.width.toFloat(), c.size.height.toFloat())) }
        .drawWithContent {
            if (finger == null) drawContent() else {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            }
        }

    companion object {
        const val ZOOM = 2.2f

        /**
         * Where the lens goes for a finger at [at] on a screen of [screen]. Above the finger wherever that fits. Toward
         * the top edge it first gets lower, then slides over beside the finger, bit by bit as the finger goes up: it
         * never jumps and the finger never covers it. [side]: the side it slides to, 1 right or -1 left. As lensRect in
         * web/src/main.ts.
         */
        fun place(at: Offset, screen: Size, dp: Float, side: Int): Rect {
            val edge = 8 * dp
            val gap = 32 * dp
            val w0 = minOf(320 * dp, screen.width * 0.78f)
            val h0 = minOf(200 * dp, screen.height * 0.36f)
            val low = minOf(110 * dp, screen.height * 0.26f)
            val room = at.y - gap - edge
            val h = room.coerceIn(low, h0)
            val t = ((low + 48 * dp - room) / (48 * dp + gap * 0.75f)).coerceIn(0f, 1f)
            val slid = t * t * (3 - 2 * t)
            val beside = minOf(w0, (if (side > 0) screen.width - at.x else at.x) - gap - edge)
            val w = w0 + (beside - w0) * slid
            val above = (at.x - w0 / 2).coerceIn(edge, maxOf(edge, screen.width - w0 - edge))
            val next = if (side > 0) at.x + gap else at.x - gap - beside
            return Rect(Offset(above + (next - above) * slid, maxOf(edge, at.y - gap - h)), Size(w, h))
        }

        /** The side for [place]: [side] until the finger is so near that edge that the lens no longer fits there. */
        fun side(at: Offset, screen: Size, dp: Float, side: Int): Int {
            val room = (if (side > 0) screen.width - at.x else at.x) - 40 * dp
            return if (room < minOf(120 * dp, screen.width / 2 - 41 * dp)) -side else side
        }
    }
}

@Composable
fun rememberLens(): LensState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LensState(layer) }
}

/** The button that takes the lens out, a round one beside the toolbar. [onTap]: it was only tapped, so say how it works. */
@Composable
fun LensButton(lens: LensState, modifier: Modifier = Modifier, onTap: () -> Unit) {
    val tapped by rememberUpdatedState(onTap)
    val here = remember { arrayOfNulls<LayoutCoordinates>(1) }
    androidx.compose.material3.Surface(
        modifier.size(56.dp)
            .onGloballyPositioned { here[0] = it }
            .semantics { contentDescription = "Magnifying glass: hold and drag over the cards" }
            .pointerInput(lens) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun at(p: Offset) = here[0]?.takeIf { it.isAttached }?.localToRoot(p)
                    lens.finger = at(down.position)
                    Feel.buzz(Feel.Buzz.TICK)
                    var moved = false
                    try {
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) { if (!moved) tapped(); c.consume(); break }
                            if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                            c.consume()
                            lens.finger = at(c.position)
                        }
                    } finally { lens.finger = null }
                }
            },
        shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer, shadowElevation = 6.dp,
    ) { Box(contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_sym_zoom_in), contentDescription = null, modifier = Modifier.size(26.dp)) } }
}

/** The lens itself, over everything on the table screen while the button is held. */
@Composable
fun Lens(lens: LensState, felt: Color, rim: Color) {
    val finger = lens.finger ?: return
    var origin by remember { mutableStateOf(Offset.Zero) }
    val side = remember { IntArray(1) }
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val at = finger - origin
        // The side it starts on is the one away from the finger; then it only changes when it has to.
        side[0] = LensState.side(at, size, density, if (side[0] == 0) (if (at.x > size.width / 2) -1 else 1) else side[0])
        val r = LensState.place(at, size, density, side[0])
        val round = CornerRadius(28.dp.toPx())
        val t = lens.table
        // What is under the finger, kept on the table (the button itself is outside it).
        val p = Offset((finger.x - t.left).coerceIn(0f, t.width), (finger.y - t.top).coerceIn(0f, t.height))
        drawRoundRect(Color.Black.copy(alpha = 0.3f), r.topLeft - Offset(5.dp.toPx(), 2.dp.toPx()), Size(r.width + 10.dp.toPx(), r.height + 10.dp.toPx()), CornerRadius(32.dp.toPx()))
        clipPath(Path().apply { addRoundRect(RoundRect(r, round)) }) {
            drawRect(felt, r.topLeft, r.size)
            withTransform({
                translate(r.center.x - p.x * LensState.ZOOM, r.center.y - p.y * LensState.ZOOM)
                scale(LensState.ZOOM, LensState.ZOOM, Offset.Zero)
            }) { drawLayer(lens.layer) }
        }
        drawRoundRect(rim, r.topLeft, r.size, round, style = Stroke(3.dp.toPx()))
    }
}
