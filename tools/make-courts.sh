#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Crops the court figures (J, Q, K) out of Chris Aguilar's Vectorized Playing Cards 1.3 (LGPL-3.0-or-later, see
# assets/cards-aguilar/) and writes them for both clients:
#   web/static/courts/KS.svg ...          cropped SVG, for the web client
#   app/src/main/assets/courts/KS.webp    rendered image, for the Android app (Compose has no SVG renderer)
# The crop is the card's own framed panel, so the index and corner pips of the original are left out: our cards draw
# their own. Needs inkscape and ImageMagick (magick). Outputs are checked in; rerun only when the source changes.
set -euo pipefail
cd "$(dirname "$0")/.."
SRC=assets/cards-aguilar
WEB=web/static/courts
APP=app/src/main/assets/courts
HEIGHT=720   # px of the Android image: a large hand card on a dense tablet is about this tall
mkdir -p "$WEB" "$APP"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT

for r in K Q J; do
  for s in S H C D; do
    card="$r$s"
    inkscape "$SRC/$card.svg" --export-plain-svg --export-type=svg --export-filename="$TMP/$card.svg" >/dev/null 2>&1
    # The frame is the largest object about 160 x 260 units (the card itself is 224 x 313).
    box=$(inkscape --query-all "$TMP/$card.svg" 2>/dev/null | awk -F, '
      $4 > 150 && $4 < 175 && $5 > 235 && $5 < 270 { a = $4 * $5; if (a > best) { best = a; b = $2 " " $3 " " $4 " " $5 } }
      END { print b }')
    [ -n "$box" ] || { echo "no frame found in $card" >&2; exit 1; }
    python3 - "$TMP/$card.svg" "$WEB/$card.svg" $box <<'EOF'
import re, sys
src, out, x, y, w, h = sys.argv[1], sys.argv[2], *map(float, sys.argv[3:])
svg = open(src, encoding="utf-8").read()
m = re.search(r"<svg\b[^>]*>", svg)
root = m.group(0)
root = re.sub(r'\s(width|height|viewBox)="[^"]*"', "", root)
root = root[:-1].rstrip("/") + f' width="{w:.3f}" height="{h:.3f}" viewBox="{x:.3f} {y:.3f} {w:.3f} {h:.3f}" preserveAspectRatio="xMidYMid meet">'
svg = svg[:m.start()] + root + svg[m.end():]
svg = re.sub(r"<metadata\b.*?</metadata>", "", svg, flags=re.S)
svg = re.sub(r"<!--.*?-->", "", svg, flags=re.S)
head = "<!-- Court figure from Vectorized Playing Cards 1.3, (c) 2011 Chris Aguilar, LGPL-3.0-or-later. Cropped by tools/make-courts.sh. -->\n"
svg = re.sub(r"^<\?xml[^>]*\?>\s*", "", svg)
open(out, "w", encoding="utf-8").write('<?xml version="1.0" encoding="UTF-8"?>\n' + head + svg)
EOF
    inkscape "$WEB/$card.svg" --export-type=png --export-filename="$TMP/$card.png" -h "$HEIGHT" >/dev/null 2>&1
    magick "$TMP/$card.png" -quality 88 -define webp:method=6 "$APP/$card.webp"
    echo "$card  frame $box"
  done
done
