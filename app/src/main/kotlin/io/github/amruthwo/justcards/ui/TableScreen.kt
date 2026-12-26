// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import android.provider.Settings as SystemSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import io.github.amruthwo.justcards.Settings
import androidx.compose.ui.graphics.graphicsLayer
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.Freestyle
import io.github.amruthwo.justcards.core.Game
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.GameView
import io.github.amruthwo.justcards.core.Games
import io.github.amruthwo.justcards.core.Option
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import io.github.amruthwo.justcards.core.SortMode
import io.github.amruthwo.justcards.host.HostService
import io.github.amruthwo.justcards.host.Hosting
import io.github.amruthwo.justcards.play.GuestTable
import io.github.amruthwo.justcards.play.HostTable
import io.github.amruthwo.justcards.play.Link
import io.github.amruthwo.justcards.play.TableSource
import io.github.amruthwo.justcards.ui.cards.CardPainter
import io.github.amruthwo.justcards.ui.table.TableActions
import io.github.amruthwo.justcards.ui.table.TableView
import io.github.amruthwo.justcards.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A table seen from this device: the host's own game or a seat at someone else's ([TableSource] hides which).
 * [onLeave] goes back to the home screen.
 */
@Composable
fun TableScreen(source: TableSource, onLeave: () -> Unit) {
    val ctx = LocalContext.current
    val table by source.table.collectAsState()
    val online by source.online.collectAsState()
    val paused by source.paused.collectAsState()
    val link by source.link.collectAsState()
    val themeId by Settings.theme.collectAsState()
    val fourColors by Settings.fourColor.collectAsState()
    // A five-suit deck always shows its suits in five colors.
    val fourColor = fourColors || table.game?.vars?.get("suits") == "five"
    val running by Hosting.running.collectAsState()
    val guests by Hosting.server(ctx).guests.collectAsState()
    val hostName = table.state.players.firstOrNull { it.id == HostTable.HOST }?.name
    val theme = Design.theme(themeId)
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val backRef = table.game?.vars?.get("back")
    val largePrint by Settings.largePrint.collectAsState()
    val painter = remember(theme, fourColor, backRef, largePrint) { CardPainter(theme, fourColor, measurer, backRef, largePrint) }
    val reducedMotion = remember {
        SystemSettings.Global.getFloat(ctx.contentResolver, SystemSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val pops = remember { PopState() }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(emptySet<Int>()) }
    var showHost by remember { mutableStateOf(false) }
    var showDeal by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    // Holding the deck for five seconds: make this device the table, or take a seat again.
    var askTable by remember { mutableStateOf(false) }
    var showGames by remember { mutableStateOf(false) }
    // A new table starts with the games list, as in Play solo. Closing it leaves an empty table with one big button.
    val choosing = HostTable.choosing.collectAsState().value && source.isHost && table.game == null
    var stopping by remember { mutableStateOf(false) }
    // (Remembered across rotation, so a list that was closed stays closed.)
    var offered by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(choosing) { if (choosing && !offered && !stopping && Nav.startGame.value == null) showGames = true; offered = choosing }
    var showPlayers by remember { mutableStateOf(false) }
    // "restart" or "end" while the host is confirming one.
    var confirmEnd by remember { mutableStateOf<String?>(null) }
    var saveLayout by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf<String?>(null) }
    val hints by Settings.hints.collectAsState()
    val me = source.me
    val state = table.state
    val game: GameView? = table.game

    // Forget selected cards that have left the hand or table.
    // Free play: on the table means any pile or a row of your own area.
    fun onTableZone(z: io.github.amruthwo.justcards.core.Zone) = z.kind == io.github.amruthwo.justcards.core.ZoneKind.TABLE &&
        io.github.amruthwo.justcards.core.FreePlay.areaOf(z.id).let { it == null || it.first == me }
    // A pairs solitaire (the pyramid): one free card at a time, the stock's and the waste's top cards included.
    val pairs = io.github.amruthwo.justcards.core.Solitaire.of(state.game)?.takeIf { it.layout == "pyramid" }
    val live = if (pairs != null) selected.filter { pairs.canLift(state, it) }.toSet()
        else selected.filter { id -> state.zoneOf(id)?.let { it.id == GameState.handId(me) || onTableZone(it) } == true }.toSet()
    if (live != selected) selected = live

    // Back (the ‹ button or the phone's back gesture). A host that is hosting has to stop first: while hosting, the
    // app always returns to the table, so going home without stopping did nothing.
    var confirmStop by remember { mutableStateOf(false) }
    val onBack: () -> Unit = { if (!source.isHost) confirmLeave = true else if (running) confirmStop = true else onLeave() }
    androidx.activity.compose.BackHandler(onBack = onBack)
    fun act(a: Action) = source.act(a) { reason ->
        Feel.play(Feel.Sound.NOPE, 0.5f); Feel.buzz(Feel.Buzz.NOPE)
        pops.show(reason.message, PopKind.NOPE)
    }

    // Sounds and buzzes for what just happened, and a little shake of the table when it becomes your turn.
    val shakeX = remember { androidx.compose.animation.core.Animatable(0f) }
    val shakeOn by Settings.shake.collectAsState()
    // Remembered across rotation (which rebuilds this screen), so turning the phone replays no sounds.
    var lastSeq by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(-1L) }
    var prevTurn by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var prevOver by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var confetti by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var prevPhase by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(table) {
        val g = table.game
        val seq = table.state.seq
        // Only something that actually happened makes a sound: not opening the screen, not rotating it.
        if (lastSeq >= 0 && seq != lastSeq) {
            val last = table.last
            for (cue in Feel.cuesFor(last?.type, last?.count ?: 0, Design.tokens.motion.dealStaggerMs.toLong(), last?.by, last?.from, last?.to, me)) {
                if (cue.delay == 0L) Feel.play(cue.sound, cue.volume)
                else scope.launch { kotlinx.coroutines.delay(cue.delay); Feel.play(cue.sound, cue.volume) }
            }
            // Free play's Undo: everyone hears who took back what.
            if (last?.type == "undo") pops.show(undoText(table.state, last), PopKind.INFO)
            if (g != null) {
                // Your turn, in games with other people (in solitaire it is always your turn).
                if (g.turn == me && prevTurn != me && !g.over && state.players.size > 1) {
                    // A short click (or the doorbell, as chosen in settings), after the move's own sound, so it never
                    // sounds like more cards moving.
                    when (Settings.turnAlert.value) {
                        "doorbell" -> scope.launch { kotlinx.coroutines.delay(260); Feel.play(Feel.Sound.DOORBELL, 0.8f) }
                        "click" -> scope.launch { kotlinx.coroutines.delay(260); Feel.play(Feel.Sound.TURN, 0.6f) }
                    }
                    if (Settings.turnAlert.value != "none") Feel.buzz(Feel.Buzz.TURN)
                    if (shakeOn && !reducedMotion) for (x in listOf(10f, -8f, 6f, -4f, 2f, 0f)) shakeX.animateTo(x, androidx.compose.animation.core.tween(45))
                }
                if (g.over && !prevOver) {
                    val names = state.players.filter { it.id in g.winners }.map { it.name }
                    val mine = state.players.any { it.id == me }
                    when {
                        me in g.winners -> {
                            Feel.play(Feel.Sound.JINGLE); if (!reducedMotion) confetti++
                            pops.show(if (io.github.amruthwo.justcards.core.Solitaire.of(g.id) != null) "Solved!" else "You won!", PopKind.WIN)
                        }
                        names.isNotEmpty() -> {
                            if (mine) Feel.play(Feel.Sound.WOMP, 0.7f)
                            pops.show("${names.joinToString(" and ")} won this one", PopKind.INFO)
                        }
                        io.github.amruthwo.justcards.core.Solitaire.of(g.id) != null -> { if (mine) Feel.play(Feel.Sound.WOMP, 0.7f); pops.show(g.status, PopKind.NOPE) }
                    }
                }
                if (g.id == "blackjack" && g.vars["phase"] == "done" && prevPhase != "done") {
                    // Your own hand: a jingle and confetti for a win, a womp for a loss, chips for a push.
                    val out = me?.let { g.badges[it] }.orEmpty()
                    when {
                        "+" in out -> { Feel.play(Feel.Sound.JINGLE); if (!reducedMotion) confetti++ }
                        "−" in out -> Feel.play(Feel.Sound.WOMP, 0.7f)
                        else -> Feel.play(Feel.Sound.CHIPS)
                    }
                    pops.show(g.status, PopKind.CHIPS)
                }
            }
        }
        lastSeq = seq; prevTurn = g?.turn; prevOver = g?.over == true; prevPhase = g?.vars?.get("phase")
    }
    // Someone reminding this seat that it's their turn: the doorbell, a buzz and a word.
    androidx.compose.runtime.LaunchedEffect(source) {
        source.nudges.collect { from ->
            Feel.play(Feel.Sound.DOORBELL, 0.9f); Feel.buzz(Feel.Buzz.TURN)
            val who = source.table.value.state.players.firstOrNull { it.id == from }?.name ?: "Someone"
            pops.show("$who says it's your turn", PopKind.INFO)
        }
    }
    // Shake the phone to shuffle the deck at a free-play table.
    androidx.compose.runtime.DisposableEffect(shakeOn, table.game == null, choosing) {
        val d = if (shakeOn && table.game == null && !choosing) Feel.ShakeDetector(ctx) {
            source.act(Action.Shuffle(me, GameState.DECK))
            pops.show("Shuffled the deck", PopKind.INFO)
        }.also { it.start() } else null
        onDispose { d?.stop() }
    }
    val actions = object : TableActions {
        override fun act(a: Action) = act(a)
        override fun players() { showPlayers = true }
        override fun holdDeck() { Feel.buzz(Feel.Buzz.TURN); askTable = true }
        override fun toggle(id: Int) {
            val zone = state.zoneOf(id)?.id
            // Say What?: a tap on an answer turned over picks out its whole group (tap again to let go).
            if (zone != null && zone.startsWith("group:") && table.game?.vars?.get("layout") == "blanks") {
                val all = state.zone(zone)!!.cards.map { it.id }.toSet()
                selected = if (id in selected) emptySet() else all
                return
            }
            if (pairs != null) { selected = if (id in selected) selected - id else setOf(id); return }
            // Selection stays within one zone: picking a table card clears hand picks and the other way round.
            val same = selected.filter { state.zoneOf(it)?.id == zone }.toSet()
            selected = if (id in same) same - id else same + id
        }
    }
    val inHand = selected.filter { state.zoneOf(it)?.id == GameState.handId(me) }
    // Say What?: the answers picked out, read into the prompt, to read aloud (in place of the hint).
    val readOut = table.game?.takeIf { it.vars["layout"] == "blanks" }?.let { g ->
        selected.firstNotNullOfOrNull { state.zoneOf(it)?.id?.takeIf { z -> z.startsWith("group:") } }?.let { z -> g.vars["fill:${z.removePrefix("group:")}"] }
    }?.let { "\u201c$it\u201d" }
    val onTable = selected.filter { state.zoneOf(it)?.let(::onTableZone) == true }

    JustCardsTheme(theme) {
        val onTableText = ButtonDefaults.textButtonColors(contentColor = hex(theme.ui.onTable))
        // Buttons that change with what is selected. [m] is applied to each (full width in the side rail).
        // In a game: the moves the game offers right now, for what is selected. A move that isn't allowed is still
        // shown, grayed, and tapping it says why.
        val gameButtons: @Composable (Modifier, Boolean) -> Unit = { m, compact ->
            val g = game!!
            fun tap(o: Option) {
                if (o.enabled) { act(o.actionFor(selected)); selected = emptySet() }
                else { Feel.buzz(Feel.Buzz.NOPE); pops.show(o.reason ?: "Not now.", PopKind.NOPE) }
            }
            val shown = g.options.filter { it.matches(selected) }
            // Bets are poker chips, all in one row.
            val bets = shown.filter { it.action is Action.Choose && (it.action as Action.Choose).choice == "bet" }
            if (bets.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                for (o in bets) BetChip((o.action as Action.Choose).value!!.toInt(), o.enabled, o.primary) { tap(o) }
            }
            // Bids (Spades: Nil to 13) are small round buttons that wrap, so all fourteen fit without scrolling.
            // Old Maid's "pick" (which of a hand's hidden cards to draw) uses the same buttons.
            val bids = shown.filter { it.action is Action.Choose && (it.action as Action.Choose).choice.let { c -> c == "bid" || c == "pick" } }
            if (bids.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(m, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (o in bids) {
                    val pick = (o.action as Action.Choose).choice == "pick"
                    BidButton(o.label, o.enabled, o.primary, small = compact, description = if (pick) "Draw card ${o.label}" else null) { tap(o) }
                }
            }
            // Poker raises: the sizes on offer as small round buttons after "Raise to", and All in.
            val raises = shown.filter { it.action is Action.Choose && (it.action as Action.Choose).choice == "raise" }
            for (o in shown - bets.toSet() - bids.toSet() - raises.toSet()) JcButton(o.label, when { !o.enabled -> Look.OFF; o.primary -> Look.PRIMARY; else -> Look.TONAL }, m, compact) { tap(o) }
            if (raises.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(m, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(if (raises.first().label.startsWith("Bet")) "Bet" else "Raise to", color = hex(theme.ui.onTable), style = MaterialTheme.typography.labelLarge)
                for (o in raises) {
                    val allIn = o.label.startsWith("All in")
                    BidButton(if (allIn) "All in" else (o.action as Action.Choose).value!!, o.enabled, o.primary, small = compact, description = o.label) { tap(o) }
                }
            }
            if (selected.isNotEmpty()) JcButton("Clear", Look.QUIET, m, compact) { selected = emptySet() }
            else if ((state.handOf(me)?.cards?.size ?: 0) > 1 && g.id != "blackjack" && g.id != "holdem") Box(m) {
                JcButton("Sort", Look.QUIET, m, compact) { sortMenu = true }
                IconMenu(sortMenu, { sortMenu = false }, listOf(
                    MenuEntry("By suit", R.drawable.ic_sym_sort) { act(Action.Sort(me, GameState.handId(me), SortMode.SUIT)) },
                    MenuEntry("By rank", R.drawable.ic_sym_format_list_numbered) { act(Action.Sort(me, GameState.handId(me), SortMode.RANK)) },
                ))
            }
            if (source.isHost && (g.over || io.github.amruthwo.justcards.core.Solitaire.of(g.id) != null)) {
                JcButton(if (g.over) "Play again" else "New deal", if (g.over) Look.PRIMARY else Look.TONAL, m, compact) { HostTable.newTable(); selected = emptySet() }
            }
            if (source.isHost && g.over) JcButton("Other game", Look.TONAL, m, compact) { showGames = true }
        }
        val actionButtons: @Composable (Modifier, Boolean) -> Unit = { m, c ->
            if (game != null) gameButtons(m, c) else if (choosing) JcButton("Choose a game", Look.PRIMARY, m, c) { showGames = true } else when {
                inHand.isNotEmpty() -> {
                    JcButton("Play", Look.PRIMARY, m, c) { act(Action.Move(me, inHand, GameState.TABLE)); selected = emptySet() }
                    JcButton("Face down", Look.TONAL, m, c) { act(Action.Move(me, inHand, GameState.TABLE, up = false)); selected = emptySet() }
                    JcButton("Discard", Look.TONAL, m, c) { act(Action.Move(me, inHand, GameState.DISCARD)); selected = emptySet() }
                    JcButton("Clear", Look.QUIET, m, c) { selected = emptySet() }
                }
                onTable.isNotEmpty() -> {
                    JcButton("Take", Look.PRIMARY, m, c) { act(Action.Move(me, onTable, GameState.handId(me))); selected = emptySet() }
                    JcButton("Flip", Look.TONAL, m, c) { act(Action.Flip(me, onTable)); selected = emptySet() }
                    JcButton("Discard", Look.TONAL, m, c) { act(Action.Move(me, onTable, GameState.DISCARD)); selected = emptySet() }
                    JcButton("Clear", Look.QUIET, m, c) { selected = emptySet() }
                }
                else -> {
                    JcButton("Deal", Look.PRIMARY, m, c) { showDeal = true }
                    JcButton("Draw", Look.TONAL, m, c) { act(Action.Draw(me, GameState.DECK, GameState.handId(me))) }
                    JcButton("Shuffle", Look.TONAL, m, c) { act(Action.Shuffle(me, GameState.DECK)); pops.show("Shuffled the deck") }
                    // Less common moves (sorting, collecting) are in the table menu, at the toolbar's end.
                }
            }
        }
        val hostLabel = when {
            !source.isHost -> "Leave"
            running -> "Hosting · ${guests.values.count { it.connected }}"
            else -> "Invite"
        }
        val gameName = game?.name ?: if (choosing) "New table" else "Free play"
        val title = if (source.isHost) gameName else "${hostName ?: "Host"}'s table · $gameName"
        // One line saying what's happening, a beginner hint, and the rules.
        val statusLine: @Composable (Modifier) -> Unit = { m ->
            if (game != null) Column(m.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.animation.AnimatedContent(game.status, Modifier.weight(1f), transitionSpec = {
                        (androidx.compose.animation.slideInVertically(androidx.compose.animation.core.spring(0.7f, 500f)) { it / 2 } + androidx.compose.animation.fadeIn()) togetherWith
                            (androidx.compose.animation.slideOutVertically { -it / 2 } + androidx.compose.animation.fadeOut())
                    }, label = "status") { st ->
                        Text(suited(st, hex(theme.ui.onTable), hex(theme.table.base)), color = hex(theme.ui.onTable), style = MaterialTheme.typography.titleMedium)
                    }
                    RoundButton("?", "How to play", hex(theme.ui.onTable)) { showGuide = game.id }
                }
                (readOut ?: game.hint?.text?.takeIf { hints })?.let { HintBubble(it, Modifier.padding(top = 4.dp, bottom = 2.dp)) }
                game.vars["reading"]?.let { ReadingPanel(it, hex(theme.ui.onTable), Modifier.padding(top = 6.dp)) }
            } else if (choosing) Text("Pick a game to start. Friends can sit down in the meantime.", m.padding(horizontal = 16.dp), color = hex(theme.ui.onTable), style = MaterialTheme.typography.bodyMedium)
        }
        // The same, stacked, for the narrow side rail of a phone on its side. The hint goes below the moves there,
        // so a long one (or a row of bids) never pushes the buttons out of sight.
        val railStatus: @Composable () -> Unit = {
            if (game != null) Text(suited(game.status, hex(theme.ui.onTable), hex(theme.table.base)), color = hex(theme.ui.onTable), style = MaterialTheme.typography.titleSmall)
            game?.vars?.get("reading")?.let { ReadingPanel(it, hex(theme.ui.onTable), Modifier.padding(top = 4.dp)) }
        }
        val restartWord = if (io.github.amruthwo.justcards.core.Solitaire.of(game?.id) != null) "New deal" else "Start over"
        val onHostButton = { if (source.isHost) showHost = true else confirmLeave = true }
        val menuEntries = buildList {
            if (game == null && !choosing && state.players.any { it.id == me }) {
                add(MenuEntry("Undo", R.drawable.ic_sym_undo) { act(Action.Undo(me)) })
                add(MenuEntry("Score pad and counters", R.drawable.ic_sym_format_list_numbered) { showPlayers = true })
            }
            if (game == null && !choosing) {
                add(MenuEntry("Sort by suit", R.drawable.ic_sym_sort) { act(Action.Sort(me, GameState.handId(me), SortMode.SUIT)) })
                add(MenuEntry("Sort by rank", R.drawable.ic_sym_format_list_numbered) { act(Action.Sort(me, GameState.handId(me), SortMode.RANK)) })
                add(MenuEntry("Collect all cards and shuffle", R.drawable.ic_sym_shuffle) { act(Action.Gather(me)); act(Action.Shuffle(me, GameState.DECK)) })
            }
            if (source.isHost) add(MenuEntry("Games", R.drawable.ic_sym_playing_cards, newGroup = true) { showGames = true })
            else add(MenuEntry("Settings", R.drawable.ic_sym_settings, newGroup = true) { showSettings = true })
            if (source.isHost && game == null && !choosing) add(MenuEntry("Save this layout", R.drawable.ic_sym_bookmark_add) { saveLayout = true })
            if (source.isHost && !choosing) add(MenuEntry(restartWord, R.drawable.ic_sym_restart_alt) { confirmEnd = "restart" })
            if (source.isHost && !choosing) add(MenuEntry("End game", R.drawable.ic_sym_stop_circle) { confirmEnd = "end" })
            if (source.isHost) add(MenuEntry("Settings", R.drawable.ic_sym_settings) { showSettings = true })
            game?.let { g -> add(MenuEntry("How to play", R.drawable.ic_sym_help) { showGuide = g.id }) }
            if (state.players.size > 1) add(MenuEntry("Players", R.drawable.ic_sym_group) { showPlayers = true })
        }
        // Hold the magnifying glass and drag it over the cards to see them bigger.
        val lens = rememberLens()
        val lensOn by Settings.lens.collectAsState()
        val lensButton: (@Composable () -> Unit)? = if (!lensOn) null else {
            { LensButton(lens) { pops.show("Hold the magnifying glass and drag it over the cards", PopKind.INFO) } }
        }
        val tableView: @Composable (Modifier) -> Unit = { m ->
            TableView(
                state = state, last = table.last, me = me, selected = selected, theme = theme, painter = painter,
                reducedMotion = reducedMotion, connected = online, sharp = { lens.up },
                actions = actions, modifier = m.then(lens.source).graphicsLayer { translationX = shakeX.value * density }, game = game, hinted = if (hints) game?.hint?.cards?.toSet().orEmpty() else emptySet(), ccw = table.ccw,
            )
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalSuitColors provides fourColor) {
        BoxWithConstraints(Modifier.fillMaxSize().background(hex(theme.table.base))) {
            // A phone on its side: every bar moves into a column on the right, so the cards get the full height.
            val compact = maxWidth > maxHeight && maxHeight < 480.dp
            val roomy = maxWidth >= 600.dp
            // A big screen keeps the players panel open beside the table; the people button hides or shows it.
            // Smaller screens open it as a drawer from the same button (or by tapping a seat).
            val wide = !compact && maxWidth >= 900.dp && state.players.size > 1
            val side by Settings.playersSide.collectAsState()
            val playersButton: @Composable (Color) -> Unit = { tint ->
                androidx.compose.material3.IconButton(onClick = { if (wide) Settings.setPlayersSide(!side) else showPlayers = true }) {
                    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_sym_group), contentDescription = if (wide && side) "Hide players" else "Players", tint = tint)
                }
            }
            if (compact) {
                Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    tableView(Modifier.weight(1f).fillMaxHeight())
                    Column(
                        Modifier.width(212.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // One row of round buttons, so the moves sit right below without scrolling.
                        val onFelt = hex(theme.ui.onTable)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            RoundButton("‹", "Home", onFelt, onBack)
                            HostPill(hostLabel, onFelt, Modifier.weight(1f), onHostButton)
                            if (state.players.size > 1) playersButton(onFelt)
                        }
                        Text(gameName, style = MaterialTheme.typography.titleMedium, color = onFelt, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        railStatus()
                        // The same split toolbar as the dock, stacked: the moves, and the table menu attached below.
                        SplitToolbar(menuEntries, vertical = true, lead = lensButton, actions = state.players.any { it.id == me } || game == null) {
                            actionButtons(Modifier.fillMaxWidth(), true)
                        }
                        (readOut ?: game?.hint?.text?.takeIf { hints })?.let { HintBubble(it, compact = true) }
                    }
                }
            } else Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                // Games, Settings and the rest are in the menu at the end of the toolbar, so the title keeps its room.
                val onFelt = hex(theme.ui.onTable)
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundButton("‹", "Home", onFelt, onBack)
                    Spacer(Modifier.width(10.dp))
                    Text(title, style = MaterialTheme.typography.titleLarge, color = onFelt, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 24.sp),
                        modifier = Modifier.weight(1f))
                    if (roomy && source.isHost) TextButton(onClick = { showGames = true }, colors = onTableText) { Text("Games") }
                    if (roomy && source.isHost && !choosing) TextButton(onClick = { confirmEnd = "end" }, colors = onTableText) { Text("End game") }
                    if (state.players.size > 1) playersButton(onFelt)
                    Spacer(Modifier.width(6.dp))
                    HostPill(hostLabel, onFelt, onClick = onHostButton)
                }
                statusLine(Modifier.fillMaxWidth())
                if (wide && side) Row(Modifier.weight(1f).fillMaxWidth()) {
                    tableView(Modifier.weight(1f).fillMaxHeight())
                    Surface(
                        Modifier.width(300.dp).fillMaxHeight().padding(end = 12.dp, bottom = 12.dp),
                        shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f),
                    ) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                            Text("Players", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(10.dp))
                            PlayersList(state, game, me, online, onNudge = { to ->
                                source.nudge(to)
                                pops.show("Nudged ${state.players.firstOrNull { it.id == to }?.name ?: "them"}", PopKind.INFO)
                            }, onAct = { a -> act(a) })
                        }
                    }
                } else tableView(Modifier.weight(1f).fillMaxWidth())
                // The moves float in a rounded tray over the bottom of the felt (a crowded row wraps, never scrolls), split
                // like a split button: the game's moves, then an arrow that opens the table menu.
                SplitToolbar(menuEntries, Modifier.align(Alignment.CenterHorizontally).padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                    lead = lensButton, actions = state.players.any { it.id == me } || game == null) {
                    actionButtons(Modifier, false)
                }
            }
            // What stops play right now, if anything: shown over the table.
            val handover by io.github.amruthwo.justcards.play.Handover.status.collectAsState()
            val seatedHere = state.players.any { it.id == me }
            val place = table.waiting.indexOfFirst { it.id == me }
            val banner = when {
                handover != null -> handover
                link is Link.Connecting -> "Reconnecting to ${hostName ?: "the host"}…"
                paused -> if (source.isHost) "Paused. Players can't move cards until you resume." else "Paused by ${hostName ?: "the host"}"
                else -> null
            }
            // At the bottom, clear of the seats: watching, and who is waiting for a seat.
            val watching = when {
                seatedHere -> null
                source.isHost -> "Table screen: you're not playing"
                place >= 0 -> "You're watching · ${place + 1}${when (place + 1) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }} in line for the next game"
                else -> "You're watching"
            }
            val queueLine = listOfNotNull(watching, table.waiting.takeIf { it.isNotEmpty() }?.let { w -> "Waiting: ${w.joinToString { it.name }}" }).joinToString("  ·  ")
            if (queueLine.isNotEmpty()) Text(
                queueLine, color = hex(theme.ui.onTable).copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = if (seatedHere) 100.dp else 12.dp),
            )
            if (banner != null) Surface(
                Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 52.dp),
                shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 8.dp,
            ) {
                Row(Modifier.padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    MorphBadge(if (paused) "‖" else "♠", MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary, 30.dp,
                        androidx.compose.material3.MaterialShapes.Cookie4Sided, androidx.compose.material3.MaterialShapes.Cookie9Sided)
                    Spacer(Modifier.width(10.dp))
                    Text(banner, style = MaterialTheme.typography.labelLarge)
                    if (paused && source.isHost) TextButton(onClick = { HostTable.setPaused(false) }) { Text("Resume") }
                }
            }
            if (source is GuestTable) {
                val hostAt by source.hostAddress.collectAsState()
                var newer by remember(hostAt) { mutableStateOf<io.github.amruthwo.justcards.core.AppBuild?>(null) }
                var dismissed by remember(hostAt) { mutableStateOf(false) }
                androidx.compose.runtime.LaunchedEffect(hostAt) { newer = io.github.amruthwo.justcards.update.Updater.checkPeer(ctx, hostAt, source.port) }
                newer?.takeIf { !dismissed }?.let { b ->
                    Surface(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 96.dp, start = 16.dp, end = 16.dp),
                        shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp, shadowElevation = 6.dp) {
                        Box(Modifier.padding(14.dp)) {
                            io.github.amruthwo.justcards.update.PeerUpdate(hostName ?: "The host", b.versionName,
                                io.github.amruthwo.justcards.update.Updater.peerApkUrl(hostAt, source.port)) { dismissed = true }
                        }
                    }
                }
            }
            // Pop-ups drop in near the top, over the seats, so they never hide your hand.
            Confetti(confetti)
            PlayersPanel(showPlayers, state, game, me, online, onNudge = { to ->
                source.nudge(to)
                pops.show("Nudged ${state.players.firstOrNull { it.id == to }?.name ?: "them"}", PopKind.INFO)
            }, onAct = { a -> act(a) }) { showPlayers = false }
            PopHost(pops, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = if (compact) 8.dp else 60.dp))
            Lens(lens, hex(theme.table.base), hex(theme.ui.onTable))
            if (showHost) HostPage(onDismiss = { showHost = false }, stop = { HostService.stop(ctx) })
        }
        }

        if (showDeal) DealDialog(state, onDismiss = { showDeal = false }) { n ->
            showDeal = false
            act(Action.Deal(me, GameState.DECK, state.players.map { GameState.handId(it.id) }, n))
        }
        confirmEnd?.let { what ->
            val name = game?.name ?: "free play"
            JcDialog(
                onDismissRequest = { confirmEnd = null },
                title = { Text(if (what == "end") "End $name?" else "$restartWord?") },
                text = {
                    val layout = if (game == null) Settings.chosenLayout() else null
                    Text(if (what == "end") "Everyone's cards go back, and you pick what to play next."
                        else if (layout != null) "Shuffle a fresh deck and set out \u201c${layout.name}\u201d again. Everyone's cards go back."
                        else "Shuffle a fresh deck and start $name again from the beginning. Everyone's cards go back.")
                },
                confirmButton = {
                    Button(onClick = {
                        if (what == "end") HostTable.clearTable() else HostTable.newTable()
                        confirmEnd = null; selected = emptySet()
                    }) { Text(if (what == "end") "End game" else restartWord) }
                },
                dismissButton = { TextButton(onClick = { confirmEnd = null }) { Text("Keep playing") } },
            )
        }
        if (saveLayout) SaveLayoutDialog(state, onDismiss = { saveLayout = false }) { name ->
            val l = io.github.amruthwo.justcards.core.Layouts.capture(state, java.util.UUID.randomUUID().toString(), name)
            Settings.addLayout(l)
            saveLayout = false
            pops.show("Saved \u201c${l.name}\u201d. Pick it under Free play in Games.", PopKind.INFO)
        }
        if (showSettings) SettingsDialog(source, onDismiss = { showSettings = false }, onNewTable = { HostTable.newTable(); showSettings = false })
        // Play, from a game in the store.
        val startGame by Nav.startGame.collectAsState()
        androidx.compose.runtime.LaunchedEffect(startGame) {
            startGame?.let { id -> Nav.startGame.value = null; if (source.isHost) { selected = emptySet(); showGames = false; HostTable.pick(Games.byId(id)) } }
        }
        if (showGames) GamePicker(HostTable.candidates(), onDismiss = { showGames = false }, guide = { showGuide = it.id }) { g ->
            showGames = false
            selected = emptySet()
            HostTable.pick(g)
        }
        showGuide?.let { id -> GuideDialog(id) { showGuide = null } }
        if (confirmStop) JcDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("End the game and stop hosting?") },
            text = { Text(if (guests.values.any { it.connected }) "Everyone at the table is disconnected, and the table closes." else "The table closes and nobody else can join.") },
            confirmButton = {
                Button(onClick = {
                    confirmStop = false; selected = emptySet(); stopping = true
                    HostTable.clearTable()
                    HostService.stop(ctx)
                    // Home only once the service has stopped: while it still runs, the app sends a host back to its table.
                    scope.launch {
                        kotlinx.coroutines.withTimeoutOrNull(3000) { Hosting.running.first { !it } }
                        onLeave()
                    }
                }) { Text("Stop hosting") }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Keep hosting") } },
        )
        if (askTable) {
            val now = isTable(source)
            JcDialog(
                onDismissRequest = { askTable = false },
                title = { Text(if (now) "Take a seat again?" else "Use this device as the table?") },
                text = {
                    Text(if (now) "This device shows your hand again and plays." + (if (source.isHost) " Takes effect at the next game." else "")
                        else "It gives up its seat and shows everyone round the edge, with the cards in play in the middle. " +
                            "You can change this in Settings." + (if (source.isHost) " Takes effect at the next game." else ""))
                },
                confirmButton = { Button(onClick = { askTable = false; setTable(source, !now) }) { Text(if (now) "Take a seat" else "Use as the table") } },
                dismissButton = { TextButton(onClick = { askTable = false }) { Text("Cancel") } },
            )
        }
        if (confirmLeave) JcDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave the table?") },
            text = { Text("Your cards stay at your seat for a while in case you come back.") },
            confirmButton = { Button(onClick = { confirmLeave = false; (source as? GuestTable)?.leave(); onLeave() }) { Text("Leave") } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Stay") } },
        )
        (link as? Link.Closed)?.takeIf { it.code != "left" }?.let { closed ->
            JcDialog(
                onDismissRequest = {},
                title = { Text(when (closed.code) { "replaced" -> "Open somewhere else"; "removed" -> "Removed from the table"; "closed" -> "Table closed"; else -> "Can't join" }) },
                text = { Text(closed.message) },
                confirmButton = {
                    if (closed.code == "removed" || closed.code == "replaced" || closed.code == "closed") Button(onClick = { (source as? GuestTable)?.rejoin() }) {
                        Text(when (closed.code) { "replaced" -> "Take it back"; "closed" -> "Join again"; else -> "Ask to rejoin" })
                    }
                },
                dismissButton = { TextButton(onClick = { (source as? GuestTable)?.leave(); onLeave() }) { Text("Leave") } },
            )
        }
    }
}

