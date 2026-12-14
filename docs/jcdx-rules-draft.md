# Rule templates for `.jcdx` packs: draft for review

Status: **reviewed; the six questions are answered (section 8, 2026-12-13).** Waiting for final approval before it
becomes format 1.1 in [jcdx-format.md](jcdx-format.md), adding to 1.0 without changing any 1.0 pack. Section 13 of
that file gave the preview; this is the full proposal for the first template, **shedding**.

## 1. The idea

A freestyle game (1.0) lets players do anything; the table only keeps hands private. A **rules** game picks a
**template**, a family of games the app knows how to run, and sets it up from **parts**: each part is a closed list of
choices with a few settings. The app then keeps the rules: it refuses moves that aren't allowed and says why, runs the
turns, deals the next round, keeps the score, plays computer players, and offers hints, as it does for its built-in games.

There is no scripting: a pack can only choose from what the template offers. That keeps packs safe and small, and
means a game made today still plays the same in later versions of the app.

## 2. What changes in the file

- `manifest.json`: `"format": "1.1"`, and `requires` lists the template, such as `["rules:shedding@1"]`.
- `game.json`: `"mode": "rules"`, `"template": "shedding@1"`, and `"parts"`. `decks`, `deal`, `zones` and `tokens`
  work as in 1.0. `turns` and `score` are replaced by the template's own parts.
- An app with only 1.0 already refuses such a pack with "This pack needs a newer Just Cards" (it checks both `mode` and
  `requires`). Nothing else in the 1.0 format changes.

One small addition to 1.0's `deal`, useful for freestyle games too:

```json
{ "to": "hands", "count": { "2": 7, "3-4": 6, "5+": 5 } }
```

`count` may give different numbers by how many players there are. It works in freestyle games as well as rules games
(decision 2). A pack that uses it says `"format": "1.1"`, so an app with only 1.0 refuses it instead of misreading it.

## 3. Choosing cards: selectors

Parts often say "these cards". A **selector** picks them by the deck's own ids:

```json
{ "rank": "8" }                       // every 8
{ "rank": ["skip", "draw2"] }         // a pack's own ranks
{ "suit": "hearts", "rank": "Q" }     // the queen of hearts
{ "card": ["swap"] }                  // particular cards by id (pack decks)
{ "joker": true }                     // jokers
```

All the fields given must match. In a pack deck, `suit` and `rank` are the deck's ids; in the built-in decks they are
the usual ones (`S H D C`, `A 2 … 10 J Q K`).

## 4. The shedding template (`shedding@1`)

Games where you play cards from your hand onto a pile by matching it, and the first out wins: Crazy Eights, and our
Switcheroo, and many family games.

```json
{
  "mode": "rules",
  "template": "shedding@1",
  "decks": [{ "deck": "builtin:standard" }],
  "deal": [{ "to": "hands", "count": { "2": 7, "3+": 5 } }],
  "parts": {
    "start":  { "turnUp": 1, "notWith": [{ "rank": "8" }] },
    "match":  { "by": ["suit", "rank"] },
    "draw":   { "count": 1, "thenMayPlay": true, "mayDrawInstead": true },
    "cards":  [
      { "cards": { "rank": "8" }, "wild": true, "effects": [{ "effect": "choose-suit" }] }
    ],
    "score":  { "kind": "cards-left" },
    "announce": { "at": 1, "text": "1 card!" }
  }
}
```

That is all of Crazy Eights. The parts:

