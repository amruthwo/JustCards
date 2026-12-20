# The trick-taking template `tricks@1`: draft for review

Status: **approved 2026-12-20 (all six recommendations) and folded into [jcdx-format.md](jcdx-format.md) as format
1.3, section 13.9.** Kept for the review history; the format document is the one to follow. One change while
building: `bid` is an object, `{ "kind": "exact", "hook": true }`.

## 1. The idea

Trick-taking games share one engine in the app already (Hearts, Spades, Euchre, Oh Hell!, King and Bridge run on it).
`tricks@1` lets a pack set that engine up from parts, so whole families of trick games can be downloads with no app
update: Knockout Whist first, then Whist, Black Lady, Oh Hell! variants, Nomination Whist and the like.

As with `shedding@1`, there is no scripting. The app keeps every rule: follow suit, who takes the trick, turns, dealing,
scoring, computer players, hints and "why not" messages.

## 2. In the files

- `manifest.json`: `"format": "1.3"`, `requires` lists `"rules:tricks@1"`.
- `game.json`: `"mode": "rules"`, `"template": "tricks@1"`, `"parts"`, and `players` (2 to 7; exactly 4 with partners).
- `decks`: only `builtin:standard` in version 1, so every rank and suit name is known. `deal`, `zones` and `tokens` are
  not used and are refused: the template deals.
- Aces are high. Follow suit if you can; the highest trump, or else the highest card of the suit led, takes the trick;
  the winner leads next. These never change in `tricks@1`.

## 3. Knockout Whist, as an example

```json
{
  "mode": "rules",
  "template": "tricks@1",
  "decks": [{ "deck": "builtin:standard" }],
  "players": { "min": 2, "max": 7 },
  "parts": {
    "hands":  { "cards": 7, "then": "one-less" },
    "trump":  { "kind": "chosen", "by": "most-tricks", "first": "turn-up" },
    "lead":   { "first": "trump-chooser" },
    "score":  { "kind": "knockout" }
  }
}
```

That is the whole game: seven cards each, then one fewer each hand. The first trump is turned up; after that, whoever
took the most tricks chooses trump and leads. Anyone who takes no tricks is out. The last player left wins, or whoever
takes the trick in the one-card hand.

## 4. The parts

| Part | Settings | Default |
|---|---|---|
| `remove` | Selectors (13.2) of cards taken out of the deck before dealing, for short decks or an even deal. | none |
| `hands` | `cards`: per hand, a number, `"all"` (deal the whole deck out evenly, leftovers to the deck), or a count by players (`{"3": 17, "4": 13}`, as in `deal`). `then`: `"same"`, `"one-less"` (down to 1, then the game ends) or `"down-up"` (down to 1 and back up, as in Oh Hell!). Never more than the deck allows. | `"all"`, `"same"` |
| `trump` | `kind`: `"none"`; `"suit"` with `suit` (`S H D C`); `"turn-up"` (the next card of the deck is turned up; when the deck is all dealt, the dealer's last card is shown to everyone and stays in their hand, as in Whist); `"rotate"` (hearts, diamonds, clubs, spades, then no trump, hand after hand); `"chosen"` with `by` `"dealer"` or `"most-tricks"` (of the last hand; ties go to the tied player nearest the dealer's left) and `first` (`"turn-up"` or `"none"`) for the first hand. | `"none"` |
| `lead` | `first`: who leads the first trick of a hand: `"left-of-dealer"`, `"trump-chooser"` (only with `"chosen"`; left of the dealer while trump is turned up), or a selector (`{"suit": "C", "rank": "2"}`: whoever holds it leads it). `breaks`: a suit (`"H"`) that can't be led until one has been played on a trick, unless the leader holds nothing else. | `"left-of-dealer"`, none |
| `partners` | `true`: four players, seats 1 and 3 against 2 and 4; tricks and scores go to the team. | `false` |
| `bid` | `"exact"`: after the deal (and trump), everyone in turn says how many tricks they'll take, from 0 to the hand size. `hook`: `true` means the dealer may not make the bids add up to the hand size. | none (no bidding) |
| `score` | `kind`, below. `goal`: points that end the game; `rounds`: hands to play. Give one, neither (the game ends when the hand schedule does, or after one hand with `"same"`), not both. | `"tricks"` |

