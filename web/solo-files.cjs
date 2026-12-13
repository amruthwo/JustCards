// SPDX-License-Identifier: GPL-3.0-or-later
// Writes docs/play/files.json: every file of solo play, so the page can have the service worker keep them all for
// offline play (web/src/solo-setup.ts).
const fs = require("fs"), path = require("path");
const root = path.join(__dirname, "..", "docs", "play");
const out = [];
(function walk(d) {
  for (const e of fs.readdirSync(d, { withFileTypes: true }).sort((a, b) => a.name.localeCompare(b.name))) {
    const p = path.join(d, e.name);
    if (e.isDirectory()) walk(p); else if (e.name !== "files.json") out.push(path.relative(root, p).split(path.sep).join("/"));
  }
})(root);
fs.writeFileSync(path.join(root, "files.json"), JSON.stringify(out) + "\n");
