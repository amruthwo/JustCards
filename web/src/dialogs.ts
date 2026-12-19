// SPDX-License-Identifier: GPL-3.0-or-later
// Dialog fit, as JcDialog.kt on Android: on a short screen (a phone on its side, under 480px tall) a dialog's
// buttons move up beside its title, so the content keeps the height; on taller screens they go back to the bottom.
// Width is CSS (style.css, "Dialogs").

const SHORT = 480;

/** Puts [d]'s last button row beside its title when the screen is short, or back at the bottom when not. */
export function fitDialog(d: HTMLDialogElement) {
  if (d.classList.contains("side")) return;
  const short = innerHeight < SHORT;
  const moved = d.querySelector<HTMLElement>(":scope > .dialogHead > .row.end");
  if (!short) {
    if (moved) d.append(moved);
    return;
  }
  if (moved) return;
  const rows = d.querySelectorAll<HTMLElement>(":scope > .row.end, :scope > form > .row.end");
  const buttons = rows[rows.length - 1];
  if (!buttons) return;
  let head = d.querySelector<HTMLElement>(":scope > .dialogHead");
  const h2 = d.querySelector<HTMLElement>(":scope > h2");
  if (!head && h2) {
    head = document.createElement("div");
    head.className = "dialogHead";
    h2.before(head);
    head.append(h2);
  }
  if (head && buttons.parentElement === d) head.append(buttons);
}

/** Every dialog fits itself when it opens and when the screen turns. */
export function fitDialogs() {
  const show = HTMLDialogElement.prototype.showModal;
  HTMLDialogElement.prototype.showModal = function (this: HTMLDialogElement) { fitDialog(this); show.call(this); };
  addEventListener("resize", () => document.querySelectorAll<HTMLDialogElement>("dialog[open]").forEach(fitDialog));
}
