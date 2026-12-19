// SPDX-License-Identifier: GPL-3.0-or-later
// The deck builder on the website (docs/builder/): make and edit .jcdx packs in the browser. Nothing is uploaded:
// pictures are shrunk and converted here, the pack is checked by the app's own checker (core PackTools, compiled
// to JavaScript), and saved as a file. Format: docs/jcdx-format.md.
import { faceSvg } from "../cards";
import { theme } from "../design";
import { DrawDeck, drawBackSvg, drawCardSvg } from "../packs";
import { markdown } from "../markdown";
import * as core from "./core";
import { readZip, writeZip, ZipEntry } from "./zip";

/* eslint-disable @typescript-eslint/no-explicit-any */
type Json = any;
interface Img { data: Uint8Array; w: number; h: number; type: string; url: string }

const CARD = theme("classic").card;
const MIMETYPE = "application/vnd.justcards.jcdx+zip";
const LICENCES = ["CC-BY-4.0", "CC-BY-SA-4.0", "CC0-1.0", "LicenseRef-PD", "NOASSERTION"];
const SHAPES: Record<string, [number, number, number]> = {
  "Playing card (5:7)": [250, 350, 16], "Tarot (tall)": [250, 430, 12], "Square": [300, 300, 20], "Wide": [350, 250, 16], "Mini (2:3)": [240, 360, 18],
};
const STANDARD_SUITS: [string, string][] = [["S", "Spades"], ["H", "Hearts"], ["D", "Diamonds"], ["C", "Clubs"]];
const STANDARD_RANKS = ["A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "joker"];
const AUTO_BLANKS = new Set(["name", "label", "rank.label", "rank.name", "suit.name", "suit.color", "suit.colour", "suit.symbol"]);

// ---------------------------------------------------------------- state

const S = {
  open: false,
  manifest: {} as Json,
  game: null as Json | null,
  decks: [] as Json[],
  rules: {} as Record<string, string>,
  images: new Map<string, Img>(),
  deck: 0,
  card: null as string | null,
  tab: "pack",
  origin: null as { id: string; version: number; author?: string } | null,
  /** The thumbnail an opened pack came with: kept for games without a deck of their own, which can't draw a new one. */
  thumb: null as Uint8Array | null,
  dirty: false,
};

function changed() { S.dirty = true; }
addEventListener("beforeunload", (e) => { if (S.dirty) e.preventDefault(); });

const lang = () => S.manifest.language || "en";
/** A translatable text's value in the pack's language. */
function txt(v: Json): string { return v == null ? "" : typeof v === "string" ? v : v[lang()] ?? Object.values(v)[0] ?? ""; }
function setTxt(old: Json, value: string): Json { return old && typeof old === "object" ? { ...old, [lang()]: value } : value; }
const slug = (s: string, fallback = "item") => s.toLowerCase().normalize("NFKD").replace(/[^a-z0-9]+/g, "-").replace(/^-+|-+$/g, "").slice(0, 48) || fallback;
function unique(base: string, taken: (s: string) => boolean): string { let s = base, n = 2; while (taken(s)) s = `${base}-${n++}`; return s; }

// ---------------------------------------------------------------- DOM helpers

type Kid = Node | string | null | undefined | false;
function h<K extends keyof HTMLElementTagNameMap>(tag: K, props: Record<string, any> = {}, ...kids: (Kid | Kid[])[]): HTMLElementTagNameMap[K] {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) {
    if (v == null || v === false) continue;
    if (k.startsWith("on")) el.addEventListener(k.slice(2), v);
    else if (k === "value" || k === "checked" || k === "selected") (el as any)[k] = v;
    else if (k === "html") el.innerHTML = v;
    else el.setAttribute(k, v === true ? "" : String(v));
  }
  for (const c of kids.flat()) if (c != null && c !== false) el.append(c);
  return el;
}
const $ = (id: string) => document.getElementById(id)!;

function field(label: string, input: HTMLElement, hint?: string): HTMLElement {
  return h("label", { class: "field" }, h("span", { class: "label" }, label), input, hint ? h("span", { class: "hint" }, hint) : null);
}
function textIn(value: string, set: (v: string) => void, attrs: Record<string, any> = {}): HTMLInputElement {
  return h("input", { type: "text", value, oninput: (e: Event) => { set((e.target as HTMLInputElement).value); changed(); }, ...attrs });
}
function numIn(value: number | undefined, set: (v: number | undefined) => void, attrs: Record<string, any> = {}): HTMLInputElement {
  return h("input", { type: "number", value: value ?? "", oninput: (e: Event) => { const s = (e.target as HTMLInputElement).value; set(s === "" ? undefined : Number(s)); changed(); }, ...attrs });
}
function select(options: [string, string][], value: string, set: (v: string) => void): HTMLSelectElement {
  return h("select", { onchange: (e: Event) => { set((e.target as HTMLSelectElement).value); changed(); } },
    options.map(([v, l]) => h("option", { value: v, selected: v === value }, l)));
}
function check(label: string, value: boolean, set: (v: boolean) => void): HTMLElement {
  return h("label", { class: "check" }, h("input", { type: "checkbox", checked: value, onchange: (e: Event) => { set((e.target as HTMLInputElement).checked); changed(); } }), label);
}
function button(label: string, onclick: () => void, cls = ""): HTMLButtonElement { return h("button", { type: "button", class: cls, onclick }, label); }
function toast(msg: string, bad = false) {
  const t = $("toast"); t.textContent = msg; t.className = bad ? "show bad" : "show";
  clearTimeout((t as any)._t); (t as any)._t = setTimeout(() => (t.className = ""), 3500);
}
function pickFiles(accept: string, multiple: boolean): Promise<File[]> {
  return new Promise((resolve) => {
    const i = h("input", { type: "file", accept, multiple });
    i.addEventListener("change", () => resolve([...(i.files ?? [])]));
    i.click();
  });
}

// ---------------------------------------------------------------- pictures

const dataUrls = new Map<string, string>();
function addImage(path: string, data: Uint8Array): Img | null {
  const info = core.imageInfo(data);
  if (!info) return null;
  const old = S.images.get(path);
  if (old) URL.revokeObjectURL(old.url);
  dataUrls.delete(path);
  const img = { data, w: info.width, h: info.height, type: info.type, url: URL.createObjectURL(new Blob([data as BlobPart], { type: `image/${info.type}` })) };
  S.images.set(path, img);
  return img;
}

/**
 * A picture from the person's computer, made ready for a pack: shrunk to at most [maxSide] pixels on its longest
 * side and saved again as WebP (JPEG or PNG where the browser can't write WebP). Saving again drops the photo's
 * metadata, such as where it was taken.
 */
async function preparePicture(file: File, maxSide = 840): Promise<{ path: string; img: Img }> {
  const bmp = await createImageBitmap(file);
  const k = Math.min(1, maxSide / Math.max(bmp.width, bmp.height));
  const w = Math.max(1, Math.round(bmp.width * k)), hh = Math.max(1, Math.round(bmp.height * k));
  const c = h("canvas", { width: w, height: hh });
  const ctx = c.getContext("2d")!;
  ctx.drawImage(bmp, 0, 0, w, hh);
  const blobOf = (type: string, q?: number) => new Promise<Blob | null>((r) => c.toBlob(r, type, q));
  let blob = await blobOf("image/webp", 0.8);
  if (!blob || blob.type !== "image/webp") {
    const px = ctx.getImageData(0, 0, w, hh).data;
    let alpha = false;
    for (let i = 3; i < px.length; i += 4 * 7) if (px[i] < 250) { alpha = true; break; }
    blob = await blobOf(alpha ? "image/png" : "image/jpeg", 0.85);
  }
  const data = new Uint8Array(await blob!.arrayBuffer());
  const ext = blob!.type === "image/webp" ? "webp" : blob!.type === "image/png" ? "png" : "jpg";
  const path = unique(`img/${slug(file.name.replace(/\.[^.]*$/, ""), "picture")}`, (p) => [...S.images.keys()].some((k2) => k2.startsWith(p + ".")));
  const img = addImage(`${path}.${ext}`, data);
  if (!img) throw new Error(`${file.name} couldn't be read as a picture.`);
  return { path: `${path}.${ext}`, img };
}

function imageSizes(): Record<string, [number, number]> {
  const o: Record<string, [number, number]> = {};
  for (const [p, i] of S.images) o[p] = [i.w, i.h];
  return o;
}

// ---------------------------------------------------------------- packs: new, open, save

function blankDeck(id = "cards", name = "My cards"): Json {
  return { id, name, shape: { width: 250, height: 350, radius: 16 }, back: { style: "builtin" }, cards: [] };
}

