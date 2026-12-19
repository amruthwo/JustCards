// SPDX-License-Identifier: GPL-3.0-or-later
// Lays out and draws the table. A port of app/.../ui/table/TableLayout.kt: keep the two in step.
import { backSvg, faceSvg } from "./cards";
import { packBackSvg, packsVersion } from "./packs";
import { springEasing, Theme, tokens } from "./design";
import { CardView, DECK, DISCARD, handId, PlayerView, TABLE, ZoneView } from "./protocol";

export interface Rect { x: number; y: number; w: number; h: number }
export interface Slot { key: string; x: number; y: number; w: number; rot: number; z: number; zone: string; index: number; card: CardView; shown: boolean }
/** Narrowest seat (CSS px) before the others' seats wrap onto a second row. The same in TableLayout.kt (dp). */
const SEAT_MIN = 100;

export interface Areas { deck: Rect; discard: Rect; table: Rect; hand: Rect; seats: Map<string, Rect>; handW: number; cardW: number; extra: Map<string, Rect>; ring?: boolean }

/** Zones other than the deck, the discard pile, the table and hands: a pack's own piles and rows, and tokens. */
export function isExtra(z: ZoneView): boolean { return z.id !== DECK && z.id !== DISCARD && z.id !== TABLE && z.kind !== "hand"; }

const ASPECT = tokens.layout.cardAspect;

/** A stable key: the card id when you can see it, otherwise its zone and position. */
export function keyOf(zone: ZoneView, i: number): string {
  const c = zone.cards[i];
  return c.id !== undefined ? `c${c.id}` : `${zone.id}#${i}`;
}

/**
 * Where everyone sits round a table screen. People can move seats on the screen to match where they really sit:
 * a place (0 at the bottom middle, then clockwise) per player id, kept in this browser. Mirrors Seats in
 * TableLayout.kt. Answers the ids of [turnOrder] by place: those with a saved place in that order (so when someone
 * leaves, the rest keep their order round the table), then newcomers in turn order.
 */
export function arrange(turnOrder: string[], places: Record<string, number>): string[] {
  const placed = turnOrder.filter((id) => places[id] !== undefined).sort((a, b) => places[a] - places[b]);
  return [...placed, ...turnOrder.filter((id) => places[id] === undefined)];
}

/** [places] with [a] and [b] changed round (every seated player's place saved, so the others stay put). */
export function swapPlaces(turnOrder: string[], places: Record<string, number>, a: string, b: string): Record<string, number> {
  const now: Record<string, number> = {};
  arrange(turnOrder, places).forEach((id, i) => { now[id] = i; });
  if (now[a] === undefined || now[b] === undefined) return places;
  [now[a], now[b]] = [now[b], now[a]];
  return { ...places, ...now };
}

/** The others in turn order, starting with whoever plays after [me]; reversed when play goes counter-clockwise. */
export function othersOf(v: PlayerView, me: string): string[] {
  const i = v.players.findIndex((p) => p.id === me);
  const order = (i < 0 ? v.players : [...v.players.slice(i + 1), ...v.players.slice(0, i)]).map((p) => p.id);
  return v.ccw ? order.reverse() : order;
}

