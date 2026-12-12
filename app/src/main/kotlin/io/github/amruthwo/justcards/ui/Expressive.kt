// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.toPath
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import io.github.amruthwo.justcards.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Just Cards' Material 3 Expressive pieces: the type, shapes that morph, the floating action dock, chunky
 * buttons whose corners squish when pressed, and the pop-ups that replace plain toasts.
 */
object JcType {
    // JC Flex is Google Sans Flex cut down to Latin and card symbols (tools/make-font.py). Every axis is live:
    // headings are wide, heavy and fully rounded; body text is plain and only slightly rounded.
    private fun flex(weight: Int, round: Float, width: Float, optical: Float) = Font(
        R.font.jc_flex, FontWeight(weight),
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight), FontVariation.width(width), FontVariation.Setting("ROND", round),
            FontVariation.Setting("opsz", optical),
        ),
    )
    /** Big display type (the home screen's name): extra wide. */
    val display = FontFamily((600..900 step 100).map { flex(it, 100f, 120f, 72f) })
    /** Headings, titles and buttons: round and only a little wide, so labels fit on small phones and large font sizes. */
    val brand = FontFamily((400..900 step 100).map { flex(it, 100f, 104f, 28f) })
    val text = FontFamily((300..800 step 100).map { flex(it, 30f, 100f, 18f) })
    /** Numbers on chips and badges: narrow and very round. */
    val number = FontFamily((500..900 step 100).map { flex(it, 100f, 88f, 24f) })

    fun typography(): Typography {
        val b = Typography()
        fun h(s: androidx.compose.ui.text.TextStyle, w: Int) = s.copy(fontFamily = brand, fontWeight = FontWeight(w))
        fun t(s: androidx.compose.ui.text.TextStyle, w: Int) = s.copy(fontFamily = text, fontWeight = FontWeight(w))
        return Typography(
            displayLarge = h(b.displayLarge, 800).copy(fontFamily = display), displayMedium = h(b.displayMedium, 800).copy(fontFamily = display),
            displaySmall = h(b.displaySmall, 800).copy(fontFamily = display),
            headlineLarge = h(b.headlineLarge, 800), headlineMedium = h(b.headlineMedium, 750), headlineSmall = h(b.headlineSmall, 750),
            titleLarge = h(b.titleLarge, 750), titleMedium = h(b.titleMedium, 700), titleSmall = h(b.titleSmall, 700),
            bodyLarge = t(b.bodyLarge, 400), bodyMedium = t(b.bodyMedium, 400), bodySmall = t(b.bodySmall, 400),
            labelLarge = h(b.labelLarge, 700), labelMedium = t(b.labelMedium, 600), labelSmall = t(b.labelSmall, 600),
        )
    }
}

/** A shape partway between two of the 35 Material shapes, turned by [rotation] degrees. */
class MorphShape(private val morph: Morph, private val progress: Float, private val rotation: Float = 0f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress, Path())
        // The shapes are drawn in a unit square around (0.5, 0.5): scale up, then turn about the middle.
        val m = Matrix()
        m.translate(size.width / 2, size.height / 2)
        m.rotateZ(rotation)
        m.scale(size.width, size.height)
        m.translate(-0.5f, -0.5f)
        path.transform(m)
        return Outline.Generic(path)
    }
}

/** A badge that slowly breathes between two shapes and turns, with [glyph] in the middle. */
@Composable
fun MorphBadge(
    glyph: String, container: Color, content: Color, size: Dp = 40.dp,
    from: RoundedPolygon = MaterialShapes.Cookie9Sided, to: RoundedPolygon = MaterialShapes.Sunny,
    modifier: Modifier = Modifier, still: Boolean = false,
) {
    val morph = remember(from, to) { Morph(from, to) }
    val t = rememberInfiniteTransition(label = "badge")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "morph")
    val r by t.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "turn")
    Box(
        modifier.size(size).clip(MorphShape(morph, if (still) 0f else p, if (still) 0f else r)).background(container),
        contentAlignment = Alignment.Center,
    ) { Text(glyph, color = content, fontFamily = JcType.number, fontWeight = FontWeight.Black, fontSize = (size.value * 0.46f).sp) }
}