function newPack(kind: "game" | "deck") {
  reset();
  S.manifest = {
    format: "1.0", kind, id: "yourname.my-" + kind, version: 1, versionName: "1.0", name: kind === "game" ? "My game" : "My deck",
    summary: "", language: "en", author: { name: "" }, license: "CC-BY-4.0", audience: "mixed", tags: [], requires: [],
    ...(kind === "game" ? { players: { min: 2, max: 6 } } : {}),
  };
  S.decks = kind === "deck" ? [blankDeck()] : [];
  S.game = kind === "game" ? { mode: "freestyle", decks: [{ deck: "builtin:standard" }], zones: [], deal: [{ to: "hands", count: 7 }], turns: { show: true }, score: { show: false } } : null;
  S.rules = kind === "game" ? { en: "# How to play\n\n" } : {};
  S.open = true; S.tab = kind === "game" ? "pack" : "cards"; S.dirty = false;
  render();
}

function reset() {
  for (const i of S.images.values()) URL.revokeObjectURL(i.url);
  S.images.clear(); dataUrls.clear();
  S.decks = []; S.game = null; S.rules = {}; S.deck = 0; S.card = null; S.origin = null; S.thumb = null;
}

async function openBytes(buf: Uint8Array, source: string) {
  let entries: ZipEntry[];
  try { entries = await readZip(buf); } catch (e) { toast((e as Error).message, true); return; }
  const r = core.check(entries);
  const dec = new TextDecoder();
  const files = new Map(entries.map((e) => [e.name, e.data]));
  const m = files.get("manifest.json");
  if (!m) { toast("This file isn't a Just Cards pack.", true); return; }
  reset();
  try {
    S.manifest = JSON.parse(dec.decode(m));
    delete S.manifest.files;
    const g = files.get("game.json");
    S.game = g ? american(JSON.parse(dec.decode(g))) : null;
    for (const [name, data] of files) {
      if (name.startsWith("decks/") && name.endsWith(".json")) S.decks.push(american(JSON.parse(dec.decode(data))));
      else if (name.startsWith("rules/") && name.endsWith(".md")) S.rules[name.slice(6, -3)] = dec.decode(data);
      else if (name.startsWith("img/")) addImage(name, data);
    }
  } catch { toast("This pack is damaged.", true); return; }
  S.origin = { id: S.manifest.id, version: S.manifest.version, author: S.manifest.author?.name };
  S.thumb = (S.manifest.thumbnail && files.get(S.manifest.thumbnail)) || null;
  S.open = true; S.tab = S.decks.length ? "cards" : "pack"; S.dirty = false;
  render();
  toast(r.ok ? `Opened ${txt(S.manifest.name)}` : `Opened ${source}, but it has a problem: ${r.reason}`, !r.ok);
}

/** Every "img/..." path a value mentions (faces, backs, tokens). */
/** Format 1.0's British spellings (colour, centre, {suit.colour}) in the 1.1 spellings, which the builder writes. */
function american(v: Json): Json {
  if (Array.isArray(v)) return v.map(american);
  if (typeof v === "string") return v.replace(/\{suit\.colour\}/g, "{suit.color}");
  if (!v || typeof v !== "object") return v;
  // Only where the format has a colour field: suits (with a symbol), tokens and drawn elements (with a type).
  // A card's own blank that happens to be called "colour" is left alone.
  const field = "symbol" in v || "type" in v || "each" in v || "shared" in v;
  const out: Json = {};
  for (const [k, x] of Object.entries(v)) {
    if (k === "align" && x === "centre") out.align = "center";
    else out[k === "colour" && field ? "color" : k] = american(x);
  }
  return out;
}

/** Whether a deck or game uses something only a 1.1 reader knows: the American spellings. */
function needs11(v: Json): boolean {
  const t = JSON.stringify(v ?? null);
  return /"color":|"align":"center"|\{suit\.color\}/.test(t);
}

function picturesIn(v: Json, out = new Set<string>()): Set<string> {
  if (typeof v === "string") { if (v.startsWith("img/")) out.add(v); }
  else if (Array.isArray(v)) v.forEach((x) => picturesIn(x, out));
  else if (v && typeof v === "object") { Object.values(v).forEach((x) => picturesIn(x, out)); if (v.sheets) Object.keys(v.sheets).forEach((k) => out.add(k)); }
  return out;
}

/** The pack's files in the order of the spec (section 2), with the manifest's checksums filled in. */
async function buildEntries(): Promise<{ entries: ZipEntry[]; dropped: string[] }> {
  const enc = new TextEncoder();
  const files: [string, Uint8Array][] = [];
  if (S.game) files.push(["game.json", enc.encode(JSON.stringify(S.game, null, 1))]);
  for (const d of S.decks) files.push([`decks/${d.id}.json`, enc.encode(JSON.stringify(d, null, 1))]);
  for (const [l, t] of Object.entries(S.rules)) if (t.trim()) files.push([`rules/${l}.md`, enc.encode(t)]);
  const used = picturesIn([S.decks, S.game]);
  const dropped = [...S.images.keys()].filter((p) => !used.has(p));
  for (const [p, i] of [...S.images].sort(([a], [b]) => a.localeCompare(b))) if (used.has(p)) files.push([p, i.data]);
  const thumb = await thumbnail();
  if (thumb) files.push(["thumb.webp", thumb]);
  const m: Json = { ...S.manifest };
  // The lowest format and the shortest requires that fit (docs/jcdx-format.md section 10).
  const rulesGame = S.game?.mode === "rules";
  const byPlayers = (S.game?.deal ?? []).some((d: Json) => d.count && typeof d.count === "object");
  m.format = rulesGame || byPlayers || needs11([S.game, S.decks]) ? "1.1" : "1.0";
  m.requires = [...(m.requires ?? []).filter((r: string) => !r.startsWith("rules:")), ...(rulesGame ? [`rules:${S.game!.template}`] : [])];
  if (thumb) m.thumbnail = "thumb.webp"; else delete m.thumbnail; // the editor always names it thumb.webp
  m.credits = (m.credits ?? []).map((c: Json) => ({ ...c, files: c.files.filter((f: string) => used.has(f)) })).filter((c: Json) => c.files.length);
  if (!m.credits.length) delete m.credits;
  if (S.origin && S.origin.id !== m.id) m.basedOn = { id: S.origin.id, version: S.origin.version, ...(S.origin.author ? { author: S.origin.author } : {}) };
  m.files = Object.fromEntries(files.map(([p, b]) => [p, { sha256: core.sha256(b), size: b.length }]));
  const entries: ZipEntry[] = [
    { name: "mimetype", data: enc.encode(MIMETYPE), stored: true },
    { name: "manifest.json", data: enc.encode(JSON.stringify(m, null, 1)), stored: false },
    ...files.map(([name, data]) => ({ name, data, stored: /\.(webp|png|jpe?g)$/.test(name) })),
  ];
  return { entries, dropped };
}

/** Things to fix before saving, said in the builder's own words and pointing at the tab to fix them on. */
function beforeSave(): string | null {
  const m = S.manifest;
  if (!txt(m.name).trim()) return "Give the pack a name on the About tab.";
  if (!m.author?.name?.trim()) return "Fill in \u201cMade by\u201d on the About tab.";
  if (/^yourname\./.test(m.id ?? "") || !/^[a-z0-9-]+\.[a-z0-9-]+$/.test(m.id ?? "")) return "Choose your name or nickname and the pack's short name on the About tab: they make the pack's id.";
  if (m.kind === "deck" && !S.decks.some((d) => d.cards.length)) return "Add some cards on the Cards tab.";
  return null;
}

async function save() {
  const out = $("saveResult");
  const first = beforeSave();
  if (first) { out.replaceChildren(h("p", { class: "bad" }, first)); return; }
  out.replaceChildren(h("p", {}, "Checking…"));
  const { entries, dropped } = await buildEntries();
  const r = core.check(entries);
  const bytes = await writeZip(entries);
  if (!r.ok) {
    out.replaceChildren(h("p", { class: "bad" }, "Not saved: ", r.reason));
    return;
  }
  const name = `${slug(txt(S.manifest.name), "pack")}.jcdx`;
  const a = h("a", { href: URL.createObjectURL(new Blob([bytes as BlobPart], { type: MIMETYPE })), download: name });
  a.click();
  S.dirty = false;
  out.replaceChildren(h("p", { class: "good" }, `Saved ${name}: ${size(bytes.length)}, checked and ready to share.`));
  const used = picturesIn([S.decks, S.game]);
  const credited = new Set((S.manifest.credits ?? []).flatMap((c: Json) => c.files));
  const bare = [...used].filter((p) => S.images.has(p) && !credited.has(p)).length;
  if (bare) out.append(h("p", { class: "warn" }, `${bare} ${bare === 1 ? "picture has" : "pictures have"} no credit. That's allowed, but House of Cards asks for credits.`));
  if (dropped.length) out.append(h("p", { class: "hint" }, `Left out ${dropped.length} unused ${dropped.length === 1 ? "picture" : "pictures"}.`));
  (window as any).jcSaved = bytes;
}

const size = (n: number) => n >= 1048576 ? `${(n / 1048576).toFixed(1)} MB` : n >= 1024 ? `${Math.round(n / 1024)} KB` : `${n} bytes`;

// ---------------------------------------------------------------- drawing previews

