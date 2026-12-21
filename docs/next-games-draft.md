# The next games: Palace and Fan Tan (`beating@1`, `sevens@1`): draft for review

Status: **approved 2026-12-20, all six recommendations (Palace and Fan Tan first; 2 resets, 10 burns, four of a
kind burns; last one holding cards loses; Fan Tan with chips; the 7 of diamonds starts; build in a fresh session).**
Built 2026-12-20 (jcdx-format.md 1.5, sections 13.12 and 13.13). It went into
[jcdx-format.md](jcdx-format.md) as format 1.5, sections 13.12 and 13.13.

## 1. The batch

Six games are on Coming soon: Palace, Fan Tan, Spite and Malice, Gin Rummy, Canasta and Cribbage. They fall into
five different shapes, so they come in batches:

| Batch | Games | Template | Size |
|---|---|---|---|
| **This one** | Palace, Fan Tan | `beating@1`, `sevens@1` (new) | two small templates, one new layout |
| Next | Gin Rummy, then Canasta | `rummy@1` (melds, deadwood, knocking; Canasta adds partners, two decks, wild cards) | large: a meld-arranging hand |
| Later | Cribbage | built in or its own template (the pegging board and its counting are its own) | large |
| Later | Spite and Malice | its own template (two decks, pay-off piles, shared building piles) | medium |

Neither game fits `shedding@1`, which matches one card onto the pile: Palace beats the pile (or picks it up) and
plays from cards on the table; Fan Tan builds four suits out from the sevens. As before: no scripting; the app keeps
every rule, computer players, hints, sounds and the score sheet.

## 2. `beating@1`: Palace

Play a card equal to or higher than the top of the pile, or pick the whole pile up. Palace (also known by ruder
names) and its relatives.

```json
{ "mode": "rules", "template": "beating@1", "decks": [{ "deck": "builtin:standard" }],
  "parts": {
    "table":   { "down": 3, "up": 3, "swap": true },
    "hand":    { "cards": 3, "refill": true },
    "beat":    { "by": "equal-or-higher", "aces": "high" },
    "same":    true,
    "cards":   [
      { "cards": { "rank": "2" },  "effect": "reset" },
      { "cards": { "rank": "10" }, "effect": "burn" }
    ],
    "burnFour": true,
    "end":     "last-loses" } }
```

| Part | Settings | Default |
|---|---|---|
| `table` | `down`: cards dealt face down in front of each player; `up`: cards dealt face up on top of them; `swap`: before play, everyone may swap cards between their hand and their face-up cards. | 3, 3, true |
| `hand` | `cards`: the hand dealt; `refill`: while the deck lasts, you draw back up to that many after playing. | 3, true |
| `beat` | `by`: `"equal-or-higher"` or `"higher"`; `aces` `"high"` or `"low"`. | `"equal-or-higher"`, high |
| `same` | You may play several cards of one rank together. | true |
| `cards` | Special ranks, each with one `effect`: `"reset"` (anything may go on it), `"burn"` (the pile is removed and you play again), `"lower"` (the next card must be this rank or lower, e.g. a 7), `"invisible"` (it takes the rank of the card under it). A special card can be played on anything. | 2 reset, 10 burn |
| `burnFour` | Four of one rank in a row on the pile burns it too. | true |
| `end` | `"last-loses"`: players drop out as they finish; the last one holding cards loses (scores: the order out). `"first-wins"`: the first out wins. | `"last-loses"` |

Playing order is always: hand, then (once the deck and hand are empty) the face-up cards, then the face-down ones,
turned blind: a face-down card that can't be played is picked up with the pile. Can't (or won't) play: take the pile.
The player with the lowest card starts (the 3 of clubs, when no 3s are special).

**For free:** the usual table, with each player's face-down and face-up cards laid out in front of their seat (both
clients: a row of three, face-up cards overlapping the face-down ones); "why not" messages; computer players (play the
lowest card that beats, keep resets and burns for when they help, swap high cards to the face-up row at the start);
hints; sounds; rounds.

## 3. `sevens@1`: Fan Tan

The sevens start four rows, one per suit; cards are added next to them in order, up to the king and down to the ace.
Fan Tan, Sevens, Card Dominoes.

```json
{ "mode": "rules", "template": "sevens@1", "decks": [{ "deck": "builtin:standard" }],
  "parts": {
    "start": { "rank": "7", "first": { "suit": "D", "rank": "7" } },
    "pass":  { "when": "stuck", "chips": 1 },
    "score": { "kind": "chips", "chips": 20, "perCard": 1 } } }
```

| Part | Settings | Default |
|---|---|---|
| `start` | `rank`: the rank that starts each row; `first`: the card that must be played first (whoever holds it leads), or `"any"` (the player left of the dealer plays any starting card). | 7, the 7 of diamonds |
| `pass` | `when`: `"stuck"` (only when you can't play) or `"any"`; `chips`: chips paid into the pot for passing (0 for none). | `"stuck"`, 1 |
| `score` | `kind` `"chips"`: everyone starts with `chips`, the winner takes the pot plus `perCard` from each player for each card they still hold; the game ends when someone runs out (most chips wins). `"cards-left"`: each player scores their cards left; lowest wins; with `goal` or `rounds` as in `shedding@1`. | `"chips"`, 20, 1 |

All the cards are dealt out (some players get one more). A new **`sevens` layout** in both clients: four suit rows
across the middle, each a fan from ace on the left to king on the right, with only the ends showing fully; chips by
each player's name and the pot in the middle.

**For free:** computer players (play the card that opens the most of their own cards, hold back sevens and cards
next to them that would help others), hints ("the 8 of hearts goes on the 7"), sounds, rounds and the score sheet.

## 4. The downloads

Two packs, CC0, kids audience, with rule sheets and thumbnails: **Palace** (2 to 5 players, section 2's parts) in
Family games and **Fan Tan** (3 to 8 players, section 3's parts) in Family games. Both leave Coming soon.

## 5. Questions (my recommendation first)

1. **This batch.** Recommend: Palace and Fan Tan now (two small templates, format 1.5), Gin Rummy and Canasta next
   with `rummy@1`, then Spite and Malice, then Cribbage. Alternative: Gin Rummy first, since it's the most asked-for.
2. **Palace's special cards.** Recommend: 2 resets and 10 burns, plus four of a kind burns (the most common rules),
   with `lower` and `invisible` available to other packs but off in ours. Alternative: also make 7 "play lower".
3. **Palace's ending.** Recommend: `"last-loses"` (play on until one player is left holding cards; that player loses,
   which is the point of the game). Alternative: the first out wins and the round ends.
4. **Fan Tan's chips.** Recommend: chips, as the classic game is played (pay one to pass, the winner takes the pot and
   one per card left from each player). Alternative: no chips, cards left as points (simpler, like Sevens).
5. **Who starts Fan Tan.** Recommend: whoever holds the 7 of diamonds plays it. Alternative: any seven, left of the
   dealer.
6. **When to build.** Recommend: in a fresh session from this approved draft (two templates, one new layout in both
   clients, the table cards in front of each seat, and computer players for both).
