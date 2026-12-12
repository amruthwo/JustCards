# Platform findings (Phase 0)

What the Phase 0 spike and desk research found about the platform limits in the plan. Each row says how it was
established: **measured** (the spike on a real device), **desk** (documentation or existing code), or
**pending** (needs the device tests in `docs/PROGRESS.md`).

Last updated: 2026-12-11. Device results so far are from a smoke test with the Galaxy S24 Ultra as host and this
Linux laptop as guest. The iPhone, hotspot and second-Android results are still to come.

## Summary

| Question | Status | Answer so far |
|---|---|---|
| Can an Android phone serve the web app and a WebSocket? | measured (S24 Ultra, Android 17) | Yes. Ktor 3.6 CIO in a foreground service. Laptop round trip 14 to 30 ms. |
| Android 17 local network permission | measured + desk | Required to **accept** connections and to advertise with NSD. Without it, NSD registration fails with "Missing local network permission" and incoming requests time out. |
| Foreground service type for hosting | measured | `connectedDevice` is accepted on Android 17. It has no daily time limit, unlike `dataSync`. |
| Stable host name (`justcards.local`) | measured on Linux; iPhone pending | The spike's own mDNS responder answers, and the laptop resolves and loads `http://justcards.local:8080`. |
| iPhone joins over Wi-Fi | pending | |
| iPhone joins over a hotspot (no internet) | pending | Three hotspot types to compare: Wi-Fi Direct, local-only, and the phone's own. |
| WebSocket after lock/unlock and backgrounding | pending | The page measures offline gaps, time back online after unlock, and dead sockets. |
| Home screen icon | pending | Manifest, `apple-touch-icon` and standalone meta tags are served. |
| Sound, haptics, motion, wake lock over plain HTTP | pending | The page detects each feature and records results by hand. |
| Discovery between two Android phones | pending | NSD and UDP broadcast are compared side by side, with time to first sighting. |
| HTTPS (GitHub Pages) version | desk; device tests pending | See below. Safari blocks a secure page from talking to the phone; Chrome may allow it after a prompt. |

## Measured so far

**Host: Galaxy S24 Ultra (SM-S928U1), Android 17, API 37. Guest: Linux laptop on the same home Wi-Fi.**

- **Spike app:** builds with AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00 and Ktor 3.6.2, with min SDK 29 and target SDK 37.
- **Foreground service:** starts with type `connectedDevice` (`types=0x10`). The app declares `CHANGE_WIFI_STATE` and `CHANGE_NETWORK_STATE` as prerequisites.
- **Before the local network permission was granted:**
  - The server bound port 8080.
  - NSD registration failed with "Missing local network permission".
  - A request from the laptop returned nothing within 5 s.
- **After granting:**
  - `/info` answered in 15 to 35 ms.
  - The page loaded.
  - The WebSocket upgraded and three app-level pings came back in 14, 29 and 15 ms.
  - Reports were stored and `/results.json` downloaded.
  - This matches Android's documentation: accepting an incoming TCP connection needs the permission, and a blocked connection looks like a timeout, not an error.
- **mDNS host name:**
  - The spike's own responder shares UDP 5353 with the system and answers `justcards.local`.
  - `getent hosts`, `avahi-resolve` and `curl http://justcards.local:8080/info` on the laptop all reached the phone.
- **Browser:** headless Chromium loaded the test page with no script errors and connected in about 1 s.
- **APK sizes:**
  - Release app with the bundled web placeholder: 2.3 MB (R8 on).
  - Spike debug APK with Ktor: 42 MB (no shrinking, so not representative).
  - The Ktor size cost in a minified release is still to be measured; see "Server library" below.

## Desk research

### Updates (from RoadTripHero and Slackr)

Both apps share one `Updater`; Slackr's is the newer version.

- **From GitHub:**
  - Reads `GET https://api.github.com/repos/<repo>/releases/latest`.
  - Compares `tag_name` with `BuildConfig.VERSION_NAME`.
  - Picks the right APK asset for the flavor and CPU type.
  - Follows redirects by hand when downloading into `cacheDir/updates`.
