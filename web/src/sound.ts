// SPDX-License-Identifier: GPL-3.0-or-later
// Sound effects synthesized with Web Audio: the same sounds as tools/make-sounds.py makes for the app, no files.
// Browsers only allow sound after the person has touched the page, so the context starts on the first tap.

let ctx: AudioContext | null = null;
let lastCard = 0;

export function unlockAudio() {
  if (ctx) { if (ctx.state === "suspended") void ctx.resume(); return; }
  try { ctx = new AudioContext(); } catch { ctx = null; }
}

function noiseBurst(at: number, dur: number, decay: number, gain: number) {
  const c = ctx!;
  const buf = c.createBuffer(1, Math.ceil(dur * c.sampleRate), c.sampleRate);
  const d = buf.getChannelData(0);
  let y = 0;
  for (let i = 0; i < d.length; i++) { y += 0.5 * (Math.random() * 2 - 1 - y); d[i] = y * Math.exp(-i / c.sampleRate / decay); }
  const src = c.createBufferSource(); src.buffer = buf;
  const g = c.createGain(); g.gain.value = gain;
  src.connect(g).connect(c.destination); src.start(at);
}

function tone(at: number, freq: number, dur: number, decay: number, gain = 0.18) {
  const c = ctx!;
  const o = c.createOscillator(); o.frequency.value = freq;
  const g = c.createGain();
  g.gain.setValueAtTime(0, at); g.gain.linearRampToValueAtTime(gain, at + 0.006);
  g.gain.exponentialRampToValueAtTime(0.0001, at + Math.max(dur, decay * 4));
  o.connect(g).connect(c.destination); o.start(at); o.stop(at + dur + 0.05);
}

export type SoundName = "card" | "shuffle" | "turn" | "win" | "nope";

export function play(s: SoundName) {
  if (!ctx || ctx.state !== "running") return;
  const t = ctx.currentTime + 0.01;
  switch (s) {
    case "card": { const now = performance.now(); if (now - lastCard < 45) return; lastCard = now; noiseBurst(t, 0.09, 0.018, 0.5); break; }
    case "shuffle": for (let i = 0; i < 22; i++) noiseBurst(t + i * 0.028 + Math.random() * 0.01, 0.05, 0.012, 0.3); break;
    case "turn": tone(t, 659.25, 0.35, 0.12); tone(t + 0.11, 987.77, 0.45, 0.16); break;
    case "win": [523.25, 659.25, 783.99, 1046.5].forEach((f, i) => tone(t + i * 0.11, f, 0.6, 0.22)); break;
    case "nope": tone(t, 220, 0.16, 0.05, 0.15); tone(t + 0.07, 185, 0.2, 0.06, 0.15); break;
  }
}
