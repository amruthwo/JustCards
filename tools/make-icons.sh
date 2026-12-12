#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Regenerates app and web icons from assets/icon/. Needs inkscape and ImageMagick (magick).
set -euo pipefail
cd "$(dirname "$0")/.."
GREEN="#355624"   # felt green, from assets/icon/icon_grn_bg.svg
SRC="assets/icon/icon_no_bg.svg"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT

inkscape "$SRC" --export-type=png --export-filename="$TMP/cards.png" -w 2048 -h 2048 >/dev/null 2>&1
magick "$TMP/cards.png" -trim +repage "$TMP/trim.png"

# fg SIZE FRACTION OUT: the cards centred on a transparent SIZE square, filling FRACTION of it.
fg() { local s=$1 f=$2 out=$3 inner; inner=$(awk "BEGIN{printf \"%d\", $s*$f}")
  magick "$TMP/trim.png" -resize "${inner}x${inner}" -background none -gravity center -extent "${s}x${s}" "$out"; }
# full SIZE FRACTION OUT: the same on the green background.
full() { fg "$1" "$2" "$TMP/f.png"; magick -size "$1x$1" "xc:$GREEN" "$TMP/f.png" -composite "$3"; }

# Android adaptive icons: 108dp canvas, keep the art inside the 66dp safe circle.
for d in mdpi:1 hdpi:1.5 xhdpi:2 xxhdpi:3 xxxhdpi:4; do
  name=${d%%:*}; scale=${d##*:}; px=$(awk "BEGIN{printf \"%d\", 108*$scale}")
  for app in app spike; do
    dir="$app/src/main/res/mipmap-$name"; mkdir -p "$dir"
    fg "$px" 0.60 "$dir/ic_launcher_foreground.png"
    # Themed (monochrome) icon: the dark line art of the foreground.
    magick "$dir/ic_launcher_foreground.png" -background white -alpha remove -colorspace gray -negate -level 15%,60% \
      -background white -alpha shape "$dir/ic_launcher_monochrome.png"
  done
done

# Web: favicons, home screen icons, maskable icon (art inside the 80% safe zone).
for out in web/static/icons spike/src/main/assets/icons docs/pages-test/icons; do
  mkdir -p "$out"
  full 180 0.80 "$out/apple-touch-icon.png"
  full 192 0.80 "$out/icon-192.png"
  full 512 0.80 "$out/icon-512.png"
  full 512 0.64 "$out/icon-maskable-512.png"
  fg 32 0.98 "$out/favicon-32.png"
  fg 64 0.98 "$TMP/fav64.png"; magick "$out/favicon-32.png" "$TMP/fav64.png" "$out/favicon.ico"
done
echo "Icons written."
