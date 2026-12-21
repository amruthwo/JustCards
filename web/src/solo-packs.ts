// SPDX-License-Identifier: GPL-3.0-or-later
// Gallery packs in Play solo (docs/play). House of Cards on the website (docs/gallery/index.html) keeps the ids of the
// packs added with "Add to Play solo" in localStorage "jcSoloPacks". This page fetches each from the gallery on the
// same site, checks it against the gallery index (sha256), unzips it, has the app's own pack reader check and add it
// (core LocalTable.addPack), and keeps the file in IndexedDB so it plays offline. A newer version in the gallery
// replaces the kept one next time the page is online; a pack taken off the list is forgotten.
import { readZip } from "./builder/zip";
import { setPackSource } from "./packs";

/** What Play solo needs of its table (core jsMain LocalTable). */
export interface PackTable {
  addPack(names: string[], data: Int8Array[], stored: boolean[]): string;
  removePack(key: string): void;
  packFile(path: string): Int8Array | null;
  packType(path: string): string | null;
  sha256(data: Int8Array): string;
}
interface Kept { id: string; version: number; sha256: string; bytes: Uint8Array }
interface IndexEntry { id: string; version: number; file: string; sha256: string; uses?: string[] }

const WANT = "jcSoloPacks";
const GALLERY = "../gallery/";

/** The ids of the packs added for Play solo on this browser. */
export function wantedPacks(): string[] {
  try { return JSON.parse(localStorage.getItem(WANT) ?? "[]") as string[]; } catch { return []; }
}

function db(): Promise<IDBDatabase> {
  return new Promise((ok, fail) => {
    const r = indexedDB.open("jc-solo", 1);
    r.onupgradeneeded = () => r.result.createObjectStore("packs", { keyPath: "id" });
    r.onsuccess = () => ok(r.result);
    r.onerror = () => fail(r.error);
  });
}
function run<T>(d: IDBDatabase, mode: IDBTransactionMode, f: (s: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  return new Promise((ok, fail) => {
    const req = f(d.transaction("packs", mode).objectStore("packs"));
    req.onsuccess = () => ok(req.result);
    req.onerror = () => fail(req.error);
  });
}

const int8 = (b: Uint8Array) => new Int8Array(b.buffer, b.byteOffset, b.byteLength);

/**
 * Keeps gallery packs in the page for Play solo. [ready] adds the packs kept on this browser (quick, offline);
 * [update] then fetches what the gallery has that isn't kept yet, or is newer.
 */
export class SoloPacks {
  /** Pack id → the key it was added under, to take an older version away. */
  private keys = new Map<string, string>();
  private urls = new Map<string, string>();

  constructor(private t: PackTable) {
    // Pack cards are drawn from the decks and pictures kept here, as the host would serve them at /packs/.
    setPackSource({
      deck: (key, deck) => {
        const b = t.packFile(`${key}/deck/${deck}.json`);
        return b ? Promise.resolve(JSON.parse(new TextDecoder().decode(new Uint8Array(b.buffer, b.byteOffset, b.byteLength)))) : Promise.reject(new Error("no deck"));
      },
      image: (key, path) => {
        const p = `${key}/${path}`;
        let u = this.urls.get(p);
        if (!u) {
          const b = t.packFile(p);
          u = b ? URL.createObjectURL(new Blob([new Uint8Array(b.buffer, b.byteOffset, b.byteLength) as BlobPart], { type: t.packType(p) ?? "image/webp" })) : "";
          this.urls.set(p, u);
        }
        return u;
      },
    });
  }

  /** Unzips and adds one pack file; the reason it was refused, or null. */
  private async add(id: string, bytes: Uint8Array): Promise<string | null> {
    try {
      const entries = await readZip(bytes);
      const r = JSON.parse(this.t.addPack(entries.map((e) => e.name), entries.map((e) => int8(e.data)), entries.map((e) => e.stored))) as { ok: boolean; key?: string; reason?: string };
      if (!r.ok) return r.reason ?? "The pack couldn't be read.";
      const old = this.keys.get(id);
      if (old && old !== r.key) this.t.removePack(old);
      this.keys.set(id, r.key!);
      return null;
    } catch (e) {
      return e instanceof Error ? e.message : "The pack couldn't be read.";
    }
  }

  /** The packs wanted here (and the deck packs they use) that are kept on this browser; forgets the rest. */
  async ready(): Promise<void> {
    let d: IDBDatabase;
    try { d = await db(); } catch { return; } // private browsing without storage: the gallery fetch still works
    const want = new Set(wantedPacks());
    const kept = await run<Kept[]>(d, "readonly", (s) => s.getAll() as IDBRequest<Kept[]>).catch(() => [] as Kept[]);
    // Deck packs stay while a wanted game uses them (they came in with it); update() knows from the index.
    const uses = new Set<string>(JSON.parse(localStorage.getItem("jcSoloUses") ?? "[]") as string[]);
    for (const k of kept) {
      if (!want.has(k.id) && !uses.has(k.id)) { await run(d, "readwrite", (s) => s.delete(k.id)).catch(() => {}); continue; }
      await this.add(k.id, k.bytes);
    }
  }

  /**
   * Fetches from the gallery what isn't kept yet, or is newer. True if a pack was added. [problem] hears about a pack
   * that couldn't be added (by name or id).
   */
  async update(problem: (id: string, why: string) => void): Promise<boolean> {
    const want = wantedPacks();
    if (!want.length || !navigator.onLine) return false;
    let index: IndexEntry[];
    try { index = ((await (await fetch(GALLERY + "index.json", { cache: "no-cache" })).json()) as { packs: IndexEntry[] }).packs; } catch { return false; }
    const byId = new Map(index.map((e) => [e.id, e]));
    // The deck packs a game uses come with it.
    const deps = want.flatMap((id) => (byId.get(id)?.uses ?? []).map((u) => u.slice(5).split("/")[0]));
    localStorage.setItem("jcSoloUses", JSON.stringify([...new Set(deps)]));
    let d: IDBDatabase | null = null;
    try { d = await db(); } catch { /* not kept between visits, still playable now */ }
    const kept = d ? await run<Kept[]>(d, "readonly", (s) => s.getAll() as IDBRequest<Kept[]>).catch(() => [] as Kept[]) : [];
    let added = false;
    for (const id of [...new Set([...deps, ...want])]) {
      const e = byId.get(id);
      if (!e) continue; // taken out of the gallery: what is kept still plays
      const k = kept.find((x) => x.id === id);
      if (k && k.version >= e.version && this.keys.has(id)) continue;
      try {
        const r = await fetch(GALLERY + e.file);
        if (!r.ok) throw new Error(`The gallery answered ${r.status}.`);
        const bytes = new Uint8Array(await r.arrayBuffer());
        if (this.t.sha256(int8(bytes)) !== e.sha256) throw new Error("The file doesn't match the gallery's list.");
        const why = await this.add(id, bytes);
        if (why) throw new Error(why);
        if (d) await run(d, "readwrite", (s) => s.put({ id, version: e.version, sha256: e.sha256, bytes } satisfies Kept)).catch(() => {});
        added = true;
      } catch (err) {
        problem(id, err instanceof Error ? err.message : String(err));
      }
    }
    return added;
  }
}
