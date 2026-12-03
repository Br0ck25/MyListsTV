import { get, put } from "./state";
import { accountLink, signedIn, targetOf } from "./mylists";
import { progressFor, saveProgress, type Progress } from "../lib/library";

const ORIGIN = "https://mylistsaddon.com";
const post = async (path: string, body: object) => {
  const r = await fetch(ORIGIN + path, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
  return { ok: r.ok, o: await r.json().catch(() => null) };
};
const today = () => new Date().toISOString().slice(0, 10);

// ---------------------------------------------------------------- Continue Watching and Airing Next (the account's, shared with the website and the TVs)
export interface Airing { id: string; name: string; poster?: string; still?: string; season: number; episode: number; airDate: string; premiere: boolean; finale: boolean }
/** The saved Airing Next answer, soonest first, without dates already past. */
export const airing = (): Airing[] => get<Airing[]>("airing", []).filter((a) => String(a.id).startsWith("tt") && a.airDate >= today()).sort((x, y) => x.airDate.localeCompare(y.airDate));

/** Brings the account's Continue Watching and Airing Next in. An entry replaces this device's only when it is newer. Returns how many resume points arrived. */
export async function pullProgress(): Promise<number> {
  if (!signedIn()) return 0;
  const { ok, o } = await post("/api/nuvio-tv/progress", { targetId: targetOf(accountLink()), action: "get" });
  if (!ok || !o) return 0;
  put("airing", Array.isArray(o.airing) ? o.airing : []);
  let n = 0;
  (Array.isArray(o.items) ? o.items : []).forEach((x: any, i: number) => {
    const id = String(x?.id ?? ""); if (!id.startsWith("tt")) return;
    const series = x.type === "series" && Number(x.episode) > 0, s = Number(x.season) || 0, e = Number(x.episode) || 0;
    const at = Number(x.watchedAt) || Date.now() - 86_400_000 - i * 1000;
    const mine = progressFor(id); if (mine && mine.at >= at) return;
    const p: Progress = { id, type: series ? "series" : "movie", name: String(x.showTitle || x.name || id), poster: x.poster || undefined, background: x.thumbnail || x.poster || undefined,
      videoId: series ? `${id}:${s}:${e}` : id, season: series ? s : -1, episode: series ? e : -1, episodeTitle: x.episodeName || undefined,
      positionSec: (Number(x.positionMs) || 0) / 1000, durationSec: (Number(x.durationMs) || 0) / 1000, at };
    saveProgress(p); n++;
  });
  return n;
}

let lastSent = 0;
/** Where the viewer stopped goes to the account (at most once a minute), or goes to its watched history when nearly done. */
export async function reportProgress(p: Progress, force = false): Promise<void> {
  if (!signedIn() || !/^tt\d+$/.test(p.id) || p.durationSec < 60) return;
  const frac = p.positionSec / p.durationSec, series = p.type === "series" && p.season >= 0;
  const o: Record<string, unknown> = { targetId: targetOf(accountLink()), type: series ? "series" : "movie", imdbId: p.id, ...(series ? { season: p.season, episode: p.episode } : {}) };
  if (frac >= 0.9) { await post("/api/nuvio-tv/history", { ...o, completed: true, watchedAt: p.at }); return; }
  if (frac < 0.02) return;
  const t = Date.now(); if (!force && t - lastSent < 60_000) return; lastSent = t;
  await post("/api/nuvio-tv/progress", { ...o, name: series ? p.episodeTitle || p.name : p.name, showTitle: p.name, poster: p.poster ?? "", positionMs: Math.round(p.positionSec * 1000), durationMs: Math.round(p.durationSec * 1000) });
}

/** A movie or episode marked or unmarked here goes to the account's watched history. */
export async function markWatched(m: { metaId: string; type: string; season: number; episode: number; watched: boolean }): Promise<void> {
  if (!signedIn() || !/^tt\d+$/.test(m.metaId)) return;
  const series = m.type === "series" && m.season >= 0;
  await post(`/api/nuvio-tv/history${m.watched ? "" : "/remove"}`, { targetId: targetOf(accountLink()), type: series ? "series" : "movie", imdbId: m.metaId, ...(series ? { season: m.season, episode: m.episode } : {}), ...(m.watched ? { completed: true, watchedAt: Date.now() } : {}) });
}

// ---------------------------------------------------------------- Collections: tiles (Streaming Services, Genres, Studios, the account's own folders) that open lists
export interface Source { addonId: string; catalogId: string; name: string; type: string }
export interface Folder { id: string; title: string; cover?: string; hideTitle: boolean; sources: Source[] }
export interface Collection { id: string; title: string; folders: Folder[]; own: boolean }

/** A tile is wide, so a generated tall picture is asked for in the wide shape; a picture the owner attached is used as it is. */
export function cover(url?: string): string | undefined {
  if (!url || !url.trim()) return undefined;
  const full = url.startsWith("/") ? ORIGIN + url : url;
  return full.includes("/api/channel-poster") && !full.includes("format=") ? full + (full.includes("?") ? "&" : "?") + "format=landscape" : full;
}
/** The visible collections in an answer; anything hidden or empty is left out. */
export function parseCollections(o: any): Collection[] {
  return (Array.isArray(o?.collections) ? o.collections : []).flatMap((c: any): Collection[] => {
    if (!c || c.hidden || c.enabled === false) return [];
    const folders: Folder[] = (Array.isArray(c.folders) ? c.folders : []).flatMap((f: any): Folder[] => {
      if (!f || f.hidden || f.enabled === false) return [];
      const sources: Source[] = (Array.isArray(f.catalogSources) ? f.catalogSources : []).filter((s: any) => s?.catalogId).map((s: any) => ({ addonId: String(s.addonId ?? ""), catalogId: String(s.catalogId), name: String(s.name || s.title || ""), type: String(s.type || "movie") }));
      const title = String(f.title || f.name || "");
      return title && sources.length ? [{ id: String(f.id || title), title, cover: cover(f.coverImageUrl), hideTitle: !!f.hideTitle, sources }] : [];
    });
    const title = String(c.title || c.name || "");
    return title && folders.length ? [{ id: String(c.id || title), title, folders, own: !!c.own }] : [];
  });
}
let loaded: { at: number; target: string; list: Collection[] } | null = null;
/** The account's own collections when signed in (the built-in set every account has is left out); nothing when signed out. */
export async function collections(): Promise<Collection[]> {
  if (!signedIn()) return [];
  const target = targetOf(accountLink());
  if (loaded && loaded.target === target && Date.now() - loaded.at < 5 * 60_000) return loaded.list;
  const r = await fetch(`${ORIGIN}/api/nuvio-tv/collections/${encodeURIComponent(target)}`);
  const list = r.ok ? parseCollections(await r.json().catch(() => null)).filter((c) => c.own) : [];
  loaded = { at: Date.now(), target, list }; return list;
}
export const folderOf = async (collId: string, folderId: string): Promise<Folder | undefined> => (await collections()).find((c) => c.id === collId)?.folders.find((f) => f.id === folderId);
/** The row's name on a folder's page: the list's name, with Movies or Series when the same name is there for both. */
export const rowName = (s: Source, all: Source[]) => (all.filter((x) => x.name === s.name).length > 1 ? `${s.name} · ${s.type === "series" ? "Series" : "Movies"}` : s.name);
