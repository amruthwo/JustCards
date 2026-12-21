#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Writes the example pack folders in examples/packs/ (sources for docs/jcdx-format.md examples and the gallery).
Build them into .jcdx files with tools/build-packs.sh."""
import json, os, shutil, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "examples", "packs")

def write(folder, path, data):
    p = os.path.join(OUT, folder, path)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        f.write(data if isinstance(data, str) else json.dumps(data, indent=1, ensure_ascii=False) + "\n")

def manifest(id, name, kind, summary, players=None, tags=(), credits=(), minutes=None, audience="kids", version=1, format="1.0"):
    m = {"format": format, "kind": kind, "id": id, "version": version, "versionName": f"{version}.0", "name": name, "summary": summary,
         "language": "en", "author": {"name": "Just Cards", "url": "https://github.com/amruthwo/JustCards"},
         "license": "CC0-1.0", "audience": audience, "tags": list(tags), "requires": []}
    if players: m["players"] = {"min": players[0], "max": players[1]}
    if minutes: m["minutes"] = minutes
    if credits: m["credits"] = list(credits)
    return m

shutil.rmtree(OUT, ignore_errors=True)

# 1. A freestyle game on the standard deck: no pictures at all.
write("tutorial-war", "manifest.json", manifest("justcards.tutorial-war", "War (tutorial)", "game",
      "The classic two-player card battle, set up for you. A first example of a pack.", (2, 2), ["tutorial", "classic"], minutes=15))
write("tutorial-war", "game.json", {
    "mode": "freestyle",
    "decks": [{"deck": "builtin:standard"}],
    "zones": [{"id": "battle", "name": "Battle", "kind": "row", "owner": "each", "visibility": "public", "layout": "spread"},
              {"id": "won", "name": "Won", "kind": "pile", "owner": "each", "visibility": "hidden", "layout": "stack"}],
    "deal": [{"to": "hands", "count": "all"}],
})
write("tutorial-war", "rules/en.md", """# War

Each player starts with half the deck, face down.

1. Both players turn over their top card into their **Battle** row at the same time.
2. The higher card wins both cards. Put them on your **Won** pile. Aces are high.
3. If the cards tie, it's war: each player puts three cards face down, then one face up. The higher face-up card wins
   everything in both rows.
4. When your hand runs out, pick up your Won pile and keep going.

Whoever ends up with every card wins. Agree a time limit if you're in a hurry: then most cards wins.

This pack is an example for making your own: it uses the built-in deck, two zones for each player, and a deal.
""")

# 2. A drawn deck: sixty number cards in four colors, a few kilobytes, no pictures.
colors = [("red", "Red", "#C62828"), ("blue", "Blue", "#1565C0"), ("green", "Green", "#2E7D32"), ("gold", "Gold", "#B8860B")]
numbers = {
    "id": "numbers", "name": "Number cards", "shape": {"width": 250, "height": 350, "radius": 20},
    "suits": [{"id": c, "name": n, "color": h, "symbol": "dot"} for c, n, h in colors],
    "ranks": [{"id": str(i), "label": str(i), "value": i} for i in range(1, 16)],
    "symbols": {"dot": {"path": "M50 0 A50 50 0 1 1 49.99 0 Z", "viewBox": [0, 0, 100, 100]}},
    "styles": {"big": {"background": "{suit.color}", "elements": [
        {"type": "rect", "x": 14, "y": 14, "w": 222, "h": 322, "radius": 12, "stroke": "#FFFFFF", "strokeWidth": 4},
        {"type": "ellipse", "x": 35, "y": 85, "w": 180, "h": 180, "fill": "#FFFFFF"},
        {"type": "text", "text": "{rank.label}", "x": 125, "y": 210, "size": 104, "align": "center", "font": "display", "weight": "bold", "color": "{suit.color}", "maxWidth": 160}]}},
    "back": {"background": "#2B2D42", "elements": [
        {"type": "rect", "x": 14, "y": 14, "w": 222, "h": 322, "radius": 12, "stroke": "#F2C14E", "strokeWidth": 4},
        {"type": "symbol", "name": "red", "x": 70, "y": 120, "w": 50, "h": 50},
        {"type": "symbol", "name": "blue", "x": 130, "y": 120, "w": 50, "h": 50},
        {"type": "symbol", "name": "green", "x": 70, "y": 180, "w": 50, "h": 50},
        {"type": "symbol", "name": "gold", "x": 130, "y": 180, "w": 50, "h": 50}]},
    "cards": [{"id": f"{c}-{i}", "suit": c, "rank": str(i), "face": {"style": "big"}} for c, _, _ in colors for i in range(1, 16)],
}
write("number-cards", "manifest.json", manifest("justcards.number-cards", "Number cards", "deck",
      "Sixty cards numbered 1 to 15 in four colors, drawn by the app. An example of a drawn deck.", None, ["deck", "numbers"],
      # 2: the 1.1 spellings (color, center, {suit.color}).
      version=2, format="1.1"))
write("number-cards", "decks/numbers.json", numbers)

# 3. A game that borrows the number deck from its pack, with tokens, turns and a score sheet.
write("number-climb", "manifest.json", manifest("justcards.number-climb", "Number Climb", "game",
      "Build a climbing row of numbers before anyone else. Uses the Number cards pack.", (2, 5), ["tutorial", "family"], minutes=15,
      # 2: the 1.1 spelling of the token's color.
      version=2, format="1.1"))
write("number-climb", "game.json", {
    "mode": "freestyle",
    "decks": [{"deck": "pack:justcards.number-cards/numbers", "version": 1}],
    "zones": [{"id": "climb", "name": "Climb", "kind": "row", "owner": "each", "visibility": "public", "layout": "spread"}],
    "deal": [{"to": "hands", "count": 5}, {"to": "discard", "count": 1, "faceUp": True}],
    "turns": {"show": True},
    "score": {"show": True, "goal": 3},
    "tokens": [{"id": "boost", "name": "Boost", "color": "#F2C14E", "each": 2}],
})
write("number-climb", "rules/en.md", """# Number Climb

