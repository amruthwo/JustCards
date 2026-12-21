// SPDX-License-Identifier: GPL-3.0-or-later
// Solo play on the website (docs/play): the table runs in this page, with the app's own engine compiled from Kotlin
// to JavaScript (core LocalTable), so there is no host phone and no internet. Stands in for Connection: same calls,
// same events. The table is kept in localStorage after every move, so closing the page loses nothing.
// @ts-ignore: a generated UMD module without type definitions
import * as lib from "../../core/build/dist/js/productionLibrary/JustCards-core.js";
import type { ConnEvents } from "./connection";
import { fitDialog } from "./dialogs";
import { icon } from "./icons";
import type { Action, GameGuide, PlayerView, Reason } from "./protocol";
import { PackTable, SoloPacks } from "./solo-packs";

interface Table extends PackTable {
  games(): string; guides(): string; store(): string; start(id: string, seed: number, seats: number): void; rename(me: string): void;
  view(): string; act(a: string): string | null; botDelay(): number; botStep(): boolean; save(): string; load(s: string): boolean;
  readonly gameId: string;
}
interface SoloGame { id: string; name: string; blurb: string; group: string; others: number; sizes?: string; addOn?: boolean; pack?: string }

/** Games added in House of Cards on this browser (docs/gallery/index.html writes the same key). */
export function addedGames(): Set<string> {
  try { return new Set(JSON.parse(localStorage.getItem("jcAdded") ?? "[]") as string[]); } catch { return new Set(); }
}
// eslint-disable-next-line @typescript-eslint/no-explicit-any
const LocalTable: new (me: string) => Table = (lib as any).io.github.amruthwo.justcards.core.LocalTable;
const KEY = "jcSolo";
type Who = () => { name: string; emoji: string; color?: number };

export class LocalConnection {
  you: string;
  private t: Table;
  private timer = 0;
  private endTimer = 0;
  private wasOver = false;

  constructor(client: string, private who: Who, private on: ConnEvents) {
    this.you = client;
    this.t = new LocalTable(this.me());
    (globalThis as { jcStore?: () => string }).jcStore = () => this.t.store(); // tools/make-store.py reads this
  }

  private me() { const w = this.who(); return JSON.stringify({ id: this.you, name: w.name, emoji: w.emoji, ...(w.color ? { color: w.color } : {}) }); }

  async start() {
    this.on.state("solo");
    // Gallery packs added on this browser first, so a saved game of one can carry on.
    const packs = new SoloPacks(this.t);
    await packs.ready();
    const saved = localStorage.getItem(KEY);
    // Coming from House of Cards' "Play solo" (#games): the list, to find what was just added.
    const asked = location.hash === "#games";
    if (asked) history.replaceState(null, "", location.pathname + location.search);
    const resumed = !!saved && this.t.load(saved);
    if (resumed) { this.t.rename(this.me()); this.emit(); this.bots(); if (asked) this.menu(); } else this.menu(true);
    // Then what the gallery has that isn't kept here yet: the list shows it once it has come in.
    const added = await packs.update((id, why) => this.on.rejected({ code: "pack", message: `${id} couldn't be added: ${why}` }));
    const dlg = document.getElementById("soloGames") as HTMLDialogElement | null;
    if (added && dlg?.open && dlg.dataset.view === "menu") this.menu(!resumed);
  }

  hello() { this.t.rename(this.me()); this.emit(); }
  takeBack() { /* there is no other tab or host to take the seat from */ }

  act(a: Action): boolean {
    const r = this.t.act(JSON.stringify(a));
    if (r) this.on.rejected(JSON.parse(r) as Reason);
    else { this.emit(); this.bots(); }
    return true;
  }

  guides(): GameGuide[] { return JSON.parse(this.t.guides()); }