const imgUrl = (_k: string, p: string) => S.images.get(p)?.url ?? "";
function dataUrl(_k: string, p: string): string {
  const i = S.images.get(p);
  if (!i) return "";
  let u = dataUrls.get(p);
  if (!u) {
    let s = "";
    for (let o = 0; o < i.data.length; o += 0x8000) s += String.fromCharCode(...i.data.subarray(o, o + 0x8000));
    u = `data:image/${i.type};base64,${btoa(s)}`;
    dataUrls.set(p, u);
  }
  return u;
}

function drawn(d: Json): DrawDeck | { error: string } { return core.drawDeck(d, imageSizes(), lang()); }

/** A square thumbnail: up to three cards fanned on the felt, made from the first deck (or a standard deck). */
async function thumbnail(): Promise<Uint8Array | null> {
  const svgs: string[] = [];
  const d = S.decks.map(drawn).find((x) => !("error" in x) && x.cards.length) as DrawDeck | undefined;
  if (!d && S.thumb && core.imageInfo(S.thumb)?.type === "webp") return S.thumb;
  if (d) {
    const picks = d.cards.length >= 3 ? [d.cards[0], d.cards[Math.floor(d.cards.length / 2)], d.cards[d.cards.length - 1]] : d.cards;
    for (const c of picks) svgs.push(drawCardSvg(d, c, CARD, "", dataUrl));
  } else if (S.game?.decks?.some((u: Json) => u.deck === "builtin:switcheroo") && !S.game.decks.some((u: Json) => u.deck === "builtin:standard"))
    for (const face of ["switch/teal-7", "switch/swap", "switch/coral-skip"]) svgs.push(faceSvg({ rank: "SP", suit: null, red: false, face } as any, CARD));
  else for (const [rank, suit, red] of [["A", "S", false], ["K", "H", true], ["7", "D", true]] as const) svgs.push(faceSvg({ rank, suit, red }, CARD));
  const c = h("canvas", { width: 512, height: 512 });
  const ctx = c.getContext("2d")!;
  const g = ctx.createRadialGradient(256, 200, 20, 256, 256, 380);
  g.addColorStop(0, "#4A7233"); g.addColorStop(1, "#355624");
  ctx.fillStyle = g; ctx.fillRect(0, 0, 512, 512);
  const angles = svgs.length === 3 ? [-14, 0, 14] : svgs.length === 2 ? [-8, 8] : [0];
  for (let i = 0; i < svgs.length; i++) {
    const svg = svgs[i].replace('class="art-face"', 'class="art-face" width="500" height="700"');
    const im = new Image();
    im.src = "data:image/svg+xml;charset=utf-8," + encodeURIComponent(svg);
    try { await im.decode(); } catch { continue; }
    ctx.save();
    ctx.translate(256 + (i - (svgs.length - 1) / 2) * 70, 290);
    ctx.rotate((angles[i] * Math.PI) / 180);
    ctx.shadowColor = "rgba(0,0,0,.35)"; ctx.shadowBlur = 18; ctx.shadowOffsetY = 6;
    ctx.drawImage(im, -125, -175 - 20, 250, 350);
    ctx.restore();
  }
  const blob = await new Promise<Blob | null>((r) => c.toBlob(r, "image/webp", 0.8));
  if (!blob || blob.type !== "image/webp") return null; // browsers that can't write WebP: no thumbnail
  return new Uint8Array(await blob.arrayBuffer());
}

// ---------------------------------------------------------------- views

function render() {
  $("start").hidden = S.open;
  $("editor").hidden = !S.open;
  if (!S.open) { renderStart(); return; }
  document.querySelectorAll<HTMLButtonElement>("#tabs button").forEach((b) => {
    b.classList.toggle("on", b.dataset.tab === S.tab);
    b.hidden = b.dataset.tab === "game" && !S.game;
  });
  $("packName").textContent = txt(S.manifest.name) || "Untitled";
  const body = $("tab");
  body.replaceChildren();
  const tabs: Record<string, () => HTMLElement> = { pack: renderPack, cards: renderCards, game: renderGame, rules: renderRules, credits: renderCredits, save: renderSave };
  body.append((tabs[S.tab] ?? renderPack)());
}

document.querySelectorAll<HTMLButtonElement>("#tabs button").forEach((b) => b.addEventListener("click", () => { S.tab = b.dataset.tab!; render(); }));
$("close").addEventListener("click", () => {
  if (S.dirty && !confirm("Close this pack? Changes you haven't saved will be lost.")) return;
  reset(); S.open = false; S.dirty = false; render();
});

async function renderStart() {
  const list = $("gallery");
  list.replaceChildren(h("p", { class: "hint" }, "Loading examples…"));
  try {
    const idx = await (await fetch("../gallery/index.json")).json();
    list.replaceChildren(...idx.packs.filter((p: Json) => p.audience !== "adults").map((p: Json) => h("div", { class: "pick" },
      p.thumbnail ? h("img", { src: `../gallery/${p.thumbnail}`, alt: "" }) : h("div", { class: "noimg" }, p.kind === "deck" ? "🂠" : "♣"),
      h("div", {}, h("strong", {}, p.name), h("div", { class: "hint" }, p.summary ?? "")),
      button("Open", async () => {
        const r = await fetch(`../gallery/${p.file}`);
        await openBytes(new Uint8Array(await r.arrayBuffer()), p.name);
      }))));
  } catch {
    list.replaceChildren(h("p", { class: "hint" }, "The examples couldn't be loaded."));
  }
}
$("newDeck").addEventListener("click", () => newPack("deck"));
$("newGame").addEventListener("click", () => newPack("game"));
$("openFile").addEventListener("click", async () => {
  const [f] = await pickFiles(".jcdx,application/zip,application/octet-stream", false);
  if (f) await openBytes(new Uint8Array(await f.arrayBuffer()), f.name);
});
document.body.addEventListener("dragover", (e) => e.preventDefault());
document.body.addEventListener("drop", async (e) => {
  const f = e.dataTransfer?.files?.[0];
  if (!f || !/\.jcdx$/i.test(f.name)) return;
  e.preventDefault();
  if (S.dirty && !confirm("Open this pack? Changes you haven't saved will be lost.")) return;
  await openBytes(new Uint8Array(await f.arrayBuffer()), f.name);
});

// ---- Pack details

function renderPack(): HTMLElement {
  const m = S.manifest;
  const [owner, name] = (m.id ?? ".").split(".");
  const setId = (o: string, n: string) => { m.id = `${o}.${n}`; idHint.textContent = /^[a-z0-9-]+\.[a-z0-9-]+$/.test(m.id) ? `Pack id: ${m.id}` : "Lowercase letters, numbers and dashes only."; };
  const idHint = h("span", { class: "hint" }, `Pack id: ${m.id}`);
  let ownerIn: HTMLInputElement, nameIn: HTMLInputElement;
  const licence = LICENCES.includes(m.license) ? m.license : "other";
  const licenceText = textIn(licence === "other" ? m.license : "", (v) => (m.license = v), { placeholder: "An SPDX license id", hidden: licence !== "other" });
  return h("div", { class: "form" },
    h("h2", {}, "About this pack"),
    field("Name", textIn(txt(m.name), (v) => { m.name = setTxt(m.name, v); $("packName").textContent = v || "Untitled"; }, { maxlength: 60 })),
    field("Short description", h("textarea", { maxlength: 200, rows: 2, oninput: (e: Event) => { m.summary = setTxt(m.summary, (e.target as HTMLTextAreaElement).value); changed(); } }, txt(m.summary)), "One or two sentences, up to 200 characters."),
    h("div", { class: "row" },
      field("Your name or nickname", ownerIn = textIn(owner, (v) => setId(slug(v, ""), nameIn.value), { placeholder: "yourname" })),
      field("Pack's short name", nameIn = textIn(name, (v) => setId(ownerIn.value, slug(v, "")), { placeholder: "my-game" }))),
    idHint,
    field("Made by", textIn(m.author?.name ?? "", (v) => (m.author = { ...m.author, name: v }), { placeholder: "Shown in the app" }), "No email addresses: packs can be shared publicly."),
    field("Website (optional)", textIn(m.author?.url ?? "", (v) => { m.author = { ...m.author, url: v || undefined }; })),
    h("div", { class: "row" },
      field("Version", numIn(m.version, (v) => (m.version = v ?? 1), { min: 1 }), "Raise it each time you share an update."),
      field("Version name", textIn(m.versionName ?? "", (v) => (m.versionName = v || undefined), { placeholder: "1.0" }))),
    h("div", { class: "row" },
      field("License", select([...LICENCES.map((l) => [l, l] as [string, string]), ["other", "Other…"]], licence, (v) => { licenceText.hidden = v !== "other"; if (v !== "other") m.license = v; })),
      field(" ", licenceText)),
    field("Who it's for", select([["kids", "Kids"], ["mixed", "Everyone"], ["adults", "Adults"]], m.audience, (v) => (m.audience = v)), "Packs for adults are hidden in the app until turned on."),
    S.game ? h("div", { class: "row" },
      field("Fewest players", numIn(m.players?.min, (v) => (m.players = { ...m.players, min: v ?? 1 }), { min: 1, max: 12 })),
      field("Most players", numIn(m.players?.max, (v) => (m.players = { ...m.players, max: v ?? 12 }), { min: 1, max: 12 })),
      field("Minutes (optional)", numIn(m.minutes, (v) => (m.minutes = v), { min: 1 }))) : null,
    field("Tags", textIn((m.tags ?? []).join(", "), (v) => (m.tags = v.split(",").map((t) => t.trim().toLowerCase()).filter(Boolean).slice(0, 8))), "Up to 8 words, separated by commas."),
  );
}

