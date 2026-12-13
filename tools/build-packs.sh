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
