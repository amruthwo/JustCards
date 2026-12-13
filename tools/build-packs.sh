#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds every folder in examples/packs/ into build/packs/<folder>.jcdx with the devhost pack tool.
set -e
cd "$(dirname "$0")/.."
./gradlew -q :devhost:writeClasspath
for d in examples/packs/*/; do
  name=$(basename "$d")
  java -cp "$(cat devhost/build/classpath.txt)" io.github.amruthwo.justcards.devhost.PackToolKt build "$d" "build/packs/$name.jcdx"
done
# The examples are also the first gallery packs: copy them as <id>-<version>.jcdx (tools/gallery.sh then rebuilds the index).
for f in build/packs/*.jcdx; do
  dir="examples/packs/$(basename "$f" .jcdx)"
  name=$(python3 -c 'import json,sys; m=json.load(open(sys.argv[1])); print("%s-%s.jcdx" % (m["id"], m["version"]))' "$dir/manifest.json")
  cp "$f" "docs/gallery/packs/$name"
done