  /** The game picker: play again, or another game. [first]: nothing is on the table yet. */
  menu(first = false) {
    clearTimeout(this.endTimer);
    // Games after 0.5.0 are listed once added in House of Cards (docs/gallery), which keeps them in jcAdded.
    const games = (JSON.parse(this.t.games()) as SoloGame[]).filter((g) => !g.addOn || addedGames().has(g.id));
    let dlg = document.getElementById("soloGames") as HTMLDialogElement | null;
    if (!dlg) { dlg = document.createElement("dialog"); dlg.id = "soloGames"; document.body.append(dlg); }
    dlg.innerHTML = "";
    dlg.dataset.view = "menu";
    const h = document.createElement("h2");
    h.textContent = first ? "What shall we play?" : "Games";
    // More games and decks: House of Cards, the free store (as Get more in the app's Choose a game).
    const more = document.createElement("a");
    more.className = "getMore";
    more.href = "../gallery/";
    more.append(icon("storefront"), "Get more");
    const head = document.createElement("div");
    head.className = "dialogHead";
    head.append(h, more);
    const intro = document.createElement("p");
    intro.className = "small";
    intro.textContent = "Solitaires, and games against computer players, right here. No internet needed once this page has loaded. To play with friends, one Android phone hosts.";
    const join = document.createElement("a");
    join.className = "joinGame";
    join.href = "../";
    join.textContent = "Join a game on a host's phone instead";
    dlg.append(head, intro, join);
    const current = games.find((g) => g.id === this.t.gameId);
    if (current && !first) dlg.append(this.button(`Play ${current.name} again`, () => this.begin(current.id, current.sizes ? this.seats(current) : 0), "primary"));
    const groups = [...new Set(games.map((g) => g.group))];
    for (const group of groups) {
      const gh = document.createElement("p");
      gh.className = "small groupName";
      gh.textContent = group;
      const list = document.createElement("div");
      list.className = "soloList";
      for (const g of games.filter((x) => x.group === group)) {
        // The game starts at once, with the table size last chosen; the options button beside it changes that.
        const seats = g.sizes ? this.seats(g) : 0;
        const b = this.button(g.name, () => this.begin(g.id, seats));
        const sub = document.createElement("span");
        const others = g.sizes ? seats - 1 : g.others;
        sub.textContent = others ? `${g.blurb} Against ${others} computer ${others === 1 ? "player" : "players"}.` : g.blurb;
        b.append(sub);
        if (!g.sizes) { list.append(b); continue; }
        const opts = document.createElement("button");
        opts.type = "button"; opts.className = "soloOptions";
        opts.setAttribute("aria-label", `Options for ${g.name}`); opts.title = "Options";
        opts.append(icon("tune"));
        opts.onclick = () => this.howMany(g);
        const row = document.createElement("div");
        row.className = "soloRow";
        row.append(b, opts);
        list.append(row);
      }
      dlg.append(gh, list);
    }
    if (!first) { const end = document.createElement("div"); end.className = "row end"; end.append(this.button("Close", () => dlg!.close())); dlg.append(end); }
    dlg.oncancel = (e) => { if (first) e.preventDefault(); };
    if (!dlg.open) dlg.showModal(); else fitDialog(dlg);
  }

  private button(label: string, onclick: () => void, cls = ""): HTMLButtonElement {
    const b = document.createElement("button");
    b.type = "button"; b.className = cls; b.textContent = label; b.onclick = onclick;
    return b;
  }

  /** How many play [g] (remembered per game; the game's usual number with computer players until chosen). */
  private seats(g: SoloGame): number {
    const [lo, hi] = g.sizes!.split("..").map(Number);
    const n = Number(localStorage.getItem(`jcSeats:${g.id}`) || 0) || g.others + 1;
    return Math.min(hi, Math.max(lo, n));
  }

  /** A game's options (the options button in the list): how many play, with computer players; remembered. */
  private howMany(g: SoloGame) {
    const dlg = document.getElementById("soloGames") as HTMLDialogElement;
    const [lo, hi] = g.sizes!.split("..").map(Number);
    const last = this.seats(g);
    dlg.innerHTML = "";
    dlg.dataset.view = "options";
    const h = document.createElement("h2");
    h.textContent = `${g.name} options`;
    const p = document.createElement("p");
    p.className = "small";
    p.textContent = "How many players? You play against the computer for the rest.";
    const list = document.createElement("div");
    list.className = "soloList";
    for (let n = lo; n <= hi; n++) {
      const cpu = n - 1;
      list.append(this.button(`${n} players`, () => { localStorage.setItem(`jcSeats:${g.id}`, String(n)); this.howMany(g); }, n === last ? "primary" : ""));
      const sub = document.createElement("span");
      sub.textContent = `You and ${cpu} computer ${cpu === 1 ? "player" : "players"}`;
      list.lastElementChild!.append(sub);
    }
    const end = document.createElement("div"); end.className = "row end";
    end.append(this.button("Back", () => this.menu()), this.button(`Play with ${last}`, () => this.begin(g.id, last), "primary"));
    dlg.append(h, p, list, end);
    fitDialog(dlg);
  }

  private begin(id: string, seats = 0) {
    (document.getElementById("soloGames") as HTMLDialogElement | null)?.close();
    const seed = new Uint32Array(2);
    crypto.getRandomValues(seed);
    this.t.start(id, seed[0] * 4096 + (seed[1] & 0xfff), seats);
    this.wasOver = false;
    this.emit();
    this.bots();
  }

  private emit() {
    localStorage.setItem(KEY, this.t.save());
    const v = JSON.parse(this.t.view()) as PlayerView;
    this.on.view(v, this.you);
    // When a game ends, offer the next one after the win or lose moment.
    const over = !!v.game?.over;
    if (over && !this.wasOver) { clearTimeout(this.endTimer); this.endTimer = window.setTimeout(() => this.menu(), 2800); }
    this.wasOver = over;
  }

  /** Computer players move one at a time, each after the pause the engine asks for. */
  private bots() {
    clearTimeout(this.timer);
    const d = this.t.botDelay();
    if (d < 0) return;
    this.timer = window.setTimeout(() => { if (this.t.botStep()) this.emit(); this.bots(); }, d);
  }
}
