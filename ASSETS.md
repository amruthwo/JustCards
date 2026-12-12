# Assets

Source, author and license of every image, font and sound in the project.

| Asset | Files | Source / author | License |
|---|---|---|---|
| Just Cards icon (Joker and Cavalier) | `assets/icon/*`, generated `app/src/main/res/mipmap-*`, `web/static/icons/*`, `docs/pages-test/icons/*` | Project owner (amruthwo) | Project artwork, distributed with the project under GPL-3.0-or-later |
| Style idea renders | `assets/style ideas/*` | Project owner (amruthwo) | Design references; same as above |
| Playing cards: suits, pips, indexes, joker, backs | `design/cards.json`, drawn by `web/src/cards.ts` and `app/.../ui/cards/CardPainter.kt` | Drawn for this project | GPL-3.0-or-later, with the code |
| Court card figures (J, Q, K) | Source `assets/cards-aguilar/*.svg`; cropped by `tools/make-courts.sh` into `web/static/courts/*.svg` and `app/src/main/assets/courts/*.webp` | Vectorized Playing Cards 1.3, copyright 2011 Chris Aguilar ([totalnonsense.com](https://totalnonsense.com/open-source-vector-playing-cards/)); files taken from the cardsJS 1.1.1 npm package, which redistributes them unchanged | LGPL-3.0-or-later. License texts in `assets/cards-aguilar/COPYING.LESSER.txt` and `COPYING.txt` |
| Sound effects (card, shuffle, your turn, win, not allowed) | `app/src/main/res/raw/*.wav`, made by `tools/make-sounds.py`; the web client synthesizes the same sounds in `web/src/sound.ts` | Synthesized for this project | GPL-3.0-or-later, with the code |
| Welcome tour and README screenshots | `docs/images/*.png`, `app/src/main/assets/welcome/*.webp` | Screenshots of Just Cards (web client), made with `tools/webtest/` | GPL-3.0-or-later, with the code |
| Notification icon | `app/src/main/res/drawable/ic_stat_cards.xml` | Drawn for this project | GPL-3.0-or-later |

Card text uses the device's own serif and sans-serif fonts; no font files are bundled. Tarot art will be added here when it is introduced. Prefer CC0 and OFL.
