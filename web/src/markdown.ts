// SPDX-License-Identifier: GPL-3.0-or-later
// The small, safe Markdown subset of pack rule sheets, as DOM nodes (never innerHTML). Mirrors core Markdown.kt:
// headings, paragraphs, lists, quotes, **bold**, *italic*, `code`; links show their text; HTML stays text.

interface Span { text: string; bold?: boolean; italic?: boolean; code?: boolean }

export function inline(s: string): Span[] {
  const out: Span[] = [];
  let buf = "", bold = false, italic = false;
  const emit = () => { if (buf) { out.push({ text: buf, bold, italic }); buf = ""; } };
  let i = 0;
  const isWord = (ch: string | undefined) => !!ch && /[\p{L}\p{N}]/u.test(ch);
  while (i < s.length) {
    const c = s[i];
    if (c === "\\" && i + 1 < s.length && "\\`*_[]()#>-!".includes(s[i + 1])) { buf += s[i + 1]; i += 2; continue; }
    if (c === "`") {
      const end = s.indexOf("`", i + 1);
      if (end > i) { emit(); out.push({ text: s.slice(i + 1, end), bold, italic, code: true }); i = end + 1; continue; }
    } else if ((c === "*" || c === "_") && s[i + 1] === c) {
      if (bold || s.indexOf(c + c, i + 2) > i + 2) { emit(); bold = !bold; i += 2; continue; }
    } else if (c === "*" || c === "_") {
      const inWord = c === "_" && isWord(s[i - 1]) && isWord(s[i + 1]);
      if (!inWord && (italic || s.indexOf(c, i + 1) > i + 1)) { emit(); italic = !italic; i++; continue; }
    } else if (c === "!" && s[i + 1] === "[") { i++; continue; }
    else if (c === "[") {
      const close = s.indexOf("]", i + 1);
      if (close > i && s[close + 1] === "(") {
        const end = s.indexOf(")", close + 2);
        if (end > close) { buf += s.slice(i + 1, close); i = end + 1; continue; }
      }
    }
    buf += c; i++;
  }
  emit();
  return out;
}

function spans(s: string): Node[] {
  return inline(s).map((p) => {
    let n: Node = document.createTextNode(p.text);
    if (p.code) { const e = document.createElement("code"); e.append(n); n = e; }
    if (p.italic) { const e = document.createElement("em"); e.append(n); n = e; }
    if (p.bold) { const e = document.createElement("strong"); e.append(n); n = e; }
    return n;
  });
}

/** The rule sheet as DOM nodes. Headings start at [top] (h3 inside a dialog). */
export function markdown(src: string, top = 3): Node[] {
  const out: Node[] = [];
  let para: string[] = [], quote: string[] = [];
  let list: { ordered: boolean; items: string[] } | null = null;
  const el = (tag: string, text: string) => { const e = document.createElement(tag); e.append(...spans(text)); return e; };
  const flush = () => {
    if (para.length) { out.push(el("p", para.join(" "))); para = []; }
    if (list) { const l = document.createElement(list.ordered ? "ol" : "ul"); for (const it of list.items) l.append(el("li", it)); out.push(l); list = null; }
    if (quote.length) { out.push(el("blockquote", quote.join(" "))); quote = []; }
  };
  for (const raw of src.replace(/\r\n/g, "\n").split("\n")) {
    const line = raw.trimEnd(), t = line.trimStart();
    const heading = /^(#{1,6})\s+(.*?)\s*#*$/.exec(t), bullet = /^[-*+]\s+(.*)$/.exec(t), number = /^\d{1,3}[.)]\s+(.*)$/.exec(t);
    if (!t) flush();
    else if (heading) { flush(); out.push(el(`h${Math.min(6, top - 1 + Math.min(3, heading[1].length))}`, heading[2])); }
    else if (bullet || number) {
      const ordered = !!number && !bullet;
      if (para.length || quote.length || (list && list.ordered !== ordered)) flush();
      if (!list) list = { ordered, items: [] };
      list.items.push((bullet ?? number)![1]);
    } else if (t.startsWith(">")) { if (para.length || list) flush(); quote.push(t.slice(1).trim()); }
    else if (list && line.startsWith("  ")) list.items[list.items.length - 1] += " " + t;
    else { if (list || quote.length) flush(); para.push(t); }
  }
  flush();
  return out;
}
