// SPDX-License-Identifier: GPL-3.0-or-later
// Placeholder for the Phase 1 web client.
export const PROTOCOL_VERSION = 1;

const el = document.getElementById("status");
if (el) el.textContent = `Just Cards web client, protocol ${PROTOCOL_VERSION}. Coming in Phase 1.`;
