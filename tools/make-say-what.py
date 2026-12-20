#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Writes the Say What? game pack folder, examples/packs/say-what/, from design/say-what.txt (the family deck: edit that
file, not the pack). tools/make-example-packs.py runs this too; tools/build-packs.sh then builds the .jcdx into the
gallery and tools/gallery.sh rebuilds its index.

The pack is a blanks@1 game (docs/jcdx-format.md 13.8) with two text decks, "family-prompts" and "family-answers", and
"mix": true, so the host can shuffle in text decks from other packs (community decks, expansions).
Thumbnail: examples/thumbs/say-what.webp.
"""
import json
import os
import re
import shutil

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
SRC = os.path.join(ROOT, "design", "say-what.txt")
OUT = os.path.join(ROOT, "examples", "packs", "say-what")
VERSION = 1  # raise it whenever the cards or rules change, or the gallery check refuses the pack


def parse(text):
    """As core TextCards.parse: '== Prompts ==' and '== Answers ==' sections, '#' comments, '(pick N)' suffixes."""
    prompts, answers, section = [], [], None
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.lower() == "== prompts ==":
            section = prompts
        elif line.lower() == "== answers ==":
            section = answers
        elif section is prompts:
            m = re.match(r"^(.*?)\s*\(pick\s+([1-3])\)$", line, re.I)
            prompts.append((m.group(1), int(m.group(2))) if m else (line, None))
        elif section is answers:
            answers.append(line)
    return prompts, answers


def write(name, data):
    path = os.path.join(OUT, name)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        if isinstance(data, str):
            f.write(data)
        else:
            json.dump(data, f, indent=1, ensure_ascii=False)
            f.write("\n")


def main():
    prompts, answers = parse(open(SRC, encoding="utf-8").read())
    shutil.rmtree(OUT, ignore_errors=True)
    write("manifest.json", {
        "format": "1.2", "kind": "game", "id": "justcards.say-what", "version": VERSION, "versionName": f"1.{VERSION - 1}",
        "name": "Say What?",
        "summary": "Fill in the blanks with the funniest answer in your hand; the judge picks the winner. A family deck of "
                   f"{len(prompts)} prompts and {len(answers)} answers, and room to mix in more decks.",
        "language": "en", "author": {"name": "Just Cards", "url": "https://github.com/amruthwo/JustCards"},
        "license": "CC0-1.0", "audience": "kids", "tags": ["party", "family", "words"],
        "requires": ["cards:text@1", "rules:blanks@1"], "players": {"min": 3, "max": 12}, "minutes": 30,
    })
    write("game.json", {"mode": "rules", "template": "blanks@1", "decks": [],
                        "parts": {"prompts": "family-prompts", "answers": "family-answers", "hand": 10, "goal": 7, "swap": 1, "mix": True}})
    write("decks/family-prompts.json", {"id": "family-prompts", "name": "Say What? family prompts", "kind": "text", "cards": [
        dict({"id": f"p{i + 1}", "text": t}, **({"pick": p} if p else {})) for i, (t, p) in enumerate(prompts)]})
    write("decks/family-answers.json", {"id": "family-answers", "name": "Say What? family answers", "kind": "text", "cards": [
        {"id": f"a{i + 1}", "text": t} for i, t in enumerate(answers)]})
    write("rules/en.md", """# Say What?

For 3 to 12 people in the same room. Each round one player judges: they read the prompt out loud, everyone else plays
the answer from their hand that fills the blank best (or funniest), face down. The judge turns the answers over, reads
each one into the prompt, and picks a favorite. Whoever played it scores a point. First to the goal wins.

The host chooses the points to win in Choose a game, and can mix in more decks there: any text deck pack from House of
Cards, such as community decks and expansions.
""")
    thumb = os.path.join(ROOT, "examples", "thumbs", "say-what.webp")
    if os.path.exists(thumb):
        shutil.copy(thumb, os.path.join(OUT, "thumb.webp"))
        m = json.load(open(os.path.join(OUT, "manifest.json"), encoding="utf-8"))
        m["thumbnail"] = "thumb.webp"
        write("manifest.json", m)
    print(f"wrote examples/packs/say-what: {len(prompts)} prompts, {len(answers)} answers")


if __name__ == "__main__":
    main()
