// SPDX-License-Identifier: GPL-3.0-or-later
// The app's own pack checker and face resolver (core/src/jsMain PackTools.kt), compiled from Kotlin to JavaScript.
// @ts-ignore: a generated UMD module without type definitions
import * as lib from "../../../core/build/dist/js/productionLibrary/JustCards-core.js";

interface Tools {
  check(names: string[], data: Int8Array[], stored: boolean[]): string;
  drawDeck(deckJson: string, imagesJson: string, lang: string): string;
  imageInfo(data: Int8Array): string | null;
  sha256(data: Int8Array): string;
}
// eslint-disable-next-line @typescript-eslint/no-explicit-any
const T: Tools = (lib as any).io.github.amruthwo.justcards.core.pack.PackTools;
const i8 = (b: Uint8Array) => new Int8Array(b.buffer, b.byteOffset, b.byteLength);

export type CheckResult = { ok: true; key: string; id: string } | { ok: false; reason: string };
export function check(entries: { name: string; data: Uint8Array; stored: boolean }[]): CheckResult {
  return JSON.parse(T.check(entries.map((e) => e.name), entries.map((e) => i8(e.data)), entries.map((e) => e.stored)));
}
export function drawDeck(deck: unknown, images: Record<string, [number, number]>, lang: string): import("../packs").DrawDeck | { error: string } {
  return JSON.parse(T.drawDeck(JSON.stringify(deck), JSON.stringify(images), lang));
}
export function imageInfo(b: Uint8Array): { type: string; width: number; height: number; animated: boolean } | null {
  const s = T.imageInfo(i8(b));
  return s ? JSON.parse(s) : null;
}
export function sha256(b: Uint8Array): string { return T.sha256(i8(b)); }
