#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Writes the built-in games for House of Cards, the store on the website (docs/gallery/index.html):
docs/gallery/games.json (from core Store, through Play solo's jcStore hook) and a cover picture for each game,
docs/gallery/covers/<id>.webp: three cards fanned on the felt, drawn by the web client's own card art (jcCardSvg),
as the app draws them (StoreScreen.kt, Fan). Also covers/soon.webp, three face-down cards, for games to come.

Run after `./gradlew :web:solo` whenever a game is added or its cover or card art changes:
    python3 tools/make-store.py
Needs Chromium, python `websockets`, and ImageMagick (`magick`).
"""
import base64
import functools
import http.server
import json
import os
import subprocess
import sys
import threading
import time

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
sys.path.insert(0, os.path.join(ROOT, "tools", "webtest"))
from cdp import Browser  # noqa: E402

OUT = os.path.join(ROOT, "docs", "gallery")
W, H, SCALE = 300, 200, 2  # the cover is 3:2, drawn at 600 x 400
FELT = next(t for t in json.load(open(os.path.join(ROOT, "design", "themes.json")))["themes"] if t["id"] == "classic")["table"]["base"]

# Three cards on the felt, turned about a point under the card
# (StoreScreen.kt Fan: 68% of the height, 3% above the middle, transformOrigin 0.5, 1.6; 16 degrees apart).
DRAW = """(codes) => {
  let el = document.getElementById('jcCover');
  if (!el) { el = document.createElement('div'); el.id = 'jcCover'; document.body.append(el); }
  el.style.cssText = 'position:fixed;left:0;top:0;width:%dpx;height:%dpx;z-index:2147483647;overflow:hidden;background:%s';
  const h = %d * 0.68, w = h * 250 / 350;
  el.innerHTML = codes.map((c, i) => {
    const a = (i - (codes.length - 1) / 2) * 16;
    return `<div style="position:absolute;width:${w}px;height:${h}px;left:${(%d - w) / 2}px;top:${(%d - h) / 2 - %d * 0.03}px;
      transform-origin:50%% 160%%;transform:rotate(${a}deg)">${jcCardSvg(c).replace('<svg ', '<svg width="100%%" height="100%%" ')}</div>`;
  }).join('');
  // Wait for the court and tarot pictures inside the cards (the same cache serves the SVG <image>s).
  const hrefs = [...el.querySelectorAll('image')].map((i) => i.getAttribute('href') || i.getAttribute('xlink:href'));
  return Promise.all(hrefs.map((h) => new Promise((ok) => { const im = new Image(); im.onload = im.onerror = ok; im.src = h; })))
    .then(() => new Promise((ok) => setTimeout(ok, 150)));
}""" % (W, H, FELT, H, W, H, H)


def main():
    class Quiet(http.server.SimpleHTTPRequestHandler):
        def log_message(self, *a):
            pass
    handler = functools.partial(Quiet, directory=os.path.join(ROOT, "docs"))
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    os.makedirs(os.path.join(OUT, "covers"), exist_ok=True)
    try:
        with Browser(width=900, height=700, mobile=False) as b:
            b.open(f"http://127.0.0.1:{server.server_port}/play/", local={"jcClient": "storecover1", "jcName": "Cover"}, wait=3)
            b.wait_for("typeof jcStore === 'function' && typeof jcCardSvg === 'function'")
            b.eval("document.querySelectorAll('dialog[open]').forEach((d) => d.close())")
            games = json.loads(b.eval("jcStore()"))
            jobs = [(g["id"], g["cover"]) for g in games] + [("soon", ["back", "back", "back"])]
            for name, codes in jobs:
                b.eval(f"({DRAW})({json.dumps(codes)})")
                time.sleep(0.2)
                shot = b.call("Page.captureScreenshot", format="png", clip={"x": 0, "y": 0, "width": W, "height": H, "scale": SCALE})
                png = base64.b64decode(shot["data"])
                webp = os.path.join(OUT, "covers", f"{name}.webp")
                subprocess.run(["magick", "png:-", "-strip", "-quality", "86", webp], input=png, check=True)
            newest = max((g["since"] for g in games), key=lambda v: tuple(int(x) for x in v.split(".")))
            with open(os.path.join(OUT, "games.json"), "w") as f:
                json.dump({"format": 1, "newest": newest, "games": games}, f, indent=1, ensure_ascii=False)
                f.write("\n")
            print(f"{len(games)} games, newest {newest}; covers in docs/gallery/covers/")
    finally:
        server.shutdown()


if __name__ == "__main__":
    main()
