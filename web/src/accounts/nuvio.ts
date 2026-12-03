import type { Meta } from "../addons/types";
import { addSaved } from "../addons/client";
import { get, put, drop, asSet } from "./state";
import { merge } from "./merge";
import { library, setLibrary, type Progress } from "../lib/library";

const BASE = "https://api.nuvio.tv";
const KEY = "sb_publishable_1Clq8rlTVACkdcZuqr6_AD__xUUC_EN";   // the public client key Nuvio's own apps use
const isTitle = (id: string) => /^tt\d+$/.test(id);
const kindOf = (t: string) => (String(t).toLowerCase() === "movie" ? "movie" : "series");
interface Auth { access: string; refresh: string; expires: number; email: string; profile: number }

export class SignInAgain extends Error {}
const auth = () => get<Auth | null>("nuvio", null);
export const signedIn = () => !!auth()?.refresh;
export const email = () => auth()?.email ?? "";
export const profile = () => auth()?.profile ?? 0;
export function setProfile(i: number) { const a = auth(); if (a) put("nuvio", { ...a, profile: i }); drop("nuvioSynced", "nuvioSyncedOnce"); }

async function grant(kind: "password" | "refresh_token", body: object): Promise<any> {
  let r: Response;
  try { r = await fetch(`${BASE}/auth/v1/token?grant_type=${kind}`, { method: "POST", headers: { "Content-Type": "application/json", apikey: KEY }, body: JSON.stringify(body) }); } catch { throw new Error("Could not reach Nuvio."); }
  if ([400, 401, 403, 422].includes(r.status)) throw new SignInAgain(kind === "password" ? "Nuvio did not accept that email and password." : "Nuvio refused to renew this sign-in.");
  if (!r.ok) throw new Error(`Nuvio did not answer properly (HTTP ${r.status})`);
  const d = await r.json().catch(() => null);
  if (!d?.access_token || !d?.refresh_token) throw new Error("Nuvio sent a reply that could not be read.");
  return d;
}
const store = (d: any, emailAddress: string, profileIndex: number) => put("nuvio", { access: d.access_token, refresh: d.refresh_token, expires: d.expires_in ? Date.now() + d.expires_in * 1000 : 0, email: d.user?.email || emailAddress, profile: profileIndex } satisfies Auth);

/** The password is sent once, to Nuvio, and never kept. */
export async function signIn(emailAddress: string, password: string) { store(await grant("password", { email: emailAddress.trim(), password }), emailAddress.trim(), 0); }

/** A session good for another minute at least, renewed when not. */
async function token(): Promise<string> {
  const a = auth(); if (!a) throw new SignInAgain("Not signed in to Nuvio.");
  if (a.expires === 0 || a.expires - 60_000 > Date.now()) return a.access;
  const d = await grant("refresh_token", { refresh_token: a.refresh });
  store(d, a.email, a.profile);
  return d.access_token;
}

async function request(method: string, path: string, body?: object, range?: string): Promise<any> {
  const headers: Record<string, string> = { apikey: KEY, Authorization: "Bearer " + (await token()), "Content-Type": "application/json" };
  if (range) { headers["Range-Unit"] = "items"; headers["Range"] = range; }
  for (let attempt = 0; ; attempt++) {
    const r = await fetch(BASE + path, { method, headers, body: body ? JSON.stringify(body) : undefined });
    if (r.status === 429 && attempt < 2) { await new Promise((ok) => setTimeout(ok, 1500 * (attempt + 1))); continue; }
    if (r.status === 401 || r.status === 403) throw new SignInAgain("Nuvio refused this sign-in. Sign in again.");
    if (r.status === 416) return [];
    if (!r.ok) throw new Error(`Nuvio did not accept that (HTTP ${r.status})`);
    const t = await r.text();
    return t.trim() ? JSON.parse(t) : null;
  }
}
const rpc = (fn: string, params: object, range?: string) => request("POST", `/rest/v1/rpc/${fn}`, params, range);
const rows = (x: any): any[] => (Array.isArray(x) ? x : []);

/** The account's profiles: [index 1 to 6, name]. */
export async function profiles(): Promise<[number, string][]> {
  const l = rows(await rpc("sync_pull_profiles", {})).map((r): [number, string] => [Number(r.profile_index ?? r.profileIndex ?? 0), r.name || ""]).filter(([i]) => i >= 1 && i <= 6).map(([i, n]): [number, string] => [i, n || `Profile ${i}`]);
  return l.length ? l : [[1, "Profile 1"]];
}

async function pulled(fn: string, p: number): Promise<any[]> {
  const out: any[] = [];
  for (let offset = 0; offset < 50_000; offset += 500) { const page = rows(await rpc(fn, { p_profile_id: p, p_limit: 500, p_offset: offset })); out.push(...page); if (page.length < 500) break; }
  return out;
}
const addonLinks = async (p: number): Promise<string[]> => rows(await request("GET", `/rest/v1/addons?profile_id=eq.${p}&select=*`)).sort((a, b) => (a.sort_order ?? 0) - (b.sort_order ?? 0)).map((r) => r.url).filter(Boolean);

