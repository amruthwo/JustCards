# Progress

## Phase 0: Foundations and risk tests (in progress: round 1 tested, round 2 pending)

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

**Round 2: about 15 minutes.** Install the new JC Spike on the S24 Ultra (host) and the Pixel 8. On the host: **Ask for permissions**, then **Start hosting**. The 8 tests are independent; skip any you can't do. When done, send me the host's results file (section 7, **Share results file**) and the two screenshots from test 2.

1. **Host screen off.**
   - Open the game on the laptop (type the address from host section 3).
   - Press the host's power button so the screen goes off, wait 5 minutes, then look at the laptop page. Note "Connects / disconnects".
   - Then on the host, turn off **Hold wake + Wi-Fi locks** and repeat.
2. **Finding games (Pixel 8).**
   - Pixel on the same Wi-Fi. JC Spike, **Ask for permissions**, section 6, **Search**. Wait 20 s and take a screenshot of section 6.
   - Then on the host tap **Wi-Fi Direct** (section 4). Scan its Wi-Fi code with the Pixel to join, then **Search** again and take a second screenshot.
3. **Other hotspots (iPhone).** On the host tap **Local-only** and scan both codes with the iPhone (Wi-Fi first, then **Next: game code**). Does the page say "connected"? Then try the same with the host's regular hotspot from Settings, using its address chip in section 3.
4. **Permission denied.**
   - On the host: Settings, Apps, JC Spike, Permissions, Nearby devices, **Don't allow**.
   - In JC Spike: **Stop hosting**, then **Start hosting**. Does the laptop page still load? Type what you saw in the page's Notes box.
   - Allow the permission again afterwards.
5. **iPhone reconnect fix.** In Safari open the game. Lock the iPhone for 3 minutes, unlock: the top pill should say "connected" within a second or two. Repeat once.
6. **Home screen icon by name.**
   - On the host, section 3, pick the chip **mDNS name: justcards.local** and scan it with the iPhone.
   - Share, Add to Home Screen, open the icon.
   - Then start the host's Wi-Fi Direct hotspot, join it on the iPhone (Wi-Fi code), and open the same icon again. Does it load?
7. **Sound and feel (iPhone).** For each, tap the button, then tap **Worked** or **Didn't**:
   - Sound: the four beep rows. Flip the silent switch on for rows 2 and 3.
   - Haptics: tap the switch.
   - Keep screen awake: video fallback **Start**, then leave the phone untouched past its auto-lock time.
8. **Two windows (tablet).** Open the game in a Chrome tab and in the installed app at the same time. One should say "open in another tab or window". Tap that message: it takes the seat back.

### Next
After the tests: fill in `docs/platform-findings.md`, adjust the plan, then delete the `spike` module (it stays in git history).