On your turn:

1. Draw a card from the deck, or take the top card of the discard pile.
2. You may play one card from your hand onto the end of your **Climb** row. It must be higher than the card before it.
3. Discard one card, then tap **Done**.

**Boosts.** Twice a game you may hand in a Boost token to play a second card on your turn.

When your Climb row has six cards, you win the round: tap **Score +1**, then the host starts a new round.
The first to 3 points wins.

This pack is an example: it borrows its cards from the Number cards pack, and uses a zone for each player,
tokens, turns and a score sheet.
""")

# 4. A picture deck with credits: the 22 trumps of the 1909-1910 Rider-Waite-Smith tarot (public domain).
majors = ["The Fool", "The Magician", "The High Priestess", "The Empress", "The Emperor", "The Hierophant", "The Lovers",
          "The Chariot", "Strength", "The Hermit", "Wheel of Fortune", "Justice", "The Hanged Man", "Death", "Temperance",
          "The Devil", "The Tower", "The Star", "The Moon", "The Sun", "Judgement", "The World"]
for i in range(22):
    dst = os.path.join(OUT, "tarot-trumps", "img", f"major-{i}.webp")
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    shutil.copyfile(os.path.join(ROOT, "web", "static", "tarot", f"major-{i}.webp"), dst)
write("tarot-trumps", "decks/trumps.json", {
    "id": "trumps", "name": "Tarot trumps", "shape": {"width": 250, "height": 419, "radius": 12},
    "back": {"style": "builtin"},
    "cards": [{"id": f"major-{i}", "label": str(i), "name": n, "face": {"image": f"img/major-{i}.webp"}} for i, n in enumerate(majors)],
})
write("tarot-trumps", "manifest.json", manifest("justcards.tarot-trumps", "Tarot trumps", "deck",
      "The 22 trumps of the 1909 Rider-Waite-Smith tarot. An example of a picture deck with credits.", None, ["deck", "tarot"],
      credits=[{"files": [f"img/major-{i}.webp" for i in range(22)], "title": "Rider-Waite-Smith tarot (1910 printing)",
                "author": "Pamela Colman Smith", "source": "https://commons.wikimedia.org/wiki/Category:Rider-Waite_tarot_deck",
                "license": "LicenseRef-PD", "changes": "Cut around each card's printed frame with an even margin (the printing "
                "often sits off-center on the card), resized to 400 x 670 and converted to WebP"}], audience="mixed",
      # 2: the pictures re-centered on their printed frames (tools/make-tarot.sh); 3: the frame found reliably on every card;
      # 4: American spelling in the credit.
      version=4))
# 5 and 6. Rules games (format 1.1): our built-in Crazy Eights and Switcheroo written as shedding@1 parts, to copy from.
# SheddingTest checks that these parts play exactly as the built-in games do.
def rules_manifest(*a, **k):
    m = manifest(*a, **k)
    m["format"] = "1.1"; m["requires"] = ["rules:shedding@1"]
    return m

write("crazy-eights-rules", "manifest.json", rules_manifest("justcards.crazy-eights-rules", "Crazy Eights (as rules)", "game",
      "Crazy Eights written with the shedding template. Copy it in the deck builder to make your own matching game.",
      (2, 7), ["tutorial", "family", "rules"], minutes=15))
write("crazy-eights-rules", "game.json", {
    "mode": "rules", "template": "shedding@1",
    "decks": [{"deck": "builtin:standard"}],
    "deal": [{"to": "hands", "count": {"2": 7, "3+": 5}}],
    "parts": {
        "start": {"turnUp": 1, "notWith": [{"rank": "8"}]},
        "match": {"by": ["suit", "rank"]},
        "draw": {"count": 1, "thenMayPlay": True, "mayDrawInstead": True},
        "cards": [{"cards": {"rank": "8"}, "wild": True, "effects": [{"effect": "choose-suit"}]}],
        "score": {"kind": "cards-left"},
        "announce": {"at": 1, "text": "1 card!"},
    },
})
write("crazy-eights-rules", "rules/en.md", """# Crazy Eights (as rules)

