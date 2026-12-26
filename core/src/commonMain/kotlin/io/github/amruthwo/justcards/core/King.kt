// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.name
import io.github.amruthwo.justcards.core.GameRules.suitName
import io.github.amruthwo.justcards.core.GameRules.suitSymbol

/**
 * King (Kral in Turkish), 4 players, each for themselves, 20 hands of 13 cards. Before each hand, the player left of
 * the dealer chooses its contract, and leads. Six contracts give penalties and one, trumps, gives points:
 *
 * - No tricks (El almaz): −50 a trick. No hearts (Kupa almaz): −30 a heart. No kings or jacks (Erkek almaz): −60 each.
 *   No queens (Kız almaz): −100 each. The king of hearts (Rıfkı): −320. The last two tricks (Son iki): −180 each.
 * - Trumps (Koz): the chooser names trump; +50 a trick.
 *
 * Over the game each player chooses five times: three penalty contracts and two trump hands, and each penalty
 * contract can be chosen twice in all. So the game is 12 penalty hands and 8 trump hands, and the points add up to
 * zero. These are the most common rules; families play it in many ways.
 *
 * Play: follow suit. In trump hands you must head the trick if you can, and trump (higher than any trump already
 * played) when you can't follow. In penalty hands you must throw a penalty card when you can't follow, and play one
 * when it would lose to a higher card already in the trick. Hearts (in No hearts and the king of hearts) and trumps
 * can't be led until one has been played, unless that's all you have. A penalty hand ends as soon as every penalty
 * card in it has been taken.
 *
 * vars: "contract", "used:<contract>" = times chosen this game, "pen:<player>" and "koz:<player>" = each player's
 * penalty and trump hands so far, "last2:<player>" = how many of the last two tricks they took.
 */
object King : TrickGame() {
    override val id = "king"
    override val name = "King"
    override val target = 0
    override val blurb = "Kral: twenty hands, a new contract each time. Dodge the queens, the hearts, the king of hearts, then win with trumps."
    override val guide = listOf(
        GuideSection("Goal", "Twenty hands, each with its own contract. Most hands are about taking nothing bad; some are about taking tricks with trumps. Highest score at the end wins. (King is Kral in Turkish.)"),
        GuideSection("Choosing", "Before each hand, the player left of the dealer looks at their cards and picks the contract, then leads. Over the game, everyone chooses five times: three penalty contracts and two trump hands. Each penalty contract can be chosen only twice in the whole game."),
        GuideSection("Penalty contracts", "No tricks: −50 for every trick you take. No hearts: −30 for every heart. No kings or jacks: −60 for each. No queens: −100 for each. King of hearts (Rıfkı): −320 for whoever takes it. Last two: −180 for each of the last two tricks."),
        GuideSection("Trumps", "The chooser names the trump suit. Every trick is worth +50. A trump beats every card of the other suits."),
        GuideSection("Following suit", "Always follow the suit led if you can. In a trump hand you must also beat the best card in the trick if you can; if you can't follow, you must play a trump, higher than any trump already played if you can."),
        GuideSection("Throwing penalty cards", "In a penalty hand, if you can't follow suit you must throw away a penalty card (a heart, a queen, a king or jack, or the king of hearts) if you have one. And if your penalty card of the suit led would lose to a higher card already played, you must play it."),
        GuideSection("Leading", "Hearts can't be led in No hearts or the king of hearts until a heart has been played, and trumps can't be led until one has been played, unless that's all you have."),
        GuideSection("Ending early", "A penalty hand stops as soon as every penalty card in it has been taken: the last queen, the king of hearts, and so on."),
        GuideSection("House rules", "Families play King in many ways. These are the most common rules; tell us what yours does differently."),
    )

    const val CONTRACT = "contract"
    private const val CHOOSE = "choose"
    private const val SUIT = "suit"
    const val TRUMPS = "trumps"
    val penalties = listOf("tricks", "hearts", "males", "queens", "rifki", "last2")
    val contracts = penalties + TRUMPS
    const val HANDS = 20

