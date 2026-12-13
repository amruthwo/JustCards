# Assets

Source, author and license of every image, font and sound in the project.

| Asset | Files | Source / author | License |
|---|---|---|---|
| Just Cards icon (Joker and Cavalier) | `assets/icon/*`, generated `app/src/main/res/mipmap-*`, `web/static/icons/*`, `docs/pages-test/icons/*` | Project owner (amruthwo) | Project artwork, distributed with the project under GPL-3.0-or-later |
| Style idea renders | `assets/style ideas/*` | Project owner (amruthwo) | Design references; same as above |
| Playing cards: suits, pips, indexes, joker, backs | `design/cards.json`, drawn by `web/src/cards.ts` and `app/.../ui/cards/CardPainter.kt` | Drawn for this project | GPL-3.0-or-later, with the code |
| Court card figures (J, Q, K) | Source `assets/cards-aguilar/*.svg`; cropped by `tools/make-courts.sh` into `web/static/courts/*.svg` and `app/src/main/assets/courts/*.webp` | Vectorized Playing Cards 1.3, copyright 2011 Chris Aguilar ([totalnonsense.com](https://totalnonsense.com/open-source-vector-playing-cards/)); files taken from the cardsJS 1.1.1 npm package, which redistributes them unchanged | LGPL-3.0-or-later. License texts in `assets/cards-aguilar/COPYING.LESSER.txt` and `COPYING.txt` |
| App font JC Flex (`app/src/main/res/font/jc_flex.ttf`, `web/static/fonts/jc-flex.woff2`) | made by `tools/make-font.py` | Google Sans Flex by Google ([google/fonts](https://github.com/google/fonts/tree/main/ofl/googlesansflex)), subset and renamed | SIL OFL 1.1. License and trademark notes in `assets/fonts/` |
| Sound effects (card place, slide, shuffle, fan, chips) | `app/src/main/res/raw/*.ogg`, `web/static/sounds/*.mp3` (MP3 copies, for iPhone; trimmed to the first hit and levelled) | Casino Audio 1.1 by Kenney Vleugels ([kenney.nl](https://kenney.nl/assets/casino-audio)), via [OpenGameArt](https://opengameart.org/content/54-casino-sound-effects-cards-dice-chips) | CC0. License text in `assets/sounds/kenney-casino-audio-License.txt` |
| Win and lose jingles | `app/src/main/res/raw/win_jingle.ogg`, `lose_womp.ogg`, `web/static/sounds/win-jingle.mp3`, `lose-womp.mp3` | Music Jingles by Kenney Vleugels ([kenney.nl](https://kenney.nl/assets/music-jingles)), via [OpenGameArt](https://opengameart.org/node/22000) (steel drum 02 and sax 07, trimmed and levelled) | CC0. License text in `assets/sounds/kenney-jingles-License.txt` |
| Welcome tour and README screenshots | `docs/images/*.png`, `app/src/main/assets/welcome/*.webp` | Screenshots of Just Cards (web client), made with `tools/webtest/` | GPL-3.0-or-later, with the code |
| Tarot cards (78 pictures) | `web/static/tarot/*.webp` (the Android app reads the same files from its copy of the web client), made by `tools/make-tarot.sh`; per-file list with Commons links and SHA-1 in `assets/cards-tarot/SOURCES.md` | Rider-Waite-Smith tarot drawn by Pamela Colman Smith, scans of the 1910 'Pamela-A' printing on [Wikimedia Commons](https://commons.wikimedia.org/wiki/Category:Rider-Waite_tarot_deck) (files "RWS Tarot 1910 - ..."); resized to 400 px and converted to WebP | Public domain (published 1909-1910; each Commons file is marked public domain, checked by the script). Later recoloured editions are not used |
| Switcheroo cards: colours, symbols, action glyphs | `design/cards.json` (`switch`), drawn by `web/src/cards.ts` and `app/.../ui/cards/CardPainter.kt` | Drawn for this project | GPL-3.0-or-later, with the code |
| Example packs | `examples/packs/*` (built into `.jcdx` files by `tools/build-packs.sh`) | Written for this project; the Tarot trumps example reuses 22 of the tarot pictures above (credited inside the pack) | Pack text and data CC0-1.0 (each pack's manifest says so); tarot pictures public domain as above |
| Notification icon | `app/src/main/res/drawable/ic_stat_cards.xml` | Drawn for this project | GPL-3.0-or-later |

Card text uses the device's own serif and sans-serif fonts; no font files are bundled. Prefer CC0 and OFL.
