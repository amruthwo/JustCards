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
- **Android: a card moved inside the hand was drawn on top of its new neighbors.** It kept the "in flight" boost to the front of the pile from its last move, and the boost never wore off. Now it only lasts while the card is moving.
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

## Phase 2: Multiplayer and a freestyle table (built 2026-12-12, not yet device tested)

Built while the user was away, together with Phases 3 to 5; none of it has been on a real device yet.

### Done
- **Home screen** (Android): your profile, your own table, games found nearby, and joining by code or address. If the
  app was killed while hosting, it offers to resume the saved table.
- **Profiles**: name, an emoji and a color, on Android and in the browser. Seats show them as a colored circle.
- **Android guests**: an Android phone can sit at another phone's table, using the same protocol as browsers
  (`GuestTable`). Hidden cards arrive without faces; `core`'s `Masker` gives them stand-in ids that stay steady, so
  a card drawn by someone else still flies across, and turns the guest's moves on hidden cards into positions.
- **Discovery**: the host advertises with NSD and a UDP beacon (Phase 0: both work, NSD is faster). The join list shows
  the host, the game, how many players and their names, and marks hosts running another protocol version.
- **`justcards.local`**: the host answers mDNS for that name, or `justcards-2.local` and so on if another host
  already has it. The invite page suggests it for iPhone home screen icons.
- **The game's own Wi-Fi**: a Wi-Fi Direct group with our own name and password at `192.168.49.1`; the invite page
  shows a Wi-Fi QR first, then the game QR. A basic (local-only) hotspot is the fallback, and the phone's regular
  hotspot works without anything special.
- **GitHub Pages launcher** (`docs/index.html`): type the code, and the game opens in the same window. Works offline
  once visited, can be added to the home screen, and `?code=123456` links open straight away.
- **Freestyle table additions**: drag a card onto another player's seat to give it to them face down (the seat label
  says "Give to …" while you hold it; screen readers get a "Give to" action too).
- **Rejoin and pause**: a guest who drops out keeps their seat for 10 minutes (2, 5, 10, 30 or always, in settings);
  after that their cards go to the discard pile. The host can pause the game; everyone sees a banner and moves are
  refused until it resumes. The table is saved after every change, as before.
- **Protocol**: still version 1, with optional additions only: `online` and `paused` in views, `color` in hello.
- **Desktop test host** (`devhost`, not shipped): the same engine and protocol on a laptop, serving the web client,
  with test hooks under `/dev/`. `tools/webtest/cdp.py` drives headless Chromium guests against it.
- Checked here, against the desktop host with two headless browser guests: profiles and avatars, deal, giving a card
  by dragging it to a seat, the pause banner and refused moves, "away" when a guest leaves. The launcher's code
  decoder round-trips all 66,304 addresses and rejects every single-digit typo.

### Device test checklist (Phase 2)
1. Open the app: the home screen asks for your name, emoji and color.
2. On the S24 Ultra, open your table, then Invite, then Start hosting. On a second Android phone (Tab S9 Ultra,
   Pixel 8 or S23) with this build, the game shows up under "Join a game nearby" with your name. Join it.
3. Play for a while across both phones and a browser: deal, draw, play, give a card by dragging it onto someone's seat.
4. On the guest phone, join with the 6-digit code instead (Home, Join with a code).
5. On an iPhone, open `amruthwo.github.io/JustCards`, type the code: the game opens. Add the launcher to the home
   screen, turn on airplane mode with Wi-Fi on, open it again: it still loads.
6. On the iPhone, open `http://justcards.local:8080/` and add it to the home screen.
7. Invite page, "Make a Wi-Fi for the game": scan the Wi-Fi QR with the iPhone, then step 2's game QR.
8. Lock a guest phone for a minute and unlock it: it reconnects to the same seat. Settings on the host: set "Keep a
   seat" to 2 minutes, close a guest's browser, wait: their cards go to the discard pile.
9. Host Settings: Pause the game; guests see "Paused by …" and can't move cards. Resume.
10. Force-stop the host app while hosting (Settings > Apps), open it: it offers to resume; guests reconnect.

## Phase 3: Games (built 2026-12-12, not yet device tested)

