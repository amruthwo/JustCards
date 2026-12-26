// SPDX-License-Identifier: GPL-3.0-or-later
// Lays out and draws the table. A port of app/.../ui/table/TableLayout.kt: keep the two in step.
import { backSvg, clearTextCards, faceSvg } from "./cards";

/** Bumped once the brand font has loaded, so text cards measured with a stand-in font are drawn again. */
let textFonts = 0;
document.fonts?.load("700 20px 'JC Flex'").then(() => { clearTextCards(); textFonts++; }).catch(() => {});
import { packBackSvg, packsVersion } from "./packs";
import { springEasing, Theme, tokens } from "./design";
import { CardView, DECK, DISCARD, handId, PlayerView, TABLE, ZoneView } from "./protocol";

export interface Rect { x: number; y: number; w: number; h: number }
export interface Slot { key: string; x: number; y: number; w: number; rot: number; z: number; zone: string; index: number; card: CardView; shown: boolean }
/** Narrowest seat (CSS px) before the others' seats wrap onto a second row. The same in TableLayout.kt (dp). */
const SEAT_MIN = 100;
/** Palace (beating@1): how far a face-up table card lies down over the face-down one, as a share of a card's height (TableLayout.kt PALACE_DROP). */
export const PALACE_DROP = 0.22;
/** Fan Tan (sevens@1): the least share of a card's width each card of a row shows (TableLayout.kt SEVENS_STEP). */
export const SEVENS_STEP = 0.34;
/** Fan Tan: on a short screen, how much of a row the row below may cover at most (TableLayout.kt SEVENS_OVERLAP). */
export const SEVENS_OVERLAP = 0.45;
/** Room under a pile for its label ("Burned · 3"), kept clear of what lies below it. */
const PILE_LABEL = 20;

export interface Areas {
  deck: Rect; discard: Rect; table: Rect; hand: Rect; seats: Map<string, Rect>; handW: number; cardW: number; extra: Map<string, Rect>; ring?: boolean;
  /** Folded melds (Ladder Rummy on a crowded table): where each one's label goes; empty when they lie open. */
  melds?: Rect[];
  /** Melds on a small screen: the other seats are only their name line, which then has the card count. */
  slim?: boolean;
  /** Free play: each pile's handle (its count: tap for the pile menu, drag to move the pile). */
  chips?: Map<string, Rect>;
  /** Free play: the grid of places, for dropping on an empty one. */
  grid?: Grid;
  /** Free play: where a drop starts a new row of your area, and that row's zone id. */
  newRow?: { id: string; r: Rect };
  /** Free play: the strip of piles beyond this screen's grid, and how far it can scroll. */
  strip?: Rect; stripMax?: number;
  /** Extra piles some games have (Palace's burned cards). */
  piles?: Map<string, Rect>;
}

/** Free play's grid: cols x rows cells of cellW x cellH from (left, top); a card cw wide lies at the top middle of its cell. Mirrors Grid in TableLayout.kt. */
export interface Grid { left: number; top: number; cellW: number; cellH: number; cols: number; rows: number; cw: number }
export function gridCard(g: Grid, c: number, r: number): Rect { return { x: g.left + c * g.cellW + (g.cellW - g.cw) / 2, y: g.top + r * g.cellH, w: g.cw, h: g.cw * ASPECT }; }
export function cellAt(g: Grid, x: number, y: number): [number, number] | undefined {
  const c = Math.floor((x - g.left) / g.cellW), r = Math.floor((y - g.top) / g.cellH);
  return x >= g.left && y >= g.top && c < g.cols && r < g.rows ? [c, r] : undefined;
}

// Free play's zones (core FreePlay.kt).
export const FP = { COLS: 10, ROWS: 4, AREA_ROWS: 3 };
export const spotId = (c: number, r: number) => `spot:${c},${r}`;
export const areaId = (p: string, row: number) => `area:${p}:${row}`;
export const isSpot = (id: string) => id.startsWith("spot:");
/** The owner and row of an area id. */
export function areaOf(id: string): [string, number] | undefined {
  if (!id.startsWith("area:")) return undefined;
  const rest = id.slice(5), i = rest.lastIndexOf(":");
  const row = Number(rest.slice(i + 1));
  return i > 0 && row >= 0 && row < FP.AREA_ROWS ? [rest.slice(0, i), row] : undefined;
}
function parseCell(s?: string): [number, number] | undefined {
  const p = (s ?? "").split(",");
  if (p.length !== 2 || p[0] === "" || p[1] === "") return undefined;
  const c = Number(p[0]), r = Number(p[1]);
  return Number.isInteger(c) && Number.isInteger(r) && c >= 0 && c < FP.COLS && r >= 0 && r < FP.ROWS ? [c, r] : undefined;
}
export function cellOf(z: ZoneView): [number, number] | undefined {
  return parseCell(z.vars?.cell) ?? (z.id === DECK ? [0, 0] : z.id === DISCARD ? [1, 0] : isSpot(z.id) ? parseCell(z.id.slice(5)) : undefined);
}
export const onGrid = (z: ZoneView) => z.id === DECK || z.id === DISCARD || isSpot(z.id);
export function lookOf(z: ZoneView): string {
  const l = z.vars?.look;
  return l === "stack" || l === "row" || l === "column" ? l : areaOf(z.id) || z.id === TABLE ? "row" : "stack";
}
/** Whether cards put on [z] lie face up unless a move says otherwise (core Engine.defaultUp). */
export function landsUp(z: ZoneView): boolean { return z.vars?.land ? z.vars.land === "up" : z.kind === "table" || z.kind === "discard"; }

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

