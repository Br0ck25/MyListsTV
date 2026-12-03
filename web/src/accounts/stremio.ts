import type { Meta } from "../addons/types";
import { addSaved } from "../addons/client";
import { get, put, drop, asSet } from "./state";
import { merge } from "./merge";
import { library, setLibrary, watchedByTitle, setWatched, watchedMarks, type Progress } from "../lib/library";
import { delta, after } from "./syncmath";
import { show } from "./cinemeta";
import * as bits from "./bits";

const BASE = "https://api.strem.io/api/";
const isTitle = (id: string) => /^tt\d+$/.test(id);
interface Auth { authKey: string; email: string }

/** Stremio's own words when it refuses, else a plain message. */
async function call(method: string, body: Record<string, unknown>): Promise<any> {
  let r: Response;
  try { r = await fetch(BASE + method, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }); } catch { throw new Error("Could not reach Stremio."); }
  const o = await r.json().catch(() => { throw new Error(`Stremio did not answer properly (HTTP ${r.status})`); });
  if (o?.error) throw new Error(o.error.message || `Stremio refused (HTTP ${r.status})`);
  if (o?.result == null) throw new Error("Stremio sent nothing back.");
  return o.result;
}

const auth = () => get<Auth | null>("stremio", null);
export const signedIn = () => !!auth()?.authKey;
export const email = () => auth()?.email ?? "";

/** The password is sent once, to Stremio, and never kept; only the session key Stremio answers with is. */
export async function signIn(emailAddress: string, password: string) {
  const r = await call("login", { type: "Login", email: emailAddress.trim(), password, facebook: false });
  if (!r.authKey) throw new Error("Stremio did not give a sign-in key.");
  put("stremio", { authKey: r.authKey, email: emailAddress.trim() });
}

const addonLinks = async (): Promise<string[]> => ((await call("addonCollectionGet", { type: "AddonCollectionGet", authKey: auth()!.authKey, update: true })).addons ?? []).map((a: any) => a?.transportUrl).filter(Boolean);
const items = async (): Promise<any[]> => call("datastoreGet", { authKey: auth()!.authKey, collection: "libraryItem", ids: [], all: true });
const putItems = async (changes: any[]) => { for (let i = 0; i < changes.length; i += 50) await call("datastorePut", { authKey: auth()!.authKey, collection: "libraryItem", changes: changes.slice(i, i + 50) }); };

const iso = (ms: number) => new Date(ms).toISOString();
const newItem = (m: Meta, now: number) => ({ _id: m.id, name: m.name, type: m.type, poster: m.poster ?? "", posterShape: "poster", removed: false, temp: false, _ctime: iso(now), _mtime: iso(now),
  state: { lastWatched: null, timeWatched: 0, timeOffset: 0, overallTimeWatched: 0, timesWatched: 0, flaggedWatched: 0, duration: 0, video_id: null, watched: null, noNotif: false } });
const setSaved = (o: any, saved: boolean, now: number) => { o.removed = !saved; o.temp = false; o._mtime = iso(now); };

/** A record the account holds as "stopped part way", as a Continue Watching entry; null when not worth resuming. */
export function entryOf(o: any): Progress | null {
  const id = o?._id, type = o?.type;
  if (!isTitle(id) || (type !== "movie" && type !== "series")) return null;
  if (o.removed && !o.temp) return null;
  const s = o.state; if (!s) return null;
  const pos = Number(s.timeOffset), dur = Number(s.duration);
  if (!(pos > 0) || dur < 60_000 || pos / dur >= 0.9) return null;
  const vid = s.video_id && s.video_id !== "null" ? String(s.video_id) : id;
  const p = vid.split(":");
  const poster = o.poster || undefined;
  return { id, type, name: o.name || id, poster, background: poster, videoId: vid, season: type === "series" && p.length === 3 ? Number(p[1]) : -1, episode: type === "series" && p.length === 3 ? Number(p[2]) : -1,
    positionSec: pos / 1000, durationSec: dur / 1000, at: Date.parse(s.lastWatched || o._mtime) || 0 };
}

