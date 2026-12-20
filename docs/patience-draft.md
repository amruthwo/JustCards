# Solitaire templates `patience@1` and `pairs@1`: draft for review

Status: **approved 2026-12-20, all six recommendations (two templates; Golf kings stop, no wrap; Pyramid three
passes, clearing the pyramid wins; Russian Solitaire as a fourth pack; build in a fresh session).** Built 2026-12-20 and folded into
[jcdx-format.md](jcdx-format.md) as format 1.4, sections 13.10 and 13.11, which are now the reference.

## 1. The idea

Yukon, Golf solitaire and Pyramid become downloads, like the trick games. They fall into two families:

- **Columns and foundations** (`patience@1`): cards dealt into columns, built on each other, sent home. Klondike,
  Yukon, Russian Solitaire and Golf solitaire are all this shape. The app already has a client layout for it (columns
  under a top row, driven by view vars), so no new drawing code is needed.
- **Pairs** (`pairs@1`): remove cards in pairs that add up to a number. Pyramid. This needs a new table layout in both
  clients: a triangle of overlapping cards.

As before: no scripting, the app keeps every rule, computer hints, Finish, the win cascade and sounds.

## 2. `patience@1`

```json
{ "mode": "rules", "template": "patience@1", "decks": [{ "deck": "builtin:standard" }],
  "parts": {
    "columns":     { "count": 7, "cards": [1, 6, 7, 8, 9, 10, 11], "down": [0, 1, 2, 3, 4, 5, 6] },
    "build":       { "by": "alternate" },
    "move":        "any-group",
    "empty":       "king",
    "foundations": { "kind": "suits" },
    "stock":       { "kind": "none" } } }
```

That is Yukon. The parts:

| Part | Settings | Default |
|---|---|---|
| `columns` | `count` 1 to 10. `cards`: how many each column gets (a list, or one number for all). `down`: how many of those are face down (a list, a number, or `"klondike"`: column *n* has *n* face down). | 7 columns, Klondike's deal |
| `build` | `by`: cards go on a column one rank lower: `"alternate"` (colors), `"suit"`, `"any"`, or `"none"` (columns are never built on). | `"alternate"` |
| `move` | What can be picked up from a column: `"run"` (a card and the ordered cards on it), `"any-group"` (any face-up card and everything on it, as in Yukon), `"one"` (top card only). | `"run"` |
| `empty` | What an empty column takes: `"king"`, `"any"`, `"none"`. | `"king"` |
| `foundations` | `"suits"`: four piles, ace up to king by suit; the game is won when all 52 are home. `"single"`: one pile in the top row that takes a column's top card one rank above or below its own, any suit (`wrap`: ace and king are next to each other; `kingStops`: nothing goes on a king); the game is won when every column is empty. | `"suits"` |
| `stock` | `"none"`; `"waste"` (tap turns `count` 1 or 3 cards onto a waste pile, its top card playable; `passes`: times through, a number or `"unlimited"`); `"foundation"` (tap turns one card straight onto the single foundation, as in Golf). The stock holds whatever the columns didn't take. | Klondike's: waste, 1, unlimited |

Checks: the deal fits the deck, `"foundation"` stock only with `"single"` foundations, `"single"` foundations with
`build` `"none"`, and so on, each named in words.

**Parity:** Klondike written as parts plays exactly as the built-in (a test compares every move over many deals).
FreeCell (free cells) and Spider (two decks, runs off by suit) stay built in for now.

## 3. `pairs@1`

```json
{ "mode": "rules", "template": "pairs@1", "decks": [{ "deck": "builtin:standard" }],
  "parts": { "layout": "pyramid", "sum": 13, "stock": { "passes": 3 }, "win": "pyramid" } }
```

- `layout`: `"pyramid"` only in version 1: 28 cards face up in seven rows, each row overlapping the one above. A card is
  free when no card below covers it.
- `sum`: two free cards that add up to this are removed together (ace 1, jack 11, queen 12, king 13); a single card worth
  the sum (the king, for 13) is removed alone.
- `stock`: the 24 cards left. Tap turns one onto a waste pile; the top of the stock pile and the waste are free too.
  `passes`: times through, a number or `"unlimited"`.
- `win`: `"pyramid"` (clear the pyramid) or `"all"` (clear every card, stock and waste included).
- Playing: tap a king to remove it; tap one card, then its partner (or drag one onto the other).
- New: the `"pyramid"` table layout in both clients (web `table.ts`, Android `TableLayout.kt`), measured at every screen
  size as the other layouts are. View var `layout` = `"pyramid"`, with each card's row and place.

## 4. The first downloads

- **Yukon** (section 2).
- **Russian Solitaire**: Yukon built down by suit (one part changed). Free, since it's the same template.
- **Golf solitaire**: seven columns of five face up, `build` `"none"`, `move` `"one"`, `empty` `"none"`, a single
  foundation with `kingStops`, stock onto the foundation. Score: cards left in the columns.
- **Pyramid** (section 3).

All CC0, kids audience, in the Solitaire group, with short rule sheets and thumbnails.

## 5. Questions (my recommendation first)

1. **Two templates in format 1.4.** Recommend: yes, `patience@1` and `pairs@1`. Alternative: Pyramid stays a built-in
   game (no template), the rest as packs.
2. **Golf solitaire's kings.** Recommend: kings stop the pile and there is no wrapping (the common rule; harder).
   Alternative: allow wrapping, kinder and wins more often.
3. **Pyramid's stock.** Recommend: three passes. Alternative: one pass (strict) or unlimited (relaxed).
4. **Pyramid's win.** Recommend: clearing the pyramid wins. Alternative: every card must go.
5. **Russian Solitaire as a fourth pack.** Recommend: yes, it costs only a pack.
6. **When to build.** Recommend: in a fresh session, from this approved draft (two templates, one new layout in both
   clients, and the Klondike parity test are a full session's work).
