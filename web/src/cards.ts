// SPDX-License-Identifier: GPL-3.0-or-later
// Draws cards as SVG from design/cards.json. Mirrors app/.../ui/cards/CardPainter.kt: change both together.
import { cards as G, CardTheme, SuitCode, tokens } from "./design";
import { isPackFace, packCardName, packFaceSvg } from "./packs";

export interface CardFace { rank?: string; suit?: SuitCode; red?: boolean; face?: string; text?: string; kind?: string; pick?: number }

/** Colors for a text prompt card: fill and the ink on it. */
export interface PromptColors { fill: string; ink: string }

const FONTS = { serif: "Georgia, 'Noto Serif', 'Times New Roman', serif", sans: "system-ui, -apple-system, Roboto, 'Helvetica Neue', sans-serif" };
const cache = new Map<string, string>();

/**
 * Large-print card sizes, in card units (250 x 350). The same numbers are in CardPainter.kt (LARGE): change both.
 * The corner is 1.7 times the usual index; the middle holds one rank and suit as big as fits between the corners.
 */
const LARGE = { x: 36, rankBaseline: 70, rankSize: 66, rankWidth: 58, pipTop: 80, pipSize: 40,
  centreBaseline: 200, centreRank: 118, centreWidth: 112, centrePipY: 250, centrePip: 76 };

/** Whether the cards themselves are dark: a dark theme can have white cards (Midnight, Ember). */
function darkFace(t: CardTheme): boolean {
  const [r, g, b] = [1, 3, 5].map((i) => parseInt(t.face.slice(i, i + 2), 16));
  return 0.299 * r + 0.587 * g + 0.114 * b < 128;
}

function suitColor(t: CardTheme, suit: SuitCode | undefined, red: boolean, fourColor: boolean): string {
  if ((fourColor || suit === "T") && suit) return (darkFace(t) ? tokens.fourColorDark : tokens.fourColor)[suit];
  return red ? t.red : t.ink;
}

function pip(suit: SuitCode, cx: number, cy: number, size: number, flip: boolean, fill: string): string {
  const s = size / 100;
  const rot = flip ? ` rotate(180 ${cx} ${cy})` : "";
  return `<path d="${G.suits[suit]}" fill="${fill}" transform="${rot.trim()} translate(${cx - size / 2} ${cy - size / 2}) scale(${s})"/>`;
}

/** Text centered on x, squeezed to maxWidth if the browser measures it wider (as CardPainter does). */
function bigText(t: string, x: number, y: number, size: number, maxWidth: number, color: string, font: string): string {
  // "10" is the one wide label; squeeze it, like the usual index does.
  const narrow = t.length > 1 ? ` textLength="${maxWidth}" lengthAdjust="spacingAndGlyphs"` : "";
  return `<text x="${x}" y="${y}" font-size="${size}" text-anchor="middle" font-weight="700" fill="${color}" font-family="${font}"${narrow}>${t}</text>`;
}

function index(rank: string, suit: SuitCode | undefined, color: string, font: string, joker: boolean, large = false): string {
  const ix = G.index;
  if (joker) {
    const letters = "JOKER".split("").map((ch, i) =>
      `<text x="${ix.x}" y="${40 + i * 30}" font-size="30" text-anchor="middle" font-weight="700" fill="${color}" font-family="${font}">${ch}</text>`);
    return letters.join("");
  }
  if (large) {
    const L = LARGE;
    return bigText(rank, L.x, L.rankBaseline, L.rankSize, L.rankWidth, color, font) + (suit ? pip(suit, L.x, L.pipTop + L.pipSize / 2, L.pipSize, false, color) : "");
  }
  const narrow = rank === "10" ? ` textLength="${ix.rankSize * 0.82}" lengthAdjust="spacingAndGlyphs"` : "";
  const text = `<text x="${ix.x}" y="${ix.rankBaseline}" font-size="${ix.rankSize}" text-anchor="middle" font-weight="700" fill="${color}" font-family="${font}"${narrow}>${rank}</text>`;
  return text + (suit ? pip(suit, ix.x, ix.pipTop + ix.pipSize / 2, ix.pipSize, false, color) : "");
}

