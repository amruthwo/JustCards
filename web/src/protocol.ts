// SPDX-License-Identifier: GPL-3.0-or-later
// Wire types. These mirror core/.../Protocol.kt, Views.kt and Actions.kt; ProtocolTest.jsonShapeIsStable pins the JSON.
import type { SuitCode } from "./design";

export const PROTOCOL_VERSION = 5;
export const CLOSE_REPLACED = 4000;
export const CLOSE_REMOVED = 4001;
/** The host stopped hosting and forgot the players: don't reconnect until the person asks to. */
export const CLOSE_CLOSED = 4002;

export type Rank = "A" | "2" | "3" | "4" | "5" | "6" | "7" | "8" | "9" | "10" | "J" | "Q" | "K" | "JK" | "C" | "X";
export type ZoneKind = "deck" | "discard" | "hand" | "table";

/** A card as you see it: no id, rank or suit when you aren't allowed to see its face. */
export interface CardView {
  up: boolean; id?: number; rank?: Rank; suit?: SuitCode; red?: boolean; face?: string; back?: string;
  /** A text card (protocol 5): its words, "prompt" or "answer", and how many answers a prompt takes when that isn't its blanks. */
  text?: string; kind?: string; pick?: number;
}
/** [vars] (protocol 4, free play): "cell" ("col,row" on the grid), "look" (stack, row, column), "land" (up, down). */
export interface ZoneView { id: string; kind: ZoneKind; layout: string; visibility: string; owner?: string; cards: CardView[]; vars?: Record<string, string> }
export interface Player { id: string; name: string; emoji: string; color: number }
export interface Summary { type: string; by: string; from?: string; to?: string; cards: number[]; count: number; undid?: string }
export interface PlayerView { seq: number; you?: string; players: Player[]; zones: ZoneView[]; last?: Summary; online?: string[]; paused?: boolean; game?: GameView; waiting?: Player[]; ccw?: boolean; vars?: Record<string, string> }

/** A move the game offers now (core Game.kt Option). Shown grayed with [reason] when not enabled. */
export interface Option { label: string; action: Action; enabled?: boolean; reason?: string; cards?: number[]; primary?: boolean; selection?: boolean }
export interface Hint { text: string; cards?: number[] }
export interface GameView {
  id: string; name: string; turn?: string | null; status: string; scores: Record<string, number>; scoreLabel: string;
  vars: Record<string, string>; over: boolean; winners: string[]; options: Option[]; hint?: Hint | null;
  /** A short word for each seat (a blackjack total and result). */
  badges?: Record<string, string>;
}
export interface GuideSection { title: string; text: string; markdown?: boolean }
/** GET /games on the host. */
export interface GameGuide { id: string; name: string; blurb: string; min: number; max: number; guide: GuideSection[] }
export interface Reason { code: string; message: string }

export type Action =
  | { type: "draw"; by: string; from: string; to: string; count?: number; up?: boolean }
  | { type: "move"; by: string; cards?: number[]; to: string; index?: number; up?: boolean; from?: string; at?: number[] }
  | { type: "flip"; by: string; cards?: number[]; from?: string; at?: number[] }
  | { type: "shuffle"; by: string; zone: string }
  | { type: "sort"; by: string; zone: string; mode: "suit" | "rank"; aceHigh?: boolean }
  | { type: "reorder"; by: string; zone: string; order: number[] }
  | { type: "deal"; by: string; from: string; to: string[]; count: number }
  | { type: "gather"; by: string; into?: string }
  /** Free play: change a whole pile (look, how cards land, turn it over) or move it (to a free "spot:c,r" or onto a zone). */
  | { type: "pile"; by: string; zone: string; look?: string; up?: boolean; turn?: boolean; to?: string }
  | { type: "undo"; by: string }
  | { type: "score"; by: string; player?: string; round?: number; value?: number; clear?: boolean }
  | { type: "counter"; by: string; player?: string; add?: number; clear?: boolean }
  | { type: "choose"; by: string; choice: string; value?: string; target?: string };

export type ClientMessage =
  | { t: "hello"; protocol: number; client: string; name: string; emoji: string; rejoin?: boolean; color?: number; screen?: boolean; app?: string }
  | { t: "act"; id: number; action: Action }
  | { t: "ping"; ts: number }
  /** Remind player `to` that it's their turn (the host checks it's allowed). */
  | { t: "nudge"; to: string };

export type ServerMessage =
  | { t: "welcome"; protocol: number; you: string; view: PlayerView; build?: string }
  | { t: "view"; view: PlayerView }
  | { t: "rejected"; id: number; reason: Reason }
  | { t: "pong"; ts: number }
  /** Player `from` is reminding you that it's your turn. */
  | { t: "nudge"; from: string }
  | { t: "error"; code: string; message: string; hostProtocol: number }
  | { t: "moved"; host: string; port: number };

export const DECK = "deck", DISCARD = "discard", TABLE = "table";
export const handId = (p: string) => `hand:${p}`;
