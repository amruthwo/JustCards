# The `.jcdx` format

Status: **version 1.7, approved 2026-12-26** (the rummy template and a five-suit deck, section 13.14); 1.6 the same day
(a trump suit and points by rank in the sevens template, section 13.13);
version 1.5 was approved 2026-12-20 (the beating and sevens templates, docs/next-games-draft.md). Version 1.0 was
approved 2026-12-12; 1.1 (2026-12-13) adds rule templates (section 13, starting with `shedding@1`), deal counts by
players (section 6), and American spellings for the three words 1.0 spelled the British way (section 10); 1.2 adds text
cards and the fill-in-the-blank template `blanks@1` (sections 13.7 and 13.8), approved 2026-12-19; 1.3 adds the
trick-taking template `tricks@1` (section 13.9); 1.4 adds the solitaire templates `patience@1` and `pairs@1`
(sections 13.10 and 13.11); 1.5 adds `beating@1` and `sevens@1` (sections 13.12 and 13.13); 1.6 adds `sevens@2` (section 13.13);
1.7 adds `rummy@1` and `builtin:five-suit` (section 13.14). None of them
changes what an older file means. Later versions may add to it in the same way.

A `.jcdx` file ("Just Cards Decks") holds a custom game, a custom deck, or both: the table setup, the cards and their
pictures, the rule sheet, and the credits. People make them in the deck builder on the website or in the app, share
them phone to phone or as ordinary files, and find examples in the gallery.

Contents

