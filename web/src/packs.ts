// SPDX-License-Identifier: GPL-3.0-or-later
// Cards from .jcdx packs. The host sends each deck ready to draw (core pack/Faces.kt DrawDeck) at
// /packs/<key>/deck/<deck>.json; this draws it as SVG. Mirrors app/.../ui/cards/PackPainter.kt: change both together.
import { cards as G, CardTheme, SuitCode } from "./design";
import { backSvg } from "./cards";

interface Shape { width: number; height: number; radius: number }
interface DrawCorner { label: string; suit?: SuitCode; path?: string; viewBox?: number[]; colour?: string }
interface DrawElement {
  type: string; x?: number; y?: number; w?: number; h?: number; radius?: number; fill?: string; stroke?: string; strokeWidth?: number;
  path?: string; viewBox?: number[]; text?: string; size?: number; align?: string; font?: string; weight?: string; maxWidth?: number;
  rotate?: number; image?: string; cell?: number; columns?: number; rows?: number; fit?: string; pw?: number; ph?: number; value?: number; suit?: SuitCode;
}
export interface DrawFace { background?: string; elements: DrawElement[] }
export interface DrawCard { id: string; name: string; corner?: DrawCorner; face: DrawFace; back?: DrawFace }
export interface DrawDeck { id: string; name: string; shape: Shape; back?: DrawFace | null; cards: DrawCard[] }

/** Where a pack picture is fetched from: the host's /packs/ by default; the deck builder passes its own. */
export type ImageUrl = (key: string, path: string) => string;
/** Where decks and pictures come from: the host's /packs/, or in Play solo the packs kept in the page (setPackSource). */
export interface PackSource { deck(key: string, deck: string): Promise<DrawDeck>; image: ImageUrl }
let source: PackSource = {
  deck: (key, deck) => fetch(`packs/${encodeURIComponent(key)}/deck/${encodeURIComponent(deck)}.json`)
    .then((r) => (r.ok ? r.json() : Promise.reject(new Error(String(r.status))))),
  image: (key, path) => `packs/${encodeURIComponent(key)}/${path.split("/").map(encodeURIComponent).join("/")}`,
};
export function setPackSource(s: PackSource) { source = s; decks.clear(); }
const hostImage: ImageUrl = (key, path) => source.image(key, path);

const decks = new Map<string, DrawDeck | "loading" | "failed">();
let changed: () => void = () => {};
/** Goes up each time a deck arrives, so cached card faces are drawn again. */
export let packsVersion = 0;

/** Called when a deck has arrived and cards should be drawn again. */
export function onPacksLoaded(f: () => void) { changed = f; }

/** "pack/<key>/<deck>/<card>" → its parts. */
function parse(face: string): { key: string; deck: string; card: string } | null {
  const p = face.split("/");
  return p.length === 4 && p[0] === "pack" ? { key: p[1], deck: p[2], card: p[3] } : null;
}

function deckFor(key: string, deck: string): DrawDeck | null {
  const k = `${key}/${deck}`;
  const d = decks.get(k);
  if (d === undefined) {
    decks.set(k, "loading");
    source.deck(key, deck)
      .then((j: DrawDeck) => { decks.set(k, j); packsVersion++; changed(); })
      .catch(() => decks.set(k, "failed"));
    return null;
  }
  return typeof d === "string" ? null : d;
}

function cardFor(face: string): { deck: DrawDeck; card: DrawCard; key: string } | null {
  const p = parse(face);
  if (!p) return null;
  const deck = deckFor(p.key, p.deck);
  const card = deck?.cards.find((c) => c.id === p.card);
  return deck && card ? { deck, card, key: p.key } : null;
}

export function isPackFace(face?: string): boolean { return !!face && face.startsWith("pack/"); }

/** A pack card's name, for screen readers; "card" until its deck has arrived. */
export function packCardName(face: string): string { return cardFor(face)?.card.name ?? "card"; }

const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
const FONTS = { serif: "Georgia, 'Noto Serif', 'Times New Roman', serif", sans: "system-ui, -apple-system, Roboto, 'Helvetica Neue', sans-serif" };

function suitFill(t: CardTheme, suit: SuitCode) { return suit === "H" || suit === "D" ? t.red : t.ink; }