/** Brings the account in (addons, Library joined with this device's, where things stopped) and sends the Library changes back. Returns a short summary. */
export async function pull(): Promise<string> {
  const out: string[] = [];
  const seen = new Set(get<string[]>("stremioSeen", []));
  let added = 0;
  for (const u of await addonLinks()) {
    if (seen.has(u)) continue; seen.add(u);
    if (/127\.0\.0\.1|localhost/.test(u)) continue;
    if (addSaved(u)) added++;
  }
  put("stremioSeen", [...seen]);
  if (added) out.push(`${added} addon${added === 1 ? "" : "s"}`);

  const all = await items(), now = Date.now();
  const remoteIds = all.filter((o) => !o.removed && !o.temp && isTitle(o._id) && (o.type === "movie" || o.type === "series")).sort((a, b) => String(b._mtime).localeCompare(String(a._mtime))).map((o) => o._id);
  const local = library(), byId = new Map(all.map((o) => [o._id, o]));
  const m = merge(local.map((x) => x.id), remoteIds, asSet(get<string[] | null>("stremioSynced", null)));
  const merged = m.library.map((id) => local.find((x) => x.id === id) ?? ((o) => o && ({ id, type: o.type, name: o.name || id, poster: o.poster || undefined, genres: [], cast: [], directors: [], writers: [], trailers: [], videos: [] } as Meta))(byId.get(id))).filter((x): x is Meta => !!x);
  if (merged.map((x) => x.id).join() !== local.map((x) => x.id).join()) { setLibrary(merged, false); out.push("Library updated"); }
  const changes: any[] = [];
  m.addRemote.forEach((id) => { const meta = merged.find((x) => x.id === id); if (meta) { const o = byId.get(id) ?? newItem(meta, now); setSaved(o, true, now); changes.push(o); } });
  m.removeRemote.forEach((id) => { const o = byId.get(id); if (o) { setSaved(o, false, now); changes.push(o); } });
  await putItems(changes);
  put("stremioSynced", merged.map((x) => x.id).filter(isTitle));
  out.push(...(await syncWatched(all)));

  return out.length ? out.join(", ") : "Up to date";
}

/** The Library here changed: the same is done in the account. */
export async function libraryChanged(): Promise<void> {
  const last = asSet(get<string[] | null>("stremioSynced", null));
  if (!signedIn() || !last) return;
  const local = library().filter((x) => isTitle(x.id)), ids = new Set(local.map((x) => x.id)), now = Date.now();
  const changes: any[] = [];
  for (const m of local) if (!last.has(m.id)) changes.push(newItem(m, now));
  if (changes.length || [...last].some((id) => !ids.has(id))) {
    const all = new Map((await items()).map((o) => [o._id, o]));
    const writes = changes.map((c) => { const o = all.get(c._id) ?? c; setSaved(o, true, now); return o; });
    for (const id of last) if (!ids.has(id)) { const o = all.get(id); if (o) { setSaved(o, false, now); writes.push(o); } }
    await putItems(writes);
  }
  put("stremioSynced", [...ids]);
}

/** Entries for Continue Watching from the account's records. */
export async function resumePoints(): Promise<Progress[]> { return (await items()).map(entryOf).filter((p): p is Progress => !!p); }

/** What came from this account, for "sign out and clear": the addons it offered and the titles both sides held. */
export const cameFrom = () => ({ addons: get<string[]>("stremioSeen", []), titles: get<string[]>("stremioSynced", []) });
export function signOut() { drop("stremio", "stremioSeen", "stremioSynced"); }

// ---------------------------------------------------------------- watched marks and where things stopped

const key = (t: string) => t;
const keys = (a: string[] | undefined): Set<string> | null => (a ? new Set(a) : null);
const markMovie = (o: any, watched: boolean, now: number) => { const s = o.state; if (watched) { s.timesWatched = (s.timesWatched ?? 0) + 1; s.lastWatched = iso(now); s.timeOffset = 0; } else { s.timesWatched = 0; s.timeOffset = 0; } o._mtime = iso(now); };
async function markEpisodes(o: any, ids: Iterable<string>, videoIds: string[], watched: boolean, now: number) {
  const s = o.state, have = await bits.watchedIds(s.watched, videoIds);
  for (const id of ids) watched ? have.add(id) : have.delete(id);
  s.watched = await bits.write(have, videoIds);
  if (watched) { s.lastWatched = iso(now); s.timeOffset = 0; }
  o._mtime = iso(now);
}
function setProgress(o: any, videoId: string, posMs: number, durMs: number, now: number) {
  const s = o.state, same = s.video_id === videoId;
  s.video_id = videoId; s.timeOffset = posMs; s.duration = durMs; s.lastWatched = iso(now); s.timeWatched = same ? Math.max(s.timeWatched ?? 0, posMs) : posMs; o._mtime = iso(now);
}
const history = (m: Pick<Meta, "id" | "type" | "name" | "poster">, now: number) => { const o = newItem(m as Meta, now); o.removed = true; o.temp = true; return o; };   // only history, not in the library
const one = async (id: string) => ((await call("datastoreGet", { authKey: auth()!.authKey, collection: "libraryItem", ids: [id], all: false })) as any[])[0] as any | undefined;

