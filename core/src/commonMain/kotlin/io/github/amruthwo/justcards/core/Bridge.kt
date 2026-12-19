// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.GameRules.cardName
import io.github.amruthwo.justcards.core.GameRules.name

/**
 * Contract bridge with Chicago scoring: four players in two partnerships, four deals (one "Chicago"), each scored on
 * its own. After the deal comes the auction: starting with the dealer, each player calls in turn: a bid (a number
 * of tricks over six and a trump suit or no trump, each bid higher than the last), Pass, Double (an opponent's bid)
 * or Redouble (a double of your side's bid). Three passes after a bid end it; four passes at the start mean a new
 * deal by the same dealer. The side that bid last plays the contract: the first of them to name its trump is the
 * declarer, and the partner is dummy. The player on the declarer's left leads; then the dummy's cards are laid face
 * up and the declarer plays them as well as their own.
 *
 * Vulnerability by deal: 1 nobody, 2 and 3 the dealer's side, 4 both.
 *
 * vars (besides TrickGame's): "auction" = calls so far, "player:call" separated by commas (calls are "1C".."7N",
 * "P", "X", "XX"); "contract" = "4S", "4SX" or "4SXX"; "declarer", "dummy"; "shown" = "1" once dummy is face up;
 * "sheet:<player>" = that player's side's score each deal.
 */
object Bridge : TrickGame() {
    override val id = "bridge"
    override val name = "Bridge"
    override val partners = true
    override val target = 0
    override val blurb = "The classic partnership game: bid a contract, then make it. Four deals, Chicago scoring."
    override val guide = listOf(
        GuideSection("Goal", "You and the partner across from you are a team. Over four deals, score more points than the other team by bidding a contract and then making it, or by stopping them from making theirs."),
        GuideSection("Tricks", "All 52 cards are dealt, 13 each. In play, one player leads a card and everyone follows suit if they can; the highest card of the suit led takes the trick, unless someone plays a trump. Aces are high. There are 13 tricks in a deal."),
        GuideSection("The auction", "Before play, everyone bids in turn, starting with the dealer. A bid names a number and a suit or NT (no trump): 1♠ means \"we'll take 6 + 1 = 7 tricks with spades as trump\". Each bid must be higher than the last: a higher number, or the same number in a higher strain. From low to high the strains are ♣, ♦, ♥, ♠, NT. You can always Pass."),
        GuideSection("Counting your hand", "Count high-card points: ace 4, king 3, queen 2, jack 1. The whole deck has 40. About 12 points is enough to open the bidding. Together, 25 points between you and your partner is usually enough for a game contract: 3NT, 4♥ or 4♠."),
        GuideSection("Simple bidding", "Open 1NT with 15 to 17 points and no short suit. Otherwise open 1♥ or 1♠ with five or more of that suit, or else your longer minor (1♣ or 1♦). Answer your partner with 6 points or more: support their suit with three or more cards, show a four-card major of your own, or bid NT. The hints suggest a call each time and say why."),
        GuideSection("Double and Redouble", "Double an opponent's bid if you think they won't make it: the points for that contract double, either way. The other side can Redouble to double them again."),
        GuideSection("The contract", "Three passes after a bid end the auction. The last bid is the contract. Of the side that made it, whoever first named that suit (or NT) is the declarer; their partner is dummy. If all four pass, the cards are dealt again."),
        GuideSection("Dummy", "The player on the declarer's left leads the first card. Then dummy's hand is laid face up for everyone to see, and the declarer plays both hands: on dummy's turn, tap one of dummy's cards and play it. Dummy just watches."),
        GuideSection("Scoring", "Make the contract and score for each trick bid over six: 20 in ♣ or ♦, 30 in ♥ or ♠, and in NT 40 for the first and 30 after. Bid and make 100 or more of those (a game: 3NT, 4♥, 4♠, 5♣, 5♦) for a bonus of 300, or 500 when vulnerable; less than that is a part score, a bonus of 50. A slam (6 or 7) earns more again. Fall short and the other side scores 50 for each trick missing, 100 when vulnerable, more when doubled. Extra tricks score too."),
        GuideSection("Vulnerable", "Being vulnerable raises the stakes: bigger bonuses, bigger penalties. In a Chicago of four deals, nobody is vulnerable on the first deal, the dealer's side on the second and third, and everyone on the fourth."),
        GuideSection("The end", "After four deals, the team with more points wins. The players panel keeps the scoresheet."),
    )