/** A card face's SVG elements in its own shape units. */
function faceParts(f: DrawFace, shape: Shape, key: string, t: CardTheme, img: ImageUrl = hostImage): string {
  const out: string[] = [];
  const W = shape.width, H = shape.height;
  out.push(`<rect x="0" y="0" width="${W}" height="${H}" rx="${shape.radius}" fill="${f.background ?? t.face}"/>`);
  for (const e of f.elements) {
    const x = e.x ?? 0, y = e.y ?? 0, w = e.w ?? 0, h = e.h ?? 0;
    const paint = `fill="${e.fill ?? "none"}"${e.stroke ? ` stroke="${e.stroke}" stroke-width="${e.strokeWidth ?? 0}"` : ""}`;
    const turn = (cx: number, cy: number) => (e.rotate === 180 ? ` transform="rotate(180 ${cx} ${cy})"` : "");
    switch (e.type) {
      case "rect": out.push(`<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${e.radius ?? 0}" ${paint}/>`); break;
      case "ellipse": out.push(`<ellipse cx="${x + w / 2}" cy="${y + h / 2}" rx="${w / 2}" ry="${h / 2}" ${paint}/>`); break;
      case "path": {
        const d = e.suit ? G.suits[e.suit] : e.path ?? "";
        const vb = e.suit ? [0, 0, 100, 100] : e.viewBox;
        const fill = e.fill ?? (e.suit ? suitFill(t, e.suit) : "none");
        const p = `fill="${fill}"${e.stroke ? ` stroke="${e.stroke}" stroke-width="${e.strokeWidth ?? 0}"` : ""}`;
        if (vb && w > 0 && h > 0) {
          const s = Math.min(w / vb[2], h / vb[3]);
          const ox = x + (w - vb[2] * s) / 2, oy = y + (h - vb[3] * s) / 2;
          out.push(`<g${turn(x + w / 2, y + h / 2)}><path d="${esc(d)}" ${p} transform="translate(${ox} ${oy}) scale(${s}) translate(${-vb[0]} ${-vb[1]})"/></g>`);
        } else out.push(`<path d="${esc(d)}" ${p}/>`);
        break;
      }
      case "text": {
        const size = e.size ?? 24, text = e.text ?? "";
        const anchor = e.align === "centre" ? "middle" : e.align === "end" ? "end" : "start";
        const font = e.font === "display" ? FONTS[t.font] : FONTS.sans;
        // Shrink to fit: the text's width is estimated, as the page can't measure it before drawing.
        const fit = e.maxWidth && text.length * size * 0.56 > e.maxWidth ? ` textLength="${e.maxWidth}" lengthAdjust="spacingAndGlyphs"` : "";
        out.push(`<text x="${x}" y="${y}" font-size="${size}" text-anchor="${anchor}" font-weight="${e.weight === "bold" ? 700 : 400}" fill="${e.fill ?? t.ink}" font-family="${font}"${fit}${turn(x, y - size * 0.35)}>${esc(text)}</text>`);
        break;
      }
      case "image": {
        const href = esc(img(key, e.image!));
        const ar = e.fit === "contain" ? "xMidYMid meet" : "xMidYMid slice";
        if (e.cell !== undefined && e.columns && e.rows && e.pw && e.ph) {
          const cw = e.pw / e.columns, ch = e.ph / e.rows;
          const cx = (e.cell % e.columns) * cw, cy = Math.floor(e.cell / e.columns) * ch;
          out.push(`<svg x="${x}" y="${y}" width="${w}" height="${h}" viewBox="${cx} ${cy} ${cw} ${ch}" preserveAspectRatio="${ar}"><image href="${href}" width="${e.pw}" height="${e.ph}"/></svg>`);
        } else out.push(`<image href="${href}" x="${x}" y="${y}" width="${w}" height="${h}" preserveAspectRatio="${ar}"/>`);
        break;
      }
      case "pips": {
        const n = String(e.value ?? 0);
        const size = G.pips.size * (w / G.width), ace = G.pips.aceSize * (w / G.width);
        const d = e.suit ? G.suits[e.suit] : e.path ?? "";
        const vb = e.suit ? [0, 0, 100, 100] : e.viewBox ?? [0, 0, 100, 100];
        const fill = e.fill ?? (e.suit ? suitFill(t, e.suit) : t.ink);
        for (const [fx, fy] of G.pips.layouts[n] ?? []) {
          const s = n === "1" ? ace : size;
          const px = x + fx * w, py = y + fy * h, k = s / Math.max(vb[2], vb[3]);
          const flip = fy > 0.5 && n !== "1" ? ` rotate(180 ${px} ${py})` : "";
          out.push(`<path d="${esc(d)}" fill="${fill}" transform="${flip.trim()} translate(${px - s / 2} ${py - s / 2}) scale(${k}) translate(${-vb[0]} ${-vb[1]})"/>`);
        }
        break;
      }
    }
  }
  return out.join("");
}

/** The corner tab the app adds, in standard card units, as on tarot cards: the label and a suit symbol under it. */
function corner(c: DrawCorner, t: CardTheme): string {
  const font = FONTS[t.font];
  const x = 8, y = 8, w = 46;
  const colour = c.suit ? suitFill(t, c.suit) : c.colour ?? t.ink;
  const hasSymbol = !!(c.suit || c.path);
  const narrow = c.label.length > 1 ? ` textLength="${Math.min(w - 10, c.label.length * 17)}" lengthAdjust="spacingAndGlyphs"` : "";
  let s = `<rect x="${x}" y="${y}" width="${w}" height="${hasSymbol ? 76 : 44}" rx="10" fill="${t.face}" stroke="${t.edge}" stroke-width="2"/>` +
    `<text x="${x + w / 2}" y="${y + 32}" font-size="30" text-anchor="middle" font-weight="700" fill="${colour}" font-family="${font}"${narrow}>${esc(c.label)}</text>`;
  if (hasSymbol) {
    const d = c.suit ? G.suits[c.suit] : c.path!;
    const vb = c.suit ? [0, 0, 100, 100] : c.viewBox ?? [0, 0, 100, 100];
    const size = 26, k = size / Math.max(vb[2], vb[3]);
    s += `<path d="${esc(d)}" fill="${colour}" transform="translate(${x + w / 2 - size / 2} ${y + 54 - size / 2}) scale(${k}) translate(${-vb[0]} ${-vb[1]})"/>`;
  }
  return s;
}

