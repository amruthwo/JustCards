// SPDX-License-Identifier: GPL-3.0-or-later
// Lays out and draws the table. A port of app/.../ui/table/TableLayout.kt: keep the two in step.
import { backSvg, faceSvg } from "./cards";
import { springEasing, Theme, tokens } from "./design";
import { CardView, DECK, DISCARD, handId, PlayerView, TABLE, ZoneView } from "./protocol";

export interface Rect { x: number; y: number; w: number; h: number }
export interface Slot { key: string; x: number; y: number; w: number; rot: number; z: number; zone: string; index: number; card: CardView; shown: boolean }
export interface Areas { deck: Rect; discard: Rect; table: Rect; hand: Rect; seats: Map<string, Rect>; handW: number; cardW: number }

const ASPECT = tokens.layout.cardAspect;

/** A stable key: the card id when you can see it, otherwise its zone and position. */
export function keyOf(zone: ZoneView, i: number): string {
  const c = zone.cards[i];
  return c.id !== undefined ? `c${c.id}` : `${zone.id}#${i}`;
}

export function layout(v: PlayerView, me: string, w: number, h: number, selected: Set<string>): { slots: Slot[]; areas: Areas } {
  const landscape = w > h * 1.15;
  // Without a hand of your own (watching, or a shared table screen) the cards may grow much larger on big screens.
  const big = !v.zones.some((z) => z.id === handId(me)) ? 2 : 1;
  const handW = Math.min(w / 4.4, h / (big > 1 ? 2.4 : landscape ? 3.7 : 4.2) / ASPECT, 132 * big);
  const cardW = Math.min(handW * 0.82, 104 * big);
  const handH = handW * ASPECT, cardH = cardW * ASPECT, pad = 12;
  const slots: Slot[] = [];
  const zone = (id: string) => v.zones.find((z) => z.id === id);
  // The others in turn order, starting with whoever plays after you, left to right across the top.
  const mine0 = v.players.findIndex((p) => p.id === me);
  const turnOrder = mine0 < 0 ? v.players : [...v.players.slice(mine0 + 1), ...v.players.slice(0, mine0)];
  // Counter-clockwise play: the next player sits on your right, so the seats run right to left.
  const others = v.ccw ? [...turnOrder].reverse() : turnOrder;

  // My hand: a gentle fan along the bottom.
  // Watching (no seat): no hand, so the table gets the whole height.
  const mine = zone(handId(me));
  const handTop = mine ? h - handH * 1.08 - pad : h + handH * 0.2;
  const handRect = { x: 0, y: handTop - handH * 0.2, w, h: Math.max(0, h - (handTop - handH * 0.2)) };
  if (mine && mine.cards.length) {
    const n = mine.cards.length;
    const room = w - pad * 2 - handW;
    const step = n === 1 ? 0 : Math.min(handW * 0.62, room / (n - 1));
    const left = (w - (step * (n - 1) + handW)) / 2;
    const lift = handH * tokens.layout.liftFraction;
    const spread = Math.min(1, n / 10);
    mine.cards.forEach((c, i) => {
      const t = n === 1 ? 0 : (i - (n - 1) / 2) / ((n - 1) / 2);
      const key = keyOf(mine, i);
      slots.push({
        key, card: c, zone: mine.id, index: i, w: handW, shown: true,
        x: left + i * step, y: handTop + t * t * handH * 0.08 * spread - (selected.has(key) ? lift : 0),
        rot: t * tokens.layout.handMaxRotate * spread, z: 1000 + i,
      });
    });
  }

  // Other players along the top.
  const seatH = others.length ? cardH * 0.62 + 28 : 0;
  const seats = new Map<string, Rect>();
  others.forEach((p, i) => {
    const seatW = w / others.length;
    const r = { x: i * seatW, y: 0, w: seatW, h: seatH };
    seats.set(p.id, r);
    const z = zone(handId(p.id));
    if (!z) return;
    const ow = Math.min(cardW * 0.5, seatW * 0.5);
    const n = z.cards.length;
    const step = n <= 1 ? 0 : Math.min(ow * 0.32, (r.w - pad * 2 - ow) / (n - 1));
    const total = step * (n - 1) + ow;
    z.cards.forEach((c, k) => slots.push({
      key: keyOf(z, k), card: c, zone: z.id, index: k, w: ow, shown: true,
      x: r.x + r.w / 2 - total / 2 + k * step, y: r.y + 24, rot: 0, z: 10 + k,
    }));
  });

  // Piles and the table.
  const midTop = seatH + pad, midBottom = handRect.y - pad;
  let deck: Rect, discard: Rect, table: Rect;
  const gap = Math.max(pad * 1.5, 84 - cardW); // room for the pile labels
  if (v.game?.vars.layout === "tricks") {
    // Trick games: no piles; the middle is the trick, laid out toward whoever played each card.
    table = { x: pad, y: midTop, w: w - pad * 2, h: midBottom - midTop };
    const kitty = zone(DECK);
    const cx = table.x + table.w / 2, cy = table.y + table.h / 2;
    deck = kitty && kitty.cards.length ? { x: cx - cardW / 2, y: cy - cardH / 2, w: cardW, h: cardH } : OFF;
    discard = OFF;
    if (kitty && kitty.cards.length) kitty.cards.forEach((c, i) => slots.push({ key: keyOf(kitty, i), card: c, zone: DECK, index: i, w: cardW, x: deck.x - Math.min(i, 3) * 0.8, y: deck.y - Math.min(i, 3) * 0.8, rot: 0, z: 100 + i, shown: kitty.cards.length - 1 - i < 2 }));
    trick(v, me, w, table, cardW, seats, slots);
    owned(v, me, table, cardW, seats, selected, slots);
    return { slots, areas: { deck, discard, table, hand: handRect, seats, handW, cardW } };
  }
  if (v.game?.vars.layout === "reading") {
    // A tarot reading: no piles to play with, so the spread gets the whole middle.
    deck = OFF; discard = OFF;
    table = { x: pad, y: midTop, w: w - pad * 2, h: midBottom - midTop };
  } else if (landscape) {
    const y = midTop + (midBottom - midTop - cardH) / 2;
    deck = { x: pad * 2, y, w: cardW, h: cardH };
    discard = { x: deck.x + cardW + gap, y, w: cardW, h: cardH };
    table = { x: discard.x + cardW + pad * 3, y: midTop, w: w - pad * 2 - (discard.x + cardW + pad * 3), h: midBottom - midTop };
  } else {
    const pilesW = cardW * 2 + gap, x = (w - pilesW) / 2;
    deck = { x, y: midTop, w: cardW, h: cardH };
    discard = { x: x + cardW + gap, y: midTop, w: cardW, h: cardH };
    table = { x: pad, y: midTop + cardH + pad * 1.5, w: w - pad * 2, h: midBottom - (midTop + cardH + pad * 1.5) };
  }
  for (const [id, r, messy] of [[DECK, deck, false], [DISCARD, discard, true]] as const) {
    const z = zone(id);
    if (!z) continue;
    const n = z.cards.length;
    z.cards.forEach((c, i) => {
      const nudge = Math.min(Math.floor(i / 8), 4) * 0.8;
      const rot = messy && c.id !== undefined ? ((c.id * 2654435761) % 7) - 3 : 0;
      slots.push({ key: keyOf(z, i), card: c, zone: id, index: i, w: cardW, x: r.x - nudge, y: r.y - nudge, rot, z: 100 + i, shown: n - 1 - i < 4 });
    });
  }
  const tz = zone(TABLE);
  const groups = v.game?.vars.groups?.split(",").map(Number).filter((n) => n > 0);
  if (tz && tz.cards.length && groups) {
    grouped(tz, groups, table, cardW, slots);
  } else if (tz && tz.cards.length) {
    // Free play and the other games: rows of overlapping cards, centred.
    const n = tz.cards.length;
    // A tarot reading shows its few cards large, side by side.
    const most = v.game?.vars.layout === "reading" ? Math.min(table.w / (n * 1.12), 220) : cardW;
    const tw = Math.min(most, table.h / ASPECT), th = tw * ASPECT;
    const perRow = Math.max(1, Math.floor((table.w - tw) / (tw * 0.34)) + 1);
    const rows = Math.ceil(n / perRow);
    const rowStep = rows <= 1 ? 0 : Math.min(th * 0.55, (table.h - th) / (rows - 1));
    const top = table.y + Math.max(0, (table.h - (th + rowStep * (rows - 1))) / 2);
    for (let row = 0; row < rows; row++) {
      const inRow = Math.min(perRow, n - row * perRow);
      const step = inRow <= 1 ? 0 : Math.min(tw * 1.08, (table.w - tw) / (inRow - 1));
      const left = table.x + (table.w - (step * (inRow - 1) + tw)) / 2;
      for (let k = 0; k < inRow; k++) {
        const i = row * perRow + k;
        const key = keyOf(tz, i);
        slots.push({ key, card: tz.cards[i], zone: TABLE, index: i, w: tw, x: left + k * step, y: top + row * rowStep - (selected.has(key) ? th * 0.12 : 0), rot: 0, z: 500 + i, shown: true });
      }
    }
  }
  // A tarot reading: cards dealt upside down lie that way.
  const reversed = (v.game?.vars.reversed ?? "").split(",").filter(Boolean).map(Number);
  for (const i of reversed) {
    const sl = slots.find((x) => x.zone === TABLE && x.index === i);
    // Cards turn about their top-left corner (style.css), so move the corner to keep the card in its place.
    if (sl) { sl.rot = 180; sl.x += sl.w; sl.y += sl.w * ASPECT; }
  }
  return { slots, areas: { deck, discard, table, hand: handRect, seats, handW, cardW } };
}