    private const val AUCTION = "auction"
    const val CALLS = "calls"
    const val CONTRACT = "contract"
    const val DECLARER = "declarer"
    const val DUMMY = "dummy"
    private const val SHOWN = "shown"
    private const val DEALS = 4
    private val strains = listOf("C", "D", "H", "S", "N")

    override fun keeps(key: String) = key.startsWith("sheet:")

    // ------------------------------------------------------------------ calls and the auction

    fun calls(s: GameState): List<Pair<String, String>> =
        s.vars[CALLS]?.split(",")?.filter { it.isNotEmpty() }?.map { it.substringBeforeLast(":") to it.substringAfterLast(":") }.orEmpty()

    private fun isBid(c: String) = c.length == 2 && c[0] in '1'..'7' && c.substring(1) in strains
    private fun rankOf(bid: String) = (bid[0] - '1') * 5 + strains.indexOf(bid.substring(1))
    private fun bidOfRank(r: Int) = "${r / 5 + 1}${strains[r % 5]}"
    fun lastBid(s: GameState) = calls(s).lastOrNull { isBid(it.second) }

    /** "1♠", "3NT", "Pass", "Double", "Redouble". */
    fun label(c: String) = when (c) {
        "P" -> "Pass"; "X" -> "Double"; "XX" -> "Redouble"
        else -> c[0] + when (c.substring(1)) { "C" -> "♣"; "D" -> "♦"; "H" -> "♥"; "S" -> "♠"; else -> "NT" }
    }
    private fun contractLabel(c: String) = label(c.take(2)) + when { c.endsWith("XX") -> " redoubled"; c.endsWith("X") -> " doubled"; else -> "" }

    private fun sameSide(s: GameState, a: String, b: String) = team(s, a) == team(s, b)

    /** Every call [p] could make now. */
    fun legalCalls(s: GameState, p: String): List<String> {
        val last = lastBid(s)
        val out = mutableListOf("P")
        // The last call that wasn't a pass: a bid can be doubled by the other side, a double redoubled by the bidders.
        val lastReal = calls(s).lastOrNull { it.second != "P" }
        if (lastReal != null && isBid(lastReal.second) && !sameSide(s, lastReal.first, p)) out += "X"
        if (lastReal != null && lastReal.second == "X" && !sameSide(s, lastReal.first, p)) out += "XX"
        val from = last?.let { rankOf(it.second) + 1 } ?: 0
        for (r in from until 35) out += bidOfRank(r)
        return out
    }

    private fun vulnerable(s: GameState, p: String): Boolean {
        val deal = s.vars[ROUND]?.toIntOrNull() ?: 1
        return when (deal) { 1 -> false; 4 -> true; else -> sameSide(s, p, dealer(s)) }
    }

    override fun startHand(s: GameState) = s.withVar(PHASE, AUCTION).withVar(CALLS, null).withVar(CONTRACT, null).withVar(DECLARER, null)
        .withVar(DUMMY, null).withVar(SHOWN, null).withVar(TRUMP, null).copy(turn = dealer(s))

    override fun checkPhase(s: GameState, a: Action): Reason? {
        if (s.vars[PHASE] != AUCTION) return GameRules.notInThisGame
        if (a.by != s.turn) return GameRules.notYourTurn
        if (a !is Action.Choose || a.choice != "call") return Reason("call_first", "First the auction: make a call.")
        return if (a.value in legalCalls(s, a.by)) null else Reason("bad_call", "That call isn't allowed now: bid higher than ${lastBid(s)?.let { label(it.second) } ?: "nothing"}, or pass.")
    }