// ---- Cards

function deckNow(): Json | undefined { return S.decks[S.deck]; }

function renderCards(): HTMLElement {
  const wrap = h("div", { class: "cards" });
  if (!S.decks.length) {
    wrap.append(h("div", { class: "empty" },
      h("p", {}, S.game ? "This game uses built-in cards. Make your own deck to draw your own cards." : "No deck yet."),
      button("Make a deck", () => { addDeck(); render(); }, "primary")));
    return wrap;
  }
  const d = deckNow()!;
  const dd = drawn(d);
  const left = h("div", { class: "deckside" },
    S.decks.length > 1 || S.game ? field("Deck", select(S.decks.map((x, i) => [String(i), x.name ? txt(x.name) : x.id]), String(S.deck), (v) => { S.deck = Number(v); S.card = null; render(); })) : null,
    deckSettings(d),
    h("div", { class: "tools" },
      button("Add pictures…", () => addPictures(d)),
      button("Add a numbered set…", () => numberedSet(d)),
      button("Add a text card", () => addTextCard(d)),
      button("Add a sheet…", () => addSheet(d)),
      S.game ? button("Make another deck", () => { addDeck(); render(); }) : null),
  );
  const grid = h("div", { class: "grid" });
  if ("error" in dd) grid.append(h("p", { class: "bad" }, dd.error));
  else {
    if (!dd.cards.length) grid.append(h("p", { class: "hint" }, "Add cards with the buttons on the left, or drop pictures here."));
    for (const c of dd.cards) {
      const def = d.cards.find((x: Json) => x.id === c.id);
      grid.append(h("button", { type: "button", class: "tile" + (S.card === c.id ? " on" : ""), title: c.name, onclick: () => {
        S.card = c.id; render();
        // On a narrow screen the editor is under the grid: bring it into view.
        if (innerWidth <= 1000) document.querySelector(".editor")?.scrollIntoView({ behavior: "smooth", block: "start" });
      } },
        h("div", { class: "art", html: drawCardSvg(dd, c, CARD, "", imgUrl) }),
        h("span", {}, c.name + ((def?.count ?? 1) > 1 ? ` ×${def.count}` : ""))));
    }
    const back = drawBackSvg(dd, CARD, "", imgUrl);
    if (back) grid.append(h("div", { class: "tile back" }, h("div", { class: "art", html: back }), h("span", {}, "Back")));
  }
  grid.addEventListener("dragover", (e) => e.preventDefault());
  grid.addEventListener("drop", (e) => {
    const files = [...(e.dataTransfer?.files ?? [])].filter((f) => f.type.startsWith("image/"));
    if (!files.length) return;
    e.preventDefault(); e.stopPropagation();
    addPictures(d, files);
  });
  const total = d.cards.reduce((a: number, c: Json) => a + (c.count ?? 1), 0);
  wrap.append(left, h("div", { class: "main" }, h("p", { class: "hint" }, `${total} ${total === 1 ? "card" : "cards"}`), grid), cardEditor(d));
  return wrap;
}

function addDeck() {
  const id = unique("cards", (s) => S.decks.some((d) => d.id === s));
  S.decks.push(blankDeck(id, S.decks.length ? `Deck ${S.decks.length + 1}` : "My cards"));
  S.deck = S.decks.length - 1;
  if (S.game) S.game.decks = [...S.game.decks.filter((u: Json) => !u.deck.startsWith("builtin:standard") || S.game.decks.length > 1), { deck: id }];
  changed();
}

function deckSettings(d: Json): HTMLElement {
  const shapeKey = Object.entries(SHAPES).find(([, [w, hh]]) => d.shape?.width === w && d.shape?.height === hh)?.[0] ?? "custom";
  const custom = h("div", { class: "row", hidden: shapeKey !== "custom" },
    field("Width", numIn(d.shape?.width, (v) => { d.shape = { ...d.shape, width: v ?? 250 }; })),
    field("Height", numIn(d.shape?.height, (v) => { d.shape = { ...d.shape, height: v ?? 350 }; })));
  const backKind = d.back?.style === "builtin" ? "theme" : d.back?.elements?.some((e: Json) => e.type === "image") ? "picture" : "color";
  const bg = d.back?.background ?? "#2B2D42";
  return h("details", { class: "settings", open: !d.cards.length },
    h("summary", {}, "Deck settings"),
    field("Deck name", textIn(txt(d.name), (v) => (d.name = setTxt(d.name, v)))),
    field("Card shape", select([...Object.keys(SHAPES).map((k) => [k, k] as [string, string]), ["custom", "Custom…"]], shapeKey, (v) => {
      custom.hidden = v !== "custom";
      if (v !== "custom") { const [w, hh, r] = SHAPES[v]; d.shape = { width: w, height: hh, radius: r }; render(); }
    })),
    custom,
    field("Back", select([["theme", "The app's back"], ["color", "A color"], ["picture", "A picture…"]], backKind, async (v) => {
      if (v === "theme") d.back = { style: "builtin" };
      else if (v === "color") d.back = backOfColor(bg);
      else {
        const [f] = await pickFiles("image/*", false);
        if (!f) { render(); return; }
        const { path } = await preparePicture(f);
        d.back = { elements: [{ type: "image", image: path, x: 0, y: 0, w: d.shape?.width ?? 250, h: d.shape?.height ?? 350 }] };
      }
      render();
    })),
    backKind === "color" ? field("Back color", h("input", { type: "color", value: bg, onchange: (e: Event) => { d.back = backOfColor((e.target as HTMLInputElement).value); changed(); render(); } })) : null,
    h("div", { class: "tools" },
      button("Edit as JSON…", () => editJson("Deck", d, (v) => { Object.keys(d).forEach((k) => delete d[k]); Object.assign(d, v); })),
      button("Delete this deck", () => {
        if (!confirm(`Delete the deck "${txt(d.name)}" and its cards?`)) return;
        S.decks.splice(S.deck, 1); S.deck = 0; S.card = null;
        if (S.game) S.game.decks = S.game.decks.filter((u: Json) => u.deck !== d.id);
        changed(); render();
      }, "danger")),
  );
}

function backOfColor(c: string): Json {
  return { background: c, elements: [{ type: "rect", x: 14, y: 14, w: 222, h: 322, radius: 12, stroke: "#FFFFFF99", strokeWidth: 4 }] };
}

async function addPictures(d: Json, given?: File[]) {
  const files = given ?? await pickFiles("image/png,image/jpeg,image/webp,image/gif,image/avif,image/*", true);
  if (!files.length) return;
  let n = 0;
  for (const f of files) {
    try {
      const { path, img } = await preparePicture(f);
      // The first picture of an empty deck sets its shape, so pictures aren't cropped.
      if (!d.cards.length && n === 0) {
        const r = Math.min(2, Math.max(0.5, img.w / img.h));
        d.shape = { width: 250, height: Math.round(250 / r), radius: d.shape?.radius ?? 16 };
      }
      const base = slug(f.name.replace(/\.[^.]*$/, ""), "card");
      const id = unique(base, (s) => d.cards.some((c: Json) => c.id === s));
      const name = f.name.replace(/\.[^.]*$/, "").replace(/[-_]+/g, " ").replace(/\b\w/g, (ch) => ch.toUpperCase()).slice(0, 60);
      d.cards.push({ id, name, corner: false, face: { image: path } });
      S.card = id; n++;
    } catch (e) { toast((e as Error).message, true); }
  }
  changed(); render();
  if (n) toast(`Added ${n} ${n === 1 ? "card" : "cards"}. Give them credits in Credits.`);
}

async function addSheet(d: Json) {
  const [f] = await pickFiles("image/*", false);
  if (!f) return;
  const cols = Number(prompt("How many cards across the sheet?", "10"));
  const rows = Number(prompt("And how many rows down?", "7"));
  if (!(cols >= 1 && cols <= 100 && rows >= 1 && rows <= 100)) return;
  const count = Number(prompt("How many cards are on it?", String(cols * rows)));
  const { path, img } = await preparePicture(f, 4096);
  d.sheets = { ...(d.sheets ?? {}), [path]: { columns: cols, rows } };
  const cw = img.w / cols, ch = img.h / rows;
  if (!d.cards.length) d.shape = { width: 250, height: Math.round(250 / Math.min(2, Math.max(0.5, cw / ch))), radius: 12 };
  const base = slug(f.name.replace(/\.[^.]*$/, ""), "card");
  for (let i = 0; i < Math.min(count || cols * rows, cols * rows); i++) {
    d.cards.push({ id: unique(`${base}-${i + 1}`, (s) => d.cards.some((c: Json) => c.id === s)), name: `Card ${i + 1}`, corner: false, face: { image: path, cell: i } });
  }
  changed(); render();
}

