// SPDX-License-Identifier: GPL-3.0-or-later
// Shared design tokens and card geometry (design/*.json), the same files the Android app reads.
import cardsJson from "../../design/cards.json";
import themesJson from "../../design/themes.json";

export type SuitCode = "S" | "H" | "C" | "D" | "T";

export interface CardTheme {
  face: string; edge: string; ink: string; red: string;
  court: string; courtLine: string;
  back: string; backPattern: string; backAccent: string;
  selected: string; font: "serif" | "sans";
}

export interface Theme {
  id: string; name: string; dark: boolean;
  table: { base: string; center: string; line: string };
  card: CardTheme;
  ui: { primary: string; onPrimary: string; secondary: string; tertiary: string; surface: string; onSurface: string; onTable: string };
}

export interface Spring { damping: number; stiffness: number }

export const cards = cardsJson as unknown as {
  width: number; height: number; radius: number; border: number;
  suits: Record<SuitCode, string>; star: string;
  index: { x: number; rankBaseline: number; rankSize: number; pipTop: number; pipSize: number };
  pips: { size: number; aceSize: number; layouts: Record<string, [number, number][]> };
  court: { insetX: number; insetY: number; radius: number; letterSize: number; pipSize: number };
  switch: {
    colours: Record<string, string>; wild: string; symbols: Record<string, string>; glyphs: Record<string, string>;
    panel: { size: number; radius: number }; centreText: number; cornerText: number; cornerSymbol: number; wheel: number;
  };
  tee: {
    bands: Record<string, string>; eagle: string; mulligan: string; glyphs: Record<string, string>;
    ball: number; dimple: number; centreText: number; cornerText: number; cornerGlyph: number;
  };
};

export const tokens = themesJson as unknown as {
  themes: Theme[];
  fourColor: Record<SuitCode, string>;
  fourColorDark: Record<SuitCode, string>;
  /** A round's wild cards (5-Star Rummy) are drawn on amber, the same in every theme, with the light cards' suit colors. */
  wildCard: { face: string; edge: string; ink: string; red: string; court: string; courtLine: string };
  motion: { move: Spring; lift: Spring; dealStaggerMs: number };
  layout: { cardAspect: number; handOverlapMin: number; handMaxRotate: number; liftFraction: number };
  avatarColors: string[];
  avatarEmoji: string[];
};

/** The circle color for a player's color index; 0 and unknown values get a stable pick from [fallback]. */
export function avatarColor(color: number, fallback = 0): string {
  const n = tokens.avatarColors.length - 1;
  const i = color >= 1 && color <= n ? color : 1 + (((fallback % n) + n) % n);
  return tokens.avatarColors[i];
}

export function theme(id: string): Theme {
  return tokens.themes.find((t) => t.id === id) ?? tokens.themes[0];
}

/**
 * A CSS linear() easing that follows a damped spring from 0 to 1, and how long it takes to settle.
 * Same spring parameters as Compose's spring(dampingRatio, stiffness), so both apps move alike.
 */
export function springEasing(s: Spring): { easing: string; ms: number } {
  const w = Math.sqrt(s.stiffness), z = s.damping, dt = 1 / 120;
  let x = 0, v = 0, t = 0;
  const pts: number[] = [];
  let still = 0;
  while (t < 3 && still < 12) {
    const a = -s.stiffness * (x - 1) - 2 * z * w * v;
    v += a * dt; x += v * dt; t += dt;
    pts.push(x);
    still = Math.abs(x - 1) < 0.002 && Math.abs(v) < 0.02 ? still + 1 : 0;
  }
  const step = Math.max(1, Math.floor(pts.length / 40));
  const sampled = pts.filter((_, i) => i % step === 0).map((p) => +p.toFixed(4));
  sampled[sampled.length - 1] = 1;
  return { easing: `linear(0, ${sampled.join(", ")})`, ms: Math.round(t * 1000) };
}