    override fun choosePhase(s: GameState, a: Action.Choose): Pair<GameState, Summary>? {
        if (a.choice != "call") return null
        val calls = calls(s) + (a.by to a.value!!)
        var next = s.withVar(CALLS, calls.joinToString(",") { "${it.first}:${it.second}" })
        val bid = calls.lastOrNull { isBid(it.second) }
        val passes = calls.takeLastWhile { it.second == "P" }.size
        next = when {
            bid == null && passes == 4 ->
                // Passed out: the same dealer deals again.
                deal(next.withVar(RESULT, "Everyone passed, so the cards are dealt again.")).withVar(RESULT, "Everyone passed, so the cards were dealt again.")
            bid != null && passes == 3 -> {
                val strain = bid.second.substring(1)
                val declarer = calls.first { sameSide(s, it.first, bid.first) && isBid(it.second) && it.second.substring(1) == strain }.first
                val doubled = calls.dropWhile { it != bid }.drop(1).filter { it.second != "P" }.lastOrNull()?.second.orEmpty()
                next.withVar(CONTRACT, bid.second + doubled).withVar(DECLARER, declarer).withVar(DUMMY, partner(s, declarer))
                    .withVar(TRUMP, if (strain == "N") null else strain).withVar(PHASE, PLAY).copy(turn = s.nextPlayer(declarer))
            }
            else -> next.copy(turn = next.nextPlayer(a.by))
        }
        return next to Summary("bid", a.by)
    }

    // ------------------------------------------------------------------ dummy

    private fun declarer(s: GameState) = s.vars[DECLARER]
    private fun dummy(s: GameState) = s.vars[DUMMY]
    /** The player who chooses the card for [seat]: dummy's cards are played by the declarer. */
    private fun chooser(s: GameState, seat: String?) = if (seat != null && seat == dummy(s)) declarer(s) else seat

    /** In play, a card from dummy's hand played by the declarer counts as dummy's play. */
    private fun asSeat(s: GameState, a: Action): Action {
        if (s.vars[PHASE] != PLAY || a !is Action.Move || a.by != declarer(s)) return a
        val d = dummy(s) ?: return a
        return if (a.cards.size == 1 && s.zoneOf(a.cards[0])?.id == GameState.handId(d)) a.copy(by = d) else a
    }

    override fun check(state: GameState, action: Action): Reason? {
        if (state.vars[PHASE] == PLAY && action.by == dummy(state) && action is Action.Move)
            return Reason("dummy", "You're dummy this deal: your partner plays your cards.")
        if (state.vars[PHASE] == PLAY && action is Action.Move && action.by == declarer(state) && state.turn == dummy(state) &&
            state.zoneOf(action.cards.firstOrNull() ?: -1)?.id != GameState.handId(dummy(state)!!))
            return Reason("from_dummy", "It's dummy's turn: play one of dummy's cards.")
        return super.check(state, asSeat(state, action))
    }

    override fun after(state: GameState, action: Action, summary: Summary): GameState {
        // The card has left dummy's hand by now: where it came from tells.
        val d = dummy(state)
        val seat = if (state.vars[PHASE] == PLAY && action is Action.Move && d != null && action.by == declarer(state) && summary.from == GameState.handId(d)) action.copy(by = d) else action
        return super.after(state, seat, summary)
    }

    /** After the opening lead, dummy's hand is laid face up. */
    override fun onPlayed(s: GameState, p: String, c: Card): GameState {
        val d = dummy(s) ?: return s
        if (s.vars[SHOWN] != null) return s
        val h = s.handOf(d)!!
        return s.withZone(h.copy(cards = h.cards.map { it.copy(up = true) })).withVar(SHOWN, "1")
    }

    // ------------------------------------------------------------------ scoring

    /** Points for the declaring side (below zero: the defenders score that much). */
    fun score(contract: String, tricks: Int, vul: Boolean): Int {
        val level = contract[0] - '0'
        val strain = contract[1].toString()
        val dbl = when { contract.endsWith("XX") -> 2; contract.endsWith("X") -> 1; else -> 0 }
        val need = level + 6
        if (tricks < need) {
            val down = need - tricks
            if (dbl == 0) return -down * (if (vul) 100 else 50)
            var pen = 0
            for (k in 1..down) pen += when {
                vul -> if (k == 1) 200 else 300
                else -> when (k) { 1 -> 100; 2, 3 -> 200; else -> 300 }
            }
            return -pen * dbl
        }
        val per = if (strain == "C" || strain == "D") 20 else 30
        val mult = when (dbl) { 0 -> 1; 1 -> 2; else -> 4 }
        val trickPts = (level * per + if (strain == "N") 10 else 0) * mult
        var total = trickPts
        total += if (trickPts >= 100) (if (vul) 500 else 300) else 50
        if (level == 6) total += if (vul) 750 else 500
        if (level == 7) total += if (vul) 1500 else 1000
        total += when (dbl) { 1 -> 50; 2 -> 100; else -> 0 }
        val over = tricks - need
        total += over * when (dbl) { 0 -> per; 1 -> if (vul) 200 else 100; else -> if (vul) 400 else 200 }
        return total
    }

