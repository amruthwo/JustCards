// SPDX-License-Identifier: GPL-3.0-or-later
// Draws cards as SVG from design/cards.json. Mirrors app/.../ui/cards/CardPainter.kt: change both together.
import { cards as G, CardTheme, SuitCode, tokens } from "./design";

export interface CardFace { rank?: string; suit?: SuitCode; red?: boolean }

const FONTS = { serif: "Georgia, 'Noto Serif', 'Times New Roman', serif", sans: "system-ui, -apple-system, Roboto, 'Helvetica Neue', sans-serif" };
const ORNAMENT: Record<string, string> = {
  K: "M8 72 L8 30 L28 50 L50 18 L72 50 L92 30 L92 72 Z",
  Q: "M10 72 L18 34 L34 52 L50 24 L66 52 L82 34 L90 72 Z M50 6 A8 8 0 1 1 49.9 6 Z",
  J: "M6 72 C10 40 30 26 50 22 C70 26 90 40 94 72 Z M50 22 L50 6",
};

const cache = new Map<string, string>();

function suitColor(t: CardTheme, suit: SuitCode | undefined, red: boolean, fourColor: boolean, dark: boolean): string {
  if (fourColor && suit) return (dark ? tokens.fourColorDark : tokens.fourColor)[suit];
  return red ? t.red : t.ink;
}

function pip(suit: SuitCode, cx: number, cy: number, size: number, flip: boolean, fill: string): string {
  const s = size / 100;
  const rot = flip ? ` rotate(180 ${cx} ${cy})` : "";
  return `<path d="${G.suits[suit]}" fill="${fill}" transform="${rot.trim()} translate(${cx - size / 2} ${cy - size / 2}) scale(${s})"/>`;
}

function index(rank: string, suit: SuitCode | undefined, color: string, font: string, joker: boolean): string {
  const ix = G.index;
  if (joker) {
    const letters = "JOKER".split("").map((ch, i) =>
      `<text x="${ix.x}" y="${40 + i * 30}" font-size="30" text-anchor="middle" font-weight="700" fill="${color}" font-family="${font}">${ch}</text>`);
    return letters.join("");
  }
  const narrow = rank === "10" ? ` textLength="${ix.rankSize * 0.92}" lengthAdjust="spacingAndGlyphs"` : "";
  const text = `<text x="${ix.x}" y="${ix.rankBaseline}" font-size="${ix.rankSize}" text-anchor="middle" font-weight="700" fill="${color}" font-family="${font}"${narrow}>${rank}</text>`;
  return text + (suit ? pip(suit, ix.x, ix.pipTop + ix.pipSize / 2, ix.pipSize, false, color) : "");
}

