# Progress

## Phase 0: Foundations and risk tests (done, pending your sign-off)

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
- Host screen off with the locks off: `python3 spike/tools/screenoff_test.py <host-ip> 600` from the laptop.
- Video wake fallback.

### Next
Phase 1 starts by deleting the `spike` module (it stays in git history) and copying what it proved into `app` and `web` as the real thing.