const MAJORS = ["The Fool", "The Magician", "The High Priestess", "The Empress", "The Emperor", "The Hierophant", "The Lovers",
  "The Chariot", "Strength", "The Hermit", "Wheel of Fortune", "Justice", "The Hanged Man", "Death", "Temperance",
  "The Devil", "The Tower", "The Star", "The Moon", "The Sun", "Judgement", "The World"];
const cap = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);

/** A card's name from its face, for screen readers: "The Tower", "Knight of Cups", "Teal Skip". Mirrors Decks.name. */
export function faceName(face: string): string {
  if (isPackFace(face)) return packCardName(face);
  if (face.startsWith("tarot/")) {
    const key = face.slice(6);
    if (key.startsWith("major-")) return MAJORS[Number(key.slice(6))] ?? key;
    const [suit, rank] = key.split("-");
    const words: Record<string, string> = { ace: "Ace", page: "Page", knight: "Knight", queen: "Queen", king: "King", 2: "Two", 3: "Three", 4: "Four", 5: "Five", 6: "Six", 7: "Seven", 8: "Eight", 9: "Nine", 10: "Ten" };
    return `${words[rank] ?? rank} of ${cap(suit)}`;
  }
  if (face.startsWith("tee/")) return face === "tee/eagle" ? "Eagle" : face === "tee/mulligan" ? "Mulligan" : face.slice(4);
  if (face.startsWith("switch/")) {
    const key = face.slice(7);
    const [colour, value] = key.includes("-") ? key.split("-") : ["", key];
    const v = ({ skip: "Skip", reverse: "Reverse", draw2: "Draw 2", wild: "Wild", wild4: "Wild Draw 4", swap: "Swap" } as Record<string, string>)[value] ?? value;
    return colour ? `${cap(colour)} ${v}` : v;
  }
  return face.slice(face.lastIndexOf("/") + 1);
}

/** An SVG string for one card face (viewBox = card size). */
export function faceSvg(c: CardFace, t: CardTheme, opts: { fourColor?: boolean; large?: boolean; prompt?: PromptColors } = {}): string {
  if (c.text !== undefined) return textCardSvg(c, t, opts.prompt ?? { fill: "#C3EBA8", ink: "#0B2100" });
  // Pack cards: drawn from the deck the host sends, and not cached here (the deck may still be on its way).
  if (isPackFace(c.face)) return packFaceSvg(c.face!, t);
  const key = `f|${JSON.stringify(c)}|${JSON.stringify(t)}|${opts.fourColor}|${opts.large}`;
  const hit = cache.get(key);
  if (hit) return hit;
  if (c.face?.startsWith("tarot/") || c.face?.startsWith("switch/") || c.face?.startsWith("tee/")) {
    const svg = c.face.startsWith("tarot/") ? tarotSvg(c.face, t) : c.face.startsWith("tee/") ? teeSvg(c.face, t) : switchSvg(c.face, t);
    cache.set(key, svg);
    return svg;
  }
  const W = G.width, H = G.height, b = G.border;
  const joker = c.rank === "JK";
  const color = suitColor(t, c.suit, !!c.red, !!opts.fourColor);
  const font = FONTS[t.font];
  const parts: string[] = [];
  parts.push(`<rect x="${b / 2}" y="${b / 2}" width="${W - b}" height="${H - b}" rx="${G.radius}" fill="${t.face}" stroke="${t.edge}" stroke-width="${b}"/>`);
  const large = !!opts.large && !joker && !!c.suit;
  const corner = index(joker ? "" : c.rank ?? "", c.suit, color, font, joker, large);
  parts.push(corner, `<g transform="rotate(180 ${W / 2} ${H / 2})">${corner}</g>`);

  const rank = c.rank ?? "";
  if (large) {
    // One big rank and suit in the middle, in place of the pips and the court picture.
    const L = LARGE;
    parts.push(bigText(rank, W / 2, L.centreBaseline, L.centreRank, L.centreWidth, color, font), pip(c.suit!, W / 2, L.centrePipY, L.centrePip, false, color));
  } else if (joker) {
    const C = G.court;
    parts.push(`<rect x="${C.insetX}" y="${C.insetY}" width="${W - 2 * C.insetX}" height="${H - 2 * C.insetY}" rx="${C.radius}" fill="${t.court}" stroke="${t.courtLine}" stroke-width="2"/>`);
    const s = 120 / 100;
    parts.push(`<path d="${G.star}" fill="${color}" transform="translate(${W / 2 - 60} ${H / 2 - 66}) scale(${s})"/>`);
    parts.push(`<text x="${W / 2}" y="${H / 2 + 84}" font-size="26" text-anchor="middle" font-weight="700" letter-spacing="3" fill="${color}" font-family="${font}">JOKER</text>`);
  } else if ((rank === "J" || rank === "Q" || rank === "K") && c.suit) {
    // The figure is a cropped court card from Chris Aguilar's deck (tools/make-courts.sh), fitted into the panel.
    const C = G.court;
    parts.push(`<image href="courts/${rank}${c.suit}${opts.fourColor && (c.suit === "D" || c.suit === "C") ? "4" : ""}.svg" x="${C.insetX}" y="${C.insetY}" width="${W - 2 * C.insetX}" height="${H - 2 * C.insetY}" preserveAspectRatio="xMidYMid meet"/>`);
  } else if (c.suit) {
    const n = rank === "A" ? "1" : rank;
    for (const [fx, fy] of G.pips.layouts[n] ?? []) {
      const size = n === "1" ? G.pips.aceSize : G.pips.size;
      parts.push(pip(c.suit, fx * W, fy * H, size, fy > 0.5 && n !== "1", color));
    }
  }
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" class="art-face">${parts.join("")}</svg>`;
  cache.set(key, svg);
  return svg;
}