- **From a nearby phone:** the peer's HTTP server serves `/version` (application ID, version name and code, CPU types) and `/apk` (its own installed APK). The guest checks `canUpdate()`: same application ID, newer version, compatible CPU type.
- **Installing:** `Intent.ACTION_INSTALL_PACKAGE` with a `FileProvider` URI and `REQUEST_INSTALL_PACKAGES`. Android itself refuses an APK signed with a different key.
- **What Just Cards should reuse:** the same structure, served by the host's existing server.
- **Changes the plan asks for:**
  1. Before installing, check the downloaded file with `PackageManager.getPackageArchiveInfo(..., GET_SIGNING_CERTIFICATES)`: package name, signer SHA-256 equal to our own, and `longVersionCode` greater than ours. That gives a clear message instead of a failed install.
  2. `ACTION_INSTALL_PACKAGE` is deprecated. `PackageInstaller` sessions are the supported route and allow progress and failure reasons. This was not tested in RTH or Slackr, so it needs device testing in Phase 5.
  3. `/version` should also include the protocol version, so a guest with an old protocol is offered the update (plan section 4).

### Android 17 local network permission

- **Who it applies to:** apps targeting API 37. Below that, apps with `INTERNET` get a temporary implicit grant.
- **What needs it:** accepting incoming TCP, outgoing TCP and sending UDP on the local network.
- **One exception:** connections to addresses found through `NsdManager` resolution do not need it. That doesn't help a host, which must accept connections.
- **How it fails:** usually a timeout, not an explicit error.
- **Plan:** ask before hosting or joining, explain why, and if denied, show what won't work and a button to settings. The spike shows what happens on denial (test checklist item P2).

### Sideloading and developer verification

- **Timeline:** Google says protections began on 30 September 2026 in some regions and roll out globally during 2027. Press reports say the worldwide expansion starts in January 2027. Google's own pages don't give the month.
- **Unverified apps:** a user can allow them through an advanced flow (for 7 days or indefinitely), with an "unverified developer" warning. The one-time 24-hour wait comes from press reports; I didn't find it in Google's own documents.
- **ADB:** installing over adb keeps working.
- **Plan:** unchanged. Document the steps in the install guide and the offline-update screen, and check again when the global rollout starts (plan section 12.5).

### HTTPS version on GitHub Pages (plan note 13.3)

What a page at `https://amruthwo.github.io/JustCards/` can and cannot do:

- **It can be installed and opened offline.** Over HTTPS it gets a service worker, so after one visit online it can be added to the home screen and opened with no network. Solo games can run entirely on the device, with `core` compiled to JavaScript. The `core` module already builds and passes its tests for JS, and the seeded shuffle gives identical results on JVM and JS.
- **It cannot talk to the phone in Safari.** A secure page may not `fetch()` or open a `ws://` connection to a plain-HTTP address; that is mixed content. WebKit has no exception for the local network. So on iPhone, a Pages app cannot be the multiplayer client.
- **Chrome may allow it after a prompt.** Chrome's Local Network Access lets a secure page reach a private IP or a `.local` name over plain HTTP once the user allows "local network access". `fetch()` also needs `targetAddressSpace: "local"` for other names. This could help Android Chrome and desktop Chrome, but not iPhone.
- **It can always navigate to the phone.** Opening `http://192.168.x.y:8080/` as a full page from a secure page is allowed. A Pages app could be a launcher: enter a code, then open the game on the phone. Still to test on iPhone: whether the home screen app stays in its own window or switches to Safari (checklist item H5).

The spike's HTTPS test page (`docs/pages-test/`) checks each of these points on real devices.

## Proposals waiting on the device tests

1. **A stable address for home screen icons.**
   - Problem: an icon saved from `http://192.168.1.24:8080` stops working when the host's address changes.
   - Option A: the `justcards.local` name. Works if iPhones resolve the spike's mDNS answer (checklist item W4). It only works when one game is hosted on the network; two hosts would both claim the name, so the real app would use `justcards-<word>.local` or fall back to the address.
   - Option B: a Wi-Fi Direct hotspot is always `192.168.49.1`. An icon saved on the host's own hotspot keeps working on that hotspot.
   - Option C: a Pages launcher (see above).
