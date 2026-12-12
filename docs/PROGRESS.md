# Progress

## Phase 0: Foundations and risk tests (signed off 2026-12-11)

### Done
- Repository: GPL-3.0-or-later (SPDX headers, LICENSE from GitHub), `.gitignore`, local-only `CLAUDE.md`,
  attribution settings in `.claude/settings.json`.
- Gradle project (wrapper 9.9.4, version catalog):
  - `core`: Kotlin Multiplatform with JVM and JS targets. Protocol and save-format versions, seeded SplitMix64 shuffle, tests passing on both targets.
  - `app`: Compose and Material 3 Expressive placeholder, ID `io.github.amruthwo.justcards`, min SDK 29, target SDK 37. Release signing from `keystore.properties` or environment variables. The web client is bundled into `assets/web/`.
  - `web`: TypeScript and esbuild, built with a Node version (26.15.0) that Gradle downloads and pins. Placeholder only.
  - `spike`: throwaway test app (`io.github.amruthwo.justcards.spike`, label "JC Spike").
- Signing key `justcards-release.jks` (alias `justcards`, RSA 4096, SHA-256 `A5:4F:0A:24:…:69:0D`). The original is in `~/keys/`, with a backup, `keystore.properties` and `README.txt` in `~/Documents/signing-keys/JustCards/`.
- Icons generated from `assets/icon/` by `tools/make-icons.sh`: an adaptive icon with a themed version, plus web and Apple icons.
- HTTPS test page in `docs/pages-test/`, served by GitHub Pages from `main` `/docs`.
- `docs/platform-findings.md`: desk research and the first measurements.

### Build
```
./gradlew :core:allTests             # engine tests (JVM + JS)
./gradlew :spike:assembleDebug       # spike/build/outputs/apk/debug/spike-debug.apk
./gradlew :app:assembleRelease       # signed placeholder app
adb install -r spike/build/outputs/apk/debug/spike-debug.apk
```

### Device tests

**Round 1 (2026-12-11): done.** iPhone, laptop and tablet joining, lock and background, home screen, Wi-Fi Direct, `justcards.local`, HTTPS page. Results are in `docs/platform-findings.md`. Two bugs found and fixed in the spike: a stuck reconnect after long background, and two windows fighting over one seat.

**Round 2 (2026-12-11): done**, with substitutions. The Tab S9 Ultra stood in for the Pixel 8, and the iPhone wasn't available. Results:
- Android discovery works in tens of milliseconds.
- Permission denial behaves as documented.
- The host stays up with its screen off; the earlier drop was the guest tablet sleeping.
- The two-windows fix works.

