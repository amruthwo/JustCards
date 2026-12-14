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
            raise SystemExit(f"{p['title']}: license is {lic!r}, not public domain")
        meta[p["title"]] = (ii["thumburl"], ii["sha1"], ii["descriptionurl"])
missing = [t for t in titles if t not in meta]
if missing:
    raise SystemExit(f"missing on Commons: {missing}")
def info(args):
    return subprocess.run(["magick", *args, "info:"], check=True, capture_output=True, text=True).stdout.strip()

def frame(src, iw, ih):
    """
    The printed black frame: on each side, the outermost long dark line with paper outside it, looked for along the
    middle of the card (the scan's own edges and corners can be dark and are not the frame). A side whose frame the
    scan cuts off counts from the scan's edge.
    """
    import numpy as np
    raw = subprocess.run(["magick", src, "-colorspace", "gray", "-depth", "8", "gray:-"], check=True, capture_output=True).stdout
    dark = np.frombuffer(raw, np.uint8).reshape(ih, iw) < 115
    cols = dark[int(ih * 0.2):int(ih * 0.8), :].mean(axis=0)
    rows = dark[:, int(iw * 0.2):int(iw * 0.8)].mean(axis=1)
    def side(frac, n, reverse):
        idx = range(n - 1, -1, -1) if reverse else range(n)
        idx = list(idx)[:int(n * 0.2)]
        for k, i in enumerate(idx):
            # A line at least two pixels thick (not a speck), with paper somewhere in the few pixels outside it.
            if frac[i] > 0.45 and k >= 2 and k + 1 < len(idx) and frac[idx[k + 1]] > 0.45 \
                    and min(frac[j] for j in idx[max(0, k - 8):k]) < 0.1:
                return i
        return idx[0]
    left, right = side(cols, iw, False), side(cols, iw, True)
    top, bottom = side(rows, ih, False), side(rows, ih, True)
    return right - left + 1, bottom - top + 1, left, top

def recentre(src, dst, aspect=250 / 419, out_w=400):
    """Cuts the scan around its printed frame (the outermost dark ink) with an even margin of paper, centered."""
    iw, ih = map(int, info([src, "-format", "%w %h"]).split())
    fw, fh, fx, fy = frame(src, iw, ih)
    # The paper: the median colour of a thin band just outside the frame (a plain cream when the scan cuts the frame).
    import numpy as np
    raw = subprocess.run(["magick", src, "-depth", "8", "rgb:-"], check=True, capture_output=True).stdout
    px = np.frombuffer(raw, np.uint8).reshape(ih, iw, 3)
    band = [px[fy + fh // 4:fy + 3 * fh // 4, x] for x in (fx - 6, fx - 5, fx - 4, fx + fw + 3, fx + fw + 4, fx + fw + 5) if 0 <= x < iw]
    band += [px[y, fx + fw // 4:fx + 3 * fw // 4] for y in (fy - 6, fy - 5, fy - 4, fy + fh + 3, fy + fh + 4, fy + fh + 5) if 0 <= y < ih]
    paper = "#EEE4CB"
    if band:
        c = np.median(np.concatenate(band), axis=0).astype(int)
        if c.mean() > 170: paper = "#%02X%02X%02X" % tuple(c)
    # The printed card, frame and all, centred on a sheet of that paper with an even margin, in the deck's shape.
    m = round(fw * 0.035)
    w, h = fw + 2 * m, fh + 2 * m
    if w / h < aspect: w = round(h * aspect)
    else: h = round(w / aspect)
    subprocess.run(["magick", "-size", f"{w}x{h}", f"xc:{paper}", "(", src, "-crop", f"{fw}x{fh}+{fx}+{fy}", "+repage", ")",
                    "-geometry", f"+{(w - fw) // 2}+{(h - fh) // 2}", "-composite",
                    "-resize", f"{out_w}x{round(out_w / aspect)}!", "-strip", "-quality", "74", dst], check=True)

os.makedirs("web/static/tarot", exist_ok=True)
os.makedirs("assets/cards-tarot", exist_ok=True)
rows = []
# The downloads are kept in build/tarot-src/ (git-ignored), so the cutting can be redone without fetching again.
tmp = "build/tarot-src"
os.makedirs(tmp, exist_ok=True)
if True:
    for key, title in files.items():
        url, sha1, page = meta[title]
        src = os.path.join(tmp, key + ".png")
        if not os.path.exists(src):
            with open(src, "wb") as f:
                f.write(urllib.request.urlopen(urllib.request.Request(url, headers=UA)).read())
        recentre(src, f"web/static/tarot/{key}.webp")
        rows.append(f"| {key} | [{title[5:]}]({page}) | {sha1} |")
with open("assets/cards-tarot/SOURCES.md", "w") as f:
    f.write("# Tarot pictures\n\n"
            "Rider-Waite-Smith tarot, drawn by Pamela Colman Smith, from scans of the 1910 'Pamela-A' printing on "
            "Wikimedia Commons, where each file is marked public domain (published 1909-1910; the artist died in 1951). "
            "Downloaded as Commons' 480 px thumbnails, cut around each card's printed frame with an even margin (the "
            "printing often sits off-center on the card), resized to 400 x 670 and converted to WebP by tools/make-tarot.sh.\n\n"
            "| Face | Commons file | SHA-1 of the original |\n|---|---|---|\n" + "\n".join(rows) + "\n")
print(f"{len(rows)} cards")
PY
