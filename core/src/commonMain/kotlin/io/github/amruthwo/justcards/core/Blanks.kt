// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.name
import io.github.amruthwo.justcards.core.pack.StringListSerializer
import kotlinx.serialization.Serializable

/**
 * The parts of the fill-in-the-blank template, `blanks@1` (docs/jcdx-format.md section 13.8). [prompts] and [answers]
 * name the pack's text decks to use; with [mix] the host may add text decks from other installed packs.
 */
@Serializable
data class BlanksParts(
    @Serializable(with = StringListSerializer::class) val prompts: List<String> = emptyList(),
    @Serializable(with = StringListSerializer::class) val answers: List<String> = emptyList(),
    /** Whether the host may mix in text decks from other packs (deck packs: community decks, expansions). */
    val mix: Boolean = false,
    /** Answer cards in each hand, 5 to 12. */
    val hand: Int = 10,
    /** Points to win; 0 keeps playing until the host stops. */
    val goal: Int = 7,
    /** Who judges: "rotate" (each player in turn). */
    val judge: String = "rotate",
    /** Whole-hand swaps each player may make in a game, 0 to 3. */
    val swap: Int = 1,
)

object Blanks {
    const val TEMPLATE = "blanks@1"
    const val FEATURE = "rules:blanks@1"
    /** The goals the host can choose (0 = keep playing). */
    val goals = listOf(5, 7, 10, 0)

    fun parts(o: kotlinx.serialization.json.JsonObject?): BlanksParts =
        io.github.amruthwo.justcards.core.pack.PackReader.json.decodeFromJsonElement(BlanksParts.serializer(), o ?: kotlinx.serialization.json.JsonObject(emptyMap()))

    /** The problems with [p], as sentences, or none. [decks] are the text decks the pack has, by id, with their size. */
    fun problems(p: BlanksParts, decks: Map<String, Int>): List<String> = buildList {
        if (p.hand !in 5..12) add("parts: hand must be 5 to 12.")
        if (p.goal !in 0..50) add("parts: goal must be 0 (keep playing) to 50.")
        if (p.judge != "rotate") add("parts: judge must be \"rotate\" in $TEMPLATE.")
        if (p.swap !in 0..3) add("parts: swap must be 0 to 3.")
        for ((what, list) in listOf("prompts" to p.prompts, "answers" to p.answers)) {
            if (list.isEmpty() || list.size > 8) add("parts: $what must name 1 to 8 text decks.")
            for (d in list) if (d !in decks) add("parts: $what names \"$d\", which isn't a text deck in the pack.")
        }
    }

    /** How to play, after a pack's own rule sheet: the template's sections. [hand] is the hand size. */
    fun guide(hand: Int = 10) = listOf(
        GuideSection("A round", "One player is the judge. They read the prompt card in the middle out loud. Everyone else picks an answer card from their hand that fills the blank best, or funniest, and plays it face down."),
        GuideSection("Pick 2", "Some prompts have two blanks. Play two answers, in the order they fill the blanks."),
        GuideSection("Judging", "When the answers are in, the judge turns them over. They come up in a shuffled order without names. Tap one to see it read into the prompt, read it out, and pick the one you like best. Whoever played it wins the round and a point."),
        GuideSection("Next round", "Hands fill back up to $hand and the next player round the table judges. The host chooses the points to win (or keeps playing) in Choose a game."),
        GuideSection("Waiting for someone", "Once two answers are in, the judge can go on without the rest. Anyone who hadn't finished keeps their cards."),
        GuideSection("Swap your hand", "You can trade your whole hand for new cards (how often depends on the game). Do it before you play."),
    )
}

