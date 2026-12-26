# Five suits and a rummy template

Status: **approved and built 2026-12-26** (format 1.7, [jcdx-format.md](jcdx-format.md) section 13.14, which is the one
to follow). Kept for the review history.
Asked for by players: "5 Crowns".

## 1. The game

Five Crowns is a published game: its name and card art belong to its makers, so ours gets its own, as with
Switcheroo and Ladder Rummy. The rules underneath are those of **Three Thirteen**, a traditional rummy, played with a
fifth suit. Its name: **5-Star Rummy**.

- Two five-suit decks of 3 to king, with six jokers: 116 cards. 2 to 7 players.
- Eleven rounds. Three cards each in the first, one more every round, thirteen in the last.
- The rank that matches the number of cards dealt is wild that round (3s, then 4s, up to kings). Jokers always are.
- Draw one, discard one. Sets are three or more of a rank, runs three or more in one suit.
- Go out by melding your whole hand with one card to discard. Everyone else gets one more turn, then melds what they can.
- Cards left over count against you: their number, jack 11, queen 12, king 13, this round's wild 20, joker 50.
- After the kings, the lowest total wins.

## 2. The fifth suit

None of our decks has five suits: Switcheroo has four colors, and the tarot has four suits and the trumps. So the
standard deck gains **stars**, in purple, which stays apart from black, red, and the green and blue of four-color suits.

![Jack, queen and king of stars](images/five-suits-preview.webp)

- A five-suit table shows its five suits in five colors from the start (spades black, hearts red, clubs green,
  diamonds blue, stars purple), whatever the four-color setting says, because runs stay in one suit.
- Pips, index and large print are drawn by both clients from the star that `design/cards.json` already has.
- The courts are Chris Aguilar's figures with the corner marks changed and red turned purple. LGPL-3.0-or-later allows
  that; the credit line says they were changed, and the script that makes them is in the repository.

In code it is a real suit: `Suit.STARS` in core, sent as `"T"`. "Every suit" in today's games comes to mean the usual
four. Older clients don't know the suit, so this is **protocol 6**; web guests get it from the host as always, and an
Android guest on an older version is asked to update, as at earlier protocol changes.

## 3. How it ships

All new games are downloads, so this is a pack on a new template, **`rummy@1`**, the one planned for Gin Rummy and
Canasta. Building it for this game first means Gin comes nearly free afterward. Parts: decks by number of players, cards
per round, wild cards, sets and runs, how a round ends, and scoring. Format 1.7 adds the template and a
`builtin:five-suit` deck. Its parts are in section 4.

The table uses the melds layout from Ladder Rummy, including dropping cards onto melds.

## 4. The parts of `rummy@1`

A pack says `"format": "1.7"`, lists `rules:rummy@1` in `requires`, and gives `players`. No scripting, as with the other
templates: the app keeps the rules, checks the melds, and runs computer players and hints.

```json
{ "mode": "rules", "template": "rummy@1", "decks": [{ "deck": "builtin:five-suit" }],
  "players": { "min": 2, "max": 7 },
  "parts": {
    "deck":  { "copies": 2, "jokers": 6, "remove": [{ "rank": ["A", "2"] }] },
    "hands": { "from": 3, "to": 13 },
    "wild":  { "jokers": true, "rank": "hand-size" },
    "melds": { "set": 3, "run": 3, "suited": true, "real": 1 },
    "out":   { "kind": "whole-hand", "last-turns": true },
    "score": { "values": { "J": 11, "Q": 12, "K": 13 }, "wild": 20, "joker": 50 } } }
```

That is 5-Star Rummy.

| Part | Settings | Default |
|---|---|---|
| `deck` | `copies` of the deck (1 to 4), a number or by players (`{"2": 1, "5": 2}`, as in `deal`). `jokers`: how many in all, 0 to 12. `remove`: selectors (13.2) of cards left out. | 1, 0, none |
| `hands` | Cards dealt: `cards`, the same every round; or `from` and `to`, one more (or fewer) each round. Refused when the largest hand leaves fewer than 10 cards in the deck. | `cards` 10 |
| `wild` | `jokers`: jokers are wild. `rank`: a rank that is always wild (`"2"`), or `"hand-size"`: the rank with the number of cards dealt (11 jack, 12 queen, 13 king). | jokers, none |
| `melds` | `set` and `run`: the fewest cards in each, 3 to 5, or 0 for not allowed. `suited`: runs stay in one suit. `real`: the fewest cards in a meld that aren't wild. | 3, 3, `true`, 2 |
| `out` | `kind` `"whole-hand"`: you go out when all your cards but the discard are in melds. `last-turns`: everyone else then gets one more turn. | `false` |
| `score` | `values` by rank, as in shedding; a rank not listed counts its number. `wild` and `joker`: what those cost instead. `goal`: points that end the game, or `rounds`; with neither, it ends after the last hand size. Lowest total wins. | ace 1, J Q K 10, joker 25 |

`builtin:five-suit` is ace to king in five suits, 65 cards. An ace is low in runs.

## 5. How it plays on screen

People find their own melds (decided 2026-12-26; may change after play testing).

- **Meld:** select cards in your hand and tap Meld. If they make a set or run they stay together in your hand, marked as
  one; if not, the app says why. Tap a meld and Split to take it apart. Only you see this until you lay down.
- **Go out** lights up when every card but one is in a meld. That last card is your discard, and your melds go on the
  table.
- **Last turns:** everyone else draws, melds what they can and discards. Their melds then go on the table, and every card
  not in one counts, also if it could have been melded.
- **Hints** (when on) point out a meld you're holding but haven't made, before you discard. The app needs that search for
  computer players anyway, so melding automatically later would be a small change.
- The table uses the melds layout: folded when crowded, hold to open.
- This round's wild rank is in the status line, and wild cards have a small star on the corner.

## 6. Decided 2026-12-26

1. At least one real card in each meld (`"real": 1`).
2. People make their own melds; see section 5.
3. Version 1 has going out with the whole hand only. Gin's knocking and Canasta's partners and piles come with those
   games, each with its own review.