1. [Principles](#1-principles)
2. [The container](#2-the-container)
3. [manifest.json](#3-manifestjson)
4. [Decks](#4-decks)
5. [Card faces](#5-card-faces)
6. [game.json](#6-gamejson)
7. [Rule sheets](#7-rule-sheets)
8. [Credits and licenses](#8-credits-and-licences)
9. [Limits](#9-limits)
10. [Versioning and features](#10-versioning-and-features)
11. [How the app uses a pack](#11-how-the-app-uses-a-pack)
12. [The gallery](#12-the-gallery)
13. [Rule templates (1.1)](#13-rule-templates-11)
14. [Examples](#14-examples)
15. [Decisions](#15-decisions)

## 1. Principles

- **Data only.** A file never contains code: no scripts, no SVG files, no HTML, no fonts. Rules are chosen from parts
  the app already knows (section 13); everything else is left to the players.
- **Untrusted by default.** Every file is checked before anything in it is used (section 9). A file that fails a check is
  refused as a whole, with a reason the person can understand.
- **Small.** The cheapest card is one the app already has (built-in decks). Next is a card described as shapes and text
  (a few hundred bytes). Pictures come last, and the builder shrinks them.
- **Credits travel with the art.** Each picture can name its author, source and license. Editing or re-exporting a pack keeps them.
- **Old apps fail politely.** A file says which features it needs. An app that lacks one says "this needs a newer Just Cards"
  instead of playing the game wrong.

Terms: a **pack** is one `.jcdx` file. A **deck** is a set of card designs. A **game** is a table setup that uses decks.
"Must", "should" and "may" carry their usual spec meaning.

## 2. The container

A `.jcdx` file is a ZIP archive.

```
kitchen-rummy.jcdx
  mimetype              the text "application/vnd.justcards.jcdx+zip", stored, first entry
  manifest.json         who, what, which features, file checksums      (required)
  game.json             the table setup and rules                     (when the pack has a game)
  decks/<id>.json       one file per deck                            (when the pack has decks)
  rules/<lang>.md       the rule sheet, one file per language         (optional)
  img/...               pictures: card art, backs, sheets             (optional)
  thumb.webp            a 512 x 512 thumbnail for lists               (recommended)
```

- The first entry is `mimetype`, stored without compression, the same trick EPUB and OpenDocument use. A program can
  recognize the file from its first bytes without unpacking it.
- Entries use only **stored** (no compression) or **deflate**. JSON and Markdown should be deflated (they shrink a lot);
  pictures should be stored, because PNG, WebP and JPEG are already compressed and deflating them again saves nothing.
- Not allowed: encryption, ZIP64, multi-part archives, symbolic links, directories as entries with data, duplicate names,
  and any other compression method.
- Entry names are UTF-8, use `/` as the separator, and contain only `a-z 0-9 - _ .` and `/`. No leading `/`, no `..`
  part, no empty part, at most 128 characters. Names are compared exactly; two names that differ only in case are refused.
- Entries not listed in `manifest.files` are ignored, and are dropped on re-export.
- File extension `.jcdx`. Media type `application/vnd.justcards.jcdx+zip` (not registered; used in the share sheet,
  the gallery and the `mimetype` entry).

## 3. manifest.json

```json
{
  "format": "1.0",
  "kind": "game",
  "id": "amruthwo.kitchen-rummy",
  "version": 3,
  "versionName": "1.2",
  "name": { "en": "Kitchen Rummy", "fr": "Rami de cuisine" },
  "summary": "Rummy with a 40-card deck and a pantry pile.",
  "language": "en",
  "author": { "name": "Amruth", "url": "https://github.com/amruthwo" },
  "license": "CC-BY-4.0",
  "players": { "min": 2, "max": 6 },
  "audience": "mixed",
  "tags": ["rummy", "family"],
  "minutes": 20,
  "basedOn": null,
  "requires": [],
  "thumbnail": "thumb.webp",
  "credits": [],
  "files": {
    "game.json":      { "sha256": "9f2c…", "size": 1840 },
    "rules/en.md":    { "sha256": "41aa…", "size": 3120 },
    "thumb.webp":     { "sha256": "c07e…", "size": 21544 }
  }
}
```

| Field | Required | Meaning |
|---|---|---|
| `format` | yes | Format version, `major.minor` (section 10). |
| `kind` | yes | `"game"` (has `game.json`, may carry its own decks) or `"deck"` (decks only, for other games to use). |
| `id` | yes | Stable identity across versions: `owner.name`, lowercase `a-z 0-9 -`, one dot, at most 64 characters. The gallery keeps ids unique. |
| `version` | yes | Whole number, goes up by at least 1 with every release of the pack. Used to offer updates and to match saved games. |
| `versionName` | no | What people see, such as `"1.2"`. |
| `name` | yes | Text or a translations object (below). At most 60 characters. |
| `summary` | no | Text or translations. One or two sentences, at most 200 characters. |
| `language` | yes | The language used when a translation is missing. A BCP 47 tag such as `en` or `pt-BR`. |
| `author` | yes | `name`, and optionally `url`. No email addresses: the gallery is public. |
| `license` | yes | An SPDX license expression for the pack's own text and data (section 8). Pictures carry their own credits. |
| `players` | game packs | `min` and `max`, 1 to 12. |
| `audience` | yes | `"kids"`, `"mixed"` or `"adults"`, the same three levels the host chooses from. |
| `tags` | no | Up to 8 lowercase words, for search. |
| `minutes` | no | A typical game length. |
| `basedOn` | no | `{ "id", "version", "author" }` of the pack this one was edited from. Set by the editor; kept on re-export. |
| `requires` | yes | Feature names this pack needs (section 10). Empty for a plain 1.0 pack. |
| `thumbnail` | no | Path of a square picture, at most 512 x 512. |
| `credits` | no | Who made each picture (section 8). Recommended whenever there are pictures. |
| `files` | yes | Every other entry in the archive with its SHA-256 (lowercase hex) and size in bytes. A missing, extra or mismatching entry fails the check. |

**Translatable text.** Any field marked "text or translations" is either a plain string (in `language`) or an object
of language tag to string. The app picks the person's language, then `language`, then the first entry.

**Unknown fields** are ignored by readers and kept by editors. Experimental fields must start with `x-` (for example
`"x-sound": …`), so they never clash with a later official field.

## 4. Decks

Each deck is a JSON file in `decks/`. A game can also use a built-in deck, or a deck from another pack, without
carrying it (section 6).

```json
{
  "id": "pantry",
  "name": "Pantry deck",
  "shape": { "width": 250, "height": 350, "radius": 16 },
  "suits": [
    { "id": "jam",    "name": "Jam",    "color": "#B3261E", "symbol": "jam" },
    { "id": "bread",  "name": "Bread",  "color": "#8B5A2B", "symbol": "bread" }
  ],
  "ranks": [
    { "id": "1", "name": "One", "label": "1", "value": 1 },
    { "id": "2", "name": "Two", "label": "2", "value": 2 }
  ],
  "symbols": {
    "jam":   { "path": "M10 30 L90 30 L80 95 L20 95 Z", "viewBox": [0, 0, 100, 100] },
    "bread": { "path": "M5 50 C5 20 95 20 95 50 L95 95 L5 95 Z", "viewBox": [0, 0, 100, 100] }
  },
  "styles": { },
  "back": { "style": "builtin" },
  "cards": [
    { "id": "jam-1", "suit": "jam", "rank": "1", "count": 2, "face": { "style": "number" } }
  ]
}
```

| Field | Meaning |
|---|---|
| `id` | Unique within the pack, `a-z 0-9 -`. |
| `name` | Text or translations. |
| `shape` | The card's size in design units, and its corner radius. Every position on a card is in these units. Default `250 x 350`, radius 16, the size our own cards are designed at. A tarot-shaped deck might use `250 x 430`. The ratio must be between 1:2 and 2:1. |
| `suits` | Optional. The deck's own suits. Each has an `id`, a `name`, a `color` and a `symbol` (a name from `symbols`). The four standard suits are always available as `S`, `H`, `D`, `C` with our own symbols, so a deck that uses them lists nothing. |
| `ranks` | Optional. The deck's own ranks, in order from low to high. `label` is what the corner shows (at most 3 characters). `value` is a whole number that templates and sorting may use. The standard ranks `A 2 … 10 J Q K` and `joker` are always available; a rank the deck lists with the same id (such as `"2"`) replaces the standard one in that deck. |
| `symbols` | Optional. Named shapes the deck's cards can use, as path data (section 5.4). |
| `styles` | Optional. Reusable face designs with blanks to fill in (section 5.3). |
| `back` | The back of every card: a face (section 5), or `{ "style": "builtin" }` to use the theme's back. |
| `cards` | The cards, in the deck's natural order (used for sorting). |

**A card** has:

| Field | Meaning |
|---|---|
| `id` | Unique within the deck. |
| `suit`, `rank` | Optional. When present, the app draws the corner index from them, sorts by them, and templates can use them. |
| `label` | Optional, at most 3 characters. A corner index for a card without a suit and rank, such as `"W"` for a wild card. |
| `corner` | Optional, default `true`. Set `false` when the picture already has its own index; the app then draws none. |
| `name` | Optional text or translations: what screen readers say and the hand list shows. Defaults to rank and suit, or the label. |
| `count` | Optional, default 1, at most 20. How many copies are in the deck. All copies share one face. |
| `face` | What the card looks like (section 5). |
| `back` | Optional. A different back for this card only. Rarely needed; it shows which card is face down, so use it with care. |

A deck holds at most 500 cards once copies are counted.

## 5. Card faces

A face is one of three things. They can be mixed in one deck.

### 5.1 A picture

```json
{ "image": "img/queen-of-jam.webp" }
{ "image": "img/sheet-1.webp", "cell": 12 }
```

- The picture fills the card and is cropped to its shape (and its rounded corners). It should already be in the deck's
  aspect ratio; if it isn't, it is scaled to cover the card and centered.
- **Sheets:** `cell` picks one picture from a grid. The sheet is declared once in the deck:
  `"sheets": { "img/sheet-1.webp": { "columns": 10, "rows": 7 } }`. Cells count from 0, left to right, then top to bottom.
  Print-and-play and tabletop simulator decks are often made this way, so people can bring what they have.
- Allowed picture types: **PNG, WebP (still, lossy or lossless) and JPEG**. The type is decided from the file's first bytes,
  not its name. Animated WebP and animated PNG are refused.
- Metadata (EXIF, XMP, ICC beyond sRGB, GPS) is ignored when reading. **Builders must remove it** when saving, because phone
  photos carry the place they were taken. EXIF rotation is ignored: pictures must be stored the right way up.
- Recommended size for a full-card picture: 500 x 700 pixels for the default shape, WebP at quality 75 to 80. That is
  about 40 to 80 KB a card. Our tarot art, at 400 pixels wide, averages 65 KB.

### 5.2 A drawing

A face built from elements, drawn by the app at any size. This is how our own cards and Switcheroo's are made.

```json
{
  "background": "#FFF8E7",
  "elements": [
    { "type": "rect",   "x": 20, "y": 20, "w": 210, "h": 310, "radius": 10, "stroke": "#2B2D42", "strokeWidth": 4 },
    { "type": "symbol", "name": "jam", "x": 75, "y": 125, "w": 100, "h": 100, "fill": "#B3261E" },
    { "type": "text",   "text": "Spread it", "x": 125, "y": 290, "size": 28, "align": "center", "font": "display" },
    { "type": "path",   "path": "M0 0 L250 0 L250 40 Z", "fill": "#B3261E80" },
    { "type": "image",  "image": "img/jar.webp", "x": 50, "y": 60, "w": 150, "h": 150 }
  ]
}
```

Elements are drawn in order, later ones on top.

| Type | Fields |
|---|---|
| `rect` | `x y w h`, optional `radius`, `fill`, `stroke`, `strokeWidth`. |
| `ellipse` | `x y w h` (the box it fills), `fill`, `stroke`, `strokeWidth`. |
| `path` | `path` (section 5.4), optional `viewBox` `[x, y, w, h]` and box `x y w h` to place it (default: card units, no scaling), `fill`, `stroke`, `strokeWidth`. |
| `symbol` | `name` from the deck's `symbols` or a suit id (`"S"`, `"jam"`), box `x y w h`, optional `fill` (default the suit's color), optional `rotate` (0 or 180). |
| `text` | `text` (text or translations), `x y` (the baseline point), `size`, `align` (`start`, `center`, `end`), optional `font` (`display` or `body`: the app's own two fonts), `weight` (`normal`, `bold`), `color`, `maxWidth` (shrinks to fit), `rotate` (0 or 180). At most 200 characters. |
| `image` | `image` (and `cell` for sheets), box `x y w h`, optional `fit` (`cover` or `contain`). This is how layered cards work: a drawn frame, one picture of art, drawn text. |
| `pips` | The standard pip layout for the card's rank (as on our playing cards), drawn with the card's suit symbol. Optional `area` `x y w h`. Only for ranks 2 to 10 or their own ranks with a `value` of 1 to 10. |

- Colors are `#RRGGBB` or `#RRGGBBAA`.
- Numbers are in card units and may have decimals.
- The corner index is added by the app afterwards (unless `corner` is false), so a drawing does not need to include it.

### 5.3 A style with blanks

Most decks draw many cards the same way. A deck's `styles` holds named designs; a card uses one and fills the blanks.

```json
"styles": {
  "number": {
    "background": "#FFFFFF",
    "elements": [
      { "type": "pips" },
      { "type": "text", "text": "{rank.label}", "x": 125, "y": 335, "size": 30, "align": "center", "color": "{suit.color}" }
    ]
  },
  "portrait": {
    "background": "#FFF8E7",
    "elements": [
      { "type": "image", "image": "{art}", "x": 30, "y": 50, "w": 190, "h": 250 },
      { "type": "text", "text": "{name}", "x": 125, "y": 330, "size": 24, "align": "center", "font": "display" }
    ]
  }
}
```

```json
{ "id": "jam-7", "suit": "jam", "rank": "7", "face": { "style": "number" } }
{ "id": "jam-q", "suit": "jam", "rank": "Q", "name": "Queen of Jam", "face": { "style": "portrait", "art": "img/queen-of-jam.webp" } }
```

- Blanks are `{name}`, `{label}`, `{rank.label}`, `{rank.name}`, `{suit.name}`, `{suit.color}`, `{suit.symbol}`, and any
  other key given in the card's `face` (such as `art` above). An unknown blank is an error.
- A style may not use another style.
- This is the main space saver for picture decks: one frame and twelve pieces of art can stand in for 54 full pictures.

### 5.4 Path data

Shapes use the same path text as SVG's `d` attribute, which is only coordinates and letters, never a script:
commands `M L H V C S Q T A Z` in upper and lower case. The app parses it itself; there is no SVG engine involved. A path
is at most 8,000 characters, and a deck's paths at most 200 KB in total. Fill rule: non-zero.

## 6. game.json

A game is either **freestyle with helpers** (`"mode": "freestyle"`): the app sets up the table and can keep turns and
scores, and the players enforce the rules, as with a real deck; or, from 1.1, a **rules** game (`"mode": "rules"`) that
picks a template and the app keeps the rules (section 13). Both use this file.

```json
{
  "mode": "freestyle",
  "decks": [
    { "deck": "builtin:standard", "jokers": 2, "copies": 2 }
  ],
  "zones": [
    { "id": "pantry", "name": "Pantry", "kind": "pile", "visibility": "hidden", "layout": "stack" },
    { "id": "melds", "name": "Melds", "kind": "row", "owner": "each", "visibility": "public", "layout": "spread" }
  ],
  "deal": [
    { "to": "hands", "count": 7 },
    { "to": "pantry", "count": 5, "faceUp": false },
    { "to": "discard", "count": 1, "faceUp": true }
  ],
  "turns": { "show": true, "direction": "clockwise", "first": "left-of-dealer" },
  "score": { "show": true, "start": 0, "goal": 500, "lowWins": false },
  "tokens": [
    { "id": "chip", "name": "Chip", "color": "#F2C14E", "each": 10 }
  ]
}
```

| Field | Meaning |
|---|---|
| `mode` | `"freestyle"`, or `"rules"` (1.1) for a template game: then `template` and `parts` too, and `turns` and `score` are left out (section 13). |
| `decks` | What goes into the draw pile. Each item is one of: `builtin:standard` (optional `jokers` 0 to 2, `copies`, `ranks` and `suits` to keep only some, for example a 32-card deck), `builtin:tarot`, `builtin:switcheroo`, `builtin:five-suit` (from 1.7, section 13.14), a deck in this pack (`"deck": "pantry"`), or a deck in another pack (below). `copies` (default 1) repeats the whole deck. |
| `zones` | Places on the table besides the draw pile, the discard pile and the hands, which every game has. `kind`: `pile` (a stack) or `row` (cards side by side). `owner`: absent for shared, `"each"` for one per player. `visibility`: `public`, `owner` or `hidden`. `layout`: `stack`, `spread` or `fan`. At most 12 zones. |
| `deal` | Steps run in order at the start of each hand. `to`: `hands`, `discard`, a zone id, or `table`. `count`: per player for `hands` and `each`-owned zones, otherwise in total. `faceUp`: default false. `count: "all"` deals out the whole deck. From 1.1, `count` may also give numbers by how many play (below). |
| `turns` | Optional helper: the app shows whose turn it is and a "done" button passes it on. `direction`: `clockwise` or `counterclockwise`. `first`: `left-of-dealer`, `dealer` or `random`. |
| `score` | Optional helper: a score sheet the host keeps. `start`, optional `goal`, and `lowWins` for games where the lowest score wins. |
| `tokens` | Optional counters and chips: `id`, `name`, `color` or `image`, and `each` (how many each player starts with) or `shared` (how many sit in the middle). At most 8 kinds. |

**Deal counts by players (1.1)**

```json
{ "to": "hands", "count": { "2": 7, "3-4": 6, "5+": 5 } }
```

Keys are a number of players (`"2"`), a range (`"3-4"`) or a number and up (`"5+"`). Every player count the manifest
allows must be covered. This works in freestyle and rules games alike. A pack that uses it says `"format": "1.1"`;
an app that only reads 1.0 refuses it (it can't read the count) rather than dealing the wrong number.

**A deck from another pack**

```json
{ "deck": "pack:amruthwo.folk-deck/folk", "version": 2, "sha256": "5be1…" }
```

`version` is the lowest version that will do; `sha256` is the checksum of that deck's file in that version, so the app can
tell a different deck that happens to have the same name. When the deck is missing, the app offers it from the gallery, or
from the phone that shared the game. When a game is shared phone to phone, the decks it needs go along automatically.

## 7. Rule sheets

`rules/<language>.md`, one per language, such as `rules/en.md` and `rules/fr.md`.

- Markdown (CommonMark) without raw HTML. Any HTML in the text is shown as plain text.
- Pictures in the text may only point at the pack's own `img/` files.
- Links to websites are shown with their address and open only after the person confirms.
- At most 200 KB per language.
- A game without a rule sheet still loads; the app shows the summary instead.

## 8. Credits and licenses

```json
"credits": [
  {
    "files": ["img/queen-of-jam.webp", "img/king-of-jam.webp"],
    "title": "Pantry courts",
    "author": "Sam Example",
    "source": "https://example.org/pantry-courts",
    "license": "CC-BY-4.0",
    "changes": "Cropped and resized"
  },
  {
    "files": ["img/back.webp"],
    "author": "Pamela Colman Smith",
    "source": "https://commons.wikimedia.org/wiki/…",
    "license": "LicenseRef-PD",
    "changes": "Resized"
  }
]
```

- A picture appears in at most one credit. Pictures without a credit are allowed: people make decks from whatever pictures
  they like for their own use. The app shows "no credit given" for them.
- `license` is an SPDX expression. Public domain works use `LicenseRef-PD`; CC0 uses `CC0-1.0`; `NOASSERTION` means
  the license is not known.
- The manifest's `license` covers the pack's own data and text, such as the rule sheet and the drawings. It is usually the
  creator's choice. The builder suggests `CC-BY-4.0`.
- The app shows the credits on the pack's page and on the table's info screen.
- Editing a pack keeps every credit for pictures that are still in it, and sets `basedOn`. The editor never removes a credit
  for a picture it keeps.
- The app never refuses a pack because of its license or missing credits. The gallery owner decides what is merged (section 12).

## 9. Limits

A reader checks all of these before using anything, and refuses the whole pack if any fails.

| What | Limit |
|---|---|
| Pack file | 10 MB (gallery: 5 MB recommended, 10 MB maximum) |
| All entries unpacked | 25 MB, counted while unpacking, not trusted from the ZIP headers |
| Entries | 1,000 |
| One JSON file | 1 MB |
| One picture file | 2 MB |
| Picture size | 2048 pixels on the longest side, 4096 for sheets; at most 16 million pixels |
| Cards in one deck | 500, counting copies |
| Cards in one game | 1,000, counting all decks and copies |
| Decks in one pack | 16 |
| Rule sheet | 200 KB per language, at most 20 languages |
| Path data | 8,000 characters per path, 200 KB per deck |
| Text elements | 200 characters |
| Text cards (1.2) | 200 characters each; 1,000 in one text deck and 2,000 in one game, counting copies (text cards don't count toward the picture-card limits) |

Other checks:

- Every JSON file is UTF-8, parses, and matches the schema for its format version. Numbers must be finite.
- Every reference resolves: pictures, sheets, cells, suits, ranks, symbols, styles, decks and zones.
- Pictures are decoded only after their header has passed the size checks, and decoded at the size they will be shown.
- Nothing in a pack is ever run, opened in a web view, or written outside the app's own storage.

## 10. Versioning and features

- `format` is `major.minor`. A **minor** version only adds optional things, so a 1.0 reader can read a 1.7 file, ignoring
  what it doesn't know. A **major** version changes meaning; a reader refuses a major version it doesn't know and says to
  update the app.
- Anything a game cannot be played correctly without goes in `requires`, even inside a minor version. A reader refuses a pack
  with a feature it doesn't know, naming it. Feature names are lowercase with a version, such as `sheets@1`.
- Exporters write the lowest `format` and the shortest `requires` list that fit the pack.

**Spellings.** From 1.1 the format uses American English: `color` (a suit's, a token's, a text element's),
`"align": "center"`, and the blank `{suit.color}`. Version 1.0 wrote `colour`, `centre` and `{suit.colour}`; readers
accept those forever, so every 1.0 pack still opens. A pack that uses the new spellings says `"format": "1.1"` (an app
that only reads 1.0 would not find its colors). The deck builder writes the new spellings, and changes them when it
opens an older pack.

Feature names defined so far:

| Feature | Meaning |
|---|---|
| (none) | Format 1.0 as written here: pictures, drawings, styles, sheets, freestyle games. Needs no entry. |
| `rules:shedding@1` | 1.1. The shedding template, version 1 (section 13.4). Every rules game lists its template here. |
| `cards:text@1` | 1.2. Text decks and text cards (section 13.7). |
| `rules:blanks@1` | 1.2. The fill-in-the-blank template, version 1 (section 13.8). |
| `rules:tricks@1` | 1.3. The trick-taking template, version 1 (section 13.9). |
| `rules:patience@1` | 1.4. The columns-and-foundations solitaire template, version 1 (section 13.10). |
| `rules:pairs@1` | 1.4. The pairs solitaire template, version 1 (section 13.11). |
| `rules:beating@1` | 1.5. The beating template (Palace), version 1 (section 13.12). |
| `rules:sevens@1` | 1.5. The sevens template (Fan Tan), version 1 (section 13.13). |
| `rules:sevens@2` | 1.6. The sevens template, version 2: version 1, a trump suit and points by rank (section 13.13). |
| `rules:rummy@1` | 1.7. The rummy template (section 13.14). |
| `rules:<template>@<n>` | Reserved for later templates and template versions. A template's new parts or effects make a new version (`shedding@2`); packs don't list parts one by one. |
| `image:avif@1` | Reserved. AVIF pictures, if we add a decoder (Android decodes AVIF only from version 12; our minimum is 10). |
| `image:jxl@1` | Reserved. JPEG XL pictures. |

## 11. How the app uses a pack

This section describes the implementation; it doesn't change the file format.

- **Import** (Android): open a `.jcdx` from Files, a download or a chat app, share one into Just Cards, or use
  "Add a pack file" in Card packs. The app checks it (section 9). Then it shows the pack's name, kind, players,
  audience, size and credits, and asks before adding it. A newer version replaces the older one, unless the table is
  using the older one.
- **Storage:** each pack is kept as the file it arrived in (`files/packs/<key>.jcdx`) and checked again whenever
  the app starts. A pack's **key** is the first 16 hex digits of its `manifest.json` SHA-256. Since the manifest
  lists every file's checksum, the key names the pack's exact content.
- **Cards in the engine:** a custom card becomes a `Card` whose `face` is `pack/<key>/<deck>/<card>`.
  - A card with a standard suit and a standard rank (one the deck doesn't redefine) keeps them, so sorting works as
    for ordinary cards.
  - Other cards are special cards and sort in the deck's order.
  - Tokens are small cards in their own zones (`tokens:<player>`, and `tokens` for the shared ones), drawn as
    round chips, with face `pack/<key>/_tokens/<id>`.
- **Guests:** the host serves each deck ready to draw at `/packs/<key>/deck/<deck>.json`, with styles filled in,
  symbols turned into paths and text in one language. It serves the pictures at `/packs/<key>/img/...`, with
  "never changes" caching. Clients draw from those; they never read the pack format themselves.
- **Card shape:** a deck's cards are drawn at their own shape, as large as fits in the app's standard card space
  and centered: a tarot-shaped card is as tall as the others and narrower, with the table showing at its sides. Cards
  on the table keep one size of space whatever their shape. A deck that uses the theme's back shows that back at the
  standard shape.
- **Backs:** each face-down pack card names its back in the view (`CardView.back`): `pack/<key>/<deck>` for its
  deck's back, or `pack/<key>/<deck>/<card>` for a card with a back of its own. Cards without one show the theme's
  back. Game `vars.back` (one pack deck with its own back) is still set, for older clients.
- **Rule sheets:** shown with headings, paragraphs, lists, quotes, bold, italic and code (`core/Markdown.kt`,
  `web/src/markdown.ts`). For now a picture shows its description, and a link shows its text without the address.
- **Zones:** shared zones lie in a strip along the top of the table area, and your own in a strip just above your
  hand. Other players' zones sit small at their seats. Zone names come from game `vars.zones`.
- **Saves:** a saved game records the game id `pack:<key>`. If that pack is gone, the table falls back to free play.
- **Share:** the app shares the pack file exactly as it arrived. The editor (to come) will write clean packs:
  entries in section 2's order, metadata stripped, checksums recomputed, credits kept, the decks a game needs
  included.
- **Audience:** packs rated `adults` stay out of the game list until "Show packs for adults" is turned on in Card packs.
- **Tools:** `tools/make-example-packs.py` writes the example folders in `examples/packs/`, and
  `tools/build-packs.sh` builds them into `build/packs/*.jcdx`. The devhost pack tool
  (`io.github.amruthwo.justcards.devhost.PackToolKt build|check`) builds and checks packs.

## 12. The gallery

- Packs live in the repository under `docs/gallery/` and are served by GitHub Pages. New packs and updates arrive as pull
  requests, which the repository owner reviews and merges.
- An automatic check runs on every pull request: the section 9 limits, the schema, the audience rating, and a unique `id`
  with a higher `version` for updates. It also lists each picture's credit and license (or "none given") for the
  reviewer. Licenses are not checked automatically: the repository owner screens each pull request and decides.
- Packs of every audience rating are accepted. `adults` packs are listed in the index with their rating, and the app and the
  website hide them unless the host's audience setting allows them.
- `docs/gallery/index.json` lists every pack, so the app and the website can browse without downloading packs:

```json
{
  "format": 1,
  "packs": [
    {
      "id": "amruthwo.kitchen-rummy", "version": 3, "versionName": "1.2",
      "kind": "game", "name": "Kitchen Rummy", "summary": "…", "language": "en", "author": "amruthwo",
      "players": { "min": 2, "max": 6 }, "audience": "mixed", "tags": ["rummy"], "minutes": 20,
      "requires": [], "uses": ["pack:amruthwo.folk-deck/folk"], "format": "1.0", "license": "CC-BY-4.0",
      "file": "packs/amruthwo.kitchen-rummy-3.jcdx", "size": 48211, "sha256": "…",
      "thumbnail": "thumbs/amruthwo.kitchen-rummy.webp"
    }
  ]
}
```

- Names and summaries are given in the pack's own language. `uses` lists the decks from other packs that a game
  needs, so the app can offer to get them too.
- Pack files are named `<id>-<version>.jcdx`. Only the newest version of each id is listed; older files may stay for
  games that ask for them.
- The app checks the downloaded file against `size` and `sha256` from the index before importing it. The index is built
  by a script from the packs, never edited by hand: `tools/gallery.sh` rebuilds it, and `tools/gallery.sh --check
  --base <old index>` is the pull request check (`.github/workflows/gallery.yml`). The check also fails when a game
  uses a deck the gallery doesn't have, or when `index.json` or `thumbs/` doesn't match the packs.
- The **deck builder** (`docs/builder/`, from `web/src/builder/`) makes and edits packs in the browser. It checks them
  with the app's own checker, compiled from Kotlin to JavaScript (`core/src/jsMain/.../PackTools.kt`). Pictures are
  shrunk to at most 840 pixels (4096 for sheets) and saved again as WebP, which also drops photo metadata. Nothing is
  uploaded.
- Browsing the gallery is the app's second use of the internet, after update checks. It happens only when the person opens
  the gallery.

## 13. Rule templates (1.1)

A rules game picks a **template**, a family of games the app knows how to run, and sets it up from **parts**: each part
is a closed list of choices with a few settings. The app then keeps the rules: it refuses moves that aren't allowed and
says why, runs the turns, deals the next round, keeps the score, plays computer players, and offers hints, as it does
for its built-in games.

There is no scripting: a pack can only choose from what the template offers. That keeps packs safe and small, and means
a game made today still plays the same in later versions of the app.

### 13.1 In the files

- `manifest.json`: `"format": "1.1"`, and `requires` lists the template, such as `["rules:shedding@1"]`.
- `game.json`: `"mode": "rules"`, `"template": "shedding@1"`, and `"parts"`. `decks`, `deal`, `zones` and `tokens` work
  as in freestyle games (zones and tokens are only scenery the template doesn't use). `turns` and `score` are left out:
  the template's own parts replace them.
- An app with only 1.0 refuses such a pack with "This pack needs a newer Just Cards" (it checks both `mode` and
  `requires`).
- One version per template: new parts or effects make a new version (`shedding@2`), and a pack names the one it needs.

### 13.2 Choosing cards: selectors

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

In the Switcheroo deck (`builtin:switcheroo`) the suits are its colors (`coral gold teal plum`), the ranks are
`1` to `9`, `skip`, `reverse`, `draw2`, `wild`, `wild4` and `swap`, and card ids are names such as `teal-7` and `wild`.
Jokers in the standard deck have the rank `joker` and no suit.

### 13.3 Templates

| Template | Status | Games like |
|---|---|---|
| `shedding@1` | 1.1 | Crazy Eights, Switcheroo, and other family games where you match the pile and the first out wins. |
| `blanks@1` | 1.2 | Say What? and other fill-in-the-blank party games (13.8). |
| `tricks@1` | 1.3 | Knockout Whist, Whist, Black Lady, Oh Hell! and other trick games (13.9). |
| `patience@1` | 1.4 | Yukon, Russian Solitaire, Golf solitaire, Klondike and other column solitaires (13.10). |
| `pairs@1` | 1.4 | Pyramid (13.11). |
| `beating@1` | 1.5 | Palace and other beat-the-pile games with table cards (13.12). |
| `sevens@1` | 1.5 | Fan Tan, Sevens, Card Dominoes (13.13). |
| `sevens@2` | 1.6 | Sevens with a trump suit that leads the way, and points by rank (13.13). |
| `rummy@1` | 1.7 | Rummies where the whole hand goes down at once: 5-Star Rummy (13.14). |
| collecting, rummy | planned | Go Fish; Gin Rummy. Each gets its own review first. |

Games that don't fit a template stay freestyle, with the turn and score helpers.

### 13.4 The shedding template (`shedding@1`)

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
| `draw` | `count`: how many to draw when you can't play (a number, or `"until-playable"`). `thenMayPlay`: after drawing you may still play a card that fits (otherwise drawing ends your turn). `mayDrawInstead`: you may draw even when you could play. | 1, true, true |
| `cards` | Special cards: a list of `{ "cards": selector, "wild": bool, "effects": [...] }`. The first entry that matches a played card applies. | none |
| `stack` | `{ "effects": ["draw"] }`: a player told to draw may instead play a card with the same effect, passing the total on. | off |
| `score` | `kind`: `"none"`, `"cards-left"` (each player's cards in hand; lowest wins), or `"points"` (the winner scores the values of everyone's cards left; `values` can map ranks to points, otherwise each rank's `value`). Rounds: `goal` plays rounds until someone reaches it; `rounds` plays that many rounds and then the best total wins (lowest for `"cards-left"`, highest for `"points"`). Give one of them, or neither for a single round. | `"cards-left"`, one round |
| `announce` | A badge by a player's name when they have `at` cards left, with `text` (at most 20 characters). `at` 0 turns it off. | `at` 1, "1 card!" |
| `refill` | When the deck runs out, the pile (all but its top card) is shuffled into a new deck. Always on in 1.1. | on |

**Effects** (closed list for `shedding@1`):

| Effect | What it does |
|---|---|
| `skip` | The next player misses their turn. |
| `reverse` | Play goes the other way. With two players it works like `skip` (setting `"twoPlayers": "skip"` or `"none"`). |
| `draw` | `count`: the next player draws that many and misses their turn (unless `stack` lets them pass it on). |
| `choose-suit` | The player who played it calls the suit (or color, in a pack deck) to follow. |
| `swap-hands` | The player who played it trades hands with a player they choose. |
| `play-again` | The same player takes another turn. |
| `everyone-draws` | `count`: every other player draws that many. |
| `pass-hands` | Everyone passes their whole hand to the next player: `"direction"`: `"left"`, `"right"`, or `"play"` (the way play is going, the default). |
| `discard-matching` | The player who played it also discards every card in their hand of the same suit (or color) as the card just played, onto the pile. After `choose-suit`, the called suit is used. If that empties their hand, they're out as usual. |

Effects run in the order given, so `[{ "effect": "choose-suit" }, { "effect": "draw", "count": 4 }]` is a wild draw
four.

**What the template gives for free:** turn order with the seating circle and direction; the table layout (deck, pile,
hands); "why not" messages from the deck's own names ("That doesn't match the Red 7 or the called color, Blue");
computer players (they play the same way as in Switcheroo: get rid of action cards at the right time, keep wilds
for later, call the color they hold most of); hints; the turn sound and win/lose cues; rounds and the score sheet.

**Points.** With `"kind": "points"`, a card is worth its entry in `values` (by rank id), else its rank's `value` in a
pack deck, else: in the standard deck, A 1, 2 to 10 their number, J Q K 10, joker 25; in the Switcheroo deck, numbers
their number, action cards 20, wild cards 50.

**Rounds.** With `goal` or `rounds`, the scores are running totals; between rounds the table shows the result and
anyone taps Next round, and the next player along starts the next round.

**More about the effects.** `pass-hands` takes `"direction"`: `"left"` (to the next seat), `"right"`, or `"play"` (the
way play is going, the default). `discard-matching` puts the other cards under the one just played, so it stays on
top. A `draw` effect with `stack` on doesn't make the next player miss a turn at once: they either play a card with a
`draw` effect (it needn't match), passing on the total plus its own, or take the total and miss their turn.

**Not in `shedding@1`.** A real "last card" call, with a Catch! button and a penalty for forgetting, needs a fair way to
decide who tapped first between phones; it may come in a later version. People at the table can call it out loud.

The app checks a pack's parts when it opens it, and names anything that doesn't fit: an effect it doesn't know, a
rank no card in the game has, `goal` and `rounds` both given, and so on. The tarot deck can't be used with this
template.

### 13.5 Our built-in games as examples

Crazy Eights is the example at the start of 13.4. Switcheroo, with `"decks": [{ "deck": "builtin:switcheroo" }]` and seven cards each:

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

The template is built so that Crazy Eights and Switcheroo, written this way, play exactly as the built-in games
do; a test plays both side by side over many shuffles and compares every move. The built-in games stay
as they are; the two JSON versions are in the gallery as examples to copy from.

### 13.6 In the deck builder

The Game tab gets a choice at the top: **Freestyle** or **Shedding**. Shedding shows the parts as a form: matching
checkboxes, the draw rule, a list of special cards (pick cards, tick wild, add effects from a menu), stacking, scoring
and the badge. "Start from Crazy Eights" and "Start from Switcheroo" fill it in.

### 13.7 Text cards (1.2)

A deck may say `"kind": "text"`. Its cards carry words instead of a face, and the app draws them in the game's own look
(Say What? draws prompts on the theme's primary container color and answers on the card paper, in the app's font). A
pack with a text deck says `"format": "1.2"` and lists `cards:text@1` in `requires`.

```json
{ "id": "my-prompts", "name": "My prompts", "kind": "text", "color": "#C3EBA8",
  "cards": [
    { "id": "p1", "text": "Grandma's secret ingredient: ____." },
    { "id": "p2", "text": "____ and ____: best friends forever." },
    { "id": "p3", "text": "Tell us about your weekend.", "pick": 2 } ] }
```

- A card has `id`, `text` (1 to 200 characters), optional `count` (1 to 20) and, for a prompt, optional `pick`. Nothing
  else: no `face`, `suit` or `rank`, and the deck has no `suits`, `ranks`, `symbols`, `styles` or `sheets`.
- Three or more underscores mark a blank. A card with a blank, or with `pick`, is a **prompt**; any other card is an
  **answer**. A prompt takes as many answers as it has blanks (at most 3), or `pick` (1 to 3) when it says so; a prompt
  without a blank takes one.
- `color` (optional, `#RRGGBB`): the deck's color for its prompts. Read and checked from 1.2; the app does not draw it yet.
- A picture deck (no `kind`) may not use `text` or `pick` on its cards, nor `color`.

### 13.8 The blanks template (`blanks@1`)

A fill-in-the-blank party game like Say What?: each round a judge turns up a prompt, everyone else plays answers from a
hand face down, the judge turns them over in a shuffled order, reads each one into the prompt, and picks a favorite.
The player who played it scores a point. The judge goes round the table.

```json
{ "mode": "rules", "template": "blanks@1", "decks": [],
  "parts": { "prompts": "my-prompts", "answers": ["my-answers", "more-answers"],
             "hand": 10, "goal": 7, "judge": "rotate", "swap": 1, "mix": true },
  "players": { "min": 3, "max": 12 } }
```

- `parts.prompts` and `parts.answers` (required): a text deck id from this pack, or a list of up to 8. Prompts come from
  the decks' prompt cards and answers from their answer cards, so one deck may hold both.
- `mix` (default false): the host may shuffle in text decks from other installed packs, chosen in Choose a game. That is
  how deck packs (community decks, expansions: `"kind": "deck"` packs holding only text decks) are played.
  (The draft put these under `decks`; they are parts so that `decks` keeps meaning picture decks, and is empty here.)
- `hand` 5 to 12 (default 10), `goal` points to win, 0 to 50, 0 = keep playing (default 7), `judge` `"rotate"` (the
  only value in version 1), `swap` how many times each player may trade in their whole hand in a game, 0 to 3 (default 1).
- `players.min` at least 3; the default is 3 to 12.
- `zones`, `deal` and `tokens` are not used, and refused. The pack's rule sheet comes first in How to play, followed by
  the template's own sections.
- Say What? is a gallery pack on `blanks@1` (`justcards.say-what`, written from design/say-what.txt by
  tools/make-say-what.py) with `"mix": true`. The app draws text cards with "Say What?" at the foot.

### 13.9 The trick-taking template (`tricks@1`) (1.3)

Trick games on the app's own trick engine (the one Hearts, Spades, Oh Hell! and King run on). A pack says
`"format": "1.3"` and lists `rules:tricks@1` in `requires`. Aces are high; follow suit if you can; the highest trump,
or else the highest card of the suit led, takes the trick; the winner leads next. These never change in version 1.

```json
{ "mode": "rules", "template": "tricks@1", "decks": [{ "deck": "builtin:standard" }],
  "parts": { "hands": { "cards": 7, "then": "one-less" },
             "trump": { "kind": "chosen", "by": "most-tricks", "first": "turn-up" },
             "lead":  { "first": "trump-chooser" },
             "score": { "kind": "knockout" } } }
```

That is Knockout Whist. `decks` is exactly one `builtin:standard` (no jokers, ranks or suits: use `remove`); `deal`,
`zones` and `tokens` are refused, the template deals. `players` (in the manifest) 2 to 7, exactly 4 with partners.

| Part | Settings | Default |
|---|---|---|
| `remove` | Selectors (13.2, suit and rank only) of cards taken out before dealing. | none |
| `hands` | `cards`: a number, `"all"` (the deck dealt out evenly, leftovers stay in the deck), or a count by players (`{"3": 17, "4+": 13}`). `then`: `"same"`, `"one-less"` (down to 1, then the game ends) or `"down-up"` (down to 1 and back up). Never more than the deck allows. | `"all"`, `"same"` |
| `trump` | `kind`: `"none"`; `"suit"` with `suit` (`S H D C`); `"turn-up"` (the next card of the deck is turned up; when every card was dealt, the dealer's last card sets trump and stays in their hand); `"rotate"` (hearts, diamonds, clubs, spades, no trump, hand after hand); `"chosen"` with `by` `"dealer"` or `"most-tricks"` (of the last hand; a tie goes to the tied player nearest the dealer's left) and `first` (`"turn-up"` or `"none"`) for the first hand. | `"none"` |
| `lead` | `first`: `"left-of-dealer"`, `"trump-chooser"` (with `"chosen"`; left of the dealer while trump is turned up), or a selector (whoever holds it leads it to the first trick). `breaks`: a suit that can't be led until one has been played, unless the leader holds nothing else. | `"left-of-dealer"` |
| `partners` | `true`: seats 1 and 3 against 2 and 4; tricks and scores go to the team. | `false` |
| `bid` | `{ "kind": "exact", "hook": true }`: after the deal (and trump), each player from the dealer's left says how many tricks they'll take; with `hook` the dealer may not make the bids add up to the hand size. Only with `"score": {"kind": "bid"}`, not with partners. | none |
| `score` | `kind` below; `goal` (points that end the game) or `rounds` (hands), not both. With neither, the game ends when the hands run out, or after one hand with `"same"`. | `"tricks"` |

| `kind` | What scores | Who wins |
|---|---|---|
| `"tricks"` | `per` (default 1) for each trick over `over` (default 0). | Highest |
| `"bid"` | Exactly your bid: `made` (default 10) plus `perTrick` (default 1) times the bid. Missed: 0, or with `"missed": "minus"` minus `perTrick` per trick off. | Highest |
| `"penalty"` | `cards`: `[{ "cards": selector, "points": n }]`, the first that matches counts. `moon`: taking every penalty card scores 0 for you and the total for everyone else. | Lowest |
| `"knockout"` | Take no tricks in a hand and you're out. Needs `"then": "one-less"`; no `goal`, `rounds` or partners; no scores are kept. | Last left, or the taker of the one-card hand's trick |

**For free:** the trick layout, badges ("took 3", "bid 2 · took 1", "out"), status lines, How to play sections written
from the parts after the pack's rule sheet, computer players (play to win tricks, or to dodge penalty cards; bid as
Oh Hell!'s do; choose the suit they hold most of), hints, sounds and the score sheet. Choices on the wire: `trump`
(value `S H D C`) and `bid` (a number). Oh Hell! written as parts plays exactly as the built-in game
(TricksTemplateTest). Not in version 1: passing cards, a stock to draw from, honors, bidding for trump or in partners.

### 13.10 The columns-and-foundations template (`patience@1`) (1.4)

One-player solitaires dealt into columns that are built on and played off, onto foundations. A pack says
`"format": "1.4"`, lists `rules:patience@1` in `requires`, and has `"players": {"min": 1, "max": 1}` (or none).
`decks` is exactly one `builtin:standard`; `deal`, `zones` and `tokens` are refused, the template deals.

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

That is Yukon.

| Part | Settings | Default |
|---|---|---|
| `columns` | `count` 1 to 10. `cards`: how many each column gets, a list (one per column) or one number for all. `down`: how many of those lie face down, a list, a number, or `"klondike"` (column *n*, counted from 0, has *n*). The deal takes 52 cards at most. | 7 columns, Klondike's deal (1 to 7 cards, `"klondike"`) |
| `build` | `by`: a card goes on a column card one rank higher: `"alternate"` (colors), `"suit"`, `"any"`, or `"none"` (columns are never built on). | `"alternate"` |
| `move` | What can be picked up from a column: `"run"` (a face-up card and the ordered cards on it), `"any-group"` (any face-up card and everything on it, in order or not), `"one"` (the top card only). | `"run"` |
| `empty` | What an empty column takes: `"king"` (a king, or a group starting with one), `"any"`, `"none"`. | `"king"` |
| `foundations` | `kind` `"suits"`: four piles, ace up to king by suit; won when all 52 are home. `"single"`: one pile that takes a column's top card one rank above or below its own in any suit, with `wrap` (ace and king are next to each other) or `kingStops` (nothing goes on a king), not both; won when every column is empty. `"single"` needs `build` `"none"`. | `"suits"` |
| `stock` | `kind` `"none"` (the deal must use all 52); `"waste"`: a tap turns `count` (1 or 3) cards onto a waste pile, whose top card can be played; `passes`, times through the stock, 1 to 10 or `"unlimited"`; `"foundation"`: a tap turns one card onto the single foundation, and one starts it (Golf; needs `"single"` foundations). The stock holds the cards the columns didn't take. | `"waste"`, 1, `"unlimited"` |

Uncovered face-down cards turn over. A suits game moves cards between columns and foundations (and back); a single
pile only takes. The score is the cards home (suits) or the cards left in the columns (single). The game ends lost when
nothing can ever make progress again (for `"any-group"` the app searches the possible shuffles, and gives up, not
ending the game, when the search grows too big).

**For free:** the solitaire layout (columns under a top row of stock, waste and foundations), taps that send a card
home or to the best column, Finish (when every card is face up and the rest can go home), hints, status lines, How to
play sections written from the parts, the win cascade and sounds. Klondike written as parts (Klondike's deal,
`"alternate"`, `"run"`, `"king"`, `"suits"`, a waste of 1 with unlimited passes) plays exactly as the built-in game
(PatienceTemplateTest compares every move of 80 deals). Not in version 1: free cells, two decks, runs taken off whole
(FreeCell and Spider stay built in), foundations that start at another rank, and redeals.

### 13.11 The pairs template (`pairs@1`) (1.4)

One-player solitaires where cards come off in pairs that add up to a number. A pack says `"format": "1.4"`, lists
`rules:pairs@1` in `requires`, and plays with one `builtin:standard` deck, one player, no `deal`, `zones` or `tokens`.

```json
{ "mode": "rules", "template": "pairs@1", "decks": [{ "deck": "builtin:standard" }],
  "parts": { "layout": "pyramid", "sum": 13, "stock": { "passes": 3 }, "win": "pyramid" } }
```

| Part | Settings | Default |
|---|---|---|
| `layout` | `"pyramid"` only in version 1: 28 cards face up in seven rows, each overlapping the row above. A card is free when neither card below it is still there. | `"pyramid"` |
| `sum` | 2 to 26. Two free cards adding up to it come off together (ace 1, jack 11, queen 12, king 13); a card worth it on its own (the king, for 13) comes off alone. | 13 |
| `stock` | The other 24 cards, the top one face up. A tap turns it onto a waste pile. The tops of the stock and the waste are free too. `passes`: times through, 1 to 10 or `"unlimited"`. | 3 passes |
| `win` | `"pyramid"` (clear the pyramid) or `"all"` (every card, stock and waste included). | `"pyramid"` |

Playing: tap a card worth the sum to take it off; otherwise tap one card, then its partner, or drag one onto the
other. A tap on the stock turns it, unless the card already picked pairs with the stock's top card. The score is the
cards taken off; the game ends lost when no pair can ever be made again.

**On the wire** (protocol unchanged): the view's game vars have `layout` `"pyramid"`, `grid` (the pyramid's card ids
by place, row by row from the top, as dealt; a card no longer in zone `pyramid` has come off), `lift` (the free cards),
`auto` (the cards that come off alone) and `pairs` (`id:partner|partner,...` for each free card that has a partner).
A pair is a move of both cards to zone `out`. Both clients draw the pyramid (Android TableLayout.pyramid, web
table.ts pyramid), with the rows half a card apart.

### 13.12 The beating template (`beating@1`) (1.5)

Shedding games where each play must beat the pile, with cards on the table in front of each player: Palace and its
cousins. A pack says `"format": "1.5"`, lists `rules:beating@1` in `requires`, gives `players` (2 to 8; the app's
default is 2 to 5), and plays with one `builtin:standard` deck; `deal`, `zones` and `tokens` are refused, the template
deals.

```json
{ "mode": "rules", "template": "beating@1", "decks": [{ "deck": "builtin:standard" }],
  "parts": {
    "table":    { "down": 3, "up": 3, "swap": true },
    "hand":     { "cards": 3, "refill": true },
    "beat":     { "by": "equal-or-higher", "aces": "high" },
    "same":     true,
    "cards":    [{ "cards": { "rank": "2" }, "effect": "reset" }, { "cards": { "rank": "10" }, "effect": "burn" }],
    "burnFour": true,
    "end":      "last-loses" } }
```

That is Palace, and also what a pack gets with no parts at all.

| Part | Settings | Default |
|---|---|---|
| `table` | `down`, 0 to 5: cards dealt face down in front of each player. `up`, 0 to 5: cards dealt face up on top of them. `swap`: before play, everyone may swap cards between their hand and their face-up cards, then taps Ready. | 3, 3, `true` |
| `hand` | `cards`, 1 to 10: the hand dealt to each player. `refill`: while the deck lasts, a player draws back up to that many after playing; `false` deals the whole deck into the hands. `(down + up + cards)` times the most players must be 52 or less. | 3, `true` |
| `beat` | `by`: a card goes on the pile if it is `"equal-or-higher"` or strictly `"higher"` than its top card. `aces`: `"high"` or `"low"`. | `"equal-or-higher"`, `"high"` |
| `same` | Several cards of the same rank may be played together. | `true` |
| `cards` | Up to 13 special cards, each a card choice (section 13.4: `suit` and/or `rank`) with an `effect`: `"reset"` (goes on anything, and anything goes on it), `"burn"` (goes on anything; the pile is out of the game and the same player goes again), `"lower"` (goes on anything; the next card must be the same rank or lower), `"invisible"` (goes on anything; the next card must beat the card under it). | 2 resets, 10 burns |
| `burnFour` | Four cards of the same rank on top of the pile, played by anyone, burn it too. | `true` |
| `end` | `"last-loses"`: players drop out as they run out of cards; the last one holding any loses and everyone else wins. `"first-wins"`: the first one out wins. | `"last-loses"` |

Playing: the player with the lowest plain card starts. On your turn, play from your hand; when it is empty and the
deck is gone, from your face-up cards; then your face-down ones, blind, one at a time by place. A blind card that
doesn't go is picked up with the pile. Instead of playing you may always pick up the pile. A player who leaves has
their cards burned.

**On the wire** (protocol unchanged): zone `discard` is the pile, `burned` the burned cards (face down), and each
player has `down:<id>` (hidden, by place) and `up:<id>` (public). Game vars: `layout` `"palace"`, `phase` (`swap`,
`play`), `ready:<id>`, `out` (the players out, in order), `blind` (the turn player's `down:` zone when they must play
blind). A swap is a move of one hand card to `up:<id>` at an index; a play is a move of the selected cards to
`discard` (Option `selection`), a blind card a move `from`/`at`; Choose `ready` and `take`. Both clients draw each
player's table cards face up over face down, overlapping by `PALACE_DROP` of a card (Android TableLayout.palaceRows,
web table.ts palaceRows), with a third pile for the burned cards.

**For free:** computer players, hints (what to play, which cards to put face up), status lines, badges (ready, out
1st, loses), How to play sections written from the parts, and sounds. Not in version 1: jokers, two decks, playing
out of turn, and special cards that skip or reverse.

### 13.13 The sevens template (`sevens@1`, 1.5; `sevens@2`, 1.6)

Layout games where the cards are built out from a middle rank in four suit rows: Fan Tan (Sevens, Card Dominoes). A
pack says `"format": "1.5"`, lists `rules:sevens@1` in `requires`, gives `players` (2 to 8; the app's default is 3 to
8), and plays with one `builtin:standard` deck; no `deal`, `zones` or `tokens`. All 52 cards are dealt.

```json
{ "mode": "rules", "template": "sevens@1", "decks": [{ "deck": "builtin:standard" }],
  "parts": {
    "start": { "rank": "7", "first": { "suit": "D", "rank": "7" } },
    "pass":  { "when": "stuck", "chips": 1 },
    "score": { "kind": "chips", "chips": 20, "perCard": 1 } } }
```

That is Fan Tan, and also what a pack gets with no parts at all.

| Part | Settings | Default |
|---|---|---|
| `start` | `rank`: the rank each row starts from. `first`: the card whose holder plays first, one card of that rank (`{"suit": "D", "rank": "7"}`), or `"any"`: the player left of the dealer starts a row with any card of the rank. | `"7"`, the 7 of diamonds |
| `pass` | `when`: `"stuck"` (you may pass only when nothing fits) or `"any"`. `chips`, 0 to 10: what a pass pays into the pot (chips scoring only). | `"stuck"`, 1 |
| `score` | `kind` `"chips"`: everyone starts with `chips` (1 to 1000); the first one out takes the pot and `perCard` (0 to 10) chips from each player for every card they still hold; deal again until someone has none, then the most chips wins. `"cards-left"`: everyone else scores the cards they hold, to a `goal` (1 to 10000) or for a number of `rounds` (1 to 50), not both, lowest total winning; with neither, one round. | `"chips"`, 20, 1 |

**Version 2** (`sevens@2`, `"format": "1.6"`, `rules:sevens@2` in `requires`) takes the same parts and two more settings:

| Part | Settings | Default |
|---|---|---|
| `trump` | A suit (`"S"`, `"H"`, `"D"` or `"C"`) whose row leads the way: a card of another suit can be played only once the trump card of the same rank is down, going up and going down. The trump card of the starting rank is played first, so `start.first` must be that card or left out. | none |
| `score.values` | With `"cards-left"`: what a card left in hand costs, by rank id (0 to 1000), as in shedding. A rank not listed costs its number: ace 1, jack 11, queen 12, king 13. Without it, every card costs 1. | none |

Sevens in the gallery is `{"trump": "C", "pass": {"when": "stuck", "chips": 0}, "score": {"kind": "cards-left",
"goal": 100, "values": {"J": 10, "Q": 10, "K": 10}}}`.

Playing: a card goes on its suit's row next to the card at either end, one rank lower or higher; a row is started by
its card of the starting rank. If nobody at all can play, the round ends and the player with the fewest cards goes out
first.

**On the wire** (protocol unchanged): zones `row:S`, `row:H`, `row:C`, `row:D` (public), each in rank order. Game
vars: `layout` `"sevens"`, `start` (the starting rank as a number), `phase` (`play`, `scored`), `pot`, `round`,
`passed` (who passed last time round). A play is a move of one card to its row (any move of a single card to a row,
`table` or `discard` is sent to the right row); Choose `pass` and `next`. Both clients draw the rows as fans with a
place for every rank, ace on the left, so every card's index shows (Android TableLayout.sevens, web table.ts sevens):
one under another, or two by two when that gives bigger cards, overlapping by up to `SEVENS_OVERLAP` on a short screen.

**For free:** computer players, hints, status lines, a pot line over the rows, How to play sections written from the
parts, and sounds. Not in version 1: other starting cards per suit, rows that wrap round from king to ace, and
two decks.

### 13.14 The rummy template (`rummy@1`, 1.7)

Rummies where you put your whole hand together before you go out: 5-Star Rummy, Three Thirteen and their relatives. A
pack says `"format": "1.7"`, lists `rules:rummy@1` in `requires`, gives `players` (2 to 10), and names one deck,
`builtin:five-suit` or `builtin:standard`; no `deal`, `zones` or `tokens`.

```json
{ "mode": "rules", "template": "rummy@1", "decks": [{ "deck": "builtin:five-suit" }],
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

**`builtin:five-suit`** is ace to king in spades, hearts, clubs, diamonds and stars (suit id `T`), 65 cards. Freestyle
games on format 1.7 may use it too, with `jokers`, `ranks` and `suits` as for `builtin:standard`. Clients always show its
suits in five colors.

Playing: hands are 3 to 13 cards. An ace is low in runs, and a wild card can't stand for a rank the deck doesn't have.
People make their own melds: a meld stays in its owner's hand until they go out or have had their last turn, and cards
not in one count, also if they could have been melded. A card in a meld that is melded again leaves the old one, which
comes apart if it no longer is one. The card taken from the discard pile can't go straight back unless that goes out.

**On the wire** (protocol 6, for the fifth suit): game vars `layout` `"melds"`, `suits` `"five"` with the five-suit deck,
`wild` (this round's wild rank), `phase` (`draw`, `play`, `scored`), `round`, `out` (who went out), `lasts` (who has a
last turn to come), `groups` and `labels` (as in Ladder Rummy), `sheet:<player>`, and `mine`, the viewer's own melds as
card ids (`"1,2,3;4,5,6"`), which nobody else is sent. A meld is a move of the cards from your hand to your hand, with
`index` to add to a meld you have; Choose `split` (`value`: a card of the meld) and `next`. Going out is discarding the
last card that isn't in a meld.

**For free:** computer players, hints (also a meld you hold but haven't made), status lines, a scoresheet, and How to
play sections written from the parts. Not in version 1: knocking, adding cards to other players' melds, and partners.

## 14. Examples

### A freestyle game with a standard deck (no pictures, about 2 KB)

`manifest.json`

```json
{
  "format": "1.0", "kind": "game", "id": "justcards.tutorial-war", "version": 1,
  "name": "War (tutorial)", "language": "en",
  "author": { "name": "Just Cards" }, "license": "CC0-1.0",
  "players": { "min": 2, "max": 2 }, "audience": "kids", "requires": [],
  "files": { "game.json": { "sha256": "…", "size": 210 }, "rules/en.md": { "sha256": "…", "size": 900 } }
}
```

`game.json`

```json
{
  "mode": "freestyle",
  "decks": [{ "deck": "builtin:standard" }],
  "zones": [{ "id": "battle", "name": "Battle", "kind": "row", "owner": "each", "visibility": "public", "layout": "spread" }],
  "deal": [{ "to": "hands", "count": "all" }],
  "turns": { "show": false },
  "score": { "show": false }
}
```

### A drawn deck (no pictures, about 6 KB)

Sixty number cards, 1 to 15 in four colors, with one style:

```json
{
  "id": "numbers",
  "name": "Number cards",
  "shape": { "width": 250, "height": 350, "radius": 20 },
  "suits": [
    { "id": "red",  "name": "Red",  "color": "#C62828", "symbol": "dot" },
    { "id": "blue", "name": "Blue", "color": "#1565C0", "symbol": "dot" },
    { "id": "green","name": "Green","color": "#2E7D32", "symbol": "dot" },
    { "id": "gold", "name": "Gold", "color": "#B8860B", "symbol": "dot" }
  ],
  "ranks": [
    { "id": "1", "label": "1", "value": 1 }, { "id": "2", "label": "2", "value": 2 },
    { "id": "15", "label": "15", "value": 15 }
  ],
  "symbols": { "dot": { "path": "M50 0 A50 50 0 1 1 49.9 0 Z", "viewBox": [0, 0, 100, 100] } },
  "styles": {
    "big": {
      "background": "{suit.color}",
      "elements": [
        { "type": "ellipse", "x": 35, "y": 85, "w": 180, "h": 180, "fill": "#FFFFFF" },
        { "type": "text", "text": "{rank.label}", "x": 125, "y": 205, "size": 100, "align": "center",
          "font": "display", "weight": "bold", "color": "{suit.color}" }
      ]
    }
  },
  "back": { "style": "builtin" },
  "cards": [
    { "id": "red-1", "suit": "red", "rank": "1", "face": { "style": "big" } }
  ]
}
```

(The ranks and cards lists are shortened here; the real file lists all 15 ranks and 60 cards.)

### A layered picture deck (about 900 KB)

A standard 52-card deck with custom courts: number cards use the `number` style with pips, the twelve courts use a
`portrait` style with one piece of art each, and one back picture. Twelve pictures of about 60 KB and one back, instead of
53 full pictures (about 3.5 MB).

## 15. Decisions

Settled at review, 2026-12-12:

1. Pack ids are `owner.name`, kept unique by the gallery.
2. The game file is `game.json` (the plan said `setup.json`).
3. Packs are at most 10 MB, with the other limits of section 9.
4. Pictures need no particular license. Credits are recommended, not required. The repository owner screens gallery
   pull requests by hand.
5. Adult-rated packs are allowed in the gallery and hidden by the audience setting.
6. One extension, `.jcdx`, for games and deck-only packs, told apart by `kind`.

Settled at review of version 1.1, 2026-12-13 (from the rule templates draft):

7. One version per template (`shedding@2` for new effects), rather than listing effects in `requires`.
8. Deal counts by players work in freestyle games too.
9. "Last card" is only a badge in `shedding@1`; a real call waits for a later version.
10. `shedding@1` has two more effects than first drafted: `pass-hands` and `discard-matching`. "The next card must be
    higher" belongs in another template.
11. Scoring is cards left or points, for one round, up to a `goal`, or for a fixed number of `rounds`.
12. Crazy Eights and Switcheroo stay built in; their JSON versions are gallery examples, and a test plays each against
    the built-in game over many shuffles and checks every move matches.
13. American English for the format, like the rest of the app (user, 2026-12-13): `color`, `center`, `{suit.color}`.
    The 1.0 spellings stay readable.