/**
 * Melds (Ladder Rummy): the table's cards in groups of [sizes], each a tight fan, groups side by side and wrapping
 * into rows, cards shrunk until everything fits. A port of TableLayout.grouped.
 */
function grouped(tz: ZoneView, sizes: number[], r: Rect, cardW: number, slots: Slot[]) {
  let tw = Math.min(cardW, r.h / ASPECT);
  let rows: number[][] = [];
  const widthOf = (k: number) => tw + (k - 1) * tw * 0.3;
  for (;;) {
    const th = tw * ASPECT;
    rows = [];
    let used = 0;
    sizes.forEach((k, g) => {
      const gw = widthOf(k);
      if (!rows.length || used + tw * 0.35 + gw > r.w) { rows.push([g]); used = gw; } else { rows[rows.length - 1].push(g); used += tw * 0.35 + gw; }
    });
    if (rows.length * th * 1.06 <= r.h || tw < 18) break;
    tw *= 0.9;
  }
  const th = tw * ASPECT;
  const starts = [0];
  for (const k of sizes) starts.push(starts[starts.length - 1] + k);
  const top = r.y + Math.max(0, (r.h - rows.length * th * 1.06) / 2);
  rows.forEach((gs, row) => {
    const total = gs.reduce((a, g) => a + widthOf(sizes[g]), 0) + tw * 0.35 * (gs.length - 1);
    let x = r.x + (r.w - total) / 2;
    for (const g of gs) {
      for (let k = 0; k < sizes[g]; k++) {
        const i = starts[g] + k;
        if (i >= tz.cards.length) continue;
        slots.push({ key: keyOf(tz, i), card: tz.cards[i], zone: TABLE, index: i, w: tw, x: x + k * tw * 0.3, y: top + row * th * 1.06, rot: 0, z: 500 + i, shown: true });
      }
      x += widthOf(sizes[g]) + tw * 0.35;
    }
  });
}

