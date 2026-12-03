export interface Channel { key: string; number: number; name: string; logo?: string; group: string; url: string; epgId: string; userAgent?: string; playlist: string }
const attr = /([\w-]+)="([^"]*)"/g;
const attrs = (s: string) => { const o: Record<string, string> = {}; for (const m of s.matchAll(attr)) o[m[1].toLowerCase()] = m[2]; return o; };

/** The guide link(s) a playlist names in its first line (url-tvg / x-tvg-url, several separated by commas). */
export function headerGuides(text: string): string[] {
  const head = text.split(/\r?\n/).find((l) => /^#EXTM3U/i.test(l)); if (!head) return [];
  const a = attrs(head);
  return [a["url-tvg"], a["x-tvg-url"]].filter(Boolean).flatMap((v) => v.split(",").map((u) => u.trim())).filter((u) => /^https?:/i.test(u));
}

/** The channels of an M3U playlist, as the app reads them: name after the last comma, tvg-logo, group-title (or #EXTGRP), tvg-id, tvg-chno, a user agent line. */
export function parse(text: string, playlist = ""): Channel[] {
  const out: Channel[] = []; let info: string | null = null, group = "", ua = "", seq = 0;
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    if (/^#EXTINF/i.test(line)) { info = line; group = ""; ua = ""; }
    else if (/^#EXTGRP:/i.test(line)) group = line.slice(line.indexOf(":") + 1).trim();
    else if (/^#EXTVLCOPT:http-user-agent=/i.test(line)) ua = line.slice(line.indexOf("=") + 1).trim();
    else if (!line || line.startsWith("#")) continue;
    else if (info) {
      const a = attrs(info), comma = info.lastIndexOf(",");
      const name = ((comma >= 0 ? info.slice(comma + 1).trim() : "") || a["tvg-name"] || "") || `Channel ${seq + 1}`;
      seq++;
      const epgId = a["tvg-id"] ?? "";
      out.push({ key: `${epgId}|${name}`, number: Math.trunc(Number(a["tvg-chno"])) || seq, name, logo: a["tvg-logo"] || undefined, group: (a["group-title"] ?? group).trim(), url: line, epgId, userAgent: ua || undefined, playlist });
      info = null;
    }
  }
  return out;
}
