// SPDX-License-Identifier: GPL-3.0-or-later
// The browser client: shows what the host sends and sends back what the player does. No game rules here.
import { Connection, ConnState, randomId } from "./connection";
import { fitDialogs } from "./dialogs";
import { avatarColor, SuitCode, theme as themeById, tokens, Theme } from "./design";
import { markdown } from "./markdown";
import { Action, DECK, DISCARD, GameGuide, handId, Option, Player, PlayerView, Summary, TABLE, ZoneView } from "./protocol";
import { areaOf, Areas, cellAt, cellOf, landsUp, layout, lookOf, onGrid, othersOf, promptColors, RANK_VALUE, Rect, Renderer, Slot, spotId, swapPlaces, meldAt, meldRects } from "./table";
import { backSvg, faceName, faceSvg } from "./cards";
import { icon } from "./icons";
import { onPacksLoaded } from "./packs";
import { colorSuits } from "./suits";
import { cuesFor, play, play as playSound, SoundName, unlockAudio } from "./sound";

/** One-player patience games, played on the host's phone. */

const $ = <T extends HTMLElement>(id: string) => document.getElementById(id) as T;

// ---------------------------------------------------------------- preferences (per browser / home-screen app)
const store: Record<string, string> = (() => { try { localStorage.setItem("jc", "1"); return localStorage as unknown as Record<string, string>; } catch { return {}; } })();
/**
 * A shared table screen: watches the public table and never takes a seat. Set in Settings ("Use this device as the
 * table", kept in this browser), by holding the deck for five seconds, or with ?screen in the address. Not in Play solo.
 */
const screenMode = !(globalThis as { jcLocal?: unknown }).jcLocal && (new URLSearchParams(location.search).has("screen") || store.jcTable === "1");
if (screenMode) document.body.classList.add("screen");
const prefs = {
  get client() { return store.jcClient || (store.jcClient = randomId()); },
  get name() { return store.jcName || ""; },
  set name(v: string) { store.jcName = v; },
  get theme() { return store.jcTheme || "classic"; },
  set theme(v: string) { store.jcTheme = v; },
  get emoji() { return store.jcEmoji || "🙂"; },
  set emoji(v: string) { store.jcEmoji = v; },
  /** Index into tokens.avatarColors; 0 lets the host pick. */
  get color() { return Number(store.jcColor || 0); },
  set color(v: number) { store.jcColor = String(v); },
  get fourColor() { return store.jcFour === "1"; },
  set fourColor(v: boolean) { store.jcFour = v ? "1" : "0"; },
  /** Big screens: the players panel stays open beside the table (default on). */
  get side() { return store.jcSide !== "0"; },
  set side(v: boolean) { store.jcSide = v ? "1" : "0"; },
  /** On a table screen: where people moved seats round the edge (player id to place; table.ts arrange). */
  get places(): Record<string, number> { try { return JSON.parse(store.jcPlaces || "{}"); } catch { return {}; } },
  set places(v: Record<string, number>) { store.jcPlaces = JSON.stringify(v); },
  /** Large-print cards: big corner index, one big rank and suit in the middle. */
  get large() { return store.jcLarge === "1"; },
  set large(v: boolean) { store.jcLarge = v ? "1" : "0"; },
  /** The magnifying glass in the header (on unless turned off). */
  get lens() { return store.jcLens !== "0"; },
  set lens(v: boolean) { store.jcLens = v ? "1" : "0"; },
  /** Beginner hints in games (on unless turned off). */
  get sound() { return store.jcSound !== "0"; },
  set sound(v: boolean) { store.jcSound = v ? "1" : "0"; },
  get hints() { return store.jcHints !== "0"; },
  set hints(v: boolean) { store.jcHints = v ? "1" : "0"; },
  /** When it becomes your turn: "click", "doorbell", "buzz" (vibrate only) or "none". */
  get turnAlert() { return store.jcTurn || "click"; },
  set turnAlert(v: string) { store.jcTurn = v; },
};