/** Pill buttons that squish to a rounded square while pressed, the Expressive way. */
@Composable
fun squish(compact: Boolean = false) = ButtonShapes(RoundedCornerShape(50), RoundedCornerShape(if (compact) 10.dp else 14.dp))

enum class Look { PRIMARY, TONAL, QUIET, OFF }

/** The table's buttons: big, round and springy. [Look.OFF] still takes taps, so the game can say why not. */
@Composable
fun JcButton(label: String, look: Look, modifier: Modifier = Modifier, compact: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // Narrow phones get slimmer buttons, so a dock of three or four still fits on one row.
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 380
    val colors = when (look) {
        Look.PRIMARY -> ButtonDefaults.buttonColors(cs.primary, cs.onPrimary)
        Look.TONAL -> ButtonDefaults.buttonColors(cs.secondaryContainer, cs.onSecondaryContainer)
        Look.QUIET -> ButtonDefaults.buttonColors(Color.Transparent, cs.onSurface)
        Look.OFF -> ButtonDefaults.buttonColors(cs.onSurface.copy(alpha = 0.06f), cs.onSurface.copy(alpha = 0.42f))
    }
    Button(
        onClick = onClick, shapes = squish(compact), modifier = modifier.heightIn(min = if (compact) 44.dp else 52.dp), colors = colors,
        border = if (look == Look.OFF) BorderStroke(1.dp, cs.onSurface.copy(alpha = 0.18f)) else null,
        contentPadding = if (compact || narrow) PaddingValues(horizontal = 12.dp, vertical = 8.dp) else PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) { Text(label, style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false) }
}

/** A poker chip for a bet: a scalloped 12-sided cookie with a dashed ring, bouncing when tapped. */
@Composable
fun BetChip(amount: Int, enabled: Boolean, suggested: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val color = when (amount) { 5 -> Color(0xFFC62828); 10 -> Color(0xFF1565C0); 25 -> Color(0xFF2E7D32); else -> Color(0xFF212121) }
    val shape = MaterialShapes.Cookie12Sided.toShapeOnce()
    val scale = remember { Animatable(1f) }
    val turn = remember { Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val d = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 380) 46.dp else 52.dp
    Box(
        modifier
            .size(d)
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value; rotationZ = turn.value; alpha = if (enabled) 1f else 0.4f }
            .clip(shape)
            .background(color)
            .clickable {
                scope.launch { scale.snapTo(0.82f); scale.animateTo(1f, spring(0.35f, 600f)) }
                scope.launch { turn.animateTo(turn.value + 90f, spring(0.6f, 200f)) }
                onClick()
            }
            .padding(5.dp)
            .border(2.dp, Color.White.copy(alpha = 0.85f), androidx.compose.foundation.shape.CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text("$amount", color = Color.White, fontFamily = JcType.number, fontWeight = FontWeight.Black, fontSize = 17.sp,
            modifier = Modifier.graphicsLayer { rotationZ = -turn.value })
        if (suggested) Box(Modifier.size(d).border(3.dp, MaterialTheme.colorScheme.tertiary, androidx.compose.foundation.shape.CircleShape))
    }
}

@Composable
private fun RoundedPolygon.toShapeOnce(): Shape = toShape()

/** The floating toolbar the moves live in: a rounded tray that grows and shrinks with a spring, and never scrolls. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActionDock(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(modifier, shape = RoundedCornerShape(36.dp), color = cs.surfaceContainerHigh, contentColor = cs.onSurface, shadowElevation = 10.dp, tonalElevation = 2.dp) {
        FlowRow(
            Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

enum class PopKind(val glyph: String) { INFO("♣"), NOPE("×"), HINT("★"), WIN("♥"), CHIPS("♦") }

/** What a pop-up says. A new message replaces the one showing. */
@Stable
class PopState {
    internal var current by mutableStateOf<Pair<Long, Pair<String, PopKind>>?>(null)
    private var n = 0L
    fun show(text: String, kind: PopKind = PopKind.INFO) { current = (++n) to (text to kind) }
}

