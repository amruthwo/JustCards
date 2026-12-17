// SPDX-License-Identifier: GPL-3.0-or-later
// The WebSocket to the host, with the reconnect rules measured in Phase 0:
// - only reconnect while the page is visible; on becoming visible, check the socket and replace it if dead;
// - give up on a connection attempt after 3 s (iOS can leave one hanging for over a minute);
// - close code 4000 means this seat was opened in another tab or window: don't fight over it.
import { Action, ClientMessage, CLOSE_REMOVED, CLOSE_CLOSED, CLOSE_REPLACED, PlayerView, PROTOCOL_VERSION, Reason, ServerMessage } from "./protocol";

export type ConnState = "connecting" | "connected" | "offline" | "replaced" | "removed" | "outdated" | "solo" | "closed";

export interface ConnEvents {
  view(v: PlayerView, you: string): void;
  rejected(r: Reason): void;
  state(s: ConnState): void;
  /** Hosting moved to another phone: go there. */
  moved(host: string, port: number): void;
  /** Someone is reminding you that it's your turn. */
  nudged?(from: string): void;
}

export class Connection {
  private ws: WebSocket | null = null;
  private attempt = 0;
  private retryTimer = 0;
  private pingTimer = 0;
  private lastPong = 0;
  private startedAt = 0;
  private nextId = 1;
  private replaced = false;
  private rejoin = false;
  private build = "";
  you = "";

  constructor(private client: string, private who: () => { name: string; emoji: string; color?: number; screen?: boolean }, private on: ConnEvents) {
    document.addEventListener("visibilitychange", () => { if (!document.hidden) this.onVisible(); });
    window.addEventListener("pageshow", (e) => { if ((e as PageTransitionEvent).persisted) this.onVisible(); });
    window.addEventListener("online", () => this.reconnectNow());
  }

  start() { this.connect(); }

  /** Take the seat back after it was opened elsewhere, or sit down again after being removed. */
  takeBack() { this.rejoin = true; this.replaced = false; this.reconnectNow(); }

  /** Re-introduce ourselves (e.g. after a name change). */
  hello() {
    this.send({ t: "hello", protocol: PROTOCOL_VERSION, client: this.client, ...this.who(), ...(this.rejoin ? { rejoin: true } : {}) });
  }

  /** Reminds player [to] that it's their turn. */
  nudge(to: string) { this.send({ t: "nudge", to }); }

  act(action: Action): boolean {
    return this.send({ t: "act", id: this.nextId++, action });
  }

  private send(m: ClientMessage): boolean {
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN) return false;
    this.ws.send(JSON.stringify(m));
    return true;
  }

  private connect() {
    clearTimeout(this.retryTimer);
    if (this.replaced || document.hidden) return;
    const ws = this.ws;
    if (ws && ws.readyState === WebSocket.OPEN) return;
    if (ws && ws.readyState === WebSocket.CONNECTING && Date.now() - this.startedAt < 3000) return;
    if (ws) { this.ws = null; try { ws.close(); } catch { /* already gone */ } }
    this.startedAt = Date.now();
    this.on.state("connecting");
    const proto = location.protocol === "https:" ? "wss://" : "ws://";
    let sock: WebSocket;
    try { sock = new WebSocket(proto + location.host + "/ws"); } catch { this.retry(); return; }
    this.ws = sock;
    setTimeout(() => {
      if (this.ws === sock && sock.readyState === WebSocket.CONNECTING) { this.ws = null; try { sock.close(); } catch { /* */ } this.retry(); }
    }, 3000);
    sock.onopen = () => {
      if (this.ws !== sock) return;
      this.attempt = 0;
      this.lastPong = Date.now();
      this.hello();
      clearInterval(this.pingTimer);
      this.pingTimer = window.setInterval(() => this.ping(), 2000);
    };
    sock.onmessage = (e) => {
      if (this.ws !== sock) return;
      let m: ServerMessage;
      try { m = JSON.parse(e.data); } catch { return; }
      this.lastPong = Date.now();
      switch (m.t) {
        case "welcome":
          // The host app was updated while this page was open: load the new web client.
          if (m.build && this.build && m.build !== this.build) { location.reload(); return; }
          if (m.build) this.build = m.build;
          this.rejoin = false;
          this.you = m.you; this.on.state("connected"); this.on.view(m.view, m.you);
          break;
        case "view": this.on.view(m.view, this.you); break;
        case "rejected": this.on.rejected(m.reason); break;
        case "error":
          if (m.code === "protocol") { this.replaced = true; this.on.state("outdated"); }
          if (m.code === "removed") { this.replaced = true; this.on.state("removed"); }
          break;
        case "pong": break;
        case "nudge": this.on.nudged?.(m.from); break;
        case "moved": this.replaced = true; this.on.moved(m.host, m.port); break;
      }
    };
    sock.onclose = (e) => {
      if (this.ws !== sock) return;
      this.ws = null;
      clearInterval(this.pingTimer);
      if (e.code === CLOSE_REPLACED) { this.replaced = true; this.on.state("replaced"); return; }
      if (e.code === CLOSE_REMOVED) { this.replaced = true; this.on.state("removed"); return; }
      if (e.code === CLOSE_CLOSED) { this.replaced = true; this.on.state("closed"); return; }
      if (this.replaced) return;
      this.on.state("offline");
      this.retry();
    };
    sock.onerror = () => { /* onclose follows */ };
  }

  private retry() {
    clearTimeout(this.retryTimer);
    const delay = Math.min(250 * 2 ** this.attempt++, 3000);
    this.retryTimer = window.setTimeout(() => this.connect(), delay);
  }

  private ping() {
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN || document.hidden) return;
    // A socket that stopped answering (common right after unlocking an iPhone) is replaced.
    if (Date.now() - this.lastPong > 6000) { this.reconnectNow(); return; }
    this.send({ t: "ping", ts: performance.now() });
  }

  private reconnectNow() {
    this.attempt = 0;
    const old = this.ws;
    if (old) { this.ws = null; clearInterval(this.pingTimer); try { old.close(); } catch { /* */ } }
    this.connect();
  }

  private onVisible() {
    if (this.replaced) return;
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN) { this.attempt = 0; this.connect(); return; }
    // The socket may look open but be dead: ping and give it 1.5 s.
    const before = this.lastPong;
    this.send({ t: "ping", ts: performance.now() });
    setTimeout(() => { if (this.lastPong === before && this.ws) this.reconnectNow(); }, 1500);
  }
}

/** A random id for this browser (crypto.randomUUID isn't available over plain HTTP on iPhone). */
export function randomId(): string {
  const b = new Uint8Array(12);
  crypto.getRandomValues(b);
  return Array.from(b, (x) => x.toString(16).padStart(2, "0")).join("");
}