**Scoring kinds:**

| `kind` | What scores | Who wins |
|---|---|---|
| `"tricks"` | `per` points (default 1) for each trick over `over` (default 0). Whist: `"over": 6`. | Highest |
| `"bid"` (needs `bid`) | Exactly your bid: `made` (default 10) plus `perTrick` (default 1) times the bid. Missing: 0, or minus `perTrick` for each trick off with `"missed": "minus"`. | Highest |
| `"penalty"` | `cards`: a list of `{ "cards": selector, "points": n }`; each card taken counts its points. `moon`: `true`, taking every penalty card scores 0 for you and the total for everyone else. | Lowest |
| `"knockout"` | A player who takes no tricks in a hand is out. Needs `"then": "one-less"`. No `goal` or `rounds`. | Last left |

## 5. What the template gives for free

The trick layout both clients already draw; turn order and the seating circle; badges ("took 3", "bid 2 · took 1",
"out"); status lines ("Trump: ♥. Your lead."); computer players (they play to win tricks, play to lose them in
`"penalty"` games and dump their worst penalty card when they can't follow, bid as Oh Hell!'s players do, and choose
the trump suit they hold most of); hints; sounds; the score sheet; the next hand after Next hand is tapped. How to play
shows the pack's rule sheet, then sections written from the parts ("Trump: the player who took the most tricks
chooses").

## 6. Checks when the pack is opened

The reader names anything that doesn't fit: partners without exactly 4 players, a hand size the deck can't deal to
the most players, `"trump-chooser"` without `"chosen"`, `"bid"` scoring without bidding, `"knockout"` without
`"one-less"`, a selector that matches no card, `goal` and `rounds` both given.

## 7. Parity with the built-ins

Oh Hell! written as parts (`"hands": {"cards": 7, "then": "down-up"}`, turn-up trump, `"bid": "exact"` with the hook,
`"score": {"kind": "bid"}`) must play exactly as the built-in game; a test compares both over many shuffles, as
`SheddingParityTest` does for Crazy Eights and Switcheroo. Hearts can't be written in version 1 (passing), and that's
fine: it stays built in.

## 8. The first downloads

- **Knockout Whist** (section 3), 2 to 7 players. It's in Coming soon, so it moves from Coming soon to the gallery.
- **Whist**, 4 players in partners: all cards dealt, the dealer's last card is trump, a point for each trick over six,
  first team to 5.
- **Black Lady**, 3 to 7 players: Hearts without passing; hearts 1 point each and the queen of spades 13, hearts
  broken, 2 of clubs leads, game to 100, lowest wins.

All three CC0, kids audience, with short rule sheets.

## 9. Questions (my recommendation first)

1. **Scope of version 1.** Recommend: as above, without passing cards, a stock to draw from (German Whist), honors,
   bidding with partners (Spades) or bidding for trump (Euchre, Bridge). Each of those can come in `tricks@2`.
   Alternative: wait and include passing now, so Black Maria and Hearts variants fit (about a third more work).
2. **Decks.** Recommend: standard deck only in version 1, with `remove` for short decks. Alternative: allow pack decks
   too (they'd need a rank order and trump-able suits written out).
3. **Ties for "most tricks".** Recommend: the tied player nearest the dealer's left chooses. Alternative: a play-off
   (cut the deck), which needs a new screen.
4. **Knockout Whist's lead.** Recommend: the trump chooser leads (a common rule; house rules vary). Alternative:
   always left of the dealer.
5. **Format number.** Recommend: 1.3 (a new feature, `rules:tricks@1`, so older apps say "needs a newer Just Cards").
6. **First downloads.** Recommend: Knockout Whist, Whist and Black Lady. Alternative: only Knockout Whist for now.
