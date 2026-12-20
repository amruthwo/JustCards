#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Writes the solitaire packs (patience@1 and pairs@1, docs/jcdx-format.md 13.10 and 13.11) into examples/packs/<name>/:
Yukon, Russian Solitaire, Golf solitaire and Pyramid. tools/make-example-packs.py runs this too; tools/build-packs.sh
then builds the .jcdx into the gallery and tools/gallery.sh rebuilds its index. Raise a pack's version whenever its
rules or parts change.

With --thumbs, also draws examples/thumbs/<name>.webp (three cards on the felt, as the store covers are drawn).
"""
import importlib.util
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
sys.path.insert(0, os.path.join(ROOT, "tools"))

# The writing and thumbnail code is shared with the trick packs.
_spec = importlib.util.spec_from_file_location("make_trick_packs", os.path.join(ROOT, "tools", "make-trick-packs.py"))
tricks = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(tricks)

YUKON = {"columns": {"count": 7, "cards": [1, 6, 7, 8, 9, 10, 11], "down": [0, 1, 2, 3, 4, 5, 6]},
         "build": {"by": "alternate"}, "move": "any-group", "empty": "king",
         "foundations": {"kind": "suits"}, "stock": {"kind": "none"}}

PACKS = {
    "yukon": {
        "version": 1, "name": "Yukon", "minutes": 10, "tags": ["solitaire", "classic"], "template": "patience@1",
        "cover": ["KS", "QH", "JC"],
        "summary": "Like Klondike with every card dealt: move any face-up group, however mixed, onto a card one higher of the other color.",
        "parts": YUKON,
        "rules": """# Yukon

A cousin of Klondike with no stock: every card is dealt at the start.

- Seven columns: the first has one card, the others six to eleven, with the top five of each face up.
- Build the columns down in alternating colors: a red 6 goes on a black 7.
- You can move any face-up card together with all the cards on top of it, even if they aren't in order.
- Only a king, or a group starting with a king, can go into an empty column.
- Send the aces to the four foundations and build each suit up to the king. Get all 52 home to win.
""",
    },
    "russian-solitaire": {
        "version": 1, "name": "Russian Solitaire", "minutes": 10, "tags": ["solitaire", "classic"], "template": "patience@1",
        "cover": ["9D", "10D", "JD"],
        "summary": "Yukon's harder sister: the same deal and the same free moves, but the columns build down by suit.",
        "parts": {**YUKON, "build": {"by": "suit"}},
        "rules": """# Russian Solitaire

Played exactly like Yukon, with one change that makes it much harder.

- Seven columns: the first has one card, the others six to eleven, with the top five of each face up.
- Build the columns down **by suit**: the 6 of hearts goes only on the 7 of hearts.
- You can move any face-up card together with all the cards on top of it, even if they aren't in order.
- Only a king, or a group starting with a king, can go into an empty column.
- Build each suit up from the ace on the foundations. Get all 52 home to win.
""",
    },
    "golf-solitaire": {
        "version": 1, "name": "Golf solitaire", "minutes": 5, "tags": ["solitaire", "quick"], "template": "patience@1",
        "cover": ["5C", "6H", "7S"],
        "summary": "Clear seven columns onto one pile, a card one higher or lower each time, before the stock runs out.",
        "parts": {"columns": {"count": 7, "cards": 5, "down": 0}, "build": {"by": "none"}, "move": "one", "empty": "none",
                  "foundations": {"kind": "single", "kingStops": True}, "stock": {"kind": "foundation"}},
        "rules": """# Golf solitaire

A quick game of looking ahead. Like golf, the fewer cards left at the end, the better.

- Seven columns of five cards, all face up. One card from the stock starts the pile.
- Move the top card of any column onto the pile if it is one rank above or below the pile's top card, in any suit:
  a 6 or an 8 goes on a 7. You can go up and down as you like: 7, 8, 7, 6.
- Nothing goes on a king, and aces and kings are not next to each other.
- When nothing fits, turn the next card of the stock onto the pile.
- Clear all 35 cards to win. Otherwise, your score is the cards left in the columns.
""",
    },
    "pyramid": {
        "version": 1, "name": "Pyramid", "minutes": 5, "tags": ["solitaire", "quick"], "template": "pairs@1",
        "cover": ["6H", "KS", "7C"],
        "summary": "Clear a pyramid of 28 cards by pairing any two that add up to thirteen. Kings go on their own.",
        "parts": {"layout": "pyramid", "sum": 13, "stock": {"passes": 3}, "win": "pyramid"},
        "rules": """# Pyramid

A simple adding game: pairs that make thirteen come off.

- 28 cards are dealt face up in a pyramid of seven rows. The other 24 make the stock.
- An ace counts 1, a jack 11, a queen 12 and a king 13. Number cards count their number.
- Take off two free cards that add up to 13, such as a 6 and a 7, or a queen and an ace. A king comes off by itself.
- A card is free when no card in the row below covers it. The top cards of the stock and the waste are free too.
- Tap the stock to turn its card onto the waste. You may go through the stock three times.
- Clear the whole pyramid to win.
""",
    },
}


def build(folder, p):
    tricks.shutil.rmtree(os.path.join(tricks.OUT, folder), ignore_errors=True)
    m = {
        "format": "1.4", "kind": "game", "id": f"justcards.{folder}", "version": p["version"], "versionName": f"1.{p['version'] - 1}",
        "name": p["name"], "summary": p["summary"],
        "language": "en", "author": {"name": "Just Cards", "url": "https://github.com/amruthwo/JustCards"},
        "license": "CC0-1.0", "audience": "kids", "tags": p["tags"],
        "requires": [f"rules:{p['template']}"], "players": {"min": 1, "max": 1}, "minutes": p["minutes"],
    }
    thumb = os.path.join(tricks.THUMBS, folder + ".webp")
    tricks.write(folder, "game.json", {"mode": "rules", "template": p["template"], "decks": [{"deck": "builtin:standard"}], "parts": p["parts"]})
    tricks.write(folder, "rules/en.md", p["rules"])
    if os.path.exists(thumb):
        tricks.shutil.copy(thumb, os.path.join(tricks.OUT, folder, "thumb.webp"))
        m["thumbnail"] = "thumb.webp"
    tricks.write(folder, "manifest.json", m)


def main():
    if "--thumbs" in sys.argv:
        tricks.PACKS = PACKS
        tricks.thumbs()
    for folder, p in PACKS.items():
        build(folder, p)
        print(f"wrote examples/packs/{folder}")


if __name__ == "__main__":
    main()