// When hosting moved to another phone, the old page sent us here with our profile in the address (localStorage
// belongs to the old address). Take it, then tidy the address bar.
(() => {
  const m = location.hash.match(/^#jc=(.+)$/);
  if (!m) return;
  try {
    const p = JSON.parse(decodeURIComponent(m[1])) as Record<string, string>;
    for (const k of ["jcClient", "jcName", "jcEmoji", "jcColor", "jcTheme", "jcFour", "jcHints", "jcLens"]) if (typeof p[k] === "string") store[k] = p[k];
  } catch { /* ignore a damaged link */ }
  history.replaceState(null, "", location.pathname + location.search);
})();

fitDialogs();

// ---------------------------------------------------------------- state
let view: PlayerView | null = null;
(globalThis as { jcView?: () => PlayerView | null }).jcView = () => view; // tools/webtest reads this
// tools/webtest/freeplay.py measures the layout through this: the slots, and the areas with their maps as objects.
(globalThis as { jcLayout?: () => unknown }).jcLayout = () => areas && {
  slots, me, w: $("table").clientWidth, h: $("table").clientHeight,
  areas: { ...areas, seats: Object.fromEntries(areas.seats), extra: Object.fromEntries(areas.extra), chips: Object.fromEntries(areas.chips ?? new Map()), piles: Object.fromEntries(areas.piles ?? new Map()) },
};
(globalThis as { jcFaceSvg?: (face: string) => string }).jcFaceSvg = (face) => faceSvg({ rank: "SP", face }, theme.card, { dark: theme.dark }); // and this, to check card art
// A card by its short name ("AS", "10H", "RJ", "tee/eagle"), as core Store.cover lists them: tools/make-store.py draws covers with it.
(globalThis as { jcCardSvg?: (code: string) => string }).jcCardSvg = (code) => code === "back" ? backSvg(theme.card) : faceSvg(
  // A text card: "text/<kind>:<words>" (core Store.coverCard).
  code.startsWith("text/") ? { face: code.slice(0, code.indexOf(":")), kind: code.slice(5, code.indexOf(":")), text: code.slice(code.indexOf(":") + 1) }
  : code.includes("/") ? { rank: "X", face: code } : code === "RJ" || code === "BJ" ? { rank: "JK", red: code === "RJ" }
    : { rank: code.slice(0, -1), suit: code.slice(-1) as SuitCode, red: "HD".includes(code.slice(-1)) }, theme.card, { dark: theme.dark, prompt: promptColors(theme) });
let me = "";
let selected = new Set<string>();
let slots: Slot[] = [];
let areas: Areas | null = null;
/** Free play: how far the strip of piles beyond this screen's grid is scrolled. */
let stripScroll = 0;
/** Free play: on the table means a pile or a row of your own area (not another player's area). */
const tableZone = (id: string) => view?.zones.find((z) => z.id === id)?.kind === "table" && (areaOf(id)?.[0] ?? me) === me;
let theme: Theme = themeById(prefs.theme);
const renderer = new Renderer($("cards"));
onPacksLoaded(() => draw());

/** The solo build (web/src/solo.ts) plays on a table in the page instead of a host's: same calls and events. */
type Conn = Pick<Connection, "start" | "hello" | "act" | "takeBack" | "you"> & { guides?: () => GameGuide[]; menu?: () => void; nudge?: (to: string) => void };
const solo = (globalThis as { jcLocal?: new (...a: ConstructorParameters<typeof Connection>) => Conn }).jcLocal;
const conn: Conn = new (solo ?? Connection)(prefs.client, () => ({ name: prefs.name || (screenMode ? "Table" : "Guest"), emoji: prefs.emoji, ...(prefs.color ? { color: prefs.color } : {}), ...(screenMode ? { screen: true } : {}) }), {
  nudged(from) {
    // Someone reminding you it's your turn: the doorbell (if sound is on), a buzz, and who it was.
    if (prefs.sound) playSound("doorbell", 0.9);
    try { navigator.vibrate?.([60, 100, 60, 100, 120]); } catch { /* not supported */ }
    toast(`${view?.players.find((p) => p.id === from)?.name ?? "Someone"} says it's your turn`);
  },
  moved(host, port) {
    toast("The table moved to another phone. Following…");
    const carry: Record<string, string> = {};
    for (const k of ["jcClient", "jcName", "jcEmoji", "jcColor", "jcTheme", "jcFour", "jcHints", "jcLens"]) if (store[k] !== undefined) carry[k] = store[k];
    setTimeout(() => { location.href = `http://${host}:${port}/${location.search}#jc=${encodeURIComponent(JSON.stringify(carry))}`; }, 600);
  },
  view(v, you) {
    const prev = view;
    view = v; me = you;
    if (prev) effects(prev, v);
    const keys = new Set<string>();
    for (const z of v.zones) z.cards.forEach((_, i) => keys.add(keyAt(z, i)));
    selected = new Set([...selected].filter((k) => keys.has(k)));
    draw(prev ? v.last ?? null : null);
  },
  rejected(r) { toast(r.message, "nope"); if (prefs.sound) play("nope"); },
  state(s) { setStatus(s); },
});

function keyAt(z: ZoneView, i: number) { const c = z.cards[i]; return c.id !== undefined ? `c${c.id}` : `${z.id}#${i}`; }

// ---------------------------------------------------------------- drawing
function applyTheme() {
  theme = themeById(prefs.theme);
  const r = document.documentElement.style;
  r.setProperty("--table", theme.table.base);
  r.setProperty("--table-center", theme.table.center);
  r.setProperty("--line", theme.table.line);
  r.setProperty("--on-table", theme.ui.onTable);
  r.setProperty("--primary", theme.ui.primary);
  r.setProperty("--on-primary", theme.ui.onPrimary);
  r.setProperty("--surface", theme.ui.surface);
  r.setProperty("--on-surface", theme.ui.onSurface);
  r.setProperty("--selected", theme.card.selected);
  const u = theme.ui as typeof theme.ui & Record<string, string | undefined>;
  r.setProperty("--tertiary", theme.ui.tertiary);
  r.setProperty("--secondary-container", u.secondaryContainer ?? theme.ui.surface);
  r.setProperty("--on-secondary-container", u.onSecondaryContainer ?? theme.ui.onSurface);
  r.setProperty("--tertiary-container", u.tertiaryContainer ?? theme.ui.surface);
  r.setProperty("--on-tertiary-container", u.onTertiaryContainer ?? theme.ui.onSurface);
  r.setProperty("--primary-container", u.primaryContainer ?? theme.ui.primary);
  r.setProperty("--on-primary-container", u.onPrimaryContainer ?? theme.ui.onPrimary);
  r.setProperty("--surface-high", u.surfaceContainerHigh ?? theme.ui.surface);
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", theme.table.base);
  renderer.clear();
}

function zoneRect(id: string | undefined): Rect | null {
  if (!id || !areas) return null;
  if (id === DECK) return areas.deck;
  if (id === DISCARD) return areas.discard;
  const ex = areas.extra.get(id);
  if (ex) return { x: ex.x, y: ex.y, w: Math.min(ex.w, areas.cardW), h: ex.h };
  if (id === TABLE) return { x: areas.table.x + areas.table.w / 2 - areas.cardW / 2, y: areas.table.y, w: areas.cardW, h: areas.cardW * 1.4 };
  if (id === handId(me)) return { x: areas.hand.x + areas.hand.w / 2 - areas.handW / 2, y: areas.hand.y + 20, w: areas.handW, h: areas.handW * 1.4 };
  const seat = areas.seats.get(id.replace(/^hand:/, ""));
  return seat ? { x: seat.x + seat.w / 2 - 20, y: seat.y + 24, w: areas.cardW * 0.5, h: areas.cardW * 0.7 } : null;
}

/** A pack zone's name from the game's vars.zones ("pile=Pile;tokens=Tokens"); "pile:<player>" is that player's Pile. */
function zoneName(id: string): string | undefined {
  const names = new Map((view?.game?.vars.zones ?? "").split(";").filter(Boolean).map((kv) => kv.split("=") as [string, string]));
  const base = id.includes(":") ? id.slice(0, id.indexOf(":")) : id;
  const name = names.get(base);
  if (!name) return undefined;
  const owner = id.includes(":") ? id.slice(id.indexOf(":") + 1) : undefined;
  if (!owner || owner === me) return name;
  return `${view?.players.find((p) => p.id === owner)?.name ?? "someone"}'s ${name}`;
}

function describe(s: Slot): string {
  const c = s.card;
  let name = "Face-down card";
  if (c.text !== undefined) name = `${c.kind === "prompt" ? "Prompt" : "Answer"}: ${c.text.replace(/_{3,}/g, "blank")}`;
  else if (c.face) name = faceName(c.face);
  else if (c.rank === "JK") name = c.red ? "Red joker" : "Black joker";
  else if (c.rank) {
    const r = ({ A: "Ace", J: "Jack", Q: "Queen", K: "King" } as Record<string, string>)[c.rank] ?? c.rank;
    const suit = ({ S: "spades", H: "hearts", C: "clubs", D: "diamonds", T: "stars" } as Record<string, string>)[c.suit ?? ""] ?? "";
    name = `${r} of ${suit}`;
  }
  if (s.zone === handId(me)) return `${name}, in your hand`;
  if (s.zone === TABLE || s.zone.startsWith("spot:")) return `${name}, on the table`;
  const ar = areaOf(s.zone);
  if (ar) return ar[0] === me ? `${name}, in your area` : `${name}, in front of ${view?.players.find((p) => p.id === ar[0])?.name ?? "someone"}`;
  if (s.zone === DISCARD) return `${name}, discard pile`;
  if (s.zone === DECK) return `${name}, deck`;
  const zn = zoneName(s.zone);
  if (zn) return `${name}, ${zn}`;
  return name;
}

let dragKey: string | undefined;
/** The sets and runs you put together in your hand (5-Star Rummy; only you are sent them), as slot keys. */
function handMelds(): string[][] {
  return (view?.game?.vars.mine ?? "").split(";").filter(Boolean).map((m) => m.split(",").map((id) => `c${id}`));
}

/** The player a held card would be given to if dropped now (their seat label lights up). */
let passTo: string | undefined;

/** Four suit colors by choice; a five-suit deck always shows its five. */
const manyColors = () => prefs.fourColor || view?.game?.vars.suits === "five";

function draw(last: PlayerView["last"] | null = null) {
  if (!view) return;
  const box = $("table");
  const w = box.clientWidth, h = box.clientHeight;
  const out = layout(view, me, w, h, selected, prefs.places, stripScroll);
  slots = out.slots; areas = out.areas;
  renderer.maxW = areas.handW;
  const from = last ? zoneRect(last.from) : null;
  const flipIn = !!last && (last.type === "draw" || last.type === "deal" || last.type === "flip" || last.from === DECK);
  const hinted = new Set(prefs.hints ? (view.game?.hint?.cards ?? []).map((id) => `c${id}`) : []);
  renderer.render(slots, theme, { backRef: view.game?.vars.back, fourColor: manyColors(), wild: view.game?.vars.wild, melds: handMelds(), large: prefs.large, selected, hinted, dragging: dragKey, from, flipIn, describe });
  drawLabels();
  drawMelds();
  drawGame();
  drawBar();
  for (const id of ["gameStatus", "hint", "bar"]) colorSuits($(id), manyColors(), theme.table.base);
  if (lensAt) requestAnimationFrame(fillLens); // the magnified copy follows the table
}

// ---------------------------------------------------------------- melds: hold one to see all of its cards
/** The sizes of the melds on the table (Ladder Rummy), or none. */
function meldSizes() { return blanksGame() ? [] : (view?.game?.vars.groups ?? "").split(",").map(Number).filter((n) => n > 0); }

/** Where each meld lies: a folded one's box, else the box round its cards. */
function meldBoxes(sizes: number[]): Rect[] { return areas?.melds?.length ? areas.melds : meldRects(slots, sizes); }

/** An invisible button over each meld (with its short name when the melds are folded): hold it and the meld opens. */
function drawMelds() {
  const sizes = meldSizes();
  if (!sizes.length || !areas) return;
  const labels = (view!.game!.vars.labels ?? "").split(";");
  meldBoxes(sizes).forEach((r, i) => {
    const b = document.createElement("button");
    b.type = "button"; b.className = "meld";
    b.style.cssText = `transform:translate(${r.x}px, ${r.y}px);width:${r.w}px;height:${r.h}px`;
    b.setAttribute("aria-label", `${labels[i] ? `${labels[i]}: ` : ""}${sizes[i]} cards. Hold to see them all`);
    if (areas!.melds?.[i] && labels[i]) b.append(Object.assign(document.createElement("span"), { textContent: labels[i] }));
    b.onpointerdown = (e) => holdMeld(e, i);
    b.oncontextmenu = (e) => e.preventDefault(); // a long press isn't a right click here
    b.onclick = (e) => { if (e.detail === 0) { openMeld(i); peekTimer = window.setTimeout(closeMeld, 2500); } }; // from the keyboard
    $("chips").append(b);
  });
}

let peekTimer = 0;
const peek = document.createElement("div");
peek.id = "peek"; peek.hidden = true;
$("table").append(peek);

/** Held: open until let go, and sliding onto another meld opens that one. */
function holdMeld(e: PointerEvent, first: number) {
  e.preventDefault();
  let now = first;
  openMeld(first); tick();
  const move = (m: PointerEvent) => {
    if (m.pointerId !== e.pointerId || !areas) return;
    const box = $("table").getBoundingClientRect(), x = m.clientX - box.left, y = m.clientY - box.top;
    const i = meldBoxes(meldSizes()).findIndex((r) => near(x, y, r, 3));
    if (i >= 0 && i !== now) { now = i; openMeld(i); tick(); }
  };
  const up = (m: PointerEvent) => {
    if (m.pointerId !== e.pointerId) return;
    removeEventListener("pointermove", move); removeEventListener("pointerup", up); removeEventListener("pointercancel", up);
    closeMeld();
  };
  addEventListener("pointermove", move); addEventListener("pointerup", up); addEventListener("pointercancel", up);
}

function closeMeld() { clearTimeout(peekTimer); peek.hidden = true; peek.replaceChildren(); }

/** Meld [i] spread out large, above where it lies (or below or beside it near the top edge). As in the app (TableView.kt, MeldPeek). */
function openMeld(i: number) {
  clearTimeout(peekTimer);
  const sizes = meldSizes();
  if (!areas || !sizes[i]) { closeMeld(); return; }
  const from = sizes.slice(0, i).reduce((a, b) => a + b, 0);
  const cards = slots.filter((s) => s.zone === TABLE && s.index >= from && s.index < from + sizes[i]).sort((a, b) => a.index - b.index);
  const r = meldBoxes(sizes)[i];
  const W = $("table").clientWidth, pad = 12, room = W - 16 - pad * 2;
  const cw = Math.min(Math.max(areas.handW, 72), 120, room / (1 + 0.3 * (cards.length - 1)));
  const step = cards.length < 2 ? 0 : Math.min(cw * 0.55, (room - cw) / (cards.length - 1));
  const w = cw + step * (cards.length - 1) + pad * 2, h = cw * 1.4 + pad * 2;
  // Above the meld; with no room there, below it (clear of the finger); else beside it, on the roomier side.
  const H = $("table").clientHeight, top = 8 - $("table").getBoundingClientRect().top;
  let x = Math.min(Math.max(r.x + r.w / 2 - w / 2, 8), W - w - 8), y = r.y - h - 14;
  if (y < top) {
    if (r.y + r.h + 44 + h <= H) y = r.y + r.h + 44;
    else { y = Math.max(top, 8); const mid = r.x + r.w / 2; x = mid > W / 2 ? Math.max(8, r.x - w - 20) : Math.min(W - w - 8, r.x + r.w + 20); }
  }
  peek.style.cssText = `transform:translate(${x}px, ${y}px);width:${w}px;height:${h}px`;
  peek.replaceChildren(...cards.map((s, k) => {
    const c = renderer.element(s.key)!.cloneNode(true) as HTMLElement;
    c.className = "card"; c.style.transition = "none"; c.style.zIndex = String(k);
    c.style.transform = `translate(${pad + k * step}px, ${pad}px) scale(${cw / renderer.maxW})`;
    return c;
  }));
  peek.hidden = false;
}

// ---------------------------------------------------------------- the magnifying glass
/**
 * Press the magnifying glass at the bottom and drag it over the table: a lens above the finger shows what's under it,
 * bigger. Letting go puts it away. The press belongs to the button from start to end, so no card can move. The lens
 * holds a copy of the table drawn larger, so the cards stay sharp. As in the app (ui/Lens.kt).
 */
const LENS_ZOOM = 2.2;
let lensAt: { x: number; y: number } | null = null;
const lens = document.createElement("div");
lens.id = "lens"; lens.hidden = true; lens.setAttribute("aria-hidden", "true"); lens.inert = true;
document.body.append(lens); // after the table: ids in the copy are repeated, and the page finds the real ones first

function fillLens() {
  if (!lensAt) return;
  const t = $("table");
  const copy = t.cloneNode(true) as HTMLElement;
  copy.style.cssText = `position:absolute;left:0;top:0;width:${t.clientWidth}px;height:${t.clientHeight}px;transform-origin:0 0`;
  lens.replaceChildren(copy);
  placeLens();
}

function placeLens() {
  if (!lensAt) return;
  const copy = lens.firstElementChild as HTMLElement | null;
  if (!copy) return;
  const t = $("table").getBoundingClientRect();
  pickSide(lensAt.x, innerWidth);
  const { x, y, w, h } = lensRect(lensAt.x, lensAt.y, innerWidth, innerHeight, lensSide);
  // What is under the finger, kept on the table (the button itself is outside it).
  const px = Math.min(Math.max(lensAt.x - t.left, 0), t.width), py = Math.min(Math.max(lensAt.y - t.top, 0), t.height);
  copy.style.transform = `translate(${w / 2 - px * LENS_ZOOM}px, ${h / 2 - py * LENS_ZOOM}px) scale(${LENS_ZOOM})`;
  lens.style.cssText = `width:${w}px;height:${h}px;transform:translate(${x}px, ${y}px)`;
}

/** Which side of the finger the lens slides to near the top edge: 1 right, -1 left. Kept while it's there, so it doesn't hop. */
let lensSide = 1;

/**
 * Where the lens goes for a finger at (fx, fy) on a W x H screen. Above the finger wherever that fits. Toward the top
 * edge it first gets lower, then slides over beside the finger, bit by bit as the finger goes up: it never jumps and
 * the finger never covers it. [side]: the side it slides to. A port of LensState.place (ui/Lens.kt).
 */
function lensRect(fx: number, fy: number, W: number, H: number, side: number): Rect {
  const edge = 8, gap = 32, w0 = Math.min(320, W * 0.78), h0 = Math.min(200, H * 0.36), low = Math.min(110, H * 0.26);
  const room = fy - gap - edge;
  const h = Math.min(h0, Math.max(low, room));
  const t = Math.min(1, Math.max(0, (low + 48 - room) / (48 + gap * 0.75)));
  const slid = t * t * (3 - 2 * t);
  const beside = Math.min(w0, (side > 0 ? W - fx : fx) - gap - edge);
  const w = w0 + (beside - w0) * slid;
  const above = Math.min(Math.max(fx - w0 / 2, edge), W - w0 - edge);
  const next = side > 0 ? fx + gap : fx - gap - beside;
  return { x: above + (next - above) * slid, y: Math.max(edge, fy - gap - h), w, h };
}

/** The side with room for the lens: it stays put until the finger is so near that edge that it no longer fits there. */
function pickSide(fx: number, W: number) {
  const room = (lensSide > 0 ? W - fx : fx) - 40;
  if (room < Math.min(120, W / 2 - 41)) lensSide = -lensSide;
}

function wireLens() {
  const b = $("lensBtn");
  b.append(icon("zoom_in"));
  b.hidden = !prefs.lens;
  let moved = false, x0 = 0, y0 = 0;
  b.addEventListener("pointerdown", (e) => {
    b.setPointerCapture(e.pointerId);
    moved = false; x0 = e.clientX; y0 = e.clientY;
    lensAt = { x: e.clientX, y: e.clientY };
    lensSide = e.clientX > innerWidth / 2 ? -1 : 1;
    lens.hidden = false;
    fillLens();
    tick();
  });
  b.addEventListener("pointermove", (e) => {
    if (!lensAt) return;
    if (Math.hypot(e.clientX - x0, e.clientY - y0) > 12) moved = true;
    lensAt = { x: e.clientX, y: e.clientY };
    placeLens();
  });
  const away = () => { lensAt = null; lens.hidden = true; lens.replaceChildren(); };
  b.addEventListener("pointerup", () => { if (lensAt && !moved) toast("Hold the magnifying glass and drag it over the cards"); away(); });
  b.addEventListener("pointercancel", away);
  b.addEventListener("contextmenu", (e) => e.preventDefault()); // a long press isn't a right click here
}

/** The game's status line, hint and rules button; hidden at a free-play table. */
function drawGame() {
  if ((document.getElementById("playersDialog") as HTMLDialogElement | null)?.open) renderPlayers();
  renderSide(); // the side panel follows every change (it redraws the table only when it opens or closes)
  const g = view?.game;
  const box = $("game");
  box.hidden = !g;
  if (!g) return;
  $("gameStatus").textContent = g.status;
  const hint = $("hint");
  // Say What?: the answers picked out, read into the prompt, to read aloud.
  const group = blanksGame() ? slots.find((x) => selected.has(x.key) && x.zone.startsWith("group:"))?.zone : undefined;
  const sentence = group ? g.vars[`fill:${group.slice(6)}`] : undefined;
  const text = sentence ? `\u201c${sentence}\u201d` : prefs.hints && g.hint ? g.hint.text : "";
  hint.hidden = !text;
  if (text && hint.dataset.text !== text) {
    hint.dataset.text = text;
    hint.innerHTML = "";
    hint.append(badge("★", "hint"), Object.assign(document.createElement("span"), { textContent: text }));
  }
  // A tarot reading: vars.reading, a line per card ("Past: The Tower, upside down. ...").
  const reading = $("reading");
  const lines = g.vars.reading ?? "";
  reading.hidden = !lines;
  if (reading.dataset.text !== lines) {
    reading.dataset.text = lines;
    reading.innerHTML = "";
    for (const line of lines.split("\n").filter(Boolean)) {
      const cut = line.indexOf(". ");
      const head = cut > 0 ? line.slice(0, cut) : "";
      if (head.includes(": ")) {
        reading.append(Object.assign(document.createElement("b"), { textContent: head + "." }), Object.assign(document.createElement("p"), { textContent: line.slice(cut + 2) }));
      } else reading.append(Object.assign(document.createElement("p"), { textContent: line, className: "note" }));
    }
  }
}

// ---------------------------------------------------------------- rules, fetched once from the host
let guides: GameGuide[] | null = null;
async function openGuide() {
  const g = view?.game;
  if (!g) return;
  // Fetched again when this game isn't in the list: the host may have added a pack since.
  if (conn.guides) guides = conn.guides();
  else if (!guides || !guides.some((x) => x.id === g.id)) {
    try { guides = await (await fetch("games")).json(); } catch { toast("Couldn't load the rules."); return; }
  }
  const guide = guides!.find((x) => x.id === g.id);
  $("guideTitle").textContent = `How to play ${g.name}`;
  const body = $("guideBody");
  body.innerHTML = "";
  for (const sec of guide?.guide ?? []) {
    const h = document.createElement("h3"); h.textContent = sec.title;
    const sec2 = document.createElement("section"); sec2.append(h);
    if (sec.markdown) { const md = document.createElement("div"); md.className = "md"; md.append(...markdown(sec.text, 4)); sec2.append(md); }
    else { const t = document.createElement("p"); t.textContent = sec.text; sec2.append(t); }
    body.append(sec2);
  }
  ($("guideDialog") as HTMLDialogElement).showModal();
}

function drawLabels() {
  if (!view || !areas) return;
  $("chips").innerHTML = "";
  const z = (id: string) => view!.zones.find((x) => x.id === id);
  const place = (el: HTMLElement, r: Rect) => { el.style.transform = `translate(${r.x}px, ${r.y}px)`; el.style.width = `${r.w}px`; el.style.height = `${r.h}px`; };
  place($("deckOutline"), areas.deck);
  place($("discardOutline"), areas.discard);
  // Kings in the Corner: the pile below the deck covers its label; the status line gives the count.
  const free = !!areas.grid;
  $("deckLabel").textContent = free ? "" : view.game?.vars.layout === "tricks" ? (view.game.id === "oh-hell" ? "Trump" : view.game.id.startsWith("pack:") ? ((z(DECK)?.cards ?? []).slice(-1)[0]?.up ? "Trump" : "Not dealt") : "Kitty") : view.game?.vars.layout === "corners" ? "" : `Deck · ${z(DECK)?.cards.length ?? 0}`;
  $("discardLabel").textContent = free ? "" : `Discard · ${z(DISCARD)?.cards.length ?? 0}`;
  $("discardLabel").textContent = view.game?.id === "blackjack" ? `Used · ${z(DISCARD)?.cards.length ?? 0}` : $("discardLabel").textContent;
  if (sevensGame()) { $("deckLabel").textContent = ""; $("discardLabel").textContent = ""; }
  const seats = $("seats");
  seats.innerHTML = "";
  // Blackjack: the dealer's cards lie in the table area; label them with the total the dealer shows.
  if (view.game?.id === "blackjack" && (z(TABLE)?.cards.length ?? 0) > 0) {
    const d = document.createElement("div");
    d.className = "seat dealer";
    d.textContent = "Dealer" + (view.game.vars.dealer ? ` · ${view.game.vars.dealer}` : "");
    d.style.transform = `translate(${areas.table.x + 6}px, ${areas.table.y - 24}px)`;
    seats.appendChild(d);
  }
  $("table").classList.toggle("solitaire", !!solitaire());
  // A solitaire's piles, and Kings in the Corner's: an outline where a card would go, no names.
  if (solitaire() || view.game?.vars.layout === "corners") for (const r of areas.extra.values()) {
    const o = document.createElement("div");
    o.className = "outline zone-outline";
    o.style.transform = `translate(${r.x}px, ${r.y}px)`;
    // One card's place: a corners pile's area also covers its cascade, which runs down or across.
    const cw = view.game?.vars.layout === "corners" ? Math.min(r.w, r.h / 1.4) : r.w;
    o.style.width = `${cw}px`; o.style.height = `${cw * 1.4}px`;
    seats.appendChild(o);
  }
  // Palace: the burned pile, outlined and counted, like the deck; no outline over the table cards.
  else if (palaceGame()) {
    const b = areas.piles?.get("burned");
    if (b) {
      const o = document.createElement("div");
      o.className = "outline";
      place(o, b);
      const d = document.createElement("span");
      d.className = "label";
      d.textContent = `Burned · ${z("burned")?.cards.length ?? 0}`;
      o.append(d);
      seats.append(o);
    }
    const mineR = areas.extra.get(`up:${me}`);
    if (mineR) {
      const d = document.createElement("div");
      d.className = "seat zone-label";
      d.textContent = "Table cards";
      d.style.transform = `translate(${mineR.x}px, ${mineR.y - 17}px)`;
      seats.append(d);
    }
  }
  // Fan Tan: the pot over the rows; an empty row's starting place outlined, with its card named.
  else if (sevensGame()) {
    const pot = areas.extra.get("pot");
    if (pot && view.game?.vars.pot !== undefined) {
      const d = document.createElement("div");
      d.className = "seat zone-label pot-label";
      d.textContent = `Pot · ${view.game.vars.pot}`;
      d.style.transform = `translate(${pot.x}px, ${pot.y}px)`;
      d.style.width = `${pot.w}px`; d.style.textAlign = "center"; d.style.lineHeight = `${pot.h}px`;
      seats.append(d);
    }
    const start = Number(view.game?.vars.start ?? 7);
    const rank = Object.keys(RANK_VALUE).find((k) => RANK_VALUE[k] === start) ?? "7";
    const sym: Record<string, string> = { S: "♠", H: "♥", C: "♣", D: "♦" };
    for (const [id, r] of areas.extra) {
      if (!id.startsWith("row:") || (z(id)?.cards.length ?? 0) > 0) continue;
      const cw = r.h / 1.4;
      const o = document.createElement("div");
      o.className = "outline zone-outline row-start";
      place(o, { x: r.x + (start - 1) * (r.w - cw) / 12, y: r.y, w: cw, h: r.h });
      o.textContent = rank + (sym[id.slice(4)] ?? "");
      seats.append(o);
    }
  }
  // Golf: no names over the grids; an outline where the card you take this turn goes.
  else if (golfGame()) {
    const r = areas.hand;
    if (r.w > 0) {
      const o = document.createElement("div");
      o.className = "outline zone-outline";
      o.style.transform = `translate(${r.x}px, ${r.y}px)`;
      o.style.width = `${r.w}px`; o.style.height = `${r.h}px`;
      const d = document.createElement("div");
      d.className = "label";
      d.textContent = "Your card";
      o.append(d);
      seats.append(o);
    }
  }
  // Free play: the place for a new row of your area, and the strip of piles beyond this screen's grid.
  else if (free) drawFree(seats);
  // Say What?: a place for each player's answers while they come in, numbers on the answers once turned over,
  // and whose each one was once the judge has picked.
  else if (blanksGame()) drawBlanks(seats);
  // A pack's own zones: their names above them (yours and the shared ones; others' are small at their seats).
  else for (const [id, r] of areas.extra) {
    const zv = z(id);
    if (!zv || (zv.owner && zv.owner !== me)) continue;
    const base = id.includes(":") ? id.slice(0, id.indexOf(":")) : id;
    const names = new Map((view.game?.vars.zones ?? "").split(";").filter(Boolean).map((kv) => kv.split("=") as [string, string]));
    const d = document.createElement("div");
    d.className = "seat zone-label";
    d.textContent = `${names.get(base) ?? base}${zv.layout === "stack" ? ` · ${zv.cards.length}` : ""}`;
    d.style.transform = `translate(${r.x}px, ${r.y - 17}px)`;
    seats.appendChild(d);
    // An outline where a card would go, so empty places can be seen and dropped on.
    const o = document.createElement("div");
    o.className = "outline zone-outline";
    o.style.transform = `translate(${r.x}px, ${r.y}px)`;
    o.style.width = `${zv.layout === "stack" ? r.w : Math.min(r.w, areas.cardW)}px`; o.style.height = `${r.h}px`;
    seats.appendChild(o);
  }
  const online = view.online ? new Set(view.online) : null;
  view.players.forEach((p, i) => {
    const r = areas!.seats.get(p.id);
    if (!r) return;
    const n = z(handId(p.id))?.cards.length ?? 0;
    const away = online !== null && !online.has(p.id) && !p.id.startsWith("cpu-"); // computer players are always here
    const el = document.createElement("div");
    const g = view!.game;
    const turn = g?.turn === p.id;
    const word = g?.badges?.[p.id];
    // With a badge the score is just the number ("Desk · 19 · +10 · 110"), to keep labels short.
    const score = g && g.scoreLabel !== "cards" && g.scores[p.id] !== undefined ? ` · ${g.scores[p.id]}${g.scoreLabel && !word ? " " + g.scoreLabel : ""}` : "";
    el.className = "seat" + (away ? " away" : "") + (passTo === p.id || turn ? " target" : "");
    el.append(avatar(p.emoji, p.color, i));
    const t = document.createElement("span");
    // Slim seats on a phone held upright: the name gives way to the card count, and the rest is in the players panel.
    const tight = !!areas!.slim && r.w < 130 && passTo !== p.id;
    t.textContent = passTo === p.id ? `Give to ${p.name}` : tight ? p.name : `${turn ? "▶ " : ""}${p.name}${word === undefined && (golfGame() || blanksGame()) ? "" : ` · ${areas?.slim && word !== undefined ? `${n} · ${word}` : word ?? n}`}${score}${away ? " · away" : ""}`;
    el.append(t);
    if (tight) { el.classList.add("tight"); el.append(Object.assign(document.createElement("b"), { textContent: String(n) })); }
    el.style.transform = `translate(${r.x + 6}px, ${r.y + 2}px)`;
    el.style.maxWidth = `${r.w - 12}px`;
    // Tapping a seat opens the players panel (scores, bids, Nudge).
    el.onclick = () => { if (Date.now() - seatDragEnded < 400) return; tick(); openPlayers(); };
    el.setAttribute("role", "button");
    // Round a table screen: drag a name onto another seat to change the two round, so the names match where
    // people really sit (kept in this browser). Mirrors TableView.kt.
    if (areas!.ring) seatDrag(el, p.id, r.x + 6, r.y + 2);
    seats.appendChild(el);
  });
  const mine = view.players.find((p) => p.id === me);
  const you = $("youLabel");
  you.innerHTML = "";
  if (mine) {
    const sc = view.game?.scoreLabel === "cards" ? undefined : view.game?.scores[me];
    you.append(avatar(mine.emoji, mine.color, view.players.indexOf(mine)), document.createTextNode(mine.name + (sc !== undefined ? ` · ${sc}${view.game!.scoreLabel ? " " + view.game!.scoreLabel : ""}` : "")));
    you.classList.toggle("turn", view.game?.turn === me);
  }
  const banner = $("banner");
  const seatedHere = view.players.some((p) => p.id === me);
  const myPlace = (view.waiting ?? []).findIndex((p) => p.id === me);
  const nth = (n: number) => `${n}${n === 1 ? "st" : n === 2 ? "nd" : n === 3 ? "rd" : "th"}`;
  banner.textContent = view.paused ? `Paused by ${view.players.find((p) => p.id === "host")?.name ?? "the host"}` : "";
  banner.hidden = !banner.textContent;
  // At the bottom, clear of the seats: whether you're watching, and who is waiting for a seat.
  const w = view.waiting ?? [];
  const watching = screenMode ? "" : !seatedHere && myPlace >= 0 ? `You're watching · ${nth(myPlace + 1)} in line for the next game` : !seatedHere ? "You're watching" : "";
  const wl = $("waitingLine");
  wl.textContent = [watching, w.length ? `Waiting: ${w.map((p) => p.name).join(", ")}` : ""].filter((x) => x).join("  ·  ");
  wl.hidden = !wl.textContent;
}

function drawBlanks(seats: HTMLElement) {
  if (!view?.game || !areas) return;
  const g = view.game;
  const name = (id?: string) => id === me ? "You" : view!.players.find((p) => p.id === id)?.name ?? "Someone";
  const tag = (text: string, r: Rect, cls = "") => {
    const d = document.createElement("div");
    d.className = "seat zone-label" + cls;
    d.textContent = text;
    d.style.transform = `translate(${r.x}px, ${r.y - 19}px)`;
    d.style.maxWidth = `${Math.max(r.w, 60)}px`;
    seats.appendChild(d);
  };
  for (const [id, r] of areas.extra) {
    if (id.startsWith("played:")) {
      const pid = id.slice(7);
      const n = view.zones.find((z) => z.id === id)?.cards.length ?? 0;
      const o = document.createElement("div");
      o.className = "outline zone-outline";
      o.style.transform = `translate(${r.x}px, ${r.y}px)`;
      o.style.width = `${r.w}px`; o.style.height = `${r.h}px`;
      if (n === 0) seats.appendChild(o);
      tag(name(pid), r);
    } else if (id.startsWith("group:")) {
      const k = id.slice(6);
      const who = g.vars[`who:${k}`];
      const won = g.vars.won === k;
      tag(who ? `${won ? "★ " : ""}${name(who)}` : k, r, won ? " target" : "");
    }
  }
}

/**
 * A seat name being dragged on a table screen. Kept here, not on the element: the computers keep playing, and every
 * move redraws the seat names.
 */
let seatDragging: { pid: string; sx: number; sy: number; dx: number; dy: number; moved: boolean } | null = null;
let seatDragEnded = 0;

/** Lets a seat name on a table screen be dragged onto another seat, which changes the two round. */
function seatDrag(el: HTMLElement, pid: string, x0: number, y0: number) {
  el.style.touchAction = "none";
  const d = seatDragging;
  if (d && d.pid === pid && d.moved) { el.style.transform = `translate(${x0 + d.dx}px, ${y0 + d.dy}px)`; el.style.zIndex = "3000"; }
  el.onpointerdown = (e) => { seatDragging = { pid, sx: e.clientX, sy: e.clientY, dx: 0, dy: 0, moved: false }; };
}
addEventListener("pointermove", (m) => {
  const d = seatDragging;
  if (!d) return;
  d.dx = m.clientX - d.sx; d.dy = m.clientY - d.sy;
  if (!d.moved && Math.hypot(d.dx, d.dy) < 8) return;
  d.moved = true;
  draw();
});
addEventListener("pointerup", (u) => {
  const d = seatDragging;
  seatDragging = null;
  if (!d || !d.moved) return;
  seatDragEnded = Date.now(); // the click that follows isn't a tap
  const box = $("seats").getBoundingClientRect();
  const px = u.clientX - box.left, py = u.clientY - box.top;
  const target = [...(areas?.seats ?? [])].find(([id, r]) => id !== d.pid && px >= r.x && px <= r.x + r.w && py >= r.y && py <= r.y + r.h)?.[0];
  if (target && view) { prefs.places = swapPlaces(othersOf(view, me), prefs.places, d.pid, target); tick(); }
  draw();
});
addEventListener("pointercancel", () => { if (seatDragging) { seatDragging = null; draw(); } });

function avatar(emoji: string, color: number, fallback: number): HTMLElement {
  const a = document.createElement("span");
  a.className = "avatar";
  a.textContent = emoji;
  a.style.background = avatarColor(color, fallback);
  return a;
}

// ---------------------------------------------------------------- actions
/** [asIs]: a game's own option, sent as the game wrote it (5-Star Rummy adds a card to a meld in your hand by a move there). */
function act(a: Action, asIs = false) {
  if (!conn.act(asIs ? a : inHand(a))) toast("Not connected right now.");
}

/** Moving one of your own cards within your hand is sent as a reorder, which every game allows (a move is refused mid-game). */
function inHand(a: Action): Action {
  if (a.type !== "move" || a.to !== handId(me) || a.index === undefined || a.cards?.length !== 1) return a;
  const ids = view?.zones.find((z) => z.id === a.to)?.cards.map((c) => c.id);
  const id = a.cards[0];
  if (!ids || !ids.includes(id) || ids.some((x) => x === undefined)) return a;
  const order = (ids as number[]).filter((x) => x !== id);
  order.splice(Math.max(0, Math.min(a.index, order.length)), 0, id);
  return { type: "reorder", by: a.by, zone: a.to, order };
}

/** Cards in [keys] (all in one zone) by id when visible, otherwise by position. */
function ref(keys: string[]): { cards: number[] } | { from: string; at: number[] } {
  const picked = slots.filter((s) => keys.includes(s.key));
  if (picked.every((s) => s.card.id !== undefined)) return { cards: picked.map((s) => s.card.id!) };
  return { from: picked[0].zone, at: picked.map((s) => s.index).sort((a, b) => a - b) };
}

function selectedIn(zone: string) { return slots.filter((s) => s.zone === zone && selected.has(s.key)).map((s) => s.key); }

function button(label: string, onClick: () => void, primary = false) {
  const b = document.createElement("button");
  b.textContent = label;
  if (primary) b.className = "primary";
  b.onclick = () => { tick(); onClick(); };
  return b;
}

/** Whether a game option belongs with the selection: card-less ones with nothing selected, card ones when it holds only their cards. */
function matches(o: Option, sel: number[]) {
  const cards = o.cards ?? [];
  return cards.length === 0 ? sel.length === 0 : sel.length > 0 && sel.every((id) => cards.includes(id));
}

function drawBar() {
  const bar = $("bar");
  bar.innerHTML = "";
  if (!view) return;
  if (view.game) {
    const sel = [...selected].filter((k) => k.startsWith("c")).map((k) => Number(k.slice(1)));
    const shown = view.game.options.filter((x) => matches(x, sel));
    const isBet = (o: Option) => o.action.type === "choose" && o.action.choice === "bet";
    const tap = (o: Option) => {
      if (o.enabled === false) { toast(o.reason ?? "Not now.", "nope"); return; }
      // A selection option is a move of whatever is selected.
      act(o.selection && o.action.type === "move" ? { ...o.action, cards: sel } : o.action, true); selected.clear(); draw();
    };
    // Bets are poker chips in one row.
    const bets = shown.filter(isBet);
    if (bets.length) {
      const row = document.createElement("div"); row.className = "chips";
      for (const o of bets) {
        const c = document.createElement("button");
        const amount = o.action.type === "choose" ? o.action.value ?? "" : "";
        c.className = `chip v${amount}` + (o.primary ? " suggested" : "") + (o.enabled === false ? " off" : "");
        c.textContent = amount;
        c.setAttribute("aria-label", o.label);
        c.onclick = () => { c.classList.remove("bounce"); void c.offsetWidth; c.classList.add("bounce"); tap(o); };
        row.appendChild(c);
      }
      bar.appendChild(row);
    }
    // Bids (Spades: Nil to 13) are small round buttons that wrap, so all fourteen fit without scrolling.
    // Old Maid's "pick" (which of a hand's hidden cards to draw) uses the same chips.
    const isBid = (o: Option) => o.action.type === "choose" && (o.action.choice === "bid" || o.action.choice === "pick");
    const bids = shown.filter(isBid);
    if (bids.length) {
      const row = document.createElement("div"); row.className = "chips bids";
      for (const o of bids) {
        const off = o.enabled === false;
        const c = button(o.label, () => tap(o), !!o.primary && !off);
        c.classList.add("bid");
        if (off) { c.classList.add("off"); c.setAttribute("aria-disabled", "true"); }
        const pick = o.action.type === "choose" && o.action.choice === "pick";
        c.setAttribute("aria-label", pick ? `Draw card ${o.label}` : o.label === "Nil" ? "Bid nil" : `Bid ${o.label}`);
        row.appendChild(c);
      }
      bar.appendChild(row);
    }
    const isRaise = (o: Option) => o.action.type === "choose" && o.action.choice === "raise";
    for (const o of shown.filter((x) => !isBet(x) && !isBid(x) && !isRaise(x))) {
      const off = o.enabled === false;
      const b = button(o.label, () => tap(o), !!o.primary && !off);
      if (off) { b.classList.add("off"); b.setAttribute("aria-disabled", "true"); }
      bar.appendChild(b);
    }
    // Poker raises: the sizes on offer as small round buttons after "Raise to", and All in.
    const raises = shown.filter(isRaise);
    if (raises.length) {
      const row = document.createElement("div"); row.className = "chips bids raises";
      const word = document.createElement("span"); word.className = "word";
      word.textContent = raises[0].label.startsWith("Bet") ? "Bet" : "Raise to";
      row.appendChild(word);
      for (const o of raises) {
        const allIn = o.label.startsWith("All in");
        const c = button(allIn ? "All in" : (o.action.type === "choose" ? o.action.value ?? "" : ""), () => tap(o), !!o.primary);
        c.classList.add("bid");
        if (allIn) c.classList.add("wide");
        c.setAttribute("aria-label", o.label);
        row.appendChild(c);
      }
      bar.appendChild(row);
    }
    if (selected.size) bar.append(button("Clear", () => { selected.clear(); draw(); }));
    else if ((view.zones.find((z) => z.id === handId(me))?.cards.length ?? 0) > 1 && view.game.id !== "blackjack" && view.game.id !== "holdem") {
      bar.append(more([
        ["Sort by suit", () => act({ type: "sort", by: me, zone: handId(me), mode: "suit" })],
        ["Sort by rank", () => act({ type: "sort", by: me, zone: handId(me), mode: "rank" })],
      ], "Sort"));
    }
    if (!bar.childElementCount && !(solitaire() && !view.game.over)) {
      const w = document.createElement("span"); w.className = "waiting"; w.textContent = view.game.over ? "Waiting for the host to start the next game." : "Waiting…";
      bar.appendChild(w);
    }
    return;
  }
  const hand = selectedIn(handId(me));
  const table = areas?.grid ? slots.filter((s) => tableZone(s.zone) && selected.has(s.key)).map((s) => s.key) : selectedIn(TABLE);
  const clear = () => { selected.clear(); draw(); };
  if (hand.length) {
    bar.append(
      button("Play", () => { act({ type: "move", by: me, ...ref(hand), to: TABLE }); clear(); }, true),
      button("Face down", () => { act({ type: "move", by: me, ...ref(hand), to: TABLE, up: false }); clear(); }),
      button("Discard", () => { act({ type: "move", by: me, ...ref(hand), to: DISCARD }); clear(); }),
    );
    if (hand.length === 1) {
      const s = slots.find((x) => x.key === hand[0])!;
      const n = slots.filter((x) => x.zone === handId(me)).length;
      const left = button("◀", () => act({ type: "move", by: me, ...ref(hand), to: handId(me), index: s.index - 1 }));
      left.setAttribute("aria-label", "Move left");
      left.disabled = s.index === 0;
      const right = button("▶", () => act({ type: "move", by: me, ...ref(hand), to: handId(me), index: s.index + 1 }));
      right.setAttribute("aria-label", "Move right");
      right.disabled = s.index >= n - 1;
      bar.append(left, right);
    }
    bar.append(button("Clear", clear));
  } else if (table.length) {
    bar.append(
      button("Take", () => { act({ type: "move", by: me, ...ref(table), to: handId(me) }); clear(); }, true),
      button("Flip", () => { act({ type: "flip", by: me, ...ref(table) }); clear(); }),
      button("Discard", () => { act({ type: "move", by: me, ...ref(table), to: DISCARD }); clear(); }),
      button("Clear", clear),
    );
  } else {
    bar.append(
      button("Deal", openDeal, true),
      button("Draw", () => act({ type: "draw", by: me, from: DECK, to: handId(me) })),
      button("Shuffle", () => { act({ type: "shuffle", by: me, zone: DECK }); toast("Shuffled the deck"); }),
    );
  }
}

function openDeal() {
  if (!view) return;
  const deck = view.zones.find((z) => z.id === DECK)?.cards.length ?? 0;
  const players = view.players.length;
  const box = $("dealCounts");
  box.innerHTML = "";
  for (const k of [1, 2, 3, 5, 7, 8, 10, 13]) {
    const b = button(String(k), () => {
      act({ type: "deal", by: me, from: DECK, to: view!.players.map((p) => handId(p.id)), count: k });
      ($("dealDialog") as HTMLDialogElement).close();
    });
    b.disabled = k * players > deck;
    box.appendChild(b);
  }
  $("dealInfo").textContent = `${players} ${players === 1 ? "player" : "players"}, ${deck} cards in the deck. Cards each:`;
  ($("dealDialog") as HTMLDialogElement).showModal();
}

// ---------------------------------------------------------------- pointer: tap to select, drag to play or reorder
const DRAG_START = 8;
let press: { key: string; x0: number; y0: number; slot: Slot; dx: number; dy: number; moved: boolean; id: number; run: Slot[] } | null = null;

/** A solitaire: the game lists, in its vars, the cards that can be picked up and where a tap sends one. */
function solitaire() { return view?.game?.vars.layout === "solitaire" || pyramid(); }
/** A pairs solitaire (pairs@1): "pairs" in its vars lists, for each free card, the free cards it comes off with. */
function pyramid() { return view?.game?.vars.layout === "pyramid"; }
function partnersOf(id: number): Set<number> {
  const e = (view?.game?.vars.pairs ?? "").split(",").find((kv) => kv.startsWith(`${id}:`));
  return new Set(e ? e.slice(e.indexOf(":") + 1).split("|").map(Number) : []);
}
function soloIds(name: string) { return new Set((view?.game?.vars[name] ?? "").split(",").filter(Boolean).map((x) => Number(x.split(":")[0]))); }
/** The cards that move when [s] is picked up in a solitaire: it and those on top of it in a column. */
function runOf(s: Slot): Slot[] {
  const columns = (view?.game?.vars.columns ?? "").split(",");
  if (!columns.includes(s.zone)) return [s];
  return slots.filter((x) => x.zone === s.zone && x.index >= s.index).sort((a, b) => a.index - b.index);
}
function stockTap() {
  const a = view?.game?.vars.stock;
  if (a) { tick(); act(JSON.parse(a) as Action); }
}

function draggable(s: Slot) {
  if (solitaire()) return s.card.id !== undefined && soloIds("lift").has(s.card.id);
  const z = view?.zones.find((x) => x.id === s.zone);
  if (!z) return false;
  if (s.zone === handId(me) || s.zone === TABLE) return true;
  // Palace: your own table cards (the face-down ones are played blind, by place).
  if (palaceGame() && (s.zone === `up:${me}` || s.zone === `down:${me}`)) return true;
  // Free play: any pile's cards, and those in your own area.
  if (areas?.grid && tableZone(s.zone)) return true;
  // Say What?: anyone may tap an answer that's been turned over, to read it out (the judge then picks it).
  if (blanksGame() && s.zone.startsWith("group:")) return true;
  // Golf: your grid cards take taps (a press starts there); dropped anywhere, they go back.
  if (golfGame() && s.zone === `grid:${me}`) return true;
  // A card the game lets you play from elsewhere (Bridge: the declarer plays dummy's cards).
  if (s.card.id !== undefined && view?.game?.options.some((o) => o.cards?.includes(s.card.id!))) return true;
  // Kings in the Corner: a side pile moves whole, by its bottom card.
  if (view?.game?.vars.layout === "corners") return SIDES.includes(s.zone) && s.index === 0;
  return (s.zone === DECK || s.zone === DISCARD) && s.index === z.cards.length - 1;
}
const SIDES = ["north", "east", "south", "west"];

/** A five-second hold on the deck (not in Play solo): see askTable. */
let deckHold = 0;
const stopDeckHold = () => { clearTimeout(deckHold); deckHold = 0; };
$("cards").addEventListener("pointerdown", (e) => {
  const el = (e.target as HTMLElement).closest(".card") as HTMLElement | null;
  if (!el) return;
  const s = slots.find((x) => x.key === el.dataset.key);
  if (s?.zone === DECK && !solo) {
    const x0 = e.clientX, y0 = e.clientY;
    stopDeckHold();
    deckHold = window.setTimeout(() => { deckHold = 0; tick(); askTable(); }, 5000);
    const moved = (m: PointerEvent) => { if (Math.hypot(m.clientX - x0, m.clientY - y0) > 16) { stopDeckHold(); removeEventListener("pointermove", moved); } };
    addEventListener("pointermove", moved);
    addEventListener("pointerup", () => { stopDeckHold(); removeEventListener("pointermove", moved); }, { once: true });
  }
  if (s && solitaire() && !draggable(s)) { if (s.zone === DECK) stockTap(); return; }
  if (!s || !draggable(s)) return;
  const box = $("table").getBoundingClientRect();
  press = { key: s.key, x0: e.clientX, y0: e.clientY, slot: s, dx: e.clientX - box.left - s.x, dy: e.clientY - box.top - s.y, moved: false, id: e.pointerId, run: solitaire() ? runOf(s) : view?.game?.vars.layout === "corners" && s.zone !== handId(me) ? slots.filter((x) => x.zone === s.zone).sort((a, b) => a.index - b.index) : [s] };
  el.setPointerCapture(e.pointerId);
});

$("cards").addEventListener("pointermove", (e) => {
  if (!press || e.pointerId !== press.id) return;
  if (!press.moved && Math.hypot(e.clientX - press.x0, e.clientY - press.y0) < DRAG_START) return;
  press.moved = true;
  dragKey = press.key;
  const box = $("table").getBoundingClientRect();
  const x = e.clientX - box.left - press.dx, y = e.clientY - box.top - press.dy;
  press.run.forEach((r, i) => renderer.drag(r.key, x, y + (r.y - press!.slot.y), r.w, i));
  if (solitaire()) return;
  const w = press.slot.w;
  lightMeld(meldDrop(press.slot, x + w / 2, y + w * 0.7)?.index);
  const next = seatAt(press.slot, x + w / 2, y + w * 0.7);
  if (next !== passTo) { passTo = next; if (next) tick(); drawLabels(); }
});

/** The other player whose seat a card from [s] would be given to if dropped with its center at (cx, cy). */
function seatAt(s: Slot, cx: number, cy: number): string | undefined {
  if (!areas || blanksGame() || (s.zone !== handId(me) && s.zone !== TABLE && !(areas.grid && tableZone(s.zone)))) return undefined;
  const m = areas.cardW * 0.18;
  for (const [pid, r] of areas.seats) if (pid !== me && near(cx, cy, r, m)) return pid;
  return undefined;
}

function endPress(e: PointerEvent, cancelled: boolean) {
  if (!press || e.pointerId !== press.id) return;
  const p = press;
  press = null;
  dragKey = undefined;
  passTo = undefined;
  lightMeld();
  if (cancelled) { draw(); return; }
  if (!p.moved) { tap(p.slot); return; }
  const box = $("table").getBoundingClientRect();
  const w = p.slot.w, h = w * 1.4;
  const cx = e.clientX - box.left - p.dx + w / 2, cy = e.clientY - box.top - p.dy + h / 2;
  const a = dropAction(p.slot, cx, cy);
  if (a) {
    if (meldDrop(p.slot, cx, cy)) selected.clear(); // they went along with the card
    tick(); act(a);
  }
  draw();
}
$("cards").addEventListener("pointerup", (e) => endPress(e, false));
// A solitaire's empty stock: a tap turns the waste back over (Klondike).
$("table").addEventListener("click", (e) => {
  if (!solitaire() || !areas || (e.target as HTMLElement).closest(".card")) return;
  const box = $("table").getBoundingClientRect();
  if (near(e.clientX - box.left, e.clientY - box.top, areas.deck, 0)) stockTap();
});
$("cards").addEventListener("pointercancel", (e) => endPress(e, true));

function near(x: number, y: number, r: Rect, m: number) { return x > r.x - m && x < r.x + r.w + m && y > r.y - m && y < r.y + r.h + m; }

function dropAction(s: Slot, cx: number, cy: number): Action | null {
  if (!areas) return null;
  if (pyramid()) {
    // Onto a partner: the one nearest the card's center among those it overlaps.
    const id = s.card.id;
    if (id === undefined) return null;
    const ps = partnersOf(id);
    const hit = slots.filter((x) => x.card.id !== undefined && ps.has(x.card.id) && near(cx, cy, { x: x.x, y: x.y, w: x.w, h: x.w * 1.4 }, x.w * 0.15))
      .sort((a, b) => Math.hypot(a.x + a.w / 2 - cx, a.y + a.w * 0.7 - cy) - Math.hypot(b.x + b.w / 2 - cx, b.y + b.w * 0.7 - cy))[0];
    if (!hit) return null;
    selected.clear();
    return { type: "move", by: me, cards: [id, hit.card.id!], to: "out" };
  }
  if (solitaire()) {
    // The pile under the card's center, or failing that the nearest one it overlaps.
    const m = areas.cardW * 0.3;
    const hits = [...areas.extra].filter(([id, r]) => id !== s.zone && near(cx, cy, r, m));
    if (!hits.length) return null;
    const centre = (r: Rect) => Math.hypot(r.x + r.w / 2 - cx, Math.min(Math.max(cy, r.y), r.y + r.h) - cy);
    const to = hits.sort((a, b) => centre(a[1]) - centre(b[1]))[0][0];
    return { type: "move", by: me, cards: runOf(s).map((x) => x.card.id!), to };
  }
  if (golfGame()) return golfDrop(s, cx, cy);
  if (blanksGame()) return blanksDrop(s, cx, cy);
  if (palaceGame()) { const a = palaceDrop(s, cx, cy); if (a !== undefined) return a; }
  if (areas.grid) return freeDrop(s, cx, cy);
  const meld = meldDrop(s, cx, cy);
  if (meld) return meld;
  const hand = handId(me);
  const m = areas.cardW * 0.35;
  // A pack's zones first (not another player's private one), then another player's seat.
  const ex = [...areas.extra].find(([id, r]) => near(cx, cy, r, m * 0.5) && !(id.includes(":") && !id.endsWith(":" + me) && view?.zones.find((z) => z.id === id)?.visibility === "owner"));
  const give = ex ? undefined : seatAt(s, cx, cy);
  if (give) return { type: "move", by: me, ...ref([s.key]), to: handId(give), up: false };
  let to: string;
  if (ex) to = ex[0];
  else if (near(cx, cy, areas.discard, m)) to = DISCARD;
  else if (cy > areas.hand.y + areas.handW * 0.25) to = hand;
  else if (near(cx, cy, areas.deck, m)) to = DECK;
  else to = TABLE;
  const others = slots.filter((x) => x.zone === to && x.key !== s.key);
  const row = to === hand || to === TABLE || (!!ex && view?.zones.find((z) => z.id === to)?.layout !== "stack");
  const index = row ? others.filter((x) => x.x + x.w / 2 < cx).length : undefined;
  if (to === s.zone && (index === undefined || index === s.index)) return null;
  if (s.zone === DECK && s.card.id === undefined) return to === DECK ? null : { type: "draw", by: me, from: DECK, to };
  return { type: "move", by: me, ...ref([s.key]), to, index };
}

/**
 * Games with melds (Ladder Rummy): a card from your hand dropped anywhere on a meld is added to it, wherever in a run
 * it belongs; dropped on the open table it lays your goal down. The cards selected with it go along. Undefined when
 * the drop is meant for something else (the hand, the discard pile, a game without melds). Mirrors meldDrop in TableView.kt.
 */
function meldDrop(s: Slot, cx: number, cy: number): Extract<Action, { type: "move" }> | undefined {
  const g = view?.game;
  if (!g || !areas || s.zone !== handId(me) || s.card.id === undefined || blanksGame()) return undefined;
  const adds = g.options.filter((o) => o.selection && o.action.type === "move" && o.action.to === TABLE);
  const sizes = (g.vars.groups ?? "").split(",").map(Number).filter((n) => n > 0);
  // Melds that stay in your hand (5-Star Rummy): cards selected together and dropped on the open table become one.
  const makes = g.options.some((o) => o.selection && o.action.type === "move" && o.action.to === handId(me)) && selected.has(s.key) && selected.size > 1;
  if (!sizes.length && !adds.length && !makes) return undefined;
  if (cy > areas.hand.y + areas.handW * 0.25 || near(cx, cy, areas.discard, 0)) return undefined;
  const cards = selected.has(s.key) ? slots.filter((x) => x.zone === s.zone && selected.has(x.key)).map((x) => x.card.id!) : [s.card.id];
  const fits = (i: number) => adds.some((o) => o.action.type === "move" && o.action.index === i && cards.every((id) => o.cards?.includes(id)));
  const index = makes ? undefined : meldAt(meldBoxes(sizes), cx, cy, areas.cardW * 0.5, fits);
  if (index === undefined && (near(cx, cy, areas.discard, areas.cardW * 0.35) || near(cx, cy, areas.deck, areas.cardW * 0.35) || seatAt(s, cx, cy))) return undefined;
  return { type: "move", by: me, cards, to: TABLE, ...(index === undefined ? {} : { index }) };
}

/** While a card is held over a meld, that meld lights up. */
function lightMeld(index?: number) {
  const sizes = (view?.game?.vars.groups ?? "").split(",").map(Number);
  const start = index === undefined ? 0 : sizes.slice(0, index).reduce((a, b) => a + b, 0);
  for (const x of slots) if (x.zone === TABLE) renderer.element(x.key)?.classList.toggle("target", index !== undefined && x.index >= start && x.index < start + sizes[index]);
}

/**
 * Say What?: an answer from your hand dropped in the middle is played (after any you played already); one of your
 * played answers dropped back on your hand is taken back. Anything else goes back where it was.
 */
function blanksDrop(s: Slot, cx: number, cy: number): Action | null {
  if (!areas || s.card.id === undefined) return null;
  const inHand = near(cx, cy, areas.hand, areas.cardW * 0.2);
  const mid = areas.extra.get("drop");
  if (s.zone === handId(me) && mid && !inHand && near(cx, cy, mid, 0)) return { type: "move", by: me, cards: [s.card.id], to: `played:${me}` };
  if (s.zone === `played:${me}` && inHand) return { type: "move", by: me, cards: [s.card.id], to: handId(me) };
  return null;
}

/** Whether a free-play place is taken by a pile other than [except]. */
function cellTaken(c: number, r: number, except?: string): boolean {
  return !!view?.zones.some((z) => z.id !== except && onGrid(z) && cellOf(z)?.[0] === c && cellOf(z)?.[1] === r);
}

/**
 * Free play: a card dropped with its center at (cx, cy) goes onto another player's seat (given face down), your hand,
 * a pile or a row of your area (in place, for a row or a column), the place for a new row, or an empty place on the
 * grid, where it starts a pile. Mirrors freeDrop() in TableView.kt.
 */
function freeDrop(s: Slot, cx: number, cy: number): Action | null {
  if (!areas?.grid || !view) return null;
  const hand = handId(me);
  const card = ref([s.key]);
  const give = seatAt(s, cx, cy);
  if (give) return { type: "move", by: me, ...card, to: handId(give), up: false };
  if (cy > areas.hand.y + areas.handW * 0.25) {
    const others = slots.filter((x) => x.zone === hand && x.key !== s.key);
    const index = others.filter((x) => x.x + x.w / 2 < cx).length;
    if (s.zone === hand && index === s.index) return null;
    if (s.zone === DECK && s.card.id === undefined) return { type: "draw", by: me, from: DECK, to: hand };
    return { type: "move", by: me, ...card, to: hand, index };
  }
  const inside = (r: Rect, m = 0) => near(cx, cy, r, m);
  let to: string | undefined, index: number | undefined;
  if (areas.newRow && inside(areas.newRow.r)) to = areas.newRow.id;
  else {
    const hit = [...areas.extra].find(([id, r]) => inside(r, areas!.cardW * 0.15) && (areaOf(id)?.[0] ?? me) === me);
    if (hit) {
      to = hit[0];
      const z = view.zones.find((q) => q.id === to)!;
      const others = slots.filter((x) => x.zone === to && x.key !== s.key);
      const look = lookOf(z);
      index = look === "row" ? others.filter((x) => x.x + x.w / 2 < cx).length : look === "column" ? others.filter((x) => x.y + x.w * 0.7 < cy).length : undefined;
      if (to === s.zone && (index === undefined || index === s.index)) return null;
    } else {
      const cell = cellAt(areas.grid, cx, cy);
      if (!cell || cellTaken(cell[0], cell[1])) return null;
      to = spotId(cell[0], cell[1]);
    }
  }
  if (s.zone === DECK && s.card.id === undefined && index === undefined) return { type: "draw", by: me, from: DECK, to };
  return { type: "move", by: me, ...card, to, index };
}

/** Free play: where pile [zone], whose first card's center was dragged to (cx, cy), goes. Mirrors pileDrop() in TableView.kt. */
function pileDrop(zone: string, cx: number, cy: number): Action | null {
  if (!areas?.grid) return null;
  if (cy > areas.hand.y + areas.handW * 0.25) return { type: "pile", by: me, zone, to: handId(me) };
  if (areas.newRow && near(cx, cy, areas.newRow.r, 0)) return { type: "pile", by: me, zone, to: areas.newRow.id };
  const hit = [...areas.extra].find(([id, r]) => id !== zone && near(cx, cy, r, 0) && (areaOf(id)?.[0] ?? me) === me);
  if (hit) return { type: "pile", by: me, zone, to: hit[0] };
  const cell = cellAt(areas.grid, cx, cy);
  if (!cell || cellTaken(cell[0], cell[1])) return null;
  return { type: "pile", by: me, zone, to: spotId(cell[0], cell[1]) };
}

/** Free play's extras: the place for a new row of your area, the strip, and each pile's handle (in #chips). */
function drawFree(layer: HTMLElement) {
  if (!view || !areas) return;
  const place = (el: HTMLElement, r: Rect) => { el.style.transform = `translate(${r.x}px, ${r.y}px)`; el.style.width = `${r.w}px`; el.style.height = `${r.h}px`; };
  if (areas.newRow) {
    const o = document.createElement("div");
    o.className = "newRow";
    o.textContent = view.zones.some((z) => areaOf(z.id)?.[0] === me) ? "New row" : "Your area: drop cards here";
    place(o, areas.newRow.r);
    layer.append(o);
  }
  if (areas.strip) {
    const st = document.createElement("div");
    st.className = "pileStrip";
    st.setAttribute("aria-label", "More piles, beyond this screen. Drag sideways to see them.");
    place(st, areas.strip);
    st.onpointerdown = (e) => {
      const x0 = e.clientX, s0 = stripScroll;
      st.setPointerCapture(e.pointerId);
      st.onpointermove = (m) => { stripScroll = Math.max(0, Math.min(s0 - (m.clientX - x0), areas?.stripMax ?? 0)); draw(); };
      st.onpointerup = st.onpointercancel = () => { st.onpointermove = null; };
    };
    layer.append(st);
  }
  drawChips();
}

/** A pile being moved whole by its handle: which, and how far. */
let pileMove: { zone: string; dx: number; dy: number; moved: boolean } | null = null;

function drawChips() {
  const layer = $("chips");
  layer.innerHTML = "";
  if (!view || !areas?.chips) return;
  for (const [zid, r] of areas.chips) {
    const z = view.zones.find((q) => q.id === zid);
    if (!z) continue;
    const b = document.createElement("button");
    b.className = "pileChip";
    const name = zid === DECK ? "Deck" : zid === DISCARD ? "Discard pile" : areaOf(zid) ? "Your area row" : "Pile";
    b.setAttribute("aria-label", `${name}, ${z.cards.length} cards. Opens the pile menu`);
    b.innerHTML = `<span class="grip" aria-hidden="true">⠿</span>`;
    b.append(String(z.cards.length));
    const mv = pileMove?.zone === zid && pileMove.moved ? pileMove : null;
    b.style.transform = `translate(${r.x + (mv?.dx ?? 0)}px, ${r.y + (mv?.dy ?? 0)}px)`;
    b.style.width = `${r.w}px`; b.style.height = `${r.h}px`;
    if (mv) b.classList.add("moving");
    b.onpointerdown = (e) => {
      e.preventDefault();
      const x0 = e.clientX, y0 = e.clientY;
      b.setPointerCapture(e.pointerId);
      pileMove = { zone: zid, dx: 0, dy: 0, moved: false };
      const pile = slots.filter((s) => s.zone === zid).sort((a, b2) => a.index - b2.index);
      b.onpointermove = (m) => {
        if (!pileMove) return;
        pileMove.dx = m.clientX - x0; pileMove.dy = m.clientY - y0;
        if (!pileMove.moved && Math.hypot(pileMove.dx, pileMove.dy) < DRAG_START) return;
        pileMove.moved = true;
        pile.forEach((s, i) => renderer.drag(s.key, s.x + pileMove!.dx, s.y + pileMove!.dy, s.w, i));
        b.classList.add("moving");
        b.style.transform = `translate(${r.x + pileMove.dx}px, ${r.y + pileMove.dy}px)`;
      };
      b.onpointerup = b.onpointercancel = (u) => {
        b.onpointermove = null; b.onpointerup = null; b.onpointercancel = null;
        const pm = pileMove;
        pileMove = null;
        if (!pm) return;
        if (!pm.moved) { if (u.type === "pointerup") openPileMenu(zid, b); return; }
        const from = areas?.extra.get(zid);
        const a = from && u.type === "pointerup" ? pileDrop(zid, from.x + Math.min(from.w, areas!.cardW) / 2 + pm.dx, from.y + Math.min(from.h, areas!.cardW * 1.4) / 2 + pm.dy) : null;
        if (a) { tick(); act(a); }
        draw();
      };
    };
    layer.append(b);
  }
}

/** The pile menu, under its handle: the pile's look, how new cards land, turning it over, shuffling, taking it. */
function openPileMenu(zid: string, anchor: HTMLElement) {
  const z = view?.zones.find((q) => q.id === zid);
  const m = $("pileMenu");
  if (!z) return;
  tick();
  m.innerHTML = "";
  const item = (label: string, on: boolean | null, run: () => void) => {
    const b = document.createElement("button");
    b.setAttribute("role", on === null ? "menuitem" : "menuitemradio");
    if (on !== null) b.setAttribute("aria-checked", String(on));
    b.innerHTML = `<span class="tick" aria-hidden="true">${on ? "✓" : ""}</span>`;
    b.append(label);
    b.onclick = () => { tick(); m.hidden = true; run(); };
    m.append(b);
  };
  const look = lookOf(z);
  const looks: [string, string][] = areaOf(zid) ? [["row", "Row"], ["stack", "Stack"]] : [["stack", "Stack"], ["row", "Row"], ["column", "Column"]];
  for (const [k, label] of looks) item(label, look === k, () => { if (look !== k) act({ type: "pile", by: me, zone: zid, look: k }); });
  m.append(document.createElement("hr"));
  const up = landsUp(z);
  item("New cards face up", up, () => { if (!up) act({ type: "pile", by: me, zone: zid, up: true }); });
  item("New cards face down", !up, () => { if (up) act({ type: "pile", by: me, zone: zid, up: false }); });
  m.append(document.createElement("hr"));
  if (z.cards.length) item("Turn the pile over", null, () => act({ type: "pile", by: me, zone: zid, turn: true }));
  if (z.cards.length > 1) item("Shuffle", null, () => act({ type: "shuffle", by: me, zone: zid }));
  if (z.cards.length) item("Take into your hand", null, () => act({ type: "pile", by: me, zone: zid, to: handId(me) }));
  m.hidden = false;
  // Under the handle, kept on the table.
  const box = $("table").getBoundingClientRect(), a = anchor.getBoundingClientRect();
  const mw = m.offsetWidth, mh = m.offsetHeight;
  const x = Math.max(8, Math.min(a.left - box.left + a.width / 2 - mw / 2, box.width - mw - 8));
  const below = a.bottom - box.top + 6;
  const y = below + mh > box.height - 8 ? Math.max(8, a.top - box.top - mh - 6) : below;
  m.style.left = `${x}px`; m.style.top = `${y}px`;
  (m.querySelector("button") as HTMLElement | null)?.focus();
}
addEventListener("pointerdown", (e) => {
  const m = $("pileMenu");
  if (!m.hidden && !m.contains(e.target as Node) && !(e.target as HTMLElement).closest?.(".pileChip")) m.hidden = true;
}, true);
addEventListener("keydown", (e) => { if (e.key === "Escape") $("pileMenu").hidden = true; });

const golfGame = () => view?.game?.vars.layout === "golf";
const palaceGame = () => view?.game?.vars.layout === "palace";
const sevensGame = () => view?.game?.vars.layout === "sevens";
const blanksGame = () => view?.game?.vars.layout === "blanks";

/**
 * Palace: onto your face-up cards (before play) swaps with the nearest one; onto the pile plays the card with the others
 * selected beside it (the same rank, played together), or a face-down card by its place. undefined: as any other game.
 * Mirrors palaceDrop in TableView.kt.
 */
function palaceDrop(s: Slot, cx: number, cy: number): Action | null | undefined {
  if (!areas) return null;
  const up = `up:${me}`;
  const r = areas.extra.get(up);
  if (s.zone === handId(me) && r && near(cx, cy, r, areas.cardW * 0.2)) {
    const dist = (x: Slot) => Math.hypot(x.x + x.w / 2 - cx, x.y + (x.w * tokens.layout.cardAspect) / 2 - cy);
    const t = slots.filter((x) => x.zone === up).sort((a, b) => dist(a) - dist(b))[0];
    return t ? { type: "move", by: me, ...ref([s.key]), to: up, index: t.index } : null;
  }
  if (!near(cx, cy, areas.discard, areas.cardW * 0.5)) return undefined;
  if (s.zone === view?.game?.vars.blind) return { type: "move", by: me, from: s.zone, at: [s.index], to: DISCARD };
  const keys = selected.has(s.key) ? selectedIn(s.zone) : [s.key];
  selected.clear();
  return { type: "move", by: me, ...ref(keys), to: DISCARD };
}

/** Golf: your card onto one of your grid cards swaps it in, onto the discard pile throws it away; a pile's top card onto your grid or your card's place takes it. */
function golfDrop(s: Slot, cx: number, cy: number): Action | null {
  if (!areas) return null;
  const grid = `grid:${me}`;
  const g = areas.extra.get(grid);
  const overGrid = !!g && near(cx, cy, g, areas.handW * 0.3);
  if (s.zone === handId(me)) {
    if (overGrid) {
      const dist = (x: Slot) => Math.hypot(x.x + x.w / 2 - cx, x.y + (x.w * tokens.layout.cardAspect) / 2 - cy);
      const t = slots.filter((x) => x.zone === grid).sort((a, b) => dist(a) - dist(b))[0];
      return t ? { type: "move", by: me, ...ref([s.key]), to: grid, index: t.index } : null;
    }
    return near(cx, cy, areas.discard, areas.cardW * 0.5) ? { type: "move", by: me, ...ref([s.key]), to: DISCARD } : null;
  }
  if (!overGrid && !near(cx, cy, areas.hand, areas.cardW * 0.5)) return null;
  if (s.zone === DECK) return { type: "draw", by: me, from: DECK, to: handId(me) };
  if (s.zone === DISCARD) return { type: "move", by: me, ...ref([s.key]), to: handId(me) };
  return null;
}

function tap(s: Slot) {
  tick();
  if (pyramid()) {
    // Pairs: a card worth the sum comes off; else the second of a pair; the stock turns; else pick the card.
    const id = s.card.id;
    const auto = (view?.game?.vars.auto ?? "").split(",").some((kv) => kv.split(":")[0] === String(id));
    const selKey = [...selected][0];
    const sel = selKey && selKey !== s.key ? slots.find((x) => x.key === selKey)?.card.id : undefined;
    if (id !== undefined && auto) { selected.clear(); act({ type: "move", by: me, cards: [id], to: "out" }); }
    else if (id !== undefined && sel !== undefined && partnersOf(sel).has(id)) { selected.clear(); act({ type: "move", by: me, cards: [sel, id], to: "out" }); }
    else if (s.zone === DECK) { selected.clear(); stockTap(); }
    else if (selected.has(s.key)) { selected.clear(); draw(); }
    else { selected.clear(); selected.add(s.key); draw(); }
    return;
  }
  if (solitaire()) {
    // A tap sends a card where the game says it goes: home if it can, else the best column.
    const auto = new Map((view?.game?.vars.auto ?? "").split(",").filter(Boolean).map((kv) => { const i = kv.indexOf(":"); return [Number(kv.slice(0, i)), kv.slice(i + 1)] as [number, string]; }));
    const to = s.card.id !== undefined ? auto.get(s.card.id) : undefined;
    if (to) act({ type: "move", by: me, cards: runOf(s).map((x) => x.card.id!), to });
    else renderer.element(s.key)?.animate([{ translate: "0 0" }, { translate: "-5px 0" }, { translate: "5px 0" }, { translate: "0 0" }], { duration: 220 });
    return;
  }
  if (golfGame()) {
    // Golf: tapping your own card swaps in the card you hold, or (holding none) turns it over.
    if (s.zone === `grid:${me}`) {
      const held = view?.zones.find((z) => z.id === handId(me))?.cards[0];
      if (held?.id !== undefined) act({ type: "move", by: me, cards: [held.id], to: s.zone, index: s.index });
      else act({ type: "flip", by: me, ...ref([s.key]) });
      return;
    }
    if (s.zone !== DECK && s.zone !== DISCARD) return;
  }
  // Palace: your face-down table cards are played blind, by place; the pile and the deck don't take taps.
  if (palaceGame()) {
    if (s.zone === view?.game?.vars.blind && s.zone === `down:${me}`) { act({ type: "move", by: me, from: s.zone, at: [s.index], to: DISCARD }); return; }
    if (s.zone === DECK || s.zone === DISCARD || s.zone === `down:${me}`) return;
  }
  if (s.zone === DECK) { act({ type: "draw", by: me, from: DECK, to: handId(me) }); return; }
  if (s.zone === DISCARD) { act({ type: "move", by: me, ...ref([s.key]), to: handId(me) }); return; }
  // Say What?: a tap on an answer turned over picks out its whole group (tap again to let go).
  if (blanksGame() && s.zone.startsWith("group:")) {
    const keys = slots.filter((x) => x.zone === s.zone).map((x) => x.key);
    const on = selected.has(s.key);
    selected.clear();
    if (!on) keys.forEach((k) => selected.add(k));
    draw();
    return;
  }
  // Selection stays in one zone.
  for (const k of [...selected]) if (slots.find((x) => x.key === k)?.zone !== s.zone) selected.delete(k);
  if (selected.has(s.key)) selected.delete(s.key); else selected.add(s.key);
  draw();
}

// ---------------------------------------------------------------- sounds for what just happened
function effects(prev: PlayerView, v: PlayerView) {
  // Sounds follow the setting; pop-ups and confetti always show.
  const play = (n: SoundName, volume?: number) => { if (prefs.sound) playSound(n, volume); };
  const t = v.last?.type;
  // Free play's Undo: everyone is told who took back what.
  if (v.seq !== prev.seq && t === "undo" && v.last) toast(undoText(v, v.last));
  if (v.seq !== prev.seq) {
    for (const q of cuesFor(t, v.last?.count ?? 0, tokens.motion.dealStaggerMs, v.last?.by, v.last?.from, v.last?.to, me)) {
      const cue = q;
      if (cue.delay === 0) play(cue.sound, cue.volume); else setTimeout(() => play(cue.sound, cue.volume), cue.delay);
    }
  }
  const g = v.game, pg = prev.game;
  if (g && g.turn === me && pg?.turn !== me && !g.over && v.players.length > 1) {
    // After the move's own sound: a click, or the doorbell, as chosen in settings.
    const alert = prefs.turnAlert;
    if (alert === "click") setTimeout(() => play("turn", 0.6), 260);
    if (alert === "doorbell") setTimeout(() => play("doorbell", 0.8), 260);
    if (alert !== "none") try { navigator.vibrate?.([40, 80, 60]); } catch { /* not supported */ }
  }
  if (g?.over && !pg?.over) {
    const names = v.players.filter((p) => g.winners.includes(p.id)).map((p) => p.name);
    const seated = v.players.some((p) => p.id === me);
    if (g.winners.includes(me)) { play("jingle"); confetti(); toast(solitaire() ? "Solved!" : "You won!", "win"); }
    else if (names.length) { if (seated) play("womp", 0.7); toast(`${names.join(" and ")} won this one`); }
    else if (solitaire()) { if (seated) play("womp", 0.7); toast(g.status, "nope"); }
  }
  if (g?.id === "blackjack" && g.vars.phase === "done" && pg?.vars.phase !== "done") {
    // Your own hand: a jingle and confetti for a win, a womp for a loss, chips for a push.
    const out = (me && g.badges?.[me]) || "";
    if (out.includes("+")) { play("jingle"); confetti(); } else if (out.includes("−")) play("womp", 0.7); else play("chips");
    toast(g.status, "chips");
  }
}
document.addEventListener("pointerdown", unlockAudio, { capture: true });

// ---------------------------------------------------------------- confetti
/** A burst of confetti in the theme's colors from both bottom corners. Skipped with reduced motion. */
function confetti() {
  if (matchMedia("(prefers-reduced-motion: reduce)").matches) return;
  const c = document.createElement("canvas");
  c.className = "confetti";
  const dpr = devicePixelRatio || 1, w = innerWidth, h = innerHeight;
  c.width = w * dpr; c.height = h * dpr;
  document.body.appendChild(c);
  const ctx = c.getContext("2d")!;
  ctx.scale(dpr, dpr);
  const css = getComputedStyle(document.documentElement);
  const colors = ["--primary", "--secondary", "--tertiary", "--primary-container", "--tertiary-container"]
    .map((n) => css.getPropertyValue(n).trim()).filter(Boolean).concat(["#FFD54F", "#E53935"]);
  const u = Math.min(w, h) / 100, g = h / 100 * 0.055;
  const bits = Array.from({ length: 140 }, (_, i) => {
    const left = i % 2 === 0;
    const a = ((left ? -60 : -120) + (Math.random() * 36 - 18)) * Math.PI / 180;
    const sp = (1.6 + Math.random() * 1.3) * h / 100;
    return { x: left ? 0 : w, y: h * 0.92, vx: Math.cos(a) * sp, vy: Math.sin(a) * sp, turn: Math.random() * 6.3,
      spin: (Math.random() * 14 - 7) * Math.PI / 180, flip: Math.random() * 6, fs: 0.1 + Math.random() * 0.2,
      w: u * (1.4 + Math.random()), h: u * (2.2 + Math.random() * 1.6), color: colors[Math.floor(Math.random() * colors.length)],
      round: Math.random() < 0.2 };
  });
  let last = 0;
  const step = (t: number) => {
    const dt = last ? Math.min(3, Math.max(0.2, (t - last) / 16.67)) : 1;
    last = t;
    ctx.clearRect(0, 0, w, h);
    for (let i = bits.length - 1; i >= 0; i--) {
      const b = bits[i];
      b.vy = Math.min(b.vy + g * dt, h / 100 * 0.7); b.vx *= 0.985;
      b.x += b.vx * dt + Math.sin(b.flip) * 0.6; b.y += b.vy * dt; b.turn += b.spin * dt; b.flip += b.fs * dt;
      if (b.y > h + 40) { bits.splice(i, 1); continue; }
      ctx.save(); ctx.translate(b.x, b.y); ctx.rotate(b.turn); ctx.fillStyle = b.color;
      if (b.round) { ctx.beginPath(); ctx.arc(0, 0, b.w * 0.8, 0, 7); ctx.fill(); }
      else { const sq = Math.max(0.15, Math.abs(Math.cos(b.flip))); ctx.fillRect(-b.w / 2, -b.h * sq / 2, b.w, b.h * sq); }
      ctx.restore();
    }
    if (bits.length) requestAnimationFrame(step); else c.remove();
  };
  requestAnimationFrame(step);
}

// ---------------------------------------------------------------- feedback
let toastTimer = 0;
type PopKind = "info" | "nope" | "hint" | "win" | "chips";
const glyphs: Record<PopKind, string> = { info: "♣", nope: "×", hint: "★", win: "♥", chips: "♦" };

/** A badge in a morphing, turning scalloped shape (CSS clip-path keyframes made by [shapes]). */
function badge(glyph: string, kind: PopKind) {
  const b = document.createElement("span");
  b.className = `badge ${kind}`;
  b.textContent = glyph;
  return b;
}

/** Pop-ups that spring up with a morphing badge; "not allowed" ones shake. Tap to dismiss. */
function toast(msg: string, kind: PopKind = "info") {
  const t = $("toast");
  t.innerHTML = "";
  t.className = `pop ${kind}`;
  t.append(badge(glyphs[kind], kind), Object.assign(document.createElement("span"), { textContent: msg }));
  void t.offsetWidth;
  t.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = window.setTimeout(() => t.classList.remove("show"), msg.length > 60 ? 4200 : 2600);
}
$("toast").onclick = () => $("toast").classList.remove("show");

/** Less common moves, one tap away in a little menu, so the dock stays one row. */
function more(items: [string, () => void][], label = "More") {
  const wrap = document.createElement("span"); wrap.className = "more";
  const b = button(label, () => menu.classList.toggle("open"));
  b.classList.add("quiet");
  const menu = document.createElement("div"); menu.className = "menu";
  for (const [text, run] of items) menu.append(button(text, () => { menu.classList.remove("open"); run(); }));
  wrap.append(menu, b);
  return wrap;
}

/** Scalloped "cookie" shapes as CSS polygons, and keyframes that morph between two of them while turning. */
(function shapes() {
  const wavy = (lobes: number, depth: number, turn = 0, n = 96) => "polygon(" + Array.from({ length: n }, (_, i) => {
    const a = (i / n) * Math.PI * 2 + turn;
    const r = 0.5 - depth / 2 + (depth / 2) * Math.cos(lobes * (a - turn));
    return `${(50 + Math.cos(a) * r * 100).toFixed(2)}% ${(50 + Math.sin(a) * r * 100).toFixed(2)}%`;
  }).join(",") + ")";
  const css = (Object.entries({ info: [6, 0.1, 2, 0.02], nope: [10, 0.22, 7, 0.3], hint: [5, 0.26, 8, 0.12], win: [12, 0.14, 16, 0.22], chips: [12, 0.08, 7, 0.14] }) as [string, number[]][])
    .map(([k, [l1, d1, l2, d2]]) => `@keyframes m-${k}{0%{clip-path:${wavy(l1, d1, 0)}}50%{clip-path:${wavy(l2, d2, 1.2)}}100%{clip-path:${wavy(l1, d1, Math.PI * 2 / l1)}}}`).join("");
  const st = document.createElement("style"); st.textContent = css + `:root{--cookie12:${wavy(16, 0.05, 0)}}`; document.head.appendChild(st);
})();

/** A light tap: vibrate where supported; on iPhone, toggling a switch input gives a haptic tick. */
function tick() {
  if (navigator.vibrate) { try { navigator.vibrate(8); } catch { /* */ } return; }
  $<HTMLLabelElement>("hapticLabel").click();
}

function setStatus(s: ConnState) {
  const pill = $("status");
  pill.className = `pill ${s}`;
  pill.textContent = ({
    connecting: "Connecting…",
    connected: "Connected",
    offline: "Offline, retrying…",
    replaced: "Open in another tab. Tap to use it here",
    removed: "Removed by the host. Tap to rejoin",
    closed: "The host closed the table. Tap to join again",
    outdated: "This table runs a different version",
    solo: "Games",
  } as Record<ConnState, string>)[s];
}
$("status").onclick = () => {
  const c = $("status").classList;
  if (c.contains("replaced") || c.contains("removed") || c.contains("closed")) conn.takeBack();
  if (c.contains("solo")) conn.menu?.();
};

// ---------------------------------------------------------------- settings and name
function openSettings() {
  $<HTMLInputElement>("nameInput").value = prefs.name;
  const colors = $("colors");
  colors.innerHTML = "";
  tokens.avatarColors.forEach((c, i) => {
    if (i === 0) return;
    const b = document.createElement("button");
    b.type = "button";
    b.className = "swatch";
    b.style.background = c;
    b.setAttribute("aria-label", `Color ${i}`);
    b.setAttribute("aria-pressed", String(prefs.color === i));
    b.onclick = () => { prefs.color = i; openSettings(); };
    colors.appendChild(b);
  });
  const emoji = $("emojis");
  emoji.innerHTML = "";
  for (const e of tokens.avatarEmoji) {
    const b = document.createElement("button");
    b.type = "button";
    b.className = "emoji";
    b.textContent = e;
    b.setAttribute("aria-pressed", String(prefs.emoji === e));
    b.onclick = () => { prefs.emoji = e; openSettings(); };
    emoji.appendChild(b);
  }
  $<HTMLInputElement>("fourColor").checked = prefs.fourColor;
  $<HTMLInputElement>("largeBox").checked = prefs.large;
  $<HTMLInputElement>("tableBox").checked = screenMode;
  $("tableLabel").hidden = !!solo;
  $<HTMLInputElement>("lensBox").checked = prefs.lens;
  $<HTMLInputElement>("hintsBox").checked = prefs.hints;
  $<HTMLInputElement>("soundBox").checked = prefs.sound;
  const alerts = $("turnAlert");
  alerts.innerHTML = "";
  for (const [key, label] of [["click", "Click"], ["doorbell", "Doorbell"], ["buzz", "Buzz only"], ["none", "Nothing"]]) {
    const b = button(label, () => {
      prefs.turnAlert = key;
      // Let them hear it.
      if (prefs.sound && key === "click") playSound("turn", 0.6);
      if (prefs.sound && key === "doorbell") playSound("doorbell", 0.8);
      if (key !== "none") try { navigator.vibrate?.([40, 80, 60]); } catch { /* not supported */ }
      openSettings();
    });
    b.className = "choice";
    b.setAttribute("aria-pressed", String(prefs.turnAlert === key));
    alerts.appendChild(b);
  }
  $("androidApp").hidden = !/Android/i.test(navigator.userAgent);
  const themes = $("themes");
  themes.innerHTML = "";
  // Swatches: each theme's felt with a little card back; the chosen one turns into a scalloped cookie.
  for (const t of tokens.themes) {
    const b = button("", () => { prefs.theme = t.id; applyTheme(); openSettings(); draw(); });
    b.className = "themeSwatch";
    b.style.background = t.table.base;
    b.style.setProperty("--back", t.card.back);
    b.style.setProperty("--pattern", t.card.backPattern);
    b.setAttribute("aria-label", `${t.name} theme`);
    b.setAttribute("aria-pressed", String(t.id === prefs.theme));
    themes.appendChild(b);
  }
  $("themeName").textContent = `Theme · ${themeById(prefs.theme).name}`;
  const d = $("settings") as HTMLDialogElement;
  if (!d.open) d.showModal();
}
$("settingsBtn").onclick = openSettings;

// ---------------------------------------------------------------- players panel
/** When this browser last nudged each player (ten seconds between nudges, as the host allows). */
const nudgedAt = new Map<string, number>();
const NUDGE_GAP = 10_000;
let playersTimer = 0;

/**
 * Everyone at the table in a panel from the right: whose turn it is, score, bid or other word from the game, cards
 * held, connected or not; Nudge for whoever's turn it is. Mirrors PlayersPanel.kt in the app.
 */
function openPlayers() {
  let d = document.getElementById("playersDialog") as HTMLDialogElement | null;
  if (!d) {
    d = document.createElement("dialog");
    d.id = "playersDialog"; d.className = "side";
    d.addEventListener("click", (e) => { if (e.target === d) d!.close(); }); // a tap on the backdrop
    d.addEventListener("close", () => clearInterval(playersTimer));
    document.body.append(d);
  }
  renderPlayers();
  if (!d.open) d.showModal();
  clearInterval(playersTimer);
  // Only while a Nudge counts down: redrawing every second would swallow taps on the counters and the score pad.
  playersTimer = window.setInterval(() => { if (d!.open && [...nudgedAt.values()].some((t) => Date.now() - t < NUDGE_GAP + 1000)) renderPlayers(); }, 1000);
}

function renderPlayers() {
  const d = document.getElementById("playersDialog") as HTMLDialogElement | null;
  if (!d || !view) return;
  d.innerHTML = "";
  const head = document.createElement("div"); head.className = "row";
  const h = document.createElement("h2"); h.textContent = "Players";
  const close = document.createElement("button"); close.type = "button"; close.className = "quiet"; close.textContent = "Close";
  close.onclick = () => d.close();
  head.append(h, close);
  d.append(head);
  if (view.game) { const p = document.createElement("p"); p.className = "small game"; p.textContent = view.game.name; d.append(p); }
  fillPlayers(d);
}

/**
 * Everyone at the table, one row each (turn, score, bid or other word, cards held, connected), with Nudge for
 * whoever's turn it is: in the drawer and in the side panel that stays open on big screens. Mirrors PlayersList.
 */
function fillPlayers(box: HTMLElement) {
  if (!view) return;
  const g = view.game;
  // Free play: a counter in each row and the score pad below, for anyone seated to change.
  const pad = !g && view.players.some((p) => p.id === me);
  const online = view.online ? new Set(view.online) : null;
  view.players.forEach((p, i) => {
    const bot = p.id.startsWith("cpu-");
    const here = bot || p.id === me || online === null || online.has(p.id);
    const turn = !!g && !g.over && g.turn === p.id;
    const n = view!.zones.find((z) => z.id === handId(p.id))?.cards.length ?? 0;
    const score = g && g.scoreLabel !== "cards" && g.scores[p.id] !== undefined ? `${g.scores[p.id]}${g.scoreLabel ? " " + g.scoreLabel : ""}` : undefined;
    const details = [turn ? (p.id === me ? "your turn" : "their turn") : undefined, g?.badges?.[p.id], score, golfGame() ? undefined : `${n} ${n === 1 ? "card" : "cards"}`,
      bot ? "computer" : !here ? "away" : undefined].filter((x) => x).join(" · ");
    const row = document.createElement("div"); row.className = "player" + (turn ? " turn" : "");
    const av = avatar(p.emoji, p.color, i); av.classList.add("big"); av.classList.toggle("away", !here);
    const text = document.createElement("div"); text.className = "who";
    const name = document.createElement("strong"); name.textContent = p.name + (p.id === me ? " (you)" : "");
    const sub = document.createElement("span"); sub.className = "small"; sub.textContent = details;
    text.append(name, sub);
    row.append(av, text);
    if (pad) row.append(counterControl(p));
    // Nudge: a person (not a computer) whose turn it is, not you; the solo page has nobody to nudge.
    if (turn && p.id !== me && !bot && conn.nudge && view!.players.some((x) => x.id === me)) {
      const wait = Math.ceil((NUDGE_GAP - (Date.now() - (nudgedAt.get(p.id) ?? 0))) / 1000);
      const b = document.createElement("button"); b.type = "button"; b.className = "tonal";
      b.textContent = wait > 0 ? `${wait}s` : "Nudge"; b.disabled = wait > 0;
      b.onclick = () => { tick(); nudgedAt.set(p.id, Date.now()); conn.nudge!(p.id); toast(`Nudged ${p.name}`); renderPlayers(); renderSide(); };
      row.append(b);
    }
    box.append(row);
  });
  const note = document.createElement("p"); note.className = "small"; note.textContent = "Nudge rings whoever's turn it is, to remind them.";
  if (conn.nudge && view.players.some((x) => x.id === me) && g) box.append(note);
  scoresheet(box);
  if (pad) scorePad(box);
}

// ---------------------------------------------------------------- free play's score pad and counters
const padVars = () => view?.vars ?? {};
const boxes = (p: string): string[] => { const s = padVars()[`sheet:${p}`]; return s ? s.split(",") : []; };
const padRounds = () => Math.max(0, ...(view?.players ?? []).map((p) => boxes(p.id).length));
const padTotal = (p: string) => boxes(p).reduce((a, b) => a + (parseInt(b, 10) || 0), 0);
const PAD_MAX = 999999;

/** What the table is told after an undo: who took back what. Mirrors undoText() in ScorePad.kt. */
function undoText(v: PlayerView, s: Summary): string {
  const who = v.players.find((p) => p.id === s.by)?.name ?? "Someone";
  const n = s.count, cards = n === 1 ? "a card" : `${n} cards`;
  const what: Record<string, string> = {
    move: n > 0 ? `moving ${cards}` : "the last move", draw: n > 0 ? `moving ${cards}` : "the last move", deal: "the deal",
    flip: n > 0 ? `turning ${cards}` : "the flip", shuffle: "the shuffle", gather: "collecting the cards", sort: "sorting a hand",
    reorder: "sorting a hand", pile: "the change to a pile", turnover: "the change to a pile", score: "a score", counter: "a counter",
  };
  return `${who} undid ${what[s.undid ?? ""] ?? "the last move"}`;
}

/** A player's counter in their row of the players list: minus, the number, plus. Mirrors CounterControl. */
function counterControl(p: Player): HTMLElement {
  const box = document.createElement("div"); box.className = "counter";
  const v = padVars()[`count:${p.id}`];
  const minus = button("−", () => act({ type: "counter", by: me, player: p.id, add: -1 }));
  const plus = button("+", () => act({ type: "counter", by: me, player: p.id, add: 1 }));
  minus.className = plus.className = "tonal round";
  minus.setAttribute("aria-label", `Take one from ${p.name}`); plus.setAttribute("aria-label", `Add one for ${p.name}`);
  const n = document.createElement("span"); n.className = "count" + (v === undefined ? " none" : ""); n.textContent = v ?? "0";
  box.append(minus, n, plus);
  return box;
}

/** A column per player, a row per round and an empty row for the next; tap a box to write in it. Mirrors ScorePadSheet. */
function scorePad(box: HTMLElement) {
  if (!view) return;
  const players = view.players, rounds = padRounds();
  const head = document.createElement("div"); head.className = "row";
  const h = document.createElement("h3"); h.textContent = "Score pad";
  head.append(h);
  if (rounds > 0) { const c = button("Clear", () => confirmClearPad()); c.className = "quiet"; head.append(c); }
  const t = document.createElement("table"); t.className = "sheet pad";
  const top = t.insertRow();
  top.insertCell().textContent = "Round";
  players.forEach((p, i) => { const c = top.insertCell(); c.append(avatar(p.emoji, p.color, i)); c.title = p.name; });
  for (let r = 0; r <= rounds; r++) {
    const row = t.insertRow();
    row.insertCell().textContent = r === rounds ? "New" : String(r + 1);
    players.forEach((p) => {
      const v = boxes(p.id)[r] ?? "";
      const b = button(v || (r === rounds ? "+" : "–"), () => editScore(p, r));
      b.className = "box" + (v ? "" : " blank");
      b.setAttribute("aria-label", `${p.name}, round ${r + 1}: ${v || "blank"}`);
      row.insertCell().append(b);
    });
  }
  if (rounds > 0) {
    const total = t.insertRow(); total.className = "total";
    total.insertCell().textContent = "Total";
    players.forEach((p) => { total.insertCell().textContent = String(padTotal(p.id)); });
  }
  box.append(head, t);
}

function editScore(p: Player, r: number) {
  let d = document.getElementById("scoreDialog") as HTMLDialogElement | null;
  if (!d) { d = document.createElement("dialog"); d.id = "scoreDialog"; document.body.append(d); }
  d.innerHTML = "";
  const old = boxes(p.id)[r] ?? "";
  const h = document.createElement("h2"); h.textContent = `${p.name}, round ${r + 1}`;
  const form = document.createElement("form");
  const input = document.createElement("input");
  input.type = "text"; input.inputMode = "numeric"; input.pattern = "-?[0-9]*"; input.value = old; input.maxLength = 8;
  input.setAttribute("aria-label", "Score");
  const note = document.createElement("p"); note.className = "small"; note.textContent = "Leave it empty to clear the box. Use a minus sign for points lost.";
  const row = document.createElement("div"); row.className = "row end";
  const save = document.createElement("button"); save.type = "submit"; save.className = "primary"; save.textContent = "Save";
  row.append(button("Cancel", () => d!.close()), save);
  form.append(input, note, row);
  form.onsubmit = (e) => {
    e.preventDefault();
    const txt = input.value.trim();
    const n = txt === "" ? undefined : Number(txt);
    if (n !== undefined && (!Number.isInteger(n) || Math.abs(n) > PAD_MAX)) { input.setCustomValidity("A whole number, please"); input.reportValidity(); return; }
    if (txt !== old) act(n === undefined ? { type: "score", by: me, player: p.id, round: r } : { type: "score", by: me, player: p.id, round: r, value: n });
    d!.close();
  };
  input.oninput = () => input.setCustomValidity("");
  d.append(h, form);
  d.showModal();
  input.focus(); input.select();
}

function confirmClearPad() {
  let d = document.getElementById("clearPadDialog") as HTMLDialogElement | null;
  if (!d) { d = document.createElement("dialog"); d.id = "clearPadDialog"; document.body.append(d); }
  d.innerHTML = "";
  const h = document.createElement("h2"); h.textContent = "Clear the score pad?";
  const p = document.createElement("p"); p.textContent = "Every round goes, for everyone. Undo brings it back.";
  const row = document.createElement("div"); row.className = "row end";
  const yes = button("Clear", () => { act({ type: "score", by: me, clear: true }); d!.close(); }); yes.className = "primary";
  row.append(button("Cancel", () => d!.close()), yes);
  d.append(h, p, row);
  d.showModal();
}

/** A game that keeps a scoresheet (vars "sheet:<player>", one score per round): a row per round, a column per player. */
function scoresheet(box: HTMLElement) {
  const g = view?.game;
  if (!g || !view) return;
  const sheets = view.players.map((p) => (g.vars[`sheet:${p.id}`] ?? "").split(",").filter((x) => x !== ""));
  const rounds = Math.max(0, ...sheets.map((s) => s.length));
  if (!rounds || !view.players.some((p) => g.vars[`sheet:${p.id}`] !== undefined)) return;
  const h = document.createElement("h3"); h.textContent = "Scoresheet";
  const t = document.createElement("table"); t.className = "sheet";
  const head = t.insertRow();
  head.insertCell().textContent = g.vars.layout === "golf" ? "Hole" : "Round";
  view.players.forEach((p, i) => { const c = head.insertCell(); c.append(avatar(p.emoji, p.color, i)); c.title = p.name; });
  for (let r = 0; r < rounds; r++) {
    const row = t.insertRow();
    row.insertCell().textContent = String(r + 1);
    sheets.forEach((s) => { row.insertCell().textContent = s[r] ?? ""; });
  }
  const total = t.insertRow(); total.className = "total";
  total.insertCell().textContent = "Total";
  view.players.forEach((p) => { total.insertCell().textContent = String(g.scores[p.id] ?? ""); });
  box.append(h, t);
}

/** A big screen: the players panel stays open beside the table (the people button hides it). */
const wideScreen = () => innerWidth >= 900 && innerHeight >= 500 && (view?.players.length ?? 0) > 1;
let sideTimer = 0;
function renderSide() {
  const on = wideScreen() && prefs.side;
  const aside = $("sidePlayers");
  const was = document.body.classList.contains("withSide");
  document.body.classList.toggle("withSide", on);
  aside.hidden = !on;
  $("playersBtn").hidden = (view?.players.length ?? 0) < 2;
  $("playersBtn").setAttribute("aria-label", wideScreen() && prefs.side ? "Hide players" : "Players");
  if (!on) { clearInterval(sideTimer); sideTimer = 0; return; }
  aside.innerHTML = "";
  const h = document.createElement("h2"); h.textContent = "Players";
  aside.append(h);
  fillPlayers(aside);
  // Keep a Nudge countdown ticking.
  if (!sideTimer && nudgedAt.size) sideTimer = window.setInterval(() => { if ([...nudgedAt.values()].every((t) => Date.now() - t > NUDGE_GAP)) { clearInterval(sideTimer); sideTimer = 0; } renderSide(); }, 1000);
  if (was !== on) draw();
}
$("playersBtn").append(icon("group"));
$("playersBtn").onclick = () => { tick(); if (wideScreen()) { prefs.side = !prefs.side; renderSide(); draw(); } else openPlayers(); };

// ---------------------------------------------------------------- the table menu, at the end of the toolbar
/** What the menu holds right now: [label, icon, action], with null between groups. */
function menuEntries(): ([string, string, () => void] | null)[] {
  const out: ([string, string, () => void] | null)[] = [];
  if (view && !view.game && view.players.some((p) => p.id === me)) {
    out.push(
      ["Undo", "undo", () => act({ type: "undo", by: me })],
      ["Score pad and counters", "format_list_numbered", openPlayers],
      ["Sort by suit", "sort", () => act({ type: "sort", by: me, zone: handId(me), mode: "suit" })],
      ["Sort by rank", "format_list_numbered", () => act({ type: "sort", by: me, zone: handId(me), mode: "rank" })],
      ["Collect all cards and shuffle", "shuffle", () => { act({ type: "gather", by: me }); act({ type: "shuffle", by: me, zone: DECK }); }],
      null,
    );
  }
  if (conn.menu) out.push(["Games", "playing_cards", () => conn.menu!()]);
  out.push(["Settings", "settings", openSettings]);
  if (view?.game) out.push(["How to play", "help", () => openGuide()]);
  if ((view?.players.length ?? 0) > 1) out.push(["Players", "group", openPlayers]);
  return out;
}
const fab = $("menuFab");
const tableMenu = $("tableMenu");
fab.append(icon("keyboard_arrow_down"));
function closeMenu() { tableMenu.classList.remove("open"); fab.setAttribute("aria-expanded", "false"); }
fab.onclick = (e) => {
  e.stopPropagation();
  // Read this before tick(): on iPhone the haptic is a click on a hidden switch, which reaches the page's
  // close-on-click handler and would make an open menu look closed (and reopen it).
  const wasOpen = tableMenu.classList.contains("open");
  tick();
  if (wasOpen) { closeMenu(); return; }
  tableMenu.innerHTML = "";
  for (const entry of menuEntries()) {
    if (!entry) { tableMenu.append(document.createElement("hr")); continue; }
    const [label, name, run] = entry;
    const b = document.createElement("button");
    b.type = "button"; b.setAttribute("role", "menuitem");
    b.append(icon(name), document.createTextNode(label));
    b.onclick = () => { closeMenu(); run(); };
    tableMenu.append(b);
  }
  tableMenu.classList.add("open");
  fab.setAttribute("aria-expanded", "true");
};
document.addEventListener("click", (e) => {
  const t = e.target as Node;
  if (tableMenu.contains(t) || $("hapticLabel").contains(t)) return; // the iPhone haptic switch isn't a tap outside
  closeMenu();
});
document.addEventListener("keydown", (e) => { if (e.key === "Escape") closeMenu(); });
$("fourColor").onchange = () => { prefs.fourColor = $<HTMLInputElement>("fourColor").checked; renderer.clear(); draw(); };
$("tableBox").onchange = () => setTable($<HTMLInputElement>("tableBox").checked);

/** Makes this browser the table, or gives it a seat again: a fresh page, which says hello the new way. */
function setTable(on: boolean) {
  if (on) store.jcTable = "1"; else delete store.jcTable;
  // Turning it off also drops ?screen from the address, or the page would still be the table.
  const u = new URL(location.href);
  u.searchParams.delete("screen");
  location.replace(u.toString());
}

/** Holding the deck for five seconds: offer to make this device the table, or to take a seat again. */
function askTable() {
  let d = document.getElementById("tableDialog") as HTMLDialogElement | null;
  if (!d) { d = document.createElement("dialog"); d.id = "tableDialog"; document.body.append(d); }
  d.innerHTML = "";
  const h = document.createElement("h2");
  h.textContent = screenMode ? "Take a seat again?" : "Use this device as the table?";
  const p = document.createElement("p");
  p.textContent = screenMode ? "This device shows your hand again and plays."
    : "It gives up its seat and shows everyone round the edge, with the cards in play in the middle. You can change this in Settings.";
  const row = document.createElement("div"); row.className = "row end";
  const no = button("Cancel", () => d!.close());
  const yes = button(screenMode ? "Take a seat" : "Use as the table", () => { d!.close(); setTable(!screenMode); });
  yes.className = "primary";
  row.append(no, yes);
  d.append(h, p, row);
  d.showModal();
}

$("largeBox").onchange = () => { prefs.large = $<HTMLInputElement>("largeBox").checked; renderer.clear(); draw(); };
$("lensBox").onchange = () => { prefs.lens = $<HTMLInputElement>("lensBox").checked; $("lensBtn").hidden = !prefs.lens; };
wireLens();
$("soundBox").onchange = () => { prefs.sound = $<HTMLInputElement>("soundBox").checked; };
$("hintsBox").onchange = () => { prefs.hints = $<HTMLInputElement>("hintsBox").checked; draw(); };
$("guideBtn").onclick = () => { tick(); openGuide(); };
$("guideDone").onclick = () => ($("guideDialog") as HTMLDialogElement).close();
$("settingsDone").onclick = () => {
  const n = $<HTMLInputElement>("nameInput").value.trim().slice(0, 24);
  if (n) prefs.name = n;
  conn.hello(); // the host updates name and emoji from every hello
  ($("settings") as HTMLDialogElement).close();
};
$("dealCancel").onclick = () => ($("dealDialog") as HTMLDialogElement).close();

function askName(then: () => void) {
  const d = $("nameDialog") as HTMLDialogElement;
  const input = $<HTMLInputElement>("firstName");
  input.value = prefs.name;
  $("nameForm").onsubmit = (e) => {
    e.preventDefault();
    const n = input.value.trim().slice(0, 24);
    if (!n) return;
    prefs.name = n;
    d.close();
    then();
  };
  d.showModal();
  input.focus();
}

// Re-lay out whenever the table area changes size (rotation, fonts loading, the action bar changing height).
new ResizeObserver(() => draw()).observe($("table"));
applyTheme();
if (prefs.name || screenMode) conn.start(); else askName(() => conn.start());