/** What was marked or unmarked on one side since the last sync is done on the other, title by title. [all] is the account's records. */
export async function syncWatched(all: any[]): Promise<string[]> {
  const now = Date.now(), synced = get<Record<string, string[]>>("stremioW", {}), seen = get<Record<string, string>>("stremioMt", {});
  const mine = watchedByTitle(), writes: any[] = [];
  let marked = 0, unmarked = 0, shows = 0;
  for (const o of all) {
    const id = o._id, type = o.type, st = o.state;
    if (!isTitle(id) || !st) continue;
    if (type === "movie") {
      const remote = new Set(st.timesWatched > 0 || st.flaggedWatched > 0 ? [id] : []), local = new Set(mine.get(id)?.has(id) ? [id] : []);
      const d = delta(local, remote, keys(synced[key(id)]));
      if (d.localAdd.size) { setWatched(id, true, false); marked++; }
      if (d.localRemove.size) { setWatched(id, false, false); unmarked++; }
      if (d.remoteAdd.size) { markMovie(o, true, now); writes.push(o); }
      if (d.remoteRemove.size) { markMovie(o, false, now); writes.push(o); }
      synced[id] = [...after(local, d)];
    } else if (type === "series" && shows < 25 && (seen[id] !== o._mtime || !(id in synced))) {
      shows++;
      const sh = await show(id, "series"); if (!sh) continue;
      const remote = new Set([...(await bits.watchedIds(st.watched, sh.videos))].filter((v) => v.split(":").length === 3));
      const local = new Set([...watchedMarks(id)].filter((v) => v.split(":").length === 3));
      const d = delta(local, remote, keys(synced[id]));
      d.localAdd.forEach((v) => setWatched(v, true, false)); d.localRemove.forEach((v) => setWatched(v, false, false));
      marked += d.localAdd.size; unmarked += d.localRemove.size;
      if (d.remoteAdd.size) await markEpisodes(o, d.remoteAdd, sh.videos, true, now);
      if (d.remoteRemove.size) await markEpisodes(o, d.remoteRemove, sh.videos, false, now);
      if (d.remoteAdd.size || d.remoteRemove.size) writes.push(o);
      synced[id] = [...after(local, d)]; seen[id] = o._mtime;
    }
  }
  await putItems(writes);
  put("stremioW", synced); put("stremioMt", seen);
  return [marked ? `${marked} watched mark${marked === 1 ? "" : "s"}` : "", unmarked ? `${unmarked} unmarked` : ""].filter(Boolean);
}

/** A movie or episode marked or unmarked here is marked in the account. */
export async function markWatched(m: { metaId: string; type: string; season: number; episode: number; watched: boolean }, meta?: { name: string; poster?: string }): Promise<void> {
  if (!signedIn() || !isTitle(m.metaId)) return;
  const now = Date.now(), series = m.type === "series" && m.season >= 0;
  const sh = series ? await show(m.metaId, "series") : null;
  if (series && !sh) return;
  const o = (await one(m.metaId)) ?? history({ id: m.metaId, type: m.type, name: meta?.name ?? sh?.name ?? m.metaId, poster: meta?.poster ?? sh?.poster }, now);
  if (series) await markEpisodes(o, [`${m.metaId}:${m.season}:${m.episode}`], sh!.videos, m.watched, now); else markMovie(o, m.watched, now);
  await putItems([o]);
  const w = get<Record<string, string[]>>("stremioW", {}), cur = new Set(w[m.metaId] ?? []), k = series ? `${m.metaId}:${m.season}:${m.episode}` : m.metaId;
  m.watched ? cur.add(k) : cur.delete(k); w[m.metaId] = [...cur]; put("stremioW", w);
}

let lastProgress = 0;
/** Where the viewer stopped goes to the account (at most once a minute), or counts as watched when nearly done. */
export async function reportProgress(p: Progress, force = false): Promise<void> {
  if (!signedIn() || !isTitle(p.id) || p.durationSec < 60 || p.positionSec / p.durationSec < 0.02) return;
  const t = Date.now(); if (!force && t - lastProgress < 60_000) return; lastProgress = t;
  if (p.positionSec / p.durationSec >= 0.9) return markWatched({ metaId: p.id, type: p.type, season: p.season, episode: p.episode, watched: true }, p);
  const o = (await one(p.id)) ?? history(p, t);
  setProgress(o, p.videoId, Math.round(p.positionSec * 1000), Math.round(p.durationSec * 1000), t);
  await putItems([o]);
}
