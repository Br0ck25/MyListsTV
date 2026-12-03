import type { Channel } from "./m3u";

export interface Programme { start: number; stop: number; title: string; desc: string; category: string }
const norm = (s: string) => s.toLowerCase().replace(/[^\p{L}\p{N}]/gu, "");

/** "20241201155500 +0000" (the zone is optional and means UTC) as epoch milliseconds, or 0. */
export function time(s: string | null | undefined): number {
  const d = (s ?? "").trim(); if (d.length < 12) return 0;
  const ms = Date.UTC(+d.slice(0, 4), +d.slice(4, 6) - 1, +d.slice(6, 8), +d.slice(8, 10), +d.slice(10, 12), d.length >= 14 ? +d.slice(12, 14) : 0);
  const z = d.slice(14).trim(); let off = 0;
  if (z.length >= 5 && (z[0] === "+" || z[0] === "-")) off = (+z.slice(1, 3) * 60 + +z.slice(3, 5)) * 60_000 * (z[0] === "-" ? -1 : 1);
  return Number.isFinite(ms) ? ms - off : 0;
}
const unescape = (s: string) => s.replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, "$1").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(+n)).replace(/&amp;/g, "&");
const tag = (body: string, name: string) => { const m = body.match(new RegExp(`<${name}[^>]*>([\\s\\S]*?)</${name}>`)); return m ? unescape(m[1]).trim() : ""; };
const attr = (head: string, name: string) => { const m = head.match(new RegExp(`${name}="([^"]*)"`)); return m ? unescape(m[1]) : ""; };

/**
 * Reads an XMLTV guide as it arrives (the file can hold weeks for thousands of channels), keeping only the programmes of the playlist's channels
 * that fall between [from] and [to]. A gzip file is unpacked on the way. A playlist without tvg-ids still finds its channels by the guide's own names.
 */
export async function readGuide(body: ReadableStream<Uint8Array>, channels: Channel[], from: number, to: number, into: Map<string, Programme[]> = new Map()): Promise<Map<string, Programme[]>> {
  const byId = new Map<string, string[]>(), byName = new Map<string, string[]>(), alias = new Map<string, string[]>();
  for (const c of channels) { if (c.epgId) (byId.get(c.epgId) ?? byId.set(c.epgId, []).get(c.epgId)!).push(c.key); (byName.get(norm(c.name)) ?? byName.set(norm(c.name), []).get(norm(c.name))!).push(c.key); }

  const [first, rest] = body.tee();
  const peek = await first.getReader().read();   // the first bytes tell whether it is gzip
  const gz = !!peek.value && peek.value[0] === 0x1f && peek.value[1] === 0x8b;
  const unzip = new DecompressionStream("gzip") as unknown as TransformStream<Uint8Array, Uint8Array>, decode = new TextDecoderStream() as unknown as TransformStream<Uint8Array, string>;
  const text = (gz ? rest.pipeThrough(unzip) : rest).pipeThrough(decode);
  const reader = text.getReader();
  let buf = "", chId = "";
  const take = () => {
    for (;;) {
      const p = buf.indexOf("<programme"), c = buf.indexOf("<channel");
      if (c >= 0 && (p < 0 || c < p)) {
        const end = buf.indexOf("</channel>", c); if (end < 0) return;
        const el = buf.slice(c, end); chId = attr(el.slice(0, el.indexOf(">") + 1), "id");
        for (const m of el.matchAll(/<display-name[^>]*>([\s\S]*?)<\/display-name>/g)) { const keys = byName.get(norm(unescape(m[1]))); if (chId && keys) alias.set(chId, [...(alias.get(chId) ?? []), ...keys]); }
        buf = buf.slice(end + 10); continue;
      }
      if (p < 0) { buf = buf.slice(Math.max(0, buf.length - 20)); return; }
      const end = buf.indexOf("</programme>", p); if (end < 0) { buf = buf.slice(p); return; }
      const el = buf.slice(p, end), head = el.slice(0, el.indexOf(">") + 1), cid = attr(head, "channel");
      buf = buf.slice(end + 12);
      const start = time(attr(head, "start")), stop = time(attr(head, "stop"));
      const keys = [...new Set([...(byId.get(cid) ?? []), ...(alias.get(cid) ?? [])])];
      if (!keys.length || !(start > 0 && stop > start && stop > from && start < to)) continue;
      const prog: Programme = { start, stop, title: tag(el, "title"), desc: tag(el, "desc"), category: tag(el, "category") };
      for (const k of keys) (into.get(k) ?? into.set(k, []).get(k)!).push(prog);
    }
  };
  for (;;) { const { value, done } = await reader.read(); if (done) break; buf += value; take(); }
  for (const l of into.values()) l.sort((a, b) => a.start - b.start);
  return into;
}

export const nowOf = (l: Programme[] | undefined, at = Date.now()) => l?.find((p) => p.start <= at && at < p.stop);
export const nextOf = (l: Programme[] | undefined, at = Date.now()) => l?.find((p) => p.start > at);