const OFF: Rect = { x: -100000, y: -100000, w: 0, h: 0 };

/**
 * The trick in the middle: each card lies toward the player who played it (yours below the centre, the others'
 * toward their seats along the top). vars.trick lists the players in the order of the cards; a card beyond that list
 * is yours, being played right now. A port of TableLayout.trick.
 */
function trick(v: PlayerView, me: string, w: number, r: Rect, cardW: number, seats: Map<string, Rect>, slots: Slot[]) {
  const z = v.zones.find((x) => x.id === TABLE);
  if (!z) return;
  const order = (v.game?.vars.trick ?? "").split(",").filter(Boolean);
  const tw = Math.min(cardW, r.h / ASPECT / 2.0), th = tw * ASPECT;
  const sx = Math.min(r.w / 2 - tw * 0.6, tw * 1.45), sy = Math.min(r.h / 2 - th / 2, th * 0.62);
  const cx = r.x + r.w / 2, cy = r.y + r.h / 2;
  z.cards.forEach((c, i) => {
    const who = order[i] ?? me;
    const seat = seats.get(who);
    let x = cx, y = cy + sy, rot = 0;
    if (who !== me && seat) {
      const t = Math.max(-1, Math.min(1, (seat.x + seat.w / 2 - w / 2) / (w / 2)));
      x = cx + t * sx; y = cy - sy * (1 - Math.abs(t)); rot = t * 8;
    }
    const lift = v.game?.vars.won === who ? 60 : 0;
    slots.push({ key: keyOf(z, i), card: c, zone: TABLE, index: i, w: tw, x: x - tw / 2, y: y - th / 2, rot, z: 500 + i + lift, shown: true });
  });
}