/** Where a deck of [shape] sits in a standard card: as large as fits, centered (a tarot shape: full height, narrower). */
function fitted(shape: Shape) {
  const W = G.width, H = G.height, b = G.border;
  const s = Math.min((W - b) / shape.width, (H - b) / shape.height);
  const w = shape.width * s, h = shape.height * s;
  return { s, w, h, x: (W - w) / 2, y: (H - h) / 2 };
}

/**
 * Draws a face in [shape] units at its own shape inside a standard card's space, fitted and centered: the card is as
 * tall as ours and narrower (or the other way round), and the table shows around it, not a border. A nested svg
 * clips it to the shape (no clipPath ids: the same back is shown many times, and repeated ids break clipping).
 */
function inCard(inner: string, shape: Shape, t: CardTheme, extra = ""): string {
  const W = G.width, H = G.height, b = G.border;
  const f = fitted(shape);
  const r = Math.min(shape.radius * f.s, G.radius);
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" class="art-face">` +
    `<rect x="${f.x}" y="${f.y}" width="${f.w}" height="${f.h}" rx="${r}" fill="${t.face}"/>` +
    `<svg x="${f.x}" y="${f.y}" width="${f.w}" height="${f.h}" viewBox="0 0 ${shape.width} ${shape.height}" overflow="hidden">${inner}</svg>` +
    `<rect x="${f.x + b / 2}" y="${f.y + b / 2}" width="${f.w - b}" height="${f.h - b}" rx="${r}" fill="none" stroke="${t.edge}" stroke-width="${b}"/>${extra}</svg>`;
}

/** The SVG for a pack card's face, or a plain placeholder while its deck is on its way. */
export function packFaceSvg(face: string, t: CardTheme): string {
  const hit = cardFor(face);
  if (!hit) return inCard("", { width: G.width, height: G.height, radius: G.radius }, t);
  return drawCardSvg(hit.deck, hit.card, t, hit.key);
}

/** One card of a ready-to-draw deck as SVG, its pictures from [img]. Used by the table and the deck builder. */
export function drawCardSvg(deck: DrawDeck, card: DrawCard, t: CardTheme, key = "", img: ImageUrl = hostImage): string {
  // Corner tabs keep their size and follow the card's edge in.
  const f = fitted(deck.shape);
  const c = card.corner ? `<g transform="translate(${f.x - G.border / 2} ${f.y - G.border / 2})">${corner(card.corner, t)}</g>` : "";
  const W = G.width, H = G.height;
  return inCard(faceParts(card.face, deck.shape, key, t, img), deck.shape, t, c ? `${c}<g transform="rotate(180 ${W / 2} ${H / 2})">${c}</g>` : "");
}

/** A deck's own back as SVG, or null if it uses the theme's. */
export function drawBackSvg(deck: DrawDeck, t: CardTheme, key = "", img: ImageUrl = hostImage): string | null {
  return deck.back ? inCard(faceParts(deck.back, deck.shape, key, t, img), deck.shape, t).replace('class="art-face"', 'class="art-back"') : null;
}

/**
 * A pack back, or null to use the theme's: "pack/<key>/<deck>" for a deck's back (a card's `back`, or the game's
 * vars.back), or "pack/<key>/<deck>/<card>" for a card with a back of its own.
 */
export function packBackSvg(ref: string | undefined, t: CardTheme): string | null {
  if (!ref) return null;
  const p = ref.split("/");
  if ((p.length !== 3 && p.length !== 4) || p[0] !== "pack") return null;
  const deck = deckFor(p[1], p[2]);
  if (!deck) return null;
  const own = p.length === 4 ? deck.cards.find((c) => c.id === p[3])?.back : null;
  if (own) return inCard(faceParts(own, deck.shape, p[1], t), deck.shape, t).replace('class="art-face"', 'class="art-back"');
  return drawBackSvg(deck, t, p[1]) ?? shapedThemeBack(deck.shape, t);
}

/** The theme's back at a deck's own shape (core names the deck for this only when its shape isn't ours). */
function shapedThemeBack(shape: Shape, t: CardTheme): string | null {
  if (Math.abs(shape.width * G.height - shape.height * G.width) < 0.01 * shape.width * G.height) return null;
  const f = fitted(shape), b = G.border;
  const inner = backSvg(t, f.w + b, f.h + b, Math.min(shape.radius * f.s, G.radius)).replace("<svg ", `<svg x="${f.x - b / 2}" y="${f.y - b / 2}" width="${f.w + b}" height="${f.h + b}" `);
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${G.width} ${G.height}" class="art-back">${inner}</svg>`;
}
