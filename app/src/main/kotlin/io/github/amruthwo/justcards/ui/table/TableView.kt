// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.justcards.ui.Avatar
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.zIndex
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Engine
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.GameView
import io.github.amruthwo.justcards.core.Solitaire
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.Summary
import io.github.amruthwo.justcards.core.Views
import io.github.amruthwo.justcards.core.ZoneKind
import io.github.amruthwo.justcards.ui.Design
import io.github.amruthwo.justcards.ui.ThemeSpec
import io.github.amruthwo.justcards.ui.cards.CardPainter
import io.github.amruthwo.justcards.ui.cards.Face
import io.github.amruthwo.justcards.ui.cards.PlayingCard
import io.github.amruthwo.justcards.ui.cards.describe
import io.github.amruthwo.justcards.ui.hex
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/** Things the table asks the screen to do. */
interface TableActions {
    fun act(a: Action)
    fun toggle(id: Int)
    /** Open the players panel (tapping a seat). */
    fun players() {}
    /** The deck was held down for five seconds: offer to make this device the table (or take a seat again). */
    fun holdDeck() {}
}

/**
 * The whole table for player [me]: one layer of cards keyed by card id, so a card that changes zone flies from
 * where it was to where it now belongs, flipping over on the way if its face becomes visible or hidden.
 */
