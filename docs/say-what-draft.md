# Say What? and text cards: approved 2026-12-19

The first party game: a fill-in-the-blank game with our own name, cards and look. This draft covers the game, the
text cards it needs (`.jcdx` format 1.2 and protocol 5), the `blanks@1` rule template that lets packs bring their own
decks, and the library model (games after 0.5.0 are added from House of Cards). Nothing is built yet.

User decisions so far: fill-in-the-blank first; build Add/Remove now; the name is **Say What?**; I write an original
family deck for the user to read and edit before release. Not "Massive Decks" (another project's name; its code is
AGPL-3.0 and we don't copy it).

## 1. The game

- **Players:** 3 to 12 people. A judge reads a **prompt** card with one or two blanks; everyone else picks **answer**
  cards from their hand to fill them. The answers are shown in a shuffled order without names, the judge picks the one
  they like best, and its owner wins the prompt card as a point. Hands are filled back up and the judge moves on to the
  next player round the table.
- **Hand:** 10 answer cards. A prompt says how many answers it takes ("Pick 2" when it has two blanks); you pick them
  in order.
- **The end:** the first to 7 points wins (host can choose 5, 7, 10 or "keep playing"). The score pad shows points.
- **Waiting for someone:** when at least two answers are in, the judge can go on without the rest (for someone away
  or slow). The answers already played are kept for that round.
- **Computer players:** none. It's a game for people in a room; it needs 3 people.
- **Swap your hand:** once per game, trade your whole hand for new cards (common house rule; keeps hands fresh).
- **Hints:** the usual hint bubble ("Pick the answer you like best", "Pick 2: tap them in order").
- **Sounds:** card sounds as usual; a short fanfare for the round's winner only (personal-sound rule).

## 2. The look (not Cards Against Humanity's)

CAH's look is plain black and white cards in Helvetica. Ours is different on purpose:
- Prompt cards in the theme's primary color with the blank as a rounded slot, answers on the theme's paper color,
  text in JC Flex (the app's own font), a small speech-bubble mark and "Say What?" at the foot of each card.
- The table: the prompt large in the middle, answers fanned below it face down until everyone is in, then turned up
  one group at a time; the judge taps a group, then Pick.
- Cards are drawn by both clients from the card's text (no pictures), so a pack of 500 text cards is a few KB.

## 3. Format 1.2: text cards

Additive, so a 1.1 reader still opens 1.1 packs; a 1.2 pack with text cards says `"format": "1.2"` and requires
`cards:text@1`.

- A deck may set `"kind": "text"`. Its cards have `text` (1 to 200 characters) instead of `suit`/`rank`/`face`.
- A prompt card marks each blank with three or more underscores: `"Grandma's secret ingredient: ____."`. The number
  of blanks is the number it takes (at most 3). A prompt with no blank takes one answer ("Pick 1"); it can say
  `"pick": 2` to ask for more.
- `count` works as before. A text deck holds at most 1,000 cards (text is small).
- Text decks draw with the game's own look (section 2); a deck may give `"color"` for its prompt cards.
- Deck builder: a text deck editor that takes a pasted list, one card per line (or CSV with a `pick` column), and a
  preview of a prompt with an answer in it.
- Packs keep the existing `audience` rating (`kids`, `mixed`, `adults`); adult packs stay hidden until allowed, as now.

## 4. The template: `blanks@1`

So players can make their own Say What? decks, or whole variants, as packs, with no app update.

```json
{ "mode": "rules", "template": "blanks@1",
  "decks": { "prompts": "my-prompts", "answers": "my-answers" },
  "parts": { "hand": 10, "goal": 7, "judge": "rotate", "swap": 1 } }
```

- `decks.prompts` / `decks.answers`: text decks from this pack, or `"builtin:say-what"` to mix in ours.
- `hand` 5 to 12; `goal` points to win (0 = keep playing); `judge` `"rotate"` (later maybe `"vote"`: everyone
  votes, no judge); `swap` hand swaps per player per game (0 to 3).
- Say What? itself is `blanks@1` with our family deck, the same way the built-in shedding games match `shedding@1`.

## 5. Protocol 5 (additive)

- `CardView.text` (sent only when set) and `CardView.kind` (`"prompt"` / `"answer"`): clients draw the card from it.
  Older Android guests would see blank cards, so the version goes to 5 and they are asked to update; browsers get the
  new client from the host.
- Moves: playing answers is the usual `move` (to your hidden "played" spot, in order); the judge's pick is
  `choose` `"winner"` with the answer group's number; "go on" is `choose` `"go"`; swapping is `choose` `"swap"`.
- Anonymity: answers wait face down in a spot per player, then move to numbered spots in a shuffled order at the
  reveal; which number is whose stays on the host until the judge has picked.

## 6. The library model (Add / Remove)

- The 25 games in 0.5.0 stay in everyone's list. Games after that (Say What? first) ship in the app but are hidden
  until Add in House of Cards; Remove hides them again. Nothing is downloaded: the game's code is already in the app.
- House of Cards: a built-in game's page gets Add / Remove; the "New" shelf says "Add to your games".
- Android: remembered in Settings. Web solo page: remembered in the browser. At a table only the host's list counts.
- Release notes say "New in House of Cards".

## 7. The family deck

About 100 prompts and 300 answers, all original, written for a mixed table (kids, parents, grandparents): silly,
never mean, nothing adult. The user reads and edits the list before release (a plain text file in `design/`).
Later: more packs in House of Cards (themed decks, a "mixed" deck for grown-ups, and the credited CAH-text adult pack
discussed before, under its own license and not under their name).

## 8. Questions (my recommendation first)

1. Goal: first to 7 points by default, host can change it. (Or: a set number of rounds.)
2. No computer players; 3 people minimum. (Or: computer players pick at random, so 2 people can try it.)
3. One hand swap per game. (Or: none.)
4. Write-your-own blank answer cards: not in version 1 (needs a text box and screening). (Or: include 2 blank cards per hand.)
5. Protocol 5 for text cards (0.6.0 Android guests asked to update).
6. Build order: library model and format 1.2 + protocol 5 + the game on both clients first; deck builder text editor
   and `blanks@1` packs in the gallery second.

**Approved 2026-12-19:** the user accepted all six recommendations above (goal 7, no computer players, one swap,
no write-your-own cards in v1, protocol 5, that build order).