    fun label(c: String?) = when (c) {
        "tricks" -> "No tricks"; "hearts" -> "No hearts"; "males" -> "No kings or jacks"; "queens" -> "No queens"
        "rifki" -> "King of hearts"; "last2" -> "Last two"; TRUMPS -> "Trumps"; else -> ""
    }
    private fun turkish(c: String) = when (c) {
        "tricks" -> "El almaz"; "hearts" -> "Kupa almaz"; "males" -> "Erkek almaz"; "queens" -> "Kız almaz"; "rifki" -> "Rıfkı"; "last2" -> "Son iki"; else -> "Koz"
    }

    private fun used(c: String) = "used:$c"
    private fun pen(p: String) = "pen:$p"
    private fun koz(p: String) = "koz:$p"
    private fun last2(p: String) = "last2:$p"
    private fun count(s: GameState, k: String) = s.vars[k]?.toIntOrNull() ?: 0

    fun contract(s: GameState) = s.vars[CONTRACT]
    fun chooser(s: GameState) = s.nextPlayer(dealer(s))!!

    /** The contracts [p] may choose now. */
    fun available(s: GameState, p: String): List<String> =
        penalties.filter { count(s, pen(p)) < 3 && count(s, used(it)) < 2 } + if (count(s, koz(p)) < 2) listOf(TRUMPS) else emptyList()

    override fun keeps(key: String) = key.startsWith("used:") || key.startsWith("pen:") || key.startsWith("koz:")

    override fun startHand(s: GameState): GameState = s.withVar(PHASE, CHOOSE).copy(turn = chooser(s))

    // ------------------------------------------------------------------ choosing

    override fun checkPhase(s: GameState, a: Action): Reason? {
        val phase = s.vars[PHASE]
        if (phase != CHOOSE && phase != SUIT) return GameRules.notInThisGame
        if (a.by != s.turn) return GameRules.notYourTurn
        if (a !is Action.Choose) return Reason("choose_first", if (phase == CHOOSE) "Choose the contract first." else "Name the trump suit first.")
        return when {
            phase == CHOOSE && a.choice == CONTRACT ->
                if (a.value !in available(s, a.by)) Reason("not_available", "You can't choose ${label(a.value)} now.") else null
            phase == SUIT && a.choice == "trump" -> if (suitOf(a.value) == null) Reason("bad_suit", "Choose a suit.") else null
            else -> Reason("choose_first", if (phase == CHOOSE) "Choose the contract first." else "Name the trump suit first.")
        }
    }

    override fun choosePhase(s: GameState, a: Action.Choose): Pair<GameState, Summary>? = when (a.choice) {
        CONTRACT -> {
            val c = a.value!!
            var next = s.withVar(CONTRACT, c)
            next = if (c == TRUMPS) next.withVar(koz(a.by), (count(s, koz(a.by)) + 1).toString()).withVar(PHASE, SUIT)
            else next.withVar(pen(a.by), (count(s, pen(a.by)) + 1).toString()).withVar(used(c), (count(s, used(c)) + 1).toString()).withVar(PHASE, PLAY)
            next to Summary("choose", a.by)
        }
        "trump" -> s.withVar(TRUMP, a.value).withVar(PHASE, PLAY) to Summary("choose", a.by)
        else -> null
    }

    override fun optionsPhase(s: GameState, p: String): List<Option> {
        if (s.turn != p) return emptyList()
        return when (s.vars[PHASE]) {
            CHOOSE -> {
                val best = bestContract(s, p)
                val ok = available(s, p)
                contracts.map { c ->
                    val why = when {
                        c in ok -> null
                        c == TRUMPS -> "You've had your two trump hands."
                        count(s, pen(p)) >= 3 -> "You've had your three penalty hands."
                        else -> "Chosen twice already."
                    }
                    Option(label(c), Action.Choose(p, CONTRACT, c), why == null, why, primary = c == best)
                }
            }
            SUIT -> {
                val best = bestTrump(s, p)
                Suit.standard.map { Option("${suitSymbol(it)} ${suitName(it).replaceFirstChar { c -> c.uppercase() }}", Action.Choose(p, "trump", letter(it)), primary = it == best) }
            }
            else -> emptyList()
        }
    }