/**
 * A fill-in-the-blank party game on the `blanks@1` template (Say What? is a pack in the gallery). A judge turns up a
 * prompt with blanks; everyone else plays answer cards from their hand face down to fill them. The judge turns the
 * answers over (in a shuffled order, without names), reads them out, and picks the best; its player wins a point.
 * Hands fill back up and the next player judges. First to the goal wins.
 *
 * Zones: "deck" (answers), "prompts", "prompt" (the prompt in play), "discard" (used cards of both kinds), hands,
 * "played:<id>" (a player's answers, face down; only they see them), "group:<n>" (answers turned over, 1 up).
 * vars: "layout" = "blanks", "phase" = "play" | "judge" | "scored", "judge", "goal", "round", "groups" = how many are
 * turned over, "fill:<n>" = the prompt read with group n's answers, "won" = the group picked, "who:<n>" = whose group n
 * was (only once picked: until then it is kept in "_who:<n>", which [view] leaves out), "last" = what the round
 * came to, "swaps:<id>" = swaps used.
 */
open class BlanksGame(
    override val id: String,
    override val name: String,
    override val blurb: String,
    override val guide: List<GuideSection>,
    val parts: BlanksParts,
    override val players: IntRange = 3..12,
    override val group: String = Games.FAMILY,
    /** The cards to play with: prompts (text and pick) and answers. */
    private val cards: () -> TextCards.TextList,
) : Game {
    override val scoreLabel = "points"

    companion object {
        const val PROMPTS = "prompts"
        const val PROMPT = "prompt"
        const val PHASE = "phase"
        const val JUDGE = "judge"
        const val GOAL = "goal"
        const val PLAY = "play"
        const val JUDGING = "judge"
        const val SCORED = "scored"
        fun played(p: String) = "played:$p"
        fun group(n: Int) = "group:$n"
        private const val SECRET = "_"
    }

    // ---- Setting up ----

    override fun setup(seed: Long, players: List<Player>): GameState = setup(seed, players, null)

    /** As [setup], with [extra] cards mixed in (text decks from other packs the host chose). */
    fun setup(seed: Long, players: List<Player>, extra: TextCards.TextList?): GameState {
        val rng = SeededRandom(seed)
        val own = cards()
        val list = if (extra == null) own else TextCards.TextList(own.prompts + extra.prompts, own.answers + extra.answers)
        var id = 0
        val answers = list.answers.map { TextCards.answer(id++, it) }
        val prompts = list.prompts.map { (t, p) -> TextCards.prompt(id++, t, p) }
        val all = (answers + prompts).associateBy { it.id }
        val aOrder = answers.shuffledWith(rng).map { Placed(it.id, false) }
        val pOrder = prompts.shuffledWith(rng).map { Placed(it.id, false) }
        val zones = buildList {
            add(Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = aOrder))
            add(Zone(PROMPTS, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = pOrder))
            add(Zone(PROMPT, ZoneKind.TABLE, Visibility.PUBLIC, ZoneLayout.STACK))
            add(Zone(GameState.DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK))
            for (p in players) add(Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id))
            for (p in players) add(playedZone(p.id))
        }
        var s = GameState(0, seed, rng.state, all, zones, players, game = id(), scores = players.associate { it.id to 0 },
            vars = mapOf("layout" to "blanks", PHASE to PLAY, GOAL to parts.goal.toString(), "round" to "1"))
        players.firstOrNull()?.let { s = s.withVar(JUDGE, it.id) }
        s = refillHands(s)
        return turnUpPrompt(s)
    }

    private fun id() = id

    private fun playedZone(p: String) = Zone(played(p), ZoneKind.TABLE, Visibility.OWNER, ZoneLayout.SPREAD, owner = p, vars = mapOf("land" to "down"))

    /** The host's choice of points to win (0 = keep playing), before anyone has scored. */
    fun withGoal(s: GameState, goal: Int): GameState = s.withVar(GOAL, goal.coerceIn(0, 50).toString())

    // ---- Reading the state ----

    fun phase(s: GameState) = s.vars[PHASE] ?: PLAY
    fun judge(s: GameState) = s.vars[JUDGE]
    fun goal(s: GameState) = s.vars[GOAL]?.toIntOrNull() ?: parts.goal
    fun prompt(s: GameState): Card? = s.top(PROMPT)
    /** How many answers the prompt in play takes. */
    fun picks(s: GameState): Int = prompt(s)?.let { TextCards.picks(it) } ?: 1
    fun playedBy(s: GameState, p: String): List<Int> = s.zone(played(p))?.cards?.map { it.id }.orEmpty()
    /** Everyone who answers this round: all but the judge. */
    fun answerers(s: GameState): List<String> = s.players.map { it.id }.filter { it != judge(s) }
    fun complete(s: GameState, p: String) = playedBy(s, p).size >= picks(s)
    fun groups(s: GameState): Int = s.vars["groups"]?.toIntOrNull() ?: 0
    fun groupCards(s: GameState, n: Int): List<Int> = s.zone(group(n))?.cards?.map { it.id }.orEmpty()
    private fun swapsUsed(s: GameState, p: String) = s.vars["swaps:$p"]?.toIntOrNull() ?: 0
    fun swapsLeft(s: GameState, p: String) = (parts.swap - swapsUsed(s, p)).coerceAtLeast(0)

    // ---- Rules ----

    override fun check(state: GameState, action: Action): Reason? {
        if (GameRules.alwaysAllowed(state, action)) return null
        if (state.over) return GameRules.gameOver
        if (state.players.none { it.id == action.by }) return GameRules.notInThisGame
        val me = action.by
        return when (action) {
            is Action.Move -> {
                val hand = GameState.handId(me)
                when {
                    phase(state) != PLAY -> Reason("not_now", "The answers are in for this round.")
                    action.to == hand && action.cards.all { state.zoneOf(it)?.id == played(me) } -> null // taking answers back
                    me == judge(state) -> Reason("judge", "You're the judge this round: you pick, you don't play.")
                    action.to != played(me) -> Reason("play_here", "Play your answers into the middle.")
                    action.cards.any { state.zoneOf(it)?.id != hand } -> Reason("not_yours", "Play answers from your hand.")
                    playedBy(state, me).size + action.cards.size > picks(state) ->
                        Reason("too_many", if (picks(state) == 1) "This prompt takes one answer." else "This prompt takes ${picks(state)} answers.")
                    else -> null
                }
            }
            is Action.Choose -> when (action.choice) {
                "go", "show" -> when {
                    me != judge(state) -> Reason("judge_only", "Only the judge turns the answers over.")
                    phase(state) != PLAY -> Reason("not_now", "The answers are already turned over.")
                    answerers(state).count { complete(state, it) } < minOf(2, answerers(state).size).coerceAtLeast(1) -> Reason("wait", "Wait for at least two answers.")
                    else -> null
                }
                "winner" -> when {
                    me != judge(state) -> Reason("judge_only", "Only the judge picks.")
                    phase(state) != JUDGING -> Reason("not_now", "There's nothing to pick yet.")
                    action.value?.toIntOrNull()?.let { it in 1..groups(state) } != true -> Reason("no_group", "Pick one of the answers.")
                    else -> null
                }
                "next" -> if (phase(state) != SCORED) Reason("not_now", "The round isn't over yet.") else null
                "swap" -> when {
                    phase(state) != PLAY -> Reason("not_now", "Swap your hand while answers are being played.")
                    playedBy(state, me).isNotEmpty() -> Reason("played", "Take your answers back first.")
                    swapsLeft(state, me) <= 0 -> Reason("no_swaps", if (parts.swap == 0) "This game has no hand swaps." else "You've used your hand swap.")
                    else -> null
                }
                else -> GameRules.notInThisGame
            }
            else -> GameRules.notInThisGame
        }
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary> = when (action.choice) {
        "go", "show" -> reveal(state, action.by)
        "winner" -> pick(state, action.by, action.value!!.toInt())
        "next" -> nextRound(state, action.by)
        else -> swap(state, action.by)
    }

    /** The judge turns the answers over: each complete set to a numbered group, in a shuffled order. */
    private fun reveal(state: GameState, by: String): Pair<GameState, Summary> {
        var s = state
        val rng = SeededRandom(s.rng)
        val ready = answerers(s).filter { complete(s, it) }
        // Anyone not finished keeps their cards: half-played answers go back to their hand.
        for (p in answerers(s) - ready.toSet()) s = backToHand(s, p)
        val order = ready.shuffledWith(rng)
        val shown = mutableListOf<Int>()
        val words = prompt(s)?.text.orEmpty()
        for ((i, p) in order.withIndex()) {
            val n = i + 1
            val ids = playedBy(s, p)
            shown += ids
            s = s.withZone(s.zone(played(p))!!.copy(cards = emptyList()))
            s = s.copy(zones = s.zones + Zone(group(n), ZoneKind.TABLE, Visibility.PUBLIC, ZoneLayout.SPREAD, cards = ids.map { Placed(it, true) }))
            s = s.withVar("${SECRET}who:$n", p).withVar("fill:$n", TextCards.fill(words, ids.map { s.card(it).text.orEmpty() }))
        }
        s = s.copy(rng = rng.state, turn = judge(s)).withVar("groups", order.size.toString()).withVar(PHASE, JUDGING)
        return s to Summary("reveal", by, cards = shown)
    }

    private fun backToHand(s: GameState, p: String): GameState {
        val z = s.zone(played(p)) ?: return s
        val hand = s.handOf(p) ?: return s.withZone(z.copy(cards = emptyList()))
        return s.withZone(z.copy(cards = emptyList())).withZone(hand.copy(cards = hand.cards + z.cards.map { it.copy(up = false) }))
    }

    private fun pick(state: GameState, by: String, n: Int): Pair<GameState, Summary> {
        var s = state
        val winner = s.vars["${SECRET}who:$n"]
        // Every group's player can now be told.
        for (i in 1..groups(s)) s.vars["${SECRET}who:$i"]?.let { s = s.withVar("who:$i", it).withVar("${SECRET}who:$i", null) }
        val sentence = s.vars["fill:$n"].orEmpty()
        val present = winner != null && s.players.any { it.id == winner }
        if (present) s = s.copy(scores = s.scores + (winner to (s.scores[winner] ?: 0) + 1))
        val last = if (present) "${name(s, winner)} wins the round: \u201c$sentence\u201d" else "The answer picked belonged to someone who left: \u201c$sentence\u201d"
        s = s.withVar("won", n.toString()).withVar("last", last).withVar(PHASE, SCORED).copy(turn = null)
        val g = goal(s)
        if (present && g > 0 && (s.scores[winner] ?: 0) >= g) s = s.copy(over = true, winners = listOf(winner))
        return s to Summary("winner", by, to = group(n), cards = groupCards(s, n))
    }

    private fun nextRound(state: GameState, by: String): Pair<GameState, Summary> {
        var s = state
        val discard = s.zone(GameState.DISCARD)!!
        val used = (1..groups(s)).flatMap { groupCards(s, it) } + s.zone(PROMPT)!!.cards.map { it.id }
        s = s.copy(zones = s.zones.filterNot { it.id.startsWith("group:") })
            .withZone(s.zone(PROMPT)!!.copy(cards = emptyList()))
            .withZone(discard.copy(cards = discard.cards + used.map { Placed(it, false) }))
        s = s.copy(vars = s.vars.filterKeys { !(it.startsWith("who:") || it.startsWith("fill:") || it.startsWith(SECRET)) } - "won" - "groups" - "last")
        s = s.withVar(JUDGE, s.nextPlayer(judge(s))).withVar(PHASE, PLAY)
            .withVar("round", ((s.vars["round"]?.toIntOrNull() ?: 1) + 1).toString())
        s = turnUpPrompt(refillHands(s))
        return s.copy(turn = null) to Summary("next", by)
    }

    private fun swap(state: GameState, p: String): Pair<GameState, Summary> {
        var s = state
        val hand = s.handOf(p)!!
        val discard = s.zone(GameState.DISCARD)!!
        s = s.withZone(hand.copy(cards = emptyList())).withZone(discard.copy(cards = discard.cards + hand.cards.map { it.copy(up = false) }))
        s = refillHands(s).withVar("swaps:$p", (swapsUsed(state, p) + 1).toString())
        return s to Summary("swap", p, hand.id, hand.id, count = hand.cards.size)
    }

    // ---- Dealing ----

    /** Fills every hand up to [BlanksParts.hand], shuffling used answers back in when the deck runs out. */
    private fun refillHands(state: GameState): GameState {
        var s = state
        for (p in s.players) {
            val have = (s.handOf(p.id)?.cards?.size ?: continue) + playedBy(s, p.id).size
            repeat(parts.hand - have) { s = drawAnswer(s, p.id) ?: return s }
        }
        return s
    }

    private fun drawAnswer(state: GameState, p: String): GameState? {
        var s = state
        if (s.zone(GameState.DECK)!!.cards.isEmpty()) s = reshuffle(s, GameState.DECK, TextCards.ANSWER)
        val deck = s.zone(GameState.DECK)!!
        val top = deck.cards.lastOrNull() ?: return null
        val hand = s.handOf(p)!!
        return s.withZone(deck.copy(cards = deck.cards.dropLast(1))).withZone(hand.copy(cards = hand.cards + top.copy(up = false)))
    }

    /** Puts the used cards of [face]'s kind back into [into], shuffled. */
    private fun reshuffle(s: GameState, into: String, face: String): GameState {
        val discard = s.zone(GameState.DISCARD)!!
        val (back, keep) = discard.cards.partition { s.card(it.id).face == face }
        if (back.isEmpty()) return s
        val rng = SeededRandom(s.rng)
        val z = s.zone(into)!!
        return s.withZone(discard.copy(cards = keep)).withZone(z.copy(cards = back.map { it.copy(up = false) }.shuffledWith(rng) + z.cards)).copy(rng = rng.state)
    }

    private fun turnUpPrompt(state: GameState): GameState {
        var s = state
        if (s.zone(PROMPTS)!!.cards.isEmpty()) s = reshuffle(s, PROMPTS, TextCards.PROMPT)
        val pile = s.zone(PROMPTS)!!
        val top = pile.cards.lastOrNull() ?: return s
        return s.withZone(pile.copy(cards = pile.cards.dropLast(1))).withZone(s.zone(PROMPT)!!.copy(cards = listOf(top.copy(up = true))))
    }

    // ---- People coming and going ----

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        var s = state
        when (action) {
            // Answers lie face down until the judge turns them over, whatever the move asked for.
            is Action.Move -> s.zone(action.to)?.takeIf { it.id.startsWith("played:") }?.let { z -> s = s.withZone(z.copy(cards = z.cards.map { it.copy(up = false) })) }
            is Action.Join -> {
                if (s.zone(played(action.player.id)) == null) s = s.copy(zones = s.zones + playedZone(action.player.id))
                s = s.copy(scores = s.scores + (action.player.id to (s.scores[action.player.id] ?: 0)))
                if (s.judge(this) == null) s = s.withVar(JUDGE, action.player.id)
                s = refillHands(s)
            }
            is Action.Leave -> {
                val gone = action.player
                s.zone(played(gone))?.let { z ->
                    val d = s.zone(GameState.DISCARD)!!
                    s = s.copy(zones = s.zones.filterNot { it.id == z.id }).withZone(d.copy(cards = d.cards + z.cards.map { it.copy(up = false) }))
                }
                s = s.copy(scores = s.scores - gone)
                if (judge(s) == gone || s.players.none { it.id == judge(s) }) {
                    val next = s.players.firstOrNull()?.id
                    s = s.withVar(JUDGE, next)
                    if (next != null) s = backToHand(s, next)
                    if (phase(s) == JUDGING) s = s.copy(turn = next)
                }
                if (s.players.size < 2 && !s.over) {
                    val best = s.scores.values.maxOrNull() ?: 0
                    s = s.copy(over = true, turn = null, winners = s.scores.filterValues { it == best && best > 0 }.keys.toList())
                }
            }
            else -> {}
        }
        return s
    }

    private fun GameState.judge(g: BlanksGame) = g.judge(this)?.takeIf { j -> players.any { it.id == j } }

    // ---- What each player sees and can do ----

    /** Hides whose answers are whose ("_who:<n>") until the judge has picked. */
    override fun view(state: GameState, viewer: String?): GameView {
        val v = super.view(state, viewer)
        return v.copy(vars = v.vars.filterKeys { !it.startsWith(SECRET) })
    }

    override fun options(state: GameState, player: String): List<Option> {
        if (state.over || state.players.none { it.id == player }) return emptyList()
        val out = mutableListOf<Option>()
        val j = judge(state)
        when (phase(state)) {
            PLAY -> if (player == j) {
                val waiting = answerers(state).filter { !complete(state, it) }
                val done = answerers(state).size - waiting.size
                val enough = done >= minOf(2, answerers(state).size).coerceAtLeast(1)
                out += when {
                    waiting.isEmpty() -> Option("Turn them over", Action.Choose(player, "go"), primary = true)
                    else -> Option(if (waiting.size == 1) "Go on without ${name(state, waiting[0])}" else "Go on without ${waiting.size}",
                        Action.Choose(player, "go"), enabled = enough, reason = if (enough) null else "Wait for at least two answers.")
                }
            } else {
                val mine = playedBy(state, player)
                val left = picks(state) - mine.size
                val hand = state.handOf(player)?.cards?.map { it.id }.orEmpty()
                if (left > 0) out += Option(if (picks(state) == 1) "Play" else if (left == picks(state)) "Play in order" else "Play the next",
                    Action.Move(player, emptyList(), played(player)), cards = hand, primary = true, selection = true)
                if (mine.isNotEmpty()) out += Option("Take back", Action.Move(player, mine, GameState.handId(player)))
                if (mine.isEmpty() && swapsLeft(state, player) > 0) out += Option("Swap my hand", Action.Choose(player, "swap"))
            }
            JUDGING -> if (player == j) for (n in 1..groups(state)) out += Option("Pick this one", Action.Choose(player, "winner", n.toString()), cards = groupCards(state, n), primary = true)
            SCORED -> out += Option("Next round", Action.Choose(player, "next"), primary = state.nextPlayer(j) == player)
        }
        return out
    }

    override fun hint(state: GameState, player: String): Hint? {
        val j = judge(state)
        val n = picks(state)
        return when (phase(state)) {
            PLAY -> when {
                player == j -> Hint("You're the judge: read the prompt out loud, then turn the answers over when they're in.")
                complete(state, player) -> null
                n == 1 -> Hint("Pick the answer that fits best (or funniest), then tap Play.")
                else -> Hint("Pick $n: tap them in the order they fill the blanks, then Play.")
            }
            JUDGING -> if (player == j) Hint("Read each answer out loud, then tap the one you like best and Pick.") else null
            else -> null
        }
    }

    override fun status(state: GameState, viewer: String?): String {
        if (state.over) {
            val last = state.vars["last"]?.let { "$it " }.orEmpty()
            return last + when {
                state.winners.isEmpty() -> "Game over."
                viewer in state.winners -> "You win!"
                else -> "${name(state, state.winners.first())} wins!"
            }
        }
        val j = judge(state)
        val judgeName = if (j == viewer) "You" else name(state, j)
        val ans = answerers(state)
        val inCount = ans.count { complete(state, it) }
        return when (phase(state)) {
            PLAY -> when {
                viewer == j -> "You're the judge. $inCount of ${ans.size} answers in."
                viewer != null && viewer in ans && !complete(state, viewer) -> if (picks(state) == 1) "Play an answer. $judgeName judges." else "Play ${picks(state)} answers, in order. $judgeName judges."
                else -> "Waiting for answers: $inCount of ${ans.size} in."
            }
            JUDGING -> if (viewer == j) "Pick the answer you like best." else "$judgeName ${if (j == viewer) "are" else "is"} choosing."
            else -> state.vars["last"].orEmpty()
        }
    }

    override fun badges(state: GameState): Map<String, String> {
        val j = judge(state)
        return state.players.associate { p ->
            p.id to when {
                p.id == j -> "Judge"
                phase(state) == PLAY -> if (complete(state, p.id)) "In" else "…"
                phase(state) == SCORED && state.vars["who:${state.vars["won"]}"] == p.id -> "+1"
                else -> ""
            }
        }.filterValues { it.isNotEmpty() }
    }
}
