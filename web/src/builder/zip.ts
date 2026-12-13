// SPDX-License-Identifier: GPL-3.0-or-later
// A small ZIP reader and writer for .jcdx packs, using the browser's own deflate (CompressionStream "deflate-raw").
// Only what packs allow: stored and deflated entries, no encryption, no ZIP64. Mirrors core PackZip.kt.

export interface ZipEntry { name: string; data: Uint8Array; stored: boolean }

const CRC = (() => {
  const t = new Uint32Array(256);
  for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; t[n] = c >>> 0; }
  return t;
})();
export function crc32(b: Uint8Array): number {
  let c = 0xffffffff;
  for (let i = 0; i < b.length; i++) c = CRC[(c ^ b[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

async function pipe(data: Uint8Array, stream: CompressionStream | DecompressionStream, limit = Infinity): Promise<Uint8Array> {
  const reader = new Blob([data as BlobPart]).stream().pipeThrough(stream).getReader();
  const parts: Uint8Array[] = [];
  let n = 0;
  for (;;) {
    const { value, done } = await reader.read();
    if (done) break;
    n += value.length;
    if (n > limit) { await reader.cancel(); throw new Error("too big"); }
    parts.push(value);
  }
  const out = new Uint8Array(n);
  let o = 0;
  for (const p of parts) { out.set(p, o); o += p.length; }
  return out;
}

const enc = new TextEncoder();

/** Writes a ZIP: entries in the order given, a fixed date so the same pack gives the same bytes. */
export async function writeZip(entries: ZipEntry[]): Promise<Uint8Array> {
  const chunks: Uint8Array[] = [];
  const central: Uint8Array[] = [];
  let offset = 0;
  const DATE = (0 << 9) | (1 << 5) | 1, TIME = 0; // 1980-01-01 00:00
  for (const e of entries) {
    const name = enc.encode(e.name);
    const body = e.stored ? e.data : await pipe(e.data, new CompressionStream("deflate-raw"));
    const crc = crc32(e.data);
    const local = new DataView(new ArrayBuffer(30));
    local.setUint32(0, 0x04034b50, true); local.setUint16(4, 20, true); local.setUint16(6, 0x0800, true); // UTF-8 names
    local.setUint16(8, e.stored ? 0 : 8, true); local.setUint16(10, TIME, true); local.setUint16(12, DATE, true);
    local.setUint32(14, crc, true); local.setUint32(18, body.length, true); local.setUint32(22, e.data.length, true);
    local.setUint16(26, name.length, true); local.setUint16(28, 0, true);
    const cd = new DataView(new ArrayBuffer(46));
    cd.setUint32(0, 0x02014b50, true); cd.setUint16(4, 20, true); cd.setUint16(6, 20, true); cd.setUint16(8, 0x0800, true);
    cd.setUint16(10, e.stored ? 0 : 8, true); cd.setUint16(12, TIME, true); cd.setUint16(14, DATE, true);
    cd.setUint32(16, crc, true); cd.setUint32(20, body.length, true); cd.setUint32(24, e.data.length, true);
    cd.setUint16(28, name.length, true); cd.setUint32(42, offset, true);
    chunks.push(new Uint8Array(local.buffer), name, body);
    central.push(new Uint8Array(cd.buffer), name);
    offset += 30 + name.length + body.length;
  }
  const cdSize = central.reduce((a, c) => a + c.length, 0);
  const end = new DataView(new ArrayBuffer(22));
  end.setUint32(0, 0x06054b50, true); end.setUint16(8, entries.length, true); end.setUint16(10, entries.length, true);
  end.setUint32(12, cdSize, true); end.setUint32(16, offset, true);
  const all = [...chunks, ...central, new Uint8Array(end.buffer)];
  const out = new Uint8Array(all.reduce((a, c) => a + c.length, 0));
  let o = 0;
  for (const c of all) { out.set(c, o); o += c.length; }
  return out;
}

/** Reads a ZIP from its central directory. Throws with a reason on anything a pack may not use. */
export async function readZip(buf: Uint8Array, maxUnpacked = 25 * 1024 * 1024): Promise<ZipEntry[]> {
  const v = new DataView(buf.buffer, buf.byteOffset, buf.byteLength);
  let e = buf.length - 22;
  while (e >= 0 && v.getUint32(e, true) !== 0x06054b50) e--;
  if (e < 0) throw new Error("This file isn't a pack, or it is damaged.");
  const count = v.getUint16(e + 10, true);
  let p = v.getUint32(e + 16, true);
  const out: ZipEntry[] = [];
  let total = 0;
  const dec = new TextDecoder();
  for (let i = 0; i < count; i++) {
    if (v.getUint32(p, true) !== 0x02014b50) throw new Error("This file isn't a pack, or it is damaged.");
    const flags = v.getUint16(p + 8, true), method = v.getUint16(p + 10, true);
    const csize = v.getUint32(p + 20, true), size = v.getUint32(p + 24, true);
    const nlen = v.getUint16(p + 28, true), xlen = v.getUint16(p + 30, true), clen = v.getUint16(p + 32, true);
    const at = v.getUint32(p + 42, true);
    const name = dec.decode(buf.subarray(p + 46, p + 46 + nlen));
    if (flags & 1) throw new Error("The pack is encrypted, which isn't allowed.");
    if (method !== 0 && method !== 8) throw new Error("The pack uses a kind of compression that isn't allowed.");
    const start = at + 30 + v.getUint16(at + 26, true) + v.getUint16(at + 28, true);
    const raw = buf.subarray(start, start + csize);
    const data = method === 0 ? raw.slice() : await pipe(raw, new DecompressionStream("deflate-raw"), maxUnpacked - total);
    total += data.length;
    if (total > maxUnpacked || data.length !== size) throw new Error(total > maxUnpacked ? "The pack unpacks to more than 25 MB." : "The pack is damaged.");
    out.push({ name, data, stored: method === 0 });
    p += 46 + nlen + xlen + clen;
  }
  return out;
}