    override fun scoreHand(s: GameState): GameState {
        val decl = declarer(s) ?: return s
        val contract = s.vars[CONTRACT]!!
        val tricks = tricksTaken(s, decl) + tricksTaken(s, partner(s, decl)!!)
        val vul = vulnerable(s, decl)
        val pts = score(contract, tricks, vul)
        val need = (contract[0] - '0') + 6
        val side = team(s, decl)
        val scores = s.scores.toMutableMap()
        var next = s
        for (p in s.players) {
            val mine = if (team(s, p.id) == side) maxOf(pts, 0) else maxOf(-pts, 0)
            scores[p.id] = (scores[p.id] ?: 0) + mine
            next = next.withVar("sheet:${p.id}", (s.vars["sheet:${p.id}"].orEmpty().split(",").filter { it.isNotEmpty() } + mine.toString()).joinToString(","))
        }
        val how = when {
            tricks == need -> "made it"
            tricks > need -> "made it with ${tricks - need} extra"
            else -> "went down ${need - tricks}"
        }
        val who = if (pts >= 0) teamOf(s, side) else teamOf(s, 1 - side)
        val line = "${contractLabel(contract)} by ${name(s, decl)}: took $tricks, $how. +${kotlin.math.abs(pts)} to ${who.joinToString(" and ") { name(s, it) }}."
        next = next.copy(scores = scores).withVar(RESULT, line)
        if ((s.vars[ROUND]?.toIntOrNull() ?: 1) >= DEALS) {
            val a = scores[teamOf(s, 0).first()]!!; val b = scores[teamOf(s, 1).first()]!!
            next = next.copy(over = true, winners = if (a == b) s.players.map { it.id } else teamOf(s, if (a > b) 0 else 1))
        }
        return next
    }

    // ------------------------------------------------------------------ what players see and can do

    override fun options(state: GameState, player: String): List<Option> {
        if (state.vars[PHASE] == PLAY && !state.over) {
            if (player == dummy(state)) return emptyList()
            if (player == declarer(state) && state.turn == dummy(state)) {
                val d = dummy(state)!!
                val best = pick(state, d)
                return hand(state, d).map { c ->
                    val why = whyNot(state, d, c)
                    Option("Play", Action.Move(player, listOf(c.id), GameState.TABLE), why == null, why?.message, listOf(c.id), primary = c == best)
                }
            }
        }
        return super.options(state, player)
    }

    override fun optionsPhase(s: GameState, p: String): List<Option> {
        if (s.vars[PHASE] != AUCTION || s.turn != p) return emptyList()
        val legal = legalCalls(s, p)
        val (advice, _) = advise(s, p)
        // A short list: pass and doubles, the cheapest bid in each strain, the games, and the suggested call.
        val bids = legal.filter { isBid(it) }
        val cheapest = strains.mapNotNull { st -> bids.firstOrNull { it.endsWith(st) } }
        val games = listOf("3N", "4H", "4S").filter { it in bids }
        val shown = (legal.filter { !isBid(it) } + (cheapest + games + listOfNotNull(advice.takeIf { isBid(it) })).distinct().sortedBy { rankOf(it) })
        return shown.map { c -> Option(label(c), Action.Choose(p, "call", c), primary = c == advice) }
    }

    override fun hintPhase(s: GameState, p: String): Hint? {
        if (s.vars[PHASE] != AUCTION || s.turn != p) return null
        val (call, why) = advise(s, p)
        return Hint("$why Suggested: ${label(call)}.")
    }

    override fun hint(state: GameState, player: String): Hint? {
        if (state.vars[PHASE] == PLAY && player == declarer(state) && state.turn == dummy(state)) {
            val c = pick(state, dummy(state)!!)
            return Hint("Dummy's turn: you play one of dummy's cards. A good choice: ${cardName(c)}.", listOf(c.id))
        }
        if (state.vars[PHASE] == PLAY && player == dummy(state)) return null
        return super.hint(state, player)
    }