function shell(fill: string, t: CardTheme): string {
  const W = G.width, H = G.height, b = G.border;
  return `<rect x="${b / 2}" y="${b / 2}" width="${W - b}" height="${H - b}" rx="${G.radius}" fill="${fill}" stroke="${t.edge}" stroke-width="${b}"/>`;
}

const TAROT_SUITS: Record<string, SuitCode> = { wands: "C", cups: "H", swords: "S", pentacles: "D" };
const TAROT_RANKS: Record<string, string> = { ace: "1", page: "J", knight: "C", queen: "Q", king: "K" };

/**
 * The corner tab of a tarot card, so a fanned hand can be read: the trump's number (a star for the Excuse), or the
 * rank and the French suit pip that French Tarot uses (wands clubs, cups hearts, swords spades, pentacles diamonds).
 * Mirrors tarotIndex in CardPainter.kt.
 */
function tarotIndex(face: string, t: CardTheme): string {
  const key = face.slice(6);
  const font = FONTS[t.font];
  const x = 8, y = 8, w = 46;
  if (key.startsWith("major-")) {
    const n = Number(key.slice(6));
    return `<rect x="${x}" y="${y}" width="${w}" height="44" rx="10" fill="${t.ink}"/>` +
      `<text x="${x + w / 2}" y="${y + 32}" font-size="${n >= 10 ? 26 : 30}" text-anchor="middle" font-weight="700" fill="${t.face}" font-family="${font}">${n === 0 ? "★" : n}</text>`;
  }
  const [suitWord, rankWord] = key.split("-");
  const suit = TAROT_SUITS[suitWord];
  const color = suit === "H" || suit === "D" ? t.red : t.ink;
  const label = TAROT_RANKS[rankWord] ?? rankWord;
  const narrow = label.length > 1 ? ` textLength="${w - 12}" lengthAdjust="spacingAndGlyphs"` : "";
  return `<rect x="${x}" y="${y}" width="${w}" height="76" rx="10" fill="${t.face}" stroke="${t.edge}" stroke-width="2"/>` +
    `<text x="${x + w / 2}" y="${y + 32}" font-size="30" text-anchor="middle" font-weight="700" fill="${color}" font-family="${font}"${narrow}>${label}</text>` +
    pip(suit, x + w / 2, y + 54, 26, false, color);
}

/** A tarot card: its Rider-Waite-Smith picture (tools/make-tarot.sh), as tall as the card, on the theme's face. */
function tarotSvg(face: string, t: CardTheme): string {
  const W = G.width, H = G.height, m = G.border * 2.5;
  const img = `<image href="tarot/${face.slice("tarot/".length)}.webp" x="${m}" y="${m}" width="${W - 2 * m}" height="${H - 2 * m}" preserveAspectRatio="xMidYMid meet"/>`;
  const ix = tarotIndex(face, t);
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" class="art-face">${shell(t.face, t)}${img}${ix}<g transform="rotate(180 ${W / 2} ${H / 2})">${ix}</g></svg>`;
}