function addTextCard(d: Json) {
  const name = prompt("What does the card say?");
  if (!name) return;
  d.styles = d.styles ?? {};
  if (!d.styles.text) d.styles.text = {
    background: "#FBF6EA", elements: [
      { type: "rect", x: 14, y: 14, w: (d.shape?.width ?? 250) - 28, h: (d.shape?.height ?? 350) - 28, radius: 12, stroke: "#1B1A15", strokeWidth: 3 },
      { type: "text", text: "{name}", x: (d.shape?.width ?? 250) / 2, y: (d.shape?.height ?? 350) / 2 + 12, size: 34, align: "center", font: "display", weight: "bold", color: "#1B1A15", maxWidth: (d.shape?.width ?? 250) - 50 }],
  };
  const id = unique(slug(name, "card"), (s) => d.cards.some((c: Json) => c.id === s));
  d.cards.push({ id, name: name.slice(0, 60), face: { style: "text" } });
  S.card = id; changed(); render();
}

/** A set of number cards in several colors, drawn by the app (as the Number cards example). */
function numberedSet(d: Json) {
  const dlg = $("dialog") as HTMLDialogElement;
  const suits: { name: string; color: string }[] = [{ name: "Red", color: "#C62828" }, { name: "Blue", color: "#1565C0" }, { name: "Green", color: "#2E7D32" }, { name: "Gold", color: "#B8860B" }];
  let from = 1, to = 10, copies = 1, look = "big";
  const list = h("div");
  const draw = () => list.replaceChildren(...suits.map((s, i) => h("div", { class: "row" },
    textIn(s.name, (v) => (s.name = v)), h("input", { type: "color", value: s.color, oninput: (e: Event) => (s.color = (e.target as HTMLInputElement).value) }),
    button("Remove", () => { suits.splice(i, 1); draw(); }))));
  draw();
  dlg.replaceChildren(h("form", { method: "dialog", class: "form" },
    h("h2", {}, "Add a numbered set"),
    h("p", { class: "hint" }, "One card for each number in each color. The app draws them, so they take almost no space."),
    h("span", { class: "label" }, "Colors"), list, button("Add a color", () => { suits.push({ name: `Color ${suits.length + 1}`, color: "#555555" }); draw(); }),
    h("div", { class: "row" },
      field("From", numIn(from, (v) => (from = v ?? 1), { min: 0, max: 99 })),
      field("To", numIn(to, (v) => (to = v ?? 10), { min: 0, max: 99 })),
      field("Copies of each", numIn(copies, (v) => (copies = v ?? 1), { min: 1, max: 20 }))),
    field("Look", select([["big", "A big number"], ["pips", "Symbols, like playing cards (up to 10)"]], look, (v) => (look = v))),
    h("div", { class: "tools" }, h("button", { value: "cancel" }, "Cancel"), h("button", { value: "ok", class: "primary" }, "Add the cards"))));
  dlg.onclose = () => {
    if (dlg.returnValue !== "ok" || !suits.length || to < from) return;
    if (look === "pips" && (from < 1 || to > 10)) { toast("Symbols work for 1 to 10 only.", true); return; }
    d.symbols = { dot: { path: "M50 0 A50 50 0 1 1 49.99 0 Z", viewBox: [0, 0, 100, 100] }, ...(d.symbols ?? {}) };
    d.suits = d.suits ?? []; d.ranks = d.ranks ?? []; d.styles = d.styles ?? {};
    for (let n = from; n <= to; n++) if (!d.ranks.some((r: Json) => r.id === String(n))) d.ranks.push({ id: String(n), label: String(n), value: n });
    const W = d.shape?.width ?? 250, H = d.shape?.height ?? 350;
    if (look === "big" && !d.styles.big) d.styles.big = { background: "{suit.color}", elements: [
      { type: "rect", x: 14, y: 14, w: W - 28, h: H - 28, radius: 12, stroke: "#FFFFFF", strokeWidth: 4 },
      { type: "ellipse", x: W / 2 - 90, y: H / 2 - 90, w: 180, h: 180, fill: "#FFFFFF" },
      { type: "text", text: "{rank.label}", x: W / 2, y: H / 2 + 35, size: 104, align: "center", font: "display", weight: "bold", color: "{suit.color}", maxWidth: 160 }] };
    if (look === "pips" && !d.styles.pips) d.styles.pips = { background: "#FFFFFF", elements: [{ type: "pips" }] };
    for (const s of suits) {
      const id = slug(s.name, "color");
      if (!d.suits.some((x: Json) => x.id === id)) d.suits.push({ id, name: s.name, color: s.color, symbol: "dot" });
      for (let n = from; n <= to; n++) {
        const cid = unique(`${id}-${n}`, (x) => d.cards.some((c: Json) => c.id === x));
        d.cards.push({ id: cid, suit: id, rank: String(n), ...(copies > 1 ? { count: copies } : {}), face: { style: look } });
      }
    }
    changed(); render();
  };
  dlg.showModal();
}

function cardEditor(d: Json): HTMLElement {
  const c = d.cards.find((x: Json) => x.id === S.card);
  if (!c) return h("div", { class: "editor" }, h("p", { class: "hint" }, "Tap a card to change it."));
  const refresh = () => { changed(); render(); };
  const suitOpts: [string, string][] = [["", "None"], ...(d.suits ?? []).map((s: Json) => [s.id, txt(s.name)] as [string, string]), ...STANDARD_SUITS];
  const rankOpts: [string, string][] = [["", "None"], ...(d.ranks ?? []).map((r: Json) => [r.id, r.label] as [string, string]),
    ...STANDARD_RANKS.filter((r) => !(d.ranks ?? []).some((x: Json) => x.id === r)).map((r) => [r, r === "joker" ? "Joker" : r] as [string, string])];
  const mode = c.face?.style ? "style" : c.face?.image && !c.face?.elements ? "picture" : "json";
  const faceBox = h("div");
  if (mode === "picture") {
    faceBox.append(
      c.face.cell !== undefined ? field("Cell on the sheet", numIn(c.face.cell, (v) => { c.face.cell = v ?? 0; })) : "",
      button("Change picture…", async () => {
        const [f] = await pickFiles("image/*", false);
        if (!f) return;
        c.face = { image: (await preparePicture(f)).path }; refresh();
      }));
  } else if (mode === "style") {
    const style = d.styles?.[c.face.style];
    const blanks = new Set<string>();
    JSON.stringify(style ?? {}).replace(/\{([a-z0-9._-]+)\}/gi, (_m, k) => { if (!AUTO_BLANKS.has(k)) blanks.add(k); return ""; });
    faceBox.append(field("Style", select(Object.keys(d.styles ?? {}).map((k) => [k, k]), c.face.style, (v) => { c.face = { ...c.face, style: v }; refresh(); })));
    for (const k of blanks) {
      const v = c.face[k] ?? "";
      faceBox.append(field(k, v.startsWith?.("img/") || k === "art" ? button(v ? "Change picture…" : "Choose a picture…", async () => {
        const [f] = await pickFiles("image/*", false);
        if (!f) return;
        c.face[k] = (await preparePicture(f)).path; refresh();
      }) : textIn(v, (x) => (c.face[k] = x))));
    }
  }
  return h("div", { class: "editor" },
    h("h3", {}, "This card"),
    field("Name", textIn(txt(c.name), (v) => { if (v) c.name = setTxt(c.name, v); else delete c.name; }, { placeholder: "From its rank and suit", onchange: refresh })),
    h("div", { class: "row" },
      field("Suit", select(suitOpts, c.suit ?? "", (v) => { if (v) c.suit = v; else delete c.suit; refresh(); })),
      field("Rank", select(rankOpts, c.rank ?? "", (v) => { if (v) c.rank = v; else delete c.rank; refresh(); }))),
    h("div", { class: "row" },
      field("Corner label", textIn(c.label ?? "", (v) => { if (v) c.label = v.slice(0, 3); else delete c.label; }, { maxlength: 3, onchange: refresh }), "Up to 3 characters."),
      field("Copies", numIn(c.count ?? 1, (v) => { if (v && v > 1) c.count = Math.min(20, v); else delete c.count; }, { min: 1, max: 20, onchange: refresh }))),
    check("Draw a corner index (from the rank and suit, or the label)", c.corner !== false, (v) => { if (v) delete c.corner; else c.corner = false; refresh(); }),
    h("h3", {}, "Face"),
    faceBox,
    h("div", { class: "tools" },
      button("Edit as JSON…", () => editJson("Card", c, (v) => { Object.keys(c).forEach((k) => delete c[k]); Object.assign(c, v); })),
      button("Duplicate", () => {
        const copy = JSON.parse(JSON.stringify(c));
        copy.id = unique(c.id, (s) => d.cards.some((x: Json) => x.id === s));
        d.cards.splice(d.cards.indexOf(c) + 1, 0, copy); S.card = copy.id; refresh();
      }),
      button("Delete", () => { d.cards.splice(d.cards.indexOf(c), 1); S.card = null; refresh(); }, "danger")),
  );
}