    override fun bot(state: GameState, player: String): Action? {
        if (state.over) return null
        if (state.vars[PHASE] == PLAY) {
            if (player == dummy(state)) return null
            if (state.turn == dummy(state)) return if (player == declarer(state)) Action.Move(player, listOf(pick(state, dummy(state)!!).id), GameState.TABLE) else null
        }
        return super.bot(state, player)
    }

    override fun botPhase(s: GameState, p: String): Action? =
        if (s.vars[PHASE] == AUCTION && s.turn == p) Action.Choose(p, "call", advise(s, p).first) else null

    private fun dealLine(s: GameState, viewer: String?): String {
        val deal = s.vars[ROUND]?.toIntOrNull() ?: 1
        val vul = when (deal) {
            1 -> "nobody vulnerable"
            4 -> "everyone vulnerable"
            else -> if (viewer != null && s.players.any { it.id == viewer }) (if (vulnerable(s, viewer)) "your side vulnerable" else "their side vulnerable") else "${teamName(s, team(s, dealer(s)), viewer)} vulnerable"
        }
        return "Deal $deal of $DEALS, $vul."
    }

    override fun statusPhase(s: GameState, viewer: String?): String {
        if (s.vars[PHASE] != AUCTION) return ""
        val recent = calls(s).takeLast(4).joinToString(", ") { (p, c) -> "${if (p == viewer) "you" else name(s, p)} ${label(c).lowercase().takeIf { c == "P" || c == "X" || c == "XX" } ?: label(c)}" }
        val so = if (recent.isEmpty()) "" else " So far: $recent."
        return "${s.vars[RESULT]?.takeIf { it.startsWith("Everyone") }?.let { "$it " }.orEmpty()}${dealLine(s, viewer)}$so " +
            if (s.turn == viewer) "Your call." else "${name(s, s.turn)} to call."
    }

    override fun status(state: GameState, viewer: String?): String {
        if (state.vars[PHASE] == PLAY && !state.over) {
            val c = state.vars[CONTRACT]!!
            val decl = declarer(state)!!
            val head = "${contractLabel(c)} by ${if (decl == viewer) "you" else name(state, decl)}."
            val d = dummy(state)
            if (state.turn == d) return if (viewer == decl) "$head Play from dummy (${name(state, d)}'s cards)." else "$head ${name(state, decl)} plays from dummy."
            return "$head ${super.status(state, viewer)}"
        }
        return super.status(state, viewer)
    }

    override fun badges(state: GameState): Map<String, String> = state.players.associate { p ->
        p.id to when (state.vars[PHASE]) {
            AUCTION -> calls(state).lastOrNull { it.first == p.id }?.second?.let { label(it) } ?: if (state.turn == p.id) "to call" else if (dealer(state) == p.id) "dealer" else ""
            else -> when (p.id) {
                declarer(state) -> "${label(state.vars[CONTRACT]!!.take(2))} · took ${tricksTaken(state, p.id) + tricksTaken(state, dummy(state)!!)}"
                dummy(state) -> "dummy"
                else -> "took ${tricksTaken(state, p.id)}"
            }
        }
    }.filterValues { it.isNotEmpty() }

    // ------------------------------------------------------------------ play for computer players

    override fun pick(s: GameState, p: String): Card {
        // Declarer's side wants tricks; so do the defenders. Plain good sense from TrickGame.
        return playToWin(s, p)
    }

    // ------------------------------------------------------------------ bidding for computer players and hints

    fun hcp(h: List<Card>) = h.sumOf { when (it.rank) { Rank.ACE -> 4; Rank.KING -> 3; Rank.QUEEN -> 2; Rank.JACK -> 1; else -> 0 }.toInt() }
    private fun len(h: List<Card>, st: String) = h.count { letter(it.suit!!) == st }
    private fun balanced(h: List<Card>): Boolean {
        val ls = listOf("C", "D", "H", "S").map { len(h, it) }
        return ls.none { it < 2 } && ls.count { it == 2 } <= 1
    }
    private fun suitWord(st: String) = when (st) { "C" -> "clubs"; "D" -> "diamonds"; "H" -> "hearts"; "S" -> "spades"; else -> "no trump" }