/**
 * Pop-ups that drop in from the top with a morphing, spinning badge: a burst for "not allowed" (with a
 * shake), a star for hints, a sun for wins. They go away by themselves, or with a tap.
 */
@Composable
fun PopHost(state: PopState, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val msg = state.current
    var shown by remember { mutableStateOf(msg) }
    if (msg != null) shown = msg
    val shake = remember { Animatable(0f) }
    LaunchedEffect(msg?.first) {
        val m = msg ?: return@LaunchedEffect
        if (m.second.second == PopKind.NOPE) launch { for (x in listOf(14f, -11f, 8f, -5f, 2f, 0f)) shake.animateTo(x, tween(50)) }
        delay(if (m.second.first.length > 60) 4200 else 2600)
        if (state.current?.first == m.first) state.current = null
    }
    AnimatedVisibility(
        msg != null, modifier,
        enter = slideInVertically(spring(0.55f, 380f)) { -it } + scaleIn(spring(0.5f, 420f), initialScale = 0.6f) + fadeIn(),
        exit = slideOutVertically(tween(180)) { -it / 2 } + scaleOut(tween(180), targetScale = 0.85f) + fadeOut(tween(160)),
    ) {
        val (text, kind) = shown?.second ?: return@AnimatedVisibility
        val (bg, fg, badge, onBadge) = when (kind) {
            PopKind.NOPE -> Quad4(cs.errorContainer, cs.onErrorContainer, cs.error, cs.onError)
            PopKind.HINT -> Quad4(cs.tertiaryContainer, cs.onTertiaryContainer, cs.tertiary, cs.onTertiary)
            PopKind.WIN, PopKind.CHIPS -> Quad4(cs.primaryContainer, cs.onPrimaryContainer, cs.tertiary, cs.onTertiary)
            PopKind.INFO -> Quad4(cs.inverseSurface, cs.inverseOnSurface, cs.secondaryContainer, cs.onSecondaryContainer)
        }
        val (from, to) = when (kind) {
            PopKind.NOPE -> MaterialShapes.SoftBurst to MaterialShapes.Boom
            PopKind.HINT -> MaterialShapes.Flower to MaterialShapes.Clover8Leaf
            PopKind.WIN -> MaterialShapes.Sunny to MaterialShapes.VerySunny
            PopKind.CHIPS -> MaterialShapes.Cookie12Sided to MaterialShapes.Cookie7Sided
            PopKind.INFO -> MaterialShapes.Cookie6Sided to MaterialShapes.Pill
        }
        Surface(
            Modifier.padding(horizontal = 20.dp).graphicsLayer { translationX = shake.value * density }.clickable { state.current = null },
            shape = RoundedCornerShape(28.dp), color = bg, contentColor = fg, shadowElevation = 12.dp,
        ) {
            Row(Modifier.padding(start = 10.dp, end = 20.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                MorphBadge(kind.glyph, badge, onBadge, 40.dp, from, to)
                Spacer(Modifier.width(12.dp))
                Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.widthIn(max = 440.dp))
            }
        }
    }
}

private data class Quad4(val a: Color, val b: Color, val c: Color, val d: Color)

/** The beginner hint: a little tertiary speech bubble with a twirling star, not a line of small print. */
@Composable
fun HintBubble(text: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(modifier, shape = RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp), color = cs.tertiaryContainer, contentColor = cs.onTertiaryContainer) {
        Row(Modifier.padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            MorphBadge("★", cs.tertiary, cs.onTertiary, 28.dp, MaterialShapes.Flower, MaterialShapes.Clover4Leaf)
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
    }
}
