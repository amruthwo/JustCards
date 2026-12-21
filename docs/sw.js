// SPDX-License-Identifier: GPL-3.0-or-later
// Keeps the launcher, the deck builder, the gallery and solo play working offline (at a campsite, on the host's Wi-Fi
// with no internet). Network first so updates arrive when online; the caches when there is no internet. Solo play
// fills its own cache "jc-play" with all its files (web/src/solo-setup.ts). Bump CACHE on changes.
const CACHE = "jc-launcher-v5";
const KEEP = [CACHE, "jc-play"];
const FILES = ["./", "./index.html", "./launcher.js", "./manifest.webmanifest", "./icons/icon-192.png", "./icons/icon-512.png", "./icons/apple-touch-icon.png", "./icons/favicon-32.png", "./icons/logo.png"];
self.addEventListener("install", (e) => { e.waitUntil(caches.open(CACHE).then((c) => c.addAll(FILES))); self.skipWaiting(); });
self.addEventListener("activate", (e) => {
  e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => !KEEP.includes(k)).map((k) => caches.delete(k)))));
  self.clients.claim();
});
self.addEventListener("fetch", (e) => {
  const url = new URL(e.request.url);
  if (url.origin !== location.origin || e.request.method !== "GET") return;
  const play = url.pathname.includes("/play/");
  // Pages and their data (index.json and the like) are checked with the server every time ("no-cache": a quick
  // "not modified" when nothing changed), so an update shows on the next visit, not after the browser's 10 minutes.
  const fresh = e.request.mode === "navigate" || /\.(html|json|js|css)$/.test(url.pathname) || url.pathname.endsWith("/");
  e.respondWith(fetch(e.request, fresh ? { cache: "no-cache" } : {}).then((r) => {
    if (r.ok) { const copy = r.clone(); caches.open(play ? "jc-play" : CACHE).then((c) => c.put(e.request, copy)).catch(() => {}); }
    return r;
  }).catch(() => caches.match(e.request, { ignoreSearch: true })));
});