    /** The call a simple, natural system would make now, and why, in a sentence for the hint. */
    fun advise(s: GameState, p: String): Pair<String, String> {
        val h = hand(s, p)
        val pts = hcp(h)
        val legal = legalCalls(s, p)
        val calls = calls(s)
        val partnerId = partner(s, p)!!
        val myBids = calls.filter { it.first == p && isBid(it.second) }.map { it.second }
        val partnerBids = calls.filter { it.first == partnerId && isBid(it.second) }.map { it.second }
        val firstBid = calls.firstOrNull { isBid(it.second) }
        val count = "You have $pts high-card points."
        fun pass(why: String) = "P" to "$count $why"
        /** [bid] if it's allowed, else the same strain one level up, else pass. */
        fun bid(b: String, why: String): Pair<String, String> {
            if (b in legal) return b to "$count $why"
            val up = bidOfRank(rankOf(b) + 5).takeIf { rankOf(b) + 5 < 35 }
            return if (up != null && up in legal && up[0] <= '4') up to "$count $why" else pass("The bidding is already too high for that, so pass.")
        }
        val bal = balanced(h)
        val longMajor = listOf("S", "H").filter { len(h, it) >= 5 }.maxByOrNull { len(h, it) * 10 + if (it == "S") 1 else 0 }
        val longest = listOf("S", "H", "D", "C").maxBy { len(h, it) * 10 + listOf("C", "D", "H", "S").indexOf(it) }

        // Opening the bidding.
        if (firstBid == null) {
            return when {
                pts in 20..21 && bal -> bid("2N", "With 20 or 21 points and no short suit, open 2NT.")
                pts in 15..17 && bal -> bid("1N", "With 15 to 17 points and no short suit, open 1NT.")
                pts >= 12 && longMajor != null -> bid("1$longMajor", "With 12 or more and five ${suitWord(longMajor)}, open 1 of them.")
                pts >= 12 -> { val m = if (len(h, "D") > len(h, "C") || (len(h, "D") == len(h, "C") && len(h, "D") >= 4)) "D" else "C"; bid("1$m", "With 12 or more and no five-card major, open your longer minor.") }
                else -> pass("Fewer than 12 points: pass.")
            }
        }

        val partnerOpened = firstBid.first == partnerId
        // Answering partner's opening.
        if (partnerOpened && myBids.isEmpty()) {
            val open = partnerBids.first()
            val st = open.substring(1)
            if (pts < 6 && !(open == "2N" && pts >= 4)) return pass("Under 6 points: pass and let your partner play it.")
            return when {
                open == "1N" -> when {
                    pts <= 7 && longMajor != null -> bid("2$longMajor", "Partner has 15 to 17. With five ${suitWord(longMajor)} and few points, play in 2 of them.")
                    pts <= 7 -> pass("Partner has 15 to 17; with you that's not enough for game.")
                    pts <= 9 -> bid("2N", "Partner has 15 to 17. With 8 or 9 you might have game: invite with 2NT.")
                    pts >= 18 -> bid("6N", "Partner has 15 to 17; with 18 more that's enough for a slam.")
                    len(h, "S") >= 6 -> bid("4S", "Together you have game values and plenty of spades: bid 4♠.")
                    len(h, "H") >= 6 -> bid("4H", "Together you have game values and plenty of hearts: bid 4♥.")
                    else -> bid("3N", "Partner has 15 to 17; with 10 or more you have the 25 for game: bid 3NT.")
                }
                open == "2N" -> when {
                    len(h, "S") >= 6 -> bid("4S", "Partner has 20 or 21: game in spades.")
                    len(h, "H") >= 6 -> bid("4H", "Partner has 20 or 21: game in hearts.")
                    else -> bid("3N", "Partner has 20 or 21, so with 4 or more you have game: bid 3NT.")
                }
                (st == "H" || st == "S") && len(h, st) >= 3 -> when {
                    pts <= 9 -> bid("2$st", "Three or more ${suitWord(st)} with your partner's five: raise to 2.")
                    pts <= 12 -> bid("3$st", "A fit in ${suitWord(st)} and 10 to 12 points: invite game with 3.")
                    else -> bid("4$st", "A fit in ${suitWord(st)} and 13 or more: bid game.")
                }
                st == "H" && len(h, "S") >= 4 -> bid("1S", "Show your four spades at the one level.")
                st == "C" || st == "D" -> when {
                    len(h, "H") >= 4 && len(h, "H") >= len(h, "S") -> bid("1H", "Show your four hearts first.")
                    len(h, "S") >= 4 -> bid("1S", "Show your four spades.")
                    len(h, st) >= 5 && pts <= 9 -> bid("2$st", "Support your partner's ${suitWord(st)}.")
                    len(h, st) >= 5 && pts <= 12 -> bid("3$st", "Good support for ${suitWord(st)} and 10 to 12 points.")
                    pts <= 10 -> bid("1N", "6 to 10 points and no major to show: 1NT.")
                    pts <= 12 -> bid("2N", "11 or 12 points: invite with 2NT.")
                    else -> bid("3N", "13 or more with your partner's opening is game: 3NT.")
                }
                else -> when { // partner opened a major we can't support
                    pts <= 10 -> bid("1N", "No support for your partner's suit and 6 to 10 points: 1NT.")
                    pts <= 12 && len(h, longest) >= 5 -> bid("2$longest", "Show your long ${suitWord(longest)}.")
                    pts <= 12 -> bid("2N", "11 or 12 points: invite with 2NT.")
                    else -> bid("3N", "13 or more with your partner's opening is game: 3NT.")
                }
            }
        }

        // The other side opened and ours hasn't bid: overcall with a good five-card suit.
        if (!partnerOpened && myBids.isEmpty() && partnerBids.isEmpty() && firstBid.first != p) {
            if (pts in 15..18 && bal) return bid("1N", "They opened; with 15 to 18 and no short suit, overcall 1NT.")
            val five = listOf("S", "H", "D", "C").filter { len(h, it) >= 5 }.maxByOrNull { len(h, it) * 10 + listOf("C", "D", "H", "S").indexOf(it) }
            if (five != null && pts >= 10) {
                val b = legal.firstOrNull { isBid(it) && it.endsWith(five) }
                if (b != null && b[0] <= '2') return b to "$count They opened; overcall your five ${suitWord(five)}."
            }
            return pass("They opened and you have nothing special to show: pass.")
        }

        // Later in the auction: add up the points and look for a fit.
        val partnerPts = partnerBids.firstOrNull()?.let { b ->
            when {
                partnerOpened -> when (b) { "1N" -> 16; "2N" -> 20; else -> 13 }
                b == "1N" -> 8; b == "2N" -> 11; b == "3N" -> 14
                b[0] == '1' -> 9
                b.substring(1) in myBids.map { it.substring(1) } -> if (b[0] == '2') 8 else if (b[0] == '3') 11 else 13
                else -> 11
            }
        } ?: 0
        if (partnerBids.isEmpty()) return pass("Your partner hasn't bid, so there's no reason to go higher.")
        val total = pts + partnerPts
        // Fits: a suit partner raised (theirs and mine), or one they bid where I have support.
        val fit = listOf("S", "H", "D", "C").firstOrNull { st ->
            val theyBid = partnerBids.any { it.endsWith(st) }; val iBid = myBids.any { it.endsWith(st) }
            (theyBid && iBid) || (theyBid && len(h, st) >= (if (partnerOpened && (st == "H" || st == "S")) 3 else 4))
        }
        val strain = when {
            fit == "H" || fit == "S" -> fit
            bal || fit == null -> "N"
            else -> if (total >= 25) "N" else fit
        }
        val game = when (strain) { "N" -> "3N"; "H", "S" -> "4$strain"; else -> "5$strain" }
        val last = lastBid(s)!!
        val ours = sameSide(s, last.first, p)
        return when {
            total >= 33 -> bid("6$strain", "Together you have about $total points: enough for a slam.")
            total >= 25 && !(ours && rankOf(last.second) >= rankOf(game)) -> bid(game, "Together you have about $total points: bid game in ${suitWord(strain)}.")
            ours -> pass("Your side's contract is about right for about $total points between you: pass.")
            total >= 20 && strain != "N" -> { val b = legal.firstOrNull { isBid(it) && it.endsWith(strain) }; if (b != null && b[0] <= '3') b to "$count Compete in your side's ${suitWord(strain)}." else pass("Too high to compete: pass.") }
            else -> pass("Not enough between you to go higher: pass.")
        }
    }
}
