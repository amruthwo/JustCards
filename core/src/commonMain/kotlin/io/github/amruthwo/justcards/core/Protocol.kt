// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalSerializationApi::class)

package io.github.amruthwo.justcards.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonClassDiscriminator

/** Network protocol version. Bump on any incompatible change to messages the host and guests exchange. */
const val PROTOCOL_VERSION = 5

/** Version of the saved-game format. */
const val SAVE_FORMAT_VERSION = 1

/** The port the host always listens on. The join code assumes it. */
const val HOST_PORT = 8080

/**
 * Guest to host, as JSON over a WebSocket at /ws. Messages carry their kind in "t".
 * Rules from Phase 0: guests reconnect only while visible, and after every (re)connect the host sends the full view.
 */
@Serializable
@JsonClassDiscriminator("t")
sealed interface ClientMessage {
    /**
     * First message on every connection. [client] is the browser's or app's own id, kept across reconnects.
     * [rejoin] is true only when the person asked to sit down again after the host removed them.
     */
    @Serializable @SerialName("hello")
    data class Hello(
        val protocol: Int,
        val client: String,
        val name: String,
        val emoji: String = "🙂",
        @EncodeDefault(EncodeDefault.Mode.NEVER) val rejoin: Boolean = false,
        /** Index into the shared profile colors (design/themes.json "avatarColors"); 0 lets the host choose. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val color: Int = 0,
        /** A shared table screen: it watches (public cards, scores, turns) and never takes a seat. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val screen: Boolean = false,
        /** "android" for the Android app, which can take over hosting; empty for browsers. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val app: String = "",
    ) : ClientMessage

    /** Sent by a guest that was handed the table ([ServerMessage.TakeOver]) once it is listening at [host]:[port]. */
    @Serializable @SerialName("hosting")
    data class Hosting(val host: String, val port: Int) : ClientMessage

    /** Do something. [action]'s `by` must be the player id from [ServerMessage.Welcome]. [id] echoes in a rejection. */
    @Serializable @SerialName("act")
    data class Act(val id: Int, val action: Action) : ClientMessage

    @Serializable @SerialName("ping")
    data class Ping(val ts: Double) : ClientMessage

    /** Remind player [to] that it's their turn ([Nudges.check] says when that's allowed). Hosts before 0.5 ignore it. */
    @Serializable @SerialName("nudge")
    data class Nudge(val to: String) : ClientMessage
}

/** Host to guest. */
@Serializable
@JsonClassDiscriminator("t")
sealed interface ServerMessage {
    /**
     * Reply to hello: which player you are, and everything you can see. [build] changes whenever the host app is
     * updated; a page that sees it change after a reconnect reloads, so nobody keeps running an old web client.
     */
    @Serializable @SerialName("welcome")
    data class Welcome(val protocol: Int, val you: String, val view: PlayerView, val build: String = "") : ServerMessage

    /** The table changed (or you reconnected). Always the complete view, never a diff. */
    @Serializable @SerialName("view")
    data class View(val view: PlayerView) : ServerMessage

    /** Your action [id] was refused. */
    @Serializable @SerialName("rejected")
    data class Rejected(val id: Int, val reason: Reason) : ServerMessage

    @Serializable @SerialName("pong")
    data class Pong(val ts: Double) : ServerMessage

    /** Player [from] is reminding you that it's your turn: ring, buzz and say so. Guests before 0.5 ignore it. */
    @Serializable @SerialName("nudge")
    data class Nudge(val from: String) : ServerMessage

    /**
     * Hosting has moved to [host]:[port] (the old host handed it over). Reconnect there with the same client id
     * and profile: your seat is waiting. Browsers navigate to the new address, carrying their profile along.
     */
    @Serializable @SerialName("moved")
    data class Moved(val host: String, val port: Int = HOST_PORT) : ServerMessage

    /**
     * Only to the Android guest chosen to host next: the whole table, with player ids already changed so that this
     * guest is now "host" and the old host is an ordinary guest. [roster] is everyone with a seat (some may be
     * watching a game with fewer seats), [waiting] the queue, [removed] the players kept out.
     */
    @Serializable @SerialName("takeover")
    data class TakeOver(
        val state: GameState,
        val roster: List<Player>,
        val waiting: List<String> = emptyList(),
        val removed: List<String> = emptyList(),
    ) : ServerMessage

    /** Something stops this connection: code "protocol" when versions differ, "removed" when the host removed you ([hostProtocol] says which the host speaks). */
    @Serializable @SerialName("error")
    data class Error(val code: String, val message: String, val hostProtocol: Int = PROTOCOL_VERSION) : ServerMessage
}

/** WebSocket close code when the same client opens the game in another tab or window. The old one must not reconnect. */
const val CLOSE_REPLACED: Short = 4000

/** WebSocket close code when the host removed this player. The guest must not reconnect until the person asks to. */
const val CLOSE_REMOVED: Short = 4001

/**
 * WebSocket close code when the host stopped hosting on purpose and forgot the players. The guest must not reconnect
 * until the person asks to, or it would sit straight back down at the host's next table. Older guests just retry.
 */
const val CLOSE_CLOSED: Short = 4002

object Wire {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun encode(m: ServerMessage): String = json.encodeToString(ServerMessage.serializer(), m)
    fun encode(m: ClientMessage): String = json.encodeToString(ClientMessage.serializer(), m)
    fun decodeClient(s: String): ClientMessage = json.decodeFromString(ClientMessage.serializer(), s)
    fun decodeServer(s: String): ServerMessage = json.decodeFromString(ServerMessage.serializer(), s)
}
