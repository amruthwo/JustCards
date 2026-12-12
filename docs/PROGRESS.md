# Progress

## Phase 0: Foundations and risk tests (in progress: waiting on device tests)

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

### Device test checklist (Phase 0 spike)

Install JC Spike on the S24 Ultra (host) and a second Android phone (Pixel 8 or S23). Everything a browser does is reported to the host automatically. Download the results at the end: on the host, section 7, **Share results file**, or from a laptop `curl -O http://<host>:8080/results.json`.

The **Worked / Didn't** buttons on the test page record what only you can observe (sound heard, vibration felt).

**P: permissions and hosting (host phone)**
- [ ] P1. Open JC Spike, tap **Ask for permissions**, grant all, **Start hosting**. The notification "JC Spike is hosting" appears.
- [ ] P2. Denial test: Settings, Apps, JC Spike, Permissions, set Nearby devices to Don't allow. Stop and start hosting, try joining from the iPhone. Note what you see, then allow it again.

**W: joining (iPhone 15 Pro, then the others)**
- [ ] W1. Home Wi-Fi: scan the QR in section 3 with the iPhone camera. The page opens and the top pill says "connected".
- [ ] W2. Share link (section 3) by text message to the iPhone and open it.
- [ ] W3. Type the 6-digit code in "Room code" and tap Check.
- [ ] W4. In section 3 pick the chip **mDNS name: justcards.local**. Scan it with the iPhone, then with an Android phone and a laptop. Does it load?
- [ ] W5. Wi-Fi Direct hotspot: section 4, **Wi-Fi Direct**, scan the Wi-Fi code with the iPhone, then **Next: game code** and scan that. Does the iPhone stay on a network with no internet? Does a "no internet" banner or captive sheet appear?
- [ ] W6. Same with **Local-only**.
- [ ] W7. Same with the phone's own hotspot (Settings), using its address chip in section 3.

**C: connection survival (on the iPhone, then an Android guest), page open over home Wi-Fi**
- [ ] C1. Lock for 10 s, unlock. Note "Back online after visible".
- [ ] C2. Lock for 2 min, unlock.
- [ ] C3. Switch to another app for 30 s, come back.
- [ ] C4. Switch away for 5 min, come back.
- [ ] C5. Host taps **Buzz everyone** while the page is open: sound, shake and flash?
- [ ] C6. Lock the iPhone, host taps Buzz, unlock. Was anything shown or heard?
- [ ] C7. Repeat C1 and C3 with the page opened from the home screen icon.

**F: features (each browser)**
- [ ] F1. Sound: the three beep tests, including with the silent switch on.
- [ ] F2. Haptics: Vibrate (Android), and tap the switch (iPhone).
- [ ] F3. Motion: Enable motion, then shake.
- [ ] F4. Wake: start the Wake Lock API test, leave the phone untouched past auto-lock. Repeat with the video fallback.
- [ ] F5. Your-turn effect and Full screen.

**H: home screen and HTTPS**
- [ ] H1. iPhone: Share, Add to Home Screen. Check the icon and name, then open it. The flags line says "standalone".
- [ ] H2. Android Chrome: Add to home screen. Same checks.
- [ ] H3. Change the host's address (switch the host to a hotspot or another network), then open the H1 icon again.
- [ ] H4. Section 8 **Open HTTPS test** (or host section 3, **Share HTTPS test**). Tap **Run tests**, then record the results by hand.
- [ ] H5. Add the HTTPS test to the home screen, open it, tap **Open the game**. Does it stay in the app window? Then airplane mode: does the icon still open?
- [ ] H6. Tap **Send results to the phone** on the HTTPS test.

**D: discovery (second Android phone, same Wi-Fi as the host)**
- [ ] D1. Second phone: JC Spike, grant permissions, section 6, **Search**. Note how long NSD and UDP each take.
- [ ] D2. Same with the second phone on the host's Wi-Fi Direct hotspot, then the local-only hotspot.
- [ ] D3. Tap a found entry: the page opens in the browser.

**S: server with the host screen off**
- [ ] S1. With a guest connected, turn the host's screen off for 5 min. Does the guest stay connected?
- [ ] S2. Same with **Hold wake + Wi-Fi locks** turned off.

**Placeholder app**
- [ ] A1. Install `app-release.apk`. The Just Cards icon is on the felt green, the themed icon looks right, and the placeholder screen opens.

### Next
After the tests: fill in `docs/platform-findings.md`, adjust the plan, then delete the `spike` module (it stays in git history).
