// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui.table

import androidx.compose.ui.geometry.Rect
import io.github.amruthwo.justcards.core.Action
import io.github.amruthwo.justcards.core.BlanksGame
import io.github.amruthwo.justcards.core.Engine
import io.github.amruthwo.justcards.core.GameState
import io.github.amruthwo.justcards.core.Outcome
import io.github.amruthwo.justcards.core.Player
import io.github.amruthwo.justcards.core.BlanksParts
import io.github.amruthwo.justcards.core.TextCards
import io.github.amruthwo.justcards.core.Views
import io.github.amruthwo.justcards.ui.Design
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import kotlin.math.min

/**
 * Say What? at every screen size, seated and as the table: every card on screen, nothing overlapping, and the words
 * on the cards big enough to read. Words are measured as 32/250 of the card's width: the family deck's cards all fit
 * whole words at TEXT.keep (32) or larger (the web test measures the drawn words: 34 at the smallest). Prints what it
 * measured. Mirrors tools/webtest/blanks.py.
 */
class BlanksLayoutTest {
    companion object {
        @BeforeClass @JvmStatic fun design() {
            val dir = listOf(File("assets/design"), File("src/main/assets/design"), File("../design")).first { File(it, "cards.json").exists() }
            Design.loadFrom(File(dir, "cards.json").readText(), File(dir, "themes.json").readText())
        }

        data class Screen(val name: String, val w: Float, val h: Float, val d: Float, val small: Boolean = false)
        val screens = listOf(
            Screen("S24 upright", 412f, 790f, 2.625f),
            Screen("S24 on its side", 820f, 390f, 2.625f),
            Screen("S23 upright", 360f, 700f, 3f, small = true),
            Screen("small phone upright", 360f, 600f, 2f, small = true),
            Screen("tablet upright", 800f, 1180f, 2f),
            Screen("tablet on its side", 1280f, 720f, 2f),
            Screen("table screen", 1920f, 1000f, 1f),
        )
    }

    /** Say What? with its family deck (read from design/say-what.txt, as the gallery pack is made from it). */
    private val sayWhat by lazy {
        val txt = listOf(File("../design/say-what.txt"), File("design/say-what.txt")).first { it.exists() }.readText()
        BlanksGame("say-what", "Say What?", "", emptyList(), BlanksParts(mix = true)) { TextCards.parse(txt) }
    }

    private fun GameState.ok(a: Action): GameState = when (val o = Engine.apply(this, a, sayWhat)) { is Outcome.Applied -> o.state; is Outcome.Rejected -> error("$a: ${o.reason}") }

    /** A table of [n] with a prompt taking [picks]; "play" (half have answered), "judge" (turned over) or "scored". */
    private fun table(n: Int, picks: Int, moment: String): GameState {
        val ps = listOf(Player("me", "Me")) + (2..n).map { Player("p$it", "Player $it") }
        // Turn the table so "me" isn't the judge, and find a deal whose prompt takes [picks].
        val seed = (1L..500L).first { seed -> TextCards.picks(sayWhat.prompt(sayWhat.setup(seed, ps.drop(1) + ps.take(1)))!!) == picks }
        var s = sayWhat.setup(seed, ps.drop(1) + ps.take(1))
        val judge = sayWhat.judge(s)!!
        val answering = s.players.map { it.id }.filter { it != judge }
        val who = if (moment == "play") answering.take(answering.size / 2) else answering
        for (p in who) s = s.ok(Action.Move(p, s.handOf(p)!!.cards.take(picks).map { it.id }, BlanksGame.played(p)))
        if (moment != "play") s = s.ok(Action.Choose(judge, "show"))
        if (moment == "scored") s = s.ok(Action.Choose(judge, "winner", "1"))
        return s
    }

    @Test fun everyScreen() {
        val report = StringBuilder()
        val problems = mutableListOf<String>()
        val aspect = Design.tokens.layout.cardAspect
        for (sc in screens) for (seated in listOf(true, false)) for ((n, picks) in listOf(5 to 1, 9 to 2)) for (moment in listOf("play", "judge", "scored")) {
            val s = table(n, picks, moment)
            val me = if (seated) "me" else "screen"
            val d = sc.d; val w = sc.w * d; val h = sc.h * d
            val game = Views.of(s, me, game = sayWhat).game!!
            val (slots, a) = TableLayout(w, h, d, me).layout(s, emptySet(), game)
            val what = "${sc.name}, ${if (seated) "seated" else "the table"}, $n players, $moment"
            fun dp(px: Float) = px / d
            val rects = slots.mapValues { (_, sl) -> Rect(sl.x, sl.y, sl.x + sl.width, sl.y + sl.width * aspect) }
            // On screen (the hand while judging peeks up from the bottom edge by design).
            for ((id, r) in rects) {
                val inHand = slots[id]!!.zone.startsWith("hand:")
                val bottom = if (inHand && moment != "play") h + r.height * 0.6f else h + 1f
                if (r.left < -1f || r.top < -1f || r.right > w + 1f || r.bottom > bottom) problems += "$what: card $id in ${slots[id]!!.zone} off screen ($r)"
            }
            // Groups and played slots and the prompt clear of each other and of the hand.
            val boxes = a.extra.filterKeys { it != "drop" } + ("hand" to a.hand)
            for ((k1, r1) in boxes) for ((k2, r2) in boxes) if (k1 < k2 && r1.width > 0 && r2.width > 0 && r1.overlaps(r2) &&
                r1.intersect(r2).let { it.width > 2 && it.height > 2 }) problems += "$what: $k1 overlaps $k2"
            // Seat names along the top, clear of the middle.
            for ((pid, r) in a.seats) if (r.bottom > a.table.top + 1f) problems += "$what: seat $pid over the middle"
            // Words: the smallest a text card draws is TEXT.min (20) of 250 card units.
            fun words(zone: (String) -> Boolean) = slots.values.filter { zone(it.zone) }.minOfOrNull { dp(it.width) * 32f / 250f } ?: 99f
            val hand = words { it == "hand:me" }; val prompt = words { it == "prompt" }; val answers = words { it.startsWith("group:") }
            val crowded = moment != "play" && (a.extra.keys.count { it.startsWith("group:") } >= 8 && picks >= 2) && min(sc.w, sc.h) < 600f
            val needHand = if (sc.small) 8.5f else 9.5f
            val needAnswers = if (crowded) (if (sc.small) 6.5f else 8f) else if (sc.small) 9f else 10.5f
            if (seated && moment == "play" && hand < needHand) problems += "$what: hand words %.1fdp (want $needHand)".format(hand)
            if (moment != "play" && answers < needAnswers) problems += "$what: answer words %.1fdp (want $needAnswers)".format(answers)
            if (prompt < 9f) problems += "$what: prompt words %.1fdp (want 9)".format(prompt)
            report.appendLine("%-40s hand %5.1fdp  prompt %5.1fdp  answers %5.1fdp  (smallest words)".format(what, if (seated) hand else 0f, prompt, if (answers == 99f) 0f else answers))
        }
        println(report)
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }
}