/** One of Switcheroo's own cards. Mirrors drawSwitch in CardPainter.kt. */
function switchSvg(face: string, t: CardTheme): string {
  const W = G.width, H = G.height, S = G.switch;
  const key = face.slice("switch/".length);
  const colour = key.includes("-") ? key.split("-")[0] : undefined;
  const value = key.includes("-") ? key.slice(key.indexOf("-") + 1) : key;
  const fill = colour ? S.colours[colour] : S.wild;
  const font = FONTS.sans;
  const cx = W / 2, cy = H / 2;
  const glyph = (d: string, x: number, y: number, size: number, c: string) =>
    `<path d="${d}" fill="${c}" transform="translate(${x - size / 2} ${y - size / 2}) scale(${size / 100})"/>`;
  const text = (s: string, x: number, baseline: number, size: number, c: string) =>
    `<text x="${x}" y="${baseline}" font-size="${size}" text-anchor="middle" font-weight="700" fill="${c}" font-family="${font}">${s}</text>`;
  const wheel = (x: number, y: number, r: number) => Object.values(S.colours).map((hx, i) => {
    const a0 = (-90 + i * 90) * Math.PI / 180, a1 = (i * 90) * Math.PI / 180;
    return `<path d="M${x} ${y} L${x + r * Math.cos(a0)} ${y + r * Math.sin(a0)} A${r} ${r} 0 0 1 ${x + r * Math.cos(a1)} ${y + r * Math.sin(a1)} Z" fill="${hx}"/>`;
  }).join("");
  const p = S.panel.size;
  const parts = [shell(fill, t), `<rect x="${(W - p) / 2}" y="${(H - p) / 2}" width="${p}" height="${p}" rx="${S.panel.radius}" fill="#fff"/>`];
  switch (value) {
    case "skip": case "reverse": parts.push(glyph(S.glyphs[value], cx, cy, 120, fill)); break;
    case "draw2": parts.push(text("+2", cx, cy + S.centreText * 0.36, S.centreText, fill)); break;
    case "wild": parts.push(wheel(cx, cy, S.wheel)); break;
    case "wild4": parts.push(wheel(cx, cy, S.wheel), text("+4", cx, cy + S.centreText * 0.3, S.centreText * 0.8, "#fff")); break;
    case "swap": parts.push(wheel(cx, cy, S.wheel), glyph(S.glyphs.swap, cx, cy, 96, "#fff")); break;
    default: parts.push(text(value, cx, cy + S.centreText * 0.36, S.centreText, fill));
  }
  const x = G.index.x + 4;
  const corner = [
    value === "skip" || value === "reverse" || value === "swap" ? glyph(S.glyphs[value], x, 34, S.cornerText, "#fff")
      : value === "wild" ? wheel(x, 34, S.cornerText * 0.42)
      : text(value === "draw2" ? "+2" : value === "wild4" ? "+4" : value, x, 48, S.cornerText, "#fff"),
    colour ? glyph(S.symbols[colour], x, 76, S.cornerSymbol, "#fff") : "",
  ].join("");
  parts.push(corner, `<g transform="rotate(180 ${cx} ${cy})">${corner}</g>`);
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" class="art-face">${parts.join("")}</svg>`;
}