function editJson(what: string, value: Json, apply: (v: Json) => void) {
  const dlg = $("dialog") as HTMLDialogElement;
  const ta = h("textarea", { rows: 22, class: "code", spellcheck: "false" }, JSON.stringify(value, null, 2));
  const err = h("p", { class: "bad" });
  dlg.replaceChildren(h("div", { class: "form" },
    h("h2", {}, `${what} as JSON`), h("p", { class: "hint" }, "For anything the form doesn't cover. docs/jcdx-format.md describes every field."), ta, err,
    h("div", { class: "tools" }, button("Cancel", () => dlg.close()), button("Apply", () => {
      try { apply(JSON.parse(ta.value)); changed(); dlg.close(); render(); } catch (e) { err.textContent = (e as Error).message; }
    }, "primary"))));
  dlg.onclose = null;
  dlg.showModal();
}

// ---- Game

function renderGame(): HTMLElement {
  const g = S.game!;
  const re = () => { changed(); render(); };
  const zoneIds = (g.zones ?? []).map((z: Json) => z.id);
  const deckLabel = (u: Json) => u.deck === "builtin:standard" ? "Standard 52 cards" : u.deck === "builtin:tarot" ? "Tarot (78)" : u.deck === "builtin:switcheroo" ? "Switcheroo (104)"
    : u.deck.startsWith("pack:") ? `From another pack: ${u.deck.slice(5)}` : `This pack: ${txt(S.decks.find((d) => d.id === u.deck)?.name) || u.deck}`;
  const addable: [string, string][] = [["", "Add cards…"], ["builtin:standard", "Standard 52 cards"], ["builtin:tarot", "Tarot (78)"], ["builtin:switcheroo", "Switcheroo (104)"],
    ...S.decks.map((d) => [d.id, `This pack: ${txt(d.name)}`] as [string, string]), ["pack:", "A deck from another pack…"]].filter(([v]) => !(S.game?.mode === "rules" && v === "builtin:tarot")) as [string, string][];
  g.zones = g.zones ?? []; g.deal = g.deal ?? []; g.tokens = g.tokens ?? [];
  const rules = g.mode === "rules";
  if (!rules) { g.turns = g.turns ?? {}; g.score = g.score ?? {}; }
  return h("div", { class: "form wide" },
    h("h2", {}, "Kind of game"),
    h("div", { class: "row" },
      field("Rules", select([["freestyle", "Freestyle: players keep the rules, as with a real deck"], ["shedding", "Shedding: match the pile, first out wins; the app keeps the rules"]],
        rules ? "shedding" : "freestyle", (v) => { setMode(g, v); re(); }))),
    rules ? h("div", { class: "tools" },
      button("Start from Crazy Eights", () => { preset(g, "crazy-eights"); re(); }),
      button("Start from Switcheroo", () => { preset(g, "switcheroo"); re(); })) : null,
    h("h2", {}, "The cards"),
    ...g.decks.map((u: Json, i: number) => h("div", { class: "row line" },
      h("span", { class: "grow" }, deckLabel(u)),
      u.deck === "builtin:standard" ? field("Jokers", numIn(u.jokers ?? 0, (v) => { if (v) u.jokers = v; else delete u.jokers; }, { min: 0, max: 2 })) : null,
      field("Copies", numIn(u.copies ?? 1, (v) => { if (v && v > 1) u.copies = v; else delete u.copies; }, { min: 1, max: 8 })),
      button("Remove", () => { g.decks.splice(i, 1); re(); }))),
    select(addable, "", (v) => {
      if (v === "pack:") { const ref = prompt("The deck's pack and name, as owner.name/deck:", "justcards.number-cards/numbers"); if (ref) g.decks.push({ deck: `pack:${ref}`, version: 1 }); }
      else if (v) g.decks.push({ deck: v });
      re();
    }),
    h("h2", {}, "Places on the table"),
    h("p", { class: "hint" }, "Every game has the deck, a discard pile, the table and each player's hand. Add piles and rows of your own here."),
    ...g.zones.map((z: Json, i: number) => h("div", { class: "row line" },
      field("Name", textIn(txt(z.name), (v) => { z.name = setTxt(z.name, v); }, { onchange: () => { if (!z._fixedId) { const id = unique(slug(txt(z.name), "zone"), (s) => s !== z.id && zoneIds.includes(s) || ["deck", "discard", "table", "hands", "tokens"].includes(s)); renameZone(z.id, id); } re(); } })),
      field("Kind", select([["pile", "A pile"], ["row", "A row"]], z.kind ?? "pile", (v) => { z.kind = v; z.layout = v === "pile" ? "stack" : "spread"; re(); })),
      field("Who has one", select([["", "Shared"], ["each", "Each player"]], z.owner ?? "", (v) => { if (v) z.owner = v; else delete z.owner; })),
      field("Who sees face-down cards", select([["public", "Everyone"], ["owner", "Its owner"], ["hidden", "Nobody"]], z.visibility ?? "public", (v) => (z.visibility = v))),
      button("Remove", () => { g.zones.splice(i, 1); g.deal = g.deal.filter((s: Json) => s.to !== z.id); re(); }))),
    button("Add a place", () => { const id = unique("pile", (s) => zoneIds.includes(s)); g.zones.push({ id, name: "Pile", kind: "pile", visibility: "public", layout: "stack" }); re(); }),
    h("h2", {}, "The deal"),
    h("p", { class: "hint" }, "Runs at the start of every game, in order. Cards come from the top of the shuffled deck."),
    ...g.deal.map((s: Json, i: number) => h("div", { class: "row line" },
      field("Deal to", select([["hands", "Each player's hand"], ["discard", "The discard pile"], ["table", "The table"], ...g.zones.map((z: Json) => [z.id, txt(z.name) + (z.owner ? " (each player)" : "")] as [string, string])], s.to, (v) => (s.to = v))),
      typeof s.count === "object"
        ? field("How many, by players", textIn(countText(s.count), (v) => { const c = parseCount(v); if (c) s.count = c; }, { placeholder: "2: 7, 3+: 5" }), "Players: cards. For example 2: 7, 3-4: 6, 5+: 5")
        : field("How many", numIn(s.count === "all" ? undefined : s.count, (v) => (s.count = v ?? 0), { min: 0, disabled: s.count === "all" })),
      check("All the rest", s.count === "all", (v) => { s.count = v ? "all" : 1; re(); }),
      s.to === "hands" ? check("Depends on how many play", typeof s.count === "object", (v) => { s.count = v ? { "2": 7, "3+": 5 } : 7; re(); }) : null,
      check("Face up", !!s.faceUp, (v) => { if (v) s.faceUp = true; else delete s.faceUp; }),
      button("Remove", () => { g.deal.splice(i, 1); re(); }))),
    button("Add a deal step", () => { g.deal.push({ to: "hands", count: 1 }); re(); }),
    rules ? sheddingForm(g, re) : null,
    rules ? null : h("h2", {}, "Helpers"),
    rules ? null : check("Show whose turn it is, with a Done button", !!g.turns.show, (v) => { g.turns.show = v; re(); }),
    !rules && g.turns.show ? h("div", { class: "row" },
      field("Direction", select([["clockwise", "Clockwise"], ["counterclockwise", "Counter-clockwise"]], g.turns.direction ?? "clockwise", (v) => (g.turns.direction = v))),
      field("Who starts", select([["left-of-dealer", "Left of the dealer"], ["dealer", "The dealer"], ["random", "Someone at random"]], g.turns.first ?? "left-of-dealer", (v) => (g.turns.first = v)))) : null,
    rules ? null : check("Keep scores", !!g.score.show, (v) => { g.score.show = v; re(); }),
    !rules && g.score.show ? h("div", { class: "row" },
      field("Everyone starts with", numIn(g.score.start ?? 0, (v) => (g.score.start = v ?? 0))),
      field("Game ends at (optional)", numIn(g.score.goal, (v) => { if (v === undefined) delete g.score.goal; else g.score.goal = v; })),
      check("Lowest score wins", !!g.score.lowWins, (v) => (g.score.lowWins = v))) : null,
    rules ? null : h("h2", {}, "Tokens"),
    rules ? null : h("p", { class: "hint" }, "Chips or counters players move like cards."),
    ...(rules ? [] : g.tokens).map((t: Json, i: number) => h("div", { class: "row line" },
      field("Name", textIn(txt(t.name), (v) => { t.name = setTxt(t.name, v); }, { onchange: () => { t.id = unique(slug(txt(t.name), "token"), (s) => g.tokens.some((x: Json) => x !== t && x.id === s)); changed(); } })),
      field("Color", h("input", { type: "color", value: t.color ?? "#F2C14E", oninput: (e: Event) => { t.color = (e.target as HTMLInputElement).value; changed(); } })),
      field("Each player gets", numIn(t.each ?? 0, (v) => (t.each = v ?? 0), { min: 0, max: 50 })),
      field("In the middle", numIn(t.shared ?? 0, (v) => (t.shared = v ?? 0), { min: 0, max: 200 })),
      button("Remove", () => { g.tokens.splice(i, 1); re(); }))),
    rules ? null : button("Add a token", () => { g.tokens.push({ id: unique("chip", (s) => g.tokens.some((x: Json) => x.id === s)), name: "Chip", color: "#F2C14E", each: 5 }); re(); }),
    h("div", { class: "tools" }, button("Edit the game as JSON…", () => editJson("Game", g, (v) => { S.game = v; }))),
  );
}