### Done
- **Game engine**: a `Game` in `core` sets up the table, judges each move (with a reason in plain words when it
  isn't allowed), moves play along afterwards (turns, automatic play, scoring, the end), and offers every seat its
  possible moves as buttons. The host sends each seat its own `game` view (status line, buttons, hint, scores), so
  the web page and Android guests show games without knowing any rules. A new `choose` action carries game moves
  such as "ask Bob for 7s", "bet 10" or "hearts". Saves record the game and replay it exactly.
- **Crazy Eights** (2 to 7): match suit or rank, eights wild with a suit call, draw one then play or pass, the
  discard pile is reshuffled when the deck runs out.
- **Go Fish** (2 to 6): ask for a rank you hold, go fish, books laid out on the table, hands refilled.
- **Blackjack** (1 to 6, play money): bets of 5 to 50, hit, stand and double, the app deals for the house, blackjack
  pays 3 to 2, broke players get a fresh 100 chips.
- **Klondike** (solo, Android): draw one, unlimited passes; drag a card or a run, tap a card to send it to the best
  place, Finish once everything is face up.
- **On every table**: the host picks the game (Games, or "Choose a game" on a fresh table); a game with fewer seats
  than players seats the first ones and the rest watch (they keep their seat for the next game). "How to play" for
  every game, in our own words. Beginner hints (on by default, in Settings) suggest a move and outline the cards.
  Moves that aren't allowed show grayed; tapping one says why. Seats show whose turn it is and the score.
- Checked here: about 60 core tests, run on JVM and JS, play hundreds of whole games with random players and check
  no card is ever lost or doubled, every offered move is accepted, nobody's view shows a hidden card, and saves
  replay. A bot following Klondike's hints solves some deals. In the browser, against the desktop host: a full game
  of Crazy Eights to a winner using only the offered buttons, three rounds of Blackjack, and the rules dialog.

### Device test checklist (Phase 3)
1. On the S24 Ultra, open your table, then Games: the list shows five games with player counts.
2. Klondike: drag cards and runs between columns, tap cards to send them home, tap the stock (also when empty),
   New deal. Rotate to landscape. Turn hints off in Settings and back on.
3. With the Tab S9 Ultra (Android guest) and an iPhone (browser) joined, play Crazy Eights: try an illegal card
   (it should say why), play an eight and call a suit, draw and pass.
4. Go Fish with three players: select a card, ask someone, check books appear and the scores count them.
5. Blackjack: everyone bets, plays, Next round; run someone out of chips to see the top-up.
6. Start Klondike with guests connected: they watch; then start Crazy Eights and they're seated again.
7. Kill the host app mid-game and reopen: the game resumes where it was.

## Phase 4: Table mode, queues and handing over hosting (built 2026-12-12, not yet device tested)

### Done
- **Waiting line**: someone who arrives while a game is on (or when the seats are full) watches and waits in line;
  everyone sees "Waiting: …", and the watcher sees their place. Watchers see only what's face up. They're seated
  at the next game.
- **Host controls** (Invite page, Players): who's playing and who's waiting, Sit out (next game), Next in / Seat
  now, Remove; number of seats; rotation when people are waiting and the table is full: Keep seats, Losers out, or
  Longest seated out. The host always keeps their own seat.
- **Table mode**: turn off "I'm playing too" and, from the next game, the host's phone or tablet is the shared
  table: every seat along the top, the piles and the table larger, no hand. Any browser can be a table screen too:
  open the game address with `?screen` (for example `http://justcards.local:8080/?screen` on a laptop or TV).
  Screens never take a seat and never see a hand.
- **Hand over hosting**: on the Invite page, pick another player who is using the Android app. Their phone takes
  the table exactly as it is and starts hosting; every guest follows automatically and keeps their seat
  (browsers move to the new address and bring their profile along); the old host joins as a player.
- Protocol: still version 1, optional additions only (hello `screen` and `app`; view `waiting`; messages `moved`,
  `takeover`, `hosting`).
- Checked here, with two desktop hosts and four headless browsers: a guest arriving mid-game waits first in line, a
  `?screen` page watches without a seat, the table moves from one host to the other and all four pages follow
  with seats, hands and names kept, and the next game seats the waiting guest. Seating rules have unit tests.

### Device test checklist (Phase 4)
1. Start Crazy Eights with two guests, then join a third (browser): they see "You're watching · 1st in line".
   Play Again: they're seated.
2. Invite page, Players: set Seats to 2 and rotation to Losers out; finish a game with three people and check who
   sits out. Try Longest seated out.
3. Turn off "I'm playing too", start a game: the S24 Ultra shows the table without a hand. Try the Tab S9 Ultra as
   the host in table mode, propped up in the middle.
4. Open `http://<host>:8080/?screen` on the laptop: a big table, no buttons, never seated.
5. With the Tab S9 Ultra joined in the Android app, an iPhone and a laptop browser: Invite, Hand over to the tablet.
   Everyone ends up at the tablet's table with their cards, and the S24 Ultra is a player there.
6. Same, but from an iPhone home-screen icon: note whether it follows inside the icon or opens Safari.

## Phase 5: First public release, v0.1 (built 2026-12-12; release prepared, not published)

### Done
- **Updates**: Settings, Check for updates asks GitHub for the latest release (only when tapped) and downloads and
  installs it. When an Android guest joins a host whose phone runs a newer version, it offers to update from that
  phone, no internet needed. The host serves `/version` and its own APK at `/apk`; Android visitors to the web page
  get a link to install the app from the host's phone. Same signing key only (Android enforces it).
- **Sound and feel**: card, shuffle, your-turn, win and not-allowed sounds (made by `tools/make-sounds.py`; the web
  client synthesizes the same ones), a buzz on your turn and for refused moves, the table gives a little shake on
  your turn, and shaking the phone shuffles the deck in free play. Each has a switch in Settings; motion follows
  the system's reduced-motion setting.
- **Welcome tour**: five pages with screenshots on first launch, replayable from Home ("How Just Cards works") and
  Settings. The screenshots are of the web client (the phone was locked); swap in Android captures after testing.
- **README** rewritten with screenshots, features, install and hosting steps, privacy and the Claude Code section;
  release notes in `docs/release-notes/v0.1.0.md`. Version 0.1.0 (code 2).
- Release APK: `build/release/JustCards-0.1.0.apk` (git-ignored), signed with the project key. Not published: the
  GitHub release waits for the go-ahead after device testing.

### Not done in this phase (needs hands on a device)
- The general UI and look-and-feel pass, and smoother hand dragging on Android: both need someone holding the phone.
- Android screenshots for the tour and README.

### To publish v0.1 (after the device checklists pass)
```
git tag v0.1.0 && git push origin v0.1.0
gh release create v0.1.0 build/release/JustCards-0.1.0.apk --title "Just Cards 0.1.0" --notes-file docs/release-notes/v0.1.0.md
```

### Device test checklist (Phase 5)
1. Fresh install on the Pixel 8: the welcome tour shows, then the profile. Replay it from Home and Settings.
2. Sounds and vibration on the S24 Ultra: draw, deal, shuffle, your turn (the table wiggles), win, a refused
   move. Turn each switch off. Shake the phone at a free-play table: the deck shuffles.
3. With the release published (or a test release), Settings, Check for updates on an older build.
4. Install 0.0.1 on the S23, join the S24 Ultra running 0.1.0: the S23 offers "Update to 0.1.0" from the host's
   phone, with Wi-Fi only and no internet.
5. A phone without the app: open the game page in Chrome, Settings, "Install the Just Cards app from the host's
   phone".
6. Read the README on GitHub, and follow the install steps on a phone that has never had the app.

## Look-and-feel pass (2026-12-12)

Material 3 Expressive makeover, real card sounds, and fixes from the first device test.

- Type: JC Flex (Google Sans Flex, OFL, subset by `tools/make-font.py`) on both clients, using its roundness and width axes.
- Color roles with containers in `design/themes.json`; springy expressive motion; morphing Material shapes for badges,
  avatars and loading. Pop-ups (`PopHost`) replace snackbars and toasts: morphing badge, drop-in spring, shake for "not allowed".
- Moves sit in a floating dock that wraps instead of scrolling; bets are poker chips; the hint is a speech bubble.
- Klondike win cascade (bouncing cards with trails). Seat badges: blackjack totals and results. Dealer label on the web.
- Sounds: Kenney's Casino Audio (CC0), several takes per sound. No sound on rotation (state survives it).
- Android drag is 1:1 with the finger (the drag delta was in the card's scaled, rotated space).
- Blackjack settlement checked by a test against an independent calculation (4,000+ hands).
- Sizes reviewed on the phone with `wm size`/`density`/font scale (360 dp, 320 dp, 130 % text, landscape,
  800 dp tablet) and in headless Chromium (320 to 1280 px, every dialog). Narrow headers use a menu; landscape home is
  two columns; Settings, picker and rail fit without scrolling except on the shortest screens.

Checklist:
- [ ] Drag a card in Klondike: it stays under the finger.
- [ ] Sounds sound like cards; rotating the phone plays nothing.
- [ ] Solve Klondike (or use Finish): cards bounce off the foundations with trails; tap ends it.
- [ ] Blackjack: seat badges show totals and results; the result pop-up matches the cards.
- [ ] Pop-ups for a refused move shake; hint bubble shows with hints on.
- [ ] Home, table, Settings, game picker, host page on the Tab S9 Ultra and a small phone.
- [ ] Web on the iPhone: font loads, sounds play (MP3), dock and chips fit.

### Sounds matched to moves, more themes (2026-12-12)

- Sounds follow what moved (`Feel.cuesFor`, `cuesFor` in web/src/sound.ts): one card is one hit, two cards two hits,
  three or more (a Klondike run, recycling the stock, collecting, sorting) a riffle, a deal one slide per card in time
  with the deal animation. "Your turn" is a short click after the move's own sound (it was a four-card riffle).
  Recordings trimmed to their first hit and leveled; a two-hit "single card" take was dropped.
- Seven Material 3 Expressive themes generated by `tools/make-themes.py` (material-color-utilities, 2025 spec):
  Berry, Ocean, Tangerine, Lavender, Mint, Midnight (dark), Ember (dark). Theme picker is swatches on both clients.

Checklist:
- [ ] Move one card: one soft hit. Move a Klondike run: a riffle. Deal 7 each: a run of slides with the cards.
- [ ] Your turn: a click, not a riffle.
- [ ] Try every theme on the phone and in a browser; text on the felt is readable.

### Win and lose, who hears what (2026-12-12)

- Winner's device: a rising steel-drum jingle and confetti (theme colors; none with reduced motion). Others at the
  table who lost: a short falling sax "womp". Watchers and table screens hear neither. Blackjack: per hand, a won
  hand jingles with confetti, a lost one womps, a push is chips.
- Klondike can now be lost: when no move could ever help (`Klondike.stuck`), the game ends with no winner, the
  status says how many cards made it home, and the player hears the womp.
- Who hears what (`Feel.cuesFor`, web `cuesFor`): sorting, rearranging or moving cards within your own hand is heard
  only by you; other table moves by everyone, quieter when someone else made them; deals and shuffles by everyone.
  Turn click, win/lose and refusals were already only on your own device.
- Web: win pop-ups now show even with sound off (they were skipped). devhost: `/dev/load` sets a state.

Checklist:
- [ ] Win a Crazy Eights or Go Fish game: jingle and confetti on your phone, womp on the others'.
- [ ] Sort your hand: nobody else hears it.
- [ ] Get stuck in Klondike: the game ends, womp. Win one: jingle, confetti, then the card cascade.
- [ ] Blackjack: won hand jingles, lost hand womps, push clinks chips.

## Phase 6 (part 1): Hearts, Spades, Euchre and computer players (built 2026-12-12, not device tested)

- `core/Tricks.kt`: the shared trick-taking engine (deal, follow suit, trumps, taking and collecting tricks, next
  hand, seat order and partners). A finished trick stays on the table until its winner leads again.
- `Hearts.kt` (passing left/right/across/none, 2♣ leads, no points on the first trick, hearts broken, the moon,
  game to 100), `Spades.kt` (bids with Nil, bags, game to 300), `Euchre.kt` (24 cards, order up / call,
  bowers, stick the dealer, burying, game to 10). Going alone in Euchre is not in yet.
- `core/Bots.kt`: computer players are ordinary seats with ids starting `cpu-` (no protocol change). Games that
  need every seat (`Game.computers`) fill empty seats with them; Crazy Eights and Go Fish also get one when you're
  alone. The host plays their moves (`Game.bot`) after a short pause (1.5 s after a finished trick). They play
  only on what a person in their seat could know. Someone leaving mid-game is replaced by one with their cards.
- Tests (`TricksTest`): whole games by computer players for each game, replays, cards conserved; computers beat
  random play (Spades 20/20, Euchre 19/20, Hearts lower score 20/20); passing, leading rules, moon, Spades
  scoring with bags and nil, Euchre bowers and stick the dealer, burying, seat takeover.
- Clients: trick layout when `vars.layout == "tricks"` (each card toward its player, piles hidden, tricks taken
  in small piles by each seat, your passing cards in a row); bids as round buttons; in landscape the hint moves
  below the moves; the host page lists computer players in one line; they never show as "away".
- Defaults chosen alone: Spades to 300 (500 is the usual long game), no Euchre going alone yet, the host's
  "Next hand" is any person's tap (computers wait for people), two people in Spades or Euchre are partners.

Checklist:
- [ ] Hearts alone with three computers: pass three, 2♣ leads, can't lead hearts early, a full hand scores.
- [ ] Spades with one friend: the two of you are partners against two computers. Bid, play, score.
- [ ] Euchre: order up, the dealer buries a card, bowers beat the ace, a euchre scores 2.
- [ ] A guest leaves mid-game: a computer takes their hand and the game goes on.
- [ ] Phone on its side: all 14 bids show; the hint is below them.
- [ ] Crazy Eights alone: one computer opponent.

### Seating and ending games (2026-12-12)

- Host page, Seating: a circle seen from above with you at the bottom; drag people to where they sit (the others
  make room as you drag; screen readers get "move one seat" actions). Turns follow from the next game; if nobody has
  moved yet, the game restarts at once with the new order, otherwise "Start over now" applies it.
- Every client now lists the other players starting with whoever plays after you, so the seats across the top
  run in turn order from your point of view (before, everyone saw the same absolute order).
- Direction of play: clockwise or counter-clockwise in the Seating circle (chips, or tap its middle). Views carry
  an optional `ccw` (sent only when true; protocol 1, older pages ignore it) and clients then run the other seats
  right to left, so the next player shows on your right as they sit. devhost: `/dev/ccw`.
- Start over (New deal in Klondike) and End game (back to free play) are in the ⋮ menu and the side rail's menu;
  wide screens get an End game button in the header. Both ask first. Removed from Settings.

Checklist:
- [ ] Drag someone round the Seating circle before the first move: the game restarts with turns in the new order.
- [ ] The circle drags smoothly inside the scrolling host page (the page doesn't scroll instead).
- [ ] Counter-clockwise (chip, or tap the middle of the circle): the arrow flips and turns go the other way
      from the next game (at once if nobody has moved). Seats in the circle stay where they are.
- [ ] On a guest's phone, the player after them is leftmost along the top (rightmost when counter-clockwise).
- [ ] ⋮ > End game returns to free play; ⋮ > Start over reshuffles the same game.

## Phase 6 (part 2): Hold'em, FreeCell, Spider (2026-12-12)

- **Texas Hold'em** (`core/Holdem.kt`, with `PokerHands`): no limit, blinds 1/2, 100 chips, a fresh 100 when
  broke (as in Blackjack), side pots, showdown reveals the hands still in. Computer players fill up to four seats
  (`Game.fillTo`, new; other games keep their minimum). Raise sizes offered: the minimum, half the pot, the pot,
  and All in, drawn as round buttons after "Raise to" on both clients. The game never ends; the host ends it.
- **FreeCell** (`core/FreeCell.kt`): four cells, runs limited by free space, Finish when everything can go home.
- **Spider** (`core/Spider.kt`): one suit, 104 cards, ten columns, full runs clear away by themselves, no deal
  over an empty column.
- `core/Solitaire.kt`: what clients need to lay out and play any patience game (columns, top row, stock tap,
  what lifts, where a tap sends a card). Klondike moved onto it; the Android layout and table use it instead of
  naming Klondike. `SolitaireLayoutTest` (app, JVM) checks all three fit phones and tablets both ways.
- Defaults chosen alone: Spider one suit; Hold'em blinds 1/2 with 100 chips and four seats with computers.

Checklist:
- [ ] Hold'em with computer players: blinds, raise buttons, a showdown, Next hand; a guest in the browser too.
- [ ] Hold'em: go all in and lose, then get 100 chips at the next hand.
- [ ] FreeCell: tap to send cards to cells and home; drag a run; the "not enough free space" message.
- [ ] Spider: tap the stock to deal; a full run clears away; cards readable on the phone (ten columns).
- [ ] Klondike still plays as before (it moved onto the shared solitaire code).

## Phase 6 (part 3): five-card draw, Euchre alone, the game list (2026-12-12)

- **Five-card draw** (`core/FiveCardDraw.kt`) on a shared poker base (`core/Poker.kt`, Hold'em moved onto it):
  bet, draw, bet, showdown. Swap up to three cards (four keeping an ace): select a card, Discard (face down),
  Take back undoes, then Draw N or Stand pat. Seat labels show how many each player drew.
- **Euchre going alone**: "Order up alone" / "Pick up alone" in the first round, "(suit) alone" for the
  strongest suit in the second (any suit is accepted). The partner's cards go face down on the discard pile and
  they sit out; tricks have three cards; all five alone scores 4. If the partner was the dealer, the turned card
  isn't picked up. Computer players go alone with a very strong hand. `TrickGame.sitsOut`/`active`/`nextActive`.
- **Game list**: games have a group (`Game.group`: Free play, Family games, Casino and poker, Trick-taking,
  Solitaire). The picker has a search box (name, blurb or group, every word), an "All N of us" filter for games
  everyone can play, and order by Groups, A-Z or Players (remembered, `Settings.gameSort`).

Checklist:
- [ ] Five-card draw: discard two, take one back, draw; the four-with-an-ace rule; computer players' draws.
- [ ] Euchre: go alone (both rounds); partner shows "sitting out"; three-card tricks; 4 points for all five.
- [ ] Game list: search "poker", "solitaire", a typo-free partial name; the filter; each sort; landscape.

## New games before Phase 7: Switcheroo, Ladder Rummy, tarot (2026-12-12, not device tested)

- **Card format and protocol 2.** Cards can carry a `face` naming a picture in a deck (`tarot/major-16`,
  `tarot/cups-knight`, `switch/teal-7`); new ranks `KNIGHT` ("C") and `SPECIAL` ("X", no suit, the face says what it
  is). `PROTOCOL_VERSION` is 2: older Android guests are told to update. Options can be `selection` moves (the client
  sends the selected cards), used for laying down melds and setting aside the tarot dog.
- **Switcheroo** (`core/Switcheroo.kt`, deck `SwitchDeck`): our own 104-card deck, four colors with a symbol each
  (coral sun, gold star, teal wave, plum moon), Skip, Reverse, Draw 2, Wild, Wild Draw 4 and an original Swap card
  (wild, then trade hands with anyone). Card art drawn by both clients from `design/cards.json` (`switch`).
- **Ladder Rummy** (`core/LadderRummy.kt`): two decks and four jokers, ten cards, eight goals of sets and runs (runs any
  suits), lay the whole goal down at once, then add to any meld; can't discard the card just taken from the pile.
  Melds lie in groups on the table (`vars.groups`, `grouped()` in both clients). A game takes many rounds.
- **Tarot reading** (`core/TarotReading.kt`, lines in `TarotMeanings.kt`, our own words): one card, past-present-
  future, or a five-card cross; turn cards one by one; some land upside down. "For fun only" in the status, guide and
  every reading. The reading shows in a panel under the status (`vars.reading`).
- **French Tarot** (`core/FrenchTarot.kt`, standalone, on the trick table vars): four players, 18 cards and a dog of
  six, bids Petite to Garde contre, the taker sets six aside, must follow, trump and overtrump, the Excuse, oudler
  targets 56/51/41/36, four hands a game. Bonuses (handfuls, little one at the end, slam) left out on purpose.
- **Tarot art**: 78 Rider-Waite-Smith scans (1910 'Pamela-A' printing, public domain) from Wikimedia Commons by
  `tools/make-tarot.sh`, which checks each file is marked public domain; list in `assets/cards-tarot/SOURCES.md`.
  One copy (`web/static/tarot/`, 5 MB); the app reads it from its copy of the web client. Tarot cards get a corner
  tab (trump number, or rank and French suit pip) so a fanned hand can be read.
- New game group "Tarot" (reading and French Tarot).
- Defaults chosen alone: Switcheroo 7 cards, no stacking of draw cards, Wild Draw 4 playable any time; Ladder Rummy
  goals and points (5/10/15/25); one in three tarot cards upside down; French Tarot four hands.

Checklist:
- [ ] Older phone as guest (v0.1.2) is asked to update (protocol 2).
- [x] Switcheroo with computer players: Skip, Reverse (two players: plays again), Draw 2, Wild, Wild Draw 4, Swap
  (pick a player); the color symbols readable on a small phone; "1 card!" badge.
- [ ] Ladder Rummy: select your goal's cards and Lay down; add to melds; the "you just took that card" refusal;
  Next round; melds readable on the phone and tablet.
- [ ] Tarot reading: each spread, Turn the next card, Turn them all, an upside-down card, the reading panel (phone
  portrait and landscape, tablet, browser).
- [ ] French Tarot with three computers: bidding, setting six aside (kings refused), overtrump refusal, Excuse,
  the result line, four hands to the end. Hand of 18 readable from the corner tabs.
- [ ] Tarot pictures sharp enough on the tablet; first load time in the browser.

## Phase 7 (part 1): custom games from `.jcdx` packs (2026-12-12, not device tested)

- **The format:** `docs/jcdx-format.md`, version 1.0, approved 2026-12-12. A pack is a ZIP holding a manifest, an
  optional `game.json`, decks, rule sheets, pictures and credits. Decisions: `owner.name` ids, `game.json`, a 10 MB
  limit, pictures need no particular license (credits recommended, the owner screens gallery pull requests),
  adult packs allowed but hidden by default, one `.jcdx` extension for games and decks.
- **Engine** (`core/pack/`):
  - `PackReader` checks everything in section 9 before using anything. `PackZip` (JVM) unzips with a 25 MB cap
    counted while unpacking.
  - `Faces` fills in styles and resolves symbols into `DrawDeck`s. `CustomGame` is freestyle with helpers: extra
    zones, the deal, a turn helper with Done, a score sheet with a goal, and tokens as round chips.
  - `Packs` is the registry. Game ids are `pack:<key>`. There is a new game group "Custom games".
  - `Sha256` and `ImageInfo` are pure Kotlin, so JS can use them too.
- **Protocol 3:** pack faces (`pack/<key>/<deck>/<card>`), `/packs/<key>/deck/<id>.json` and `/packs/<key>/img/...`
  on the host, and game vars `back` and `zones`. Older guests are asked to update.
- **Clients:**
  - Both draw pack cards (pictures, sheet cells, drawings, styles, pips, corner tabs), the pack's back, and the
    extra zones: shared ones in a strip at the top of the table area, yours just above your hand, others' small at
    their seats.
  - Cards can be dropped on any zone. Code: `web/src/packs.ts` and `ui/cards/PackPainter.kt` + `PackArt.kt`.
  - An Android guest fetches the art from the host.
- **Android:**
  - Card packs screen (`ui/PacksScreen.kt`): add a pack file, details with credits and rules, share, remove, and
    a "Show packs for adults" switch.
  - Opening or sharing a `.jcdx` from another app shows the import dialog.
  - Packs are stored in `files/packs/` (`packs/PackStore.kt`).
  - The game list has a "Card packs" button.
- **Examples** (`examples/packs/`, built by `tools/build-packs.sh`):
  - War tutorial on the standard deck (1.5 KB)
  - Number cards: a drawn deck of 60 cards in 1.9 KB
  - Number Climb: borrows that deck, with a zone for each player, tokens, turns and a score sheet
  - Tarot trumps: 22 pictures with credits, 1.5 MB
- **Not yet:** per-card backs (checked, not drawn), cards keep the standard size whatever their shape (the shape is
  fitted inside), rule sheets show as plain text, no editor or gallery yet (part 2), no rule templates (part 3).
- **Defaults chosen alone:**
  - Score buttons are +1 and −1.
  - Tokens are drawn as round chips with their name.
  - A newer version of a pack replaces the older one unless the table is using it.
  - Adult packs are hidden until switched on.
  - A deck pack plays as free play with its decks.

Checklist:
- [x] Open each example `.jcdx` from Files or a chat app: the import dialog shows name, players, size and credits; Add.
- [ ] Share a pack from Card packs to another phone; open it there.
- [x] A broken file (rename any zip to `.jcdx`) is refused with a readable reason.
- [ ] Number Climb: Number cards must be added first (the dialog says so), then 2 to 5 players: the deal, Climb
  rows, Boost tokens, Done, Score +1 to 3 ends the game. The dark card backs show.
- [ ] War tutorial with two players: Battle and Won zones, dragging cards into them.
- [ ] Tarot trumps as free play: pictures sharp, corner numbers readable, cards letterboxed neatly.
- [ ] A browser guest and an Android guest see the same pack cards (art fetched from the host).
- [ ] Remove a pack while it is on the table: refused. Remove it after starting another game: gone.
- [ ] Adult switch hides and shows an adults pack in the game list.

Also changed in part 1: with "Make a Wi-Fi for the game" on, Invite players shows the Wi-Fi QR code and the game QR
code together (side by side on wide screens, stacked on phones), in place of two steps behind a button.
- [ ] Game Wi-Fi on: both codes show at once; a phone scans the first to join the network, then the second to open the game.

## Phase 7 (part 2): deck builder, pack gallery, gallery in the app (2026-12-12, not device tested)

- **Deck builder** (`docs/builder/`, source `web/src/builder/`, built with `./gradlew :web:builder`; the bundle
  `docs/builder/builder.js` is committed because Pages serves `docs/` as it is):
  - Start a new deck or game, open a `.jcdx` (or drop one on the page), or start from a gallery example
    (`?open=packs/<file>`).
  - Tabs: About (manifest; the id is built from "your name" and "short name"), Cards, Game, Rules, Credits, Save.
  - Cards: add pictures (shrunk to 840 px and saved again as WebP, which also drops photo metadata; the first
    picture sets the deck's shape), a numbered set (big numbers or pips, drawn by the app), text cards, a sheet of
    cards. Per card: name, suit, rank, corner label, copies, corner index, style blanks, picture. Deck settings
    cover shape and back (the theme's, a color or a picture). "Edit as JSON" for everything else.
  - Game: decks (built-in, this pack's, or another pack's), places, deal steps, turns, scores, tokens.
  - Saving checks the pack with the app's own checker (`core/src/jsMain/.../PackTools.kt`, Kotlin compiled to JS)
    and downloads it. The same pack saves to the same bytes. Unused pictures are left out, a 512 px thumbnail is
    drawn, and `basedOn` is set when an opened pack gets a new id. Before saving, it asks for any missing author,
    id or cards in plain words, and warns about pictures without credits.
- **Gallery** (`docs/gallery/`):
  - Packs live in `packs/<id>-<version>.jcdx`. `index.json` and `thumbs/` are written by `tools/gallery.sh`
    (devhost `PackTool gallery`).
  - The pull request check is `.github/workflows/gallery.yml`, running `tools/gallery.sh --check --base <old
    index>`. It fails on refused packs, wrong file names, duplicates, a missing deck pack, a changed pack without a
    new version, or a stale index. It prints audience, size and credits for the reviewer.
  - The page has search, games/decks, an adult switch, Download, and "Open in the builder".
  - The four examples are the first packs. Their thumbnails are in `examples/thumbs/`, drawn by the builder.
- **In the app:** Card packs has "Browse the gallery" (`ui/GalleryScreen.kt`, `packs/Gallery.kt`).
  - It fetches the index from Pages only when opened.
  - Get downloads the pack, checks size and SHA-256 against the index, then shows the usual import dialog.
  - A game that needs a deck pack you don't have offers "Get both".
  - Packs you already have show as Added, or as Update when the gallery has a newer version.
- The launcher page links to the builder and the gallery. README section added.
- Fixed: a deck's own rank named like a standard one ("2") is named by the deck ("2 of Red", not "Two of Red").

Checklist (the website parts can be tried on a computer after pushing; the app's gallery needs the push too):
- [ ] Builder on a laptop: new deck from a few photos, a numbered set, credits, save; open the file on the phone.
- [ ] Builder on a phone browser and an iPad: the tabs and card editor are usable.
- [ ] New game: a place for each player, a deal, tokens, rules; save; play it with two phones.
- [ ] Open a gallery example in the builder, change it, save it under your own name; the app shows "based on".
- [ ] Gallery page: search, filters, Download, the adult switch.
- [x] App: Card packs > Browse the gallery > Get Number Climb: offers Get both; then plays. Added/Update labels.
- [ ] App gallery with no internet: says so, Try again works.
- [ ] A test pull request with a broken pack: the Gallery check fails with a readable reason.

## Phase 7: small gaps after part 2 (2026-12-12, not device tested)

- **Rule sheets as Markdown:** a safe subset (headings, paragraphs, lists, quotes, bold, italic, code; HTML stays
  text; links and pictures show their text). Code: `core/Markdown.kt` (Android, `ui/MarkdownText.kt`) and
  `web/src/markdown.ts` (web guide dialog and a live preview in the builder's Rules tab). Guide sections carry
  `markdown: true` for pack rules only.
- **Per-card backs:** face-down pack cards name their back (`CardView.back`, optional, protocol 3). Games that mix
  decks from several packs show each deck's own back.
- **Fixed (since v0.2.0):** Android guests lost card faces (Switcheroo, tarot and pack cards drew wrongly) because the
  guest's copy of the table dropped `face`. Test `MaskedTest.cardsKeepTheirFaces`.
- **Fixed:** an Android guest's How to play for a pack game it doesn't have now fetches the guide from the host
  (it showed Free play). The web client reloads the guide list when a game isn't in it.

Checklist:
- [ ] Android guest (not the host) in Switcheroo and French Tarot: the cards show their faces.
- [ ] Android guest in a pack game it doesn't have: cards, backs and How to play all come from the host.
- [ ] A pack rule sheet with headings, lists and bold looks right on Android and in the browser.

## While away (2026-12-12): court figures, release notes, solo play on the website (not device tested)

- **Court figures** match Aguilar's own proportions: the panel is 71% of the card's width (was 66%), with a slightly
  smaller corner index (`design/cards.json` index and court) and a narrower "10" (both clients).
- **Release notes** for v0.3.0 drafted in `docs/release-notes/v0.3.0.md` (not published, version not bumped).
- **Solo play on Pages** (`docs/play/`, built by `./gradlew :web:solo`, output committed):
  - The usual web client, with the engine running in the page. `core/src/jsMain/.../LocalTable.kt` applies
    moves, moves the computer players, and builds the view. `web/src/local.ts` stands in for the connection.
  - The status pill becomes "Games", which opens a picker; when a game ends, the picker offers "Play again".
  - The table is kept in localStorage after every move. Games: everything with computer players, Blackjack
    and the tarot reading.
  - Solitaires are left out until the web client gets their layout: only Android draws it so far.
  - Offline: the page registers the site's service worker and fetches its whole file list (`files.json`,
    tarot pictures included) into cache `jc-play`. Tested headless: after one visit it reloads and plays with the
    network off. The host-served client is unchanged (64 KB). The solo bundle is 838 KB, about 200 KB compressed.
  - The join page links to it.

Checklist:
- [ ] Court cards on the phone, tablet and browser: bigger figures, and the corner index still readable in a fanned hand.
- [ ] iPhone Safari: open /play, play a game of Hearts, add to the home screen, airplane mode, open it again.
- [ ] A laptop browser: Switcheroo and Blackjack solo; reload mid-game and carry on.

## Solitaires on the web (2026-12-12, not device tested)

- The view describes a solitaire in its game vars (core `Views.solitaire`): layout "solitaire", columns, top row,
  across, the stock tap's action, the cards that can be lifted, and where a tap sends each one. Rules stay in core;
  Android ignores the new vars. Test: `PatienceTest.viewsDescribeTheSolitaire`.
- Web: `table.ts` solitaire layout (a port of `TableLayout.solitaire`), `main.ts` drags runs, taps send a card
  home or to the best column, tapping the stock (also when empty) sends the stock action. The piles show outlines
  with no names. Klondike, FreeCell and Spider are in solo play on Pages, and a phone host's browser guests get them too.

- Landscape (after the first try on a real device: "the cards stay small"): the layout no longer keeps room for the
  dock (it has its own row), and in landscape the top row splits into strips beside the columns when that gives
  bigger cards (piles in a strip overlap, showing their corner). Cards on a phone in landscape went from 57 to 76 px
  (top row kept: width is the limit there), and on a 1280x720 laptop from 76 to 126 px (Klondike, side strips). Web
  only; the user decided 2026-12-12 to leave Android's landscape solitaire as it is.
- Fixed: a tap could send a card back and forth between two columns (Spider, and Klondike too). A card already
  built on the card under it now moves on a tap only to a foundation, or in Spider onto its own suit
  (`Solitaire.settled`, test `PatienceTest.tapsDontBounceBetweenColumns`). Android and web both.

Checklist:
- [ ] Tapping cards in Spider and Klondike never sends a card back and forth (phone and web).
- [ ] Landscape phone and laptop: solitaire cards are bigger and nothing runs off the bottom late in a game.
- [ ] iPhone and laptop: a game each of Klondike, FreeCell and Spider on /play; drag a run; tap to send home;
  turn the waste back over by tapping the empty stock.

## Pack cards at their own shape (2026-12-12, user testing on the S24)

- User: Tarot trumps had white borders left and right (spec 1.0 fitted a deck's shape inside a standard card).
  Now a deck of another shape is drawn at its shape: as tall as our cards and narrower, the felt at its sides,
  corner tabs moved in with the edge (web `packs.ts` inCard/fitted, Android `PackPainter`). Spec section 11 note updated.
- Then: selection outline and shadow were still card-sized on Android, and backs were standard-shaped. Now the
  Android table's shadow and outline follow the card's edge (`CardPainter.outline`), and a shaped deck that uses
  the theme's back gets that back drawn at its shape: core `Packs.backOf` names the deck when its shape isn't ours
  (`Shape.standard`; test `PackTest.shapedDecksNameTheirDeckForTheThemeBack`), and both clients draw the theme
  back at a given size (web `backSvg(t, W, H, R)`, Android `drawBack(W, H, R)`).

Checklist:
- [x] Tarot trumps faces: no white side borders (user).
- [ ] Android: selecting a tarot card outlines the card itself; the shadow matches; the stock and face-down cards are tarot-shaped.
- [ ] Browser guest at the same table: same shapes, outline and backs.
- [x] Android: selection outline and shadow follow the tarot card (user).

Tarot pictures re-centred: the user saw art off-centre on some cards. The source was the scans themselves (the 1910
printing often sits off-centre on its card). `tools/make-tarot.sh` now cuts each of the 78 scans around its printed
black frame with an even paper margin, all at 400 x 670 (the trumps pack's 250:419 shape), and the built-in tarot,
web and app use them. Tarot trumps pack is now version 2 in the gallery (version 1 file removed; check passes with --base).
Version 2 was still off on many cards (user): the frame was found by trimming to the corner color, and many scans
have dark corners or faint frame lines, and the even margin picked up the scan's background past the card's edge.
Now the frame is found from line profiles along the middle of each side (a dark line at least 2 px thick with paper
outside it), and the margin is the card's own paper color. Measured on all 78: sides differ by at most 1 px (of 400).
Scans are kept in build/tarot-src/ so the cut can be redone offline. Tarot trumps version 3.

- [x] Tarot trumps: Card packs > Browse the gallery shows Update (version 3); after it, the cards are centered and the older version is gone.
- [ ] Tarot reading and French Tarot: the pictures look centered, with even borders.

## Fixed while testing (2026-12-12)

- Android: selecting several cards dropped earlier picks (user, Ladder Rummy: couldn't select all the 9s).
  Each card's gesture handler is made once per card id and kept the screen's `actions` of that moment, whose
  `toggle` saw the table as it was then: picks of cards drawn later looked like another zone and were cleared.
  `TableView` now calls `latestActions` (rememberUpdatedState), like `latestState`. Reproduced over adb before the
  fix (each tap on a 9 replaced the previous pick); after it the user laid down two sets of three.
- [ ] Select several cards drawn at different times (Ladder Rummy, free play): all stay selected.

## Requests waiting for discussion (user, 2026-12-13, after testing Ladder Rummy on the S24)

Not started; the user wants to talk them through first ("maybe there are issues with those requests").
1. Ladder Rummy: sort the hand by hand (drag cards to reorder), not only the Sort button.
2. Drag cards from the hand onto a set or run on the table to add them.
3. Select several cards and add them to a set or run in one go.
4. Lay down more than the goal asks for: with a goal of a run of 3, lay a run of 5 all at once.

## 0.3.1 (2026-12-13)

Built from the user's requests after 0.3.0:
- Manual sort: dragging a card within your own hand is sent as a reorder (allowed in every game), on Android
  (TableView) and the web (main.ts `inHand`). Checked in the browser: solo Ladder Rummy, a hand card moved mid-game.
- Split button (Material 3 Expressive `SplitButtonLayout`, tonal) replaces Invite/Hosting/Leave plus the three-dot
  menu, in the top bar, the landscape rail and the tablet bar; menu entries have Material Symbols icons
  (`res/drawable/ic_sym_*`). Sort and More menus have icons.
- Back while hosting asks "End the game and stop hosting?" (before, the app sent a running host straight back to
  its table). Stopping waits for the service before going home.
- Solo play: Join a game link in the header and in the game list; the solo manifest's scope covers the join page.
- Join page: home-screen instructions for iPhone/iPad, Android and computers, and an Install button where the
  browser offers one. README: Open the web app and Get the Android app buttons.

Test on the S24:
- [ ] Split button on the table (portrait checked 2026-12-13; landscape rail still to check): left side opens Invite/Hosting, arrow opens the menu with icons.
- [x] Back arrow and back gesture while hosting: dialog; Stop hosting goes home and the notification goes away; Keep hosting stays. (User confirmed Stop hosting 2026-12-13.)
- [ ] Back when not hosting goes home as before.
- [ ] Ladder Rummy (and Hearts): drag a card along your hand; it moves, no "not allowed".
- [ ] Web: Play solo, Join a game returns to the code page; iPhone home-screen icon from the join page.

## 0.3.2 (released 2026-12-13)

From the user's look at 0.3.1 in landscape ("Hosti…" cut off, the arrow smaller than the label) and their intent
(the split belongs to the bottom toolbar):
- Split toolbar: the moves in a Material 3 Expressive floating toolbar (FloatingToolbarDefaults colors and shape),
  with the floating action button attached at its end opening the table menu (Games, Start over, End game,
  Settings, How to play; in free play also Sort by suit/rank and Collect and shuffle, with a divider). The arrow
  points up (the way the menu opens) and turns down while open. Landscape rail: the moves stacked, the button beside
  them. The top bar keeps ‹, the title and a Hosting/Invite pill. The free-play ⋯ button is gone.
- Rail hint is compact (smaller badge and text): the whole hint fits on the S24 in landscape.
- Your own line above your hand in scored games ("You · Rung 1 · 0 points"): Android showed other players'
  scores on their seats but never yours (the web shows it in the header).
Checked on the S24 in landscape (Crazy Eights, Ladder Rummy). Portrait shown with the first version only.
- [ ] Portrait: toolbar plus button, the menu opens above it; free play menu with the divider.
- [ ] Your score line in portrait, Hearts/Spades, Blackjack and poker (chips).

Also in 0.3.2:
- Ladder Rummy: lay-downs may be longer than the goal (`LadderRummy.split`, every selected card used); several
  cards go on a meld at once (one selection "Add to" option per meld, `fitting`). Tests: layDownMayBeLongerThanTheGoal,
  severalCardsGoOnAMeldAtOnce.
- Color changes reach the table: `Action.Rename` carries an optional `color` (0 = keep; left out of the JSON, older
  hosts ignore it). Host applies it from hello; Android guests and the host's own seat send it.
- Web split toolbar (#dock: #bar plus #menuFab and #tableMenu with Material Symbols from `web/src/icons.ts`);
  Settings and How to play moved from the header into the menu; in solo the Games pill is hidden (it's in the menu).
- iOS home-screen bottom strip: the root background is the theme's felt (web) / felt (join page).
Test:
- [ ] Web on iPhone: toolbar, menu (Settings, How to play), home-screen bottom strip.
- [ ] Color change in Settings while seated (iPhone and Android guest): your seat's avatar color changes.
- [ ] Ladder Rummy: lay down a longer run; add two cards to a meld at once.

## 0.3.3 (released 2026-12-13)

- Web menu button on iPhone: the haptic (a click on a hidden switch) reached the close-on-click handler first, so
  the button reopened the menu. Fixed in web/src/main.ts; user confirmed on the iPhone at a table hosted by the S24.
  Guests get the web page from the host's APK, so web fixes reach tables only with a new app release.

## 0.3.4 (released 2026-12-13)

- Web landscape rail: menu button beside the moves, name and connection dot on one line, compact hint; the whole
  hint fits at iPhone 15 landscape size (measured). User confirmed on Ezgi's iPhone.
- Android toolbar: 36dp corners instead of fully round, so two rows of moves are a rounded rectangle, not an oval.
  User confirmed on the S24.

## Format 1.1: rule templates and American spelling (built 2026-12-13, committed b3bf3cd, not device tested)

- `docs/jcdx-format.md` is version 1.1: rule templates (section 13, `shedding@1` in full), deal counts by players
  (section 6), American spellings `color`, `center`, `{suit.color}` (1.0's `colour`, `centre`, `{suit.colour}` still
  read). Decisions 7 to 13. The rules draft now points at the format document.
- core: `pack/Shedding.kt` (parts, checks, `SheddingGame`: matching, wilds, nine effects, stacking, draw rules,
  rounds with goal or a set number, points, badge, computer players, hints, a guide written from the parts).
  `PackReader` knows `rules:shedding@1`, checks parts (names a rank or effect it doesn't know) and the 1.1 rules;
  `Packs.game` runs rules packs on the template. `DealCount.byPlayers`.
- `SheddingTest`: JSON Crazy Eights and Switcheroo against the built-ins, 2 to 6 players, 40 seeds each, comparing
  tables, turns, scores, random state and allowed moves after every move; every effect played out by computers.
- Deck builder: Freestyle or Shedding, the parts as a form, "Start from Crazy Eights / Switcheroo", deal counts by
  players; writes the lowest format and `requires`; writes American keys and converts older packs on opening.
- Gallery: Crazy Eights (as rules) and Switcheroo (as rules) examples; Number cards 2, Number Climb 2 (1.1 spellings),
  Tarot trumps 4 (credit text). Apps before this one can't open the new versions of those.
- American English in every text people read (app, web, game text, docs); code names and the host-to-guest drawing
  data keep their old spellings (older guests keep working; saved Switcheroo games keep their "colour" phase).
- Checked: a full Switcheroo-rules game played over the protocol by two headless web guests (devhost).

Checklist:
- [ ] Card packs > Browse the gallery: Crazy Eights (as rules) imports and plays with a computer player.
- [ ] Switcheroo (as rules): color choice, swap, Draw 2 and Wild Draw 4 behave as in the built-in game.
- [ ] Deck builder on a phone: switch to Shedding, add a special card with two effects, save, import in the app.
- [ ] Settings and game text read "color" (profile, four-color suits).

## Six new games (built 2026-12-13, committed 01f0a70, released in 0.4.0)

- Family: **Cheat** (I Doubt It; 3 to 8; lay 1 to 4 face down as the rank in turn, anyone may call Cheat! until the
  next lay; computers call what they can prove and sometimes guess), **President** (Scum; 3 to 7; singles to
  quads, pass until the pile clears, Scum gives two best and gets two back, Vice-Scum one; five rounds, points by
  place), **Old Maid** (2 to 8; Q♣ out, pairs go down, draw a hidden card by number from the next player; drag your
  own cards to hide the queen), **Kings in the Corner** (2 to 4; draw at the start of your turn, build down in
  alternating colors, kings to corners, move a side pile by its bottom card, Done).
- Trick-taking: **Oh Hell!** (3 to 7; 7 cards down to 1 and back, turned-up trump, the dealer can't make the bids
  add up, exact bid scores 10 + bid) and **King** (Kral; 4 players, 20 hands; each player chooses 3 penalty
  contracts and 2 trump hands, each penalty contract twice in all: no tricks −50, no hearts −30, no K/J −60, no
  queens −100, K♥ −320, last two −180 each; trumps +50 a trick, so a game adds up to zero; must head the trick and
  overtrump in trump hands, must throw or play a penalty card when it can't win; hearts and trumps not led until
  played; a penalty hand stops when its cards are all taken). "Most common rules": the user will bring their
  girlfriend's house rules.
- TrickGame gained `cardsFor`, `onTrickWon`, `handOver`, `followRule`/`followReason` (Oh Hell! and King use them).
- Clients: `pick` choices draw as number chips like bids (Old Maid); disabled bid chips show as off (the Oh Hell!
  dealer's banned bid). New "corners" layout (web `corners()` in table.ts, Android `TableLayout.corners`): a 3 x 3
  grid round the deck in portrait, two rows with sideways cascades on a wide, short table; side piles drag whole by
  their bottom card. Oh Hell!'s turned-up card is labeled Trump.
- Tests: `NewGamesTest` plays every game to the end with computers at every player count (cards never lost, every
  computer move allowed), King adds up to zero over 10 whole games with 3 + 2 choices each, plus rule checks.
- Checked in headless Chromium (Play solo page): all six start and play; Kings in the Corner drag of cards, kings and
  whole piles, portrait and landscape.

Checklist:
- [ ] Oh Hell! with 5 or more people (the trick layout with many seats has only been seen with 4).
- [ ] King: choose contracts and trump; the hint and refusals read well; a hand stops early once the queens are out.
- [ ] Cheat: the Cheat! button shows for everyone between lays, and there's time to press it before computers move on.
- [ ] President: card swap at the start of round 2 (President chooses two to give back).
- [ ] Old Maid: number chips, hiding the queen by dragging within your hand.
- [ ] Kings in the Corner on the S24 in both orientations: drag a pile by its bottom card, kings into corners.

## After 0.4.0: friends' feedback, part 1 (at the table), built 2026-12-17, not device tested

From a few days of play with friends and coworkers. The user chose the order: at the table first, then crowded
tables and table-screen mockups, then Golf, our own golf-style number-deck game and Bridge, then a Freestyle redesign
(to discuss first). King stays as is until more games are played. These ride in the next release.

- Fixed: Ladder Rummy didn't offer 3 sets of 3 from four kings, two jokers and three sixes (the hint and Lay down
  always used all four kings in one set). Sets now try fewer real cards so the rest can make another set.
- Fixed: an Android guest's new name could revert a few hands later: on a reconnect its hello still sent the name it
  joined with. It now sends the current one.
- Stopping hosting clears the players (they're told "The host closed the table", close code 4002, and can join
  again); a new setting on the host page, Remember players, keeps them as before.
- How many players: games with computer players can seat more of them (Android: tap "… computer players ▾" in the
  game list; Play solo: a "How many players?" step, remembered per game).
- Turn alert: a setting for what happens on your turn: Click (as before), Doorbell (a new, friendly ding-dong made
  by `tools/make-doorbell.py`), Buzz only, or Nothing.
- Nudge: tap a seat (or Players in the menu) for a players panel: everyone's turn, score, bid or other word, cards
  held, connected or away. Nudge rings whoever's turn it is (doorbell, buzz and "Ann says it's your turn"); once
  every 10 seconds, only people, only in a game. Protocol: optional `nudge` messages both ways, no version bump.
- Large-print cards (setting): a corner index 1.7 times bigger, and one big rank and suit in the middle in place
  of pips and court pictures. Standard cards only; tarot, Switcheroo and pack cards are unchanged.
- Tests: `NudgesTest` (who can be nudged, the 10-second gap, table sizes); 342 tests pass. Checked in headless
  Chromium: a nudge between two guests through devhost, the players panel, large print, the solo player count.

Checklist:
- [ ] Ladder Rummy: KKKK + two jokers + 666 offers three sets in the hint and Lay down.
- [ ] Rename on an Android guest, then turn Wi-Fi off and on: the new name stays.
- [ ] Stop hosting, start again: nobody is seated. With Remember players on: everyone comes back.
- [ ] A guest's page after Stop hosting says the table was closed; tapping it joins again once you host again.
- [ ] More computer players: Hearts can't change (4 seats); Crazy Eights with 5 or more on the phone.
- [ ] Nudge from the S24 to the iPhone and back: sound (iPhone: only if the page has played sound before), toast.
- [ ] Turn alert choices, including Doorbell, on both.
- [ ] Players panel: opens from a seat and from the menu; looks right in landscape and on the tablet.
- [ ] Large print on the S24 and the iPhone: easy to read in a fanned hand?

## Friends' feedback, part 2 (crowded tables, the table screen), started 2026-12-17, not committed

- Crowded tables: rendered every game with more than 4 seats at phone, phone-landscape and tablet sizes (Play solo,
  headless). On an upright phone, 5 or more others squeezed names to one letter. Now seats narrower than 100 (px or
  dp) wrap to two rows, the second centered (`SEAT_MIN` in table.ts, the same in TableLayout.kt). 4 or fewer unchanged.
- Table screen (web `?screen` only so far): seats round the edge in turn order (`ringSeat`, on a rectangle so the
  diagonal seats sit in corners), tricks played toward each seat, piles in the middle (shared cards under them, or
  beside them on a short screen, shrinking rather than overlapping), text that grows with the screen. Used when
  there is no hand of your own and the table is at least 600 x 440; phones keep the old layout.
  Mockups (before and after, 7 sizes, 5 games) on a private page; the user approved the design 2026-12-17.
- devhost: `/dev/game "<id> <seed> <seats>"` fills to that many computers.
- After approval: the round-the-table layout on Android too (TableLayout `ring`, TableAreas.ringText for name size).
  Move seats on a table screen: drag a name onto another seat to swap them (Seats.arrange/swap, table.ts
  arrange/swapPlaces; kept per device: Settings.seatPlaces, localStorage jcPlaces; saved places keep their order
  when someone leaves, newcomers go last).
- "Use this device as the table": a setting on both (Android guest Settings.tableMode, the host's is "I'm playing
  too" off; web localStorage jcTable or ?screen), and holding the deck for 5 seconds asks to switch either way. A
  guest that becomes the table gives up its seat (host and devhost). Web table screens show Settings in the header.
- Players: a people button in the top bar opens the players drawer on phones; on screens 900 wide or more the
  players panel stays open beside the table (the button hides it; Settings.playersSide, jcSide). Full names wrap.
- Fixed (web, shipped in 0.4.1): the card layer covered the seat names, so tapping a seat never opened the players
  panel. The card layer now lets taps through where there is no card.
- Tests: SeatsTest (app). 345 pass. Checked headless: seat swap during play, real tap on a seat, card drag still
  plays, switching a guest to the table and back through Settings and the deck hold, side panel and phone drawer.

Checklist (part 2):
- [ ] Crowded table on the S24 upright with 5+ others (Android two-row seats).
- [ ] Tablet as the table (Android guest with "Use as the table", or host with "I'm playing too" off): seats round
      the edge, names readable, tricks toward seats; drag names to match where people sit.
- [ ] Hold the deck 5 seconds on both: the dialog, then back again.
- [ ] Players button: drawer on the phone, side panel on the tablet; long names wrap.

## Friends' feedback, part 3 (new games): built 2026-12-19, not committed, not device tested

- Golf (core Golf.kt: GolfGame base + Golf): 6-card, 2 x 3 grid, flip two, swap or discard-and-flip, last turn each
  after someone is all face up, nine holes. Zones grid:<id> (HIDDEN, per-card up), hand = the card held this turn.
  Layout "golf" on both clients (table.ts golf(), TableLayout.golf): your grid big at the bottom, deck, discard and
  "Your card" above it; others' grids small at their seats (or round the edge on a table screen). Tap your grid card
  to swap in the held card, or (holding none) to turn it over; drag works too (golfDrop on both).
- Scoresheet in the players panel on both clients from vars "sheet:<player>" (any game can use it; Golf, Tee Time
  and Bridge do).
- Tee Time (own design; the first proposal, -5..12 on 2 x 4, was too close to Play Nine, so it changed): 3 x 3 grid,
  three turned to start, a row or column of three of the same number counts nothing, Mulligans wild in a line and 0
  alone, Eagles -3 and never in a line. TeeDeck in Cards.kt (faces tee/1..12, tee/eagle, tee/mulligan), art in
  design/cards.json "tee" drawn by cards.ts teeSvg and CardPainter.drawTee (band colors, golf ball, 6 and 9
  underlined). Web test hook jcFaceSvg(face).
- Bridge (core Bridge.kt on TrickGame): auction (Choose "call": 1C..7N, P, X, XX), declarer and dummy, dummy face up
  after the opening lead, the declarer plays dummy's cards (options name them; clients let you tap a card any option
  names), Chicago: four deals, vulnerability 1 none, 2-3 dealer's side, 4 both, each deal scored on its own (no
  part-score carry-over, part score bonus 50). Computers bid a simple natural system (advise(): opening, responses,
  overcalls, points and fit later) that also writes the hints; play is TrickGame.playToWin. Dummy is laid out in a row
  across the top of the middle on both clients. Guide teaches Bridge from scratch.
- Tests: GolfTest, BridgeTest (core), GolfLayoutTest (app). 370 pass. Checked headless in Play solo: Golf at phone,
  phone landscape, tablet, crowded phone and TV table screen; a full hole by real taps and drags; the scoresheet;
  Tee Time at three sizes and every face at full size; Bridge auction and play with dummy on a phone.

Checklist (part 3):
- [ ] Golf and Tee Time on the S24 (tap to turn, tap to swap, drag to swap and to discard, Next hole, scoresheet).
- [ ] Bridge: bid with the hints, be declarer and play from dummy, a whole Chicago.
- [ ] iPhone guest in each.

## Friends' feedback, part 3 (new games): the plan, decided 2026-12-17

Released so far: 0.4.1 (part 1), 0.4.2 (part 2). The user's answers: "As long as it's fun."

1. **Golf** (6-card, the common version; the friend's own variant is unknown). 2 to 6 players, computers fill.
   Each player has a 2 x 3 grid face down and turns two over. Turn: draw from the deck or take the top discard,
   then swap it for any grid card (that card goes to the discard face up) or, if drawn from the deck, discard it and
   turn one face-down card over. When a player's six are all face up, everyone else has one more turn; then all
   cards turn up and the hole is scored: A 1, 2 to 10 face value except 2 = -2, J and Q 10, K 0, a matching pair in
   a column scores 0. Nine holes, lowest total wins. Scoresheet: a table of holes x players (game vars, shown by
   both clients from "How the game stands" or the players panel).
   Engine idea: one owned zone per player, "grid:<pid>", six places, `up` per card; Move/Flip by position. Needs a
   "grid" layout in both clients: your own grid large at the bottom in place of the hand fan, other grids small at
   their seats (and full size round the edge on a table screen). Bots: keep low cards, pair columns, take a
   discard that lowers the score, end the hole when ahead.
2. **Tee Time**: our own golf-style game on a new number deck (own art, no lookalike of Play Nine). Proposal to
   confirm while building: values -5 to 12 (counts to be balanced by simulation), 2 x 4 grid, column pairs cancel,
   nine holes. Deck art in design/cards.json like Switcheroo's (`tee`), drawn by cards.ts and CardPainter.kt.
   Reuses Golf's engine and layout with a different deck and scoring.
3. **Bridge** with Chicago scoring (four deals, vulnerability by deal), on core/Tricks.kt. Bidding as Choose
   chips (level + strain, Pass, Double, Redouble); declarer plays dummy, which lies face up at its seat. Computer
   bidding: simple rule-based (high-card points, 5-card majors, raise with support, no conventions beyond that).
   The user has never played Bridge: the guide must teach it from scratch, and hints should explain bids.

Start a fresh session for this (the long context of the last one made each step expensive). Order: Golf, Tee Time,
Bridge, each with tests, headless checks at phone/tablet/table-screen sizes, then a release.

## Before the next release (user notes 2026-12-19)

Do alongside the games; all must be in the release that ships them.
- (Resolved 2026-12-19: the user says it feels good again, probably a passing hiccup. Only if it comes back:)
  Card drag feel: "the card floating on top / snap behind seems to have reverted, less smooth and instantaneous".
  No change to drag or animation code was found between 0.3.4 and 0.4.2 (only additions: the deck-hold watcher on
  Android, which acts only on touches that start on the deck; places in the layout cache keys, stable). User: S24
  app, reordering the hand. Code read 2026-12-19 (TableView drag, painter remember, host act path): still nothing.
  Next: on the S24 (ask first), `dumpsys gfxinfo io.github.amruthwo.justcards reset`, reorder by adb swipe, read the
  frame stats; install 0.4.0, repeat, compare. Also watch the drop: the card's z falls to its slot as soon as it is
  let go (it lifts only for cards in `last`), so it slides in behind its neighbours.
- Dialogs (Settings, Choose a game, the others): wider on a phone held upright; in landscape, less space under
  Done so more of the list shows. Both clients.
- Choose a game: move "Card packs" to the top, more prominent, renamed "Get more" with an icon. The gallery becomes
  a "store" feel (free, nothing sold); working name "House of Cards". The user wants the coming backlog of games
  to appear there too: discuss how (built-in games listed in the gallery, or games shipped as packs).
- Full check of all of this at every screen size (phone both ways, tablet, laptop, table screen).

### Done 2026-12-19, released in 0.5.0: dialogs, Get more, House of Cards

User's decisions: the store lists the built-in games (newest first) plus a Coming soon shelf, on the app and the
website alike. New games still come in app updates (pack rules can only describe shedding games).
- **Dialogs** (`ui/JcDialog.kt`, every app dialog; web `src/dialogs.ts` + style.css "Dialogs"). Phone upright: the
  width less 12 dp/px each side (Android was 320 of 411 dp, now 387; web 379 of 412, now 388). Short screens
  (< 480 tall): the buttons move up beside the title and the padding is 16, so Choose a game shows about 216 dp of
  list on the S24 on its side (was about 75). Caps: 560, or 840 for the two-column dialogs (Settings on a short
  screen, Choose a game on a short or >= 700 wide screen). Web Settings in landscape: two flex columns (CSS columns
  spilled sideways); the solo game list goes to two columns from 700 px.
- **Get more** at the top of Choose a game (Android, with Material Symbols `storefront`) and of Play solo's game list
  (web, links to the store). The old "Card packs" row at the bottom is gone; My packs is reached from the store.
- **House of Cards** (`ui/StoreScreen.kt`, replaces GalleryScreen; `docs/gallery/index.html`): shelves New in
  <version>, Games from players, Decks, Coming soon, then one per game group; search and All/Games/Decks/Coming soon
  switch to a grid. Tiles: a three-card cover (core `Store.cover`, drawn by CardPainter in the app; the website uses
  `docs/gallery/covers/*.webp` from `tools/make-store.py`), name (two lines), facts, Included · Free / Get · Free /
  Coming soon. Details: How to play and Play (Play starts it at the host's table, `Nav.startGame`); the website offers
  Play solo in the browser and Get the app. Status bar text follows the screen (`StatusBarFor`).
- Data: core `Store` (since per game, covers, newest; StoreTest). Website: `games.json` and covers from
  `python3 tools/make-store.py` after `./gradlew :web:solo` (add each new game to Store.since and covers, then run
  it); `soon.json` written by hand: an app that has a game leaves it out of Coming soon. The user chose ten (2026-12-19):
  Palace, Fan Tan, Spite and Malice, Gin Rummy, Canasta, Cribbage, Knockout Whist, Pyramid, Yukon, Golf solitaire.
- Debug builds only: `files/gallery-base.txt` may point the store at another address (adb reverse to a local
  `python3 -m http.server` in docs/), to test before pushing.
- Measured: Android on the S24 upright and on its side, and as a tablet with wm size/density (800 x 1280 and
  1280 x 800 dp); web (Play solo dialogs and the store) at 412 x 915, 915 x 412, 900 x 1350, 1440 x 900, 1920 x 1080.

Checklist:
- [ ] Settings, Choose a game and a confirmation on the S24 upright and on its side; Get more opens the store.
- [ ] House of Cards: shelves, search, a pack's Get, Play on a built-in game, My packs and back.
- [ ] Website store on the iPhone and a laptop once pushed; Coming soon shows on both.

Released v0.5.0 2026-12-19 (versionCode 14, APK sha256 35053fb3…, same signing cert as 0.4.2), installed on the S24.
Golf, Tee Time and Bridge went out without a device test (the user chose to release now): their checklist above
still stands, and fixes go into 0.5.x.


## Free play redesign: decided 2026-12-19 (feedback round, group 4), not built

The user's answers:
- **Placement: snap to spots.** The middle of the table is an invisible grid; dropping a card on an empty spot starts
  a pile there, and whole piles can be dragged to another spot. Every screen shows the same arrangement, scaled.
- **Pile looks: all four.** Squared stack (top card and a count), fanned row, fanned column, and per pile which way
  new cards land (face up or down) plus turning the whole pile over.
- **Own areas: yes, with rows.** A face-up area in front of each seat; everyone sees it, only its owner moves cards
  out of it (melds, won tricks, laid-down sets).
- **Extras: all four.** Choose the deck (52, jokers, two decks, 32-card, tarot, Switcheroo, Tee Time, pack decks),
  Undo (the table says who undid what), Save a layout (name a setup with its piles and deal counts; later a pack
  game in the deck builder), Score pad and counters (score sheet for any game, counters or chips per player).

Proposed plan (to confirm before building):
- Engine: spots are zones "spot:<col>,<row>" made on the first drop and removed when empty (deck and discard stay);
  zone vars for the look and the landing face. Own areas: zones "area:<player>:<row>", up to 3 rows. A new action
  to change a pile's look, turn it over, or move it whole. Protocol 4 (the host serves the web client, so only
  Android guests need the update).
- Grid: 6 x 3 spots on a phone held upright, 8 x 3 on its side and on tablets, 10 x 4 on a table screen; a layout
  made on a bigger grid is kept, and spots that don't fit a small screen show in a scrolling strip.
- Undo: the host keeps the last 20 table states; Undo goes back one, with a toast for everyone.
- Score pad: the players panel's scoresheet (vars sheet:<id>) with an editable row per round; counters as +/- per
  player in the same panel.
- Saved layouts: kept on the host's device, listed under Free play in Choose a game.
- Order: part 1 spots, looks, own areas, choose the deck; part 2 undo, score pad and counters; part 3 saved
  layouts. Each part on both clients, with tests and measured checks at every size.

## Decided 2026-12-19: order of work, and games as add-ons from House of Cards

Order: the Free play redesign first, then party games, then the game backlog.

**Library model (after Free play, with the party games):**
- The 25 games in 0.5.0 stay the default list. Every game added after that ships in the app but stays hidden until
  the player taps Add in House of Cards; Remove hides it again. Game code is never downloaded: a pack never runs
  code (jcdx-format rule).
- At a table only the host's list matters; guests play whatever the host starts.
- Release notes say "new in House of Cards" instead of adding games to everyone's list.
- Rule templates (like shedding@1) make whole families downloadable as data packs with no app update: next
  candidates are rummy, trick-taking and fill-in-the-blank. Party-game decks and variants should be packs.

**Play solo on the web (same time):**
- Today it has no packs; packs reach a browser only at a table, from the host.
- Built-in games: the same Add/Remove, remembered in the browser.
- Packs: Get on the website's store saves the pack in browser storage (offline once fetched), and solo plays it
  with core's pack reader (already in the deck builder bundle).
- Safari can clear storage after weeks without a visit unless the site is on the home screen: the store offers to
  fetch missing packs again.

**Party games, from the discussion:**
- A fill-in-the-blank game with our own name and look. It needs text cards (prompts with blanks, answers), a judge,
  and a template.
- A deduction game in the spirit of Love Letter (own name and cards).
- Mafia-style hidden roles.
- Mao.
- Real-time games (Spoons, Egyptian Ratscrew) after a fairness design.
- Deck builder: text cards, paste a list (one card per line or CSV), audience rating per pack.

Each of these is a .jcdx 1.2 and protocol change: write the spec and get approval first.

**Cards Against Humanity, Massive Decks and Many Decks:**
- Cards Against Humanity text is CC BY-NC-SA (their site says 4.0; Massive Decks cites 2.0). It could be a free,
  credited, adult-marked gallery pack under the same license, not titled or styled with their name (trademark;
  their FAQ: nothing that looks affiliated).
- Massive Decks and Many Decks code is AGPL-3.0; we don't copy it.
- Many Decks documents no deck format and no license for published decks, and asks apps to get in touch before
  using its API. So: import a Many Decks file on one's own device only, never in the gallery; fetching by code
  needs their OK.

## Free play redesign, part 1: spots, pile looks, own areas, choosing the deck (committed 6e135eb, 2026-12-19)

User confirmed the plan as written (grids 6 x 3 / 8 x 3 / 10 x 4 with a strip, three parts, shared middle for all,
own areas for their owner). Debug build installed on the S24, not yet looked at on the phone.

- **Engine** (core `FreePlay.kt`, protocol 4): free play's middle is a grid. Zone ids `spot:<col>,<row>` (made on the
  first drop, removed when empty) and `area:<player>:<row>` (rows 0..2, owner only takes from them, others see them;
  face-down area cards only the owner sees). `Zone.vars` / `ZoneView.vars` (sent only when set): `cell`, `look`
  (stack, row, column), `land` (up, down; the engine's default face honors it). New action `pile` (look, up, turn,
  to: a free `spot:c,r` or onto another zone, faces kept). A move/draw/deal to `table` makes a pile at the first free
  place (6 x 3 first), so Play and older buttons keep working. New tables have no `table` zone; an old save's table
  row shows at the first free place. Deck and discard have cells (0,0)/(1,0) and can move. `Game.prepare` hook makes
  zones before checking. Leaving puts your area on the discard pile; handover renames areas; other games refuse
  `pile`. Summary types: `pile` (silent), `turnover` (riffle on both clients).
- **Decks**: `FreePlay.decks` (standard, jokers, two decks, short 32, tarot, Switcheroo 104, Tee Time 106) plus every
  pack deck on the device (`pack:<key>/<deck>`); state vars `deck`. Android: "Deck: ... ▾" under Free play in Choose
  a game (`Settings.freeDeck`, remembered). devhost `/dev/new` takes a deck id.
- **Layout** (`TableLayout.freePlay`, `table.ts freePlay`): grid by screen (`gridSize`: table screen 10 x 4, or 8 x 3
  if it stands upright; phone upright 6 x 3; else 8 x 3). Stack = top cards and a count; row runs right and column
  runs down over cells they claim in reading order. Each pile has a handle (count): tap for the pile menu (look, new
  cards face up/down, turn over, shuffle, take into hand), drag to move the whole pile. Your area: rows above the hand
  overlapping (tops show) plus a "New row" / "Your area" place. On its side (not a table screen): others in a column
  on the left (both sides when watching), your area in the right column, hand peeks up (80%); upright the hand
  peeks 92%. Crowded upright tables (two seat rows) use smaller seat fans.
- **Measured**: `FreePlayLayoutTest` (Android, 7 sizes x seated/table x 4 and 7 players) and
  `tools/webtest/freeplay.py` (web, 8 viewports, same checks, screenshots). Grid cards: S24 upright 56dp (47 with 7
  players), on its side 41, S23 48 (40), tablet 83-86, table screen 103. Reported only, too cramped to promise: a
  360 x 600 phone with 7 players (28dp Android; web 18px at 360 x 640 since the page bars leave 506px).
- After the first look on the S24 (user: "not bad", wants to play a game to see what is missing): area row handles sit
  at the end of the row's cards; piles nearly fill their place (5dp gap); the grid sits in the middle of spare height.
- Interactions checked headlessly with real pointer events (drop to a place, menu, pile move, new row, face-down
  landing, deck to a place).

Checklist (S24, then a second device as guest, iPhone browser):
- [ ] Choose a game: Free play shows "Deck: Standard, 52 cards ▾"; pick Two decks, Tarot, a pack deck; Play.
- [ ] Drag a card onto an empty place: a pile starts there; several selected + Play makes a row.
- [ ] Pile handle: tap opens the menu; Stack/Row/Column change it; face down then drop: lands face down; Turn over.
- [ ] Drag a handle: the pile moves to an empty place, onto another pile, onto New row, into your hand.
- [ ] Your area: drop above the hand; a second row; the guest sees it small at your seat and can't take from it.
- [ ] Phone on its side: seats down the left, area on the right, hand peeking; piles readable.
- [ ] Guest on a phone upright while the host is sideways: piles in columns 6-7 show in the strip; drag it sideways.
- [ ] Table screen (tablet or laptop): 10 x 4 grid, areas at the seats.
- [ ] An Android guest on 0.5.0 is told to update (protocol 4).

## Free play redesign, part 2: undo, score pad, counters (2026-12-19, committed; checked on the S24 as host)

User's answers: anyone at the table may undo (everyone gets a toast); anyone may write any score or counter.

- **Undo** (core `Undo.kt`: `Undo`, `Timeline`): the host applies actions through a `Timeline` that keeps the last
  20 steps; action `undo` puts back the state before the last step (new seq) and the summary says what was taken
  back (`undid`, `count`). Seating and renaming are never undone and clear the steps; a new game, a loaded save or a
  handover starts again; after the app restarts there is nothing to undo. Saves with an undo replay (Engine.replay
  uses a Timeline). Free play only; the engine alone refuses it. Toast: "Sam undid moving 3 cards".
- **Score pad and counters** (`ScorePad`): actions `score` (player, round, value; no value clears a box; `clear`
  wipes the pad) and `counter` (player, add; `clear`). State vars `sheet:<player>` (boxes, comma separated, blanks
  kept) and `count:<player>`; PlayerView `vars` carries them in free play (Android guests keep them via Masker).
  Other games refuse both (their own scoresheet uses the same var names). Rows up to 99, numbers up to 999,999.
- **Clients**: menu "Undo" and "Score pad and counters" (free play, seated); the players panel shows minus/number/
  plus in each row and the score pad below (a row per round, an empty "New" row, Total; tap a box to write; Clear
  asks first). Android `ui/ScorePad.kt` (+ `ic_sym_undo`), web main.ts (`scorePad`, `counterControl`, `undoText`).
  The web drawer no longer redraws every second (it swallowed taps); it redraws on each view.
- Tests: core `UndoTest` (9). Web checked headlessly with real pointer events (counter, score, undo, toast).

Checklist:
- [ ] Menu: Undo after a move puts it back, and the other phone shows "<you> undid ...". Undo twice, then "nothing to undo".
- [ ] Score pad and counters: + and − on each player; write a score in New; edit and blank a box; Clear asks first; Undo brings it back.
- [ ] A guest (Android and browser) sees the same pad and counters and can change them.
- [ ] Seven players: the pad's columns still fit on an upright phone.

## Free play redesign, part 3: saved layouts (2026-12-19, committed; checked on the S24)

- core `Layouts.kt`: `SavedLayout` (name, deck, deal per player, deck and discard places, discard count, piles with
  place, look, landing face, count and face up/down) and `LayoutPile`; `Layouts.capture` (hand size most players
  hold; piles on the grid; areas left out), `Layouts.start` (pure setup: fresh shuffle, deal, piles in reading order,
  discard; a short deck gives what it has; bad places skipped), `describe` ("3 piles, 7 cards each, Two decks"),
  JSON encode/decode. Tests: `LayoutsTest` (5).
- Android only (layouts live on the host's phone; no protocol change): `Settings.layouts` / `freeLayout` (prefs
  "layouts", "freeLayout"; up to 50, a same-name save replaces), table menu "Save this layout" (host, free play;
  dialog with name and what it keeps), Choose a game > Free play shows "Layout: None ▾" once one is saved (with
  delete buttons); choosing a layout picks its deck; the deck line stays and another deck can be chosen (the layout is dealt from the chosen deck). Play / Start over set the layout out again.
  Icons `ic_sym_bookmark_add`, `ic_sym_delete`.
- Later (from the plan): turn a layout into a pack game in the deck builder.

Checklist:
- [ ] Set out some piles (a row, a face-down column), deal 5 each, Save this layout; the dialog says "2 piles, 5 cards each, ...".
- [ ] Choose a game > Free play: Layout ▾ lists it; pick it, Play: hands and piles come back with a new shuffle.
- [ ] Start over keeps the layout; Layout: None gives an empty table and the deck line again; delete asks first.

## Party games: Say What? (approved 2026-12-19; part 1 built 2026-12-19, not committed)

User chose fill-in-the-blank first, Add/Remove library now, the name Say What? (not "Massive Decks": another
project's name, AGPL code we don't copy), and an original family deck written by me for the user to edit.
Spec draft: `docs/say-what-draft.md` (game, look, .jcdx 1.2 text cards, blanks@1, protocol 5, library model, six
questions in section 8). User accepted all six recommendations. Next: build part 1 in a fresh session.

### Say What? part 1 (built 2026-12-19, not committed, waiting for the user to look on the S24)

- **Library model**: core `Store.LIBRARY_AFTER` = "0.5.0", `Store.addOn(id)`, `Store.listed(games, added)`; Store
  entries carry `addOn`. Android `Settings.added` (pref "added"), Choose a game lists add-ons only once added; House of
  Cards tiles show Add / Remove for add-ons, details have Add, Add and play, Remove, Play. Web: Play solo lists add-ons
  only if in localStorage `jcAdded`; the website store (docs/gallery) has Add / Remove for solo add-ons (none yet: Say
  What? needs three people). Say What? is the first add-on (Store.since 0.6.1).
- **Text cards**: core `TextCards.kt` (prompt/answer cards with face `text/prompt`/`text/answer`, `text`, `pick`;
  blanks are 3+ underscores; `fill` reads answers into a prompt; parser for the plain text deck file). Card and CardView
  gained optional `text`, `kind`, `pick`; Masker rebuilds them. PROTOCOL_VERSION 5. Format 1.2 in docs/jcdx-format.md
  13.7 (`cards:text@1`, deck `kind: "text"`, `color` read but not drawn yet), PackReader checks.
- **blanks@1** (`core/Blanks.kt`: `BlanksParts`, `Blanks`, `BlanksGame`, `SayWhat`): judge rotates, others play face
  down to `played:<id>`, judge taps Turn them over (shuffled numbered groups `group:<n>`; whose is whose stays in a
  secret var until the pick), Pick this one, anyone taps Next round. Pick 2/3, take back, Go on without someone, swap
  hand once, players joining/leaving (judge leaving passes the role). Goal chosen in Choose a game ("Play to 7 points
  ▾": 5/7/10/keep playing), `Settings.sayWhatGoal`. Packs: `Packs.blanksGame`; decks named in `parts.prompts` and
  `parts.answers` (a change from the draft's `decks` object: see 13.8). Tests: `BlanksTest` (14), Store/Protocol tests.
- **Family deck**: `design/say-what.txt` (100 prompts, 10 of them Pick 2; 306 answers), built into core by the
  Gradle task `genSayWhat`. Edit the file and rebuild; `BlanksTest` checks counts, no repeats, blank counts.
- **Look**: text cards drawn by both clients (`textCardSvg` in web/src/cards.ts, `drawText` in CardPainter.kt, same
  `TEXT` numbers): prompts on the theme's primaryContainer, answers on the card paper, JC Flex, blanks as rounded
  slots, speech-bubble mark, "Say What?" or "PICK 2" at the foot; words shrink to fit, then long words break.
  Layout "blanks" in both clients (seats row, prompt + answers in the middle, hand as a readable grid, hand peeking
  while the judge chooses; numbered groups with names after the pick, ★ for the winner). Tapping an answer group
  picks out the whole group and shows the filled-in sentence in the hint bubble, to read aloud.
- **Measured**: Android `BlanksLayoutTest` (7 screens x seated/table x 5 and 9 players x play/judge/scored) and
  `tools/webtest/blanks.py` (8 viewports, devhost). Smallest words: about 10 dp on an S24 hand, 8.5 on the smallest
  phones; while judging nine players' Pick 2 answers on a phone, 8.4 to 8.6 (6.6 on a 360x640 browser): tap one to read
  it in the hint bubble. Tablets and table screens 10 to 23.
- devhost: `/dev/game "<game> <seed> all"` seats everyone in the roster.

Checklist (part 1):
- [ ] House of Cards: New in 0.6.1 shows Say What? with Add; Add puts it in Choose a game; Remove takes it off.
- [ ] Choose a game > Say What?: "Play to 7 points ▾" changes; Play with three or more people (computers can't play).
- [ ] The prompt is the theme's light container color, readable; answers are paper colored; Pick 2 says PICK 2.
- [ ] Drag or select + Play an answer; Take back; a Pick 2 prompt takes two in order.
- [ ] Judge: Turn them over (waits for two answers); tap a group: the sentence shows in the hint bubble; Pick this one.
- [ ] Names appear on the groups after the pick, ★ on the winner, +1 on the seat; Next round moves the judge.
- [ ] Swap my hand once; someone leaving mid-round; the judge leaving.
- [ ] Browser guest (iPhone): same look; an Android guest on 0.6.0 is told to update (protocol 5).
- [ ] Read and edit `design/say-what.txt`.

Part 2 (later): the deck builder's text deck editor and Say What? packs in House of Cards.


### Next session: community decks for Say What? (user decided 2026-12-19)

User: Just Cards is free (not sold), so build the Cards Against Humanity community cards in as credited decks, like
printing them to play with as intended; separate decks so one can be removed if anyone complains. Include the official
expansions. Wants adult/spicy decks, not only family ones. Source: https://mdsc.info/dropbox/cah/ (PDFs, plus a zip of
.ods card lists): convert the contents into text decks. Credit CAH (CC BY-NC-SA 2.0) and the source; don't use their
name or look as the deck's title or style. Adult decks hidden until adult content is allowed (as packs are now).
Decide in that session: built-in add-on decks vs gallery packs (user said "build them into a deck").
Next release is 0.6.1 (not 0.7.0); Store.since says 0.6.1.

Decided 2026-12-19 (later): the community decks are downloads (gallery packs), not built in. Say What? itself should be
a download too, and all future games and decks will be downloads. Plan for next session: keep the blanks@1 template and
text-card drawing in the app (code), move Say What? out of Games.all into a gallery pack (game.json blanks@1 + the family
deck from design/say-what.txt as text decks; tools/make-example-packs.py or a new tool builds it), so "builtin:say-what"
and the Add/Remove add-on entry go away or stay only for older add-ons. Games that need new rules code still need an app
update for their template; the pack is what's downloaded (packs never carry code). Talk this through with the user first.

User test 2026-12-19 (a few rounds of Say What?): on the laptop, in the web client, the "Pick this one" button gets cut
off. Fix next session (check the web action dock with one "Pick this one" per group while judging; measure, don't eyeball).

### Say What? as a download (2026-12-20, not committed)

User chose (2026-12-20): a Say What? game pack plus separate text-deck packs the host mixes in; keep the Add/Remove
add-on machinery for built-in games (no built-in game is an add-on now).
- Fixed: "Pick this one" was cut off (web and Android drew Choose "pick" as Old Maid's number chip). The choice is now
  `winner`; checked at 1440x900 as the judge (full button, the sentence in the hint bubble).
- Say What? left Games.all and Store; core keeps blanks@1 (`BlanksGame`, `Blanks.guide`) and text cards. No family deck
  in the app: `SayWhatDeck`/genSayWhat are test-only. `BlanksParts.mix`, `BlanksGame.setup(seed, players, extra)`,
  `Packs.textDecks()` / `Packs.mix(keys, game)`, `textCards(decks)`. Free play's deck list leaves text decks out.
  `Views.of(..., game =)` for tests.
- Android: Choose a game shows, for any blanks pack game, "Play to 7 points ▾" and "Decks: Say What? + 2 more ▾"
  (dialog of installed text decks with checkboxes; adult decks only when adult packs are allowed). Settings
  `goal:<game>` and `mix:<game>`; HostTable mixes them in at setup.
- Pack: tools/make-say-what.py -> examples/packs/say-what (also run by make-example-packs.py) -> build with PackTool ->
  docs/gallery/packs/justcards.say-what-1.jcdx (23 KB); thumbnail examples/thumbs/say-what.webp. Raise VERSION in the
  tool when the deck changes. Gallery index rebuilt (7 packs).
- Tests: BlanksTest (pack game, mixing), StoreTest, app BlanksLayoutTest (reads design/say-what.txt); blanks.py loads
  the pack into devhost. All pass.
- It reaches House of Cards on phones once pushed to Pages; before that, open the .jcdx file on the phone.

- After Dark decks (2026-12-20, not committed): seven adult text deck packs in the gallery, each its own pack so any one
  can be taken down alone: base set (114 prompts, 540 answers), second and third expansions, Canadian, Holiday, PAX 2013
  (from the PDFs: pdftotext -layout, three columns), fan cards (BoardGameGeek lists, 237/476). Source: the .ods card
  lists in mdsc.info/dropbox/cah/cah-cardlists.zip. Editable text in design/text-decks/*.txt (same format as
  say-what.txt); tools/make-text-packs.py writes examples/packs/after-dark-* (--thumbs draws examples/thumbs/), PackTool
  builds them into docs/gallery/packs/justcards.after-dark-*-1.jcdx. License CC-BY-NC-SA-2.0, audience adults
  (hidden until adult packs are allowed), credit line in each pack's rule sheet; named "After Dark", not after CAH.
  Prompts without a blank carry "pick": 1 (else a text card without a blank reads as an answer). Text-only deck packs
  are not listed as games (Packs.games); they show in Say What?'s Decks list. Gallery index: 14 packs.

Checklist (Say What? as a download):
- [ ] Open docs/gallery/packs/justcards.say-what-1.jcdx on the phone (or House of Cards once Pages is pushed): it imports;
      Say What? appears in Choose a game (Custom games) with "Play to 7 points ▾"; it is gone from the built-in list.
- [ ] Settings: allow adult packs; get an After Dark deck; Say What?'s "Decks: Say What? only ▾" lists it; tick it, Play:
      its cards come up. The deck pack is not in Choose a game by itself.
- [ ] Judge on the laptop browser: "Pick this one" fits.


### Fixes 2026-12-20 (not committed)
- 0.6.0 crashed at start on Android 10 and 11 (SM-P200, Android 11): Feel.init used VibratorManager (Android 12+).
  Now the old Vibrator service below 31. Lint (`:app:lintDebug`) also found InputStream.readNBytes(int) (Android 13+)
  in Gallery, PackArt and PackStore: replaced by `packs/Streams.kt` readUpTo. Run lint before releases.
- The manifest never asked for VIBRATE, so Feel.buzz (turn alert buzz, refusals) did nothing anywhere. Added.
- Settings: "Adult packs" toggle (also on My packs).
- The debug build runs on the SM-P200; the 0.6.0 release there still crashes until 0.6.1.
- Fill-in-the-blank games (blanks@1 packs) are in a new "Party games" group (Games.PARTY, after Family games).
- Choose a game: an options button (tune icon, `ic_sym_tune`) beside ? and Play on games with choices opens
  GameOptionsDialog: how many play (chips), points to win, decks to mix in (checkboxes; a note when there are none or
  adult packs are off), free play's deck (radio list) and layout. The ▾ lines under the name stay as a summary.
- Web solo page (docs/play): games with a choice of table size have an options button (sliders, icons.ts "tune") beside
  them. The game button starts at once with the remembered size (jcSeats:<id>, default the usual number); the options
  page picks the size (saved) with Back and "Play with N". Checked headlessly at 360x740 and 1440x900 with real taps.

### Releases built on GitHub (2026-12-20)
- `.github/workflows/release.yml`: on a pushed tag v<version>, checks the tag against gradle.properties and that
  docs/release-notes/<tag>.md exists, decodes the keystore from secrets, builds :app:assembleRelease, refuses to publish
  unless the APK's signer is the release certificate (sha256 a54f0a24…), and creates the release with
  JustCards-<version>.apk and the notes (or replaces the APK if the release exists). Run workflow rebuilds a tag.
- Needs repository secrets JUSTCARDS_KEYSTORE_BASE64, JUSTCARDS_KEYSTORE_PASSWORD, JUSTCARDS_KEY_ALIAS,
  JUSTCARDS_KEY_PASSWORD (none set as of 2026-12-20; the user adds them). 0.6.1 and earlier were built on the laptop.

### Trick-taking packs: `tricks@1`, format 1.3 (2026-12-20, released in 0.6.2)
- Approved: docs/tricks-draft.md (all six recommendations), folded into jcdx-format.md 13.9.
- core pack/TrickTemplate.kt (Tricks parts/problems/guide, PackTrickGame on TrickGame). TrickGame gained `dealtTo`
  and `markLastDealt` (var lastDealt). Choices `trump` and `bid`. Knockout keeps no scores (clients hide them).
- Clients: a pack trick game's deck shows only for a turned-up trump ("Trump"), never leftovers; label "Not dealt"
  otherwise (both clients).
- Packs: tools/make-trick-packs.py -> examples/packs/{knockout-whist,whist,black-lady} (CC0, kids), thumbs drawn with
  --thumbs; gallery has 17 packs; Knockout Whist left soon.json (9 left).
- Tests: TricksTemplateTest (Oh Hell! parity over 5,000+ moves, knockout, Whist teams, Black Lady penalties and
  breaks, refusals). Web checked headlessly with devhost: Knockout Whist with three computers, trump buttons by tap.
- To check on devices: the three packs (import or Get more), trump choice, a knocked-out player, Whist partners.

### Solitaire packs: `patience@1` and `pairs@1`, format 1.4 (2026-12-20, released in 0.6.3)
- Approved: docs/patience-draft.md (all six recommendations), folded into jcdx-format.md 13.10 and 13.11.
- core pack/PatienceTemplate.kt (Patience parts/problems/guide, PackPatienceGame : Solitaire) and
  pack/PairsTemplate.kt (Pairs, PackPairsGame : Solitaire). Solitaire gained `layout`, `partners`, `pairMove`.
  Views: layout "pyramid" with vars grid and pairs (and lift/auto as before). PackReader checkSolitaire (1.4, one
  standard deck, one player). Limited passes count in state var "pass".
- Stuck check: Klondike's one-move lookahead for "run"/"one"; for "any-group" (Yukon, Russian) a search of column
  shuffles (depth 12, 4,000 positions, then gives up and does not end the game). The test confirms every lost Yukon
  and Russian deal with a separate 6-deep search.
- Pyramid: the stock's top card lies face up and is free, as the draft said; a tap on the stock turns it unless the
  picked card pairs with it (tap the partner first, or drag). Selection on Android: TableScreen keeps only free
  cards, one at a time, for a pairs game.
- Layout "pyramid" in both clients (TableLayout.pyramid, table.ts pyramid; PYRAMID_STEP 0.5): top row of stock,
  waste and taken cards upright; stock and waste down the left and taken cards on the right on its side.
  Measured: PyramidLayoutTest (Android: phones upright 44 to 51 dp cards, S24 on its side 65, tablet 107/124,
  table screen 130) and tools/webtest/pyramid.py (web, 8 sizes, plus real pointer taps: king alone, two taps for a
  pair, drag onto a partner, stock tap).
- Packs: tools/make-solitaire-packs.py -> examples/packs/{yukon,russian-solitaire,golf-solitaire,pyramid} (CC0,
  kids, thumbs with --thumbs); gallery has 21 packs; Pyramid, Yukon and Golf solitaire left soon.json (6 left).
- Tests: PatienceTemplateTest (Klondike parity: 80 deals, 10,000+ steps, every card's lift and tap, every move's
  verdict, options, hint and status; Yukon, Russian, Golf, three-card draw with two passes, Pyramid, refusals).
- Lint: three StateFlowValueCalledInComposition errors in App.kt and PacksScreen.kt (not from this change, files
  untouched); no NewApi.
- Debug build installed on the S24 and the SM-P200 with the four packs in Download/JustCardsPacks; the user tested
  them on the S24. Committed ccb4ba6; released v0.6.3 2026-12-20 from GitHub (versionCode 18, APK sha256 56d16b63…,
  same cert), installed on the S24 and the SM-P200.
- To check on devices: import the four packs; Yukon group moves; Russian refusing a same-color other-suit move;
  Golf kings stopping the pile and the stock turning onto it; Pyramid taps, drags, stock pairs, three passes,
  win cascade; the pyramid upright and on its side on phone and tablet.
- Also done 2026-12-20: join page note about the browser's "Not secure" label (ec812a2).

### House of Cards shelves (2026-12-20, pushed; reaches phones in 0.6.4)
- "Recently added" replaces "New in 0.5.0": the 10 newest games, built in or gallery packs (core Store.recent:
  newest first, packs before built-ins on one day). Built-in games are dated by their version's release
  (Store.released, Store.addedOn: add the date with each new version).
- "Game updates": packs on version 2 or later, newest update first; in the app, packs you have with a newer version
  come first.
- A shelf per kind of game holds built-in games and gallery game packs (Store.packGroup from the pack's rules
  template). "Games from players" keeps only freestyle packs. Order: Recently added, Game updates, the kinds (app
  order), Games from players, Decks, Coming soon. Same on the website (docs/gallery/index.html).
- Gallery index (devhost Gallery, tools/gallery.sh): new fields "group", "added" (when the id came in, UTC, kept
  from the index; now for a new id) and "updated" (when the current version came in, from version 2). Backfilled
  from git. games.json gains "added".
- Checked: website headlessly (shelf contents); app compiles and unit tests pass. Not seen on a device yet: the
  app reads the live index, which needs the push.

### Next: Palace and Fan Tan (approved 2026-12-20, build in a fresh session)
- Plan: docs/next-games-draft.md, all six recommendations accepted. `beating@1` (Palace: 2 resets, 10 burns, four of
  a kind burns, last one holding cards loses) and `sevens@1` (Fan Tan with chips, the 7 of diamonds starts) with a new
  "sevens" layout in both clients and table cards in front of each seat. Format 1.5. Then rummy@1 (Gin, Canasta).

### Palace and Fan Tan: built 2026-12-20, user tested, committed 53d71fb, released in v0.6.4 (2026-12-21)
- core pack/BeatingTemplate.kt (beating@1, PackBeatingGame) and pack/SevensTemplate.kt (sevens@1, PackSevensGame),
  registered in PackReader (format 1.5, checkDealt), Packs.game, Store.packGroup (Family). BeatingSevensTest: rules,
  bots finish 160 Palace and 120 Fan Tan games, chips conserved, refusals. Pick up the pile is not offered when the pile is empty.
- Both clients: layout "palace" (third pile "burned", table cards face up over face down by PALACE_DROP, others' beside
  their hand when the seat allows, shrinking up to a quarter; upright on a short screen my table cards go beside the
  piles; PILE_LABEL keeps the pile labels clear) and "sevens" (rank-order fans, SEVENS_STEP, SEVENS_OVERLAP, pot line,
  empty-row outlines with "7♥"). Taps on the blind zone play a face-down card by place; palaceDrop swaps onto your
  face-up cards or plays a selected group onto the pile.
- Measured: app PalaceSevensLayoutTest, web tools/webtest/palace.py (devhost 8090; also plays a swap, Ready, a
  selected play, and a Fan Tan play with real pointer events). Web: S24 upright piles 77 px, my table cards 69, Fan Tan
  rows 76; a 360x640 browser with 5 players and the hint showing is the tightest, piles 33 to 37 px, my table cards 30 to 33.
- Packs: tools/make-family-packs.py (run by make-example-packs.py) -> examples/packs/palace (2-5) and fan-tan (3-8),
  in the gallery (index rebuilt), removed from soon.json. jcdx-format.md 1.5, sections 13.12 and 13.13. The builder
  doesn't list the newer templates, unchanged.
- Debug build was installed on the S24 and the SM-P200 for testing; v0.6.4 (versionCode 19, APK sha256 c88e206c…) is now installed on both. Lint: no NewApi; three
  older StateFlowValueCalledInComposition errors (App.kt, PacksScreen.kt) fail :app:lintDebug as before.
- Test checklist:
  1. My packs: import both packs from Download/JustCardsPacks; they show under Family games.
  2. Palace with computers: swap a hand card onto a face-up card by dragging and with "Swap for ..."; tap Ready.
  3. Select two cards of one rank and Play; a 10 burns (Burned count goes up, you play again); a 2 resets.
  4. Play out your hand and face-up cards; tap a face-down card to play it blind; a miss picks up the pile.
  5. The last one holding cards loses; badges show "out 1st" and "loses".
  6. Fan Tan with computers: the 7 of diamonds starts; tap a card and Play, or drag it to its row; pass pays a chip into the pot.
  7. A round ends and the winner takes the pot; Next deals again. Rows readable upright and on the side, on the tablet too.
  8. A web guest (phone browser) at a Palace and a Fan Tan table.

### Add to Play solo (2026-12-20, user asked for it; pushed 62e7474, live on Pages; iPhone checked by the user)
- The problem: on an iPhone the gallery's Download saved packs as .jcdx.html, and Play solo never loaded gallery packs.
- House of Cards (docs/gallery/index.html): game packs one person can play (index.json `"solo": true`, from core
  Games.solo, written by devhost Gallery) get "Add to Play solo" / "Remove from Play solo" (localStorage jcSoloPacks)
  and a Play solo button (../play/#games opens the list). Download stays, as "Download for Android", except on an
  iPhone or iPad, which get no Download and no builder link.
- Play solo: web/src/solo-packs.ts keeps the packs in IndexedDB "jc-solo" and adds them before the saved game loads;
  then, online, fetches new or newer ones from ../gallery/ (sha256 against index.json, readZip from the builder, core
  LocalTable.addPack), and deck packs a game uses come too (jcSoloUses). Pack decks and pictures come from the page
  (packs.ts setPackSource, LocalTable.packFile). LocalTable lists pack games (`pack` in games()).
- Checked: tools/webtest/solo-packs.py (serve docs/ with python http.server): add in the gallery, Play solo lists and
  starts Palace, Ready, offline reload carries on, Remove forgets it, an iPhone sees no Download. All pass.
- Pages only: it reaches people when pushed (no APK). Needs Safari 16.4+ (deflate-raw), as the builder does.
- Checklist: on the iPhone, open House of Cards, Palace, Add to Play solo, Play solo; play; then try with no signal.

## Decided 2026-12-21: party games next
Released v0.6.4 (Palace, Fan Tan, House of Cards shelves); Add to Play solo is live on the website (works on the
iPhone after a reload; docs/sw.js now checks pages with the server on every visit). Next, in a fresh session: the
party games (a Love Letter-style deduction game with its own name and cards, Mafia-style hidden roles, Mao; real-time
games after a fairness design), each with a spec for approval first (format and protocol changes). After them, the
rest of Coming soon: rummy@1 (Gin Rummy, Canasta), Spite and Malice, Cribbage.

## Player requests, 2026-12-26: released in v0.6.5
- **Order (user):** Sevens and the five-suit rummy come before the party games and the rest of Coming soon.
- **Sevens:** gallery pack `justcards.sevens` on `sevens@2` (format 1.6, approved 2026-12-26): `trump` "C", 7 of
  clubs first, other suits wait for the club of their rank both up and down, cards left score, to 25 points (the goal
  is our choice). A new template version because section 10 says new parts make one; 0.6.4 and older ask for an update.
- **Drag onto melds (Ladder Rummy):** a card, or the selected cards, dropped anywhere on a meld joins it (meldDrop in
  main.ts and TableView.kt, meldAt in table.ts and TableLayout.kt); the meld lights up; the selected goal dropped on
  the open table is laid down. The buttons stay. Any game with vars.groups melds gets it.
- **Magnifying glass:** button in the header (web and Android; beside the game name on a phone on its side), held and
  dragged; lens at 2.2x, drawn again rather than enlarged, setting "Magnifying glass" (on). Web fillLens in main.ts,
  Android ui/Lens.kt.
- **Join page:** Play solo, House of Cards and Deck builder are icon tiles above the help.
- **Updates on the first screen:** the app asks GitHub when it opens (at most every 12 hours, core UpdateCheck; silent
  without internet) and HomeScreen shows UpdateCard: Update, Not now (three days), What's new. Not while hosting. Setting
  "Look for updates when the app opens" (on). Replaces the old default of checking only when tapped; README's privacy
  section says so. People on 0.6.4 or older only get this once they have the version that brings it.
- **Five-suit rummy:** docs/five-suits-draft.md, three questions. Art prototype tools/make-star-courts.py.
- **Decks by number of players:** only Golf adds a deck (from 5). Ladder Rummy is always two decks and four jokers, 2 to 6
  players. Offered: up to 10 players, with a third deck from 7. Waiting for the user.
- Tests: core BeatingSevensTest, app MeldsAndLensTest, tools/webtest/melds.py (devhost 8091, about 20 seconds).
- Checklist: (1) Android host: Ladder Rummy, drag a card onto each kind of meld, and two selected cards; (2) the same as a
  web guest and an Android guest; (3) hold and drag the glass upright, on its side and on the tablet: sharp, clear of the
  hand, no card moves; (4) turn it off in Settings; (5) import Sevens and play a round; (6) join page on the iPhone;
  (7) the update card can only be seen in full once there is a release newer than the installed app.

### Second round, 2026-12-26 (after the user played Sevens on the S24): released in v0.6.5
- **Sevens** (pack version 2): cards left cost their value (ace 1, number cards their number, J Q K 10), game over at
  100, lowest wins. New `score.values` in `sevens@2`. Format 1.6 approved by the user.
- **Magnifying glass:** at the start of the bottom toolbar (in the rail of a phone on its side, above the menu button).
  Above the finger wherever that fits; near the top it gets lower and glides beside the finger instead of hopping
  (LensState.place / main.ts lensRect, checked for jumps by MeldsAndLensTest and melds.py).
- **Ladder Rummy, 2 to 10 players:** a third deck and two more jokers from seven. When melds get narrower than 48 dp
  they fold: a set to one card with "7 ×4", a run to its ends with "4–9" (vars `labels`, MELD_FOLD, MELD_SHOW). Holding any
  meld opens it large, sliding opens the next, letting go closes it (MeldPeek / openMeld). With a big group on a
  small screen the other seats are only name and card count (vars `layout` = "melds", TableAreas.slim).
- **New table = the games list** on Android (HostTable.choosing, pick, clearTable). Closed, it leaves a Choose a game
  button. Free play is last in the list. Nearby phones now see the real game name (it always said Free play).
- **Update from a phone nearby** on the first screen, no internet needed (Updater.checkNearby, UpdateCard): offered when a
  host found on the network has a newer version, also when the table can't be joined because of it. The other way round
  is planned after 5-Star Rummy: when a phone at the table or nearby is newer, the host's Settings (only there, nothing
  pops up) offers "Update from Sam's phone", and waits until the game is over. The newer phone serves its APK while the
  app is open; the table is saved and reopens after the update.
- **Five-suit deck:** five colors by default there, name 5-Star Rummy (approved 2026-12-26). The plan is
  approved and ready to build (docs/five-suits-draft.md): one real card per meld, people make their own melds.
- **Known, older:** Palace, five players, 360 x 640, before play: my table cards are 29.6 px, the check wants 30.
- **To test:** (1) Sevens scores over a few rounds; (2) the glass, upright and on its side, up to the top edge; (3) Ladder
  Rummy with 8 to 10 (computer players): folded melds, hold, slide, drop a card on one; (4) End game and a new table open
  the list, Free play from it still works; (5) Stop hosting goes home without the list flashing up.

## 5-Star Rummy: built 2026-12-26, played on the S24, committed but not pushed (goes out with 0.6.6)
Spec: [five-suits-draft.md](five-suits-draft.md); format 1.7, [jcdx-format.md](jcdx-format.md) section 13.14.
- **Fifth suit:** `Suit.STARS` ("T"), protocol 6 (older Android guests are asked to update). `Suit.standard` is the four
  suits every older game means; `Suit.code` is a suit's letter (the name's first letter is S for both spades and stars).
  Always purple (`fourColor.T`); a five-suit table (`vars.suits` = "five") shows five colors whatever the setting.
  Courts: `tools/make-star-courts.py`, run after make-courts.sh.
- **`rummy@1`:** core `pack/RummyTemplate.kt`. `Melder.plan` finds the cheapest way to leave every subset of a hand (at
  most 14 cards) and serves computer players, hints and Go out. Pack `justcards.five-star-rummy`, tools/make-family-packs.py.
- **Melds stay in the hand**, known only to their owner: vars `mine:<id>` are taken out in `PackRummyGame.view`, which
  sends the viewer their own as `mine`; Views sends no card count for a move within someone else's hand. Clients outline
  them in two alternating colors. Making one is a move from hand to hand (option Meld, or selected cards dropped on the
  open table); Split takes it apart. Allowed out of turn too.
- **Wild cards** are amber, the same in every theme (`wildCard` in design/themes.json, Android `CardPainter.wild`). A star
  badge was tried first: hidden at the top right of a fanned hand, then under the suit. The amber keeps clear of the
  courts' lemon yellow and a contrast of 3 or more with all five suits.
- **Midnight and Ember** have white cards on a dark table and got the pale suit colors for dark cards; both clients now
  choose by the card's own color.
- **Checked:** RummyTemplateTest (plan against trying everything, last turns, leaving, whole games with 2 to 7, a game
  played by following the hints), tools/webtest/rummy.py on four screens.
- **Selecting a card** that had just moved (drawn, melded) drew it above its neighbors while it slid up, because it still
  counted as flying. A card now flies only until it lands in its new place (`landed` in TableView.kt).
- **Smoothness** (S24, 120 Hz, `dumpsys gfxinfo`): late frames went from 7.8% to 3.4% and the slowest 1% from 129 to 36 ms
  after computer players moved off the main thread (HostTable `botMove`) and out of a debug build. What was left
  (`framestats`): the hint's badge never stopped, so the whole table was painted 120 times a second. `MorphBadge` now
  moves for a second and a half and rests, and each card's artwork is kept as a picture (`CompositingStrategy.Offscreen`, not
  while the lens is up). Measured after that (badge still at five
  seconds): 1.4% late, slowest 1% 26 ms. For testing on a phone use `:app:assemblePreview`: optimized like a
  release, installs over the debug app and keeps its data.
- **Four and five colors everywhere:** courts JD4 ... KC4 (blue diamonds, green clubs) from tools/make-star-courts.py, and
  suit symbols in the hint, buttons, status line and app messages (`ui/SuitText.kt`, `web/src/suits.ts`), in a shade with
  a contrast of 3 or more. Only with a five-suit deck or the four-color setting; other games are unchanged.
- **To test:** (1) import the pack and start it with computer players; (2) Meld, Split, adding a card, dropping selected
  cards on the table; (3) going out, last turns, the scoresheet in the players panel; (4) a late round with 12 or 13
  cards on a phone; (5) an iPhone guest; (6) are people happier making their own melds, or should the app do it?