/**
 * Piles that belong to one player (tricks they took, cards they're passing): small, at their seat. Your own passing
 * cards (a spread zone) lie face up in a row in the middle; your tricks sit bottom left. A port of TableLayout.owned.
 */
function owned(v: PlayerView, me: string, r: Rect, cardW: number, seats: Map<string, Rect>, selected: Set<string>, slots: Slot[]) {
  const small = cardW * 0.42;
  for (const z of v.zones) {
    if (z.kind !== "table" || !z.owner || !z.cards.length) continue;
    if (z.owner === me && z.layout === "spread") {
      const tw = Math.min(cardW, r.h / ASPECT / 2.1), step = tw * 1.1;
      const left = r.x + r.w / 2 - (step * (z.cards.length - 1) + tw) / 2;
      z.cards.forEach((c, i) => {
        const key = keyOf(z, i);
        slots.push({ key, card: c, zone: z.id, index: i, w: tw, x: left + i * step, y: r.y + r.h / 2 - tw * ASPECT / 2 - (selected.has(key) ? tw * ASPECT * 0.12 : 0), rot: 0, z: 600 + i, shown: true });
      });
      continue;
    }
    const seat = seats.get(z.owner);
    const at = z.owner === me ? { x: r.x + 4, y: r.y + r.h - small * ASPECT - 4 } : seat ? { x: seat.x + seat.w - small - 6, y: seat.y + 24 + cardW * ASPECT * 0.12 } : null;
    if (!at) continue;
    const n = z.cards.length;
    z.cards.forEach((c, i) => slots.push({ key: keyOf(z, i), card: c, zone: z.id, index: i, w: small, x: at.x - Math.min(Math.floor(i / 4), 3) * 0.6, y: at.y - Math.min(Math.floor(i / 4), 3) * 0.6, rot: 0, z: 300 + i, shown: n - 1 - i < 2 }));
  }
}

/** Draws slots into a container, animating cards that moved. Elements are reused by key. */
export class Renderer {
  private els = new Map<string, HTMLDivElement>();
  private faces = new Map<string, string>();
  private easing = springEasing(tokens.motion.move);
  private reduced = matchMedia("(prefers-reduced-motion: reduce)").matches;
  private linearOk = CSS.supports("transition-timing-function", "linear(0, 1)");
  maxW = 100;

  constructor(private root: HTMLElement) {}