@Composable
private fun DealDialog(state: GameState, onDismiss: () -> Unit, deal: (Int) -> Unit) {
    val deck = state.zone(GameState.DECK)?.cards?.size ?: 0
    val players = state.players.size.coerceAtLeast(1)
    var n by remember { mutableIntStateOf(minOf(7, deck / players).coerceAtLeast(1)) }
    JcDialog(
        onDismissRequest = onDismiss,
        title = { Text("Deal to everyone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$players ${if (players == 1) "player" else "players"}, $deck cards in the deck.")
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (k in listOf(1, 2, 3, 5, 7, 8, 10, 13)) {
                        FilterChip(selected = n == k, onClick = { n = k }, enabled = k * players <= deck, label = { Text("$k") })
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { deal(n) }, enabled = n * players <= deck) { Text("Deal $n each") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Whether this device is the shared table: the host not playing, or a guest that joined as the table. */
private fun isTable(source: TableSource) = if (source.isHost) !Settings.hostPlays.value else Settings.tableMode.value

/** Makes this device the table, or gives it a seat again. A guest connects again with the new hello. */
private fun setTable(source: TableSource, on: Boolean) {
    if (source.isHost) Settings.setHostPlays(!on)
    else { Settings.setTableMode(on); (source as? GuestTable)?.reconnect() }
}

@Composable
private fun SettingsDialog(source: TableSource, onDismiss: () -> Unit, onNewTable: () -> Unit) {
    val themeId by Settings.theme.collectAsState()
    val fourColor by Settings.fourColor.collectAsState()
    val name by Settings.name.collectAsState()
    val emoji by Settings.emoji.collectAsState()
    val color by Settings.color.collectAsState()
    val paused by HostTable.paused.collectAsState()
    val away by Settings.awayMinutes.collectAsState()
    var confirmNew by remember { mutableStateOf(false) }
    var editProfile by remember { mutableStateOf(false) }
    fun profileChanged() {
        if (source.isHost) HostTable.updateHost()
        else source.act(Action.Rename(source.me, source.me, Settings.name.value.ifBlank { "Guest" }, Settings.emoji.value, Settings.color.value))
    }
    if (editProfile) { ProfileDialog { editProfile = false; profileChanged() }; return }
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    // Wide but short (a phone on its side): two columns side by side in a wider dialog.
    val twoCol = cfg.screenWidthDp >= 600 && cfg.screenHeightDp < 600
    JcDialog(
        onDismissRequest = onDismiss,
        wide = twoCol,
        title = { Text("Settings") },
        text = {
            androidx.compose.foundation.layout.FlowRow(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(20.dp), maxItemsInEachRow = if (twoCol) 2 else 1) {
            Column(Modifier.fillMaxWidth(if (twoCol) 0.47f else 1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(emoji, color, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(name.ifBlank { "No name yet" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { editProfile = true }) { Text("Edit") }
                }
                if (!twoCol) {
                    ThemePicker(themeId)
                }
                val hints by Settings.hints.collectAsState()
                val sound by Settings.sound.collectAsState()
                val haptics by Settings.haptics.collectAsState()
                val shake by Settings.shake.collectAsState()
                // Everything you switch on or off, as toggle buttons that wrap: no long list of switches to scroll.
                Text("Options", style = MaterialTheme.typography.labelLarge)
                Toggles(listOf(
                    Triple("Sound", sound, Settings::setSound), Triple("Vibration", haptics, Settings::setHaptics), Triple("Shake", shake, Settings::setShake),
                    Triple("Hints", hints, Settings::setHints), Triple("Four-color suits", fourColor, Settings::setFourColor),
                    Triple("Large print", Settings.largePrint.collectAsState().value, Settings::setLargePrint),
                    Triple("Magnifying glass", Settings.lens.collectAsState().value, Settings::setLens),
                    // Also on the My packs page: packs rated for adults (games and the decks to mix in) stay hidden until this is on.
                    Triple("Adult packs", Settings.adultPacks.collectAsState().value, Settings::setAdultPacks),
                    // This device as the table: no seat, everyone round the edge (also: hold the deck 5 seconds).
                    Triple("Use as the table", (if (source.isHost) !Settings.hostPlays.collectAsState().value else Settings.tableMode.collectAsState().value)) { on: Boolean -> setTable(source, on) },
                ))
                val alert by Settings.turnAlert.collectAsState()
                Text("When it's your turn", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((key, label) in listOf("click" to "Click", "doorbell" to "Doorbell", "buzz" to "Buzz only", "none" to "Nothing")) {
                        FilterChip(alert == key, {
                            Settings.setTurnAlert(key)
                            // Let them hear it.
                            when (key) { "doorbell" -> Feel.play(Feel.Sound.DOORBELL, 0.8f); "click" -> Feel.play(Feel.Sound.TURN, 0.6f) }
                            if (key != "none") Feel.buzz(Feel.Buzz.TURN)
                        }, label = { Text(label) })
                    }
                }
            }
            Column(Modifier.fillMaxWidth(if (twoCol) 0.47f else 1f).padding(top = if (twoCol) 0.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (twoCol) {
                    ThemePicker(themeId)
                }
                Text("Shake shuffles in free play and wiggles the table on your turn. Hints suggest a move and outline its cards. Four colors: clubs green, diamonds blue. Magnifying glass: hold the glass at the top and drag it over the cards to see them bigger. Adult packs shows games and decks rated for adults.",
                    style = MaterialTheme.typography.bodySmall)
                if (source.isHost) {
                    HorizontalDivider()
                    TextButton(onClick = { Nav.welcome.value = true; onDismiss() }) { Text("Welcome tour") }
                }
                if (!source.isHost) TextButton(onClick = { Nav.welcome.value = true; onDismiss() }) { Text("Welcome tour") }
                io.github.amruthwo.justcards.update.GitHubUpdates()
                HorizontalDivider()
                Text(
                    "Court card art: Vectorized Playing Cards 1.3 by Chris Aguilar, LGPL-3.0-or-later. The stars' figures are changed from his.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/** The host picks what to play. Everyone seated takes part; a game with fewer seats seats the first players. */
@Composable
private fun GamePicker(seated: Int, onDismiss: () -> Unit, guide: (Game) -> Unit, start: (Game) -> Unit) {
    val current = HostTable.game
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    // Wide but short (a phone on its side), or simply wide (a tablet): a wider dialog with the games in two columns.
    val twoCol = (cfg.screenWidthDp >= 600 && cfg.screenHeightDp < 600) || cfg.screenWidthDp >= 700
    // Search, a filter for games everyone here can play, and the order: by group, by name, or by players.
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var sort by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Settings.gameSort.value) }
    var fits by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    fun bots(g: Game) = io.github.amruthwo.justcards.core.Bots.needed(g, seated, Settings.tableSize(g))
    fun everyonePlays(g: Game) = (seated >= g.players.first || bots(g) > 0) && seated <= g.players.last
    val adult by Settings.adultPacks.collectAsState()
    val packs by io.github.amruthwo.justcards.packs.PackStore.packs.collectAsState()
    val added by Settings.added.collectAsState()
    val found = remember(query, fits, adult, packs, seated, added) {
        io.github.amruthwo.justcards.core.Store.listed(Games.search(query), added).filter { !fits || everyonePlays(it) }
            .filter { g -> adult || (g as? io.github.amruthwo.justcards.core.pack.CustomGame)?.pack?.manifest?.audience != "adults" }
    }
    val sections: List<Pair<String?, List<Game>>> = when (sort) {
        "name" -> listOf(null to found.sortedBy { it.name })
        "players" -> listOf(null to found.sortedWith(compareBy<Game>({ it.players.first }, { it.players.last }, { it.name })))
        else -> Games.groups.map { gr -> gr to found.filter { it.group == gr } }.filter { it.second.isNotEmpty() }
    }
    JcDialog(
        onDismissRequest = onDismiss,
        wide = twoCol,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (twoCol) "Choose a game · $seated at the table" else "Choose a game", Modifier.weight(1f))
                // The way to more games and decks: House of Cards, the free store (built-in games and card packs).
                androidx.compose.material3.FilledTonalButton(
                    onClick = { onDismiss(); Nav.store.value = true },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 16.dp),
                ) {
                    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(io.github.amruthwo.justcards.R.drawable.ic_sym_storefront), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Get more")
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              // On a phone on its side, search and the chips share a row so the list keeps the height.
              androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.OutlinedTextField(
                    query, { query = it }, if (twoCol) Modifier.weight(1f).widthIn(min = 220.dp) else Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Search games") },
                    leadingIcon = { Text("⌕", style = MaterialTheme.typography.titleLarge) },
                    trailingIcon = if (query.isEmpty()) null else ({ androidx.compose.material3.IconButton(onClick = { query = "" }, Modifier.semantics { contentDescription = "Clear search" }) { Text("✕") } }),
                    shape = MaterialTheme.shapes.extraLarge,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                )
                Row(if (twoCol) Modifier else Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(fits, { fits = !fits }, label = { Text(if (seated == 1) "Just me" else "All $seated of us") })
                    androidx.compose.material3.VerticalDivider(Modifier.height(24.dp))
                    for ((key, label) in listOf("group" to "Groups", "name" to "A–Z", "players" to "Players")) {
                        FilterChip(sort == key, { sort = key; Settings.setGameSort(key) }, label = { Text(label) })
                    }
                }
              }
                if (!twoCol) Text("$seated at the table.", style = MaterialTheme.typography.bodySmall)
                androidx.compose.foundation.layout.FlowRow(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = if (twoCol) 2 else 1,
                ) {
                    if (found.isEmpty()) Text(if (query.isNotBlank()) "No games match \u201c${query.trim()}\u201d." else "No games fit everyone here. Turn off the filter to see them all.",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
                    for ((head, games) in sections) {
                        head?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) }
                        for (g in games) GameRow(g, g === current, seated, twoCol, Modifier.weight(1f), { guide(g) }, { start(g) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/**
 * Every choice for game [g] in one dialog, opened by the options button in its row: how many play (with computer
 * players), a fill-in-the-blank game's points to win and decks, free play's deck and layout. All remembered per game.
 */
@Composable
private fun GameOptionsDialog(g: Game, seated: Int, onDismiss: () -> Unit) {
    JcDialog(
        onDismissRequest = onDismiss,
        title = { Text("${g.name} options") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val sizes = io.github.amruthwo.justcards.core.Bots.sizes(g, seated)
                if (sizes.count() > 1) {
                    var size by remember { mutableStateOf(Settings.tableSize(g).coerceIn(sizes.first, sizes.last)) }
                    Text("How many play", style = MaterialTheme.typography.labelLarge)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (n in sizes) FilterChip(n == maxOf(seated, size), { size = n; Settings.setTableSize(g, n) }, label = { Text("$n") })
                    }
                    val cpu = maxOf(seated, size) - seated
                    Text(if (cpu > 0) "$seated at the table and $cpu computer ${if (cpu == 1) "player" else "players"}." else "Just the people at the table.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (g is io.github.amruthwo.justcards.core.BlanksGame) {
                    var goal by remember { mutableStateOf(Settings.blanksGoal(g)) }
                    Text("Points to win", style = MaterialTheme.typography.labelLarge)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (n in io.github.amruthwo.justcards.core.Blanks.goals)
                            FilterChip(n == goal, { goal = n; Settings.setBlanksGoal(g, n) }, label = { Text(if (n == 0) "Keep playing" else "$n") })
                    }
                    if (g.parts.mix) {
                        Text("Decks to mix in", style = MaterialTheme.typography.labelLarge)
                        val choices = blanksDeckChoices(g)
                        if (choices.isEmpty()) Text("${g.name}'s own cards only. Get more decks in House of Cards (Get more), then tick them here." +
                            if (!Settings.adultPacks.collectAsState().value) " Decks rated for adults show once Adult packs is on in Settings." else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else BlanksDeckList(g, choices)
                    }
                }
                if (g === Freestyle) {
                    val deck by Settings.freeDeck.collectAsState()
                    Text("Deck", style = MaterialTheme.typography.labelLarge)
                    for (d in remember { io.github.amruthwo.justcards.core.FreePlay.choices() }) Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { Settings.setFreeDeck(d.id) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(d.id == deck, null)
                        Column { Text(d.name, style = MaterialTheme.typography.titleSmall); Text(d.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    FreeLayoutChoice()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/** The text decks [g] can mix in: installed text decks from other packs, adult ones only when allowed. */
@Composable
private fun blanksDeckChoices(g: io.github.amruthwo.justcards.core.BlanksGame): List<io.github.amruthwo.justcards.core.pack.TextDeckChoice> {
    val adult by Settings.adultPacks.collectAsState()
    val packs by io.github.amruthwo.justcards.packs.PackStore.packs.collectAsState()
    return remember(g.id, packs, adult) {
        val own = io.github.amruthwo.justcards.core.pack.Packs.get(g.id.removePrefix("pack:"))?.id
        io.github.amruthwo.justcards.core.pack.Packs.textDecks().filter { it.key.substringBefore("/") != own && (adult || !it.adults) }
    }
}

/** Checkboxes for the decks [choices] to mix into [g], saved as they change. */
@Composable
private fun BlanksDeckList(g: io.github.amruthwo.justcards.core.BlanksGame, choices: List<io.github.amruthwo.justcards.core.pack.TextDeckChoice>) {
    var mix by remember(g.id) { mutableStateOf(Settings.blanksMix(g)) }
    Column {
        for (c in choices) Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable {
                mix = if (c.key in mix) mix - c.key else mix + c.key; Settings.setBlanksMix(g, mix)
            }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Checkbox(c.key in mix, null)
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.titleSmall)
                Text(listOfNotNull(c.pack.takeIf { it != c.name }, "${c.prompts} prompts", "${c.answers} answers", "Adults".takeIf { c.adults }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * A fill-in-the-blank game's choices in the game list, remembered for each game: "Play to 7 points ▾" and, when the
 * game lets the host mix decks, "Decks: Say What? + 2 more ▾", which lists every installed text deck to tick.
 */
@Composable
private fun BlanksChoices(g: io.github.amruthwo.justcards.core.BlanksGame, ver: Int) {
    Box {
        var goal by remember(g.id, ver) { mutableStateOf(Settings.blanksGoal(g)) }
        var goalMenu by remember { mutableStateOf(false) }
        fun said(n: Int) = if (n == 0) "Keep playing" else "Play to $n points"
        Text("${said(goal)} ▾", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { goalMenu = true }.semantics { contentDescription = "${said(goal)}. Change it"; role = Role.Button })
        androidx.compose.material3.DropdownMenu(goalMenu, { goalMenu = false }) {
            for (n in io.github.amruthwo.justcards.core.Blanks.goals) androidx.compose.material3.DropdownMenuItem(
                text = { Text(if (n == 0) "Keep playing (no winner)" else "$n points") },
                onClick = { goal = n; Settings.setBlanksGoal(g, n); goalMenu = false },
                trailingIcon = if (n == goal) ({ Text("✓") }) else null,
            )
        }
    }
    if (!g.parts.mix) return
    val choices = blanksDeckChoices(g)
    if (choices.isEmpty()) return
    var closed by remember { mutableStateOf(0) }
    val mix = remember(g.id, ver, closed) { Settings.blanksMix(g) }
    var open by remember { mutableStateOf(false) }
    val on = choices.filter { it.key in mix }
    val line = "Decks: ${g.name}" + when (on.size) { 0 -> " only"; 1 -> " + ${on[0].name}"; else -> " + ${on.size} more" }
    Text("$line ▾", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 2,
        modifier = Modifier.clickable { open = true }.semantics { contentDescription = "$line. Change the decks"; role = Role.Button })
    if (open) GameOptionsDialog(g, 0) { open = false; closed++ }
}

/** One compact row in the game list: name, who plays, how-to-play, Play. */
@Composable
private fun GameRow(g: Game, current: Boolean, seated: Int, twoCol: Boolean, modifier: Modifier, guide: () -> Unit, start: () -> Unit) {
    val r = g.players
    val count = if (r.first == r.last) (if (r.first == 1) "Solo" else "${r.first} players") else "${r.first}–${r.last} players"
    // Games with computer players: the host picks how many sit at the table (remembered for each game).
    val sizes = io.github.amruthwo.justcards.core.Bots.sizes(g, seated)
    var size by remember(g.id) { mutableStateOf(Settings.tableSize(g)) }
    var sizeMenu by remember { mutableStateOf(false) }
    // The options button (beside ? and Play): every choice for this game in one place. [ver] refreshes the lines below
    // the name after it closes.
    var options by remember { mutableStateOf(false) }
    var ver by remember { mutableStateOf(0) }
    val hasOptions = sizes.count() > 1 || g is io.github.amruthwo.justcards.core.BlanksGame || g === Freestyle
    val bots = io.github.amruthwo.justcards.core.Bots.needed(g, seated, size)
    val seats = maxOf(seated, size.coerceIn(g.fillTo, g.players.last))
    val note = when {
        bots > 0 -> "$seats players: you and $bots computer ${if (bots == 1) "player" else "players"}".let { if (seated > 1) it.replace("you and", "$seated of you and") else it }
        seated < r.first -> "Needs ${r.first - seated} more ${if (r.first - seated == 1) "player" else "players"}."
        seated > r.last && r.last == 1 -> "Only you play; the others watch."
        seated > r.last -> "The first ${r.last} play; the others watch."
        else -> null
    }
    Surface(modifier, shape = MaterialTheme.shapes.large, color = if (current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = if (twoCol) 2.dp else 8.dp, bottom = if (twoCol) 2.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(g.name, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = MaterialTheme.typography.titleMedium.fontSize))
                if (sizes.count() > 1) Box {
                    // A tappable note: "4 players: you and 3 computer players ▾" opens the choice of table sizes.
                    Text("${note ?: count} ▾", style = MaterialTheme.typography.bodySmall, maxLines = 2, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { sizeMenu = true }.semantics { contentDescription = "${note ?: count}. Change how many play"; role = Role.Button })
                    androidx.compose.material3.DropdownMenu(sizeMenu, { sizeMenu = false }) {
                        for (n in sizes) {
                            val cpu = n - seated
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("$n players" + if (cpu > 0) " (${if (cpu == 1) "1 computer" else "$cpu computers"})" else "") },
                                onClick = { size = n; Settings.setTableSize(g, n); sizeMenu = false },
                                trailingIcon = if (n == seats) ({ Text("✓") }) else null,
                            )
                        }
                    }
                } else if (g is io.github.amruthwo.justcards.core.BlanksGame) Column {
                    Text(note ?: count, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                        color = if (note != null && seated < r.first) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    BlanksChoices(g, ver)
                } else if (g === Freestyle) Column {
                    FreeLayoutChoice()
                    // Free play: which deck, remembered. "Deck: Standard, 52 cards ▾" opens the list. Choosing a layout picks
                    // the deck it was saved with; another deck can still be chosen, and the layout is dealt from that.
                    Box {
                    val deck by Settings.freeDeck.collectAsState()
                    var deckMenu by remember { mutableStateOf(false) }
                    val choices = remember { io.github.amruthwo.justcards.core.FreePlay.choices() }
                    val now = choices.firstOrNull { it.id == deck } ?: choices.first()
                    Text("Deck: ${now.name}, ${now.detail} ▾", style = MaterialTheme.typography.bodySmall, maxLines = 2, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { deckMenu = true }.semantics { contentDescription = "Deck: ${now.name}, ${now.detail}. Change the deck"; role = Role.Button })
                    androidx.compose.material3.DropdownMenu(deckMenu, { deckMenu = false }) {
                        for (d in choices) androidx.compose.material3.DropdownMenuItem(
                            text = { Column { Text(d.name); Text(d.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                            onClick = { Settings.setFreeDeck(d.id); deckMenu = false },
                            trailingIcon = if (d.id == now.id) ({ Text("✓") }) else null,
                        )
                    }
                    }
                } else Text(note ?: count, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    color = if (note != null && seated < r.first && bots == 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (g !== Freestyle) RoundButton("?", "How to play ${g.name}", MaterialTheme.colorScheme.onSurface) { guide() }
            if (hasOptions) androidx.compose.material3.FilledTonalIconButton(
                onClick = { options = true }, shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
                modifier = Modifier.semantics { contentDescription = "Options for ${g.name}" },
                colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f), contentColor = MaterialTheme.colorScheme.onSurface),
            ) { androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(io.github.amruthwo.justcards.R.drawable.ic_sym_tune), null) }
            Spacer(Modifier.width(4.dp))
            Button(onClick = start, enabled = seated >= r.first || bots > 0, shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)) { Text(if (current) "Restart" else "Play", maxLines = 1) }
        }
    }
    if (options) GameOptionsDialog(g, seated) { options = false; ver++; size = Settings.tableSize(g) }
}

/**
 * A game's rules, in short sections. A guest at a table playing a pack game it doesn't have asks the host for the
 * guide (GET /games), as the browser does.
 */
@Composable
fun GuideDialog(id: String, onDismiss: () -> Unit) {
    val local = Games.byId(id)
    val remote by androidx.compose.runtime.produceState<io.github.amruthwo.justcards.core.GameGuide?>(null, id) {
        if (local.id == id) return@produceState
        val base = io.github.amruthwo.justcards.ui.cards.PackArt.remote?.invoke() ?: return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val c = java.net.URI("$base/games").toURL().openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 4000; c.readTimeout = 8000
                val text = c.inputStream.use { it.readBytes().decodeToString() }
                io.github.amruthwo.justcards.core.Wire.json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(io.github.amruthwo.justcards.core.GameGuide.serializer()), text,
                ).firstOrNull { it.id == id }
            }.getOrNull()
        }
    }
    val name = remote?.name ?: local.name
    val sections = remote?.guide ?: local.guide
    JcDialog(
        onDismissRequest = onDismiss,
        title = { Text("How to play $name") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (sec in sections) {
                    Text(sec.title, style = MaterialTheme.typography.titleSmall)
                    if (sec.markdown) MarkdownText(sec.text) else Text(sec.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } },
    )
}

private data class Quad(val a: String, val b: String, val c: Boolean, val d: (Boolean) -> Unit)

/** One entry in a table menu: a label with an icon (a Material Symbol in res/drawable). */
class MenuEntry(val label: String, @androidx.annotation.DrawableRes val icon: Int, val newGroup: Boolean = false, val onClick: () -> Unit)

/** A menu of [entries] with an icon beside each label, under whatever [anchor] draws. */
@Composable
fun IconMenu(open: Boolean, onDismiss: () -> Unit, entries: List<MenuEntry>) {
    DropdownMenu(open, onDismissRequest = onDismiss, shape = MaterialTheme.shapes.large) {
        for ((i, e) in entries.withIndex()) {
          if (e.newGroup && i > 0) androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp))
          DropdownMenuItem(
            text = { Text(e.label) },
            leadingIcon = { androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(e.icon), contentDescription = null) },
            onClick = { onDismiss(); e.onClick() },
          )
        }
    }
}

/** Invite, Hosting · n or Leave, at the top of the table: a tonal pill on the felt, like the round buttons. */
@Composable
fun HostPill(label: String, onFelt: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.compose.material3.FilledTonalButton(
        onClick = onClick, modifier = modifier.heightIn(min = 40.dp), shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = onFelt.copy(alpha = 0.16f), contentColor = onFelt),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp),
    ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge) }
}

/**
 * The moves toolbar, split (Material 3 Expressive floating toolbar with its floating action button): the game's own
 * moves in the toolbar, and attached at its end the button that opens the table menu ([entries]). The arrow points
 * the way the menu opens, up, and turns over while it's open. [vertical] is for the side rail of a phone on its
 * side: the moves stack, with the button beside them so the rail keeps its height for the hint. Without [actions]
 * (watching, or the host's table screen) only the button shows. [lead]: a round button before the moves (the magnifying
 * glass); in the side rail it stands on the menu button, so the moves keep their width.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SplitToolbar(entries: List<MenuEntry>, modifier: Modifier = Modifier, vertical: Boolean = false, actions: Boolean = true, lead: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    val colors = androidx.compose.material3.FloatingToolbarDefaults.standardFloatingToolbarColors()
    var open by remember { mutableStateOf(false) }
    val springy = Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
    val toolbar: @Composable (Modifier, @Composable () -> Unit) -> Unit = { m, inside ->
        androidx.compose.material3.Surface(
            // A pill for one row of moves (36dp corners on a ~68dp toolbar); two rows (Switcheroo's colors, bids) or the
            // rail's stack become a rounded rectangle instead of a stretched oval, which fully round corners would make.
            m, shape = if (vertical) MaterialTheme.shapes.extraLarge else RoundedCornerShape(36.dp),
            color = colors.toolbarContainerColor, contentColor = colors.toolbarContentColor, shadowElevation = 6.dp,
        ) { inside() }
    }
    val menuButton: @Composable () -> Unit = {
        Box {
            val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 0f else 180f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "arrow")
            androidx.compose.material3.FloatingToolbarDefaults.StandardFloatingActionButton(
                onClick = { open = !open },
                // Its own size (56dp): left to itself it fills the space it's given, and the toolbar beside it gets none.
                modifier = Modifier.size(56.dp).semantics { contentDescription = if (open) "Close the table menu" else "Table menu" },
                containerColor = colors.fabContainerColor, contentColor = colors.fabContentColor,
            ) {
                // The icon is a down arrow: turned over it points up, the way the menu opens.
                androidx.compose.material3.Icon(
                    androidx.compose.ui.res.painterResource(R.drawable.ic_sym_keyboard_arrow_down), contentDescription = null,
                    modifier = Modifier.size(28.dp).graphicsLayer { rotationZ = turn },
                )
            }
            IconMenu(open, { open = false }, entries)
        }
    }
    if (vertical) Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        if (actions) toolbar(Modifier.weight(1f)) {
            Column(springy.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
        } else Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { lead?.invoke(); menuButton() }
    } else Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        lead?.invoke()
        if (actions) toolbar(Modifier.weight(1f, fill = false)) {
            androidx.compose.foundation.layout.FlowRow(
                springy.padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) { content() }
        }
        menuButton()
    }
}

/** A small round tonal button with one symbol on it ("‹", "?", "⋮"); [label] is what screen readers say. */
@Composable
fun RoundButton(symbol: String, label: String, onFelt: Color, onClick: () -> Unit) {
    androidx.compose.material3.FilledTonalIconButton(
        onClick = onClick, shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
        modifier = Modifier.semantics { contentDescription = label },
        colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(containerColor = onFelt.copy(alpha = 0.16f), contentColor = onFelt),
    ) { Text(symbol, style = MaterialTheme.typography.titleLarge) }
}

/** On/off settings as a wrapping group of toggle buttons that change shape when switched (Material 3 Expressive). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Toggles(items: List<Triple<String, Boolean, (Boolean) -> Unit>>) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((label, on, set) in items) androidx.compose.material3.ToggleButton(
            checked = on, onCheckedChange = { set(it) },
        ) { Text((if (on) "✓ " else "") + label, maxLines = 1) }
    }
}

/**
 * The themes as swatches: each shows its felt with a little card back on it. The chosen one morphs from a
 * rounded square into a scalloped cookie and grows, with a spring.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ThemePicker(themeId: String) {
    val current = Design.theme(themeId)
    Text("Theme · ${current.name}", style = MaterialTheme.typography.labelLarge)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (t in Design.tokens.themes) {
            val on = t.id == themeId
            val morph = remember { androidx.graphics.shapes.Morph(androidx.compose.material3.MaterialShapes.Square, androidx.compose.material3.MaterialShapes.Cookie9Sided) }
            val p by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "swatch")
            Box(
                Modifier.size(46.dp).graphicsLayer { scaleX = 0.9f + 0.1f * p; scaleY = scaleX }
                    .clip(MorphShape(morph, p, p * 20f))
                    .background(hex(t.table.base))
                    .clickable { Settings.setTheme(t.id) }
                    .semantics { contentDescription = "${t.name} theme" + if (on) ", chosen" else "" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(16.dp, 22.dp).background(hex(t.card.back), RoundedCornerShape(3.dp))
                    .border(1.5.dp, hex(t.card.backPattern), RoundedCornerShape(3.dp)))
            }
        }
    }
}

/** A round button with a short label (a bid): tonal, or filled when it's the suggested one. */
@Composable
fun BidButton(label: String, enabled: Boolean, suggested: Boolean, small: Boolean = false, description: String? = null, onClick: () -> Unit) {
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 380
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.FilledTonalButton(
        onClick = onClick, enabled = enabled, shapes = androidx.compose.material3.ButtonDefaults.shapes(),
        modifier = (if (small) 40.dp else if (narrow) 44.dp else 48.dp).let { d -> Modifier.height(d).widthIn(min = d) }
            .semantics { contentDescription = description ?: if (label == "Nil") "Bid nil" else "Bid $label" },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = if (label.length > 3) 12.dp else 0.dp),
        colors = if (suggested) androidx.compose.material3.ButtonDefaults.buttonColors() else androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(containerColor = cs.secondaryContainer),
    ) { Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge, fontSize = if (label.length > 2) 13.sp else 16.sp) }
}

/** A tarot reading's lines (vars.reading), one card a paragraph, scrolling if long. */
@Composable
private fun ReadingPanel(text: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = color.copy(alpha = 0.10f)) {
        Column(Modifier.heightIn(max = 180.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
            text.split("\n").forEach { line ->
                val head = line.substringBefore(". ", "")
                if (head.isNotEmpty() && ": " in head) {
                    Text(head + ".", color = color, style = MaterialTheme.typography.titleSmall)
                    Text(line.substringAfter(". "), color = color.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 6.dp))
                } else Text(line, color = color.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Names the table's layout before saving it: what it keeps, and a name (the same name replaces the older one). */
@Composable
private fun SaveLayoutDialog(state: GameState, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val preview = remember(state) { io.github.amruthwo.justcards.core.Layouts.capture(state, "", "") }
    val taken = Settings.layouts.collectAsState().value
    var name by remember { mutableStateOf("Layout ${taken.size + 1}") }
    val clash = taken.any { it.name.equals(name.trim(), ignoreCase = true) }
    JcDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save this layout") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Keeps the deck, the cards dealt to each player and the piles on the table, with their looks. Next time it deals a fresh shuffle the same way.",
                    style = MaterialTheme.typography.bodyMedium)
                Text(io.github.amruthwo.justcards.core.Layouts.describe(preview), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                androidx.compose.material3.OutlinedTextField(name, { name = it.take(io.github.amruthwo.justcards.core.Layouts.NAME_MAX) }, singleLine = true,
                    label = { Text("Name") }, modifier = Modifier.fillMaxWidth(),
                    supportingText = if (clash) ({ Text("Replaces the layout with this name.") }) else null)
            }
        },
        confirmButton = { Button(onClick = { onSave(name) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Under Free play in Choose a game: "Layout: None ▾", a list of the layouts saved on this phone, each with a delete button. */
@Composable
private fun FreeLayoutChoice() {
    val layouts by Settings.layouts.collectAsState()
    val chosen by Settings.freeLayout.collectAsState()
    if (layouts.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<io.github.amruthwo.justcards.core.SavedLayout?>(null) }
    val now = layouts.firstOrNull { it.id == chosen }
    Box {
        Text("Layout: ${now?.name ?: "None"} ▾", style = MaterialTheme.typography.bodySmall, maxLines = 2, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { open = true }.semantics { contentDescription = "Layout: ${now?.name ?: "none"}. Change the layout"; role = Role.Button })
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Column { Text("None"); Text("An empty table", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                onClick = { Settings.setFreeLayout(null); open = false },
                trailingIcon = if (now == null) ({ Text("✓") }) else null,
            )
            for (l in layouts) androidx.compose.material3.DropdownMenuItem(
                text = { Column { Text((if (l.id == now?.id) "✓ " else "") + l.name); Text(io.github.amruthwo.justcards.core.Layouts.describe(l), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                onClick = { Settings.setFreeLayout(l.id); Settings.setFreeDeck(l.deck); open = false },
                trailingIcon = {
                    androidx.compose.material3.IconButton(onClick = { open = false; deleting = l }) {
                        androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_sym_delete), contentDescription = "Delete ${l.name}")
                    }
                },
            )
        }
    }
    deleting?.let { l ->
        JcDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \u201c${l.name}\u201d?") },
            text = { Text("It's only on this phone, so it can't be brought back.") },
            confirmButton = { Button(onClick = { Settings.deleteLayout(l.id); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep it") } },
        )
    }
}
