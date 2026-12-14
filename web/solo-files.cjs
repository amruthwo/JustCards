// SPDX-License-Identifier: GPL-3.0-or-later
// Writes docs/play/files.json: every file of solo play, so the page can have the service worker keep them all for
// offline play (web/src/solo-setup.ts).
const fs = require("fs"), path = require("path");
const root = path.join(__dirname, "..", "docs", "play");
// Added to a home screen from here, the app also covers the join page one level up (Join a game): inside its scope,
// iOS and Android keep it full screen instead of opening a browser view with an address bar.
const mf = path.join(root, "manifest.webmanifest");
const m = JSON.parse(fs.readFileSync(mf, "utf8"));
fs.writeFileSync(mf, JSON.stringify({ ...m, scope: "../", start_url: "./" }, null, 2) + "\n");
const out = [];
(function walk(d) {
  for (const e of fs.readdirSync(d, { withFileTypes: true }).sort((a, b) => a.name.localeCompare(b.name))) {
    const p = path.join(d, e.name);
    if (e.isDirectory()) walk(p); else if (e.name !== "files.json") out.push(path.relative(root, p).split(path.sep).join("/"));
  }
})(root);
fs.writeFileSync(path.join(root, "files.json"), JSON.stringify(out) + "\n");