2. **A 6-digit code that also finds the host (plan note 13.1).**
   - Problem: on a typical network the code can't help a home screen app find the host. A browser can't search the network, and a dead saved address goes nowhere.
   - Proposal: if the host is on a `192.168.a.b` network (home routers, Samsung and Pixel hotspots, Wi-Fi Direct), the code can carry `a` and `b`: `a*256+b` is at most 65535, which leaves one digit for a checksum. A launcher page, or the spike page on another host, can turn the code into the address and open it.
   - Other address ranges (`10.x`, `172.20.10.x` on iPhone hotspots) would still need the QR code or link.
   - This affects the join protocol, so it's a decision for you after testing.
3. **Server library.**
   - Ktor works and is pleasant to use.
   - Slackr's own small HTTP and WebSocket server (`core/net/HttpServer.kt`, about 280 lines, no dependencies) is already proven on these phones.
   - Next step: measure Ktor's size in a minified release in Phase 2, and keep Ktor unless it adds more than about 2 MB or misbehaves.

## Device results

Filled in from `/results.json` downloads and the checklist in `docs/PROGRESS.md`.

| Test | S24 Ultra | Pixel 8 | S23 | Tab S9 Ultra | SM-P200 | iPhone 15 Pro | Laptop |
|---|---|---|---|---|---|---|---|
| Joins over home Wi-Fi (QR / link) | host | | | | | | yes |
| Joins over Wi-Fi Direct hotspot | host | | | | | | |
| Joins over local-only hotspot | host | | | | | | |
| Joins over the phone's own hotspot | host | | | | | | |
| `justcards.local` resolves | host | | | | | | yes (Linux) |
| Back online after unlock (10 s / 2 min) | | | | | | | |
| Back online after background (30 s / 5 min) | | | | | | | |
| Dead sockets after unlock | | | | | | | |
| Buzz received while locked, shown on unlock | | | | | | | |
| Web Audio beep / with silent switch / audioSession | | | | | | | |
| Vibrate / switch haptic | | | | | | | |
| Motion events / shake | | | | | | | |
| Wake Lock API / video fallback | | | | | | | |
| Home screen icon, standalone, after address change | | | | | | | |
| NSD discovery time | | | | | | | n/a |
| UDP broadcast discovery time | | | | | | | n/a |
| Server stays up with host screen off (locks on / off) | | | | | | | n/a |
| HTTPS page: fetch / LNA fetch / ws / img / navigation | | | | | | | |
| HTTPS page: installs, opens offline | | | | | | | |

## Plan adjustments

To be written after the device tests. Expected candidates:

- Target SDK 37 from the start, with a local network permission screen (already in the spike).
- Use `connectedDevice` for the foreground service type.
- Decide on a stable address (`.local` name, Wi-Fi Direct `192.168.49.1`, address-encoding code).
- Reshape the plan's "hosted HTTPS solo version" (Phase 9) depending on the HTTPS results.

## Sources

- [Android local network permission](https://developer.android.com/privacy-and-security/local-network-permission)
- [Android developer verification](https://developer.android.com/developer-verification) and [Google's March 2026 post](https://android-developers.googleblog.com/2026/03/android-developer-verification.html)
- [Digital Trends on the January 2027 expansion](https://digitaltrends.com/phones/google-to-make-sideloading-harder-android-developer-checks-january)
- [Chrome Local Network Access guide](https://developer.chrome.com/docs/modern-web-guidance/guides/security/local-network-access), [launch post](https://developer.chrome.com/blog/local-network-access), [MDN `targetAddressSpace`](https://developer.mozilla.org/docs/Web/API/Request/targetAddressSpace)
- [Blink intent to ship: local network access restrictions](https://groups.google.com/a/chromium.org/g/blink-dev/c/cwu_RUmBpzY/m/JWenvGViCAAJ)
