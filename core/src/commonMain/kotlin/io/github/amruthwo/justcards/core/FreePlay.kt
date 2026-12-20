// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.pack.CustomGame
import io.github.amruthwo.justcards.core.pack.DeckUse
import io.github.amruthwo.justcards.core.pack.Packs

/**
 * Free play's table (protocol 4): the middle is an invisible grid of places. Dropping cards on an empty place starts
 * a pile there ("spot:<col>,<row>"); a pile that empties goes away. The deck and the discard pile are piles on the
 * grid too, but stay when empty. Each player has an area in front of them, up to [AREA_ROWS] rows
 * ("area:<player>:<row>"), that everyone sees and only its owner takes cards from.
 *
 * A pile's look ([Zone.vars] "look": stack, row or column), how cards put on it lie ("land": up or down) and its place
 * ("cell": "col,row") are the zone's vars. Clients show a grid of 6 x 3 places on a phone held upright, 8 x 3 on its
 * side or a tablet, 10 x 4 on a table screen; piles beyond a screen's grid go in a strip of their own.
 */
object FreePlay {
    /** The largest grid (a table screen's); places outside it can't be used. */
    const val COLS = 10
    const val ROWS = 4
    const val AREA_ROWS = 3
    private const val SPOT = "spot:"
    private const val AREA = "area:"

    const val STACK = "stack"
    const val ROW = "row"
    const val COLUMN = "column"
    val looks = listOf(STACK, ROW, COLUMN)

    fun spotId(col: Int, row: Int) = "$SPOT$col,$row"
    fun areaId(player: String, row: Int) = "$AREA$player:$row"
    fun isSpot(id: String) = id.startsWith(SPOT)
    fun isArea(id: String) = id.startsWith(AREA)

    /** The owner and row of an area id, or null. */
    fun areaOf(id: String): Pair<String, Int>? {
        if (!isArea(id)) return null
        val rest = id.removePrefix(AREA)
        val i = rest.lastIndexOf(':')
        if (i <= 0) return null
        val row = rest.substring(i + 1).toIntOrNull()?.takeIf { it in 0 until AREA_ROWS } ?: return null
        return rest.substring(0, i) to row
    }

    /** "3,1" as (3, 1), if it is a place on the largest grid. */
    fun parseCell(s: String?): Pair<Int, Int>? {
        val parts = s?.split(",")?.takeIf { it.size == 2 } ?: return null
        val c = parts[0].toIntOrNull() ?: return null
        val r = parts[1].toIntOrNull() ?: return null
        return (c to r).takeIf { c in 0 until COLS && r in 0 until ROWS }
    }

    fun cellText(c: Int, r: Int) = "$c,$r"

    /** Where a zone lies on the grid: its "cell", else the deck's and discard pile's usual places. */
    fun cellOf(z: Zone): Pair<Int, Int>? = parseCell(z.vars["cell"]) ?: when (z.id) {
        GameState.DECK -> 0 to 0
        GameState.DISCARD -> 1 to 0
        else -> if (isSpot(z.id)) parseCell(z.id.removePrefix(SPOT)) else null
    }

    fun lookOf(z: Zone): String = z.vars["look"]?.takeIf { it in looks } ?: if (isArea(z.id) || z.id == GameState.TABLE) ROW else STACK

    /** Whether the zone is on the grid (the deck, the discard pile and the piles). */
    fun onGrid(z: Zone) = z.id == GameState.DECK || z.id == GameState.DISCARD || isSpot(z.id)

    private fun occupied(s: GameState): Set<Pair<Int, Int>> = s.zones.filter(::onGrid).mapNotNull(::cellOf).toSet()

    /**
     * The first free place, looking first in the 6 x 3 grid every screen shows, then in the 8 x 3 one, then the rest.
     * Null when all forty are taken.
     */
    fun freeCell(s: GameState): Pair<Int, Int>? {
        val used = occupied(s)
        for ((cols, rows) in listOf(6 to 3, 8 to 3, COLS to ROWS)) {
            for (r in 0 until rows) for (c in 0 until cols) if ((c to r) !in used) return c to r
        }
        return null
    }

    // ---- Decks --------------------------------------------------------------------------------------------------

    /** A deck free play can start with: [id] goes in the state's vars "deck". */
    data class DeckChoice(val id: String, val name: String, val detail: String)

    const val STANDARD = "standard"
    val decks = listOf(
        DeckChoice(STANDARD, "Standard", "52 cards"),
        DeckChoice("jokers", "With jokers", "54 cards"),
        DeckChoice("double", "Two decks", "104 cards"),
        DeckChoice("piquet", "Short deck", "32 cards, 7 to ace"),
        DeckChoice("tarot", "Tarot", "78 cards"),
        DeckChoice("switch", "Switcheroo", "104 cards"),
        DeckChoice("tee", "Tee Time", "106 cards"),
    )