    override fun hintPhase(s: GameState, p: String): Hint? {
        if (s.turn != p) return null
        return when (s.vars[PHASE]) {
            CHOOSE -> {
                val koz = 2 - count(s, koz(p)); val pen = 3 - count(s, pen(p))
                fun n(k: Int, w: String) = when (k) { 0 -> null; 1 -> "one $w hand"; else -> "${if (k == 2) "two" else "three"} $w hands" }
                val left = listOfNotNull(n(koz, "trump"), n(pen, "penalty")).joinToString(" and ")
                Hint("${label(bestContract(s, p))} looks best with these cards. You have $left left to choose.")
            }
            SUIT -> Hint("Name your longest, strongest suit: ${suitName(bestTrump(s, p))}.")
            else -> null
        }
    }

    override fun statusPhase(s: GameState, viewer: String?): String = when (s.vars[PHASE]) {
        CHOOSE -> if (s.turn == viewer) "Hand ${s.vars[ROUND]} of $HANDS. Choose the contract." else "Hand ${s.vars[ROUND]} of $HANDS. ${name(s, s.turn)} is choosing the contract."
        SUIT -> if (s.turn == viewer) "Name the trump suit." else "${name(s, s.turn)} is naming trump."
        else -> ""
    }

    override fun badgePhase(s: GameState, p: String): String? {
        val c = contract(s) ?: return if (s.vars[PHASE] == CHOOSE && s.turn == p) "choosing" else null
        if (s.vars[PHASE] != PLAY && s.vars[PHASE] != DONE) return null
        val pts = handPoints(s, p)
        return if (c == TRUMPS) "took ${tricksTaken(s, p)}" else if (pts == 0) "clean" else "$pts"
    }

    override fun status(state: GameState, viewer: String?): String {
        val base = super.status(state, viewer)
        val c = contract(state)
        if (state.vars[PHASE] != PLAY || c == null) return base
        return "${label(c)}. $base"
    }

    // ------------------------------------------------------------------ play rules

    private fun hearts(s: GameState) = contract(s) == "hearts" || contract(s) == "rifki"
    private fun isKH(c: Card) = c.suit == Suit.HEARTS && c.rank == Rank.KING

    /** The cards that cost points in this hand's contract. */
    fun penaltyCard(s: GameState, c: Card): Boolean = when (contract(s)) {
        "hearts" -> c.suit == Suit.HEARTS
        "males" -> c.rank == Rank.KING || c.rank == Rank.JACK
        "queens" -> c.rank == Rank.QUEEN
        "rifki" -> isKH(c)
        else -> false
    }

    override fun leadRule(s: GameState, p: String, c: Card, hand: List<Card>): Reason? = when {
        hearts(s) && c.suit == Suit.HEARTS && s.vars[BROKEN] == null && hand.any { it.suit != Suit.HEARTS } ->
            Reason("not_broken", "Hearts can't be led until one has been played.")
        contract(s) == TRUMPS && c.suit == trump(s) && s.vars[BROKEN] == null && hand.any { it.suit != trump(s) } ->
            Reason("not_broken", "Trumps can't be led until one has been played.")
        else -> null
    }

    override fun onPlayed(s: GameState, p: String, c: Card): GameState = when {
        hearts(s) && c.suit == Suit.HEARTS -> s.withVar(BROKEN, "1")
        contract(s) == TRUMPS && c.suit == trump(s) -> s.withVar(BROKEN, "1")
        else -> s
    }