export function layout(v: PlayerView, me: string, w: number, h: number, selected: Set<string>, places: Record<string, number> = {}, scroll = 0): { slots: Slot[]; areas: Areas } {
  if (v.game?.vars.layout === "solitaire") return solitaire(v, w, h);
  if (v.game?.vars.layout === "pyramid") return pyramid(v, w, h);
  if (v.game?.vars.layout === "golf") return golf(v, me, w, h, places);
  if (v.game?.vars.layout === "blanks") return blanks(v, me, w, h, selected);
  if (!v.game) return freePlay(v, me, w, h, selected, places, scroll);
  const landscape = w > h * 1.15;
  // Without a hand of your own (watching, or a shared table screen) the cards may grow much larger on big screens.
  const big = !v.zones.some((z) => z.id === handId(me)) ? 2 : 1;
  const handW = Math.min(w / 4.4, h / (big > 1 ? 2.4 : landscape ? 3.7 : 4.2) / ASPECT, 132 * big);
  // Around the table: nobody's hand at the bottom (a shared table screen, or watching) on a screen big enough, so
  // the seats go round the edge in turn order, like people round a real table, and the cards play in the middle.
  // (Not on a phone on its side: with the status rail the middle gets too small.)
  const ring = big > 1 && w >= 600 && h >= 440 && v.players.length > 0;
  // Room for a seat above and below the middle and a card in it: rows of 0.62 card + labels, twice, plus a card.
  let cardW = Math.min(handW * 0.82, 104 * big, ring ? (h - 80) / 2.5 / ASPECT : Infinity);
  const pad = 12;
  // Palace: each player's table cards, face up over face down, in front of their seat.
  const palace = v.game?.vars.layout === "palace";
  // Round the table, seats above and below take their table cards too: the piles in between get what's left.
  if (palace && ring) {
    const label = Math.max(15, Math.min(2.2 * Math.min(w, h) / 100, 32)) * 1.6 + 4;
    cardW = Math.min(cardW, (h - 2 * (label + 4 + 44 * ASPECT * (1 + PALACE_DROP) + 6) - pad * 4 - 30) / (2.24 * ASPECT));
  }
  const handH = handW * ASPECT;
  let cardH = cardW * ASPECT;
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
  // A crowded table (seats narrower than SEAT_MIN, so five or more others on a phone held upright): two rows of
  // seats, the first half of the turn order above, the rest below and centered. Mirrors TableLayout.kt.
  const rows = others.length > 1 && w / others.length < SEAT_MIN ? 2 : 1;
  const perRow = Math.ceil(others.length / rows);
  const seatW = ring ? Math.max(150, Math.min(w * (others.length <= 4 ? 0.22 : 0.17), 340)) : w / perRow;
  // Palace: a seat wide enough for both has its table cards beside the hand rather than under it.
  // On a tight seat they may shrink by up to a quarter to fit there.
  const besideSmall = Math.min(ownedSmall, (seatW - pad * 2 - Math.min(cardW * 0.5, seatW * 0.5) * 1.5) / (1.08 * 2 + 1));
  const palaceBeside = palace && !ring && besideSmall >= ownedSmall * 0.75;
  const palaceSmall = palaceBeside ? besideSmall : ownedSmall;
  const palaceRowW = palaceSmall * (1.08 * 2 + 1);
  let rowH = others.length ? cardH * 0.62 + labelH + 4 + (hasOwned && !palaceBeside ? ownedSmall * ASPECT * (palace ? 1 + PALACE_DROP : 1) + 6 : 0) : 0;
  // Melds with a big group on a small screen: when the seats would leave the table under 30% of the height, the others'
  // hands shrink to their name line (with the card count). By the screen and the group only, so it doesn't change mid-game.
  const slim = v.game?.vars.layout === "melds" && !ring && handRect.y - pad * 2 - rowH * rows - (landscape ? 0 : cardH + pad * 1.5) < h * 0.3;
  if (slim) rowH = labelH + 4;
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
    const beside = palaceBeside ? palaceRowW + pad : 0;
    const step = n <= 1 ? 0 : Math.min(ow * 0.32, (r.w - pad * 2 - ow - beside) / (n - 1));
    const total = step * (n - 1) + ow;
    const cx = r.x + (r.w - beside) / 2;
    if (slim) { z.cards.forEach((c, k) => slots.push({ key: keyOf(z, k), card: c, zone: z.id, index: k, w: 16, shown: false, x: cx - 8, y: r.y, rot: 0, z: 10 + k })); return; }
    z.cards.forEach((c, k) => slots.push({
      key: keyOf(z, k), card: c, zone: z.id, index: k, w: ow, shown: true,
      x: cx - total / 2 + k * step, y: r.y + labelH, rot: 0, z: 10 + k,
    }));
  });

  // Piles and the table.
  const midTop = seatH + pad, midBottom = handRect.y - pad;
  // The middle of the table: inside the ring of seats, or between the seats along the top and your hand.
  const inner: Rect = ring
    ? { x: seatW + pad * 2, y: rowH + pad * 2, w: w - 2 * (seatW + pad * 2), h: h - 2 * (rowH + pad * 2) }
    : { x: pad, y: midTop, w: w - pad * 2, h: midBottom - midTop };
  let deck: Rect, discard: Rect, table: Rect;
  // Palace: three piles across the middle (upright or round the table) must fit its width, and round the table its height.
  if (palace && (ring || !landscape)) { cardW = Math.min(cardW, (inner.w - Math.max(pad * 1.5, 84 - cardW) * 2) / 3, ring ? (inner.h - 30) / ASPECT : Infinity); cardH = cardW * ASPECT; }
  // Palace held upright: my table cards go under the piles (and their labels), so on a short screen the piles give up
  // room for them (palaceRows makes them 0.9 of a pile card).
  if (palace && !landscape && !ring && v.zones.some((z) => (z.id === `up:${me}` || z.id === `down:${me}`) && z.cards.length > 0)) {
    cardW = Math.max(24, Math.min(cardW, (midBottom - midTop - pad * 1.5 - PILE_LABEL - 22) / (ASPECT * (1 + 0.9 * (1 + PALACE_DROP))))); cardH = cardW * ASPECT;
  }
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
    // A pack's trick game (tricks@1) shows the deck only for a turned-up trump, not the cards left over from the deal.
    const deckZone = zone(DECK);
    const kitty = deckZone && (!v.game?.id.startsWith("pack:") || deckZone.cards[deckZone.cards.length - 1]?.up) ? deckZone : undefined;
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
  if (v.game?.vars.layout === "sevens") {
    // Fan Tan: four suit rows across the middle, no piles.
    const extra = new Map<string, Rect>();
    sevens(v, inner, cardW, pad, extra, slots);
    return { slots, areas: { deck: OFF, discard: OFF, table: inner, hand: handRect, seats, handW, cardW, extra, ring } };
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
  // Palace: a third pile, the burned cards, after the discard pile (the three centered together).
  const piles = new Map<string, Rect>();
  if (palace) {
    const step = cardW + gap;
    if (landscape && !ring) {
      const b = { ...discard, x: discard.x + step };
      piles.set("burned", b);
      table = { x: b.x + cardW + pad * 3, y: table.y, w: Math.max(0, table.x + table.w - (b.x + cardW + pad * 3)), h: table.h };
    } else {
      deck = { ...deck, x: deck.x - step / 2 }; discard = { ...discard, x: discard.x - step / 2 };
      piles.set("burned", { ...discard, x: discard.x + step });
      if (!ring) table = { ...table, y: table.y + PILE_LABEL, h: Math.max(0, table.h - PILE_LABEL) };
    }
    // Upright on a short screen (a phone's browser with the hint showing): my table cards beside the piles, in one
    // row, when that gives bigger cards than one under the other.
    const n = Math.max(zone(`up:${me}`)?.cards.length ?? 0, zone(`down:${me}`)?.cards.length ?? 0);
    if (!landscape && !ring && n > 0) {
      const midH = midBottom - midTop, rowShare = 0.9 * (1.1 * (n - 1) + 1);
      let sw = (inner.w - pad * 2 - 168) / (3 - 2 + rowShare); // gaps of 84 - sw
      if (84 - sw < pad * 1.5) sw = (inner.w - pad * 2 - pad * 3) / (3 + rowShare);
      sw = Math.min(sw, (midH - PILE_LABEL) / ASPECT, (midH - 22) / (ASPECT * 0.9 * (1 + PALACE_DROP)));
      if (sw > cardW * 1.1) {
        cardW = sw; cardH = sw * ASPECT;
        const g = Math.max(pad * 1.5, 84 - sw), y = midTop + Math.max(0, (midH - cardH - PILE_LABEL) / 2);
        deck = { x: inner.x, y, w: sw, h: cardH };
        discard = { ...deck, x: deck.x + sw + g };
        piles.set("burned", { ...deck, x: discard.x + sw + g });
        const right = discard.x + sw * 2 + g + pad * 2;
        table = { x: right, y: midTop, w: Math.max(0, inner.x + inner.w - right), h: midH };
      }
    }
  }
  const stacks: [string, Rect, boolean][] = [[DECK, deck, false], [DISCARD, discard, true], ...[...piles].map(([k, r]): [string, Rect, boolean] => [k, r, false])];
  for (const [id, r, messy] of stacks) {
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
  if (palace) table = palaceRows(v, me, table, cardW, palaceSmall, seats, selected, slots, extra, palaceBeside, labelH);
  else if (plain) table = extras(v, me, table, cardW, ownedSmall, seats, selected, slots, extra);
  const tz = zone(TABLE);
  const groups = v.game?.vars.groups?.split(",").map(Number).filter((n) => n > 0);
  let melds: Rect[] = [];
  if (tz && tz.cards.length && groups) {
    melds = grouped(tz, groups, (v.game?.vars.labels ?? "").split(";").filter(Boolean), table, cardW, slots);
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
  return { slots, areas: { deck, discard, table, hand: handRect, seats, handW, cardW, extra, ring, piles, melds, slim } };
}

/**
 * Palace (beating@1): each player's table cards, a row of face-down cards with the face-up ones lying a little lower
 * over them (PALACE_DROP). Yours lie along the bottom of the table area, just above your hand (their place is "up:<you>"
 * in extra, for swapping before play); the others' sit small along the bottom of their seat, or beside their hand.
 * Returns what is left of the table area. Mirrors palaceRows() in TableLayout.kt.
 */
function palaceRows(v: PlayerView, me: string, table: Rect, cardW: number, small: number, seats: Map<string, Rect>, selected: Set<string>, slots: Slot[], extra: Map<string, Rect>, beside: boolean, labelH: number): Rect {
  const zone = (id: string) => v.zones.find((z) => z.id === id);
  const down = (pid: string) => zone(`down:${pid}`), up = (pid: string) => zone(`up:${pid}`);
  const count = (pid: string) => Math.max(down(pid)?.cards.length ?? 0, up(pid)?.cards.length ?? 0);
  const lay = (pid: string, left: number, top: number, cw: number, step: number, z0: number, lift: boolean) => {
    const dz = down(pid), uz = up(pid);
    dz?.cards.forEach((c, i) => slots.push({ key: keyOf(dz, i), card: c, zone: dz.id, index: i, w: cw, x: left + i * step, y: top, rot: 0, z: z0 + i, shown: true }));
    uz?.cards.forEach((c, i) => {
      const key = keyOf(uz, i);
      slots.push({ key, card: c, zone: uz.id, index: i, w: cw, x: left + i * step, y: top + cw * ASPECT * PALACE_DROP - (lift && selected.has(key) ? cw * ASPECT * 0.12 : 0), rot: 0, z: z0 + 20 + i, shown: true });
    });
  };
  let r = table;
  const n = count(me);
  if (n > 0) {
    const label = 16;
    // Palace has no cards on the table itself, so its whole area is free for them.
    const cw = Math.min(cardW * 0.9, (r.h - label - 6) / (ASPECT * (1 + PALACE_DROP)), r.w / (n * 1.1));
    const step = cw * 1.1;
    const used = label + cw * ASPECT * (1 + PALACE_DROP) + 6;
    const top = r.y + r.h - used + label;
    const rowW = step * (n - 1) + cw;
    const left = r.x + (r.w - rowW) / 2;
    extra.set(`up:${me}`, { x: left, y: top, w: rowW, h: cw * ASPECT * (1 + PALACE_DROP) });
    lay(me, left, top, cw, step, 200, true);
    r = { x: r.x, y: r.y, w: r.w, h: Math.max(0, r.h - used) };
  }
  for (const [pid, seat] of seats) {
    if (pid === me) continue;
    const k = count(pid);
    if (!k) continue;
    const step = small * 1.08, rowW = step * (k - 1) + small;
    if (beside) lay(pid, seat.x + seat.w - 12 - rowW, seat.y + labelH, small, step, 300, false);
    else lay(pid, seat.x + seat.w / 2 - rowW / 2, seat.y + seat.h - small * ASPECT * (1 + PALACE_DROP) - 4, small, step, 300, false);
  }
  return r;
}

/**
 * Fan Tan (sevens@1): the four suit rows in r, one under another, or two by two when that gives bigger cards. Each row
 * has a place for every rank, ace on the left to king on the right; its cards overlap like a fan, each showing at least
 * SEVENS_STEP of its width. On a short screen a row may cover up to SEVENS_OVERLAP of the one above. The line along the
 * top is for the pot ("pot" in extra). Mirrors sevens() in TableLayout.kt.
 */
function sevens(v: PlayerView, r: Rect, cardW: number, pad: number, extra: Map<string, Rect>, slots: Slot[]) {
  const rows = v.zones.filter((z) => z.id.startsWith("row:"));
  if (!rows.length) return;
  const potH = 22;
  const area = { x: r.x, y: r.y + potH, w: r.w, h: Math.max(0, r.h - potH) };
  const gapX = pad, gapY = 6;
  const fit = (cols: number) => {
    const per = Math.ceil(rows.length / cols);
    const wEach = (area.w - gapX * (cols - 1)) / cols;
    return Math.min(wEach / (1 + 12 * SEVENS_STEP), area.h / (1 + (per - 1) * (1 - SEVENS_OVERLAP)) / ASPECT);
  };
  const cols = fit(2) > fit(1) * 1.1 ? 2 : 1;
  const per = Math.ceil(rows.length / cols);
  const cw = Math.min(fit(cols), cardW), ch = cw * ASPECT;
  const wEach = (area.w - gapX * (cols - 1)) / cols;
  const step = Math.min(cw * 0.62, (wEach - cw) / 12);
  const rowStep = per <= 1 ? 0 : Math.min(ch + gapY, (area.h - ch) / (per - 1));
  const rowW = cw + 12 * step;
  const blockW = rowW * cols + gapX * (cols - 1), blockH = ch + rowStep * (per - 1);
  const left0 = area.x + (area.w - blockW) / 2;
  const top0 = area.y + Math.max(0, (area.h - blockH) / 2);
  extra.set("pot", { x: left0, y: top0 - potH, w: blockW, h: potH });
  rows.forEach((z, i) => {
    const x = left0 + (i % cols) * (rowW + gapX), y = top0 + Math.floor(i / cols) * rowStep;
    extra.set(z.id, { x, y, w: rowW, h: ch });
    z.cards.forEach((c, k) => {
      const val = RANK_VALUE[c.rank ?? ""] ?? 1;
      slots.push({ key: keyOf(z, k), card: c, zone: z.id, index: k, w: cw, x: x + (val - 1) * step, y, rot: 0, z: 300 + i * 20 + val, shown: true });
    });
  });
}

/** Ace to king as numbers, by the protocol's rank names. */
export const RANK_VALUE: Record<string, number> = { A: 1, "2": 2, "3": 3, "4": 4, "5": 5, "6": 6, "7": 7, "8": 8, "9": 9, "10": 10, J: 11, Q: 12, K: 13 };

/** Free play's grid on a screen: 10 x 4 on a table screen, 6 x 3 on a phone held upright, else 8 x 3. Mirrors TableLayout.gridSize. */
export function gridSize(w: number, h: number, ring: boolean): [number, number] {
  return ring ? (w > h ? [10, 4] : [8, 3]) : w < h && w < 600 ? [6, 3] : [8, 3];
}

/**
 * Free play: the middle is a grid of places ([gridSize]). Each pile lies at its cell as a stack (top card, a count), a
 * row running right over the empty cells beside it, or a column running down. Piles beyond this grid go in a strip
 * under it that scrolls sideways. Your area (up to three rows) lies just above your hand; on a screen on its side the
 * others sit in a column down the left (and the right, when watching), your area takes a column on the right and your
 * hand peeks up from the bottom edge between them. A port of TableLayout.freePlay.
 */
function freePlay(v: PlayerView, me: string, w: number, h: number, selected: Set<string>, places: Record<string, number>, scroll: number): { slots: Slot[]; areas: Areas } {
  const pad = 12;
  const slots: Slot[] = [];
  const zone = (id: string) => v.zones.find((z) => z.id === id);
  const mine = zone(handId(me));
  const seated = !!mine;
  const landscape = w > h * 1.15;
  const ring = !seated && w >= 600 && h >= 440 && v.players.length > 0;
  const side = landscape && !ring;
  const handW = seated ? Math.min(w / 4.4, h / (landscape ? 3.7 : 4.2) / ASPECT, 132) : Math.min(w / 4.4, h / 2.4 / ASPECT, 264);
  const handH = handW * ASPECT;
  // Your hand peeks up from the bottom edge (its lower index off screen; a fifth of it on its side).
  const handTop = !seated ? h + handH * 0.2 : side ? h - handH * 0.8 - pad * 0.5 : h - handH * 0.92 - pad * 0.5;
  const handRect = { x: 0, y: handTop - handH * 0.2, w, h: Math.max(0, h - (handTop - handH * 0.2)) };
  const others = othersOf(v, me).map((id) => v.players.find((p) => p.id === id)!);
  // Cards in the others' hands are only backs: small enough to leave the middle room, smaller still in two rows.
  const crowded = !ring && !side && others.length > 1 && w / others.length < SEAT_MIN;
  const seatCard = Math.min(handW * 0.82, 104, h * 0.16 / ASPECT) * (crowded ? 0.75 : 1);
  const small = Math.min(seatCard * 0.42, 44);
  const hasOwned = v.zones.some((z) => { const o = areaOf(z.id)?.[0]; return o !== undefined && o !== me; });
  const labelH = ring ? Math.max(15, Math.min(2.2 * Math.min(w, h) / 100, 32)) * 1.6 + 4 : 24;
  // The others' areas overlap the bottom of their (face-down) hand a little.
  const rowH0 = others.length ? seatCard * ASPECT * 0.62 + labelH + 4 + (hasOwned ? small * ASPECT * 0.6 + 2 : 0) : 0;
  const seats = new Map<string, Rect>();
  const sideW = side && (others.length || seated) ? Math.min(w * 0.22, 200) : 0;
  let leftCol = false, rightCol = seated && side, seatsH = 0, ringW = 0;
  if (ring) {
    ringW = Math.max(150, Math.min(w * (others.length <= 4 ? 0.22 : 0.17), 340));
    const placed = arrange(others.map((p) => p.id), places);
    others.forEach((p) => seats.set(p.id, ringSeat(placed.indexOf(p.id), others.length, w, h, ringW, rowH0, pad)));
  } else if (side) {
    // Seated: everyone down the left. Watching: half down each side.
    const left = seated ? others : others.slice(0, Math.ceil(others.length / 2));
    const right = others.slice(left.length);
    ([[0, left], [1, right]] as [number, typeof others][]).forEach(([col, ps]) => {
      if (!ps.length) return;
      if (col === 0) leftCol = true; else rightCol = true;
      const rh = Math.min(rowH0, (h - pad) / ps.length);
      const x = col === 0 ? 0 : w - sideW;
      ps.forEach((p, i) => seats.set(p.id, { x, y: pad / 2 + i * rh, w: sideW, h: rh }));
    });
  } else {
    // Along the top; two rows when crowded. Mirrors the other layouts.
    const rows = crowded ? 2 : 1;
    const perRow = Math.ceil(others.length / rows);
    const seatW = w / Math.max(1, perRow);
    others.forEach((p, i) => {
      const row = Math.floor(i / perRow), col = i % perRow;
      const inRow = row === rows - 1 ? others.length - row * perRow : perRow;
      seats.set(p.id, { x: (w - inRow * seatW) / 2 + col * seatW, y: row * rowH0, w: seatW, h: rowH0 });
    });
    seatsH = others.length ? rows * rowH0 : 0;
  }
  // The others' hands: small fans of backs under their names.
  for (const p of others) {
    const r = seats.get(p.id), z = zone(handId(p.id));
    if (!r || !z) continue;
    const ow = Math.min(seatCard * 0.5, r.w * 0.5);
    const n = z.cards.length;
    const step = n <= 1 ? 0 : Math.min(ow * 0.32, (r.w - pad * 2 - ow) / (n - 1));
    const total = step * (n - 1) + ow;
    z.cards.forEach((c, k) => slots.push({ key: keyOf(z, k), card: c, zone: z.id, index: k, w: ow, shown: true, x: r.x + r.w / 2 - total / 2 + k * step, y: r.y + labelH, rot: 0, z: 10 + k }));
  }
  // Your hand, fanned between the side columns.
  if (mine && mine.cards.length) {
    const spanL = side && seated && leftCol ? sideW : 0, spanR = side && seated ? w - sideW : w;
    const n = mine.cards.length;
    const step = n === 1 ? 0 : Math.min(handW * 0.62, (spanR - spanL - pad * 2 - handW) / (n - 1));
    const left = spanL + (spanR - spanL - (step * (n - 1) + handW)) / 2;
    const lift = handH * tokens.layout.liftFraction;
    const spread = Math.min(1, n / 10);
    mine.cards.forEach((c, i) => {
      const t = n === 1 ? 0 : (i - (n - 1) / 2) / ((n - 1) / 2);
      const key = keyOf(mine, i);
      slots.push({ key, card: c, zone: mine.id, index: i, w: handW, shown: true, x: left + i * step,
        y: handTop + t * t * handH * 0.08 * spread - (selected.has(key) ? lift : 0), rot: t * tokens.layout.handMaxRotate * spread, z: 1000 + i });
    });
  }
  const bottom = seated ? handRect.y - pad : h - pad;
  const inner: Rect = ring ? { x: ringW + pad * 2, y: rowH0 + pad * 2, w: w - 2 * (ringW + pad * 2), h: h - 2 * (rowH0 + pad * 2) }
    : side ? (() => { const x0 = (leftCol ? sideW : 0) + pad, x1 = w - (rightCol ? sideW : 0) - pad; return { x: x0, y: pad, w: x1 - x0, h: bottom - pad }; })()
    : { x: pad, y: seatsH + pad, w: w - pad * 2, h: bottom - seatsH - pad };
  const [cols, rows] = gridSize(w, h, ring);
  const zones = v.zones.filter((z) => onGrid(z) || (z.id === TABLE && z.cards.length > 0));
  // Where each pile lies; an old table's row (from a save before 0.6) takes the first free place.
  const cells = new Map<string, [number, number]>();
  for (const z of zones) { const c = cellOf(z); if (c) cells.set(z.id, c); }
  for (const z of zones) {
    if (cells.has(z.id)) continue;
    const used = new Set([...cells.values()].map(([c, r]) => `${c},${r}`));
    outer: for (let r = 0; r < FP.ROWS; r++) for (let c = 0; c < FP.COLS; c++) if (!used.has(`${c},${r}`)) { cells.set(z.id, [c, r]); break outer; }
  }
  const inside = [...cells].filter(([, [c, r]]) => c < cols && r < rows);
  const outside = [...cells].filter(([, [c, r]]) => c >= cols || r >= rows).sort((a, b) => a[1][1] - b[1][1] || a[1][0] - b[1][0]).map(([id]) => id);
  const stripRows = outside.length ? 1 : 0;
  const myRows = v.zones.filter((z) => areaOf(z.id)?.[0] === me).sort((a, b) => areaOf(a.id)![1] - areaOf(b.id)![1]);
  const freeRow = [0, 1, 2].find((r) => !myRows.some((z) => areaOf(z.id)![1] === r));
  // Rows shown in your area: yours, and an empty one to drop on while there is room for another.
  const bandRows = !seated ? 0 : myRows.length + (freeRow !== undefined ? 1 : 0);
  const overlap = 0.45; // each row shows the top of the cards before it
  const gapY = 6;
  const gridW = inner.w;
  const totalRows = rows + stripRows;
  const bandK = bandRows === 0 || side ? 0 : 0.9 * (1 + overlap * (bandRows - 1));
  const bandW = side ? sideW - pad * 1.5 : inner.w;
  const maxW = seated ? 104 : ring ? 160 : 132;
  const cw = Math.min(gridW / cols - 5, ((inner.h - totalRows * gapY - (bandK > 0 ? pad : 0)) / (totalRows + bandK)) / ASPECT, maxW);
  const ch = cw * ASPECT;
  const cellW = gridW / cols, cellH = ch + gapY;
  const spare = inner.h - totalRows * cellH - (bandK > 0 ? bandK * ch + pad : 0);
  const gridTop = inner.y + Math.max(0, spare) / 2;
  const grid: Grid = { left: inner.x, top: gridTop, cellW, cellH, cols, rows, cw };
  const chipH = 20;
  const chips = new Map<string, Rect>();
  const extra = new Map<string, Rect>();
  const chipAt = (cx: number, bottom: number, zone: string) => chips.set(zone, { x: cx - 24, y: bottom - chipH - 3, w: 48, h: chipH });

  // A pile at [at] (one card's place), with room to the right (roomX) or below (roomY) for a row or column.
  const pile = (z: ZoneView, at: Rect, roomX: number, roomY: number, z0: number) => {
    const n = z.cards.length, look = lookOf(z);
    if (look === "row" && n > 1) {
      const step = Math.max(0, Math.min(cw * 0.55, (roomX - cw) / (n - 1)));
      z.cards.forEach((c, i) => { const key = keyOf(z, i); slots.push({ key, card: c, zone: z.id, index: i, w: cw, x: at.x + i * step, y: at.y - (selected.has(key) ? ch * 0.12 : 0), rot: 0, z: z0 + i, shown: true }); });
      extra.set(z.id, { x: at.x, y: at.y, w: step * (n - 1) + cw, h: ch });
      chipAt(at.x + cw / 2, at.y + ch, z.id);
    } else if (look === "column" && n > 1) {
      const step = Math.max(0, Math.min(ch * 0.26, (roomY - ch) / (n - 1)));
      z.cards.forEach((c, i) => { const key = keyOf(z, i); slots.push({ key, card: c, zone: z.id, index: i, w: cw, x: at.x - (selected.has(key) ? cw * 0.1 : 0), y: at.y + i * step, rot: 0, z: z0 + i, shown: true }); });
      extra.set(z.id, { x: at.x, y: at.y, w: cw, h: step * (n - 1) + ch });
      chipAt(at.x + cw / 2, at.y + step * (n - 1) + ch, z.id);
    } else {
      const messy = z.id === DISCARD;
      z.cards.forEach((c, i) => {
        const key = keyOf(z, i);
        const nudge = Math.min(Math.floor(i / 8), 4) * 0.8;
        const rot = messy && c.id !== undefined ? ((c.id * 2654435761) % 7) - 3 : 0;
        slots.push({ key, card: c, zone: z.id, index: i, w: cw, x: at.x - nudge, y: at.y - nudge - (selected.has(key) && i === n - 1 ? ch * 0.08 : 0), rot, z: z0 + i, shown: n - 1 - i < 4 });
      });
      extra.set(z.id, at);
      chipAt(at.x + cw / 2, at.y + ch, z.id);
    }
  };

  // The grid: a row runs right over empty cells, a column down, as many as it needs, as far as the grid goes.
  // Piles claim cells in reading order, so a row and a column never run into the same cell.
  const claimed = new Set(inside.map(([, [c, r]]) => `${c},${r}`));
  let deck: Rect = OFF, discard: Rect = OFF;
  for (const [zid, [c, r]] of [...inside].sort((a, b) => a[1][1] - b[1][1] || a[1][0] - b[1][0])) {
    const z = v.zones.find((q) => q.id === zid);
    if (!z) continue;
    const at = gridCard(grid, c, r);
    const n = z.cards.length, look = lookOf(z);
    const roomX = (k: number) => cellW * (k - 1) + cw + (cellW - cw) / 2;
    const roomY = (k: number) => cellH * (k - 1) + ch;
    let right = 1;
    if (look === "row") while (c + right < cols && !claimed.has(`${c + right},${r}`) && roomX(right) < cw + (n - 1) * cw * 0.55) { claimed.add(`${c + right},${r}`); right++; }
    let down = 1;
    if (look === "column") while (r + down < rows && !claimed.has(`${c},${r + down}`) && roomY(down) < ch + (n - 1) * ch * 0.26) { claimed.add(`${c},${r + down}`); down++; }
    pile(z, at, roomX(right), roomY(down), 100 + (r * cols + c) * 2);
    if (zid === DECK) deck = at;
    if (zid === DISCARD) discard = at;
  }
  // The strip: piles beyond this grid, one per cell, scrolled sideways.
  let strip: Rect | undefined, stripMax = 0;
  if (outside.length) {
    const top = gridTop + rows * cellH;
    strip = { x: inner.x, y: top, w: gridW, h: cellH };
    stripMax = Math.max(0, outside.length * cellW - gridW);
    const sx = Math.max(0, Math.min(scroll, stripMax));
    outside.forEach((zid, i) => {
      const z = v.zones.find((q) => q.id === zid);
      if (!z) return;
      const px = inner.x + i * cellW + (cellW - cw) / 2 - sx;
      const at = { x: px, y: top, w: cw, h: ch };
      const before = slots.length;
      pile(z, at, cellW * 0.98, ch, 900 + i * 2);
      // Out of the strip's view: not drawn, not a drop target.
      if (px + cw < strip!.x || px > strip!.x + strip!.w) {
        for (let k = before; k < slots.length; k++) slots[k].shown = false;
        extra.delete(zid); chips.delete(zid);
      }
      if (zid === DECK) deck = at;
      if (zid === DISCARD) discard = at;
    });
  }

  // Your area: rows of cards in front of you, each showing the tops of the cards of the row before.
  let newRow: { id: string; r: Rect } | undefined;
  if (seated && bandRows > 0) {
    const band: Rect = side ? { x: w - sideW + pad * 0.5, y: pad, w: bandW, h: h - pad * 2 }
      : (() => { const top = inner.y + inner.h - 0.9 * ch * (1 + overlap * (bandRows - 1)); return { x: inner.x, y: top, w: inner.w, h: inner.y + inner.h - top }; })();
    const aw = side ? Math.min(band.w * 0.5, band.h / (ASPECT * (1 + overlap * (bandRows - 1))), 104) : cw * 0.9;
    const ah = aw * ASPECT, stepY = ah * overlap;
    // On its side, the rows sit at the bottom of the column, nearest you.
    const top = side ? band.y + band.h - ah * (1 + overlap * (bandRows - 1)) : band.y;
    myRows.forEach((z, k) => {
      const y = top + k * stepY;
      const n = z.cards.length, stack = lookOf(z) === "stack";
      const step = n <= 1 || stack ? 0 : Math.min(aw * 0.62, (band.w - aw) / (n - 1));
      z.cards.forEach((c, i) => {
        const key = keyOf(z, i);
        const nudge = stack ? Math.min(Math.floor(i / 8), 4) * 0.8 : 0;
        slots.push({ key, card: c, zone: z.id, index: i, w: aw, x: band.x + i * step - nudge, y: y - nudge - (selected.has(key) ? ah * 0.1 : 0), rot: 0, z: 600 + k * 40 + i, shown: !stack || n - 1 - i < 4 });
      });
      // Where a drop lands on this row: the part of it that shows.
      extra.set(z.id, { x: band.x, y, w: band.w, h: k === bandRows - 1 ? ah : stepY });
      const end = band.x + Math.max(0, n - 1) * step + aw;
      const cx = end + 52 <= band.x + band.w ? end + 4 : end - 50;
      chips.set(z.id, { x: cx, y: y + 2, w: 48, h: chipH });
    });
    if (freeRow !== undefined) newRow = { id: areaId(me, freeRow), r: { x: band.x, y: top + myRows.length * stepY, w: band.w, h: ah } };
  }

  // The others' areas: small rows side by side under their hand, at their seat.
  for (const [pid, seat] of seats) {
    if (pid === me) continue;
    let px = seat.x + 6;
    const y = seat.y + seat.h - small * ASPECT - 2;
    for (const z of v.zones.filter((q) => areaOf(q.id)?.[0] === pid).sort((a, b) => (a.id < b.id ? -1 : 1))) {
      const n = z.cards.length;
      const zw = n <= 1 ? small : Math.max(small, Math.min(small + (n - 1) * small * 0.4, seat.x + seat.w - px - 6));
      const step = n <= 1 ? 0 : (zw - small) / (n - 1);
      extra.set(z.id, { x: px, y, w: zw, h: small * ASPECT });
      z.cards.forEach((c, i) => slots.push({ key: keyOf(z, i), card: c, zone: z.id, index: i, w: small, x: px + i * step, y, rot: 0, z: 300 + i, shown: true }));
      px += zw + 6;
    }
  }
  return { slots, areas: { deck, discard, table: inner, hand: handRect, seats, handW, cardW: cw, extra, ring, chips, grid, newRow, strip, stripMax } };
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

/** The best grid for [n] cards of aspect ASPECT in a w x h box: columns, rows and card width (gap = share of a card's width). */
export function bestGrid(n: number, w: number, h: number, gap: number, maxRows = 3): { cols: number; rows: number; cw: number } {
  let best = { cols: Math.max(1, n), rows: 1, cw: 0 };
  for (let rows = 1; rows <= Math.max(1, Math.min(maxRows, n)); rows++) {
    const cols = Math.ceil(n / rows);
    const cw = Math.min(w / (cols + gap * (cols - 1)), h / (ASPECT * rows + ASPECT * gap * (rows - 1)));
    if (cw > best.cw) best = { cols, rows, cw };
  }
  return best;
}

/**
 * [n] units of [k] cards side by side (0.06 of a card between them) fitted to a w x h box, each with a label [label]
 * px tall above it; 0.16 of a card between units. Mirrors bestUnits in TableLayout.kt.
 */
export function bestUnits(n: number, k: number, w: number, h: number, label = 0): { cols: number; rows: number; cw: number } {
  let best = { cols: 1, rows: Math.max(1, n), cw: 0 };
  for (let cols = 1; cols <= Math.max(1, n); cols++) {
    const rows = Math.ceil(Math.max(1, n) / cols);
    const unitW = k + 0.06 * (k - 1);
    const cw = Math.min(w / (cols * unitW + 0.16 * (cols - 1)), (h - rows * label) / (rows * ASPECT + 0.1 * (rows - 1)));
    if (cw > best.cw) best = { cols, rows, cw };
  }
  return best;
}

/**
 * Say What? and other blanks@1 games: seat names along the top, the prompt and the answers in the middle, and your
 * answer cards in a grid you can read (two rows of five on a phone held upright, beside the middle on its side).
 * While the judge chooses, your hand shrinks to a row so the answers get the room. Mirrors TableLayout.blanks.
 */
function blanks(v: PlayerView, me: string, w: number, h: number, selected: Set<string>): { slots: Slot[]; areas: Areas } {
  const g = v.game!;
  const zone = (id: string) => v.zones.find((z) => z.id === id);
  const slots: Slot[] = [];
  const extra = new Map<string, Rect>();
  const seats = new Map<string, Rect>();
  const pad = 12;
  const phase = g.vars.phase ?? "play";
  const judging = phase !== "play";
  const mine = zone(handId(me));
  const landscape = w > h * 1.15;

  // Seats: a row of names along the top (two rows when crowded).
  const others = othersOf(v, me).map((id) => v.players.find((p) => p.id === id)!);
  const n = others.length;
  const rows = n > 1 && w / n < SEAT_MIN ? 2 : 1;
  const perRow = Math.ceil(n / rows);
  const rowH = 30;
  const seatW = n ? w / perRow : w;
  others.forEach((p, i) => {
    const row = Math.floor(i / perRow), col = i % perRow;
    const inRow = row === rows - 1 ? n - row * perRow : perRow;
    seats.set(p.id, { x: (w - inRow * seatW) / 2 + col * seatW, y: row * rowH, w: seatW, h: rowH });
  });
  const top = (n ? rows * rowH : 0) + pad / 2;

  // Your hand: a grid while you choose; a row of small cards while the judge does.
  let hand: Rect = OFF, handW = 0;
  let mid: Rect = { x: pad, y: top, w: w - pad * 2, h: h - top - pad };
  const cards = mine?.cards ?? [];
  const gap = 0.06;
  if (mine && !judging && landscape) {
    const hw = w * 0.46;
    const fit = bestGrid(Math.max(cards.length, 10), hw - pad, h - top - pad * 2, gap, 3);
    handW = Math.min(fit.cw, 150);
    const gw = fit.cols * handW + (fit.cols - 1) * handW * gap, gh = fit.rows * handW * ASPECT + (fit.rows - 1) * handW * ASPECT * gap;
    hand = { x: w - pad - gw, y: top + (h - top - pad - gh) / 2, w: gw, h: gh };
    layGrid(fit.cols);
    mid = { x: pad, y: top, w: hand.x - pad * 3, h: h - top - pad };
  } else if (mine && !judging) {
    const fit = bestGrid(Math.max(cards.length, 10), w - pad * 2, h * 0.5, gap, 3);
    handW = Math.min(fit.cw, 150);
    const gw = fit.cols * handW + (fit.cols - 1) * handW * gap, gh = fit.rows * handW * ASPECT + (fit.rows - 1) * handW * ASPECT * gap;
    hand = { x: (w - gw) / 2, y: h - pad - gh, w: gw, h: gh };
    layGrid(fit.cols);
    mid = { x: pad, y: top, w: w - pad * 2, h: hand.y - top - pad };
  } else if (mine) {
    // Judging: one overlapping row, peeking up from the bottom.
    handW = Math.min((w - pad * 2) / 6, h * 0.14 / ASPECT, 100);
    const k = cards.length;
    const step = k <= 1 ? 0 : Math.min(handW * 1.04, (w - pad * 2 - handW) / (k - 1));
    const rw = step * (k - 1) + handW;
    const y = h - handW * ASPECT * 0.5;
    hand = { x: (w - rw) / 2, y, w: rw, h: h - y };
    cards.forEach((c, i) => slots.push({ key: keyOf(mine, i), card: c, zone: mine.id, index: i, w: handW, x: hand.x + i * step, y: y - (selected.has(keyOf(mine, i)) ? handW * 0.3 : 0), rot: 0, z: 1000 + i, shown: true }));
    mid = { x: pad, y: top, w: w - pad * 2, h: y - top - pad };
  }
  function layGrid(cols: number) {
    cards.forEach((c, i) => {
      const key = keyOf(mine!, i);
      const col = i % cols, row = Math.floor(i / cols);
      slots.push({ key, card: c, zone: mine!.id, index: i, w: handW, rot: 0, z: 1000 + i, shown: true,
        x: hand.x + col * handW * (1 + gap), y: hand.y + row * handW * ASPECT * (1 + gap) - (selected.has(key) ? handW * ASPECT * 0.1 : 0) });
    });
  }

  // The middle: the prompt, and beside it (or under it) the answers: face down by player while they come in,
  // then in numbered groups once turned over.
  const prompt = zone("prompt");
  const picks = Math.max(1, Math.min(3, prompt?.cards[0]?.pick ?? (prompt?.cards[0]?.text?.match(/_{3,}/g)?.length || 1)));
  const groups = Number(g.vars.groups ?? 0);
  const answerers = v.players.filter((p) => p.id !== g.vars.judge).map((p) => p.id);
  const units = judging ? groups : answerers.length;
  const k = judging ? Math.max(1, ...Array.from({ length: groups }, (_, i) => zone(`group:${i + 1}`)?.cards.length ?? 0)) : picks;
  // Try the prompt on the left and on top; keep whichever gives the answers bigger cards.
  // While the judge chooses the prompt has been read: it gets less room and the answers more.
  const maxP = 220, cap = judging ? 170 : 90, label = 20;
  const tries = [false, true].map((onTop) => {
    const pw = Math.min(onTop ? mid.h * (judging ? 0.26 : 0.42) / ASPECT : mid.w * (judging ? 0.26 : 0.4), onTop ? mid.w * 0.5 : mid.h / ASPECT, maxP);
    const r: Rect = onTop ? { x: mid.x, y: mid.y + pw * ASPECT + pad, w: mid.w, h: mid.h - pw * ASPECT - pad } : { x: mid.x + pw + pad * 1.5, y: mid.y, w: mid.w - pw - pad * 1.5, h: mid.h };
    const fit = bestUnits(Math.max(units, 1), k, r.w, r.h, label);
    return { onTop, pw, r, fit, cw: Math.min(fit.cw, cap) };
  });
  // Judging: whichever gives the answers bigger cards. Answers coming in: whichever gives the prompt more room.
  // (Judging, a prompt under about 0.7 of an answer card is too small to read again.)
  const t = tries.sort((a, b) => judging ? Math.min(b.cw, b.pw / 0.7) - Math.min(a.cw, a.pw / 0.7) : Math.min(b.pw, b.cw * 2.5) - Math.min(a.pw, a.cw * 2.5))[0];
  const pw = t.pw;
  const pRect: Rect = t.onTop ? { x: mid.x + (mid.w - pw) / 2, y: mid.y, w: pw, h: pw * ASPECT } : { x: mid.x, y: mid.y + (mid.h - pw * ASPECT) / 2, w: pw, h: pw * ASPECT };
  extra.set("prompt", pRect);
  prompt?.cards.forEach((c, i) => slots.push({ key: keyOf(prompt, i), card: c, zone: prompt.id, index: i, w: pw, x: pRect.x, y: pRect.y, rot: 0, z: 200 + i, shown: true }));
  const cw = t.cw, fit = t.fit;
  const unitW = cw * (k + 0.06 * (k - 1)), unitH = cw * ASPECT;
  const rowStep = unitH + label + cw * 0.1;
  const gw = fit.cols * unitW + (fit.cols - 1) * cw * 0.16, gh = fit.rows * rowStep - cw * 0.1;
  const ox = t.r.x + (t.r.w - gw) / 2, oy = t.r.y + (t.r.h - gh) / 2;
  const unitAt = (u: number): Rect => {
    const col = u % fit.cols, row = Math.floor(u / fit.cols);
    // The last row is centered when it isn't full.
    const inRow = row === fit.rows - 1 ? Math.max(1, units) - row * fit.cols : fit.cols;
    const x0 = ox + (gw - (inRow * unitW + (inRow - 1) * cw * 0.16)) / 2;
    return { x: x0 + col * (unitW + cw * 0.16), y: oy + label + row * rowStep, w: unitW, h: unitH };
  };
  const lay = (z: ZoneView | undefined, r: Rect, z0: number) => z?.cards.forEach((c, i) =>
    slots.push({ key: keyOf(z, i), card: c, zone: z.id, index: i, w: cw, x: r.x + i * cw * 1.06, y: r.y - (selected.has(keyOf(z, i)) ? cw * 0.12 : 0), rot: 0, z: z0 + i, shown: true }));
  if (judging) for (let u = 0; u < groups; u++) {
    const r = unitAt(u);
    extra.set(`group:${u + 1}`, r);
    lay(zone(`group:${u + 1}`), r, 300 + u * 4);
  } else answerers.forEach((p, u) => {
    const r = unitAt(u);
    extra.set(`played:${p}`, r);
    lay(zone(`played:${p}`), r, 300 + u * 4);
  });
  // Dropping a card anywhere in the middle plays it.
  if (mine && !judging && g.vars.judge !== me) extra.set("drop", { x: mid.x, y: mid.y, w: mid.w, h: mid.h });
  return { slots, areas: { deck: OFF, discard: OFF, table: mid, hand, seats, handW: Math.max(handW, cw, pw), cardW: cw, extra, ring: false } };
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

/** How far down each row of the pyramid lies, as a share of a card's height (Android TableLayout PYRAMID_STEP). */
export const PYRAMID_STEP = 0.5;

/**
 * A pairs solitaire (pairs@1): the pyramid of seven rows, each overlapping the one above by half a card, with the
 * stock, the waste and the cards taken off in a row along the top (upright) or down the sides (on its side).
 * "grid" in the game's vars gives each card's place. A port of TableLayout.pyramid: change both together.
 */
function pyramid(v: PlayerView, w: number, h: number): { slots: Slot[]; areas: Areas } {
  const rows = 7, step = PYRAMID_STEP, gap = 6, pad = 12;
  const landscape = w > h * 1.15;
  let cw: number, py: number, pl: number, deck: Rect, discard: Rect, out: Rect;
  if (landscape) {
    cw = Math.min((w - 16 - gap * 6 - pad * 4) / 9, (h - pad * 2) / (ASPECT * (1 + (rows - 1) * step)), 130);
    const ch = cw * ASPECT;
    const total = cw * 9 + gap * 6 + pad * 4;
    const x0 = (w - total) / 2;
    py = (h - ch * (1 + (rows - 1) * step)) / 2;
    pl = x0 + cw + pad * 2;
    deck = { x: x0, y: py, w: cw, h: ch };
    discard = { x: x0, y: py + ch + gap * 2, w: cw, h: ch };
    out = { x: x0 + total - cw, y: py, w: cw, h: ch };
  } else {
    cw = Math.min((w - 16 - gap * 6) / 7, (h - pad * 3.5) / (ASPECT * (2 + (rows - 1) * step)), 110);
    const ch = cw * ASPECT;
    const totalH = ch + pad * 1.5 + ch * (1 + (rows - 1) * step);
    const top = Math.max(pad, (h - totalH) / 2);
    pl = (w - (cw * 7 + gap * 6)) / 2;
    const x = (i: number) => pl + i * (cw + gap);
    deck = { x: x(0), y: top, w: cw, h: ch };
    discard = { x: x(1), y: top, w: cw, h: ch };
    out = { x: x(6), y: top, w: cw, h: ch };
    py = top + ch + pad * 1.5;
  }
  const ch = cw * ASPECT;
  const slots: Slot[] = [];
  const pile = (zid: string, r: Rect) => {
    const z = v.zones.find((q) => q.id === zid);
    z?.cards.forEach((c, k) => {
      const nudge = Math.min(Math.floor(k / 10), 3) * 0.6;
      slots.push({ key: keyOf(z, k), card: c, zone: zid, index: k, w: cw, x: r.x - nudge, y: r.y - nudge, rot: 0, z: 100 + k, shown: z.cards.length - 1 - k < 3 });
    });
  };
  pile(DECK, deck); pile(DISCARD, discard); pile("out", out);
  const grid = (v.game?.vars.grid ?? "").split(",").filter(Boolean).map(Number);
  const z = v.zones.find((q) => q.id === "pyramid");
  if (z) {
    const at = new Map(z.cards.map((c, k) => [c.id, k] as [number | undefined, number]));
    let i = 0;
    for (let r = 0; r < rows; r++) for (let k = 0; k <= r; k++) {
      const id = grid[i++];
      const index = at.get(id);
      if (index === undefined) continue;
      slots.push({ key: keyOf(z, index), card: z.cards[index], zone: "pyramid", index, w: cw, x: pl + (rows - 1 - r) * (cw + gap) / 2 + k * (cw + gap), y: py + r * step * ch, rot: 0, z: 200 + r * 10 + k, shown: true });
    }
  }
  const table = { x: pl, y: py, w: cw * 7 + gap * 6, h: ch * (1 + (rows - 1) * step) };
  const off = { x: 0, y: h * 2, w, h: 0 };
  return { slots, areas: { deck, discard, table, hand: off, seats: new Map(), handW: cw, cardW: cw, extra: new Map([["out", out]]) } };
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

/** Below this card width (CSS px, dp) a table's melds fold to a card or two each with a label (TableLayout.kt MELD_FOLD). */
export const MELD_FOLD = 48;
/** How much of a folded meld's card shows above the row below it; the label sits at the bottom of that part (TableLayout.kt MELD_SHOW). */
const MELD_SHOW = 0.64;

/**
 * Melds (Ladder Rummy): the table's cards in groups of [sizes], each a tight fan, groups side by side and wrapping
 * into rows, cards shrunk until everything fits. On a crowded table (cards narrower than MELD_FOLD) each meld folds:
 * a set to one card, a run to its first and last, each with a label ([labels], "7 ×4" or "4–9"), and the rows overlap
 * so that only the tops show; holding one opens it. Returns the folded melds' boxes, or none. A port of TableLayout.grouped.
 */
function grouped(tz: ZoneView, sizes: number[], labels: string[], r: Rect, cardW: number, slots: Slot[]): Rect[] {
  const run = (g: number) => labels[g].includes("–");
  const widthOf = (g: number, tw: number, folded: boolean) => folded ? Math.max(48, run(g) ? tw * 1.45 : tw) : tw + (sizes[g] - 1) * tw * 0.3;
  const gapOf = (tw: number, folded: boolean) => tw * (folded ? 0.2 : 0.35);
  const rowOf = (tw: number, folded: boolean) => tw * ASPECT * (folded ? MELD_SHOW : 1.06);
  const heightOf = (tw: number, n: number, folded: boolean) => rowOf(tw, folded) * (n - 1) + tw * ASPECT * (folded ? 1 : 1.06);
  const fit = (folded: boolean) => {
    let tw = Math.min(cardW, r.h / ASPECT);
    for (;;) {
      const rows: number[][] = [];
      let used = 0;
      sizes.forEach((_, g) => {
        const gw = widthOf(g, tw, folded);
        if (!rows.length || used + gapOf(tw, folded) + gw > r.w) { rows.push([g]); used = gw; } else { rows[rows.length - 1].push(g); used += gapOf(tw, folded) + gw; }
      });
      if (heightOf(tw, rows.length, folded) <= r.h || tw < 18) return { tw, rows };
      tw *= 0.95;
    }
  };
  let folded = false;
  let { tw, rows } = fit(false);
  if (tw < MELD_FOLD && labels.length === sizes.length) {
    const f = fit(true);
    if (f.tw > tw * 1.15) { folded = true; ({ tw, rows } = f); }
  }
  const th = tw * ASPECT;
  const starts = [0];
  for (const k of sizes) starts.push(starts[starts.length - 1] + k);
  const boxes: Rect[] = [];
  const top = r.y + Math.max(0, (r.h - heightOf(tw, rows.length, folded)) / 2);
  rows.forEach((gs, row) => {
    const total = gs.reduce((a, g) => a + widthOf(g, tw, folded), 0) + gapOf(tw, folded) * (gs.length - 1);
    let x = r.x + (r.w - total) / 2;
    const y = top + row * rowOf(tw, folded);
    for (const g of gs) {
      const gw = widthOf(g, tw, folded), n = sizes[g];
      const cx = x + (gw - (run(g) ? tw * 1.45 : tw)) / 2;
      for (let k = 0; k < n; k++) {
        const i = starts[g] + k;
        if (i >= tz.cards.length) continue;
        const slot = { key: keyOf(tz, i), card: tz.cards[i], zone: TABLE, index: i, w: tw, rot: 0 };
        // Folded: a set shows its first card (never a joker), a run its first card under its last.
        if (!folded) slots.push({ ...slot, x: x + k * tw * 0.3, y, z: 500 + i, shown: true });
        else if (run(g)) slots.push({ ...slot, x: cx + (k ? tw * 0.45 : 0), y, z: 500 + i, shown: k === 0 || k === n - 1 });
        else slots.push({ ...slot, x: cx, y, z: 500 + starts[g] + n - k, shown: k === 0 });
      }
      if (folded) boxes[g] = { x, y, w: gw, h: th * MELD_SHOW };
      x += gw + gapOf(tw, folded);
    }
  });
  return boxes;
}

/** Where each meld of [sizes] lies: the box round its cards, from the slots of the table zone. */
export function meldRects(slots: Slot[], sizes: number[]): Rect[] {
  const at = new Map(slots.filter((s) => s.zone === TABLE).map((s) => [s.index, s]));
  let i = 0;
  return sizes.map((k) => {
    const first = at.get(i), last = at.get(i + k - 1);
    i += k;
    return first && last ? { x: first.x, y: first.y, w: last.x + last.w - first.x, h: first.w * ASPECT } : OFF;
  });
}

/**
 * The meld a card dropped with its center at (x, y) is meant for: the nearest within [margin] that [fits], or else
 * the nearest one (the host then says why the card doesn't go there). Anywhere on a meld will do. Undefined when none
 * is that near. A port of TableLayout.meldAt.
 */
export function meldAt(rects: Rect[], x: number, y: number, margin: number, fits: (i: number) => boolean): number | undefined {
  const far = (r: Rect) => Math.hypot(Math.max(r.x - x, 0, x - r.x - r.w), Math.max(r.y - y, 0, y - r.y - r.h));
  const near = rects.map((r, i) => ({ i, d: far(r) })).filter((m) => m.d <= margin).sort((a, b) => a.d - b.d);
  return (near.find((m) => fits(m.i)) ?? near[0])?.i;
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

/** A text prompt's colors: the theme's primary container, which stands out from the felt and from the answers' paper. */
export function promptColors(theme: Theme): { fill: string; ink: string } {
  const u = theme.ui as Theme["ui"] & { primaryContainer?: string; onPrimaryContainer?: string };
  return { fill: u.primaryContainer ?? u.primary, ink: u.onPrimaryContainer ?? u.onPrimary };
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

  render(slots: Slot[], theme: Theme, opts: { backRef?: string; fourColor: boolean; large?: boolean; selected: Set<string>; hinted?: Set<string>; wild?: string; melds?: string[][]; dragging?: string; from?: Rect | null; flipIn: boolean; describe: (s: Slot) => string }) {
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
    const melded = new Map((opts.melds ?? []).flatMap((m, i) => m.map((k) => [k, i % 2] as const)));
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
      const wild = !!opts.wild && (c.rank === opts.wild || c.rank === "JK");
      const faceKey = (c.rank ? `${c.rank}${c.suit ?? ""}${c.red}|${c.face ?? ""}|${c.text ?? ""}|${theme.id}|${opts.fourColor}|${!!opts.large}|${wild}` : `back|${theme.id}`) + `|${c.back ?? opts.backRef ?? ""}|${packsVersion}|${textFonts}`;
      if (this.faces.get(s.key) !== faceKey) {
        (el.querySelector(".front") as HTMLElement).innerHTML = c.rank ? faceSvg({ rank: c.rank, suit: c.suit, red: c.red, face: c.face, text: c.text, kind: c.kind, pick: c.pick }, wild ? { ...theme.card, ...tokens.wildCard } : theme.card, { fourColor: opts.fourColor, large: opts.large, prompt: promptColors(theme) }) : back;
        (el.querySelector(".back") as HTMLElement).innerHTML = back;
        this.faces.set(s.key, faceKey);
      }
      const inner = el.querySelector(".inner") as HTMLElement;
      const showFace = !!c.rank;
      el.classList.toggle("selected", opts.selected.has(s.key));
      el.classList.toggle("hinted", !opts.selected.has(s.key) && !!opts.hinted?.has(s.key));
      // A meld of your own is outlined, the next one in another color, so two side by side can be told apart.
      el.classList.toggle("melded", melded.has(s.key));
      el.classList.toggle("meldedB", melded.get(s.key) === 1);
      el.classList.toggle("wild", wild);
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
