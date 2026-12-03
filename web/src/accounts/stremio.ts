import type { Meta } from "../addons/types";
import { addSaved } from "../addons/client";
import { get, put, drop, asSet } from "./state";
import { merge } from "./merge";
import { library, setLibrary, type Progress } from "../lib/library";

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