/** One of Tee Time's own cards. Mirrors drawTee in CardPainter.kt. */
function teeSvg(face: string, t: CardTheme): string {
  const W = G.width, H = G.height, T = G.tee;
  const key = face.slice("tee/".length);
  const n = Number(key);
  const fill = key === "eagle" ? T.eagle : key === "mulligan" ? T.mulligan : T.bands[n <= 4 ? "fairway" : n <= 8 ? "rough" : "hazard"];
  const font = FONTS.sans;
  const cx = W / 2, cy = H / 2;
  const glyph = (d: string, x: number, y: number, size: number, c: string) =>
    `<path d="${d}" fill="${c}" transform="translate(${x - size / 2} ${y - size / 2}) scale(${size / 100})"/>`;
  const text = (s: string, x: number, baseline: number, size: number, c: string) =>
    `<text x="${x}" y="${baseline}" font-size="${size}" text-anchor="middle" font-weight="700" fill="${c}" font-family="${font}">${s}</text>`;
  // The ball: white, with a ring of faint dimples.
  const dimples = Array.from({ length: 10 }, (_, i) => {
    const a = (i / 10) * Math.PI * 2;
    return `<circle cx="${cx + Math.cos(a) * T.ball * 0.8}" cy="${cy + Math.sin(a) * T.ball * 0.8}" r="${T.dimple}" fill="#000" opacity="0.07"/>`;
  }).join("");
  const parts = [shell(fill, t), `<circle cx="${cx}" cy="${cy}" r="${T.ball}" fill="#fff"/>`, dimples];
  if (key === "eagle") parts.push(glyph(T.glyphs.wing, cx, cy - 14, 112, fill), text("−3", cx, cy + 58, 38, fill));
  else if (key === "mulligan") parts.push(glyph(T.glyphs.flag, cx + 4, cy, 104, fill));
  else parts.push(text(key, cx, cy + T.centreText * 0.36, T.centreText, fill));
  // 6 and 9 are underlined, so they read the right way up in the turned corner.
  const bar = (x: number, y: number, w: number, h: number, c: string) => key === "6" || key === "9" ? `<rect x="${x - w / 2}" y="${y}" width="${w}" height="${h}" rx="${h / 2}" fill="${c}"/>` : "";
  if (key === "6" || key === "9") parts.push(bar(cx, cy + T.centreText * 0.36 + 8, T.centreText * 0.46, 7, fill));
  const x = G.index.x + 4;
  const corner = key === "eagle" ? text("−3", x + 2, 50, T.cornerText * 0.8, "#fff")
    : key === "mulligan" ? glyph(T.glyphs.flag, x, 36, T.cornerGlyph, "#fff")
    : text(key, x + (key.length > 1 ? 4 : 0), 50, T.cornerText, "#fff") + bar(x, 54, T.cornerText * 0.5, 4, "#fff");
  parts.push(corner, `<g transform="rotate(180 ${cx} ${cy})">${corner}</g>`);
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" class="art-face">${parts.join("")}</svg>`;
}

/** An SVG string for the back of a card in this theme. */
/** The theme's back; [W] x [H] in card units for a pack deck of another shape (the pattern is cut to fit, not squashed). */
export function backSvg(t: CardTheme, W: number = G.width, H: number = G.height, R: number = G.radius): string {
  const key = `b|${W}|${H}|${R}|${JSON.stringify(t)}`;
  const hit = cache.get(key);
  if (hit) return hit;
  const b = G.border, m = 14;
  const id = `jcb-${t.back.slice(1)}${W === G.width && H === G.height ? "" : `-${Math.round(W)}x${Math.round(H)}`}`;
  const lines: string[] = [];
  // A diagonal lattice inside the frame.
  for (let k = -H; k < W + H; k += 22) {
    lines.push(`M${k} ${m} L${k + (H - 2 * m)} ${H - m}`, `M${k + (H - 2 * m)} ${m} L${k} ${H - m}`);
  }
  const clip = `<clipPath id="${id}"><rect x="${m}" y="${m}" width="${W - 2 * m}" height="${H - 2 * m}" rx="10"/></clipPath>`;
  const medallion = (["S", "H", "C", "D"] as SuitCode[]).map((s, i) => {
    const a = (i * Math.PI) / 2 - Math.PI / 2;
    return pip(s, W / 2 + Math.cos(a) * 24, H / 2 + Math.sin(a) * 24, 24, false, t.backAccent);
  }).join("");
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" class="art-back"><defs>${clip}</defs>` +
    `<rect x="${b / 2}" y="${b / 2}" width="${W - b}" height="${H - b}" rx="${R}" fill="${t.back}" stroke="${t.edge}" stroke-width="${b}"/>` +
    `<g clip-path="url(#${id})"><path d="${lines.join(" ")}" stroke="${t.backPattern}" stroke-width="1.6" opacity="0.55" fill="none"/></g>` +
    `<rect x="${m}" y="${m}" width="${W - 2 * m}" height="${H - 2 * m}" rx="10" fill="none" stroke="${t.backPattern}" stroke-width="2.5"/>` +
    `<circle cx="${W / 2}" cy="${H / 2}" r="44" fill="${t.back}" stroke="${t.backAccent}" stroke-width="3"/>${medallion}</svg>`;
  cache.set(key, svg);
  return svg;
}

