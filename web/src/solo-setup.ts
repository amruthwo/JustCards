// SPDX-License-Identifier: GPL-3.0-or-later
// Runs before main.ts in the solo build: tells it to use the in-page table, and keeps the page working offline.
import { LocalConnection } from "./local";

(globalThis as { jcLocal?: typeof LocalConnection }).jcLocal = LocalConnection;
document.documentElement.classList.add("solo");
// The site's service worker (docs/sw.js) caches what this page loads, so it opens without internet next time.
// Once it's running, fetch every file of solo play (files.json) one by one in the background so all of them,
// tarot pictures included, are there offline. Only this page does it: the join page stays light.
if ("serviceWorker" in navigator) {
  navigator.serviceWorker.register("../sw.js", { scope: "../" }).catch(() => {});
  navigator.serviceWorker.ready.then(async () => {
    if (!navigator.onLine) return;
    try {
      const files = (await (await fetch("files.json", { cache: "no-cache" })).json()) as string[];
      const cache = await caches.open("jc-play");
      for (const f of files) if (!(await cache.match(f))) await cache.add(f).catch(() => {});
    } catch { /* offline, or the list is missing: the pages visited are still cached */ }
  });
}

// The first-visit name box: there is no table to join here.
const nameTitle = document.querySelector("#nameForm h2");
if (nameTitle) nameTitle.textContent = "What's your name?";
const nameGo = document.querySelector("#nameForm button[type=submit]");
if (nameGo) nameGo.textContent = "Play";
document.title = "Just Cards: play solo";

// A way back to the join page, for playing with friends on a host's Wi-Fi: in the header, next to Settings.
const join = document.createElement("a");
join.id = "joinLink";
join.href = "../";
join.textContent = "Join a game";
join.title = "Join a game on a host's phone";
document.getElementById("settingsBtn")?.before(join);
