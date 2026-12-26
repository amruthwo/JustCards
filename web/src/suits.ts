// SPDX-License-Identifier: GPL-3.0-or-later
// The suit symbols in the table's texts, in the colors of a four- or five-color deck. As ui/SuitText.kt in the app.
import { tokens, type SuitCode } from "./design";

/** A star only right after a rank ("7★"), as it is also a joker's and a hint's mark. */
const SUITS = /[♠♥♦♣]|(?<=[0-9JQKA])★/g;
const CODES: Record<string, SuitCode> = { "♠": "S", "♥": "H", "♦": "D", "♣": "C", "★": "T" };
type Rgb = [number, number, number];

const parse = (hex: string): Rgb => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16)) as Rgb;
function css(c: string): { rgb: Rgb; a: number } | null {
  const n = c.match(/^rgba?\(([^)]*)\)/)?.[1].split(/[ ,/]+/).map(Number);
  return n ? { rgb: [n[0], n[1], n[2]], a: n[3] ?? 1 } : null;
}
function lum(c: Rgb): number {
  const [r, g, b] = c.map((v) => { const x = v / 255; return x <= 0.04045 ? x / 12.92 : ((x + 0.055) / 1.055) ** 2.4; });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
export function contrast(a: Rgb, b: Rgb): number {
  const [x, y] = [lum(a), lum(b)];
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}

/** The suit's color on [back]: the light or the dark set, whichever reads better, moved toward [text] until it is clear. */
export function suitOn(code: SuitCode, text: Rgb, back: Rgb): Rgb {
  if (code === "S") return text;
  const best = [tokens.fourColor, tokens.fourColorDark].map((m) => parse(m[code])).sort((a, b) => contrast(b, back) - contrast(a, back))[0];
  for (let i = 0; i <= 10; i++) {
    const c = best.map((v, k) => Math.round(v + ((text[k] - v) * i) / 10)) as Rgb;
    if (contrast(c, back) >= 3) return c;
  }
  return text;
}

/** Colors the suit symbols inside [root], or puts plain ones back when [on] is false. [felt]: what lies under it all. */
export function colorSuits(root: HTMLElement, on: boolean, felt: string) {
  for (const s of root.querySelectorAll(".suit")) s.replaceWith(s.textContent!.replace("\uFE0E", ""));
  root.normalize();
  if (!on) return;
  const walk = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
  const found: Text[] = [];
  while (walk.nextNode()) if ((walk.currentNode as Text).data.search(SUITS) >= 0) found.push(walk.currentNode as Text);
  for (const t of found) {
    const own = css(getComputedStyle(t.parentElement!).color)?.rgb ?? [0, 0, 0];
    let back = parse(felt);
    for (let e = t.parentElement; e; e = e.parentElement) {
      const b = css(getComputedStyle(e).backgroundColor);
      if (b && b.a > 0.9) { back = b.rgb; break; }
    }
    const out = document.createDocumentFragment();
    let from = 0;
    for (const m of t.data.matchAll(SUITS)) {
      out.append(t.data.slice(from, m.index));
      const s = document.createElement("span");
      s.className = "suit";
      s.textContent = m[0] + "\uFE0E"; // a letter that takes a color, not an emoji
      s.style.color = `rgb(${suitOn(CODES[m[0]], own, back).join(",")})`;
      out.append(s);
      from = m.index! + m[0].length;
    }
    out.append(t.data.slice(from));
    t.replaceWith(out);
  }
}