    /** Every deck to choose from: the built-in ones, then each deck in the packs on this device ("pack:<key>/<deck>"). */
    fun choices(): List<DeckChoice> = decks + Packs.all().flatMap { p ->
        p.decks.values.filter { !it.text }.map { d ->  // text decks belong to fill-in-the-blank games
            val n = d.cards.sumOf { it.count }
            DeckChoice("pack:${p.key}/${d.id}", d.name.get(p.lang, p.lang), "$n cards · ${p.name()}")
        }
    }

    fun deckName(id: String?): String = choices().firstOrNull { it.id == (id ?: STANDARD) }?.name ?: "Standard"

    /** The cards of deck [id] (ids from 0); the standard deck if [id] is unknown or its pack isn't here. */
    fun cards(id: String?): List<Card> = when (id) {
        null, STANDARD -> Decks.standard(0)
        "jokers" -> Decks.standard(2)
        "double" -> Decks.standard(0) + Decks.standard(0, firstId = 52)
        "piquet" -> Decks.standard(0).filter { it.rank == Rank.ACE || it.rank.value >= 7 }.mapIndexed { i, c -> c.copy(id = i) }
        "tarot" -> TarotDeck.cards()
        "switch" -> SwitchDeck.cards()
        "tee" -> TeeDeck.cards()
        else -> runCatching {
            val (key, deck) = id.removePrefix("pack:").split("/").let { it[0] to it[1] }
            CustomGame(Packs.get(key)!!).deckCards(DeckUse(deck), 0)
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: Decks.standard(0)
    }

    /** A new free-play table: deck [deck] shuffled face down at the first place, the discard pile beside it, a hand each. */
    fun table(seed: Long, players: List<Player>, deck: String? = null): GameState {
        val rng = SeededRandom(seed)
        val all = cards(deck)
        val order = all.shuffledWith(rng)
        val zones = buildList {
            add(Zone(GameState.DECK, ZoneKind.DECK, Visibility.HIDDEN, ZoneLayout.STACK, cards = order.map { Placed(it.id, false) }, vars = mapOf("cell" to "0,0")))
            add(Zone(GameState.DISCARD, ZoneKind.DISCARD, Visibility.HIDDEN, ZoneLayout.STACK, vars = mapOf("cell" to "1,0")))
            for (p in players) add(Zone(GameState.handId(p.id), ZoneKind.HAND, Visibility.OWNER, ZoneLayout.FAN, owner = p.id))
        }
        val vars = if (deck == null || deck == STANDARD) emptyMap() else mapOf("deck" to deck)
        return GameState(0, seed, rng.state, all.associateBy { it.id }, zones, players, game = Freestyle.id, vars = vars)
    }

    // ---- Engine hooks -------------------------------------------------------------------------------------------

    private fun newSpot(c: Int, r: Int, look: String) = Zone(
        spotId(c, r), ZoneKind.TABLE, Visibility.HIDDEN, if (look == STACK) ZoneLayout.STACK else ZoneLayout.SPREAD,
        vars = mapOf("cell" to cellText(c, r), "look" to look),
    )

    private fun newArea(player: String, row: Int) =
        Zone(areaId(player, row), ZoneKind.TABLE, Visibility.OWNER, ZoneLayout.SPREAD, owner = player, vars = mapOf("look" to ROW))

    /**
     * Before an action is checked: makes the place or area row it puts cards on, if it doesn't exist yet. A move,
     * draw or deal to "table" (older buttons, "Play") starts a new pile at the first free place instead.
     */
    fun prepare(s: GameState, a: Action): Pair<GameState, Action> {
        var state = s
        fun make(id: String, count: Int): String {
            if (state.zone(id) != null) return id
            if (id == GameState.TABLE) {
                val (c, r) = freeCell(state) ?: return id
                state = state.copy(zones = state.zones + newSpot(c, r, if (count > 1) ROW else STACK))
                return spotId(c, r)
            }
            if (isSpot(id)) {
                val cell = parseCell(id.removePrefix(SPOT)) ?: return id
                if (cell in occupied(state)) return id
                state = state.copy(zones = state.zones + newSpot(cell.first, cell.second, if (count > 1) ROW else STACK))
            } else areaOf(id)?.let { (p, row) ->
                if (state.players.any { it.id == p }) state = state.copy(zones = state.zones + newArea(p, row))
            }
            return id
        }
        val action = when (a) {
            is Action.Move -> a.copy(to = make(a.to, maxOf(a.cards.size, a.at.size)))
            is Action.Draw -> a.copy(to = make(a.to, a.count))
            is Action.Deal -> a.copy(to = a.to.map { make(it, a.count) })
            // A pile moved onto an area row that isn't there yet makes it; a move to a free place is the pile's own.
            is Action.Pile -> if (a.to != null && isArea(a.to)) a.copy(to = make(a.to, 1)) else a
            else -> a
        }
        return state to action
    }

    /** After an action: empty piles and area rows go; a player who leaves puts their area on the discard pile, face down. */
    fun tidy(s: GameState, a: Action): GameState {
        var state = s
        if (a is Action.Leave) {
            val rows = state.zones.filter { areaOf(it.id)?.first == a.player }
            val moved = rows.flatMap { z -> z.cards.map { it.copy(up = false) } }
            state = state.copy(zones = state.zones.filterNot { it in rows })
            state.zone(GameState.DISCARD)?.let { d -> state = state.withZone(d.copy(cards = d.cards + moved)) }
        }
        return state.copy(zones = state.zones.filterNot { (isSpot(it.id) || isArea(it.id)) && it.cards.isEmpty() })
    }

    val nothingToDo = Reason("nothing_to_do", "That doesn't change the pile.")
    val placeTaken = Reason("place_taken", "There is already a pile there.")
    val notYourArea = Reason("not_your_area", "That's in front of another player: only they can take from it.")
    val badLook = Reason("bad_look", "A pile can be a stack, a row or a column.")

    fun validate(s: GameState, a: Action.Pile): Reason? {
        val z = s.zone(a.zone) ?: return Reasons.noZone(a.zone)
        if (a.look == null && a.up == null && !a.turn && a.to == null) return nothingToDo
        if (a.look != null && a.look !in looks) return badLook
        if (z.kind == ZoneKind.HAND && (a.look != null || a.up != null || a.turn)) return nothingToDo
        val to = a.to ?: return null
        if (to == a.zone) return nothingToDo
        if (s.zone(to) != null) return null
        // A move to a free place: only piles and area rows move, and only on the grid.
        if (!isSpot(to)) return Reasons.noZone(to)
        val cell = parseCell(to.removePrefix(SPOT)) ?: return Reasons.noZone(to)
        if (z.kind == ZoneKind.HAND) return nothingToDo
        if (cell in occupied(s)) return placeTaken
        return null
    }

    fun perform(s: GameState, a: Action.Pile): Pair<GameState, Summary> {
        var z = s.zone(a.zone)!!
        if (a.look != null) z = z.copy(vars = z.vars + ("look" to a.look), layout = if (a.look == STACK) ZoneLayout.STACK else ZoneLayout.SPREAD)
        if (a.up != null) z = z.copy(vars = z.vars + ("land" to if (a.up) "up" else "down"))
        if (a.turn) z = z.copy(cards = z.cards.reversed().map { it.copy(up = !it.up) })
        var next = s.withZone(z)
        val ids = z.cards.map { it.id }
        val to = a.to ?: return next to Summary(if (a.turn) "turnover" else "pile", a.by, z.id, z.id, if (a.turn) ids else emptyList(), if (a.turn) ids.size else 0)
        val target = next.zone(to)
        if (target != null) {
            // Onto another zone: the cards go on top, as they lie.
            next = next.withZone(z.copy(cards = emptyList())).let { it.withZone(target.copy(cards = target.cards + z.cards)) }
            return next to Summary("move", a.by, z.id, to, ids)
        }
        val (c, r) = parseCell(to.removePrefix(SPOT))!!
        val moved = when {
            z.id == GameState.DECK || z.id == GameState.DISCARD -> z.copy(vars = z.vars + ("cell" to cellText(c, r)))
            // An area row put out in the middle becomes everyone's pile.
            else -> z.copy(id = spotId(c, r), owner = null, visibility = Visibility.HIDDEN, vars = z.vars + ("cell" to cellText(c, r)) + ("look" to lookOf(z)))
        }
        next = next.copy(zones = next.zones.map { if (it.id == z.id) moved else it })
        return next to Summary("move", a.by, z.id, moved.id, ids)
    }

    /** Free play's own rules on top of private hands: only an area's owner takes from it or changes it. */
    fun check(s: GameState, a: Action): Reason? {
        fun othersArea(zoneId: String?): Boolean {
            val (owner, _) = zoneId?.let(::areaOf) ?: return false
            return owner != a.by
        }
        return when (a) {
            is Action.Draw -> if (othersArea(a.from)) notYourArea else null
            is Action.Move -> if (a.cards.any { othersArea(s.zoneOf(it)?.id) }) notYourArea else null
            is Action.Flip -> if (a.cards.any { othersArea(s.zoneOf(it)?.id) }) notYourArea else null
            is Action.Shuffle -> if (othersArea(a.zone)) notYourArea else null
            is Action.Sort -> if (othersArea(a.zone)) notYourArea else null
            is Action.Reorder -> if (othersArea(a.zone)) notYourArea else null
            is Action.Pile -> if (othersArea(a.zone)) notYourArea else null
            else -> null
        }
    }
}
