// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

/**
 * What each tarot card "says", for the reading game: our own light-hearted lines, written for this app. The major
 * arcana have one each way up; the suit cards are built from what the suit is about and what the rank is about.
 * For fun only: the app says so wherever a reading is shown.
 */
object TarotMeanings {
    private val majors = listOf(
        "Take the leap. Pack light, look up, and enjoy not knowing where the road goes." to "Look before you leap. A little planning now saves a tumble later.",
        "You have every tool you need on the table. Pick one up and make something happen." to "Lots of talk, not much doing. Check whether someone (maybe you) is bluffing.",
        "Be quiet and listen. You already know more than you're letting on." to "You're ignoring a hunch. Turn the noise down and hear it out.",
        "Something is growing nicely. Feed it, water it, and let it take its time." to "You've been looking after everyone but yourself. Your turn.",
        "Bring some order to the chaos. A plan and a firm hand will get this done." to "Too many rules, too little give. Loosen your grip a bit.",
        "There's wisdom in the way things are usually done. Ask someone who's been there." to "The usual way isn't working for you. It's fine to write your own rules.",
        "A choice of the heart. Pick what you truly love, not what looks best on paper." to "Something is out of tune between you and someone close. Talk it through.",
        "Full speed ahead. Hold the reins steady and you'll get where you're going." to "Pulling in two directions at once. Pick one and the wheels will turn.",
        "Gentle strength wins this one. Patience tames what force can't." to "Doubting yourself? You're tougher than you feel today.",
        "Step back from the crowd for a while. The answer comes when it's quiet." to "Alone a bit too long? Someone would love to hear from you.",
        "Round and round it goes. Luck is turning, so be ready when it lands." to "A bumpy spin. Hang on: wheels keep turning, and this part passes.",
        "Fair is fair. Be honest and things will balance out." to "Something feels lopsided. Own your part, and ask others to own theirs.",
        "Hang tight and look at it upside down. A new angle changes everything." to "Stuck waiting for something to change? It may be up to you to move.",
        "One chapter closes so another can open. Out with the old, in with the new." to "Holding on to something that's already over. It's all right to let it go.",
        "A little of this, a little of that. Balance and moderation are your friends." to "Too much of one thing. Mix it up and find the middle again.",
        "What has its hooks in you? Name it, and it loosens its grip." to "Breaking free of a bad habit. The chains were looser than they looked.",
        "A sudden shake-up. It's noisy, but it clears the way for something better." to "Dodging a change you know is coming. Better to meet it halfway.",
        "Hope is back. Make a wish, then do one small thing toward it." to "Feeling a bit dim? Your light hasn't gone out, it's just behind a cloud.",
        "Things aren't quite what they seem. Trust your instincts while it's misty." to "The fog is lifting. What confused you is about to make sense.",
        "Sunshine and good news. Enjoy it, share it, soak it up." to "A cloud over the sun, but only for a moment. Keep your chin up.",
        "A wake-up call. Time to rise, take stock and start fresh." to "Being too hard on yourself. Forgive the old mistake and move on.",
        "All the pieces come together. Take a bow, then pick your next adventure." to "Nearly there. One loose end to tie up before the finish line.",
    )

    private val suitArea = mapOf(
        "wands" to "your plans and ambitions",
        "cups" to "your feelings and friendships",
        "swords" to "your thoughts and words",
        "pentacles" to "money, work and home",
    )

    /** For each rank: upright and reversed, with {area} for what the suit is about. */
    private val ranks = mapOf(
        "ace" to ("A fresh start in {area}. Say yes to it." to "A new start in {area} is stalling. Give it a nudge."),
        "2" to ("A choice in {area}. Weigh both sides, then pick one." to "Stuck between two options in {area}. Any choice beats none."),
        "3" to ("Things grow in {area}, especially with a little help from friends." to "Too many cooks in {area}. Agree on who does what."),
        "4" to ("Steady ground in {area}. A good moment to rest and enjoy it." to "Restless about {area}. Stability is nice, but don't get stuck."),
        "5" to ("A bump in the road for {area}. It stings, but it won't last." to "Getting over a setback in {area}. Things are looking up."),
        "6" to ("Kindness and give-and-take in {area}. What goes around comes around." to "Something feels uneven in {area}. Make sure it's fair both ways."),
        "7" to ("Hold your ground in {area}. Patience pays off." to "Second-guessing {area}. Trust the work you've already done."),
        "8" to ("Things move fast in {area}. Keep up and keep going." to "A slowdown in {area}. Use the pause to catch your breath."),
        "9" to ("Almost there with {area}. One more push." to "Tired of {area}? Lean on someone for the last stretch."),
        "10" to ("A full circle in {area}. Enjoy what you've built." to "Carrying too much in {area}. Put something down."),
        "page" to ("News or a new idea about {area}. Be curious." to "An idea about {area} isn't quite ready. Give it time."),
        "knight" to ("Charging ahead in {area}. Bold is good, but watch the corners." to "Rushing {area}. Slow down before you trip."),
        "queen" to ("Warmth and wisdom in {area}. Look after it and it looks after you." to "Running on empty in {area}. Care for yourself first."),
        "king" to ("Mastery in {area}. You know what you're doing, so lead." to "Holding {area} too tightly. Let others have a say."),
    )

    /** The line for the card with tarot [face] ("tarot/major-16", "tarot/cups-knight"), one way up or the other. */
    fun line(face: String, reversed: Boolean): String {
        val key = face.removePrefix("tarot/")
        if (key.startsWith("major-")) {
            val (up, down) = majors[key.removePrefix("major-").toInt()]
            return if (reversed) down else up
        }
        val suit = key.substringBefore("-")
        val (up, down) = ranks.getValue(key.substringAfter("-"))
        return (if (reversed) down else up).replace("{area}", suitArea.getValue(suit))
    }
}
