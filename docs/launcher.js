// SPDX-License-Identifier: GPL-3.0-or-later
// The Just Cards launcher on GitHub Pages: turns a 6-digit join code into the host phone's address and opens the
// game there, in the same window. It can't talk to the host itself (an HTTPS page may not reach plain-HTTP local
// addresses), so it only navigates. The code format mirrors core/.../JoinCode.kt; keep them in step.
"use strict";

const PORT = 8080;
const RANGES = [{ start: 65536, prefix: "172.20.10" }, { start: 65792, prefix: "10.0.0" }, { start: 66048, prefix: "10.0.1" }];
const DAMM = [
  [0, 3, 1, 7, 5, 9, 8, 6, 4, 2], [7, 0, 9, 2, 1, 5, 4, 8, 6, 3], [4, 2, 0, 6, 8, 7, 1, 3, 5, 9], [1, 7, 5, 0, 9, 8, 3, 4, 2, 6],
  [6, 1, 2, 3, 0, 4, 5, 9, 7, 8], [3, 6, 7, 4, 2, 0, 9, 5, 8, 1], [5, 8, 6, 9, 7, 2, 0, 1, 3, 4], [8, 9, 4, 5, 3, 6, 2, 0, 1, 7],
  [9, 4, 3, 8, 6, 1, 7, 2, 0, 5], [2, 5, 8, 1, 4, 3, 6, 7, 9, 0],
];
const damm = (digits) => [...digits].reduce((i, ch) => DAMM[i][ch.charCodeAt(0) - 48], 0);

/** The host address for a code (spaces and dashes ignored), or null if mistyped. */
function decode(code) {
  const d = code.replace(/[ -]/g, "");
  if (!/^\d{6}$/.test(d) || damm(d) !== 0) return null;
  const v = Number(d.slice(0, 5));
  if (v < 65536) return `192.168.${Math.floor(v / 256)}.${v % 256}`;
  const r = [...RANGES].reverse().find((x) => v >= x.start && v < x.start + 256);
  return r ? `${r.prefix}.${v - r.start}` : null;
}

/** The code for an address, or null. Only used by the self-test. */
function encode(ip) {
  const o = ip.split(".").map(Number);
  if (o.length !== 4 || o.some((x) => !(x >= 0 && x <= 255))) return null;
  let v;
  if (o[0] === 192 && o[1] === 168) v = o[2] * 256 + o[3];
  else {
    const r = RANGES.find((x) => x.prefix === o.slice(0, 3).join("."));
    if (!r) return null;
    v = r.start + o[3];
  }
  const body = String(v).padStart(5, "0");
  return body + damm(body);
}

if (typeof module !== "undefined") module.exports = { decode, encode };

if (typeof document !== "undefined") {
  const $ = (id) => document.getElementById(id);
  const store = (() => { try { localStorage.setItem("jc", "1"); return localStorage; } catch { return {}; } })();
  const input = $("code");
  const error = $("error");

  function go(host) {
    store.jcLastHost = host;
    $("going").textContent = `Opening the game at ${host}…`;
    location.href = `http://${host}:${PORT}/`;
  }

  function join(e) {
    if (e) e.preventDefault();
    const host = decode(input.value);
    if (!host) { error.textContent = "That code doesn't look right. Check the six digits on the host's screen."; return; }
    error.textContent = "";
    store.jcLastCode = input.value.replace(/\D/g, "");
    go(host);
  }

  $("form").addEventListener("submit", join);
  input.addEventListener("input", () => {
    const d = input.value.replace(/\D/g, "").slice(0, 6);
    input.value = d.length > 3 ? `${d.slice(0, 3)} ${d.slice(3)}` : d;
    error.textContent = "";
    if (d.length === 6 && decode(d)) join();
  });
  $("local").addEventListener("click", () => go("justcards.local"));
  if (store.jcLastCode) {
    const last = $("last");
    last.hidden = false;
    last.textContent = `Last game: ${store.jcLastCode.slice(0, 3)} ${store.jcLastCode.slice(3)}`;
    last.addEventListener("click", () => { input.value = store.jcLastCode; join(); });
  }
  // A link such as https://amruthwo.github.io/JustCards/?code=123456 opens straight away.
  const q = new URLSearchParams(location.search).get("code");
  if (q) { input.value = q; join(); }
  if ("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js").catch(() => {});
}

// Chrome, Edge and Android can install the page with one tap: show a button when the browser offers it.
let installEvent = null;
addEventListener("beforeinstallprompt", (e) => {
  e.preventDefault();
  installEvent = e;
  document.getElementById("installBtn").hidden = false;
});
document.getElementById("installBtn").onclick = async () => {
  if (!installEvent) return;
  installEvent.prompt();
  await installEvent.userChoice.catch(() => {});
  installEvent = null;
  document.getElementById("installBtn").hidden = true;
};
addEventListener("appinstalled", () => { document.getElementById("installBtn").hidden = true; });
// Opened from the home screen already: no need to explain how to add it.
if (matchMedia("(display-mode: standalone)").matches || navigator.standalone) document.getElementById("install").hidden = true;
