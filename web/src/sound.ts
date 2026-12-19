// SPDX-License-Identifier: GPL-3.0-or-later
// Sound effects: real card and chip recordings (Kenney's Casino Audio, CC0), the same files the app plays.
// Browsers only allow sound after the person has touched the page, so loading starts on the first tap.

let ctx: AudioContext | null = null;
const buffers = new Map<string, AudioBuffer>();
let lastCard = 0;

export type SoundName = "card" | "draw" | "riffle" | "shuffle" | "turn" | "doorbell" | "win" | "chips" | "bet" | "nope" | "jingle" | "womp";
const files: Record<SoundName, string[]> = {
  card: ["card-place-1", "card-place-2", "card-place-4"],
  draw: ["card-slide-1", "card-slide-2", "card-slide-3", "card-slide-4"],
  riffle: ["card-riffle"], shuffle: ["card-shuffle"], turn: ["turn-click"], win: ["card-fan"],
  doorbell: ["turn-doorbell"], // our own ding-dong (tools/make-doorbell.py): the turn alert if chosen, and nudges
  chips: ["chips-win"], bet: ["chip-lay"], nope: ["card-shove"],
  jingle: ["win-jingle"], womp: ["lose-womp"], // Kenney's Music Jingles (CC0)
};

export interface Cue { sound: SoundName; delay: number; volume: number }
/**
 * The sounds for what just happened, matched to how many cards moved: one card is one hit, two are two, a run or a
 * whole pile is a riffle, and a deal is one slide per card in time with the dealing animation.
 *
 * Who hears it: tidying your own hand (sort, reorder, moving cards within it) is heard only by you. Other table
 * moves are heard by everyone, a little quieter when someone else made them. Deals and shuffles are heard by
 * everyone at full volume. [me] is empty on a shared table screen, which hears everything public.
 * Mirrors Feel.cuesFor in the app.
 */
export function cuesFor(type: string | undefined, count: number, stagger: number, by?: string, from?: string, to?: string, me?: string): Cue[] {
  const mine = !by || by === me;
  const ownHand = !!by && from === `hand:${by}` && (!to || to === from);
  if ((type === "sort" || type === "reorder" || ownHand) && !mine) return [];
  const v = mine || !me ? 1 : 0.6;
  const cues = baseCues(type, count, stagger);
  return type === "deal" || type === "shuffle" ? cues : cues.map((q) => ({ ...q, volume: q.volume * v }));
}

function baseCues(type: string | undefined, count: number, stagger: number): Cue[] {
  const c = (sound: SoundName, delay = 0, volume = 0.8): Cue => ({ sound, delay, volume });
  switch (type) {
    case "deal": return Array.from({ length: Math.min(count, 12) }, (_, i) => c("draw", i * stagger, 0.6));
    case "draw": return Array.from({ length: Math.min(Math.max(count, 1), 6) }, (_, i) => c("draw", i * 80));
    case "move": case "flip": return count <= 1 ? [c("card")] : count === 2 ? [c("card"), c("card", 90)] : [c("riffle")];
    case "gather": case "sort": case "turnover": return [c("riffle", 0, 0.7)];
    case "reorder": return [c("card", 0, 0.5)];
    case "shuffle": return [c("shuffle")];
    case "bet": return [c("bet")];
    default: return [];
  }
}

export function unlockAudio() {
  if (ctx) { if (ctx.state === "suspended") void ctx.resume(); return; }
  try { ctx = new AudioContext(); } catch { ctx = null; return; }
  const c = ctx;
  for (const name of Object.values(files).flat()) {
    fetch(`sounds/${name}.mp3`).then((r) => r.arrayBuffer()).then((b) => c.decodeAudioData(b)).then((buf) => buffers.set(name, buf)).catch(() => {});
  }
}

export function play(s: SoundName, volume = 0.8) {
  (globalThis as { jcSoundLog?: string[] }).jcSoundLog?.push(`${s}@${volume.toFixed(2)}`); // tools/webtest reads this
  if (!ctx || ctx.state !== "running") return;
  if (s === "card" || s === "draw") { const now = performance.now(); if (now - lastCard < 40) return; lastCard = now; }
  const takes = files[s];
  const buf = buffers.get(takes[Math.floor(Math.random() * takes.length)]);
  if (!buf) return;
  const src = ctx.createBufferSource(); src.buffer = buf;
  const g = ctx.createGain(); g.gain.value = volume;
  src.connect(g).connect(ctx.destination); src.start();
}