export function layout(v: PlayerView, me: string, w: number, h: number, selected: Set<string>, places: Record<string, number> = {}): { slots: Slot[]; areas: Areas } {
  if (v.game?.vars.layout === "solitaire") return solitaire(v, w, h);
  if (v.game?.vars.layout === "golf") return golf(v, me, w, h, places);
  const landscape = w > h * 1.15;
  // Without a hand of your own (watching, or a shared table screen) the cards may grow much larger on big screens.
  const big = !v.zones.some((z) => z.id === handId(me)) ? 2 : 1;
  const handW = Math.min(w / 4.4, h / (big > 1 ? 2.4 : landscape ? 3.7 : 4.2) / ASPECT, 132 * big);
  // Around the table: nobody's hand at the bottom (a shared table screen, or watching) on a screen big enough, so
  // the seats go round the edge in turn order, like people round a real table, and the cards play in the middle.
  // (Not on a phone on its side: with the status rail the middle gets too small.)
  const ring = big > 1 && w >= 600 && h >= 440 && v.players.length > 0;
  // Room for a seat above and below the middle and a card in it: rows of 0.62 card + labels, twice, plus a card.
  const cardW = Math.min(handW * 0.82, 104 * big, ring ? (h - 80) / 2.5 / ASPECT : Infinity);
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

  // Other players along the top. In a pack's game, their own piles and rows sit small under their hand.
  const plain = v.game?.vars.layout !== "tricks" && v.game?.vars.layout !== "reading";
  const ownedSmall = Math.min(cardW * 0.42, 44);
  const hasOwned = plain && v.zones.some((z) => isExtra(z) && z.owner && z.owner !== me);
  // The seat's name line: 24px, or on a table screen as tall as its larger text (style.css body.screen .seat).
  const labelH = ring ? Math.max(15, Math.min(2.2 * Math.min(w, h) / 100, 32)) * 1.6 + 4 : 24;
  const rowH = others.length ? cardH * 0.62 + labelH + 4 + (hasOwned ? ownedSmall * ASPECT + 6 : 0) : 0;
  // A crowded table (seats narrower than SEAT_MIN, so five or more others on a phone held upright): two rows of
  // seats, the first half of the turn order above, the rest below and centered. Mirrors TableLayout.kt.
  const rows = others.length > 1 && w / others.length < SEAT_MIN ? 2 : 1;
  const perRow = Math.ceil(others.length / rows);
  const seatW = ring ? Math.max(150, Math.min(w * (others.length <= 4 ? 0.22 : 0.17), 340)) : w / perRow;
  const seatH = ring ? 0 : rowH * rows;
  const seats = new Map<string, Rect>();
  const placed = ring ? arrange(others.map((p) => p.id), places) : [];
  others.forEach((p, i) => {
    const row = Math.floor(i / perRow), col = i % perRow;
    const inRow = row === rows - 1 ? others.length - row * perRow : perRow;
    const r = ring ? ringSeat(placed.indexOf(p.id), others.length, w, h, seatW, rowH, pad) : { x: (w - inRow * seatW) / 2 + col * seatW, y: row * rowH, w: seatW, h: rowH };
    seats.set(p.id, r);
    const z = zone(handId(p.id));
    if (!z || p.id === dummyOf(v)) return;
    const ow = Math.min(cardW * 0.5, seatW * 0.5);
    const n = z.cards.length;
    const step = n <= 1 ? 0 : Math.min(ow * 0.32, (r.w - pad * 2 - ow) / (n - 1));
    const total = step * (n - 1) + ow;
    z.cards.forEach((c, k) => slots.push({
      key: keyOf(z, k), card: c, zone: z.id, index: k, w: ow, shown: true,
      x: r.x + r.w / 2 - total / 2 + k * step, y: r.y + labelH, rot: 0, z: 10 + k,
    }));
  });

  // Piles and the table.
  const midTop = seatH + pad, midBottom = handRect.y - pad;
  // The middle of the table: inside the ring of seats, or between the seats along the top and your hand.
  const inner: Rect = ring
    ? { x: seatW + pad * 2, y: rowH + pad * 2, w: w - 2 * (seatW + pad * 2), h: h - 2 * (rowH + pad * 2) }
    : { x: pad, y: midTop, w: w - pad * 2, h: midBottom - midTop };
  let deck: Rect, discard: Rect, table: Rect;
  const gap = Math.max(pad * 1.5, 84 - cardW); // room for the pile labels
  if (v.game?.vars.layout === "tricks") {
    // Trick games: no piles; the middle is the trick, laid out toward whoever played each card.
    table = inner;
    // Bridge: dummy's face-up hand in a row across the top of the middle, big enough to read (and for the declarer to play).
    const dz = dummyOf(v) ? zone(handId(dummyOf(v)!)) : undefined;
    if (dz && dz.cards.length) {
      const n = dz.cards.length;
      const dw = Math.min(cardW * 0.9, inner.w / (1 + 0.42 * (n - 1)), inner.h * 0.3 / ASPECT);
      const step = n <= 1 ? 0 : Math.min(dw * 0.62, (inner.w - dw) / (n - 1));
      const left = inner.x + (inner.w - (step * (n - 1) + dw)) / 2;
      dz.cards.forEach((c, i) => slots.push({ key: keyOf(dz, i), card: c, zone: dz.id, index: i, w: dw, x: left + i * step, y: inner.y - (selected.has(keyOf(dz, i)) ? dw * 0.15 : 0), rot: 0, z: 700 + i, shown: true }));
      table = { x: inner.x, y: inner.y + dw * ASPECT + pad, w: inner.w, h: inner.h - dw * ASPECT - pad };
    }
    const kitty = zone(DECK);
    const cx = table.x + table.w / 2, cy = table.y + table.h / 2;
    deck = kitty && kitty.cards.length ? { x: cx - cardW / 2, y: cy - cardH / 2, w: cardW, h: cardH } : OFF;
    discard = OFF;
    if (kitty && kitty.cards.length) kitty.cards.forEach((c, i) => slots.push({ key: keyOf(kitty, i), card: c, zone: DECK, index: i, w: cardW, x: deck.x - Math.min(i, 3) * 0.8, y: deck.y - Math.min(i, 3) * 0.8, rot: 0, z: 100 + i, shown: kitty.cards.length - 1 - i < 2 }));
    trick(v, me, w, table, cardW, seats, slots, ring);
    owned(v, me, table, cardW, seats, selected, slots);
    return { slots, areas: { deck, discard, table, hand: handRect, seats, handW, cardW, extra: new Map(), ring } };
  }
  if (v.game?.vars.layout === "corners") {
    // Kings in the Corner: the deck in the middle of a 3 x 3 grid, a pile on each side of it, kings in the corners.
    table = inner;
    const extra = new Map<string, Rect>();
    deck = corners(v, table, cardW, extra, slots);
    return { slots, areas: { deck, discard: OFF, table, hand: handRect, seats, handW, cardW, extra, ring } };
  }
  if (v.game?.vars.layout === "reading") {
    // A tarot reading: no piles to play with, so the spread gets the whole middle.
    deck = OFF; discard = OFF;
    table = inner;
  } else if (ring) {
    // Piles in the middle; with cards on the table, the piles above them.
    const pilesW = cardW * 2 + gap, x = inner.x + (inner.w - pilesW) / 2;
    const busy = (zone(TABLE)?.cards.length ?? 0) > 0;
    // No room for table cards under the piles (a phone on its side): the piles at the left, the cards beside them.
    const side = busy && inner.h < cardH * 1.8 + pad * 3;
    const y = side ? inner.y + (inner.h - cardH) / 2 - 10 : busy ? inner.y : inner.y + (inner.h - cardH) / 2 - 10;
    const px = side ? inner.x : x;
    deck = { x: px, y, w: cardW, h: cardH };
    discard = { x: px + cardW + gap, y, w: cardW, h: cardH };
    table = side ? { x: px + pilesW + pad * 2, y: inner.y, w: inner.x + inner.w - (px + pilesW + pad * 2), h: inner.h }
      : busy ? { x: inner.x, y: y + cardH + pad * 3, w: inner.w, h: inner.y + inner.h - (y + cardH + pad * 3) } : inner;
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
  const extra = new Map<string, Rect>();
  if (plain) table = extras(v, me, table, cardW, ownedSmall, seats, selected, slots, extra);
  const tz = zone(TABLE);
  const groups = v.game?.vars.groups?.split(",").map(Number).filter((n) => n > 0);
  if (tz && tz.cards.length && groups) {
    grouped(tz, groups, table, cardW, slots);
  } else if (tz && tz.cards.length) {
    // Free play and the other games: rows of overlapping cards, centered.
    const n = tz.cards.length;
    // A tarot reading shows its few cards large, side by side.
    // On a table screen, table cards shrink (to 60%) rather than overlap, so every one can be read from afar.
    const most = v.game?.vars.layout === "reading" ? Math.min(table.w / (n * 1.12), 220) : ring ? Math.max(cardW * 0.6, Math.min(cardW, table.w / (n * 1.06))) : cardW;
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
  return { slots, areas: { deck, discard, table, hand: handRect, seats, handW, cardW, extra, ring } };
}

/** Bridge: the dummy, once their hand is face up for everyone (vars "dummy"). */
function dummyOf(v: PlayerView): string | undefined {
  const d = v.game?.vars.layout === "tricks" ? v.game.vars.dummy : undefined;
  const z = d ? v.zones.find((x) => x.id === handId(d)) : undefined;
  return z && z.cards.length && z.cards.every((c) => c.up) ? d : undefined;
}

/**
 * Golf-style games: everyone's grid of cards (vars.cols across, two rows; zone "grid:<id>"), and the card each
 * player holds this turn (their hand) beside it. Yours is large at the bottom, with the deck, the discard pile and
 * the card you hold in a row above it; the others' sit small at their seats, along the top or (on a table screen)
 * round the edge. Each grid's place is in [Areas.extra], your held card's in [Areas.hand]. Mirrors TableLayout.golf.
 */
function golf(v: PlayerView, me: string, w: number, h: number, places: Record<string, number>): { slots: Slot[]; areas: Areas } {
  const cols = Number(v.game?.vars.cols ?? 3), rows0 = Number(v.game?.vars.rows ?? 2);
  const zone = (id: string) => v.zones.find((z) => z.id === id);
  const mine = zone(`grid:${me}`);
  const big = mine ? 1 : 2;
  const landscape = w > h * 1.15;
  const ring = !mine && w >= 600 && h >= 440 && v.players.length > 0;
  const pad = 12, gapK = 0.08; // the gap between grid cards, as a share of their width
  const slots: Slot[] = [];
  const extra = new Map<string, Rect>();
  const seats = new Map<string, Rect>();
  const mine0 = v.players.findIndex((p) => p.id === me);
  const turnOrder = mine0 < 0 ? v.players : [...v.players.slice(mine0 + 1), ...v.players.slice(0, mine0)];
  const others = v.ccw ? [...turnOrder].reverse() : turnOrder;
  const labelH = ring ? Math.max(15, Math.min(2.2 * Math.min(w, h) / 100, 32)) * 1.6 + 4 : 24;
  // A grid of card width cw: its size, and its cards placed from (x, y).
  const gridW = (cw: number) => cw * (cols + gapK * (cols - 1));
  const gridH = (cw: number) => cw * ASPECT * (rows0 + gapK * (rows0 - 1));
  const lay = (pid: string, x: number, y: number, cw: number, z0: number) => {
    const g = zone(`grid:${pid}`);
    if (!g) return;
    extra.set(g.id, { x, y, w: gridW(cw), h: gridH(cw) });
    g.cards.forEach((c, i) => slots.push({ key: keyOf(g, i), card: c, zone: g.id, index: i, w: cw, shown: true,
      x: x + (i % cols) * cw * (1 + gapK), y: y + Math.floor(i / cols) * cw * ASPECT * (1 + gapK), rot: 0, z: z0 + i }));
  };
  // Another player's held card: just right of their grid, a little raised.
  const held = (pid: string, x: number, y: number, cw: number) => {
    const z = zone(handId(pid));
    z?.cards.forEach((c, i) => slots.push({ key: keyOf(z, i), card: c, zone: z.id, index: i, w: cw, shown: true, x, y, rot: 6, z: 900 }));
  };

  // The others' seats: rows along the top (two rows when crowded), or round the edge on a table screen.
  const n = others.length;
  const rows = !ring && n > 1 && w / n < SEAT_MIN ? 2 : 1;
  const perRow = Math.ceil(n / rows);
  const seatW = ring ? Math.max(170, Math.min(w * (n <= 4 ? 0.24 : 0.19), 380)) : n ? w / perRow : w;
  // Seat cards: the grid and a held card side by side fit the seat; on a phone, small enough to leave room below.
  const seatCw = Math.min((seatW - pad) / (cols + gapK * (cols - 1) + 1.15), ring ? (h * 0.36 - labelH) / (ASPECT * (rows0 + gapK * (rows0 - 1))) : (h * (rows > 1 ? 0.13 : 0.17)) / (ASPECT * (rows0 + gapK * (rows0 - 1))), 46 * big);
  const rowH = labelH + gridH(seatCw) + 8;
  const placed = ring ? arrange(others.map((p) => p.id), places) : [];
  others.forEach((p, i) => {
    const row = Math.floor(i / perRow), col = i % perRow;
    const inRow = row === rows - 1 ? n - row * perRow : perRow;
    const r = ring ? ringSeat(placed.indexOf(p.id), n, w, h, seatW, rowH, pad) : { x: (w - inRow * seatW) / 2 + col * seatW, y: row * rowH, w: seatW, h: rowH };
    seats.set(p.id, r);
    const gx = r.x + (r.w - gridW(seatCw) - seatCw * 1.15) / 2;
    lay(p.id, gx, r.y + labelH, seatCw, 10 + i * 20);
    held(p.id, gx + gridW(seatCw) + seatCw * 0.15, r.y + labelH + seatCw * 0.2, seatCw);
  });
  const top = ring ? 0 : n ? rows * rowH + pad : pad;

  // The middle: deck, discard pile, and the card you hold. Below it (or beside it, on a phone on its side), your grid.
  let deck: Rect, discard: Rect, hand: Rect = OFF, cardW: number, gw = 0;
  if (ring) {
    const inner = { x: seatW + pad * 2, y: rowH + pad * 2, w: w - 2 * (seatW + pad * 2), h: h - 2 * (rowH + pad * 2) };
    cardW = Math.min(inner.w / 3.4, inner.h / ASPECT, 104 * big);
    const gap = cardW * 0.4;
    const x = inner.x + (inner.w - cardW * 2 - gap) / 2, y = inner.y + (inner.h - cardW * ASPECT) / 2;
    deck = { x, y, w: cardW, h: cardW * ASPECT };
    discard = { x: x + cardW + gap, y, w: cardW, h: cardW * ASPECT };
  } else if (landscape && mine) {
    const room = h - top - pad;
    gw = Math.min(room / (ASPECT * (rows0 + gapK * (rows0 - 1))), (w * 0.58) / (cols + gapK * (cols - 1)), 130);
    const gx = w - pad * 2 - gridW(gw), gy = top + (room - gridH(gw)) / 2;
    lay(me, gx, gy, gw, 200);
    // Piles on the left: deck and discard side by side, your card under them.
    const left = gx - pad * 3;
    cardW = Math.min(gw * 0.9, (left - pad * 2) / 2.5, (room - 44) / (ASPECT * 2.25));
    const gap = cardW * 0.4;
    const x = pad + (left - pad - cardW * 2 - gap) / 2;
    const y = top + (room - cardW * ASPECT * 2.25 - 44) / 2;
    deck = { x, y, w: cardW, h: cardW * ASPECT };
    discard = { x: x + cardW + gap, y, w: cardW, h: cardW * ASPECT };
    hand = { x: x + (cardW + gap) / 2, y: y + cardW * ASPECT * 1.25, w: cardW, h: cardW * ASPECT };
  } else {
    const room = h - top - pad * 2;
    // Your grid takes what the pile row leaves (the row is 0.8 of a grid card, plus labels).
    gw = mine ? Math.min((w - pad * 2) / (cols + gapK * (cols - 1)), room / (ASPECT * (rows0 + gapK * (rows0 - 1) + 0.8) + 0.5), 130) : 0;
    cardW = mine ? gw * 0.8 : Math.min(w / 4, (h - top) / ASPECT / 1.6, 104 * big);
    const gap = cardW * 0.4;
    const rowW = cardW * (mine ? 3 : 2) + gap * (mine ? 2 : 1);
    const used = cardW * ASPECT + 26 + (mine ? gridH(gw) : 0);
    const y = top + Math.max(0, (room - used) / 2);
    const x = (w - rowW) / 2;
    deck = { x, y, w: cardW, h: cardW * ASPECT };
    discard = { x: x + cardW + gap, y, w: cardW, h: cardW * ASPECT };
    if (mine) {
      hand = { x: x + (cardW + gap) * 2, y, w: cardW, h: cardW * ASPECT };
      lay(me, (w - gridW(gw)) / 2, y + cardW * ASPECT + 26, gw, 200);
    }
  }
  for (const [id, r, messy] of [[DECK, deck, false], [DISCARD, discard, true]] as const) {
    const z = zone(id);
    z?.cards.forEach((c, i) => {
      const nudge = Math.min(Math.floor(i / 8), 4) * 0.8;
      const rot = messy && c.id !== undefined ? ((c.id * 2654435761) % 7) - 3 : 0;
      slots.push({ key: keyOf(z, i), card: c, zone: id, index: i, w: cardW, x: r.x - nudge, y: r.y - nudge, rot, z: 100 + i, shown: z.cards.length - 1 - i < 4 });
    });
  }
  const myHand = zone(handId(me));
  myHand?.cards.forEach((c, i) => slots.push({ key: keyOf(myHand, i), card: c, zone: myHand.id, index: i, w: hand.w, x: hand.x, y: hand.y, rot: 0, z: 1000 + i, shown: true }));
  return { slots, areas: { deck, discard, table: OFF, hand, seats, handW: gw || cardW, cardW, extra, ring } };
}

/**
 * Solitaire (Klondike, FreeCell, Spider): the game's top row (stock, waste, foundations, cells) and its columns below,
 * each cascading down (face-down cards closer together), squeezed when a column grows too long. The game describes
 * its zones in vars (core Views.solitaire). The piles go in [Areas.extra], for dropping and outlines.
 * Started as a port of TableLayout.solitaire; the side strips in landscape are web only so far.
 */
function solitaire(v: PlayerView, w: number, h: number): { slots: Slot[]; areas: Areas } {
  const vars = v.game!.vars;
  const columns = (vars.columns ?? "").split(",").filter(Boolean);
  const top = new Map((vars.top ?? "").split(",").filter(Boolean).map((kv) => { const i = kv.lastIndexOf(":"); return [kv.slice(0, i), Number(kv.slice(i + 1))] as [string, number]; }));
  const n = Number(vars.across) || Math.max(columns.length, 1);
  const landscape = w > h * 1.15;
  const pad = 12, gap = n > 8 ? 3 : 4;
  // The top row along the top (as on Android), or, in landscape when it gives bigger cards, split into a strip on
  // each side of the columns (at the row's first gap, else in half) so the columns get the whole height.
  const rowCw = Math.min((w - 8 - gap * (n - 1)) / n, landscape ? (h - pad * 2.5) / 3.4 / ASPECT : 104, 130);
  const order = [...top.entries()].sort((a, b) => a[1] - b[1]);
  let cut = order.findIndex(([, i], k) => k > 0 && i > order[k - 1][1] + 1);
  if (cut < 0) cut = Math.ceil(order.length / 2);
  const sides = [order.slice(0, cut).map((e) => e[0]), order.slice(cut).map((e) => e[0])];
  // Piles in a strip overlap when they must, each showing at least its corner index; two across if one isn't enough.
  const room = h - pad * 2;
  const across = (k: number, cw: number) => (k <= 1 || (room - cw * ASPECT) / (k - 1) >= cw * ASPECT * 0.3 ? 1 : 2);
  const sideCw = (() => {
    let cw = Math.min(room / 2.6 / ASPECT, 130);
    for (let pass = 0; pass < 2; pass++) {
      const units = n + across(sides[0].length, cw) + across(sides[1].length, cw);
      const gaps = gap * (n - 1) + pad * 2 + gap * 2;
      cw = Math.min(cw, (w - 8 - gaps) / units);
    }
    return cw;
  })();
  const useSides = landscape && sideCw > rowCw * 1.08;
  const cw = useSides ? sideCw : rowCw;
  const ch = cw * ASPECT;
  const slots: Slot[] = [];
  const extra = new Map<string, Rect>();
  const nowhere = { x: -100000, y: -100000, w: cw, h: ch };
  let deck: Rect = nowhere, discard: Rect = nowhere;
  const put = (zid: string, r: Rect) => {
    if (zid === DECK) deck = r; else if (zid === DISCARD) discard = r; else extra.set(zid, r);
    const z = v.zones.find((q) => q.id === zid);
    z?.cards.forEach((c, k) => {
      const nudge = Math.min(Math.floor(k / 6), 4) * 0.6;
      slots.push({ key: keyOf(z, k), card: c, zone: zid, index: k, w: cw, x: r.x - nudge, y: r.y - nudge, rot: 0, z: 100 + k, shown: z.cards.length - 1 - k < 3 });
    });
  };
  let colLeft: number, colTop: number;
  if (useSides) {
    const m = sides.map((sd) => (sd.length ? across(sd.length, cw) : 0));
    const total = (m[0] + m[1]) * cw + Math.max(0, m[0] - 1) * gap + Math.max(0, m[1] - 1) * gap + n * cw + (n - 1) * gap + (m[0] ? pad : 0) + (m[1] ? pad : 0);
    const x0 = (w - total) / 2;
    colLeft = x0 + (m[0] ? m[0] * (cw + gap) - gap + pad : 0);
    colTop = pad;
    const strip = (ids: string[], across: number, left: number) => {
      const rows = Math.ceil(ids.length / across);
      const step = rows <= 1 ? 0 : Math.min(ch + gap * 2, (room - ch) / (rows - 1));
      ids.forEach((zid, j) => put(zid, { x: left + (j % across) * (cw + gap), y: pad + Math.floor(j / across) * step, w: cw, h: ch }));
    };
    strip(sides[0], m[0], x0);
    strip(sides[1], m[1], colLeft + n * cw + (n - 1) * gap + pad);
  } else {
    const left = (w - (cw * n + gap * (n - 1))) / 2;
    for (const [zid, i] of top) put(zid, { x: left + i * (cw + gap), y: pad, w: cw, h: ch });
    colLeft = left;
    colTop = pad + ch + pad * 1.5;
  }
  const x = (i: number) => colLeft + i * (cw + gap);
  const roomBelow = h - colTop - pad;
  columns.forEach((cid, i) => {
    const z = v.zones.find((q) => q.id === cid);
    if (!z) return;
    const down = z.cards.filter((c) => !c.up).length, up = z.cards.length - down;
    // Spread out while there's room; squeezed when a column gets long.
    let downStep = ch * 0.14, upStep = ch * (n > 8 ? 0.3 : 0.36);
    const need = down * downStep + Math.max(0, up - 1) * upStep + ch;
    if (need > roomBelow && roomBelow > ch) { const k = (roomBelow - ch) / (need - ch); downStep *= k; upStep *= k; }
    let y = colTop;
    z.cards.forEach((c, k) => {
      slots.push({ key: keyOf(z, k), card: c, zone: cid, index: k, w: cw, x: x(i), y, rot: 0, z: 200 + k, shown: true });
      y += c.up ? upStep : downStep;
    });
    const last = z.cards[z.cards.length - 1];
    extra.set(cid, { x: x(i), y: colTop, w: cw, h: Math.max(ch, y - (last ? (last.up ? upStep : downStep) : 0) + ch - colTop) });
  });
  const off = { x: 0, y: h * 2, w, h: 0 };
  return { slots, areas: { deck, discard, table: { x: 0, y: colTop, w, h: h - colTop }, hand: off, seats: new Map(), handW: cw, cardW: cw, extra } };
}

/**
 * A pack's own zones (and tokens). Shared ones lie in a strip along the top of the table area, yours in a strip along
 * its bottom, just above your hand; each pile or row gets a labeled place there ([extra] records it for dropping).
 * Other players' zones sit small under their hand at their seat. Returns what is left of the table area.
 * A port of TableLayout.extras.
 */
function extras(v: PlayerView, me: string, table: Rect, cardW: number, small: number, seats: Map<string, Rect>, selected: Set<string>, slots: Slot[], extra: Map<string, Rect>): Rect {
  const mine = v.zones.filter((z) => isExtra(z) && z.owner === me);
  const shared = v.zones.filter((z) => isExtra(z) && !z.owner);
  const label = 16;
  let r = { ...table };
  const strip = (zs: ZoneView[], top: number, cw: number) => {
    // Piles take one card's width; rows share what is left, in proportion to their cards.
    const gap = 10;
    const piles = zs.filter((z) => z.layout === "stack");
    const rows = zs.filter((z) => z.layout !== "stack");
    const free = Math.max(0, r.w - piles.length * (cw + gap) - rows.length * gap);
    const weight = rows.reduce((a, z) => a + Math.max(3, z.cards.length), 0);
    let x = r.x;
    for (const z of zs) {
      const zw = z.layout === "stack" ? cw : Math.max(cw, weight ? (free * Math.max(3, z.cards.length)) / weight : free);
      const place = { x, y: top + label, w: zw, h: cw * ASPECT };
      extra.set(z.id, place);
      const n = z.cards.length;
      if (z.layout === "stack") {
        z.cards.forEach((c, i) => {
          const nudge = Math.min(Math.floor(i / 6), 4) * 0.8;
          slots.push({ key: keyOf(z, i), card: c, zone: z.id, index: i, w: cw, x: x - nudge, y: place.y - nudge, rot: 0, z: 200 + i, shown: n - 1 - i < 3 });
        });
      } else {
        const step = n <= 1 ? 0 : Math.min(cw * 1.04, (zw - cw) / (n - 1));
        z.cards.forEach((c, i) => {
          const key = keyOf(z, i);
          slots.push({ key, card: c, zone: z.id, index: i, w: cw, x: x + i * step, y: place.y - (selected.has(key) ? cw * ASPECT * 0.12 : 0), rot: 0, z: 200 + i, shown: true });
        });
      }
      x += zw + gap;
    }
  };
  if (shared.length) {
    const cw = Math.min(cardW, (r.h * 0.4 - label) / ASPECT);
    strip(shared, r.y, cw);
    const used = label + cw * ASPECT + 8;
    r = { x: r.x, y: r.y + used, w: r.w, h: Math.max(0, r.h - used) };
  }
  if (mine.length) {
    const cw = Math.min(cardW * 0.8, (r.h * 0.5 - label) / ASPECT);
    const used = label + cw * ASPECT + 6;
    strip(mine, r.y + r.h - used, cw);
    r = { x: r.x, y: r.y, w: r.w, h: Math.max(0, r.h - used) };
  }
  // Other players' zones: small, side by side under their hand.
  for (const [pid, seat] of seats) {
    if (pid === me) continue;
    const zs = v.zones.filter((z) => isExtra(z) && z.owner === pid);
    let x = seat.x + 6;
    const y = seat.y + seat.h - small * ASPECT - 4;
    for (const z of zs) {
      const n = z.cards.length;
      const zw = z.layout === "stack" || n <= 1 ? small : Math.min(small + (n - 1) * small * 0.4, seat.w - (x - seat.x) - 6);
      const step = n <= 1 ? 0 : z.layout === "stack" ? 0 : (zw - small) / (n - 1);
      extra.set(z.id, { x, y, w: Math.max(zw, small), h: small * ASPECT });
      z.cards.forEach((c, i) => slots.push({ key: keyOf(z, i), card: c, zone: z.id, index: i, w: small, x: x + i * step - (z.layout === "stack" ? Math.min(Math.floor(i / 6), 3) * 0.6 : 0), y, rot: 0, z: 300 + i, shown: z.layout !== "stack" || n - 1 - i < 2 }));
      x += Math.max(zw, small) + 6;
    }
  }
  return r;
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
 * The trick in the middle: each card lies toward the player who played it (yours below the center, the others'
 * toward their seats along the top). vars.trick lists the players in the order of the cards; a card beyond that list
 * is yours, being played right now. A port of TableLayout.trick.
 */
/**
 * Cells of the Kings in the Corner grid: column and row of each pile, around the deck in the middle. On a wide, short
 * table, two rows instead: the deck on the left, the side piles in the middle columns, the corners at the ends.
 * Mirrors TableLayout.CORNER_CELLS and ACROSS_CELLS.
 */
const CORNER_CELLS: Record<string, [number, number]> = {
  "corner-nw": [0, 0], north: [1, 0], "corner-ne": [2, 0],
  west: [0, 1], east: [2, 1],
  "corner-sw": [0, 2], south: [1, 2], "corner-se": [2, 2],
};
const ACROSS_CELLS: Record<string, [number, number]> = {
  "corner-nw": [1, 0], north: [2, 0], east: [3, 0], "corner-ne": [4, 0],
  "corner-sw": [1, 1], west: [2, 1], south: [3, 1], "corner-se": [4, 1],
};

/**
 * The Kings in the Corner table: a 3 x 3 grid in [r], the deck in the middle. Each pile's cards cascade down a little,
 * so the bottom card (the one that moves the pile) shows. Records each pile's place in [extra]; answers the deck's.
 * Mirrors TableLayout.corners.
 */
function corners(v: PlayerView, r: Rect, cardW: number, extra: Map<string, Rect>, slots: Slot[]): Rect {
  // A wide, short table (landscape): two rows, piles cascading to the right, so each row needs only a card's height.
  const across = r.w > r.h * 1.6;
  const cols = across ? 5 : 3, rows = across ? 2 : 3;
  const cw = across ? Math.min(cardW, r.w / cols / 1.75, r.h / rows / 1.08 / ASPECT) : Math.min(cardW, (r.w / 3) * 0.78, ((r.h / 3) * 0.72) / ASPECT);
  const ch = cw * ASPECT;
  const cellW = across ? Math.min(r.w / cols, cw * 1.75) : Math.min(r.w / 3, cw * 1.5);
  const cellH = across ? Math.min(r.h / rows, ch * 1.08) : Math.min(r.h / 3, ch * 1.55);
  const left = r.x + (r.w - cellW * cols) / 2, top = r.y + (r.h - cellH * rows) / 2;
  // A card's place in a cell: at the start of the cascade's way, centered the other way.
  const m = across ? Math.max(0, (cellW - cw) * 0.1) : Math.max(0, (cellH - ch) * 0.1);
  const at = (col: number, row: number): Rect => across
    ? { x: left + col * cellW + m, y: top + row * cellH + (cellH - ch) / 2, w: cw, h: ch }
    : { x: left + col * cellW + (cellW - cw) / 2, y: top + row * cellH + m, w: cw, h: ch };
  const deck = across
    ? { x: left + (cellW - cw) / 2, y: top + cellH - ch / 2, w: cw, h: ch }
    : { x: left + cellW + (cellW - cw) / 2, y: top + cellH + (cellH - ch) / 2, w: cw, h: ch };
  const kitty = v.zones.find((z) => z.id === DECK);
  kitty?.cards.forEach((c, i) => slots.push({ key: keyOf(kitty, i), card: c, zone: DECK, index: i, w: cw, x: deck.x - Math.min(Math.floor(i / 8), 4) * 0.8, y: deck.y - Math.min(Math.floor(i / 8), 4) * 0.8, rot: 0, z: 100 + i, shown: kitty.cards.length - 1 - i < 3 }));
  for (const [id, [col, row]] of Object.entries(across ? ACROSS_CELLS : CORNER_CELLS)) {
    const z = v.zones.find((x) => x.id === id);
    if (!z) continue;
    const place = at(col, row);
    const n = z.cards.length;
    const step = n <= 1 ? 0 : across ? Math.min(cw * 0.24, (cellW - cw - m * 2) / (n - 1)) : Math.min(ch * 0.2, (cellH - ch - m * 2) / (n - 1));
    const run = step * Math.max(0, n - 1);
    extra.set(id, across ? { ...place, w: cw + run } : { ...place, h: ch + run });
    z.cards.forEach((c, i) => slots.push({ key: keyOf(z, i), card: c, zone: id, index: i, w: cw, x: place.x + (across ? i * step : 0), y: place.y + (across ? 0 : i * step), rot: 0, z: 200 + i, shown: true }));
  }
  return deck;
}

/**
 * Seat [i] of [n] round the edge of a w x h table screen, in turn order clockwise from the bottom middle: on a
 * rectangle rather than an ellipse, so the diagonal seats go into the corners, clear of the middle.
 */
function ringSeat(i: number, n: number, w: number, h: number, sw: number, sh: number, pad: number): Rect {
  const a = Math.PI / 2 + (i * 2 * Math.PI) / n;
  const c = Math.cos(a), s = Math.sin(a), k = Math.max(Math.abs(c), Math.abs(s));
  const rx = w / 2 - sw / 2 - pad, ry = h / 2 - sh / 2 - pad;
  const x = w / 2 + (rx * c) / k, y = h / 2 + (ry * s) / k;
  return { x: x - sw / 2, y: y - sh / 2, w: sw, h: sh };
}

function trick(v: PlayerView, me: string, w: number, r: Rect, cardW: number, seats: Map<string, Rect>, slots: Slot[], ring = false) {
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
    if (ring && seat) {
      // Toward the seat, wherever it is round the table.
      const dx = seat.x + seat.w / 2 - cx, dy = seat.y + seat.h / 2 - cy, len = Math.hypot(dx / sx, dy / sy) || 1;
      x = cx + dx / len; y = cy + dy / len; rot = (dx / (Math.abs(dx) + Math.abs(dy) + 1)) * 8;
    } else if (who !== me && seat) {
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

  render(slots: Slot[], theme: Theme, opts: { backRef?: string; fourColor: boolean; large?: boolean; selected: Set<string>; hinted?: Set<string>; dragging?: string; from?: Rect | null; flipIn: boolean; describe: (s: Slot) => string }) {
    const seen = new Set<string>();
    const themeBack = backSvg(theme.card);
    const backs = new Map<string, string>();
    // Each face-down card may name its own back (a pack deck's, or a card's); otherwise the game's, else the theme's.
    const backFor = (ref: string | undefined) => {
      const r = ref ?? opts.backRef ?? "";
      let b = backs.get(r);
      if (b === undefined) { b = packBackSvg(r, theme.card) ?? themeBack; backs.set(r, b); }
      return b;
    };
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
      const back = backFor(c.back);
      const faceKey = (c.rank ? `${c.rank}${c.suit ?? ""}${c.red}|${c.face ?? ""}|${theme.id}|${opts.fourColor}|${!!opts.large}` : `back|${theme.id}`) + `|${c.back ?? opts.backRef ?? ""}|${packsVersion}`;
      if (this.faces.get(s.key) !== faceKey) {
        (el.querySelector(".front") as HTMLElement).innerHTML = c.rank ? faceSvg({ rank: c.rank, suit: c.suit, red: c.red, face: c.face }, theme.card, { fourColor: opts.fourColor, dark: theme.dark, large: opts.large }) : back;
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
  /** Holds a card at (x, y) while it is dragged; [lift] orders the cards of a dragged run. */
  drag(key: string, x: number, y: number, w: number, lift = 0) {
    const el = this.els.get(key);
    if (!el) return;
    el.style.transition = "none";
    el.style.zIndex = String(10000 + lift);
    el.style.transform = this.transform(x, y, 0, w);
  }

  element(key: string) { return this.els.get(key); }

  clear() { for (const el of this.els.values()) el.remove(); this.els.clear(); this.faces.clear(); }
}