**Carried into the Phase 1 test list:**
- iPhone: reconnect after a 3-minute lock, and a home screen icon from `justcards.local` after an address change.
- Local-only and regular hotspots with an iPhone.
- Host screen off with the locks off (the spike's test script is gone; Phase 1 checks this with the real app).
- Video wake fallback.

Phase 1 deleted the `spike` module (it stays in git history) and moved what it proved into `app` and `web`.

## Phase 1: Core engine and design system (built 2026-12-11, round 1 tested; fixes waiting for a retest)

### Done
- `core` engine:
  - Cards, zones, players and a freestyle table.
  - Actions: draw, move, flip, shuffle, sort, reorder, deal, gather, join, rename, leave.
  - Rules hook; freestyle stops you touching another player's hand.
  - Per-player views: hidden cards carry no id, rank or suit, so they can't be followed.
  - Protocol messages (JSON, protocol version 1) and save files (replayed and checked on load).
  - The 6-digit join code: it carries the host address and ends in a Damm check digit.
  - 39 tests, each run on both JVM and JS. One plays 300 random actions and checks no view ever shows a card it shouldn't.
- Design system:
  - `design/cards.json`: suit shapes, pip layouts, court cards, joker, back.
  - `design/themes.json`: the Classic, Minimal and Deluxe themes, four-colour suits, spring and layout values.
  - The Android app and the web client both read these files.
- Card art: our own vector deck, drawn in code (Compose Canvas on Android, SVG on the web) from the same geometry.
- Android app, free play:
  - Hand fan; tap to select; drag to play, discard or reorder.
  - Tap the deck to draw, or the discard pile to take its top card.
  - Deal, sort, shuffle, collect, flip, take.
  - Spring animations keyed by card id: cards fly between zones and flip over on the way.
  - Follows the system reduced-motion setting. Screen reader labels and actions on every card.
  - Theme and four-colour settings.
  - The table is saved after every change and restored on launch.
- Hosting: "Open on another device" starts the foreground service and the Ktor server on port 8080.
  - It asks for the Local network permission.
  - It shows a QR code, the address, the join code and the list of guests (with Remove).
  - Stay-awake switch, plus a link to the battery exemption.
- Web client (plain TypeScript, no framework):
  - Name prompt; a seat and hand for each browser.
  - The same layout, art, themes and gestures as the app, plus buttons for everything, including moving a card left or right.
  - Reconnect rules from Phase 0. Haptic tick (vibrate, or the switch trick on iPhone).
  - Home screen manifest.
- Checked here, with the S24 Ultra and a laptop browser:
  - The app deals, selects, plays and drags.
  - The browser joins, deals, plays, drags and renames.
  - Guests can be removed.
  - Themes work, including landscape in the browser.
  - The release build (R8) runs and restores a saved table.

### Build
```
./gradlew :core:allTests :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

### Device test checklist

The app is called **Just Cards**. Install it on the S24 Ultra; it is the host. Use the same Wi-Fi on every device.

**A. On the phone alone (S24 Ultra)**
1. Open Just Cards. You see a deck and an empty discard pile.
2. Tap **Deal**, pick 7, then **Deal 7 each**. Seven cards fan along the bottom.
3. Tap two cards: they lift with a gold outline. Tap **Play**: they fly to the middle.
4. Drag a card from your hand onto the discard pile. Drag another sideways inside your hand: it changes place.
5. Tap the deck: you draw a card. Tap the discard pile: its top card comes back to you.
6. **Sort > By suit**, then **By rank**. Tap table cards, then **Flip** and **Take**.
7. **Settings**: try Minimal and Deluxe, and four-colour suits. Rotate the phone to landscape.
8. Close the app from recents and reopen it: your table is as you left it.
9. Optional: turn on TalkBack and swipe through the cards; each says what it is, with actions such as "Play to the table".

**B. Guests (Tab S9 Ultra, SM-P200, laptop, iPhone if available)**
1. On the phone, tap **Open on another device**, then **Start hosting**. Allow Local network and notifications.
2. On each guest, scan the QR code or type the address. Enter a name. The guest sees the table, and the phone shows the guest's name at the top.
3. On a guest: Deal, Play, drag to the discard pile, Sort, and use **◀ ▶** on a selected card. Each change shows on every screen within a moment.
4. On a guest, change the name in **Settings**: the new name shows on the phone.
5. Open the same address in a second tab on the laptop: the first tab says "Open in another tab". Tap that message to take the seat back.
6. On the phone's host sheet, **Remove** a guest: their cards go face down onto the discard pile.
7. iPhone: **Add to Home Screen**, open it from there, and enter a name (home screen apps keep their own storage).

**C. Leftovers from Phase 0**
1. iPhone: lock it for 3 minutes, unlock: it reconnects within a few seconds.
2. Host screen off for 10 minutes, with **Stay awake while hosting** on, and then off. Note whether guests stay connected.
3. If you can: join through the phone's hotspot (Settings > hotspot) from the iPhone.

Please note anything that looks wrong, feels slow, or is hard to understand. Screenshots help.

### Round 1 results (2026-12-11)
Tested on the S24 Ultra, the Tab S9 Ultra, the SM-P200 and a laptop; the iPhone wasn't available. Most things worked. Three problems, all fixed:
- **Android: a card moved inside the hand was drawn on top of its new neighbours.** It kept the "in flight" boost to the front of the pile from its last move, and the boost never wore off. Now it only lasts while the card is moving.
- **Remove seemed to do nothing.** The guest was removed, but their browser sat straight back down the next time it reconnected. Remove now closes that guest's connection with close code 4001. Their browser shows "Removed by the host. Tap to rejoin" and doesn't reconnect by itself.
- **Landscape on a phone was small.** When the screen is wide and less than 480 dp tall, the top bar and action bar move into a column on the right, on Android and in the browser. Cards are also sized a little larger in landscape.

**Retest:** drag-reorder in the Android hand; Remove a connected guest (and tap "Tap to rejoin" on that guest); a phone in landscape, both the app and a browser. The iPhone items in sections B and C are still open.

### Round 2 results (2026-12-11)
- **Remove still reconnected.** Guest pages that were already open ran the old web client, which didn't know close code 4001. The host now remembers removed players and turns their hello away unless it says `rejoin`, which is sent only when the person taps "Tap to rejoin". Guest pages also reload themselves after the host app is updated (the welcome message carries a build id), so old clients don't linger. Checked here: a removed guest stays out after a page reload and comes back only after the tap.
- **Android drag: cards jumped into place after the drop.** While a card is dragged, the other cards now make room live; the drop matches what is already on screen, so the card just settles.
- **Landscape:** better. A broader look-and-feel pass is still to be scheduled.

### Round 3 results (2026-12-12)
- **Remove didn't respond to a finger.** The whole host bottom sheet had stopped taking taps (the Stay awake switch too); its drag handling swallowed them. The host controls are now a full-screen page with a Done button. Confirmed working.
- **Android drag still felt jumpy.** Over the hand, the other cards now ease apart around the finger continuously instead of switching between arrangements. Still not right; to revisit later.
- **Court cards had no character.** The J, Q and K figures now come from Chris Aguilar's Vectorized Playing Cards 1.3 (LGPL-3.0-or-later), cropped by `tools/make-courts.sh`; credit is in Settings and `ASSETS.md`. The joker is still ours. A custom folk-style deck (the user's reference sheet) is an idea for later.
- **Look and feel:** the general UI pass is scheduled for Phase 5.

**Retest:** court cards on Android and in a browser, in all three themes and with four-colour suits.
