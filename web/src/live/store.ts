import { load, save } from "../lib/storage";
import { parse, headerGuides, type Channel } from "./m3u";
import { readGuide, type Programme } from "./xmltv";

export interface Source { name: string; url: string }
const hostOf = (u: string) => { try { return new URL(u.trim()).host; } catch { return u; } };
export const playlists = (): Source[] => load<Source[]>("livePlaylists", []);
export const epgs = (): string[] => load<string[]>("liveEpgs", []);
const listeners: (() => void)[] = [];
export const onLiveSetupChange = (f: () => void) => { listeners.push(f); };
let applying = false;
const changed = () => { cache = null; guideCache = null; if (!applying) listeners.forEach((f) => f()); };
export const savePlaylists = (l: Source[]) => { save("livePlaylists", l); save("liveTouched", true); changed(); };
export const saveEpgs = (l: string[]) => { save("liveEpgs", l); save("liveTouched", true); changed(); };
/** Applying what the account holds must not send it straight back. */
export function restore(p: Source[], e: string[]) { applying = true; try { save("livePlaylists", p); save("liveEpgs", e); save("liveTouched", true); cache = null; } finally { applying = false; } }
export const touched = () => load<boolean>("liveTouched", false);

/** An Xtream Codes login adds the playlist and guide links the provider serves. */
export function xtream(server: string, user: string, pass: string) {
  const base = (/^https?:/i.test(server.trim()) ? server.trim() : "http://" + server.trim()).replace(/\/+$/, "");
  const q = `username=${encodeURIComponent(user.trim())}&password=${encodeURIComponent(pass)}`;
  savePlaylists([...playlists(), { name: "Xtream " + hostOf(base), url: `${base}/get.php?${q}&type=m3u_plus&output=ts` }].filter((s, i, a) => a.findIndex((x) => x.url === s.url) === i));
  saveEpgs([...new Set([...epgs(), `${base}/xmltv.php?${q}`])]);
}

/** The address a page can fetch: through our proxy (which has no CORS or mixed-content limits). */
export const proxied = (url: string, ua?: string) => `/api/proxy?url=${encodeURIComponent(url)}${ua ? "&ua=" + encodeURIComponent(ua) : ""}`;
async function fetchText(url: string): Promise<string> {
  let r = await fetch(proxied(url)).catch(() => null);
  if (!r || r.status === 404 || (r.headers.get("Content-Type") ?? "").toLowerCase().includes("html")) r = await fetch(url);   // no proxy here (a local preview): try the address itself
  if (!r.ok) throw new Error(`HTTP ${r.status}`);
  return r.text();
}

export interface Loaded { channels: Channel[]; guides: string[]; errors: string[] }
let cache: Promise<Loaded> | null = null;
/** Every channel of every playlist, numbered one after another when a playlist has no numbers of its own. Asked once, then remembered until the lists change. */
export function loadChannels(force = false): Promise<Loaded> {
  if (cache && !force) return cache;
  cache = (async () => {
    const out: Loaded = { channels: [], guides: [], errors: [] }, parts: Channel[][] = [], seen = new Set<string>();
    await Promise.all(playlists().map(async (s, i) => {
      try {
        const text = await fetchText(s.url);
        if (!/#EXTM3U|#EXTINF/i.test(text)) throw new Error("not a playlist");
        out.guides.push(...headerGuides(text));
        parts[i] = parse(text, s.name || hostOf(s.url)).map((c) => ({ ...c, key: `${i}:${c.key}` }));
      } catch (e) { out.errors.push(`${s.name || hostOf(s.url)}: ${(e as Error).message}`); }
    }));
    for (const list of parts) for (const c of list ?? []) if (!seen.has(c.key)) { seen.add(c.key); out.channels.push(c); }
    return out;
  })();
  return cache;
}

export const favourites = (): Set<string> => new Set(load<string[]>("liveFavs", []));
export function toggleFavourite(key: string): boolean {
  const f = favourites(); const on = !f.has(key); on ? f.add(key) : f.delete(key); save("liveFavs", [...f]); return on;
}

/** Xtream serves a live channel as .ts (a browser cannot play it) and as .m3u8 (it can): the same path with the other ending. */
export const webAddress = (url: string) => url.replace(/^(https?:\/\/[^/]+\/(?:live\/)?[^/]+\/[^/]+\/\d+)\.ts(\?.*)?$/i, "$1.m3u8$2");

/** The guide for the channels: every guide link (the settings' and the playlists' own), the next day or so of programmes. Calls [onUpdate] as each guide is read. */
let guideCache: { for: string; map: Map<string, Programme[]> } | null = null;
export async function loadGuide(data: Loaded, onUpdate: (m: Map<string, Programme[]>) => void): Promise<void> {
  const urls = [...new Set([...epgs(), ...data.guides])];
  const id = urls.join("|") + data.channels.length;
  if (guideCache?.for === id) { onUpdate(guideCache.map); return; }
  const map = new Map<string, Programme[]>(); guideCache = { for: id, map };
  const from = Date.now() - 2 * 3600_000, to = Date.now() + 30 * 3600_000;
  for (const u of urls) {
    try {
      let r = await fetch(proxied(u)).catch(() => null);
      if (!r || r.status === 404 || (r.headers.get("Content-Type") ?? "").toLowerCase().includes("html")) r = await fetch(u);
      if (!r.ok || !r.body) continue;
      await readGuide(r.body, data.channels, from, to, map); onUpdate(new Map(map));
    } catch { /* a guide that does not answer leaves the channels without it */ }
  }
}
export type { Programme };