@Composable
fun TableView(
    state: GameState,
    last: Summary?,
    me: String,
    selected: Set<Int>,
    /** Cards are being magnified: draw them afresh rather than from kept pictures. */
    sharp: () -> Boolean = { false },
    theme: ThemeSpec,
    painter: CardPainter,
    reducedMotion: Boolean,
    connected: Set<String>,
    actions: TableActions,
    modifier: Modifier = Modifier,
    game: GameView? = null,
    hinted: Set<Int> = emptySet(),
    /** Play goes counter-clockwise: the other seats run right to left. */
    ccw: Boolean = false,
) {
    val patience = Solitaire.of(state.game)
    val solitaire = patience != null
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    // Holding the deck for five seconds offers to make this device the table. Watched on the way down (the
    // Initial pass) without taking the touch, so tapping and dragging the deck work as before.
    val deckBox = remember { arrayOf(Rect.Zero) }
    val holdActions by rememberUpdatedState(actions)
    BoxWithConstraints(modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (deckBox[0].contains(down.position)) {
                var held = true
                withTimeoutOrNull(5000L) { // the pointer scope's own timeout
                    while (true) {
                        val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        if (c == null || !c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop * 2) { held = false; break }
                    }
                }
                if (held) holdActions.holdDeck()
            }
        }
    }) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val layout = remember(w, h, density.density, me) { TableLayout(w, h, density.density, me) }
        // Where cards are now, and (while a card is dragged) where they would be if it were dropped here: the
        // other cards make room as you drag, and the drop then matches what you already see.
        var preview by remember { mutableStateOf<Action?>(null) }
        // What a drop right now would do, and the held card with the finger's position (card center).
        var pending by remember { mutableStateOf<Action?>(null) }
        var held by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
        // Solitaire: the cards riding on top of the held one, and how far they have been dragged.
        var group by remember { mutableStateOf<Pair<Set<Int>, Offset>?>(null) }
        // Round a table screen: where people moved seats to match where they sit (kept on this device).
        val places by io.github.amruthwo.justcards.Settings.seatPlaces.collectAsState()
        // Free play: how far the strip of piles beyond this screen's grid is scrolled, and the pile being moved whole.
        var stripScroll by remember { mutableStateOf(0f) }
        var pileDrag by remember { mutableStateOf<Pair<String, Offset>?>(null) }
        var pileMenu by remember { mutableStateOf<String?>(null) }
        val (baseSlots, areas) = remember(state, selected, layout, game, ccw, places, stripScroll) { layout.layout(state, selected, game, ccw, places, stripScroll) }
        deckBox[0] = areas.deck
        val shown = remember(state, preview) { preview?.let { (Engine.apply(state, it) as? Outcome.Applied)?.state } ?: state }
        val previewSlots = remember(shown, baseSlots) { if (shown === state) baseSlots else layout.layout(shown, selected, game, ccw, places, stripScroll).first }
        // A seat name being dragged to another seat (table screen only): whose, and how far.
        var seatDrag by remember { mutableStateOf<Pair<String, Offset>?>(null) }
        val turnOrder = state.players.indexOfFirst { it.id == me }.let { i -> if (i < 0) state.players else state.players.drop(i + 1) + state.players.take(i) }
            .map { it.id }.let { if (ccw) it.reversed() else it }
        // Over the hand, the hand opens a gap that follows the finger; elsewhere the preview shows where the card goes.
        val handGap = held?.takeIf { game?.vars?.get("layout") != "golf" && game?.vars?.get("layout") != "blanks" }?.let { (hid, c) -> if (inHandArea(c, areas)) hid to layout.gapAt(state, hid, c.x) else null }
        val slots = if (handGap != null) baseSlots + layout.handWithGap(state, handGap.first, handGap.second, selected) else previewSlots
        // While a card is held over another player's seat, their label says it will be given to them.
        val passTarget = (pending as? Action.Move)?.to?.takeIf { it.startsWith("hand:") && it != GameState.handId(me) }?.removePrefix("hand:")
        // A card held over a meld (Ladder Rummy) lights that meld up: it goes on it, wherever it belongs.
        val meldTarget = (pending as? Action.Move)?.takeIf { it.to == GameState.TABLE }?.index?.let { i ->
            val sizes = meldSizes(game) ?: return@let null
            state.zone(GameState.TABLE)?.cards?.drop(sizes.take(i).sum())?.take(sizes.getOrElse(i) { 0 })?.map { it.id }?.toSet()
        }.orEmpty()
        val latestSlots by rememberUpdatedState(baseSlots)
        val latestAreas by rememberUpdatedState(areas)
        val latestState by rememberUpdatedState(state)
        // The same for the actions: a card's gesture handlers are made once (keyed by its id), and the actions they call
        // carry the screen's state of that moment (tapping a card drawn later dropped the cards selected before it).
        val latestActions by rememberUpdatedState(actions)
        val latestSelected by rememberUpdatedState(selected)
        val latestGame by rememberUpdatedState(game)
        // Golf: taps on your grid swap or turn cards; your card's place has an outline (GolfGame, TableLayout.golf).
        val golf = game?.vars?.get("layout") == "golf"
        // Say What?: the hand is a grid, the middle takes your answers (TableLayout.blanks); labels are its own.
        val blanks = game?.vars?.get("layout") == "blanks"
        // Palace: table cards in front of each seat, a burned pile; Fan Tan: four suit rows and a pot.
        val palace = game?.vars?.get("layout") == "palace"
        val sevens = game?.vars?.get("layout") == "sevens"
        val onTable = hex(theme.ui.onTable)
        val line = hex(theme.table.line)

        // Felt, and outlines where the piles and table are.
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.radialGradient(listOf(hex(theme.table.center), hex(theme.table.base)), center = Offset(size.width / 2, size.height * 0.45f), radius = size.maxDimension * 0.75f))
            val r = CornerRadius(areas.cardWidth * 0.064f)
            for (pile in listOf(areas.deck, areas.discard) + areas.piles.filterKeys { (patience != null && it in patience.topRow) || state.zone(it)?.cards?.isEmpty() == true }.values.map {
                Rect(it.left, it.top, it.right, it.top + areas.cardWidth * Design.tokens.layout.cardAspect)
            }) drawRoundRect(line, pile.topLeft, pile.size, r, style = Stroke(1.5.dp.toPx()))
            // A pack's zones (yours and the shared ones): a dashed place where a card would go.
            val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
            if (golf && areas.hand.width > 0f) drawRoundRect(line, areas.hand.topLeft, areas.hand.size, r, style = Stroke(1.5.dp.toPx(), pathEffect = dash))
            // Free play: the place for a new row of your area.
            areas.newRow?.let { (_, nr) -> drawRoundRect(line.copy(alpha = 0.6f), nr.topLeft, nr.size, r, style = Stroke(1.5.dp.toPx(), pathEffect = dash)) }
            // Say What?: an outline where each answer that hasn't come in yet will go.
            if (blanks) for ((zid, er) in areas.extra) if (zid.startsWith("played:") && state.zone(zid)?.cards?.isEmpty() == true)
                drawRoundRect(line.copy(alpha = 0.7f), er.topLeft, Size(min(er.width, er.height / Design.tokens.layout.cardAspect), er.height), r, style = Stroke(1.5.dp.toPx(), pathEffect = dash))
            // Fan Tan: an empty row's starting place, outlined.
            if (sevens) {
                val start = game?.vars?.get("start")?.toIntOrNull() ?: 7
                for ((zid, er) in areas.extra) if (zid.startsWith("row:") && state.zone(zid)?.cards?.isEmpty() == true) {
                    val cw = er.height / Design.tokens.layout.cardAspect
                    val x = er.left + (start - 1) * (er.width - cw) / 12
                    drawRoundRect(line.copy(alpha = 0.7f), Offset(x, er.top), Size(cw, er.height), r, style = Stroke(1.5.dp.toPx(), pathEffect = dash))
                }
            }
            if (!golf && !blanks && !palace && !sevens && areas.grid == null) for ((zid, er) in areas.extra) {
                val z = state.zone(zid) ?: continue
                if (z.owner != null && z.owner != me) continue
                // Kings in the Corner: a pile's area also covers its cascade; outline one card's place.
                val corners = game?.vars?.get("layout") == "corners"
                val ow = if (corners) min(er.width, er.height / Design.tokens.layout.cardAspect)
                    else if (z.layout == io.github.amruthwo.justcards.core.ZoneLayout.STACK) er.width else min(er.width, er.height / Design.tokens.layout.cardAspect)
                drawRoundRect(line.copy(alpha = 0.7f), er.topLeft, Size(ow, if (corners) ow * Design.tokens.layout.cardAspect else er.height), r, style = Stroke(1.5.dp.toPx(), pathEffect = dash))
            }
        }
        // Solitaire: tapping the stock (even when it's empty) turns a card, turns the waste back over, or deals a row.
        if (patience != null && GameState.DECK in patience.topRow) Box(
            Modifier
                .offset { IntOffset(areas.deck.left.roundToInt(), areas.deck.top.roundToInt()) }
                .size(with(density) { areas.deck.width.toDp() }, with(density) { areas.deck.height.toDp() })
                .clickable(remember { MutableInteractionSource() }, null) { patience.stockTap(latestState, me)?.let { latestActions.act(it) } }
                .semantics { contentDescription = "Stock"; role = Role.Button },
        )

        // Labels: pile counts and the other players.
        val deckCount = state.zone(GameState.DECK)?.cards?.size ?: 0
        val discardCount = state.zone(GameState.DISCARD)?.cards?.size ?: 0
        if (!solitaire && areas.grid == null) {
            // Kings in the Corner: the pile below the deck covers its label; the status line gives the count.
            if (game?.vars?.get("layout") != "corners") Label(if (game?.vars?.get("layout") == "tricks") (when {
                game.id == "oh-hell" -> "Trump"
                // A pack's trick game (tricks@1): the turned-up trump card, or the cards left over from the deal.
                game.id.startsWith("pack:") -> if (state.zone(GameState.DECK)?.cards?.lastOrNull()?.up == true) "Trump" else "Not dealt"
                else -> "Kitty"
            }) else "Deck · $deckCount", areas.deck, onTable)
            Label(if (game?.id == "blackjack") "Used · $discardCount" else "Discard · $discardCount", areas.discard, onTable)
        }
        // A pack's zones: their names above them (game vars "zones": "pile=Pile;tokens=Tokens").
        val zoneNames = game?.vars?.get("zones")?.split(";")?.mapNotNull { kv -> kv.split("=").takeIf { it.size == 2 }?.let { it[0] to it[1] } }?.toMap().orEmpty()
        if (golf && areas.hand.width > 0f) Label("Your card", areas.hand, onTable)
        // Say What?: whose answer goes where while they come in; the group numbers once turned over, then whose each was.
        if (blanks) for ((zid, er) in areas.extra) {
            val tag = Rect(er.left, er.top - 26 * density.density, er.right, er.top - 26 * density.density)
            fun nameOf(pid: String?) = if (pid == me) "You" else state.players.firstOrNull { it.id == pid }?.name ?: "Someone"
            when {
                zid.startsWith("played:") -> Label(nameOf(zid.removePrefix("played:")), tag, onTable)
                zid.startsWith("group:") -> {
                    val k = zid.removePrefix("group:")
                    val who = game?.vars?.get("who:$k")
                    val won = game?.vars?.get("won") == k
                    Label(if (who != null) (if (won) "★ " else "") + nameOf(who) else k, tag, onTable)
                }
            }
        }
        // Palace: the burned pile's count; Fan Tan: the pot, and the suit of each row not started yet.
        val burned = io.github.amruthwo.justcards.core.pack.PackBeatingGame.BURNED
        if (palace) areas.piles[burned]?.let { Label("Burned · ${state.zone(burned)?.cards?.size ?: 0}", it, onTable) }
        if (sevens) {
            areas.extra["pot"]?.let { pr ->
                game?.vars?.get("pot")?.let { pot -> Box(Modifier.offset { IntOffset(pr.left.roundToInt(), pr.top.roundToInt()) }.size(with(density) { pr.width.toDp() }, with(density) { pr.height.toDp() }), contentAlignment = Alignment.Center) {
                    Text("Pot · $pot", color = onTable.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                } }
            }
            val start = game?.vars?.get("start")?.toIntOrNull() ?: 7
            for ((zid, er) in areas.extra) if (zid.startsWith("row:") && state.zone(zid)?.cards?.isEmpty() == true) {
                val suit = io.github.amruthwo.justcards.core.Suit.entries.firstOrNull { it.name.first().toString() == zid.removePrefix("row:") } ?: continue
                val cw = er.height / Design.tokens.layout.cardAspect
                val x = er.left + (start - 1) * (er.width - cw) / 12
                val rank = io.github.amruthwo.justcards.core.Rank.standard.firstOrNull { it.value == start }?.label ?: "7"
                Box(Modifier.offset { IntOffset(x.roundToInt(), er.top.roundToInt()) }.size(with(density) { cw.toDp() }, with(density) { er.height.toDp() }), contentAlignment = Alignment.Center) {
                    Text(rank + io.github.amruthwo.justcards.core.GameRules.suitSymbol(suit), color = onTable.copy(alpha = 0.6f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                }
            }
        }
        if (game?.vars?.get("layout") != "corners" && !golf && !blanks && !sevens && areas.grid == null) for ((zid, er) in areas.extra) {
            val z = state.zone(zid) ?: continue
            if (z.owner != null && z.owner != me) continue
            val name = zoneNames[zid.substringBefore(":")] ?: zid.substringBefore(":")
            val count = if (z.layout == io.github.amruthwo.justcards.core.ZoneLayout.STACK) " · ${z.cards.size}" else ""
            Label(name + count, Rect(er.left, er.top - 22 * density.density, er.right, er.top - 22 * density.density), onTable)
        }
        if (game?.id == "blackjack") Label("Dealer" + (game.vars["dealer"]?.let { " · $it" } ?: ""), Rect(areas.table.left, areas.table.top - 26 * density.density, areas.table.right, areas.table.top - 26 * density.density), onTable)
        for ((pid, r) in areas.seats) {
            val p = state.players.firstOrNull { it.id == pid } ?: continue
            val n = state.handOf(pid)?.cards?.size ?: 0
            val online = pid in connected || io.github.amruthwo.justcards.core.Bots.isBot(pid)
            val badgeHere = game?.badges?.get(pid)
            // With a badge the score is just the number ("Desk · 19 · +10 · 110"), to keep labels short.
            val score = game?.takeIf { it.scoreLabel != "cards" }?.scores?.get(pid)?.let { if (game.scoreLabel.isNotEmpty() && badgeHere == null) " · $it ${game.scoreLabel}" else " · $it" }.orEmpty()
            val turn = game?.turn == pid
            // A game's own word for the seat (a blackjack total and result) takes the place of the card count.
            val badge = game?.badges?.get(pid)
            val text = "${if (turn) "▶ " else ""}${p.name}${if (badge == null && (golf || blanks)) "" else " · ${if (areas.slim && badge != null) "$n · $badge" else badge ?: n}"}$score${if (!online) " · away" else ""}"
            // Slim seats on a phone held upright: the name gives way to the card count, and the rest is in the players panel.
            val tight = areas.slim && r.width < 130 * density.density && passTarget != pid
            val target = passTarget == pid || turn
            val ring = areas.ringText > 0f
            val dragged = seatDrag?.takeIf { it.first == pid }?.second ?: Offset.Zero
            Row(
                Modifier
                    .offset { IntOffset((r.left + 6.dp.toPx() + dragged.x).roundToInt(), (r.top + 2.dp.toPx() + dragged.y).roundToInt()) }
                    .zIndex(if (dragged != Offset.Zero) 2000f else 0f)
                    // Round a table screen: drag a name onto another seat to change the two round, so the names
                    // match where people really sit.
                    .then(if (!ring) Modifier else Modifier.pointerInput(pid, turnOrder, places, areas) {
                        var start = Offset.Zero
                        detectDragGestures(
                            onDragStart = { start = it; seatDrag = pid to Offset.Zero },
                            onDragCancel = { seatDrag = null },
                            onDragEnd = {
                                val moved = seatDrag?.second ?: Offset.Zero
                                val at = Offset(r.left + 6.dp.toPx() + start.x + moved.x, r.top + 2.dp.toPx() + start.y + moved.y)
                                seatDrag = null
                                areas.seats.entries.firstOrNull { (other, sr) -> other != pid && sr.contains(at) }?.let { (other, _) ->
                                    io.github.amruthwo.justcards.Settings.setSeatPlaces(Seats.swap(turnOrder, places, pid, other))
                                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                }
                            },
                        ) { change, amount -> change.consume(); seatDrag = pid to ((seatDrag?.second ?: Offset.Zero) + amount) }
                    })
                    .width(with(density) { r.width.toDp() } - 12.dp)
                    .background(if (target) onTable.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(50))
                    // Tapping a seat opens the players panel (scores, bids, Nudge).
                    .clip(RoundedCornerShape(50))
                    .clickable(onClickLabel = "Show players") { latestActions.players() }
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(p.emoji, p.color, if (ring) with(density) { (areas.ringText * 1.4f).toDp() } else 20.dp, Modifier.graphicsLayer { alpha = if (online) 1f else 0.6f }, fallback = state.players.indexOf(p))
                Spacer(Modifier.width(5.dp))
                Text(
                    if (passTarget == pid) "Give to ${p.name}" else if (tight) p.name else text, color = onTable.copy(alpha = if (online) 1f else 0.6f),
                    fontSize = if (ring) with(density) { areas.ringText.toSp() } else if (tight) 12.sp else 13.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (tight) Text(" $n", color = onTable, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }

        // Free play: the place for a new row of your area, named; the strip of piles beyond this screen's grid scrolls
        // sideways; each pile has a handle with its count: tap it for the pile menu, drag it to move the whole pile.
        areas.newRow?.let { (_, nr) ->
            Box(
                Modifier.offset { IntOffset(nr.left.roundToInt(), nr.top.roundToInt()) }
                    .size(with(density) { nr.width.toDp() }, with(density) { min(nr.height, 40.dp.toPx()).toDp() }),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (state.zones.none { io.github.amruthwo.justcards.core.FreePlay.areaOf(it.id)?.first == me }) "Your area: drop cards here" else "New row",
                    color = onTable.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
        areas.strip?.let { st ->
            Box(
                Modifier.offset { IntOffset(st.left.roundToInt(), st.top.roundToInt()) }
                    .size(with(density) { st.width.toDp() }, with(density) { st.height.toDp() })
                    .zIndex(50f)
                    .background(onTable.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures { change, dx ->
                            change.consume()
                            stripScroll = (stripScroll - dx).coerceIn(0f, latestAreas.stripMax)
                        }
                    }
                    .semantics { contentDescription = "More piles, beyond this screen. Drag sideways to see them." },
            )
        }
        val fp = io.github.amruthwo.justcards.core.FreePlay
        // (No early return@key in here: Kotlin 2.5 breaks D8 on it. See CLAUDE.md.)
        for ((zid, cr) in areas.chips) key(zid) { state.zone(zid)?.let { z ->
            val moved = pileDrag?.takeIf { it.first == zid }?.second ?: Offset.Zero
            val area = fp.areaOf(zid) != null
            val name = when { zid == GameState.DECK -> "Deck"; zid == GameState.DISCARD -> "Discard pile"; area -> "Your area row"; else -> "Pile" }
            Box(
                Modifier
                    .offset { IntOffset((cr.left + moved.x).roundToInt(), (cr.top + moved.y).roundToInt()) }
                    .zIndex(if (moved != Offset.Zero) 12_000f else 1_900f)
                    .size(with(density) { cr.width.toDp() }, with(density) { cr.height.toDp() }),
            ) {
                androidx.compose.material3.Surface(
                    modifier = Modifier.fillMaxSize()
                        .pointerInput(zid) {
                            detectDragGestures(
                                onDragStart = { pileDrag = zid to Offset.Zero; group = latestState.zone(zid)?.cards?.map { it.id }?.toSet()?.let { it to Offset.Zero } },
                                onDragCancel = { pileDrag = null; group = null },
                                onDragEnd = {
                                    val off = pileDrag?.second ?: Offset.Zero
                                    val a = pileDrop(zid, off, latestState, latestAreas, me)
                                    if (a != null) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); latestActions.act(a) }
                                    pileDrag = null; group = null
                                },
                            ) { change, amount ->
                                change.consume()
                                val next = (pileDrag?.second ?: Offset.Zero) + amount
                                pileDrag = zid to next
                                group = group?.copy(second = next)
                            }
                        }
                        .semantics { contentDescription = "$name, ${z.cards.size} cards. Opens the pile menu"; role = Role.Button },
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shadowElevation = if (moved != Offset.Zero) 6.dp else 1.dp,
                    onClick = { pileMenu = zid },
                ) {
                    Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                        androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(io.github.amruthwo.justcards.R.drawable.ic_sym_drag_indicator), null, Modifier.size(14.dp))
                        Text("${z.cards.size}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                androidx.compose.material3.DropdownMenu(pileMenu == zid, { pileMenu = null }) {
                    PileMenu(z, area, me) { a -> pileMenu = null; latestActions.act(a) }
                }
            }
        } }

        // Your own line, above your hand, in games that keep a score or a badge (Ladder Rummy's rung and points):
        // other players see it on your seat, and you had nowhere to see it.
        if (game != null && !solitaire && state.players.any { it.id == me } && areas.hand.width > 0f) {
            val badge = game.badges[me]
            val score = game.takeIf { it.scoreLabel != "cards" }?.scores?.get(me)?.let { if (game.scoreLabel.isNotEmpty()) "$it ${game.scoreLabel}" else "$it" }
            if (badge != null || score != null) {
                val text = listOfNotNull("You", badge, score).joinToString(" · ")
                // At the right end, clear of the deck and discard labels on the left.
                Box(
                    Modifier.offset { IntOffset(areas.hand.left.roundToInt(), (areas.hand.top - 20.dp.toPx()).roundToInt()) }
                        .width(with(density) { areas.hand.width.toDp() } - 10.dp),
                    contentAlignment = Alignment.TopEnd,
                ) { Text(text, color = onTable.copy(alpha = 0.9f), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
            }
        }

        val moveSpec: AnimationSpec<Offset> = if (reducedMotion) snap() else spring(Design.tokens.motion.move.damping, Design.tokens.motion.move.stiffness)
        val floatSpec: AnimationSpec<Float> = if (reducedMotion) snap() else spring(Design.tokens.motion.move.damping, Design.tokens.motion.move.stiffness)
        val flipSpec: AnimationSpec<Float> = if (reducedMotion) snap() else spring(0.75f, 260f)
        val inFlight = last?.cards?.toSet().orEmpty()
        val maxW = areas.handWidth
        val maxWDp = with(density) { maxW.toDp() }

        val wildRank = game?.vars?.get("wild")
        val myMelds = remember(game?.vars?.get("mine")) {
            game?.vars?.get("mine").orEmpty().split(";").filter { it.isNotEmpty() }.flatMapIndexed { i, m -> m.split(",").mapNotNull { it.toIntOrNull() }.map { it to i } }.toMap()
        }
        for (id in state.cards.keys.sorted()) key(id) {
            slots[id]?.let { slot ->
            val zone = shown.zone(slot.zone)!!
            val placed = zone.cards[slot.index]
            val card = state.cards.getValue(id)
            val visible = Views.canSee(zone, placed, me)
            val backRef = io.github.amruthwo.justcards.core.Masker.backOf(card)
            val backFace = Face(null, null, false, back = backRef)
            val face = if (visible) Face(card.rank, card.suit, card.red, card.face, text = card.text, kind = card.kind, pick = card.pick) else backFace

            val pos = remember { Animatable(Offset(slot.x, slot.y), Offset.VectorConverter) }
            val rot = remember { Animatable(slot.rotation) }
            val scale = remember { Animatable(slot.width / maxW) }
            val flip = remember { Animatable(if (visible) 0f else 180f) }
            var dragging by remember { mutableStateOf(false) }

            // Where the card last came to rest: until it reaches a new place it is flying there. Being selected only slides it.
            val place = slot.zone to slot.index
            var landed by remember { mutableStateOf(place) }
            LaunchedEffect(slot.x, slot.y, dragging, place) { if (!dragging) { pos.animateTo(Offset(slot.x, slot.y), moveSpec); landed = place } }
            LaunchedEffect(slot.rotation, dragging) { rot.animateTo(if (dragging) 0f else slot.rotation, floatSpec) }
            LaunchedEffect(slot.width / maxW, dragging) { if (!dragging) scale.animateTo(slot.width / maxW, floatSpec) }
            LaunchedEffect(visible) { flip.animateTo(if (visible) 0f else 180f, flipSpec) }

            val mine = zone.kind == ZoneKind.HAND && zone.owner == me
            val isTop = slot.index == zone.cards.lastIndex
            val draggable = if (patience != null) placed.up && patience.canLift(state, id)
                else mine || (zone.kind == ZoneKind.TABLE && !golf && io.github.amruthwo.justcards.core.FreePlay.areaOf(zone.id).let { it == null || it.first == me }) || (golf && zone.id == "grid:$me") || game?.options?.any { id in it.cards } == true || ((zone.id == GameState.DECK || zone.id == GameState.DISCARD) && isTop)
            val riding = group?.takeIf { id in it.first }?.second
            // When a riding card is let go, it carries on from where it was dragged instead of jumping back first.
            var rode by remember { mutableStateOf<Offset?>(null) }
            androidx.compose.runtime.SideEffect { if (riding != null) rode = riding }
            LaunchedEffect(riding == null) {
                val r = rode
                if (riding == null && r != null) { rode = null; pos.snapTo(pos.value + r); pos.animateTo(Offset(slot.x, slot.y), moveSpec) }
            }
            val isSelected = id in selected
            val showFace = flip.value < 90f
            val shownFace = if (showFace) face else backFace
            val selColor = hex(theme.card.selected)
            val radiusPx = Design.cards.radius / Design.cards.width * maxW
            // A pack card of another shape (tarot) is narrower than its space: shadow and outline follow its edge.
            val unit = maxW / Design.cards.width
            val edgeRect = painter.outline(shownFace)?.let { androidx.compose.ui.geometry.Rect(it.left * unit, it.top * unit, it.right * unit, it.bottom * unit) }
            val edgeRadius = if (edgeRect == null) radiusPx else painter.outlineRadius(shownFace) * unit
            val cardShape = remember(edgeRect, edgeRadius) {
                if (edgeRect == null) RoundedCornerShape(radiusPx)
                else androidx.compose.foundation.shape.GenericShape { _, _ -> addRoundRect(androidx.compose.ui.geometry.RoundRect(edgeRect, CornerRadius(edgeRadius))) }
            }

            val z = when {
                dragging -> 10_000f
                riding != null -> 10_000f + slot.z
                // Lift a card above the rest only while it is actually flying, so it lands in its proper place.
                id in inFlight && landed != place && pos.isRunning -> 5_000f + slot.z
                else -> slot.z
            }
            val description = buildString {
                append(describe(face))
                when {
                    mine -> append(", in your hand")
                    zone.kind == ZoneKind.TABLE -> append(", on the table")
                    zone.id == GameState.DISCARD -> append(", top of the discard pile")
                    zone.id == GameState.DECK -> append(", top of the deck, $deckCount cards")
                    zone.kind == ZoneKind.HAND -> append(", in ${state.players.firstOrNull { it.id == zone.owner }?.name}'s hand")
                }
            }

            Box(
                Modifier
                    .zIndex(z)
                    .graphicsLayer {
                        translationX = pos.value.x + (riding?.x ?: 0f)
                        translationY = pos.value.y + (riding?.y ?: 0f)
                        rotationZ = rot.value
                        scaleX = scale.value; scaleY = scale.value
                        transformOrigin = TransformOrigin(0f, 0f)
                        rotationY = if (showFace) flip.value else flip.value - 180f
                        cameraDistance = 12f * density.density
                        alpha = if (slot.shown || dragging) 1f else 0f
                        shadowElevation = if (dragging) 12.dp.toPx() else if (slot.shown) 1.5.dp.toPx() else 0f
                        shape = cardShape
                        clip = false
                    }
                    .size(maxWDp, maxWDp * Design.tokens.layout.cardAspect)
                    .then(if (!slot.shown || (!draggable && !mine)) Modifier else Modifier.semantics {
                        contentDescription = description
                        role = Role.Button
                        this.selected = isSelected
                        val acts = mutableListOf<CustomAccessibilityAction>()
                        if (mine || zone.kind == ZoneKind.TABLE) {
                            onClick(if (isSelected) "Unselect" else "Select") { latestActions.toggle(id); true }
                        }
                        if (mine) {
                            acts += CustomAccessibilityAction("Play to the table") { latestActions.act(Action.Move(me, listOf(id), GameState.TABLE)); true }
                            acts += CustomAccessibilityAction("Discard") { latestActions.act(Action.Move(me, listOf(id), GameState.DISCARD)); true }
                            for (p in state.players) if (p.id != me) {
                                acts += CustomAccessibilityAction("Give to ${p.name}") { latestActions.act(Action.Move(me, listOf(id), GameState.handId(p.id), up = false)); true }
                            }
                        }
                        if (zone.kind == ZoneKind.TABLE || zone.id == GameState.DISCARD) {
                            acts += CustomAccessibilityAction("Take into your hand") { latestActions.act(Action.Move(me, listOf(id), GameState.handId(me))); true }
                        }
                        if (zone.id == GameState.DECK) onClick("Draw") { latestActions.act(Action.Draw(me, GameState.DECK, GameState.handId(me))); true }
                        customActions = acts
                    })
                    .then(if (!draggable) Modifier else Modifier
                        .pointerInput(id) {
                            detectTapGestures(onTap = {
                                val s = latestState
                                val zid = latestSlots[id]?.zone ?: return@detectTapGestures
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (patience != null && patience.layout == "pyramid") {
                                    // Pairs: a card worth the sum comes off; else the second of a pair; the stock turns; else pick it.
                                    val sel = latestSelected.singleOrNull()?.takeIf { it != id }
                                    val clear = { latestSelected.forEach { latestActions.toggle(it) } }
                                    val move = patience.autoTarget(s, id) ?: sel?.let { patience.pairMove(s, it, id) }
                                    when {
                                        move != null -> { clear(); latestActions.act(move) }
                                        zid == GameState.DECK -> { clear(); patience.stockTap(s, me)?.let { latestActions.act(it) } }
                                        else -> latestActions.toggle(id)
                                    }
                                    return@detectTapGestures
                                }
                                if (patience != null) {
                                    patience.autoTarget(s, id)?.let { latestActions.act(it) }
                                    return@detectTapGestures
                                }
                                if (golf && zid == "grid:$me") {
                                    // Swap in the card you hold, or (holding none) turn this one over.
                                    val held = s.handOf(me)?.cards?.firstOrNull()
                                    latestActions.act(if (held != null) Action.Move(me, listOf(held.id), zid, latestSlots[id]?.index) else Action.Flip(me, listOf(id)))
                                    return@detectTapGestures
                                }
                                if (golf && zid != GameState.DECK && zid != GameState.DISCARD) return@detectTapGestures
                                // Palace: your face-down table cards are played blind, by place.
                                if (zid == latestGame?.vars?.get("blind") && s.zone(zid)?.owner == me) {
                                    latestActions.act(Action.Move(me, to = GameState.DISCARD, from = zid, at = listOf(latestSlots[id]?.index ?: 0)))
                                    return@detectTapGestures
                                }
                                // Palace: the deck and the pile don't take taps (you pick the pile up with its button).
                                if (latestGame?.vars?.get("layout") == "palace" && (zid == GameState.DECK || zid == GameState.DISCARD || zid == "down:$me")) return@detectTapGestures
                                when (zid) {
                                    GameState.DECK -> latestActions.act(Action.Draw(me, GameState.DECK, GameState.handId(me)))
                                    GameState.DISCARD -> latestActions.act(Action.Move(me, listOf(id), GameState.handId(me)))
                                    else -> if (s.zone(zid) != null) latestActions.toggle(id)
                                }
                            })
                        }
                        .pointerInput(id) {
                            var drag = Offset.Zero
                            detectDragGestures(
                                onDragStart = {
                                    drag = Offset.Zero; dragging = true
                                    if (patience != null) group = (patience.runFrom(latestState, id) - id).toSet() to Offset.Zero
                                },
                                onDragCancel = { dragging = false; preview = null; pending = null; held = null; group = null },
                                onDrag = { change, local ->
                                    change.consume()
                                    // The card is drawn full size, then scaled and rotated by its layer, so the finger's
                                    // movement arrives in the card's own (smaller, turned) space. Turn it back into screen
                                    // pixels, or the card runs ahead of the finger like a fast mouse.
                                    val k = scale.value
                                    val r = Math.toRadians(rot.value.toDouble())
                                    val c = kotlin.math.cos(r).toFloat(); val sn = kotlin.math.sin(r).toFloat()
                                    val amount = Offset((local.x * c - local.y * sn) * k, (local.x * sn + local.y * c) * k)
                                    drag += amount
                                    // Positions come from the table as it is (not the preview), so the target doesn't flicker.
                                    val s = latestSlots[id] ?: return@detectDragGestures
                                    // Snap straight to the finger; the card keeps its size while held.
                                    scope.launch { pos.snapTo(Offset(s.x, s.y) + drag) }
                                    val size = Size(s.width, s.width * Design.tokens.layout.cardAspect)
                                    val centre = Offset(s.x + drag.x + size.width / 2, s.y + drag.y + size.height / 2)
                                    held = id to centre
                                    if (patience != null && patience.layout == "pyramid") {
                                        // Pairs: onto a partner, the one nearest the card's center among those it overlaps.
                                        val aspect = Design.tokens.layout.cardAspect
                                        val partners = patience.partners(latestState, id)
                                        val next = partners.mapNotNull { pid -> latestSlots[pid]?.let { pid to it } }
                                            .filter { (_, sl) -> Rect(sl.x, sl.y, sl.x + sl.width, sl.y + sl.width * aspect).inflate(sl.width * 0.15f).contains(centre) }
                                            .minByOrNull { (_, sl) -> (Offset(sl.x + sl.width / 2, sl.y + sl.width * aspect / 2) - centre).getDistance() }
                                            ?.let { (pid, _) -> patience.pairMove(latestState, id, pid) }
                                        if (next != pending) { if (next != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); pending = next }
                                        return@detectDragGestures
                                    }
                                    if (solitaire) {
                                        group = group?.copy(second = drag)
                                        val next = latestAreas.piles.entries.firstOrNull { (pid, r) -> pid != s.zone && r.inflate(latestAreas.cardWidth * 0.3f).contains(centre) }
                                            ?.let { (pid, _) -> Action.Move(me, patience!!.runFrom(latestState, id), pid) }
                                        if (next != pending) { if (next != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); pending = next }
                                        return@detectDragGestures
                                    }
                                    val next = if (golf) golfDrop(id, s, centre, latestState, latestSlots, latestAreas, me).also { preview = null }
                                    else if (blanks) blanksDrop(id, s, centre, latestAreas, me).also { preview = it }
                                    else if (inHandArea(centre, latestAreas)) {
                                        val at = layout.gapAt(latestState, id, centre.x).roundToInt()
                                        preview = null
                                        val hand = GameState.handId(me)
                                        when {
                                            s.zone == hand && at == s.index -> null
                                            // Rearranging your own hand is a reorder, which every game allows (a move is refused mid-game).
                                            s.zone == hand -> latestState.zone(hand)?.cards?.map { it.id }?.let { ids ->
                                                Action.Reorder(me, hand, (ids - id).toMutableList().apply { add(at.coerceIn(0, this.size), id) })
                                            }
                                            else -> Action.Move(me, listOf(id), hand, at)
                                        }
                                    } else if (latestGame?.vars?.get("layout") == "palace") palaceDrop(id, s, centre, latestState, latestSlots, latestAreas, me, latestSelected, latestGame?.vars?.get("blind")).also { preview = it }
                                    else meldDrop(id, s, centre, latestState, latestSlots, latestAreas, me, latestSelected, latestGame)?.also { preview = null }
                                        ?: drop(id, s, centre, latestState, latestSlots, latestAreas, me).also { preview = it }
                                    if (next != pending) {
                                        if (next != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        pending = next
                                    }
                                },
                                onDragEnd = {
                                    val a = pending
                                    pending = null
                                    held = null
                                    // Commit first, then drop the preview: both land in the same frame, so nothing jumps.
                                    if (a != null) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        // Selected cards that go along onto a meld are no longer picked out.
                                        if (latestGame != null && a is Action.Move && a.to == GameState.TABLE && id in latestSelected) latestSelected.forEach { latestActions.toggle(it) }
                                        latestActions.act(a)
                                    }
                                    preview = null
                                    dragging = false
                                    group = null
                                },
                            )
                        })
                    .drawWithContent {
                        drawContent()
                        val at = edgeRect?.topLeft ?: Offset.Zero
                        val sz = edgeRect?.size ?: size
                        val line = scale.value.coerceAtLeast(0.3f)
                        // This round's wild cards (5-Star Rummy): a star at the top right, where a fanned hand leaves the index alone.
                        if (showFace && face.rank != null && wildRank != null && (face.rank == io.github.amruthwo.justcards.core.Rank.JOKER || face.rank.label == wildRank)) drawWildStar()
                        // Your own sets and runs, together in your hand; the next one in another color, to tell them apart.
                        myMelds[id]?.let { n -> drawRoundRect(MELD_COLORS[n % 2], at, sz, CornerRadius(edgeRadius), style = Stroke(3.dp.toPx() / line)) }
                        if (isSelected) drawRoundRect(selColor, at, sz, CornerRadius(edgeRadius), style = Stroke(3.dp.toPx() / line))
                        else if (id in meldTarget) drawRoundRect(selColor, at, sz, CornerRadius(edgeRadius), style = Stroke(3.dp.toPx() / scale.value.coerceAtLeast(0.3f)))
                        else if (id in hinted) drawRoundRect(selColor.copy(alpha = 0.7f), at, sz, CornerRadius(edgeRadius), style = Stroke(2.dp.toPx() / scale.value.coerceAtLeast(0.3f)))
                    },
            ) {
                // The artwork is kept as a picture, so a card that slides, or anything moving near it, needn't have it painted again.
                PlayingCard(shownFace, painter, Modifier.fillMaxSize().graphicsLayer {
                    compositingStrategy = if (slot.shown && !sharp()) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                })
            }
            }
        }

        // Melds (Ladder Rummy): hold one to see all of its cards large, slide onto another to open that one; letting
        // go closes it (a screen reader's click, which can't hold, opens it for a moment). On a crowded table they lie folded, each with its short name ("7 ×4", "4–9").
        meldSizes(game)?.let { sizes ->
            val labels = game?.vars?.get("labels")?.split(";").orEmpty()
            val ids = state.zone(GameState.TABLE)?.cards.orEmpty().map { it.id }
            val rects = areas.melds.ifEmpty { TableLayout.meldRects(ids, baseSlots, sizes, Design.tokens.layout.cardAspect) }
            val latestRects by rememberUpdatedState(rects)
            var open by remember { mutableStateOf<Int?>(null) }
            var closing by remember { mutableStateOf(false) }
            LaunchedEffect(open, closing) { if (closing) { kotlinx.coroutines.delay(1800); open = null; closing = false } }
            rects.forEachIndexed { i, r ->
                val origin by rememberUpdatedState(r.topLeft)
                Box(
                    Modifier.zIndex(4_000f).offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                        .size(with(density) { r.width.coerceAtLeast(0f).toDp() }, with(density) { r.height.coerceAtLeast(0f).toDp() })
                        .semantics {
                            contentDescription = "${labels.getOrNull(i)?.let { "$it: " }.orEmpty()}${sizes[i]} cards. Hold to see them all"
                            role = Role.Button
                            onClick("Show the cards") { open = i; closing = true; true }
                        }
                        .pointerInput(i) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                closing = false; open = i
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                try {
                                    while (true) {
                                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                        c.consume()
                                        if (!c.pressed) break
                                        val at = origin + c.position
                                        val on = latestRects.indexOfFirst { it.inflate(3.dp.toPx()).contains(at) }
                                        if (on >= 0 && on != open) { open = on; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                    }
                                } finally { open = null }
                            }
                        },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    if (areas.melds.isNotEmpty()) labels.getOrNull(i)?.let {
                        Text(it, Modifier.background(MaterialTheme.colorScheme.inverseSurface, RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 1.dp),
                            color = MaterialTheme.colorScheme.inverseOnSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }
            }
            open?.takeIf { it < sizes.size }?.let { i ->
                val from = sizes.take(i).sum()
                MeldPeek(ids.drop(from).take(sizes[i]).map { state.cards.getValue(it) }, rects[i], w, h, areas.handWidth, painter)
            }
        }

        // Solved: the victory cascade, once per win (not again when the phone is turned).
        var celebrated by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(-1L) }
        if (solitaire && game?.over == true && me in game.winners && !reducedMotion && celebrated != state.seq) {
            val piles = patience!!.foundations.mapNotNull { areas.piles[it] }
            val faces = patience.foundations.map { f -> state.zone(f)?.cards.orEmpty().map { c -> state.cards.getValue(c.id).let { Face(it.rank, it.suit, it.red) } } }
            WinCascade(w, h, areas.cardWidth, areas.cardWidth * Design.tokens.layout.cardAspect, piles, faces, painter) { celebrated = state.seq }
        }
    }
}

/** A meld's [cards] spread out large, above where it lies ([at]), or below or beside it near the top edge. As in the web client (openMeld). */
@Composable
private fun MeldPeek(cards: List<io.github.amruthwo.justcards.core.Card>, at: Rect, w: Float, h: Float, handWidth: Float, painter: CardPainter) {
    val density = LocalDensity.current
    with(density) {
        val pad = 12.dp.toPx()
        val edge = 8.dp.toPx()
        val room = w - edge * 2 - pad * 2
        val cw = minOf(handWidth.coerceIn(72.dp.toPx(), 120.dp.toPx()), room / (1 + 0.3f * (cards.size - 1)))
        val step = if (cards.size < 2) 0f else min(cw * 0.55f, (room - cw) / (cards.size - 1))
        val aspect = Design.tokens.layout.cardAspect
        val boxW = cw + step * (cards.size - 1) + pad * 2
        val boxH = cw * aspect + pad * 2
        // Above the meld; with no room there, below it (clear of the finger); else beside it, on the roomier side.
        var x = (at.center.x - boxW / 2).coerceIn(edge, maxOf(edge, w - boxW - edge))
        var y = at.top - boxH - 14.dp.toPx()
        if (y < edge) {
            if (at.bottom + 44.dp.toPx() + boxH <= h) y = at.bottom + 44.dp.toPx()
            else { y = edge; x = if (at.center.x > w / 2) maxOf(edge, at.left - boxW - 20.dp.toPx()) else minOf(w - boxW - edge, at.right + 20.dp.toPx()) }
        }
        androidx.compose.material3.Surface(
            Modifier.zIndex(20_000f).offset { IntOffset(x.roundToInt(), y.roundToInt()) }.size(boxW.toDp(), boxH.toDp()),
            shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 12.dp,
        ) {
            Box {
                cards.forEachIndexed { k, c ->
                    PlayingCard(Face(c.rank, c.suit, c.red, c.face, text = c.text, kind = c.kind, pick = c.pick), painter,
                        Modifier.offset { IntOffset((pad + k * step).roundToInt(), pad.roundToInt()) }.size(cw.toDp(), (cw * aspect).toDp()))
                }
            }
        }
    }
}

/** Golf: your card onto one of your grid cards swaps it in, onto the discard pile throws it away; a pile's top card onto your grid or your card's place takes it. */
private fun golfDrop(id: Int, from: Slot, centre: Offset, s: GameState, slots: Map<Int, Slot>, a: TableAreas, me: String): Action? {
    val grid = "grid:$me"
    val hand = GameState.handId(me)
    val overGrid = a.extra[grid]?.inflate(a.handWidth * 0.3f)?.contains(centre) == true
    if (from.zone == hand) {
        if (overGrid) {
            val aspect = Design.tokens.layout.cardAspect
            val t = s.zone(grid)?.cards?.mapNotNull { c -> slots[c.id] }?.minByOrNull { (Offset(it.x + it.width / 2, it.y + it.width * aspect / 2) - centre).getDistance() } ?: return null
            return Action.Move(me, listOf(id), grid, t.index)
        }
        return if (TableLayout.near(centre, a.discard, a.cardWidth * 0.5f)) Action.Move(me, listOf(id), GameState.DISCARD) else null
    }
    if (!overGrid && !TableLayout.near(centre, a.hand, a.cardWidth * 0.5f)) return null
    return when (from.zone) {
        GameState.DECK -> Action.Draw(me, GameState.DECK, hand)
        GameState.DISCARD -> Action.Move(me, listOf(id), hand)
        else -> null
    }
}

/**
 * Palace: onto your face-up cards (before play) swaps with the nearest one; onto the pile plays the card, with the
 * others selected beside it (the same rank, played together), or a face-down card by its place. Mirrors palaceDrop
 * in main.ts.
 */
private fun palaceDrop(id: Int, from: Slot, centre: Offset, s: GameState, slots: Map<Int, Slot>, a: TableAreas, me: String, selected: Set<Int>, blind: String?): Action? {
    val up = "up:$me"
    if (from.zone == GameState.handId(me) && a.extra[up]?.inflate(a.cardWidth * 0.2f)?.contains(centre) == true) {
        val aspect = Design.tokens.layout.cardAspect
        val t = s.zone(up)?.cards?.mapNotNull { c -> slots[c.id] }?.minByOrNull { (Offset(it.x + it.width / 2, it.y + it.width * aspect / 2) - centre).getDistance() } ?: return null
        return Action.Move(me, listOf(id), up, t.index)
    }
    if (!TableLayout.near(centre, a.discard, a.cardWidth * 0.5f)) return drop(id, from, centre, s, slots, a, me)
    if (from.zone == blind) return Action.Move(me, to = GameState.DISCARD, from = from.zone, at = listOf(from.index))
    val together = if (id in selected) selected.filter { s.zoneOf(it)?.id == from.zone } else listOf(id)
    return Action.Move(me, together, GameState.DISCARD)
}

/** Whether a held card's center is over the hand. */
private fun inHandArea(centre: Offset, a: TableAreas) = centre.y > a.hand.top + a.handWidth * 0.25f

/** Turns a drag that ended with the card's center at [centre] into an action, or null if nothing should happen. */
/** Say What?: a card from your hand dropped in the middle is played; one of yours from the middle dropped on your hand comes back. Mirrors blanksDrop in main.ts. */
private fun blanksDrop(id: Int, from: Slot, centre: Offset, a: TableAreas, me: String): Action? {
    val hand = GameState.handId(me)
    val inHand = a.hand.inflate(a.handWidth * 0.2f).contains(centre)
    val mid = a.extra["drop"]
    if (from.zone == hand && mid != null && !inHand && mid.contains(centre)) return Action.Move(me, listOf(id), "played:$me")
    if (from.zone == "played:$me" && inHand) return Action.Move(me, listOf(id), hand)
    return null
}

/** Outlines of the melds in your own hand, one after the other (web style.css .melded). */
private val MELD_COLORS = listOf(androidx.compose.ui.graphics.Color(0xFF2E9E6B), androidx.compose.ui.graphics.Color(0xFFE08A1E))

/** The mark of a wild card, as in the web client (style.css .card.wild). Sizes are parts of the card's width. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWildStar() {
    val r = size.width * 0.1f
    val c = Offset(size.width * 0.96f - r, size.width * 0.035f + r)
    drawCircle(androidx.compose.ui.graphics.Color(0xFF5B3A00), r, c)
    drawCircle(androidx.compose.ui.graphics.Color(0xFFFFD766), r, c, style = Stroke(size.width * 0.01f))
    val star = androidx.compose.ui.graphics.Path()
    for (i in 0 until 10) {
        val a = -Math.PI / 2 + i * Math.PI / 5
        val k = r * if (i % 2 == 0) 0.68f else 0.28f
        val x = c.x + (kotlin.math.cos(a) * k).toFloat(); val y = c.y + (kotlin.math.sin(a) * k).toFloat()
        if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
    }
    star.close()
    drawPath(star, androidx.compose.ui.graphics.Color.White)
}

/** The sizes of the melds on the table (Ladder Rummy), or null in a game without melds there. */
private fun meldSizes(g: GameView?): List<Int>? =
    g?.takeIf { it.vars["layout"] != "blanks" }?.vars?.get("groups")?.split(",")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.isNotEmpty() }

/**
 * Games with melds (Ladder Rummy): a card from your hand dropped anywhere on a meld is added to it, wherever in a run
 * it belongs; dropped on the open table it lays your goal down. The cards selected with it go along. Null when the
 * drop is meant for something else (the discard pile, a game without melds). Mirrors meldDrop in main.ts.
 */
private fun meldDrop(id: Int, from: Slot, centre: Offset, s: GameState, slots: Map<Int, Slot>, a: TableAreas, me: String, selected: Set<Int>, g: GameView?): Action? {
    val hand = GameState.handId(me)
    if (g == null || from.zone != hand || g.vars["layout"] == "blanks") return null
    val adds = g.options.filter { it.selection && (it.action as? Action.Move)?.to == GameState.TABLE }
    val sizes = meldSizes(g).orEmpty()
    // Melds that stay in your hand (5-Star Rummy): cards selected together and dropped on the open table become one.
    val makes = id in selected && selected.size > 1 && g.options.any { it.selection && (it.action as? Action.Move)?.to == GameState.handId(me) }
    if (sizes.isEmpty() && adds.isEmpty() && !makes) return null
    if (a.discard.contains(centre)) return null
    val cards = if (id in selected) selected.filter { s.zoneOf(it)?.id == hand } else listOf(id)
    val rects = a.melds.ifEmpty { TableLayout.meldRects(s.zone(GameState.TABLE)?.cards.orEmpty().map { it.id }, slots, sizes, Design.tokens.layout.cardAspect) }
    val index = if (makes) null else TableLayout.meldAt(rects, centre, a.cardWidth * 0.5f) { i -> adds.any { (it.action as Action.Move).index == i && it.cards.containsAll(cards) } }
    val margin = a.cardWidth * 0.35f
    if (index == null && (TableLayout.near(centre, a.discard, margin) || TableLayout.near(centre, a.deck, margin) ||
            a.seats.any { (pid, r) -> pid != me && r.inflate(margin * 0.5f).contains(centre) })) return null
    return Action.Move(me, cards, GameState.TABLE, index)
}

private fun drop(id: Int, from: Slot, centre: Offset, s: GameState, slots: Map<Int, Slot>, a: TableAreas, me: String): Action? {
    if (a.grid != null) return freeDrop(id, from, centre, s, slots, a, me)
    val hand = GameState.handId(me)
    val margin = a.cardWidth * 0.35f
    // Onto one of a pack's zones (not another player's private one).
    a.extra.entries.firstOrNull { (zid, r) ->
        r.inflate(margin * 0.5f).contains(centre) && s.zone(zid)?.let { it.owner == null || it.owner == me || it.visibility != io.github.amruthwo.justcards.core.Visibility.OWNER } == true
    }?.let { (zid, _) ->
        val z = s.zone(zid)!!
        val others = z.cards.mapNotNull { c -> slots[c.id]?.takeIf { c.id != id } }
        val index = if (z.layout == io.github.amruthwo.justcards.core.ZoneLayout.STACK) null else TableLayout.indexAt(centre.x, others)
        if (zid == from.zone && (index == null || index == from.index)) return null
        return Action.Move(me, listOf(id), zid, index)
    }
    // Onto another player's seat: give it to them, face down. Only cards from your own hand or the table.
    if (from.zone == hand || from.zone == GameState.TABLE) {
        a.seats.entries.firstOrNull { (pid, r) -> pid != me && r.inflate(margin * 0.5f).contains(centre) }?.let { (pid, _) ->
            return Action.Move(me, listOf(id), GameState.handId(pid), up = false)
        }
    }
    val target = when {
        TableLayout.near(centre, a.discard, margin) -> GameState.DISCARD
        centre.y > a.hand.top + a.handWidth * 0.25f -> hand
        TableLayout.near(centre, a.deck, margin) -> GameState.DECK
        centre.y > a.table.top - margin || centre.y < a.hand.top -> GameState.TABLE
        else -> return null
    }
    val others = s.zone(target)?.cards?.mapNotNull { c -> slots[c.id]?.takeIf { c.id != id } }.orEmpty()
    val index = when (target) {
        hand, GameState.TABLE -> TableLayout.indexAt(centre.x, others)
        else -> null
    }
    if (target == from.zone && (index == null || index == from.index)) return null
    return Action.Move(me, listOf(id), target, index)
}

@Composable
private fun Label(text: String, r: Rect, color: androidx.compose.ui.graphics.Color) {
    Text(
        text, color = color.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium, maxLines = 1,
        modifier = Modifier.offset { IntOffset(r.left.roundToInt(), (r.bottom + 6.dp.toPx()).roundToInt()) },
    )
}


/** Whether [me] may put cards on or take them from [zone] in free play: not another player's area. */
private fun mayUse(zone: String, me: String) = io.github.amruthwo.justcards.core.FreePlay.areaOf(zone).let { it == null || it.first == me }

/** Whether a free-play cell is taken by a pile other than [except]. */
private fun cellTaken(s: GameState, cell: Pair<Int, Int>, except: String? = null) =
    s.zones.any { it.id != except && io.github.amruthwo.justcards.core.FreePlay.onGrid(it) && io.github.amruthwo.justcards.core.FreePlay.cellOf(it) == cell }

/**
 * Free play: a card dropped with its center at [centre] goes onto another player's seat (given face down), a pile or
 * a row of your area (in place, for a row or a column), the place for a new row, or an empty place on the grid,
 * where it starts a pile. Mirrors freeDrop() in web/src/main.ts.
 */
private fun freeDrop(id: Int, from: Slot, centre: Offset, s: GameState, slots: Map<Int, Slot>, a: TableAreas, me: String): Action? {
    val fp = io.github.amruthwo.justcards.core.FreePlay
    val aspect = Design.tokens.layout.cardAspect
    if (from.zone == GameState.handId(me) || s.zone(from.zone)?.kind == ZoneKind.TABLE) {
        a.seats.entries.firstOrNull { (pid, r) -> pid != me && r.contains(centre) }?.let { (pid, _) ->
            return Action.Move(me, listOf(id), GameState.handId(pid), up = false)
        }
    }
    a.newRow?.let { (rid, r) -> if (r.contains(centre)) return Action.Move(me, listOf(id), rid) }
    a.extra.entries.firstOrNull { (zid, r) -> r.inflate(a.cardWidth * 0.15f).contains(centre) && mayUse(zid, me) }?.let { (zid, _) ->
        val z = s.zone(zid) ?: return null
        val others = z.cards.mapNotNull { c -> slots[c.id]?.takeIf { c.id != id } }
        val index = when (fp.lookOf(z)) {
            fp.ROW -> TableLayout.indexAt(centre.x, others)
            fp.COLUMN -> others.count { it.y + it.width * aspect / 2 < centre.y }
            else -> null
        }
        if (zid == from.zone && (index == null || index == from.index)) return null
        return Action.Move(me, listOf(id), zid, index)
    }
    val cell = a.grid?.cellAt(centre) ?: return null
    if (cellTaken(s, cell)) return null
    return Action.Move(me, listOf(id), fp.spotId(cell.first, cell.second))
}

/**
 * Free play: where pile [zone], dragged by its handle [by] px, goes: into your hand, onto a new row of your area,
 * onto another pile or row, or to an empty place. Mirrors pileDrop() in web/src/main.ts.
 */
private fun pileDrop(zone: String, by: Offset, s: GameState, a: TableAreas, me: String): Action? {
    val fp = io.github.amruthwo.justcards.core.FreePlay
    val from = a.extra[zone] ?: return null
    val p = Offset(from.left + min(from.width, a.cardWidth) / 2, from.top + min(from.height, a.cardWidth * Design.tokens.layout.cardAspect) / 2) + by
    if (inHandArea(p, a)) return Action.Pile(me, zone, to = GameState.handId(me))
    a.newRow?.let { (rid, r) -> if (r.contains(p)) return Action.Pile(me, zone, to = rid) }
    a.extra.entries.firstOrNull { (zid, r) -> zid != zone && r.contains(p) && mayUse(zid, me) }?.let { return Action.Pile(me, zone, to = it.key) }
    val cell = a.grid?.cellAt(p) ?: return null
    if (cellTaken(s, cell)) return null
    return Action.Pile(me, zone, to = fp.spotId(cell.first, cell.second))
}

/** The pile menu: its look, how cards land on it, turning it over, shuffling it, taking it into your hand. */
@Composable
private fun PileMenu(z: io.github.amruthwo.justcards.core.Zone, area: Boolean, by: String, act: (Action) -> Unit) {
    val fp = io.github.amruthwo.justcards.core.FreePlay
    val look = fp.lookOf(z)
    val looks = if (area) listOf(fp.ROW to "Row", fp.STACK to "Stack") else listOf(fp.STACK to "Stack", fp.ROW to "Row", fp.COLUMN to "Column")
    val check: @Composable (Boolean) -> Unit = { on -> if (on) Text("✓") else Spacer(Modifier.width(12.dp)) }
    for ((key, label) in looks) androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, leadingIcon = { check(look == key) }, onClick = { if (look != key) act(Action.Pile(by, z.id, look = key)) })
    androidx.compose.material3.HorizontalDivider()
    val landsUp = z.vars["land"]?.let { it == "up" } ?: (z.kind == ZoneKind.TABLE || z.kind == ZoneKind.DISCARD)
    androidx.compose.material3.DropdownMenuItem(text = { Text("New cards face up") }, leadingIcon = { check(landsUp) }, onClick = { if (!landsUp) act(Action.Pile(by, z.id, up = true)) })
    androidx.compose.material3.DropdownMenuItem(text = { Text("New cards face down") }, leadingIcon = { check(!landsUp) }, onClick = { if (landsUp) act(Action.Pile(by, z.id, up = false)) })
    androidx.compose.material3.HorizontalDivider()
    if (z.cards.isNotEmpty()) androidx.compose.material3.DropdownMenuItem(text = { Text("Turn the pile over") }, leadingIcon = { Spacer(Modifier.width(12.dp)) }, onClick = { act(Action.Pile(by, z.id, turn = true)) })
    if (z.cards.size > 1) androidx.compose.material3.DropdownMenuItem(text = { Text("Shuffle") }, leadingIcon = { Spacer(Modifier.width(12.dp)) }, onClick = { act(Action.Shuffle(by, z.id)) })
    if (z.cards.isNotEmpty()) androidx.compose.material3.DropdownMenuItem(text = { Text("Take into your hand") }, leadingIcon = { Spacer(Modifier.width(12.dp)) }, onClick = { act(Action.Pile(by, z.id, to = GameState.handId(by))) })
}