    override fun discardRule(s: GameState, p: String, c: Card, hand: List<Card>): Reason? {
        if (contract(s) == TRUMPS) {
            val t = trump(s) ?: return null
            val trumps = hand.filter { it.suit == t }
            if (trumps.isEmpty()) return null
            if (c.suit != t) return Reason("must_trump", "You have no ${suitName(ledSuit(s)!!).dropLast(1)}: you must play a trump.")
            val w = winning(s)?.second
            val led = ledSuit(s)!!
            if (w != null && trumps.any { power(s, it, led) > power(s, w, led) } && power(s, c, led) < power(s, w, led))
                return Reason("overtrump", "Play a trump higher than ${GameRules.cardName(w)}.")
            return null
        }
        val pens = hand.filter { penaltyCard(s, it) }
        if (pens.isNotEmpty() && !penaltyCard(s, c)) return Reason("must_throw", "You can't follow suit, so throw away ${throwWord(s)}.")
        return null
    }

    private fun throwWord(s: GameState) = when (contract(s)) {
        "hearts" -> "a heart"; "males" -> "a king or jack"; "queens" -> "a queen"; "rifki" -> "the king of hearts"; else -> "a card"
    }

    override fun followRule(s: GameState, p: String, follow: List<Card>): List<Card> {
        val led = ledSuit(s) ?: return follow
        val w = winning(s)?.second ?: return follow
        if (contract(s) == TRUMPS) {
            // Head the trick when you can (not when someone has already trumped a plain suit).
            return follow.filter { power(s, it, led) > power(s, w, led) }.ifEmpty { follow }
        }
        // A penalty card that would lose to a higher card already played must go.
        val beaten = follow.filter { penaltyCard(s, it) && power(s, it, led) < power(s, w, led) }
        return beaten.ifEmpty { follow }
    }

    override fun followReason(s: GameState, p: String, c: Card): Reason? = if (contract(s) == TRUMPS)
        Reason("head", "You must beat ${GameRules.cardName(winning(s)!!.second)} if you can.")
    else Reason("must_throw", "A higher card is already in the trick, so you must play ${throwWord(s)}.")

    override fun onTrickWon(s: GameState, w: String): GameState {
        val done = s.players.sumOf { tricksTaken(s, it.id) }
        return if (contract(s) == "last2" && done >= 12) s.withVar(last2(w), (count(s, last2(w)) + 1).toString()) else s
    }

    override fun handOver(s: GameState): Boolean {
        val c = contract(s) ?: return false
        val all = s.players.flatMap { taken(s, it.id) }
        return when (c) {
            "hearts" -> all.count { it.suit == Suit.HEARTS } == 13
            "males" -> all.count { it.rank == Rank.KING || it.rank == Rank.JACK } == 8
            "queens" -> all.count { it.rank == Rank.QUEEN } == 4
            "rifki" -> all.any { isKH(it) }
            else -> false
        }
    }

    /** What [p] scores in this hand so far. */
    fun handPoints(s: GameState, p: String): Int {
        val t = taken(s, p)
        return when (contract(s)) {
            "tricks" -> -50 * tricksTaken(s, p)
            "hearts" -> -30 * t.count { it.suit == Suit.HEARTS }
            "males" -> -60 * t.count { it.rank == Rank.KING || it.rank == Rank.JACK }
            "queens" -> -100 * t.count { it.rank == Rank.QUEEN }
            "rifki" -> if (t.any { isKH(it) }) -320 else 0
            "last2" -> -180 * count(s, last2(p))
            TRUMPS -> 50 * tricksTaken(s, p)
            else -> 0
        }
    }

    override fun scoreHand(s: GameState): GameState {
        val scores = s.scores.toMutableMap()
        val c = contract(s)
        val lines = s.players.map { p ->
            val pts = handPoints(s, p.id)
            scores[p.id] = (scores[p.id] ?: 0) + pts
            "${p.name} ${if (pts > 0) "+$pts" else if (pts < 0) "−${-pts}" else "0"}"
        }
        var next = s.copy(scores = scores).withVar(RESULT, "${label(c)} (${turkish(c ?: "")}): ${lines.joinToString(", ")}.")
            .let { n -> s.players.fold(n) { acc, p -> acc.withVar(last2(p.id), null) } }
        if ((s.vars[ROUND]?.toIntOrNull() ?: 1) >= HANDS) {
            val best = scores.values.max()
            next = next.copy(over = true, winners = scores.filterValues { it == best }.keys.toList())
        }
        return next
    }

