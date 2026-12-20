// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalJsExport::class)

package io.github.amruthwo.justcards.core

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A table that runs in the browser, for solo play on the website (docs/play): one person against computer players,
 * or a solitaire, with no host phone and no internet. It does what the host does for one seat: applies moves with
 * the engine, moves the computer players, and builds the person's view. Answers are JSON in the protocol's shapes.
 */
@JsExport
class LocalTable(meJson: String) {
    private var me: Player = Wire.json.decodeFromString(Player.serializer(), meJson)
    private var state: GameState = GameState.freestyle(1, listOf(me))
    private var last: Summary? = null

    /** The games one person can play here: solitaires, the tarot reading, Blackjack, and games with computer players. */
    fun games(): String = Wire.json.encodeToString(ListSerializer(kotlinx.serialization.json.JsonObject.serializer()), solo().map { g ->
        buildJsonObject {
            put("id", g.id); put("name", g.name); put("blurb", g.blurb); put("group", g.group)
            put("others", Bots.needed(g, 1))
            // Added after 0.5.0: listed once added in House of Cards (web/src/local.ts keeps the added set in jcAdded).
            if (Store.addOn(g.id)) put("addOn", true)
            // The table sizes one person can choose with computer players: "first..last", or absent if fixed.
            Bots.sizes(g, 1).takeIf { it.count() > 1 }?.let { put("sizes", "${it.first}..${it.last}") }
        }
    })

    /** How to play every game (as the host's GET /games). */
    fun guides(): String = Games.guidesJson()

    /** The built-in games as House of Cards lists them (tools/make-store.py writes docs/gallery/games.json from it). */
    fun store(): String = Store.entriesJson(solo().map { it.id }.toSet())

    /** Starts [gameId]; [seats] is how many play in all, with computer players (0 = the game's usual number). */
    fun start(gameId: String, seed: Double, seats: Int = 0) {
        val g = solo().firstOrNull { it.id == gameId } ?: return
        state = g.setup(seed.toLong(), if (seats > 0) Bots.fill(g, listOf(me), seats) else Bots.fill(g, listOf(me)))
        last = null
    }

    /** The person's name or emoji changed. */
    fun rename(meJson: String) {
        val p = Wire.json.decodeFromString(Player.serializer(), meJson)
        me = me.copy(name = p.name, emoji = p.emoji, color = p.color)
        state = state.copy(players = state.players.map { if (it.id == me.id) it.copy(name = me.name, emoji = me.emoji, color = me.color) else it })
    }

    val gameId: String get() = state.game

    fun view(): String {
        val v = Views.of(state, me.id, last).copy(online = state.players.map { it.id })
        return Wire.json.encodeToString(PlayerView.serializer(), v)
    }

    /** Applies the person's move: null if done, else the reason it was refused (JSON). */
    fun act(actionJson: String): String? {
        val a = try { Wire.json.decodeFromString(Action.serializer(), actionJson) } catch (e: Exception) { return reason(Reason("bad_action", "That move couldn't be read.")) }
        if (a.by != me.id) return reason(GameRules.notYourTurn)
        return when (val o = Engine.apply(state, a)) {
            is Outcome.Applied -> { state = o.state; last = o.summary; null }
            is Outcome.Rejected -> reason(o.reason)
        }
    }

    /** Milliseconds before the next computer move, or -1 when no computer is due to move. */
    fun botDelay(): Int = if (Bots.next(state) == null) -1 else Bots.delay(state).toInt()

    /** One computer move; false if none was due (or it was refused, which shouldn't happen). */
    fun botStep(): Boolean {
        val a = Bots.next(state) ?: return false
        return when (val o = Engine.apply(state, a)) {
            is Outcome.Applied -> { state = o.state; last = o.summary; true }
            is Outcome.Rejected -> false
        }
    }

    /** The table as JSON, to keep between visits; [load] puts it back (false if it can't be used). */
    fun save(): String = Wire.json.encodeToString(GameState.serializer(), state)
    fun load(json: String): Boolean = try {
        val s = Wire.json.decodeFromString(GameState.serializer(), json)
        if (s.players.none { it.id == me.id } || solo().none { it.id == s.game }) false else { state = s; last = null; true }
    } catch (e: Exception) { false }

    private fun reason(r: Reason) = Wire.json.encodeToString(Reason.serializer(), r)

    private fun solo(): List<Game> = Games.all.filter { it !== Freestyle && (it.players.first <= 1 || it.computers) && Bots.needed(it, 1) + 1 >= it.players.first }

}
