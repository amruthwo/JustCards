#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Makes the app's font from Google Sans Flex (SIL OFL 1.1, github.com/google/fonts, ofl/googlesansflex):
Latin characters and card symbols only, upright, opsz 14-72, wght 300-1000, every roundness (ROND) and width.
Renamed "JC Flex" because it is a modified version (the Google trademarks note asks that modified versions not
carry the name). Needs fontTools and brotli.
Usage: python3 tools/make-font.py path/to/GoogleSansFlex[ROND,opsz,slnt,wdth,wght].ttf"""
import os, sys
from fontTools.ttLib import TTFont
from fontTools import subset
from fontTools.varLib import instancer

src = sys.argv[1]
root = os.path.join(os.path.dirname(__file__), "..")
f = TTFont(src)
opts = subset.Options(); opts.layout_features = ["*"]; opts.name_IDs = ["*"]; opts.notdef_outline = True
s = subset.Subsetter(opts)
text = "".join(chr(c) for c in range(0x20, 0x7F)) + "".join(chr(c) for c in range(0xA0, 0x180)) + "‘’“”–—…•·▶◀♠♥♣♦★✓×→←↑↓€£"
s.populate(text=text); s.subset(f)
tmp = os.path.join(os.path.dirname(os.path.abspath(src)), "jc-sub.ttf")
f.save(tmp)
f = instancer.instantiateVariableFont(TTFont(tmp), {"slnt": 0, "opsz": (14, 72), "wght": (300, 1000)})
for rec in f["name"].names:
    t = rec.toUnicode()
    if "Google Sans Flex" in t or "GoogleSansFlex" in t:
        rec.string = t.replace("Google Sans Flex", "JC Flex").replace("GoogleSansFlex", "JCFlex")
f.save(os.path.join(root, "app", "src", "main", "res", "font", "jc_flex.ttf"))
f.flavor = "woff2"
f.save(os.path.join(root, "web", "static", "fonts", "jc-flex.woff2"))
os.remove(tmp)
print("ok")