    override fun choose(state: GameState, action: Action.Choose): Pair<GameState, Summary>? {
        val r = super.choose(state, action) ?: return null
        // A new hand: forget the last contract and trump.
        return if (action.choice == "next") r.first.withVar(CONTRACT, null).withVar(TRUMP, null) to r.second else r
    }

    // ------------------------------------------------------------------ computer players

    /** The contract that looks best for [p]'s cards: expected points against an average hand. */
    fun bestContract(s: GameState, p: String): String {
        val ok = available(s, p)
        return ok.maxBy { value(s, p, it) }
    }

    private fun value(s: GameState, p: String, c: String): Double {
        val h = hand(s, p)
        val bySuit = h.groupBy { it.suit!! }
        val aces = h.count { it.rank == Rank.ACE }
        val kings = h.count { it.rank == Rank.KING }
        val queens = h.count { it.rank == Rank.QUEEN }
        val jacks = h.count { it.rank == Rank.JACK }
        val hs = bySuit[Suit.HEARTS].orEmpty()
        // Expected loss, then how much better than an average hand that is.
        return when (c) {
            "tricks" -> 162.5 - 50 * (aces * 0.9 + kings * 0.6 + queens * 0.3)
            "hearts" -> 97.5 - 30 * (hs.count { high(it.rank) >= 10 } * 0.9 + hs.size * 0.2)
            "males" -> 120.0 - 60 * (kings * 0.6 + jacks * 0.4) + 10 * h.count { it.rank == Rank.ACE }
            "queens" -> 100.0 - 100 * queens * 0.55 - 30 * bySuit.values.count { it.size <= 1 }
            "rifki" -> 80.0 - 320 * (if (hs.any { it.rank == Rank.KING }) (if (hs.size >= 4) 0.35 else 0.7) else if (hs.size <= 1) 0.3 else 0.15)
            "last2" -> 90.0 - 180 * (aces + kings) * 0.12
            else -> {
                val t = bestTrump(s, p)
                val trumps = bySuit[t].orEmpty()
                val tricks = trumps.size * 0.6 + trumps.count { high(it.rank) >= 12 } * 0.5 + aces * 0.7
                50 * tricks - 162.5
            }
        }
    }

    fun bestTrump(s: GameState, p: String): Suit =
        hand(s, p).groupBy { it.suit!! }.maxBy { (_, cs) -> cs.size * 2 + cs.sumOf { (high(it.rank) - 9).coerceAtLeast(0) } }.key

    override fun botPhase(s: GameState, p: String): Action? {
        if (s.turn != p) return null
        return when (s.vars[PHASE]) {
            CHOOSE -> Action.Choose(p, CONTRACT, bestContract(s, p))
            SUIT -> Action.Choose(p, "trump", letter(bestTrump(s, p)))
            else -> null
        }
    }

    override fun pick(s: GameState, p: String): Card {
        val c = contract(s)
        val options = legal(s, p)
        if (c == TRUMPS) return playToWin(s, p, wantTricks = true)
        if (c == "last2") return playToWin(s, p, wantTricks = s.players.sumOf { tricksTaken(s, it.id) } < 9)
        // Penalty hands: lose the trick, and when leading, don't lead a penalty card or high card.
        if (ledSuit(s) == null) return options.filter { !penaltyCard(s, it) }.minByOrNull { high(it.rank) } ?: options.minBy { high(it.rank) }
        val pens = options.filter { penaltyCard(s, it) }
        val w = winning(s)!!
        val led = ledSuit(s)!!
        // Can't follow: throw the most dangerous card.
        if (options.none { suitOf(s, it) == led }) return pens.maxByOrNull { high(it.rank) } ?: options.maxBy { high(it.rank) }
        return playToWin(s, p, wantTricks = false).let { pick -> if (pens.isNotEmpty() && pens.all { power(s, it, led) < power(s, w.second, led) }) pens.maxBy { high(it.rank) } else pick }
    }
}
