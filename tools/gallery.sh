#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Checks every pack in docs/gallery/packs/ and rebuilds docs/gallery/index.json and thumbs/ (jcdx-format.md section 12).
#   tools/gallery.sh                  rebuild the index after adding or updating a pack
#   tools/gallery.sh --check [--base old-index.json]
#                                     the pull request check: fails on a refused pack or a stale index; with --base,
#                                     an updated pack must raise its version
set -e
cd "$(dirname "$0")/.."
./gradlew -q :devhost:jvmMainClasses :devhost:writeClasspath -x :web:bundle
java -cp "$(cat devhost/build/classpath.txt)" io.github.amruthwo.justcards.devhost.PackToolKt gallery docs/gallery "$@"
