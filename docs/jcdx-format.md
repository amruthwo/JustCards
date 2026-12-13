# The `.jcdx` format (draft 1)

Status: **version 1.0, approved 2026-12-12.** Later versions may add to it, but may not change what a 1.0 file means.
Section 13 (rule templates) is a preview and not part of 1.0.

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
8. [Credits and licences](#8-credits-and-licences)
9. [Limits](#9-limits)
10. [Versioning and features](#10-versioning-and-features)
11. [How the app uses a pack](#11-how-the-app-uses-a-pack)
12. [The gallery](#12-the-gallery)
13. [Rule templates (preview, not in 1.0)](#13-rule-templates-preview-not-in-10)
14. [Examples](#14-examples)
15. [Decisions](#15-decisions)

## 1. Principles

- **Data only.** A file never contains code: no scripts, no SVG files, no HTML, no fonts. Rules are chosen from parts
  the app already knows (section 13); everything else is left to the players.
- **Untrusted by default.** Every file is checked before anything in it is used (section 9). A file that fails a check is
  refused as a whole, with a reason the person can understand.
- **Small.** The cheapest card is one the app already has (built-in decks). Next is a card described as shapes and text
  (a few hundred bytes). Pictures come last, and the builder shrinks them.
- **Credits travel with the art.** Each picture can name its author, source and licence. Editing or re-exporting a pack keeps them.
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
  recognise the file from its first bytes without unpacking it.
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
| `license` | yes | An SPDX licence expression for the pack's own text and data (section 8). Pictures carry their own credits. |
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
    { "id": "jam",    "name": "Jam",    "colour": "#B3261E", "symbol": "jam" },
    { "id": "bread",  "name": "Bread",  "colour": "#8B5A2B", "symbol": "bread" }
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
| `suits` | Optional. The deck's own suits. Each has an `id`, a `name`, a `colour` and a `symbol` (a name from `symbols`). The four standard suits are always available as `S`, `H`, `D`, `C` with our own symbols, so a deck that uses them lists nothing. |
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
  aspect ratio; if it isn't, it is scaled to cover the card and centred.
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
    { "type": "text",   "text": "Spread it", "x": 125, "y": 290, "size": 28, "align": "centre", "font": "display" },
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
| `symbol` | `name` from the deck's `symbols` or a suit id (`"S"`, `"jam"`), box `x y w h`, optional `fill` (default the suit's colour), optional `rotate` (0 or 180). |
| `text` | `text` (text or translations), `x y` (the baseline point), `size`, `align` (`start`, `centre`, `end`), optional `font` (`display` or `body`: the app's own two fonts), `weight` (`normal`, `bold`), `colour`, `maxWidth` (shrinks to fit), `rotate` (0 or 180). At most 200 characters. |
| `image` | `image` (and `cell` for sheets), box `x y w h`, optional `fit` (`cover` or `contain`). This is how layered cards work: a drawn frame, one picture of art, drawn text. |
| `pips` | The standard pip layout for the card's rank (as on our playing cards), drawn with the card's suit symbol. Optional `area` `x y w h`. Only for ranks 2 to 10 or their own ranks with a `value` of 1 to 10. |

- Colours are `#RRGGBB` or `#RRGGBBAA`.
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
      { "type": "text", "text": "{rank.label}", "x": 125, "y": 335, "size": 30, "align": "centre", "colour": "{suit.colour}" }
    ]
  },
  "portrait": {
    "background": "#FFF8E7",
    "elements": [
      { "type": "image", "image": "{art}", "x": 30, "y": 50, "w": 190, "h": 250 },
      { "type": "text", "text": "{name}", "x": 125, "y": 330, "size": 24, "align": "centre", "font": "display" }
    ]
  }
}
```

```json
{ "id": "jam-7", "suit": "jam", "rank": "7", "face": { "style": "number" } }
{ "id": "jam-q", "suit": "jam", "rank": "Q", "name": "Queen of Jam", "face": { "style": "portrait", "art": "img/queen-of-jam.webp" } }
```

- Blanks are `{name}`, `{label}`, `{rank.label}`, `{rank.name}`, `{suit.name}`, `{suit.colour}`, `{suit.symbol}`, and any
  other key given in the card's `face` (such as `art` above). An unknown blank is an error.
- A style may not use another style.
- This is the main space saver for picture decks: one frame and twelve pieces of art can stand in for 54 full pictures.

### 5.4 Path data

Shapes use the same path text as SVG's `d` attribute, which is only coordinates and letters, never a script:
commands `M L H V C S Q T A Z` in upper and lower case. The app parses it itself; there is no SVG engine involved. A path
is at most 8,000 characters, and a deck's paths at most 200 KB in total. Fill rule: non-zero.

## 6. game.json

Version 1.0 games are **freestyle with helpers**: the app sets up the table and can keep turns and scores, and the players
enforce the rules, as with a real deck. Rule templates come later (section 13) and use the same file.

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
    { "id": "chip", "name": "Chip", "colour": "#F2C14E", "each": 10 }
  ]
}
```

| Field | Meaning |
|---|---|
| `mode` | `"freestyle"` in 1.0. `"rules"` is reserved for templates (section 13). |
| `decks` | What goes into the draw pile. Each item is one of: `builtin:standard` (optional `jokers` 0 to 2, `copies`, `ranks` and `suits` to keep only some, for example a 32-card deck), `builtin:tarot`, `builtin:switcheroo`, a deck in this pack (`"deck": "pantry"`), or a deck in another pack (below). `copies` (default 1) repeats the whole deck. |
| `zones` | Places on the table besides the draw pile, the discard pile and the hands, which every game has. `kind`: `pile` (a stack) or `row` (cards side by side). `owner`: absent for shared, `"each"` for one per player. `visibility`: `public`, `owner` or `hidden`. `layout`: `stack`, `spread` or `fan`. At most 12 zones. |
| `deal` | Steps run in order at the start of each hand. `to`: `hands`, `discard`, a zone id, or `table`. `count`: per player for `hands` and `each`-owned zones, otherwise in total. `faceUp`: default false. `count: "all"` deals out the whole deck. |
| `turns` | Optional helper: the app shows whose turn it is and a "done" button passes it on. `direction`: `clockwise` or `counterclockwise`. `first`: `left-of-dealer`, `dealer` or `random`. |
| `score` | Optional helper: a score sheet the host keeps. `start`, optional `goal`, and `lowWins` for games where the lowest score wins. |
| `tokens` | Optional counters and chips: `id`, `name`, `colour` or `image`, and `each` (how many each player starts with) or `shared` (how many sit in the middle). At most 8 kinds. |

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

## 8. Credits and licences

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
  the licence is not known.
- The manifest's `license` covers the pack's own data and text, such as the rule sheet and the drawings. It is usually the
  creator's choice. The builder suggests `CC-BY-4.0`.
- The app shows the credits on the pack's page and on the table's info screen.
- Editing a pack keeps every credit for pictures that are still in it, and sets `basedOn`. The editor never removes a credit
  for a picture it keeps.
- The app never refuses a pack because of its licence or missing credits. The gallery owner decides what is merged (section 12).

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

Other checks:

- Every JSON file is UTF-8, parses, and matches the schema for its format version. Numbers must be finite.
- Every reference resolves: pictures, sheets, cells, suits, ranks, symbols, styles, decks and zones.
- Pictures are decoded only after their header has passed the size checks, and decoded at the size they will be shown.
- Nothing in a pack is ever run, opened in a web view, or written outside the app's own storage.

## 10. Versioning and features

- `format` is `major.minor`. A **minor** version only adds optional things, so a 1.0 reader can read a 1.3 file, ignoring
  what it doesn't know. A **major** version changes meaning; a reader refuses a major version it doesn't know and says to
  update the app.
- Anything a game cannot be played correctly without goes in `requires`, even inside a minor version. A reader refuses a pack
  with a feature it doesn't know, naming it. Feature names are lowercase with a version, such as `sheets@1`.
- Exporters write the lowest `format` and the shortest `requires` list that fit the pack.

Feature names defined so far:

| Feature | Meaning |
|---|---|
| (none) | Format 1.0 as written here: pictures, drawings, styles, sheets, freestyle games. Needs no entry. |
| `rules:<template>@<n>` | Reserved for rule templates (section 13), such as `rules:shedding@1`. |
| `part:<name>@<n>` | Reserved for template parts, such as `part:effect.skip@1`. |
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
  and centred: a tarot-shaped card is as tall as the others and narrower, with the table showing at its sides. Cards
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
  with a higher `version` for updates. It also lists each picture's credit and licence (or "none given") for the
  reviewer. Licences are not checked automatically: the repository owner screens each pull request and decides.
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

## 13. Rule templates (preview, not in 1.0)

This section shows where the format is going, so that 1.0 leaves room for it. It is not part of 1.0 and will be specified
and reviewed separately.

A game with `"mode": "rules"` picks a **template**, a family of games the app knows how to run, and builds the game from
**parts**: small, named pieces of rules, each from a fixed list, each with settings.

```json
{
  "mode": "rules",
  "template": "shedding@1",
  "decks": [{ "deck": "pantry" }],
  "deal": [{ "to": "hands", "count": 7 }, { "to": "discard", "count": 1, "faceUp": true }],
  "parts": {
    "match": { "any": ["suit", "rank"] },
    "draw": { "when": "cannot-play", "count": 1, "thenMayPlay": true },
    "cards": [
      { "cards": { "rank": "8" }, "wild": true, "then": [{ "effect": "choose-suit" }] },
      { "cards": { "rank": "2" }, "then": [{ "effect": "draw", "who": "next", "count": 2, "stack": true }] },
      { "cards": { "label": "S" }, "then": [{ "effect": "skip" }] },
      { "cards": { "label": "R" }, "then": [{ "effect": "reverse" }] }
    ],
    "end": { "when": "hand-empty" },
    "score": { "loserPoints": "card-values", "goal": 100, "lowWins": true },
    "call": { "name": "Last card!", "penalty": 2 }
  }
}
```

- Planned templates, each built on a family of games we already have: **shedding** (from Crazy Eights and Switcheroo),
  **trick-taking** (from Hearts, Spades and Euchre), **rummy** (from Ladder Rummy), and **collecting** (from Go Fish).
- Each part is a closed list of choices. The effect list for shedding would start with skip, reverse, draw N, choose suit or
  colour, swap hands, play again, and pass a card, and grow from release to release.
- A file lists the template and every part it uses in `requires`, so an older app can refuse it clearly.
- The same JSON could describe some of our built-in games, which would then double as gallery examples.
- Games that don't fit a template stay freestyle, with the turn and score helpers.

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

Sixty number cards, 1 to 15 in four colours, with one style:

```json
{
  "id": "numbers",
  "name": "Number cards",
  "shape": { "width": 250, "height": 350, "radius": 20 },
  "suits": [
    { "id": "red",  "name": "Red",  "colour": "#C62828", "symbol": "dot" },
    { "id": "blue", "name": "Blue", "colour": "#1565C0", "symbol": "dot" },
    { "id": "green","name": "Green","colour": "#2E7D32", "symbol": "dot" },
    { "id": "gold", "name": "Gold", "colour": "#B8860B", "symbol": "dot" }
  ],
  "ranks": [
    { "id": "1", "label": "1", "value": 1 }, { "id": "2", "label": "2", "value": 2 },
    { "id": "15", "label": "15", "value": 15 }
  ],
  "symbols": { "dot": { "path": "M50 0 A50 50 0 1 1 49.9 0 Z", "viewBox": [0, 0, 100, 100] } },
  "styles": {
    "big": {
      "background": "{suit.colour}",
      "elements": [
        { "type": "ellipse", "x": 35, "y": 85, "w": 180, "h": 180, "fill": "#FFFFFF" },
        { "type": "text", "text": "{rank.label}", "x": 125, "y": 205, "size": 100, "align": "centre",
          "font": "display", "weight": "bold", "colour": "{suit.colour}" }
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
4. Pictures need no particular licence. Credits are recommended, not required. The repository owner screens gallery
   pull requests by hand.
5. Adult-rated packs are allowed in the gallery and hidden by the audience setting.
6. One extension, `.jcdx`, for games and deck-only packs, told apart by `kind`.
