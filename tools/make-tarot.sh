#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Fetches the 78 Rider-Waite-Smith tarot pictures (Pamela Colman Smith, 1910 'Pamela-A' printing, public domain)
# from Wikimedia Commons, checks each is still marked public domain, and writes them to web/static/tarot/<key>.webp.
# The Android app reads the same files from its copy of the web client (assets/web/tarot/), so there is one copy.
# where <key> is the card's face without "tarot/": major-0 .. major-21, cups-ace .. pentacles-king.
# It also writes assets/cards-tarot/SOURCES.md (file, sha1, licence). Outputs are checked in; rerun only to refresh.
# Needs python3 and ImageMagick (magick). Uses Commons' own 480px thumbnails.
# The 1910 printing often sits off-centre on its card, so each scan is cut around its printed black frame with an even
# margin of paper, all to one shape (250:419, the Tarot trumps pack's card), and resized to 400 x 670.
set -euo pipefail
cd "$(dirname "$0")/.."
python3 - <<'PY'
import json, os, re, subprocess, tempfile, urllib.parse, urllib.request
UA = {"User-Agent": "JustCardsAssets/1.0 (open-source card game; github.com/amruthwo/JustCards)"}
majors = ["The Fool", "The Magician", "The High Priestess", "The Empress", "The Emperor", "The Hierophant", "The Lovers",
          "The Chariot", "Strength", "The Hermit", "Wheel of Fortune", "Justice", "The Hanged Man", "Death", "Temperance",
          "The Devil", "The Tower", "The Star", "The Moon", "The Sun", "Judgement", "The World"]
files = {}
for i, n in enumerate(majors):
    files[f"major-{i}"] = f"File:RWS Tarot 1910 - {i:02d} {n}.png"
ranks = ["ace", "2", "3", "4", "5", "6", "7", "8", "9", "10", "page", "knight", "queen", "king"]
for suit in ["Cups", "Pentacles", "Swords", "Wands"]:
    for k, r in enumerate(ranks, 1):
        extra = {1: " (Ace)", 11: " (Page)", 12: " (Knight)", 13: " (Queen)", 14: " (King)"}.get(k, "")
        files[f"{suit.lower()}-{r}"] = f"File:RWS Tarot 1910 - {suit} {k:02d}{extra}.png"
meta = {}
titles = list(files.values())
for i in range(0, len(titles), 40):
    q = urllib.parse.urlencode({"action": "query", "titles": "|".join(titles[i:i + 40]), "prop": "imageinfo",
                                "iiprop": "url|sha1|extmetadata", "iiurlwidth": 480, "format": "json"})
    d = json.load(urllib.request.urlopen(urllib.request.Request("https://commons.wikimedia.org/w/api.php?" + q, headers=UA)))
    for p in d["query"]["pages"].values():
        ii = p["imageinfo"][0]
        m = ii["extmetadata"]
        lic = re.sub("<[^>]+>", "", m.get("LicenseShortName", {}).get("value", ""))
        if lic != "Public domain":
            raise SystemExit(f"{p['title']}: licence is {lic!r}, not public domain")
        meta[p["title"]] = (ii["thumburl"], ii["sha1"], ii["descriptionurl"])
missing = [t for t in titles if t not in meta]
if missing:
    raise SystemExit(f"missing on Commons: {missing}")
def info(args):
    return subprocess.run(["magick", *args, "info:"], check=True, capture_output=True, text=True).stdout.strip()

def recentre(src, dst, aspect=250 / 419, out_w=400):
    """Cuts the scan around its printed frame (the outermost dark ink) with an even margin of paper, centred."""
    iw, ih = map(int, info([src, "-format", "%w %h"]).split())
    # The frame: dark pixels, specks removed, then the box around them.
    fw, fh, fx, fy = map(int, re.findall(r"-?\d+", info([src, "-colorspace", "gray", "-threshold", "30%", "-negate",
        "-morphology", "Open", "Square:1", "-negate", "-fuzz", "1%", "-trim", "-format", "%w %h %X %Y"])))
    if fw < iw * 0.7 or fh < ih * 0.7:  # no clear frame found: keep the whole scan
        fw, fh, fx, fy = iw, ih, 0, 0
    # The paper: the scan's median colour outside the frame (or a plain cream when the scan is cut inside it).
    paper = "#EEE4CB"
    if fx >= 4 and fy >= 4:
        paper = info([src, "-crop", f"{max(2, fx - 2)}x{ih // 2}+0+{ih // 4}", "+repage", "-resize", "1x1!", "-format", "#%[hex:u.p{0,0}]"])[:7]
    m = round(fw * 0.035)
    w, h = fw + 2 * m, fh + 2 * m
    if w / h < aspect: w = round(h * aspect)
    else: h = round(w / aspect)
    cx, cy = fx + fw / 2, fy + fh / 2
    x0, y0 = round(cx - w / 2), round(cy - h / 2)
    # Take what the scan has of that box; paper fills whatever lies beyond its edges.
    subprocess.run(["magick", "-size", f"{w}x{h}", f"xc:{paper}", "(", src, "-crop", f"{w}x{h}{x0:+d}{y0:+d}", "+repage", ")",
                    "-geometry", f"{max(0, x0) - x0:+d}{max(0, y0) - y0:+d}", "-composite",
                    "-resize", f"{out_w}x{round(out_w / aspect)}!", "-strip", "-quality", "74", dst], check=True)

os.makedirs("web/static/tarot", exist_ok=True)
os.makedirs("assets/cards-tarot", exist_ok=True)
rows = []
with tempfile.TemporaryDirectory() as tmp:
    for key, title in files.items():
        url, sha1, page = meta[title]
        src = os.path.join(tmp, key + ".png")
        with open(src, "wb") as f:
            f.write(urllib.request.urlopen(urllib.request.Request(url, headers=UA)).read())
        recentre(src, f"web/static/tarot/{key}.webp")
        rows.append(f"| {key} | [{title[5:]}]({page}) | {sha1} |")
with open("assets/cards-tarot/SOURCES.md", "w") as f:
    f.write("# Tarot pictures\n\n"
            "Rider-Waite-Smith tarot, drawn by Pamela Colman Smith, from scans of the 1910 'Pamela-A' printing on "
            "Wikimedia Commons, where each file is marked public domain (published 1909-1910; the artist died in 1951). "
            "Downloaded as Commons' 480 px thumbnails, cut around each card's printed frame with an even margin (the "
            "printing often sits off-centre on the card), resized to 400 x 670 and converted to WebP by tools/make-tarot.sh.\n\n"
            "| Face | Commons file | SHA-1 of the original |\n|---|---|---|\n" + "\n".join(rows) + "\n")
print(f"{len(rows)} cards")
PY
