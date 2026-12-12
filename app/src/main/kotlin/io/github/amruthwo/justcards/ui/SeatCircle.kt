// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.amruthwo.justcards.core.Player
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The table seen from above: [people] round a circle in the order they sit going clockwise, [me] at the bottom.
 * The arrow in the middle shows which way turns go ([clockwise]); tapping it calls [onReverse]. Drag someone to
 * their real seat; the others make room as you drag, and letting go calls [onArrange] with everyone's ids in seat
 * order (clockwise), starting with you. Screen readers get "move one seat" actions instead of dragging.
 */
@Composable
fun SeatCircle(people: List<Player>, me: String?, clockwise: Boolean = true, onReverse: () -> Unit = {}, onArrange: (List<String>) -> Unit) {
    val start = people.indexOfFirst { it.id == me }.coerceAtLeast(0)
    val ring = people.drop(start) + people.take(start)
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    val cs = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().widthIn(max = 360.dp).aspectRatio(1f)) {
        val size = constraints.maxWidth.toFloat()
        val centre = Offset(size / 2, size / 2)
        val avatar = with(density) { 48.dp.toPx() }
        val radius = size / 2 - avatar * 0.95f
        val n = ring.size
        fun angle(i: Int) = PI / 2 + i * 2 * PI / n // the bottom, then clockwise on screen
        fun seat(i: Int) = centre + Offset((cos(angle(i)) * radius).toFloat(), (sin(angle(i)) * radius).toFloat())
        /** The seat (never yours, at 0) nearest to [p]. */
        fun nearest(p: Offset): Int {
            val a = atan2(p.y - centre.y, p.x - centre.x) - PI / 2
            val step = 2 * PI / n
            return (((a % (2 * PI) + 2 * PI) % (2 * PI)) / step).roundToInt().mod(n).coerceAtLeast(1)
        }
        val preview = dragging?.let { id ->
            ring.toMutableList().apply { add(nearest(dragPos), removeAt(indexOfFirst { it.id == id })) }
        } ?: ring
        val latest by rememberUpdatedState(preview)

        // The table, and an arrow round it showing which way turns go.
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(cs.secondaryContainer, radius * 0.62f, centre)
            val arrowR = radius * 0.42f
            drawArc(cs.onSecondaryContainer.copy(alpha = 0.5f), 100f, 290f, false, centre - Offset(arrowR, arrowR),
                androidx.compose.ui.geometry.Size(arrowR * 2, arrowR * 2), style = Stroke(3.dp.toPx()))
            // Arrowhead at the end the turns travel toward, pointing on round the table.
            val end = (if (clockwise) 100f + 290f else 100f) * (PI / 180).toFloat()
            val tip = centre + Offset(cos(end) * arrowR, sin(end) * arrowR)
            val dir = Offset(-sin(end), cos(end)) * if (clockwise) 1f else -1f // tangent in the direction of play
            val side = Offset(cos(end), sin(end))
            val k = 9.dp.toPx()
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(tip.x + dir.x * k, tip.y + dir.y * k)
                lineTo(tip.x - dir.x * k * 0.3f + side.x * k * 0.8f, tip.y - dir.y * k * 0.3f + side.y * k * 0.8f)
                lineTo(tip.x - dir.x * k * 0.3f - side.x * k * 0.8f, tip.y - dir.y * k * 0.3f - side.y * k * 0.8f)
                close()
            }
            drawPath(path, cs.onSecondaryContainer.copy(alpha = 0.5f))
        }
        Text("Turns go\nthis way\n\ntap to\nreverse", Modifier.align(Alignment.Center)
            .clickable(onClickLabel = "Reverse the direction of play") { onReverse() },
            style = MaterialTheme.typography.labelMedium, color = cs.onSecondaryContainer, textAlign = TextAlign.Center)

        preview.forEachIndexed { i, p ->
            key(p.id) {
                val slot by animateOffsetAsState(seat(i), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "seat")
                val held = p.id == dragging
                val at = if (held) dragPos else slot
                val mine = p.id == me
                val w = with(density) { 84.dp.toPx() }
                Column(
                    Modifier
                        .offset { IntOffset((at.x - w / 2).roundToInt(), (at.y - avatar / 2).roundToInt()) }
                        .width(84.dp)
                        .zIndex(if (held) 2f else 1f)
                        .scale(if (held) 1.12f else 1f)
                        .then(if (mine) Modifier else Modifier.pointerInput(p.id) {
                            detectDragGestures(
                                onDragStart = { dragging = p.id; dragPos = seat(latest.indexOfFirst { it.id == p.id }) },
                                onDrag = { change, d -> change.consume(); dragPos += d },
                                onDragEnd = { val order = latest.map { it.id }; dragging = null; onArrange(order) },
                                onDragCancel = { dragging = null },
                            )
                        })
                        .semantics {
                            contentDescription = if (mine) "${p.name}, you, at the bottom" else "${p.name}, seat ${i + 1} of $n"
                            if (!mine) customActions = listOf(
                                CustomAccessibilityAction("Move one seat clockwise") { onArrange(move(ring, p.id, 1)); true },
                                CustomAccessibilityAction("Move one seat back") { onArrange(move(ring, p.id, -1)); true },
                            )
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Avatar(p.emoji, p.color, 48.dp)
                    Text(if (mine) "${p.name} (you)" else p.name, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** [ring] with [id] moved [by] seats, never into seat 0 (yours). */
private fun move(ring: List<Player>, id: String, by: Int): List<String> {
    val order = ring.map { it.id }.toMutableList()
    val i = order.indexOf(id)
    val j = (i + by).coerceIn(1, order.lastIndex)
    order.add(j, order.removeAt(i))
    return order
}