// ---------------------------------------------------------------- Shedding (docs/jcdx-format.md section 13.4)

function countText(c: Record<string, number>): string { return Object.entries(c).map(([k, v]) => `${k}: ${v}`).join(", "); }
function parseCount(t: string): Record<string, number> | null {
  const out: Record<string, number> = {};
  for (const part of t.split(",")) {
    const m = /^\s*(\d+(?:-\d+|\+)?)\s*:\s*(\d+)\s*$/.exec(part);
    if (!m) return null;
    out[m[1]] = Number(m[2]);
  }
  return Object.keys(out).length ? out : null;
}

const SWITCH_ACTIONS = ["skip", "reverse", "draw2", "wild", "wild4", "swap"];
const PRESETS: Record<string, { decks: Json[]; deal: Json[]; parts: Json }> = {
  "crazy-eights": {
    decks: [{ deck: "builtin:standard" }], deal: [{ to: "hands", count: { "2": 7, "3+": 5 } }],
    parts: { start: { turnUp: 1, notWith: [{ rank: "8" }] }, match: { by: ["suit", "rank"] }, draw: { count: 1, thenMayPlay: true, mayDrawInstead: true },
      cards: [{ cards: { rank: "8" }, wild: true, effects: [{ effect: "choose-suit" }] }], score: { kind: "cards-left" }, announce: { at: 1, text: "1 card!" } },
  },
  switcheroo: {
    decks: [{ deck: "builtin:switcheroo" }], deal: [{ to: "hands", count: 7 }],
    parts: { start: { turnUp: 1, notWith: [{ rank: SWITCH_ACTIONS }] }, match: { by: ["suit", "rank"] },
      cards: [
        { cards: { rank: "skip" }, effects: [{ effect: "skip" }] },
        { cards: { rank: "reverse" }, effects: [{ effect: "reverse", twoPlayers: "skip" }] },
        { cards: { rank: "draw2" }, effects: [{ effect: "draw", count: 2 }] },
        { cards: { rank: "wild" }, wild: true, effects: [{ effect: "choose-suit" }] },
        { cards: { rank: "wild4" }, wild: true, effects: [{ effect: "choose-suit" }, { effect: "draw", count: 4 }] },
        { cards: { rank: "swap" }, wild: true, effects: [{ effect: "choose-suit" }, { effect: "swap-hands" }] }],
      score: { kind: "cards-left" } },
  },
};

function setMode(g: Json, v: string) {
  if (v === "shedding") {
    g.mode = "rules"; g.template = "shedding@1"; delete g.turns; delete g.score;
    if (!g.parts) g.parts = structuredClone(PRESETS["crazy-eights"].parts);
    if (!g.deal.length) g.deal = [{ to: "hands", count: 7 }];
    g.decks = g.decks.filter((u: Json) => u.deck !== "builtin:tarot");
    if (!g.decks.length) g.decks = [{ deck: "builtin:standard" }];
  } else {
    g.mode = "freestyle"; delete g.template; delete g.parts; g.turns = { show: true }; g.score = { show: false };
  }
}

function preset(g: Json, name: string) {
  if (g.parts && !confirm("Replace the deck, deal and rules on this tab?")) return;
  const p = structuredClone(PRESETS[name]);
  g.decks = p.decks; g.deal = p.deal; g.parts = p.parts;
}

const EFFECTS: [string, string][] = [
  ["skip", "Next player misses a turn"], ["reverse", "Play turns around"], ["draw", "Next player draws…"],
  ["choose-suit", "Call the suit to follow"], ["swap-hands", "Swap hands with a player"], ["play-again", "Play again"],
  ["everyone-draws", "Everyone else draws…"], ["pass-hands", "Everyone passes their hand"], ["discard-matching", "Also discard the cards of that suit"],
];

/** The ids a game's cards use, for the hints under the card pickers. */
function idsInUse(g: Json): { ranks: string[]; suits: string[] } {
  const ranks = new Set<string>(), suits = new Set<string>();
  for (const u of g.decks) {
    if (u.deck === "builtin:standard") { ["A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K"].forEach((r) => ranks.add(r)); if (u.jokers) ranks.add("joker"); "SHDC".split("").forEach((x) => suits.add(x)); }
    else if (u.deck === "builtin:switcheroo") { for (let i = 1; i <= 9; i++) ranks.add(String(i)); SWITCH_ACTIONS.forEach((r) => ranks.add(r)); ["coral", "gold", "teal", "plum"].forEach((x) => suits.add(x)); }
    else { const d = S.decks.find((x) => x.id === u.deck); for (const c of d?.cards ?? []) { if (c.rank) ranks.add(c.rank); if (c.suit) suits.add(c.suit); } }
  }
  return { ranks: [...ranks], suits: [...suits] };
}

/** A card picker: one kind of choice (rank, suit, card id, jokers) and a list of ids. Anything more is edited as JSON. */
function selectorIn(sel: Json, re: () => void): HTMLElement {
  const keys = Object.keys(sel);
  if (keys.length > 1) return h("code", { class: "grow" }, JSON.stringify(sel));
  const kind = keys[0] ?? "rank";
  const list = (v: Json) => (Array.isArray(v) ? v.join(", ") : v ?? "");
  return h("div", { class: "row" },
    field("Cards by", select([["rank", "Rank"], ["suit", "Suit"], ["card", "Card id"], ["joker", "Jokers"]], kind, (v) => {
      for (const k of Object.keys(sel)) delete sel[k];
      if (v === "joker") sel.joker = true; else sel[v] = "";
      re();
    })),
    kind === "joker" ? null : field(kind === "rank" ? "Ranks" : kind === "suit" ? "Suits" : "Card ids", textIn(list(sel[kind]), (v) => {
      const items = v.split(",").map((x) => x.trim()).filter(Boolean);
      sel[kind] = items.length === 1 ? items[0] : items;
    }, { placeholder: kind === "rank" ? "8" : "" })));
}