const libraryRow = (m: Meta, at: number) => ({ content_id: m.id, content_type: m.type, name: m.name, poster: m.poster ?? null, poster_shape: "POSTER", background: m.background ?? null, description: null, release_info: null, imdb_rating: null, genres: [], addon_base_url: null, added_at: at });
const chunks = <T,>(a: T[], n: number) => Array.from({ length: Math.ceil(a.length / n) }, (_, i) => a.slice(i * n, i * n + n));
const pushLibrary = async (p: number, items: object[]) => { for (const c of chunks(items, 50)) await rpc("sync_push_library_items", { p_items: c, p_profile_id: p }); };
const deleteLibrary = async (p: number, keys: object[]) => { for (const c of chunks(keys, 50)) await rpc("sync_delete_library_items", { p_keys: c, p_profile_id: p }); };

/** A progress row of the account as a Continue Watching entry (the row has no name or poster, so those come from [meta]); null when not worth resuming. */
export function entryOf(row: any, meta?: { name: string; poster?: string }): Progress | null {
  const id = row?.content_id; if (!isTitle(id)) return null;
  const pos = Number(row.position), dur = Number(row.duration);
  if (!(pos > 0) || dur < 60_000 || pos / dur >= 0.9) return null;
  const type = kindOf(row.content_type);
  const season = type === "series" && row.season != null ? Number(row.season) : -1, ep = type === "series" && row.episode != null ? Number(row.episode) : -1;
  const vid = row.video_id || (season >= 0 && ep >= 0 ? `${id}:${season}:${ep}` : id);
  return { id, type, name: meta?.name ?? id, poster: meta?.poster, background: meta?.poster, videoId: vid, season, episode: ep, positionSec: pos / 1000, durationSec: dur / 1000, at: Number(row.last_watched) || 0 };
}

/** Brings the chosen Nuvio profile in (addons, Library joined with this device's, changes sent back). Returns a short summary. */
export async function pull(): Promise<string> {
  const p = profile(); if (!p) return "Choose a Nuvio profile first.";
  const out: string[] = [], now = Date.now();
  const seen = new Set(get<string[]>("nuvioSeen", []));
  let added = 0;
  for (const u of await addonLinks(p)) { if (seen.has(u)) continue; seen.add(u); if (addSaved(u)) added++; }
  put("nuvioSeen", [...seen]);
  if (added) out.push(`${added} addon${added === 1 ? "" : "s"}`);

  const remoteRows = (await pulled("sync_pull_library", p)).filter((r) => isTitle(r.content_id)).sort((a, b) => (b.added_at ?? 0) - (a.added_at ?? 0));
  const byId = new Map(remoteRows.map((r) => [r.content_id, r]));
  const local = library();
  const once = get<string[] | null>("nuvioSyncedOnce", null);
  const m = merge(local.map((x) => x.id), remoteRows.map((r) => r.content_id), once == null ? null : asSet(get<string[] | null>("nuvioSynced", [])) ?? new Set());
  const merged = m.library.map((id) => local.find((x) => x.id === id) ?? ((r) => r && ({ id, type: kindOf(r.content_type), name: r.name || id, poster: r.poster || undefined, genres: [], cast: [], directors: [], writers: [], trailers: [], videos: [] } as Meta))(byId.get(id))).filter((x): x is Meta => !!x);
  if (merged.map((x) => x.id).join() !== local.map((x) => x.id).join()) { setLibrary(merged, false); out.push("Library updated"); }
  await pushLibrary(p, [...m.addRemote].map((id) => merged.find((x) => x.id === id)).filter((x): x is Meta => !!x).map((x) => libraryRow(x, now)));
  await deleteLibrary(p, [...m.removeRemote].map((id) => ({ content_id: id, content_type: byId.get(id)?.content_type || local.find((x) => x.id === id)?.type || "movie" })));
  put("nuvioSynced", merged.map((x) => x.id).filter(isTitle)); put("nuvioSyncedOnce", ["1"]);
  return out.length ? out.join(", ") : "Up to date";
}

export async function libraryChanged(): Promise<void> {
  if (!signedIn() || !profile() || get<string[] | null>("nuvioSyncedOnce", null) == null) return;
  const p = profile(), last = new Set(get<string[]>("nuvioSynced", [])), now = Date.now();
  const local = library().filter((x) => isTitle(x.id)), ids = new Set(local.map((x) => x.id));
  await pushLibrary(p, local.filter((x) => !last.has(x.id)).map((x) => libraryRow(x, now)));
  await deleteLibrary(p, [...last].filter((id) => !ids.has(id)).flatMap((id) => ["movie", "series"].map((t) => ({ content_id: id, content_type: t }))));   // the type is not kept, so both are named; deleting what is not there does nothing
  put("nuvioSynced", [...ids]);
}

/** Where the account's apps stopped, with names and posters from [metaOf] (the rows carry neither). */
export async function resumePoints(metaOf: (id: string, type: string) => Promise<{ name: string; poster?: string } | null>): Promise<Progress[]> {
  const p = profile(); if (!p) return [];
  const out: Progress[] = [];
  for (const row of rows(await rpc("sync_pull_watch_progress", { p_profile_id: p }, "0-499"))) {
    const e = entryOf(row); if (!e) continue;
    const meta = await metaOf(e.id, e.type);
    out.push({ ...e, name: meta?.name ?? e.id, poster: meta?.poster, background: meta?.poster });
  }
  return out;
}

export const cameFrom = () => ({ addons: get<string[]>("nuvioSeen", []), titles: get<string[]>("nuvioSynced", []) });
export function signOut() { drop("nuvio", "nuvioSeen", "nuvioSynced", "nuvioSyncedOnce"); }
