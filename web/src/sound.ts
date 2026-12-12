// SPDX-License-Identifier: GPL-3.0-or-later
// Sound effects: real card and chip recordings (Kenney's Casino Audio, CC0), the same files the app plays.
// Browsers only allow sound after the person has touched the page, so loading starts on the first tap.

let ctx: AudioContext | null = null;
const buffers = new Map<string, AudioBuffer>();
let lastCard = 0;

export type SoundName = "card" | "draw" | "shuffle" | "turn" | "win" | "chips" | "bet" | "nope";
const files: Record<SoundName, string[]> = {
  card: ["card-place-1", "card-place-2", "card-place-3", "card-place-4"],
  draw: ["card-slide-1", "card-slide-2", "card-slide-3"],
  shuffle: ["card-shuffle"], turn: ["card-fan-1"], win: ["card-fan-2"],
  chips: ["chips-stack-1"], bet: ["chip-lay-1"], nope: ["card-shove-1"],
};

export function unlockAudio() {
  if (ctx) { if (ctx.state === "suspended") void ctx.resume(); return; }
  try { ctx = new AudioContext(); } catch { ctx = null; return; }
  const c = ctx;
  for (const name of Object.values(files).flat()) {
    fetch(`sounds/${name}.mp3`).then((r) => r.arrayBuffer()).then((b) => c.decodeAudioData(b)).then((buf) => buffers.set(name, buf)).catch(() => {});
  }
}

export function play(s: SoundName, volume = 0.8) {
  if (!ctx || ctx.state !== "running") return;
  if (s === "card" || s === "draw") { const now = performance.now(); if (now - lastCard < 45) return; lastCard = now; }
  const takes = files[s];
  const buf = buffers.get(takes[Math.floor(Math.random() * takes.length)]);
  if (!buf) return;
  const src = ctx.createBufferSource(); src.buffer = buf;
  const g = ctx.createGain(); g.gain.value = volume;
  src.connect(g).connect(ctx.destination); src.start();
}
