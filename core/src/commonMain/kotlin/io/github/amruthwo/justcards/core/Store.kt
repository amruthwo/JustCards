// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlinx.serialization.Serializable

/**
 * What House of Cards (the free store: built-in games, the gallery's card packs, and games still to come) shows
 * about the built-in games: the version each first came in, and three cards to draw as its cover. Both clients
 * draw covers from these; tools/make-store.py writes them for the website (docs/gallery/games.json, covers/).
 */
object Store {
    /** The version each built-in game first came in (from docs/release-notes). Add every new game here. */
    val since: Map<String, String> = mapOf(
        "freestyle" to "0.1.0", "crazy-eights" to "0.1.0", "go-fish" to "0.1.0", "blackjack" to "0.1.0", "klondike" to "0.1.0",
        "hearts" to "0.1.1", "spades" to "0.1.1", "euchre" to "0.1.1",
        "holdem" to "0.1.2", "draw" to "0.1.2", "freecell" to "0.1.2", "spider" to "0.1.2",
        "switcheroo" to "0.2.0", "ladder-rummy" to "0.2.0", "tarot-reading" to "0.2.0", "french-tarot" to "0.2.0",
        "cheat" to "0.4.0", "president" to "0.4.0", "old-maid" to "0.4.0", "kings-corner" to "0.4.0", "oh-hell" to "0.4.0", "king" to "0.4.0",
        "golf" to "0.5.0", "tee-time" to "0.5.0", "bridge" to "0.5.0",
    )

    /**
     * Games after this version are add-ons: they ship in the app but stay out of the game list until the player
     * taps Add in House of Cards (Remove hides them again). Nothing is downloaded; the game's code is in the app.
     */
    const val LIBRARY_AFTER = "0.5.0"

    private fun newer(a: String, b: String): Boolean =
        compareValuesBy(a, b, { part(it, 0) }, { part(it, 1) }, { part(it, 2) }) > 0

    /** Whether game [id] is an add-on (added from House of Cards rather than always listed). */
    fun addOn(id: String): Boolean = since[id]?.let { newer(it, LIBRARY_AFTER) } == true

    /** [games] as one player's list shows them: every game up to 0.5.0, plus the add-ons in [added]. */
    fun listed(games: List<Game>, added: Set<String>): List<Game> = games.filter { !addOn(it.id) || it.id in added }

    /**
     * Three cards for each game's cover, left to right, as [Card.toString] writes them: "AS", "10H", "RJ", or a
     * face ("tarot/major-0", "switch/teal-7", "tee/eagle"), or a text card as "text/<kind>:<words>" ([coverCard]).
     */
    private val covers: Map<String, List<String>> = mapOf(
        "freestyle" to listOf("QC", "AS", "KH"),
        "crazy-eights" to listOf("8C", "8H", "8S"),
        "switcheroo" to listOf("switch/coral-7", "switch/wild", "switch/teal-skip"),
        "ladder-rummy" to listOf("5D", "RJ", "7D"),
        "go-fish" to listOf("4C", "4H", "4S"),
        "blackjack" to listOf("7C", "AS", "KH"),
        "holdem" to listOf("KD", "AH", "AS"),
        "draw" to listOf("10S", "JS", "QS"),
        "hearts" to listOf("2H", "QS", "AH"),
        "spades" to listOf("QS", "AS", "KS"),
        "euchre" to listOf("AH", "JH", "JD"),
        "bridge" to listOf("QC", "AC", "KC"),
        "oh-hell" to listOf("3D", "KH", "9S"),
        "king" to listOf("KC", "KH", "KS"),
        "cheat" to listOf("5C", "5D", "5S"),
        "president" to listOf("2D", "2S", "2H"),
        "old-maid" to listOf("QH", "QS", "QD"),
        "kings-corner" to listOf("JC", "KS", "QH"),
        "golf" to listOf("2H", "AS", "KC"),
        "tee-time" to listOf("tee/1", "tee/eagle", "tee/mulligan"),
        "klondike" to listOf("JD", "KH", "QS"),
        "freecell" to listOf("2C", "AC", "3C"),
        "spider" to listOf("QS", "KS", "JS"),
        "tarot-reading" to listOf("tarot/major-17", "tarot/major-0", "tarot/major-19"),
        "french-tarot" to listOf("tarot/major-1", "tarot/major-21", "tarot/cups-knight"),
    )

    fun cover(id: String): List<String> = covers[id] ?: listOf("QC", "AS", "KH")

    /** A text card from a cover entry "text/<kind>:<words>", or null for any other entry. */
    fun coverCard(entry: String, id: Int = 0): Card? {
        if (!entry.startsWith(TextCards.PREFIX)) return null
        val face = entry.substringBefore(":")
        return Card(id, Rank.SPECIAL, face = face, text = entry.substringAfter(":"))
    }

    /** The newest version any built-in game came in. */
    val newestVersion: String get() = since.values.maxWith(compareBy<String>({ part(it, 0) }, { part(it, 1) }, { part(it, 2) }))

    /** The games that came in [newestVersion], in [Games.all]'s order. */
    fun newest(): List<Game> = Games.all.filter { since[it.id] == newestVersion }

    private fun part(v: String, i: Int) = v.split('.').getOrNull(i)?.toIntOrNull() ?: 0

    /** One built-in game as the website's store lists it (docs/gallery/games.json). */
    @Serializable
    data class Entry(
        val id: String, val name: String, val blurb: String, val group: String,
        val min: Int, val max: Int, val since: String, val cover: List<String>,
        /** Playable alone in the browser (Play solo, docs/play). */
        val solo: Boolean = false,
        /** Listed only once added from House of Cards ([addOn]). */
        val addOn: Boolean = false,
    )

    fun entries(solo: Set<String> = emptySet()): List<Entry> = Games.all.map { g ->
        Entry(g.id, g.name, g.blurb, g.group, g.players.first, g.players.last, since[g.id] ?: "0.1.0", cover(g.id), g.id in solo, addOn(g.id))
    }

    fun entriesJson(solo: Set<String> = emptySet()): String =
        Wire.json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Entry.serializer()), entries(solo))
}
