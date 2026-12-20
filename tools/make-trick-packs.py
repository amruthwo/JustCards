#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Writes the trick-taking game packs (tricks@1, docs/jcdx-format.md 13.9) into examples/packs/<name>/: Knockout Whist,
Whist and Black Lady. tools/make-example-packs.py runs this too; tools/build-packs.sh then builds the .jcdx into the
gallery and tools/gallery.sh rebuilds its index. Raise a pack's version whenever its rules or parts change.

With --thumbs, also draws examples/thumbs/<name>.webp (three cards on the felt, as the store covers are drawn).
"""
import json
import os
import shutil
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
OUT = os.path.join(ROOT, "examples", "packs")
THUMBS = os.path.join(ROOT, "examples", "thumbs")
sys.path.insert(0, os.path.join(ROOT, "tools"))

PACKS = {
    "knockout-whist": {
        "version": 1, "name": "Knockout Whist", "players": [2, 7], "minutes": 20, "tags": ["tricks", "family"],
        "cover": ["7H", "AS", "KD"],
        "summary": "Seven cards, then six, then five: take at least one trick each hand or you're out. Last one standing wins.",
        "parts": {"hands": {"cards": 7, "then": "one-less"},
                  "trump": {"kind": "chosen", "by": "most-tricks", "first": "turn-up"},
                  "lead": {"first": "trump-chooser"}, "score": {"kind": "knockout"}},
        "rules": """# Knockout Whist

A quick, friendly trick game for 2 to 7 players, and a good first trick game.

- The first hand has seven cards each. The next card is turned up, and its suit is trump.
- Follow suit if you can. If you can't, you may play a trump, or anything else. The highest trump, or else the highest
  card of the suit led, takes the trick.
- Take no tricks in a hand and you're knocked out.
- Whoever took the most tricks looks at their new cards, chooses trump, and leads. Each hand has one card fewer.
- The last player left wins, or whoever takes the single trick of the one-card hand.
""",
    },
    "whist": {
        "version": 1, "name": "Whist", "players": [4, 4], "minutes": 30, "tags": ["tricks", "partners", "classic"],
        "cover": ["AH", "KH", "QH"],
        "summary": "The classic partnership trick game. The dealer's last card sets trump; score a point for every trick over six.",
        "parts": {"hands": {"cards": "all"}, "trump": {"kind": "turn-up"}, "partners": True,
                  "score": {"kind": "tricks", "over": 6, "goal": 5}},
        "rules": """# Whist

Four players in two partnerships: you and the player across from you.

- All the cards are dealt, thirteen each. The dealer's last card is shown to everyone; its suit is trump for the hand.
- The player left of the dealer leads. Follow suit if you can; otherwise play a trump or anything else. The highest
  trump, or else the highest card of the suit led, takes the trick.
- Your side scores a point for each trick it takes over six (seven tricks score 1, thirteen score 7).
- The first side to 5 points wins. (Honors are not counted.)
""",
    },
    "black-lady": {
        "version": 1, "name": "Black Lady", "players": [3, 7], "minutes": 30, "tags": ["tricks", "family"],
        "cover": ["2C", "AH", "QS"],
        "summary": "Hearts without the passing: dodge every heart and, above all, the queen of spades. Lowest score wins.",
        "parts": {"trump": {"kind": "none"}, "lead": {"first": {"suit": "C", "rank": "2"}, "breaks": "H"},
                  "score": {"kind": "penalty", "cards": [{"cards": {"suit": "H"}, "points": 1},
                                                         {"cards": {"suit": "S", "rank": "Q"}, "points": 13}],
                            "moon": True, "goal": 100}},
        "rules": """# Black Lady

The ancestor of Hearts, for 3 to 7 players, with no cards passed.

- All the cards are dealt out evenly; any left over stay out of the hand.
- Whoever holds the 2 of clubs leads it. Follow suit if you can; otherwise play anything. There is no trump.
- Every heart you take costs 1 point, and the queen of spades costs 13.
- Hearts can't be led until a heart has been played, unless you hold nothing else.
- Take every heart and the queen in one hand ("shooting the moon") and you score nothing, while everyone else scores 26.
- When someone reaches 100, the lowest score wins.
""",
    },
}


def write(folder, name, data):
    path = os.path.join(OUT, folder, name)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        if isinstance(data, str):
            f.write(data)
        else:
            json.dump(data, f, indent=1, ensure_ascii=False)
            f.write("\n")


def build(folder, p):
    shutil.rmtree(os.path.join(OUT, folder), ignore_errors=True)
    m = {
        "format": "1.3", "kind": "game", "id": f"justcards.{folder}", "version": p["version"], "versionName": f"1.{p['version'] - 1}",
        "name": p["name"], "summary": p["summary"],
        "language": "en", "author": {"name": "Just Cards", "url": "https://github.com/amruthwo/JustCards"},
        "license": "CC0-1.0", "audience": "kids", "tags": p["tags"],
        "requires": ["rules:tricks@1"], "players": {"min": p["players"][0], "max": p["players"][1]}, "minutes": p["minutes"],
    }
    thumb = os.path.join(THUMBS, folder + ".webp")
    write(folder, "game.json", {"mode": "rules", "template": "tricks@1", "decks": [{"deck": "builtin:standard"}], "parts": p["parts"]})
    write(folder, "rules/en.md", p["rules"])
    if os.path.exists(thumb):
        shutil.copy(thumb, os.path.join(OUT, folder, "thumb.webp"))
        m["thumbnail"] = "thumb.webp"
    write(folder, "manifest.json", m)


def thumbs():
    """Three cards on the felt, squared to 512 like the other thumbnails."""
    import base64, functools, http.server, importlib, subprocess, threading, time
    store = importlib.import_module("make-store")

    class Quiet(http.server.SimpleHTTPRequestHandler):
        def log_message(self, *a):
            pass
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), functools.partial(Quiet, directory=os.path.join(ROOT, "docs")))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        with store.Browser(width=900, height=700, mobile=False) as b:
            b.open(f"http://127.0.0.1:{server.server_port}/play/", local={"jcClient": "trickthumb1", "jcName": "Thumb"}, wait=3)
            b.wait_for("typeof jcCardSvg === 'function'")
            b.eval("document.querySelectorAll('dialog[open]').forEach((d) => d.close())")
            for folder, p in PACKS.items():
                b.eval(f"({store.DRAW})({json.dumps(p['cover'])})")
                time.sleep(0.3)
                shot = b.call("Page.captureScreenshot", format="png", clip={"x": 0, "y": 0, "width": store.W, "height": store.H, "scale": store.SCALE})
                os.makedirs(THUMBS, exist_ok=True)
                subprocess.run(["magick", "png:-", "-gravity", "center", "-background", store.FELT, "-extent", "600x600",
                                "-resize", "512x512", "-strip", "-quality", "86", os.path.join(THUMBS, folder + ".webp")],
                               input=base64.b64decode(shot["data"]), check=True)
    finally:
        server.shutdown()


def main():
    if "--thumbs" in sys.argv:
        thumbs()
    for folder, p in PACKS.items():
        build(folder, p)
        print(f"wrote examples/packs/{folder}")


if __name__ == "__main__":
    main()
