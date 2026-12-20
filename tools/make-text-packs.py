#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Writes a text deck pack folder, examples/packs/<name>/, for each design/text-decks/<name>.txt: decks of prompts and
answers that a fill-in-the-blank game with "mix" (Say What?) can shuffle in. Edit the .txt files, not the packs.
tools/make-example-packs.py runs this too; then build each folder with PackTool into docs/gallery/packs/ and run
tools/gallery.sh. With --thumbs, also draws examples/thumbs/<name>.webp (three of its cards, as the app draws them;
needs Chromium, python websockets, ImageMagick and a fresh `./gradlew :web:solo`).

The After Dark decks are Cards Against Humanity's card text (CC BY-NC-SA 2.0), credited in each pack and not titled
or styled with their name; adults only. Each set is its own pack, so any one can be taken down alone.
"""
import json
import os
import re
import shutil
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
SRC = os.path.join(ROOT, "design", "text-decks")
OUT = os.path.join(ROOT, "examples", "packs")
THUMBS = os.path.join(ROOT, "examples", "thumbs")
sys.path.insert(0, os.path.dirname(__file__))
make_say_what = __import__("make-say-what")

CAH = {
    "license": "CC-BY-NC-SA-2.0", "audience": "adults",
    "credit": "Card text from Cards Against Humanity (cardsagainsthumanity.com), CC BY-NC-SA 2.0, as listed at "
              "mdsc.info/dropbox/cah. Not endorsed by Cards Against Humanity, LLC. Just Cards is free and not sold.",
    "source": "https://mdsc.info/dropbox/cah/",
}
# name: (pack title, version, summary, extra settings)
PACKS = {
    "after-dark-base": ("After Dark: Base set", 1, "The base set of the party game everyone knows: crude, rude and adults only.", CAH),
    "after-dark-expansion-2": ("After Dark: Second expansion", 1, "The second official expansion. Adults only.", CAH),
    "after-dark-expansion-3": ("After Dark: Third expansion", 1, "The third official expansion. Adults only.", CAH),
    "after-dark-canada": ("After Dark: Canadian expansion", 1, "The Canadian expansion, eh. Adults only.", CAH),
    "after-dark-holiday": ("After Dark: Holiday pack", 1, "The holiday pack. Adults only.", CAH),
    "after-dark-pax-2013": ("After Dark: PAX 2013 packs", 1, "The gamer cards from PAX East and PAX Prime 2013. Adults only.", CAH),
    "after-dark-fan-cards": ("After Dark: Fan cards", 1, "Extra cards written by fans (BoardGameGeek lists). Adults only.",
                             dict(CAH, credit="Fan-written cards for Cards Against Humanity, collected on BoardGameGeek and listed at "
                                              "mdsc.info/dropbox/cah (CC BY-NC-SA 2.0 like the game). Not endorsed by Cards Against Humanity, LLC.")),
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


def build(name):
    title, version, summary, s = PACKS[name]
    prompts, answers = make_say_what.parse(open(os.path.join(SRC, name + ".txt"), encoding="utf-8").read())
    shutil.rmtree(os.path.join(OUT, name), ignore_errors=True)
    deck = {"id": "cards", "name": title, "kind": "text", "cards":
            # A prompt without a blank (a question) says "pick", or it would be read as an answer.
            [dict({"id": f"p{i + 1}", "text": t}, **({"pick": p or 1} if p or not re.search("_{3,}", t) else {})) for i, (t, p) in enumerate(prompts)] +
            [{"id": f"a{i + 1}", "text": t} for i, t in enumerate(answers)]}
    write(name, "decks/cards.json", deck)
    m = {"format": "1.2", "kind": "deck", "id": "justcards." + name, "version": version, "versionName": f"1.{version - 1}",
         "name": title, "summary": f"{summary} {len(prompts)} prompts and {len(answers)} answers to mix into Say What?.",
         "language": "en", "author": {"name": "Just Cards", "url": "https://github.com/amruthwo/JustCards"},
         "license": s["license"], "audience": s["audience"], "tags": ["party", "words", "say-what"],
         "requires": ["cards:text@1"]}
    write(name, "rules/en.md", f"# {title}\n\nA text deck for Say What?: in Choose a game, tap Decks under Say What? and tick it.\n\n{s['credit']}\n")
    thumb = os.path.join(THUMBS, name + ".webp")
    if os.path.exists(thumb):
        shutil.copy(thumb, os.path.join(OUT, name, "thumb.webp"))
        m["thumbnail"] = "thumb.webp"
    write(name, "manifest.json", m)
    return prompts, answers


def thumbs():
    """Three cards per deck on the felt (a prompt between two answers), squared to 512 like the other thumbnails."""
    import subprocess, threading, functools, http.server, base64, time
    import importlib
    store = importlib.import_module("make-store")
    class Quiet(http.server.SimpleHTTPRequestHandler):
        def log_message(self, *a):
            pass
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), functools.partial(Quiet, directory=os.path.join(ROOT, "docs")))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        with store.Browser(width=900, height=700, mobile=False) as b:
            b.open(f"http://127.0.0.1:{server.server_port}/play/", local={"jcClient": "textthumb1", "jcName": "Thumb"}, wait=3)
            b.wait_for("typeof jcCardSvg === 'function'")
            b.eval("document.querySelectorAll('dialog[open]').forEach((d) => d.close())")
            for name in PACKS:
                prompts, answers = make_say_what.parse(open(os.path.join(SRC, name + ".txt"), encoding="utf-8").read())
                short = sorted(answers, key=len)
                p = min((t for t, _ in prompts if "____" in t), key=len)
                codes = [f"text/answer:{short[len(short) // 3]}", f"text/prompt:{p}", f"text/answer:{short[len(short) // 5]}"]
                b.eval(f"({store.DRAW})({json.dumps(codes)})")
                time.sleep(0.2)
                shot = b.call("Page.captureScreenshot", format="png", clip={"x": 0, "y": 0, "width": store.W, "height": store.H, "scale": store.SCALE})
                os.makedirs(THUMBS, exist_ok=True)
                subprocess.run(["magick", "png:-", "-gravity", "center", "-background", store.FELT, "-extent", "600x600",
                                "-resize", "512x512", "-strip", "-quality", "86", os.path.join(THUMBS, name + ".webp")],
                               input=base64.b64decode(shot["data"]), check=True)
    finally:
        server.shutdown()


def main():
    if "--thumbs" in sys.argv:
        thumbs()
    for name in PACKS:
        p, a = build(name)
        print(f"wrote examples/packs/{name}: {len(p)} prompts, {len(a)} answers")


if __name__ == "__main__":
    main()
