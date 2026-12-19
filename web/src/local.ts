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

interface Table {
  games(): string; guides(): string; store(): string; start(id: string, seed: number, seats: number): void; rename(me: string): void;
  view(): string; act(a: string): string | null; botDelay(): number; botStep(): boolean; save(): string; load(s: string): boolean;
  readonly gameId: string;
}
interface SoloGame { id: string; name: string; blurb: string; group: string; others: number; sizes?: string }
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

  start() {
    this.on.state("solo");
    const saved = localStorage.getItem(KEY);
    if (saved && this.t.load(saved)) { this.t.rename(this.me()); this.emit(); this.bots(); } else this.menu(true);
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
    const games = JSON.parse(this.t.games()) as SoloGame[];
    let dlg = document.getElementById("soloGames") as HTMLDialogElement | null;
    if (!dlg) { dlg = document.createElement("dialog"); dlg.id = "soloGames"; document.body.append(dlg); }
    dlg.innerHTML = "";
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
    if (current && !first) dlg.append(this.button(`Play ${current.name} again`, () => this.begin(current.id, current.sizes ? Number(localStorage.getItem(`jcSeats:${current.id}`) || 0) : 0), "primary"));
    const groups = [...new Set(games.map((g) => g.group))];
    for (const group of groups) {
      const gh = document.createElement("p");
      gh.className = "small groupName";
      gh.textContent = group;
      const list = document.createElement("div");
      list.className = "soloList";
      for (const g of games.filter((x) => x.group === group)) {
        const b = this.button(g.name, () => g.sizes ? this.howMany(g) : this.begin(g.id));
        const sub = document.createElement("span");
        sub.textContent = g.others ? `${g.blurb} Against ${g.others} computer ${g.others === 1 ? "player" : "players"}.` : g.blurb;
        b.append(sub);
        list.append(b);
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

  /** A game with a choice of table sizes: how many play, with computer players (the last choice is remembered). */
  private howMany(g: SoloGame) {
    const dlg = document.getElementById("soloGames") as HTMLDialogElement;
    const [lo, hi] = g.sizes!.split("..").map(Number);
    const last = Number(localStorage.getItem(`jcSeats:${g.id}`) || 0) || lo;
    dlg.innerHTML = "";
    const h = document.createElement("h2");
    h.textContent = g.name;
    const p = document.createElement("p");
    p.className = "small";
    p.textContent = "How many players? You play against the computer for the rest.";
    const list = document.createElement("div");
    list.className = "soloList";
    for (let n = lo; n <= hi; n++) {
      const cpu = n - 1;
      list.append(this.button(`${n} players`, () => { localStorage.setItem(`jcSeats:${g.id}`, String(n)); this.begin(g.id, n); }, n === last ? "primary" : ""));
      const sub = document.createElement("span");
      sub.textContent = `You and ${cpu} computer ${cpu === 1 ? "player" : "players"}`;
      list.lastElementChild!.append(sub);
    }
    const end = document.createElement("div"); end.className = "row end"; end.append(this.button("Back", () => this.menu()));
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