/** An SVG string for one card face (viewBox = card size). */
export function faceSvg(c: CardFace, t: CardTheme, opts: { fourColor?: boolean; dark?: boolean } = {}): string {
  const key = `f|${JSON.stringify(c)}|${JSON.stringify(t)}|${opts.fourColor}|${opts.dark}`;
  const hit = cache.get(key);
  if (hit) return hit;
  const W = G.width, H = G.height, b = G.border;
  const joker = c.rank === "JK";
  const color = suitColor(t, c.suit, !!c.red, !!opts.fourColor, !!opts.dark);
  const font = FONTS[t.font];
  const parts: string[] = [];
  parts.push(`<rect x="${b / 2}" y="${b / 2}" width="${W - b}" height="${H - b}" rx="${G.radius}" fill="${t.face}" stroke="${t.edge}" stroke-width="${b}"/>`);
  const corner = index(joker ? "" : c.rank ?? "", c.suit, color, font, joker);
  parts.push(corner, `<g transform="rotate(180 ${W / 2} ${H / 2})">${corner}</g>`);

  const rank = c.rank ?? "";
  if (joker) {
    const C = G.court;
    parts.push(`<rect x="${C.insetX}" y="${C.insetY}" width="${W - 2 * C.insetX}" height="${H - 2 * C.insetY}" rx="${C.radius}" fill="${t.court}" stroke="${t.courtLine}" stroke-width="2"/>`);
    const s = 120 / 100;
    parts.push(`<path d="${G.star}" fill="${color}" transform="translate(${W / 2 - 60} ${H / 2 - 66}) scale(${s})"/>`);
    parts.push(`<text x="${W / 2}" y="${H / 2 + 84}" font-size="26" text-anchor="middle" font-weight="700" letter-spacing="3" fill="${color}" font-family="${font}">JOKER</text>`);
  } else if (rank === "J" || rank === "Q" || rank === "K") {
    const C = G.court;
    const x0 = C.insetX, y0 = C.insetY, w = W - 2 * x0, h = H - 2 * y0;
    parts.push(`<rect x="${x0}" y="${y0}" width="${w}" height="${h}" rx="${C.radius}" fill="${t.court}" stroke="${t.courtLine}" stroke-width="2"/>`);
    parts.push(`<line x1="${x0 + 10}" y1="${H / 2}" x2="${x0 + w - 10}" y2="${H / 2}" stroke="${t.courtLine}" stroke-width="1.5"/>`);
    const half = (inner: string) => inner + `<g transform="rotate(180 ${W / 2} ${H / 2})">${inner}</g>`;
    const orn = `<path d="${ORNAMENT[rank]}" fill="none" stroke="${t.courtLine}" stroke-width="5" stroke-linejoin="round" transform="translate(${W / 2 - 22} ${y0 + 10}) scale(0.44)"/>`;
    const letter = `<text x="${W / 2 - 18}" y="${H / 2 - 22}" font-size="${C.letterSize * 0.8}" text-anchor="middle" font-weight="700" fill="${color}" font-family="${font}">${rank}</text>`;
    const p = c.suit ? pip(c.suit, W / 2 + 34, H / 2 - 50, C.pipSize * 0.8, false, color) : "";
    parts.push(half(orn + letter + p));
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

/** An SVG string for the back of a card in this theme. */
export function backSvg(t: CardTheme): string {
  const key = `b|${JSON.stringify(t)}`;
  const hit = cache.get(key);
  if (hit) return hit;
  const W = G.width, H = G.height, b = G.border, m = 14;
  const lines: string[] = [];
  // A diagonal lattice inside the frame.
  for (let k = -H; k < W + H; k += 22) {
    lines.push(`M${k} ${m} L${k + (H - 2 * m)} ${H - m}`, `M${k + (H - 2 * m)} ${m} L${k} ${H - m}`);
  }
  const clip = `<clipPath id="jcb-${t.back.slice(1)}"><rect x="${m}" y="${m}" width="${W - 2 * m}" height="${H - 2 * m}" rx="10"/></clipPath>`;
  const medallion = (["S", "H", "C", "D"] as SuitCode[]).map((s, i) => {
    const a = (i * Math.PI) / 2 - Math.PI / 2;
    return pip(s, W / 2 + Math.cos(a) * 24, H / 2 + Math.sin(a) * 24, 24, false, t.backAccent);
  }).join("");
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" class="art-back"><defs>${clip}</defs>` +
    `<rect x="${b / 2}" y="${b / 2}" width="${W - b}" height="${H - b}" rx="${G.radius}" fill="${t.back}" stroke="${t.edge}" stroke-width="${b}"/>` +
    `<g clip-path="url(#jcb-${t.back.slice(1)})"><path d="${lines.join(" ")}" stroke="${t.backPattern}" stroke-width="1.6" opacity="0.55" fill="none"/></g>` +
    `<rect x="${m}" y="${m}" width="${W - 2 * m}" height="${H - 2 * m}" rx="10" fill="none" stroke="${t.backPattern}" stroke-width="2.5"/>` +
    `<circle cx="${W / 2}" cy="${H / 2}" r="44" fill="${t.back}" stroke="${t.backAccent}" stroke-width="3"/>${medallion}</svg>`;
  cache.set(key, svg);
  return svg;
}