| Part | Settings | Default |
|---|---|---|
| `start` | `turnUp`: cards turned up to start the pile (0 or 1). `notWith`: selectors of cards that can't start it (they go back in the deck and another is turned). | `turnUp` 1 |
| `match` | `by`: any of `"suit"`, `"rank"`. A card may be played if it matches the top card in any listed way, or is wild. After a wild, the called suit takes the place of the top card's. | `["suit", "rank"]` |
| `draw` | `count`: how many to draw when you can't play (a number, or `"until-playable"`). `thenMayPlay`: you may play the drawn card if it fits. `mayDrawInstead`: you may draw even when you could play. | 1, true, true |
| `cards` | Special cards: a list of `{ "cards": selector, "wild": bool, "effects": [...] }`. The first entry that matches a played card applies. | none |
| `stack` | `{ "effects": ["draw"] }`: a player told to draw may instead play a card with the same effect, passing the total on. | off |
| `score` | `kind`: `"none"`, `"cards-left"` (each player's cards in hand; lowest wins), or `"points"` (the winner scores the values of everyone's cards left; `values` can map ranks to points, otherwise each rank's `value`). Rounds: `goal` plays rounds until someone reaches it; `rounds` plays that many rounds and then the best total wins (lowest for `"cards-left"`, highest for `"points"`). Give one of them, or neither for a single round. | `"cards-left"`, one round |
| `announce` | A badge by a player's name when they have `at` cards left, with `text`. | `at` 1, "1 card!" |
| `refill` | When the deck runs out, the pile (all but its top card) is shuffled into a new deck. Always on in 1.1. | on |

**Effects** (closed list for `shedding@1`):

| Effect | What it does |
|---|---|
| `skip` | The next player misses their turn. |
| `reverse` | Play goes the other way. With two players it works like `skip` (setting `"twoPlayers": "skip"` or `"none"`). |
| `draw` | `count`: the next player draws that many and misses their turn (unless `stack` lets them pass it on). |
| `choose-suit` | The player who played it calls the suit (or colour, in a pack deck) to follow. |
| `swap-hands` | The player who played it trades hands with a player they choose. |
| `play-again` | The same player takes another turn. |
| `everyone-draws` | `count`: every other player draws that many. |
| `pass-hands` | Everyone passes their whole hand to the next player: `"direction"`: `"left"`, `"right"`, or `"play"` (the way play is going, the default). |
| `discard-matching` | The player who played it also discards every card in their hand of the same suit (or colour) as the card just played, onto the pile. After `choose-suit`, the called suit is used. If that empties their hand, they're out as usual. |

Effects run in the order given, so `[{ "effect": "choose-suit" }, { "effect": "draw", "count": 4 }]` is a wild draw
four.

**What the template gives for free:** turn order with the seating circle and direction; the table layout (deck, pile,
hands); "why not" messages from the deck's own names ("That doesn't match the Red 7 or the called colour, Blue");
computer players (they play the same way as in Switcheroo: get rid of action cards at the right time, keep wilds
for later, call the colour they hold most of); hints; the turn sound and win/lose cues; rounds and the score sheet.

## 5. Our built-in games as examples

Switcheroo written as a pack (for its own deck as a pack deck):

```json
"parts": {
  "start":  { "turnUp": 1, "notWith": [{ "rank": ["skip", "reverse", "draw2", "wild", "wild4", "swap"] }] },
  "match":  { "by": ["suit", "rank"] },
  "cards":  [
    { "cards": { "rank": "skip" },    "effects": [{ "effect": "skip" }] },
    { "cards": { "rank": "reverse" }, "effects": [{ "effect": "reverse", "twoPlayers": "skip" }] },
    { "cards": { "rank": "draw2" },   "effects": [{ "effect": "draw", "count": 2 }] },
    { "cards": { "rank": "wild" },  "wild": true, "effects": [{ "effect": "choose-suit" }] },
    { "cards": { "rank": "wild4" }, "wild": true, "effects": [{ "effect": "choose-suit" }, { "effect": "draw", "count": 4 }] },
    { "cards": { "rank": "swap" },  "wild": true, "effects": [{ "effect": "choose-suit" }, { "effect": "swap-hands" }] }
  ],
  "score": { "kind": "cards-left" }
}
```

Plan: the template is built so that Crazy Eights and Switcheroo, written this way, play exactly as the built-in games
do; a test plays both side by side over many shuffles and compares every move. The two JSON versions then go in the
gallery as examples to copy from.

## 6. In the deck builder

The Game tab gets a choice at the top: **Freestyle** or **Shedding**. Shedding shows the parts as a form: matching
checkboxes, the draw rule, a list of special cards (pick cards, tick wild, add effects from a menu), stacking, scoring
and the badge. "Start from Crazy Eights" and "Start from Switcheroo" fill it in.

## 7. Later templates

In order, each from games we already have: **trick-taking** (Hearts, Spades, Euchre: trumps, following suit, bidding
kinds, points per card), **collecting** (Go Fish: asking, books), **rummy** (Ladder Rummy: sets, runs, goals). Each gets
its own draft like this one.

## 8. Questions for review, and the decisions

Decided 2026-12-13 (the recommendation for each was accepted):

1. **One version per template.** New effects or parts make `shedding@2`; packs don't list effects one by one.
   Simpler for authors and the builder, and 1.0 already refuses unknown requirements cleanly.
2. **Deal counts by players in freestyle games too**, as part of 1.1 (section 2).
3. **"Last card" is only the badge in `shedding@1`.** A call with a "Catch!" button, a time limit and a fair first-tap
   between phones waits for a later version; people at the table can call it out loud.
4. **Two effects added:** `pass-hands` and `discard-matching` (section 4). "Next card must be higher" belongs in a
   different template. More effects wait for `shedding@2`, when people ask for them.
5. **Scoring is enough, plus a fixed number of rounds** (`rounds`, section 4), for "play five rounds, best total wins".
6. **Crazy Eights and Switcheroo stay built in.** Their JSON versions go in the gallery as examples, with a test that
   plays each against the built-in game over many shuffles and checks every move matches (section 5).

The questions as asked:


1. **Format 1.1 and `shedding@1`.** New effects later would make `shedding@2` (an older app refuses packs that use it),
   rather than listing each effect in `requires`. Simpler for authors, a little coarser. OK?
2. **Deal counts by players** (`{"2": 7, "3+": 5}`): add it to freestyle games too in 1.1?
3. **Calling "last card".** `shedding@1` only shows a badge. A real call with a penalty for forgetting (someone has to
   catch you) needs a "Catch!" button for everyone and a time limit. Leave it for later, or include it now?
4. **Effect list.** Anything to add before it's fixed: for example "pass your hand left", "discard all of one suit",
   "the next player must play a higher card"? (The last one isn't matching any more and would be a different template.)
5. **Scoring.** Is "cards left, lowest wins" plus "points to the winner, up to a goal" enough for a first version?
6. **Built-in games as packs.** Should Crazy Eights and Switcheroo stay built in (they would), with the JSON versions only
   as gallery examples? Or should the built-in versions become template games underneath (less code to keep, but a
   bigger change to games people already play)?
