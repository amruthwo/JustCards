#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Writes the family packs on beating@1, sevens@1, sevens@2 and rummy@1 (docs/jcdx-format.md 13.12 to 13.14) into
examples/packs/<name>/: Palace, Fan Tan, Sevens and 5-Star Rummy. tools/make-example-packs.py runs this too; tools/build-packs.sh then builds the .jcdx into the
gallery and tools/gallery.sh rebuilds its index. Raise a pack's version whenever its rules or parts change.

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

PACKS = {
    "palace": {
        "version": 1, "name": "Palace", "minutes": 15, "tags": ["family", "shedding", "classic"], "template": "beating@1",
        "players": (2, 5), "cover": ["10H", "2S", "AC"],
        "summary": "Three cards face down, three face up, three in hand. Play equal or higher, burn the pile with a ten, and don't be the last one holding cards.",
        "parts": {
            "table": {"down": 3, "up": 3, "swap": True},
            "hand": {"cards": 3, "refill": True},
            "beat": {"by": "equal-or-higher", "aces": "high"},
            "same": True,
            "cards": [{"cards": {"rank": "2"}, "effect": "reset"}, {"cards": {"rank": "10"}, "effect": "burn"}],
            "burnFour": True,
            "end": "last-loses",
        },
        "rules": """# Palace

Get rid of your cards before everyone else does. The last one still holding cards loses.

- Everyone gets three cards face down on the table, three face up on top of them, and three in hand.
- Before play starts, you may swap cards between your hand and your face-up cards. Good cards face up help later.
- On your turn, play a card equal to or higher than the top of the pile, or several of the same rank together.
  Aces are high. While the deck lasts, draw back up to three cards.
- Can't play, or don't want to? Pick up the whole pile.
- A **2** goes on anything, and anything goes on it. A **10** goes on anything and burns the pile: it's out of the
  game, and you play again. Four of the same rank in a row burn the pile too.
- When your hand is empty and the deck is gone, play your face-up cards, then your face-down ones, blind. If a
  face-down card doesn't go, you pick up the pile with it.
""",
    },
    "fan-tan": {
        "version": 1, "name": "Fan Tan", "minutes": 15, "tags": ["family", "classic", "chips"], "template": "sevens@1",
        "players": (3, 8), "cover": ["6H", "7H", "8H"],
        "summary": "Build each suit out from the sevens, up and down. Can't play? Pay a chip into the pot. First to empty their hand takes it.",
        "parts": {
            "start": {"rank": "7", "first": {"suit": "D", "rank": "7"}},
            "pass": {"when": "stuck", "chips": 1},
            "score": {"kind": "chips", "chips": 20, "perCard": 1},
        },
        "rules": """# Fan Tan

Also known as Sevens or Card Dominoes. Be the first to play all your cards.

- All the cards are dealt out. Everyone starts with 20 chips.
- Whoever holds the 7 of diamonds plays it first.
- The sevens start four rows, one for each suit. Cards go next to them in order: up to the king on one side, down to
  the ace on the other. A row only grows at its ends.
- On your turn, play one card that fits. If you can, you must. If you can't, pass and pay a chip into the pot.
- The first to play their last card takes the pot, plus a chip from each player for every card they still hold.
- Deal again until someone runs out of chips. The most chips wins.
""",
    },
    "sevens": {
        "version": 2, "name": "Sevens", "minutes": 20, "tags": ["family", "classic"], "template": "sevens@2", "format": "1.6",
        "players": (3, 8), "cover": ["7C", "8C", "7D"],
        "summary": "Fan Tan with clubs in charge: no other suit can get ahead of the clubs row. Cards left in your hand cost their value.",
        "parts": {
            "trump": "C",
            "start": {"rank": "7", "first": {"suit": "C", "rank": "7"}},
            "pass": {"when": "stuck", "chips": 0},
            "score": {"kind": "cards-left", "goal": 100, "values": {"J": 10, "Q": 10, "K": 10}},
        },
        "rules": """# Sevens

Be the first to play all your cards. Clubs are trumps, and they lead the way.

- All the cards are dealt out. Whoever holds the 7 of clubs plays it first.
- The sevens start four rows, one for each suit. Cards go next to them in order: up to the king on one side, down to
  the ace on the other. A row only grows at its ends.
- **No suit gets ahead of clubs.** A card of another suit has to wait until the club of the same rank is down: the
  9 of diamonds waits for the 9 of clubs, and the 5 of hearts waits for the 5 of clubs.
- On your turn, play one card that fits. If you can, you must. If you can't, pass.
- When someone plays their last card, the round ends, and everyone else adds up the cards they still hold: an ace is 1,
  number cards count their number, and the jack, queen and king are 10 each.
- Deal again until someone reaches 100 points. The lowest score wins.
""",
    },
    "five-star-rummy": {
        "version": 1, "name": "5-Star Rummy", "minutes": 45, "tags": ["family", "rummy"], "template": "rummy@1", "format": "1.7",
        "deck": "builtin:five-suit", "players": (2, 7), "cover": ["JT", "QT", "KT"],
        "summary": "Rummy with a fifth suit: stars. Eleven rounds, from three cards to thirteen, and the wild card changes every round.",
        "parts": {
            "deck": {"copies": 2, "jokers": 6, "remove": [{"rank": ["A", "2"]}]},
            "hands": {"from": 3, "to": 13},
            "wild": {"jokers": True, "rank": "hand-size"},
            "melds": {"set": 3, "run": 3, "suited": True, "real": 1},
            "out": {"kind": "whole-hand", "last-turns": True},
            "score": {"values": {"J": 11, "Q": 12, "K": 13}, "wild": 20, "joker": 50},
        },
        "rules": """# 5-Star Rummy

Put your whole hand together as sets and runs before the others do. The lowest score wins.

- Two decks with **five suits**: spades, hearts, clubs, diamonds and stars. They run from 3 to king, with six jokers.
- Eleven rounds. Everyone gets three cards in the first, one more every round, and thirteen in the last.
- **The wild card changes every round:** 3s with three cards, 4s with four, up to jacks, queens and kings with eleven,
  twelve and thirteen. Jokers are always wild.
- On your turn, draw from the deck or take the top of the discard pile. Then discard one card.
- A **set** is three or more cards of the same rank. A **run** is three or more in a row in one suit. Wild cards stand in
  for any card, but every set and run needs at least one card that isn't wild.
- When every card but one is in a set or run, go out: discard that last card and lay the rest down. Everyone else gets
  one more turn.
- Cards you didn't put in a set or run count against you, even if you could have: number cards their number, jacks 11,
  queens 12, kings 13, this round's wild card 20 and jokers 50.
""",
    },
}


def build(folder, p):
    tricks.shutil.rmtree(os.path.join(tricks.OUT, folder), ignore_errors=True)
    lo, hi = p["players"]
    m = {
        "format": p.get("format", "1.5"), "kind": "game", "id": f"justcards.{folder}", "version": p["version"], "versionName": f"1.{p['version'] - 1}",
        "name": p["name"], "summary": p["summary"],
        "language": "en", "author": {"name": "Just Cards", "url": "https://github.com/amruthwo/JustCards"},
        "license": "CC0-1.0", "audience": "kids", "tags": p["tags"],
        "requires": [f"rules:{p['template']}"], "players": {"min": lo, "max": hi}, "minutes": p["minutes"],
    }
    thumb = os.path.join(tricks.THUMBS, folder + ".webp")
    tricks.write(folder, "game.json", {"mode": "rules", "template": p["template"], "decks": [{"deck": p.get("deck", "builtin:standard")}], "parts": p["parts"]})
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
