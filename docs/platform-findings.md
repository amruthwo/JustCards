# Platform findings (Phase 0)

What the Phase 0 spike and desk research found about the platform limits in the plan. Each row says how it was
established: **measured** (the spike on a real device), **desk** (documentation or existing code), or
**pending** (needs the device tests in `docs/PROGRESS.md`).

Last updated: 2026-12-11, after two rounds of device tests.

**Round 1 devices:**
- Host: Galaxy S24 Ultra (Android 17).
- Guests:
  - iPhone 15 Pro (iOS 27.2; Safari's user agent still says "iPhone OS 18_7")
  - this Linux laptop (Chrome 158)
  - a Samsung tablet in Chrome 159, almost certainly the Tab S9 Ultra (2960 x 1848 screen, touch)
- Data: 214 reports from the host's `results.jsonl`, plus four HTTPS-page reports.

**Round 2:**
- discovery from the Tab S9 Ultra (SM-X910, Android 17), standing in for the Pixel 8
- the permission-denial test
- the host's screen off, tested by you, then reproduced over adb with the laptop as guest
- iPhone sound and haptics, reported by you
- the two-windows fix, on desktop and tablet

**Still untested** (none blocks Phase 1; they move to the Phase 1 checklist):
- the iPhone reconnect fix after a long lock
- an iPhone home screen icon saved from `justcards.local`, after an address change
- the local-only and regular hotspots with an iPhone
- the host's screen off with its wake and Wi-Fi locks turned off
- the video wake fallback

## Summary

| Question | Answer | How established |
|---|---|---|
| Android serves the web app and a WebSocket | **Yes.** Ktor 3.6 CIO in a foreground service. Round trip 9 to 50 ms on home Wi-Fi. | measured |
| Android 17 local network permission | **Required** to accept connections and to advertise with NSD. Without it, NSD fails ("Missing local network permission") and requests time out. | measured + docs |
| Foreground service type | `connectedDevice` accepted on Android 17. No daily time limit. | measured |
| iPhone joins over home Wi-Fi | **Yes**, by QR and by link. Code check works. | measured |
| iPhone joins the host's Wi-Fi Direct hotspot (no internet) | **Yes**, at the fixed address `192.168.49.1`. | measured |
| iPhone opens `http://justcards.local:8080` | **Yes.** The spike's mDNS answer works on iPhone, Linux and Chrome. | measured |
| WebSocket after lock or app switch (iPhone) | **Always dies while hidden.** Back online **36 to 181 ms** after the page is visible again, once the page detects it. Messages sent while away are lost. | measured |
| Stuck connection after long background (iPhone) | **Bug found and fixed in the spike.** Two returns took 75 to 77 s to reconnect. | measured |
| Same browser, two windows | **Bug found and fixed.** The two windows kept kicking each other off (about 200 reconnects in a minute). Fix confirmed on desktop and tablet. | measured |
| Discovery between two Androids | **Works.** Home Wi-Fi: **NSD 35 to 162 ms, UDP broadcast 0.8 to 0.9 s.** Both also find the host on its Wi-Fi Direct hotspot. | measured (round 2) |
| Local network permission denied | The other Android **can't find** the host. Android **kills the host app** when the permission is revoked. | measured (round 2) |
| Host with its screen off | **Stays reachable.** Over adb: 8 min screen off, through light idle, answering every second (locks on). The drop in your test came from the **guest** tablet's page going to sleep. | measured (round 2) |
| iPhone sound and haptics | Beeps work. The `<input switch>` trick gives a haptic tick. `navigator.vibrate` doesn't exist. | reported (round 1 and 2) |
| "Your turn" buzz | Arrives instantly while the page is visible. Lost while locked, because the socket is dead. | measured |
| iPhone home screen icon | **Works**, opens standalone. Has **its own storage**, separate from Safari and from other icons. | measured |
| iPhone over plain HTTP | No wake lock, **no motion events at all**, no vibration, no service worker, no `crypto.randomUUID`, no share sheet, no clipboard. Web Audio and `audioSession` exist. | measured |
| Android tablet Chrome | Sends a **desktop Linux user agent**. Vibration and full screen available. | measured |
| HTTPS page (GitHub Pages) on iPhone | Installs, **opens offline**. **Cannot** fetch, WebSocket or even load an image from the phone. **Can** navigate to the phone, and the page **stays inside the home screen app**. | measured |
| HTTPS page in desktop Chrome | After the local network prompt, plain `fetch`, **WebSocket** and images to the phone **all work**. | measured |

## Round 1 details

### Connections on iPhone
- **What happens on lock or app switch:** every time (four times in Safari, five from the home screen icon), the socket was dead when the page came back. iOS doesn't close it cleanly; it just stops answering.
- **Recovery:** the page notices within 4 s (no reply to a ping) or straight away on `visibilitychange`, then reconnects in 36 to 181 ms. That was true after 4.5 s, 9 s, 55 s and 57 s away. Reconnecting quickly on return works.
- **Lost messages:** 38 host messages were missed during one home-screen session. **The host must resend the full game state on every reconnect**; it can't rely on a message stream.
- **The 75-second bug:**
  - iOS ran the page's timer for a moment while it was hidden. The page started a new connection, and iOS then froze that connection half-open.
  - On return, the page waited on it until iOS gave up, 75 to 77 s later.
  - Fix in the spike: abandon any attempt not open within 3 s, never start reconnecting while hidden, and always start fresh when the page becomes visible. **Rule for the real client:** reconnect only while visible, with a short connect timeout.
- **Buzz while locked:** never arrives. The host showed the buzz on screen when the page came back only because the test sent it again by hand.
- **Plan impact:** for a "your turn" alert while the phone is locked, iPhones need something outside the web page. Nothing in a plain-HTTP page can do it. Realistically, it's the host phone's sound and the table saying "your turn". Web notifications exist only in the home-screen app (`Notification` present), and only over HTTPS with a service worker. That doesn't apply to the phone-served page.

### Two windows of one browser
- On the tablet, the installed Chrome app and a Chrome tab shared one browser ID (on Android they share storage). Each new connection replaced the other, the replaced one reconnected, and so on.
- Fix in the spike: the server closes the replaced socket with code 4000 ("replaced"). That window then stops and shows "open in another tab or window, tap to use it here".
- **Rule for the protocol:** a seat belongs to one connection. Taking it over is explicit, and the loser doesn't retry.

### Home screen
- **iPhone:** the icon opens standalone (no browser bars). The icon, name and theme colour come from the served `apple-touch-icon` and meta tags.
- **Storage:** each home-screen icon has **its own storage**. The Safari page, the first icon and a re-added icon all got different browser IDs. A profile (name, emoji) made in Safari won't be there in the icon.
  - Fix for the real client: put the profile in the link the icon is saved from, or ask once on first launch.
- **Address changes:** the saved address is fixed. Whether an icon still works after the host's address changes wasn't recorded (H3). The `justcards.local` name works on iPhone, so an icon saved from `http://justcards.local:8080/` should keep working on any network where the host runs. Round 2 confirms this.

### Hotspots and names
- **Wi-Fi Direct:** the iPhone joined the hotspot by its QR code and loaded the page from `192.168.49.1`. That address is always the same, and the name and password are ours to choose. This is better than the local-only hotspot's random name.
- **mDNS name:** `justcards.local` loaded on the iPhone. Of three loads, the first didn't get a WebSocket connection within its first minute; the later two connected in 40 to 64 ms. Round 2 checks this again.
- **Limit:** only one host per network can use the name. The real app should use the plain name when it's free, a suffixed name (`justcards-2.local`) when not, and always offer the numeric address as well.

### Round 2: discovery, permission, host screen off
- **Discovery:**
  - The Tab S9 Ultra on the same home Wi-Fi found the host by NSD in 35 ms and 162 ms (two searches), and by UDP broadcast in 768 ms and 871 ms. NSD is faster; UDP is a useful backup.
  - After the tablet joined the host's Wi-Fi Direct hotspot, both methods found `192.168.49.1`. Their timings (31 s, 55 s) include the manual Wi-Fi switch.
  - NSD reported the service "lost" during the switch and found it again on the new network. The real app must expect games to disappear and reappear when networks change.
- **Permission denied:**
  - With Nearby devices (which includes local network) set to Don't allow, the tablet couldn't find the host.
  - Revoking the permission while hosting **killed the host app** (`am_kill … permissions revoked`). Android always does this.
  - Plan: the host must save the game often enough to survive this, and explain the permission when it starts again.
- **Host screen off:**
  - You saw guests drop about 5 minutes after the host's screen went off, and faster with the locks off.
  - The host's log shows Android **did not kill or freeze** the host process.
  - The guest in that test was the Tab S9 Ultra's browser on the Wi-Fi Direct hotspot. Its page went hidden at 21:44:51, dropped at 21:44:56, kept failing while hidden, then froze. That is the guest sleeping.
  - Reproduced over adb with the laptop as guest (screen off for 8 min, wake and Wi-Fi locks on): the host answered every ping, including after the phone entered light idle at 22:05:31.
  - Caveats: wireless adb was connected, which may keep Wi-Fi more awake. My first test client didn't answer the server's keep-alive frames, so the server dropped it every 20 s, and it reconnected each time in 40 to 70 ms. `spike/tools/screenoff_test.py` fixes the client for the locks-off run.
  - **Rules for the real app:**
    - The host holds the wake and Wi-Fi locks while a game runs.
    - The host asks for the battery-optimization exemption, as Slackr does.
    - Guests reconnect when they wake up; the browser client already does.
    - Android guests should use the app, which can keep its own connection alive.

### Plain-HTTP abilities (iPhone vs. Android tablet vs. laptop)

| Feature | iPhone Safari | iPhone home screen | Tablet Chrome | Laptop Chrome |
|---|---|---|---|---|
| Secure context | no | no | no | no |
| Wake Lock | no | no | no | no |
| Motion events (`DeviceMotionEvent`) | **absent** | **absent** | absent | absent |
| Vibrate | no | no | yes | yes |
| Web Audio / `audioSession` | yes / yes | yes / yes | yes / no | yes / no |
| Full screen | no | (already) | yes | yes |
| Service worker | no | no | no | no |
| `crypto.randomUUID` / `crypto.subtle` | no / no | no / no | no / no | no / no |
| Notifications API | no | yes | yes | yes |

- **Shake to shuffle on iPhone web is impossible** over plain HTTP: the motion API isn't there at all. Buttons are required, as the plan already says.
- **IDs:** use `crypto.getRandomValues` for IDs (available without HTTPS), not `randomUUID`.
- **Unknown:** one iPhone page logged an opaque "Script error." I couldn't tell its cause from the data.

### HTTPS page (GitHub Pages)
- **iPhone:**
  - Added to the home screen and opened in airplane mode.
  - Every way of reaching the phone was blocked: `fetch`, `fetch` with `targetAddressSpace`, `ws://`, and an image.
  - "Open the game" loaded the phone's page **inside the home-screen app**, and "Send results" worked the same way.
- **Laptop Chrome 158:** after the local network permission, everything worked: plain fetch, fetch with `targetAddressSpace`, WebSocket and the image. It installed but didn't open offline on the first try; the service worker wasn't controlling the page yet on that visit.
- **Tablet Chrome 159:** installed and opened offline. The connection tests weren't run there.
- **Conclusion for note 13.3:**
  - A GitHub Pages app can be installed and work offline on every device, so solo games are possible everywhere.
  - On iPhone it can't talk to the host, but it can act as a **launcher**: enter a code or pick a recent game, and it opens the host's page inside the same app window.
  - In Chrome (Android, desktop, Chromebooks), the Pages app could talk to the host directly after the permission prompt. That's a possible later improvement, not a requirement.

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

## Decisions for the plan (proposed, see the plan's Phase 0 notes)

1. **Join addresses:** offer the IP address and `justcards.local` (or a suffixed name) in every QR code and link. Home screen icons should be saved from the name.
2. **Hotspot:** use the Wi-Fi Direct hotspot (fixed name and password, `192.168.49.1`) as the app's own hotspot. Support the phone's regular hotspot. Treat the local-only hotspot as a fallback.
3. **6-digit code that carries the address** on `192.168.a.b` networks (`a*256+b` plus a check digit):
   - Works with the Pages launcher and with any page already loaded from a host.
   - Needs your decision, because it fixes the code format.
4. **GitHub Pages app:**
   - Move a small Pages launcher earlier (Phase 2 or 5): install once, enter a code, open the game.
   - Keep offline solo play on Pages for Phase 9 as planned.
5. **Protocol rules from round 1:**
   - The host resends full state on every reconnect.
   - The client reconnects only while visible, with a 3 s connect timeout.
   - A seat has one connection; taking it over is explicit and the old one doesn't retry.
   - IDs come from `getRandomValues`.
6. **Hosting power:** hold the wake and Wi-Fi locks while a game runs, ask for the battery-optimization exemption, and save the game on every turn (Android kills the app if a permission is revoked).
7. **Server library:** keep Ktor for now. Measure its size in a minified release in Phase 2. Slackr's small server is the fallback.

## Sources

- [Android local network permission](https://developer.android.com/privacy-and-security/local-network-permission)
- [Android developer verification](https://developer.android.com/developer-verification) and [Google's March 2026 post](https://android-developers.googleblog.com/2026/03/android-developer-verification.html)
- [Digital Trends on the January 2027 expansion](https://digitaltrends.com/phones/google-to-make-sideloading-harder-android-developer-checks-january)
- [Chrome Local Network Access guide](https://developer.chrome.com/docs/modern-web-guidance/guides/security/local-network-access), [launch post](https://developer.chrome.com/blog/local-network-access), [MDN `targetAddressSpace`](https://developer.mozilla.org/docs/Web/API/Request/targetAddressSpace)
- [Blink intent to ship: local network access restrictions](https://groups.google.com/a/chromium.org/g/blink-dev/c/cwu_RUmBpzY/m/JWenvGViCAAJ)