function sheddingForm(g: Json, re: () => void): HTMLElement {
  const p = g.parts = g.parts ?? {};
  p.start = p.start ?? { turnUp: 1 }; p.match = p.match ?? { by: ["suit", "rank"] }; p.draw = p.draw ?? {};
  p.cards = p.cards ?? []; p.score = p.score ?? { kind: "cards-left" }; p.announce = p.announce ?? { at: 1, text: "1 card!" };
  const ids = idsInUse(g);
  const by = (k: string) => p.match.by.includes(k);
  const setBy = (k: string, on: boolean) => { p.match.by = ["suit", "rank"].filter((x) => (x === k ? on : by(x))); };
  const length = p.score.goal != null ? "goal" : p.score.rounds != null ? "rounds" : "one";
  const fxRow = (c: Json, e: Json, j: number) => h("div", { class: "row" },
    field("Effect", select(EFFECTS, e.effect, (v) => { c.effects[j] = { effect: v, ...(v === "draw" || v === "everyone-draws" ? { count: 2 } : {}) }; re(); })),
    e.effect === "draw" || e.effect === "everyone-draws" ? field("Cards", numIn(e.count ?? 1, (v) => (e.count = v ?? 1), { min: 1, max: 20 })) : null,
    e.effect === "reverse" ? field("With two players", select([["skip", "The other misses a turn"], ["none", "Nothing more"]], e.twoPlayers ?? "skip", (v) => (e.twoPlayers = v))) : null,
    e.effect === "pass-hands" ? field("Which way", select([["play", "The way play goes"], ["left", "Left"], ["right", "Right"]], e.direction ?? "play", (v) => (e.direction = v))) : null,
    button("Remove", () => { c.effects.splice(j, 1); re(); }));
  return h("div", {},
    h("h2", {}, "How to play"),
    h("p", { class: "hint" }, `Ranks in this game: ${ids.ranks.join(" ") || "none yet"}. Suits: ${ids.suits.join(" ") || "none yet"}.`),
    h("div", { class: "row" },
      check("Match the suit", by("suit"), (v) => { setBy("suit", v); re(); }),
      check("Match the rank", by("rank"), (v) => { setBy("rank", v); re(); }),
      check("Turn up a card to start the pile", (p.start.turnUp ?? 1) === 1, (v) => { p.start.turnUp = v ? 1 : 0; re(); })),
    p.start.turnUp !== 0 ? h("div", { class: "row line" }, h("span", { class: "label" }, "Can't start the pile:"),
      ...(p.start.notWith ?? []).map((sel: Json, i: number) => h("div", { class: "row" }, selectorIn(sel, re), button("Remove", () => { p.start.notWith.splice(i, 1); re(); }))),
      button("Add", () => { (p.start.notWith = p.start.notWith ?? []).push({ rank: "" }); re(); })) : null,
    h("h2", {}, "When you can't play"),
    h("div", { class: "row" },
      field("Draw", select([["1", "One card"], ["2", "Two cards"], ["3", "Three cards"], ["until-playable", "Until a card fits"]], String(p.draw.count ?? 1),
        (v) => { p.draw.count = v === "until-playable" ? v : Number(v); })),
      check("Then you may play", p.draw.thenMayPlay ?? true, (v) => (p.draw.thenMayPlay = v)),
      check("You may draw even when you could play", p.draw.mayDrawInstead ?? true, (v) => (p.draw.mayDrawInstead = v))),
    h("h2", {}, "Special cards"),
    h("p", { class: "hint" }, "The first entry that fits a played card applies. Effects run in order: call a suit, then draw four, is a wild draw four."),
    ...p.cards.map((c: Json, i: number) => h("div", { class: "row line" },
      selectorIn(c.cards, re),
      check("Wild", !!c.wild, (v) => { if (v) c.wild = true; else delete c.wild; }),
      h("div", { class: "grow" }, ...(c.effects = c.effects ?? []).map((e: Json, j: number) => fxRow(c, e, j)),
        button("Add an effect", () => { c.effects.push({ effect: "skip" }); re(); })),
      button("Remove card", () => { p.cards.splice(i, 1); re(); }))),
    button("Add a special card", () => { p.cards.push({ cards: { rank: "" }, effects: [{ effect: "skip" }] }); re(); }),
    check("Draw cards stack: you may pass a draw on by playing another draw card", !!p.stack, (v) => { if (v) p.stack = { effects: ["draw"] }; else delete p.stack; re(); }),
    h("h2", {}, "Scoring"),
    h("div", { class: "row" },
      field("Score", select([["cards-left", "Cards left in hand (lowest wins)"], ["points", "Points to whoever goes out"], ["none", "No score"]], p.score.kind ?? "cards-left",
        (v) => { p.score.kind = v; if (v === "none") { delete p.score.goal; delete p.score.rounds; } re(); })),
      p.score.kind === "none" ? null : field("Game length", select([["one", "One round"], ["goal", "Rounds until a score is reached"], ["rounds", "A set number of rounds"]], length, (v) => {
        delete p.score.goal; delete p.score.rounds;
        if (v === "goal") p.score.goal = 100; else if (v === "rounds") p.score.rounds = 3;
        re();
      })),
      length === "goal" ? field("Goal", numIn(p.score.goal, (v) => (p.score.goal = v ?? 100), { min: 1, max: 10000 })) : null,
      length === "rounds" ? field("Rounds", numIn(p.score.rounds, (v) => (p.score.rounds = v ?? 3), { min: 1, max: 50 })) : null),
    h("div", { class: "row" },
      field("Badge when a player has this many cards left (0 for none)", numIn(p.announce.at, (v) => (p.announce.at = v ?? 0), { min: 0, max: 5 })),
      field("Badge text", textIn(p.announce.text ?? "", (v) => (p.announce.text = v), { maxlength: 20 }))),
  );
}

function renameZone(from: string, to: string) {
  const g = S.game!;
  const z = g.zones.find((x: Json) => x.id === from);
  if (!z || from === to) return;
  z.id = to;
  for (const s of g.deal) if (s.to === from) s.to = to;
}

// ---- Rules

function renderRules(): HTMLElement {
  const l = lang();
  const preview = h("div", { class: "md preview", "aria-label": "Preview" }, ...markdown(S.rules[l] ?? "", 2));
  return h("div", { class: "form wide" },
    h("h2", {}, "Rule sheet"),
    h("p", { class: "hint" }, "Explain how to play, in Markdown: # for headings, - for lists, **bold**. Players see it under How to play."),
    h("div", { class: "rules" },
      h("textarea", { rows: 24, class: "code", oninput: (e: Event) => { S.rules[l] = (e.target as HTMLTextAreaElement).value; changed(); preview.replaceChildren(...markdown(S.rules[l], 2)); } }, S.rules[l] ?? ""),
      preview));
}

// ---- Credits

function renderCredits(): HTMLElement {
  const m = S.manifest;
  m.credits = m.credits ?? [];
  const used = picturesIn([S.decks, S.game]);
  const pictures = [...S.images.keys()].filter((p) => used.has(p));
  const credited = new Set(m.credits.flatMap((c: Json) => c.files));
  const uncredited = pictures.filter((p) => !credited.has(p));
  const re = () => { changed(); render(); };
  return h("div", { class: "form wide" },
    h("h2", {}, "Credits"),
    h("p", { class: "hint" }, "Say who made each picture and under what license. Credits travel with the pack and stay when others edit it."),
    pictures.length ? "" : h("p", {}, "This pack has no pictures, so it needs no credits."),
    uncredited.length ? h("p", { class: "warn" }, `${uncredited.length} ${uncredited.length === 1 ? "picture has" : "pictures have"} no credit yet.`) : null,
    ...m.credits.map((c: Json, i: number) => {
      const lic = LICENCES.includes(c.license) ? c.license : c.license ? "other" : "NOASSERTION";
      return h("fieldset", { class: "credit" },
        h("div", { class: "row" },
          field("What", textIn(c.title ?? "", (v) => (c.title = v || undefined), { placeholder: "My card art" })),
          field("By", textIn(c.author ?? "", (v) => (c.author = v || undefined)))),
        h("div", { class: "row" },
          field("Where it's from", textIn(c.source ?? "", (v) => (c.source = v || undefined), { placeholder: "A web address, or Drawn for this pack" })),
          field("License", select([...LICENCES.map((x) => [x, x] as [string, string]), ["other", "Other"]], lic, (v) => { c.license = v === "other" ? prompt("SPDX license id:") ?? "NOASSERTION" : v; re(); }))),
        field("Changes made", textIn(c.changes ?? "", (v) => (c.changes = v || undefined), { placeholder: "Resized, cropped…" })),
        h("div", { class: "pics" }, ...pictures.map((p) => h("label", { class: "pic" + (c.files.includes(p) ? " on" : ""), title: p },
          h("input", { type: "checkbox", checked: c.files.includes(p), disabled: !c.files.includes(p) && credited.has(p),
            onchange: (e: Event) => { c.files = (e.target as HTMLInputElement).checked ? [...c.files, p] : c.files.filter((f: string) => f !== p); re(); } }),
          h("img", { src: S.images.get(p)!.url, alt: p })))),
        h("div", { class: "tools" },
          uncredited.length ? button("Add every picture without a credit", () => { c.files = [...c.files, ...uncredited]; re(); }) : null,
          button("Remove this credit", () => { m.credits.splice(i, 1); re(); }, "danger")));
    }),
    pictures.length ? button("Add a credit", () => { m.credits.push({ files: uncredited, author: m.author?.name || undefined, license: m.license }); re(); }) : null,
  );
}

// ---- Save

function renderSave(): HTMLElement {
  const used = picturesIn([S.decks, S.game]);
  const bytes = [...S.images].filter(([p]) => used.has(p)).reduce((a, [, i]) => a + i.data.length, 0);
  return h("div", { class: "form wide" },
    h("h2", {}, "Save your pack"),
    h("p", {}, `Pictures: ${[...used].filter((p) => S.images.has(p)).length}, ${size(bytes)}. A pack can be up to 10 MB.`),
    h("p", { class: "hint" }, "Saving checks the pack the same way the app does, then downloads it as a .jcdx file. Open that file on an Android phone with Just Cards, or send it to friends."),
    button("Check and download", () => { save(); }, "primary"),
    h("div", { id: "saveResult" }),
    h("h3", {}, "Share it with everyone"),
    h("p", { class: "hint", html: 'To add your pack to House of Cards, open a pull request on <a href="https://github.com/amruthwo/JustCards" target="_blank" rel="noopener">GitHub</a> that adds the file to docs/gallery/packs/. Every pack is looked at before it goes up.' }),
  );
}

// ---------------------------------------------------------------- start

(window as any).jcBuilder = { S, buildEntries, openBytes, thumbnail, render, addPictures, newPack, check: core.check };
const params = new URLSearchParams(location.search);
const toOpen = params.get("open");
if (toOpen && /^[\w./-]+\.jcdx$/.test(toOpen) && !toOpen.includes("..")) {
  fetch(`../gallery/${toOpen}`).then((r) => (r.ok ? r.arrayBuffer() : Promise.reject())).then((b) => openBytes(new Uint8Array(b), toOpen)).catch(() => { render(); toast("That pack couldn't be loaded.", true); });
} else render();