  private transition(): string {
    if (this.reduced) return "none";
    const ease = this.linearOk ? this.easing.easing : "cubic-bezier(.3,1.35,.5,1)";
    return `transform ${this.linearOk ? this.easing.ms : 420}ms ${ease}`;
  }

  private transform(x: number, y: number, rot: number, w: number) {
    return `translate(${x}px, ${y}px) rotate(${rot}deg) scale(${w / this.maxW})`;
  }

  render(slots: Slot[], theme: Theme, opts: { fourColor: boolean; selected: Set<string>; hinted?: Set<string>; dragging?: string; from?: Rect | null; flipIn: boolean; describe: (s: Slot) => string }) {
    const seen = new Set<string>();
    const back = backSvg(theme.card);
    for (const s of slots) {
      seen.add(s.key);
      let el = this.els.get(s.key);
      const isNew = !el;
      if (!el) {
        el = document.createElement("div");
        el.className = "card";
        el.innerHTML = `<div class="inner"><div class="front"></div><div class="back"></div></div>`;
        el.dataset.key = s.key;
        this.root.appendChild(el);
        this.els.set(s.key, el);
      }
      el.style.width = `${this.maxW}px`;
      el.style.height = `${this.maxW * ASPECT}px`;
      const c = s.card;
      const faceKey = c.rank ? `${c.rank}${c.suit ?? ""}${c.red}|${theme.id}|${opts.fourColor}` : `back|${theme.id}`;
      if (this.faces.get(s.key) !== faceKey) {
        (el.querySelector(".front") as HTMLElement).innerHTML = c.rank ? faceSvg({ rank: c.rank, suit: c.suit, red: c.red, face: c.face }, theme.card, { fourColor: opts.fourColor, dark: theme.dark }) : back;
        (el.querySelector(".back") as HTMLElement).innerHTML = back;
        this.faces.set(s.key, faceKey);
      }
      const inner = el.querySelector(".inner") as HTMLElement;
      const showFace = !!c.rank;
      el.classList.toggle("selected", opts.selected.has(s.key));
      el.classList.toggle("hinted", !opts.selected.has(s.key) && !!opts.hinted?.has(s.key));
      el.classList.toggle("hidden-in-pile", !s.shown);
      el.style.zIndex = String(opts.dragging === s.key ? 10000 : s.z);
      el.setAttribute("role", "img");
      el.setAttribute("aria-label", opts.describe(s));
      if (opts.dragging === s.key) continue;
      const target = this.transform(s.x, s.y, s.rot, s.w);
      if (isNew) {
        const f = opts.from;
        el.style.transition = "none";
        inner.style.transition = "none";
        el.style.transform = f ? this.transform(f.x, f.y, 0, Math.min(f.w, this.maxW * 0.82)) : target;
        inner.style.transform = showFace && opts.flipIn && f ? "rotateY(180deg)" : "rotateY(0deg)";
        void el.offsetWidth; // commit the starting point before animating
      }
      el.style.transition = this.transition();
      inner.style.transition = this.reduced ? "none" : "transform 380ms cubic-bezier(.3,1.2,.5,1)";
      el.style.transform = target;
      inner.style.transform = "rotateY(0deg)";
      if (isNew && !opts.from) el.animate?.([{ opacity: 0 }, { opacity: 1 }], { duration: this.reduced ? 0 : 180 });
    }
    for (const [k, el] of this.els) if (!seen.has(k)) { el.remove(); this.els.delete(k); this.faces.delete(k); }
  }

  /** Moves a held card straight to the pointer, without animation. */
  drag(key: string, x: number, y: number, w: number) {
    const el = this.els.get(key);
    if (!el) return;
    el.style.transition = "none";
    el.style.zIndex = "10000";
    el.style.transform = this.transform(x, y, 0, w);
  }

  element(key: string) { return this.els.get(key); }

  clear() { for (const el of this.els.values()) el.remove(); this.els.clear(); this.faces.clear(); }
}
