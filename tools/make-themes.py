#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Adds Material 3 Expressive colour themes to design/themes.json, generated from seed colours with Google's
material-color-utilities (Python port: pip install materialyoucolor), using the 2025 (Expressive) spec.

Each theme takes its felt from deep tones of the primary palette, card backs from the primary, court trim and the
selection colour from the tertiary, and every UI colour role from the scheme itself. The hand-made themes (classic,
minimal, deluxe) are kept; generated ones (marked "generated": true) are replaced on every run.

Usage: python3 tools/make-themes.py
"""
import json, os
from materialyoucolor.hct import Hct
from materialyoucolor.blend import Blend
from materialyoucolor.dynamiccolor.material_dynamic_colors import MaterialDynamicColors as M
from materialyoucolor.scheme.scheme_expressive import SchemeExpressive
from materialyoucolor.scheme.scheme_vibrant import SchemeVibrant
from materialyoucolor.scheme.scheme_tonal_spot import SchemeTonalSpot

# id, name, seed, scheme, dark UI, card font
SEEDS = [
    ("berry", "Berry", 0xFFB5005F, SchemeExpressive, False, "sans"),
    ("ocean", "Ocean", 0xFF0B57D0, SchemeVibrant, False, "sans"),
    ("tangerine", "Tangerine", 0xFFE8710A, SchemeExpressive, False, "serif"),
    ("lavender", "Lavender", 0xFF6750A4, SchemeTonalSpot, False, "sans"),
    ("mint", "Mint", 0xFF00A884, SchemeVibrant, False, "sans"),
    ("midnight", "Midnight", 0xFF3D5AFE, SchemeVibrant, True, "sans"),
    ("ember", "Ember", 0xFFD32F2F, SchemeExpressive, True, "serif"),
]

def hx(argb): return "#%06X" % (argb & 0xFFFFFF)

def theme(tid, name, seed, Scheme, dark, font):
    hct = Hct.from_int(seed)
    s = Scheme(hct, dark, 0.0)
    light = Scheme(hct, False, 0.0)
    p, t, n = s.primary_palette, s.tertiary_palette, s.neutral_palette
    c = lambda role: hx(role.get_argb(s))
    # Felt: deep and saturated, so cards and the light text on it stand out. Dark themes go darker still.
    felt = (12, 20, 30) if dark else (24, 33, 45)
    # The red suits stay red, nudged toward the theme so they sit well with it.
    red = hx(Blend.harmonize(0xFFC62828, seed))
    return {
        "id": tid, "name": name, "dark": dark, "generated": True,
        "table": {"base": hx(p.tone(felt[0])), "center": hx(p.tone(felt[1])), "line": hx(p.tone(felt[2]))},
        "card": {
            "face": hx(n.tone(99)), "edge": hx(n.tone(15)), "ink": hx(n.tone(10)), "red": red,
            "court": hx(t.tone(94)), "courtLine": hx(t.tone(60)),
            "back": hx(light.primary_palette.tone(40)), "backPattern": hx(light.primary_palette.tone(88)),
            "backAccent": hx(t.tone(80)),
            "selected": hx(t.tone(80 if dark else 70)), "font": font,
        },
        "ui": {
            "primary": c(M.primary), "onPrimary": c(M.onPrimary), "secondary": c(M.secondary), "tertiary": c(M.tertiary),
            "surface": c(M.surface), "onSurface": c(M.onSurface), "onTable": hx(p.tone(95)),
            "primaryContainer": c(M.primaryContainer), "onPrimaryContainer": c(M.onPrimaryContainer),
            "secondaryContainer": c(M.secondaryContainer), "onSecondaryContainer": c(M.onSecondaryContainer),
            "tertiaryContainer": c(M.tertiaryContainer), "onTertiaryContainer": c(M.onTertiaryContainer),
            "surfaceContainerHigh": c(M.surfaceContainerHigh),
        },
    }

path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "design", "themes.json")
data = json.load(open(path))
data["themes"] = [t for t in data["themes"] if not t.get("generated")] + [theme(*x) for x in SEEDS]
text = json.dumps(data, indent=2, ensure_ascii=False)
open(path, "w").write(text + "\n")
print("themes:", ", ".join(t["id"] for t in data["themes"]))
