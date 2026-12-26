// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalSerializationApi::class)

package io.github.amruthwo.justcards.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * A card as one player sees it. A card whose face they may not see has no [id], [rank] or [suit]: only its back,
 * so hidden cards can't be followed through shuffles or matched up later. A pack card's [back] names the back to draw
 * ("pack/<key>/<deck>", or ".../<card>" for a card with its own back), and is sent only when it isn't the theme's.
 */
@Serializable
data class CardView(
    val up: Boolean,
    val id: Int? = null,
    val rank: Rank? = null,
    val suit: Suit? = null,
    val red: Boolean? = null,
    /** The card's face in a deck file, for cards that aren't plain playing cards; sent only when set. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val face: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val back: String? = null,
    /** A text card's words (protocol 5): clients draw the card from them. Sent only when set. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val text: String? = null,
    /** A text card's kind, "prompt" or "answer" (protocol 5). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val kind: String? = null,
    /** How many answers a prompt takes, when that isn't its number of blanks ([TextCards.picks]). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val pick: Int? = null,
)

@Serializable
data class ZoneView(
    val id: String,
    val kind: ZoneKind,
    val layout: ZoneLayout,
    val visibility: Visibility,
    val owner: String? = null,
    val cards: List<CardView>,
    /** The zone's own facts ([Zone.vars]): its place on the free-play grid, its look, how cards land on it. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val vars: Map<String, String> = emptyMap(),
)

/**
 * Everything one seat is allowed to know. [you] is null for a spectator. [last] says what just happened.
 * [online] lists the players connected right now (the host fills it in; null when unknown). [paused] is true while the
 * host has paused the game: actions are refused until it resumes.
 */
@Serializable
data class PlayerView(
    val seq: Long,
    val you: String?,
    val players: List<Player>,
    val zones: List<ZoneView>,
    val last: Summary? = null,
    val online: List<String>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val paused: Boolean = false,
    /** The game being played, as this seat sees it; null at a free-play table. */
    val game: GameView? = null,
    /** People watching who will be seated at the next game, in order. Null when nobody is waiting. */
    val waiting: List<Player>? = null,
    /**
     * Play goes counter-clockwise round the table: the player after you sits on your right. Clients then lay the
     * other seats out right to left, so the screen matches the room. Sent only when true.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val ccw: Boolean = false,
    /** Free play's shared facts (protocol 4): the score pad ("sheet:<player>") and counters ("count:<player>"). Sent when there are any. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val vars: Map<String, String> = emptyMap(),
)

object Views {
    /** Whether [viewer] may see the face of [p] lying in [zone]. */
    fun canSee(zone: Zone, p: Placed, viewer: String?): Boolean = p.up || when (zone.visibility) {
        Visibility.PUBLIC -> true
        Visibility.OWNER -> viewer != null && zone.owner == viewer
        Visibility.HIDDEN -> false
    }

    /** What [viewer] sees. [game]: the rules, when they aren't the registered game of [state] (tests). */
    fun of(state: GameState, viewer: String?, last: Summary? = null, game: Game? = null): PlayerView {
        val rules = (game ?: Games.byId(state.game)).takeIf { it !== Freestyle }
        var gv = rules?.view(state, viewer)
        if (rules is Solitaire && gv != null) gv = gv.copy(vars = gv.vars + solitaire(rules, state, viewer))
        return ofZones(state, viewer, last).copy(game = gv, vars = if (rules == null) ScorePad.shared(state.vars) else emptyMap())
    }

    /**
     * What a client needs to draw and play a solitaire without knowing its rules (the web client; Android asks
     * [Solitaire] directly): layout "solitaire"; "columns" (zone ids, left to right); "top" (zone:slot, ...);
     * "across" (card widths); "stock" (the action a tap on the stock sends, as JSON); "lift" (ids of the cards
     * that can be picked up, each with the run above it in a column); "auto" (id:zone, where a tap sends a card).
     * A pairs game (pairs@1) has layout "pyramid", and also "grid" (the pyramid's card ids by place, row by row from
     * the top, as dealt; a card no longer in zone "pyramid" has come off) and "pairs" (id:partner|partner,... for each
     * free card that pairs with another free card).
     */
    private fun solitaire(game: Solitaire, s: GameState, viewer: String?): Map<String, String> {
        val v = mutableMapOf(
            "layout" to game.layout,
            "columns" to game.columns.joinToString(","),
            "top" to game.topRow.entries.joinToString(",") { "${it.key}:${it.value}" },
            "across" to game.across.toString(),
        )
        if (game is io.github.amruthwo.justcards.core.pack.PackPairsGame) v["grid"] = game.grid(s).joinToString(",")
        val me = viewer?.takeIf { p -> s.players.any { it.id == p } } ?: return v
        if (s.over) return v
        game.stockTap(s, me)?.let { v["stock"] = Wire.json.encodeToString(Action.serializer(), it) }
        val lift = s.zones.flatMap { z -> z.cards.map { it.id } }.filter { game.canLift(s, it) }
        v["lift"] = lift.joinToString(",")
        v["auto"] = lift.mapNotNull { id -> game.autoTarget(s, id)?.let { "$id:${it.to}" } }.joinToString(",")
        if (game.layout == "pyramid") v["pairs"] = lift.mapNotNull { id -> game.partners(s, id).takeIf { it.isNotEmpty() }?.let { "$id:${it.joinToString("|")}" } }.joinToString(",")
        return v
    }

    private fun ofZones(state: GameState, viewer: String?, last: Summary?): PlayerView {
        val visibleIds = mutableSetOf<Int>()
        val zones = state.zones.map { z ->
            ZoneView(z.id, z.kind, z.layout, z.visibility, z.owner, z.cards.map { p ->
                if (canSee(z, p, viewer)) {
                    val c = state.cards.getValue(p.id)
                    visibleIds += p.id
                    CardView(p.up, c.id, c.rank, c.suit, c.red, c.face, text = c.text, kind = c.kind, pick = c.pick)
                } else CardView(p.up, back = state.cards[p.id]?.face?.let { io.github.amruthwo.justcards.core.pack.Packs.backOf(it) })
            }, z.vars)
        }
        // Cards someone moves within their own hand (a meld they put together): how many is theirs to know.
        val own = last != null && last.type == "move" && last.from != null && last.from == last.to && state.zone(last.from)?.let { it.kind == ZoneKind.HAND && it.owner != viewer } == true
        val filtered = last?.copy(cards = last.cards.filter { it in visibleIds }, count = if (own) 0 else last.count)
        return PlayerView(state.seq, viewer, state.players, zones, filtered)
    }
}