// ---------------------------------------------------------------- text cards (Say What?)

/**
 * Text card geometry and sizes, in card units (250 x 350). The same numbers are in CardPainter.kt (TEXT): change both.
 * Words wrap in the box from (x, top) to (x + w, bottom), at the largest size from `max` down that fits: whole words
 * down to `keep`, then breaking a long word (with a hyphen) rather than going smaller, down to `min`.
 */
export const TEXT = { x: 20, w: 210, top: 30, bottom: 286, max: 40, keep: 32, min: 20, step: 2, line: 1.18, blankEm: 2.4,
  markX: 20, markY: 306, mark: 24, brandX: 52, brandY: 326, brand: 19 };
const BRAND_FONT = "'JC Flex', system-ui, sans-serif";
const BLANK = /_{3,}/g;

let measureCtx: CanvasRenderingContext2D | null = null;
function measure(text: string, size: number, weight: number): number {
  measureCtx ??= document.createElement("canvas").getContext("2d");
  if (!measureCtx) return text.length * size * 0.55;
  measureCtx.font = `${weight} ${size}px ${BRAND_FONT}`;
  return measureCtx.measureText(text).width;
}

/** A line of a text card: pieces of words and blanks, with their x positions. */
type Piece = { text?: string; blank?: boolean; x: number; w: number };

/**
 * The words of a card as tokens to lay out: whole words, or parts of a word after a hyphen ("world-", "famous"),
 * which join the part before with no space. With [split], a word too long for a line is cut, with a hyphen.
 * Mirrors textTokens() in CardPainter.kt.
 */
function textTokens(text: string, size: number, weight: number, width: number, split: boolean): { t: string; join: boolean }[] {
  const out: { t: string; join: boolean }[] = [];
  for (const word of text.split(/\s+/).filter(Boolean)) {
    word.split(/(?<=-)(?=.)/).forEach((part, k) => {
      if (split && !/_{3,}/.test(part) && measure(part, size, weight) > width) {
        let cur = "", first = true;
        for (const ch of part) {
          if (cur && measure(cur + ch + "-", size, weight) > width) { out.push({ t: cur + "-", join: !first || k > 0 }); first = false; cur = ch; } else cur += ch;
        }
        out.push({ t: cur, join: !first || k > 0 });
      } else out.push({ t: part, join: k > 0 });
    });
  }
  return out;
}

/** Words wrapped into lines at [size]: each line's pieces, or null if a token alone is wider than the box. */
export function wrapText(text: string, size: number, weight: number, width: number, blankEm: number, split = false): Piece[][] | null {
  const space = measure(" ", size, weight);
  const lines: Piece[][] = [];
  let line: Piece[] = [], x = 0;
  for (const { t: word, join } of textTokens(text, size, weight, width, split)) {
    // A token may hold blanks with punctuation round them ("____." or "(____)").
    const parts: Piece[] = [];
    let wx = 0, at = 0;
    for (const m of word.matchAll(BLANK)) {
      if (m.index! > at) { const t = word.slice(at, m.index); const w = measure(t, size, weight); parts.push({ text: t, x: wx, w }); wx += w; }
      parts.push({ blank: true, x: wx, w: size * blankEm }); wx += size * blankEm;
      at = m.index! + m[0].length;
    }
    if (at < word.length) { const t = word.slice(at); const w = measure(t, size, weight); parts.push({ text: t, x: wx, w }); wx += w; }
    if (wx > width) return null;
    const gap = join ? 0 : space;
    if (line.length && x + gap + wx > width) { lines.push(line); line = []; x = 0; }
    const base = line.length ? x + gap : 0;
    for (const p of parts) line.push({ ...p, x: base + p.x });
    x = base + wx;
  }
  if (line.length) lines.push(line);
  return lines;
}