This is the app's own Crazy Eights, written as a **rules** pack on the shedding template, so you can see how one is
made. In the gallery, tap **Open in the builder**, give it your own name on the About tab, and try your own rules: make
2s draw two, let jacks skip, or play to 100 points.

Play a card that matches the top card's suit or rank. Eights are wild: play one on anything and call the suit.
If you can't play, draw a card. The first player out wins.
""")

act = ["skip", "reverse", "draw2", "wild", "wild4", "swap"]
write("switcheroo-rules", "manifest.json", rules_manifest("justcards.switcheroo-rules", "Switcheroo (as rules)", "game",
      "Switcheroo written with the shedding template, with its own deck. Copy it to make your own action-card game.",
      (2, 8), ["tutorial", "family", "rules"], minutes=20))
write("switcheroo-rules", "game.json", {
    "mode": "rules", "template": "shedding@1",
    "decks": [{"deck": "builtin:switcheroo"}],
    "deal": [{"to": "hands", "count": 7}],
    "parts": {
        "start": {"turnUp": 1, "notWith": [{"rank": act}]},
        "match": {"by": ["suit", "rank"]},
        "cards": [
            {"cards": {"rank": "skip"}, "effects": [{"effect": "skip"}]},
            {"cards": {"rank": "reverse"}, "effects": [{"effect": "reverse", "twoPlayers": "skip"}]},
            {"cards": {"rank": "draw2"}, "effects": [{"effect": "draw", "count": 2}]},
            {"cards": {"rank": "wild"}, "wild": True, "effects": [{"effect": "choose-suit"}]},
            {"cards": {"rank": "wild4"}, "wild": True, "effects": [{"effect": "choose-suit"}, {"effect": "draw", "count": 4}]},
            {"cards": {"rank": "swap"}, "wild": True, "effects": [{"effect": "choose-suit"}, {"effect": "swap-hands"}]},
        ],
        "score": {"kind": "cards-left"},
    },
})
write("switcheroo-rules", "rules/en.md", """# Switcheroo (as rules)

The app's own Switcheroo, written as a **rules** pack on the shedding template. In the gallery, tap **Open in the
builder**, give it your own name on the About tab, and try your own twists: let draw cards stack, make everyone pass
their hands, or play several rounds.

Match the top card's color or value. Skip, Reverse and Draw 2 act on the next player; wild cards call a color; Wild
Draw 4 also gives the next player four cards; Swap trades your hand with another player's. First out wins.
""")

print("wrote", ", ".join(sorted(os.listdir(OUT))))

# Thumbnails: examples/thumbs/<folder>.webp, drawn by the deck builder's own thumbnail code (see docs/PROGRESS.md).
THUMBS = os.path.join(ROOT, "examples", "thumbs")
for folder in sorted(os.listdir(OUT)):
    t = os.path.join(THUMBS, folder + ".webp")
    if not os.path.exists(t):
        continue
    shutil.copy(t, os.path.join(OUT, folder, "thumb.webp"))
    mp = os.path.join(OUT, folder, "manifest.json")
    m = json.load(open(mp, encoding="utf-8"))
    m["thumbnail"] = "thumb.webp"
    write(folder, "manifest.json", m)

# Say What? is written from design/say-what.txt by its own tool.
import subprocess  # noqa: E402
subprocess.run([sys.executable, os.path.join(ROOT, "tools", "make-say-what.py")], check=True)
subprocess.run([sys.executable, os.path.join(ROOT, "tools", "make-text-packs.py")], check=True)
subprocess.run([sys.executable, os.path.join(ROOT, "tools", "make-trick-packs.py")], check=True)
subprocess.run([sys.executable, os.path.join(ROOT, "tools", "make-solitaire-packs.py")], check=True)
subprocess.run([sys.executable, os.path.join(ROOT, "tools", "make-family-packs.py")], check=True)