/** The largest size the words fit at, and their lines (see TEXT). */
export function fitText(text: string, weight: number): { size: number; lines: Piece[][] } {
  const T = TEXT;
  const fits = (sz: number, split: boolean) => { const l = wrapText(text, sz, weight, T.w, T.blankEm, split); return l && l.length * sz * T.line <= T.bottom - T.top ? l : null; };
  for (let sz = T.max; sz >= T.keep; sz -= T.step) { const l = fits(sz, false); if (l) return { size: sz, lines: l }; }
  for (let sz = T.max; sz >= T.min; sz -= T.step) { const l = fits(sz, true); if (l) return { size: sz, lines: l }; }
  return { size: T.min, lines: wrapText(text, T.min, weight, T.w, T.blankEm, true) ?? [] };
}

const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");

/**
 * A text card: a prompt on the theme's primary container color with each blank as a rounded slot, or an answer on the
 * card's paper, words in JC Flex; a speech-bubble mark and "Say What?" at the foot ("PICK 2" in its place on a prompt
 * that takes more than one). Mirrors drawText in CardPainter.kt.
 */
export function textCardSvg(c: CardFace, t: CardTheme, colors: PromptColors): string {
  const key = `t|${c.kind}|${c.text}|${c.pick}|${t.face}|${t.ink}|${t.edge}|${colors.fill}|${colors.ink}`;
  const hit = cache.get(key);
  if (hit) return hit;
  const T = TEXT, W = G.width, H = G.height, b = G.border;
  const prompt = c.kind === "prompt";
  const fill = prompt ? colors.fill : t.face, ink = prompt ? colors.ink : t.ink;
  const weight = prompt ? 750 : 650;
  const text = c.text ?? "";
  const { size, lines } = fitText(text, weight);
  const parts: string[] = [];
  parts.push(`<rect x="${b / 2}" y="${b / 2}" width="${W - b}" height="${H - b}" rx="${G.radius}" fill="${fill}" stroke="${t.edge}" stroke-width="${b}"/>`);
  lines.forEach((ln, i) => {
    const y = T.top + size * (0.9 + i * T.line);
    for (const p of ln) {
      if (p.blank) parts.push(`<rect x="${(T.x + p.x).toFixed(1)}" y="${(y - size * 0.72).toFixed(1)}" width="${p.w.toFixed(1)}" height="${(size * 0.86).toFixed(1)}" rx="${(size * 0.43).toFixed(1)}" fill="${ink}" fill-opacity="0.22"/>`);
      else parts.push(`<text x="${(T.x + p.x).toFixed(1)}" y="${y.toFixed(1)}" font-size="${size}" font-weight="${weight}" fill="${ink}" font-family="${BRAND_FONT}" style="font-variation-settings:'ROND' 100">${esc(p.text!)}</text>`);
    }
  });
  // The foot: a small speech bubble, then the game's name or how many answers the prompt takes.
  const m = T.mark, mx = T.markX, my = T.markY;
  parts.push(`<g fill="${ink}" fill-opacity="0.75"><rect x="${mx}" y="${my}" width="${m}" height="${m * 0.74}" rx="${m * 0.3}"/><path d="M${mx + m * 0.22} ${my + m * 0.68} l${-m * 0.06} ${m * 0.3} l${m * 0.32} ${-m * 0.3} z"/></g>`);
  const picks = Math.max(1, Math.min(3, c.pick ?? ((text.match(BLANK) ?? []).length || 1)));
  if (prompt && picks > 1) {
    parts.push(`<rect x="${T.brandX}" y="${T.markY - 4}" width="84" height="30" rx="15" fill="${ink}"/>`,
      `<text x="${T.brandX + 42}" y="${T.markY + 17}" font-size="18" font-weight="800" text-anchor="middle" fill="${fill}" font-family="${BRAND_FONT}">PICK ${picks}</text>`);
  } else parts.push(`<text x="${T.brandX}" y="${T.brandY}" font-size="${T.brand}" font-weight="800" fill="${ink}" fill-opacity="0.75" font-family="${BRAND_FONT}" style="font-variation-settings:'ROND' 100">Say What?</text>`);
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" class="art-face">${parts.join("")}</svg>`;
  cache.set(key, svg);
  return svg;
}

/** Forgets drawn text cards (once the brand font has loaded, so they are measured again with it). */
export function clearTextCards() { for (const k of [...cache.keys()]) if (k.startsWith("t|")) cache.delete(k); }

